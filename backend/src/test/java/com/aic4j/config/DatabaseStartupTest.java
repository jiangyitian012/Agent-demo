package com.aic4j.config;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.sql.DataSource;
import javax.sql.rowset.CachedRowSet;
import javax.sql.rowset.RowSetMetaDataImpl;
import javax.sql.rowset.RowSetProvider;
import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.autoconfigure.sql.init.SqlInitializationProperties;
import org.springframework.boot.sql.init.DatabaseInitializationMode;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.env.MockEnvironment;

/**
 * 在内存里构造数据库元数据，检查生产启动、独立升级和本地初始化的边界。
 * 这些用例不会读取真实库，错误路径也不能执行 ALTER。
 */
class DatabaseStartupTest {
    private final Connection connection = mock(Connection.class);
    private final Statement statement = mock(Statement.class);
    private final MockEnvironment environment = new MockEnvironment();
    private String identityCollation = "utf8mb4_0900_bin";

    /**
     * 复用旧版开发配置时，prod 仍必须阻止所有建表与数据初始化脚本。
     * @throws Exception 初始化器执行失败
     */
    @Test
    void prodSuppressesEvenExplicitSqlScripts() throws Exception {
        environment.setActiveProfiles("prod");
        DatabaseStartup startup = new DatabaseStartup(environment, new DefaultApplicationArguments());
        DataSource source = mock(DataSource.class);
        SqlInitializationProperties local = new SqlInitializationProperties();
        local.setMode(DatabaseInitializationMode.ALWAYS);
        local.setSchemaLocations(List.of("classpath:database/mysql/schema.sql"));
        local.setDataLocations(List.of("classpath:database/mysql/demo.sql"));
        assertTrue(startup.validationOnly());
        startup.aic4jSqlInitializer(source, local).afterPropertiesSet();
        verifyNoInteractions(source);
    }

    /** 迁移命令必须使用单独的启动环境，不能与线上服务混用。 */
    @Test
    void rejectsMigrationUnderProd() {
        environment.setActiveProfiles("prod");
        try {
            new DatabaseStartup(environment, new DefaultApplicationArguments("--migrate"));
            fail("生产启动不能打开迁移权限");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getMessage().contains("prod"));
        }
    }

    /**
     * 迁移脚本应允许安全重放，不能恢复用户已删除的示例。
     * @throws IOException 版本内初始化脚本缺失
     */
    @Test
    void migrationOmitsLocalDemoRows() throws IOException {
        String schema = script("schema.sql");
        assertFalse(schema.contains("INSERT INTO ai_prompt"));
        assertFalse(schema.contains("INSERT INTO ai_agent"));
        assertTrue(script("demo.sql").contains("INSERT INTO ai_agent"));
    }

    /**
     * 检查所有租户表、补列和关键索引时不得发出任何 DDL。
     * @throws Exception 构造元数据或校验失败
     */
    @Test
    void matchingSchemaNeedsNoAlter() throws Exception {
        prepareSchema(0);
        new TenantMybatisConfig().checkSchema(connection, true);
        verify(statement, never()).execute(anyString());
    }

    /**
     * 历史记忆按非二进制规则比较会混淆大小写不同的实体，生产启动须拒绝并引导独立迁移。
     * @throws Exception 构造模拟元数据失败
     */
    @Test
    void rejectsAmbiguousMemoryIdentity() throws Exception {
        identityCollation = "utf8mb4_unicode_ci";
        prepareSchema(0);
        try {
            new TenantMybatisConfig().checkSchema(connection, true);
            fail("不应在实体比较规则未升级时启动");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getMessage().contains(".user_key"));
        }
        verify(statement, never()).execute(anyString());
    }

    /**
     * 同名、同列的普通索引也必须阻止生产启动，不能被误认为具有唯一约束。
     * @throws Exception 构造元数据或校验失败
     */
    @Test
    void rejectsNonUniqueIndexWithoutRepairingIt() throws Exception {
        prepareSchema(1);
        try {
            new TenantMybatisConfig().checkSchema(connection, true);
            fail("生产环境不能放过普通索引");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getMessage().contains("uk_model_provider_name"));
        }
        verify(statement, never()).execute(anyString());
    }

    /**
     * 模拟两个关键索引、原租户及权限就绪标记，所有 SQL 都只交给模拟 JDBC 对象。
     * @param nonUnique MySQL 的 NON_UNIQUE 值，0 代表唯一，1 代表普通索引
     * @throws SQLException 内存行集构建失败
     * @throws IOException 找不到建表脚本
     */
    private void prepareSchema(int nonUnique) throws SQLException, IOException {
        ResultSet tenant = mock(ResultSet.class);
        when(tenant.next()).thenReturn(true);
        when(tenant.getString(1)).thenReturn("ailanggraph");
        when(connection.createStatement()).thenReturn(statement);
        ResultSet missingMarkers = mock(ResultSet.class);
        when(statement.executeQuery(anyString())).thenReturn(tenant, schemaRows(), missingMarkers);
        PreparedStatement query = mock(PreparedStatement.class);
        ResultSet indexes = mock(ResultSet.class);
        when(connection.prepareStatement(anyString())).thenReturn(query);
        when(query.executeQuery()).thenReturn(indexes);
        when(indexes.next()).thenReturn(true);
        when(indexes.getInt(2)).thenReturn(nonUnique);
        when(indexes.getInt(4)).thenReturn(3, 2);
        when(indexes.getString(1)).thenReturn("tenant_id,provider,model", "tenant_id,knowledge_code");
    }

    /**
     * 从版本内脚本提取本次检查所需的元数据，不再维护另一份表名清单。
     * @return 模拟 information_schema.COLUMNS 的五列查询结果
     * @throws SQLException 内存行集构建失败
     * @throws IOException 找不到建表脚本
     */
    private CachedRowSet schemaRows() throws SQLException, IOException {
        CachedRowSet rows = RowSetProvider.newFactory().createCachedRowSet();
        RowSetMetaDataImpl metadata = new RowSetMetaDataImpl();
        metadata.setColumnCount(5);
        for (int i = 1; i <= 5; i++) metadata.setColumnType(i, Types.VARCHAR);
        rows.setMetaData(metadata);
        Matcher tables = Pattern.compile("CREATE TABLE IF NOT EXISTS (\\w+) \\((.*?)\\) (?:ENGINE|DEFAULT)",
                Pattern.DOTALL).matcher(script("schema.sql"));
        while (tables.find()) {
            for (String field : List.of("id", "code", "tenant_id", "user_key", "rerank_model_id", "default_entity_id", "tags_json")) {
                if (!tables.group(2).contains(" " + field + " ")) continue;
                rows.moveToInsertRow();
                rows.updateString(1, tables.group(1));
                rows.updateString(2, field);
                rows.updateString(3, "NO");
                rows.updateString(4, "user_key".equals(field) ? "varchar" : "bigint");
                if ("user_key".equals(field)) rows.updateString(5, identityCollation);
                else rows.updateNull(5);
                rows.insertRow();
                rows.moveToCurrentRow();
            }
        }
        rows.beforeFirst();
        return rows;
    }

    /**
     * @param name 仓库内受测试的 SQL 文件名
     * @return 初始化脚本正文
     * @throws IOException 测试资源缺失
     */
    private String script(String name) throws IOException {
        return new ClassPathResource("database/mysql/" + name).getContentAsString(StandardCharsets.UTF_8);
    }
}
