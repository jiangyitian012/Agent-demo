package com.aic4j.config;

import com.aic4j.security.TenantContext;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.handler.TenantLineHandler;
import com.baomidou.mybatisplus.extension.plugins.inner.TenantLineInnerInterceptor;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import javax.sql.DataSource;
import net.sf.jsqlparser.expression.Expression;
import net.sf.jsqlparser.expression.LongValue;
import org.springframework.context.annotation.DependsOn;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** MyBatis-Plus 统一追加租户条件，后台线程同样不得绕过。 */
@Configuration
public class TenantMybatisConfig {
    private static final List<String> BUSINESS_TABLES = List.of(
            "ai_agent", "ai_document", "ai_knowledge", "ai_memory_entry", "ai_memory_library",
            "ai_model_config", "ai_prompt", "aic4j_access_key_scope", "aic4j_access_key", "aic4j_user_token",
            "aic4j_agent_context_options", "aic4j_agent_options", "aic4j_agent_plugin", "aic4j_external_subject",
            "aic4j_kb_chunk_meta", "aic4j_kb_chunk", "aic4j_kb_unit", "aic4j_kb_document", "aic4j_kb_recall",
            "aic4j_kb_resource", "aic4j_kb_settings", "aic4j_kb_task", "aic4j_kb_version",
            "aic4j_memory_audit", "aic4j_memory_deferred_context", "aic4j_memory_deferred",
            "aic4j_memory_detail", "aic4j_memory_event", "aic4j_memory_external_request",
            "aic4j_memory_history_event", "aic4j_memory_history", "aic4j_memory_library_meta",
            "aic4j_memory_mount", "aic4j_memory_rule", "aic4j_memory_semantic_config",
            "aic4j_memory_task", "aic4j_memory_vector", "aic4j_retrieval_model",
            "aic4j_tool_model", "aic4j_vector_config", "aic4j_rbac_role", "aic4j_rbac_role_permission",
            "aic4j_rbac_user_role", "aic4j_rbac_tenant_grant", "aic4j_skill", "aic4j_skill_version",
            "aic4j_skill_asset", "aic4j_agent_skill", "aic4j_skill_run", "aic4j_skill_test_case",
            "aic4j_access_skill_scope", "aic4j_skill_review", "aic4j_skill_evaluation", "aic4j_graph_policy", "aic4j_tool_operation",
            "aic4j_model_route", "aic4j_tool_server", "aic4j_tool_binding", "aic4j_access_tool_scope",
            "aic4j_rag_table", "aic4j_rag_column", "aic4j_rag_cell", "aic4j_rag_import_job",
            "aic4j_rag_import_target", "aic4j_rag_ocr_checkpoint", "aic4j_rag_grant", "aic4j_rag_window");
    private static final Set<String> SYSTEM_TABLES = Set.of(
            "aic4j_tenant", "aic4j_admin_user", "aic4j_admin_session", "aic4j_memory_migration",
            "aic4j_security_audit", "aic4j_permission_catalog", "aic4j_rbac_init", "aic4j_skill_permission_init",
            "aic4j_tool_permission_init");

    /**
     * 在启动脚本完成后检查租户边界。生产服务只读元数据，不持有表结构变更权限。
     *
     * @param dataSource 业务库连接池
     * @param startup 启动策略，明确能否补齐历史表结构
     * @return 所有业务表共用的租户拦截器
     * @throws SQLException 无法读取表结构或迁移失败时中止启动
     */
    @Bean
    @DependsOn("aic4jSqlInitializer")
    public MybatisPlusInterceptor tenantInterceptor(DataSource dataSource, DatabaseStartup startup) throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            checkSchema(connection, startup.validationOnly());
        }
        MybatisPlusInterceptor result = new MybatisPlusInterceptor();
        result.addInnerInterceptor(new TenantLineInnerInterceptor(new TenantLineHandler()
        {
            /**
             * 查询并返回租户标识。
             * @return 返回当前租户标识对应的 SQL 表达式。
             */
            public Expression getTenantId() { return new LongValue(TenantContext.require()); }
            /**
             * 查询并返回租户标识字段。
             * @return 返回处理后的租户标识字段文本或标识。
             */
            public String getTenantIdColumn() { return "tenant_id"; }
            /**
             * 处理忽略表相关数据，并返回处理结果。
             * @param tableName 数据库表名。
             * @return 返回校验结果；true 表示条件满足，false 表示条件不满足。
             */
            public boolean ignoreTable(String tableName) {
                return SYSTEM_TABLES.contains(tableName.toLowerCase(Locale.ROOT));
            }
        }));
        return result;
    }

    /**
     * 先校验历史租户，再一次读取当前库的表名和字段，避免逐表往返数据库。
     * <p>
     * 新旧两条路径共用相同的检查条件。生产缺列、租户列可空或关键索引异常都拒绝启动，
     * 不给没有明确归属的旧数据自动赋值。历史租户的默认值仅在独立迁移或本地初始化使用。
     *
     * @param connection 当前应用数据库连接
     * @param validationOnly 为真时只能执行查询
     * @throws SQLException 元数据读取或显式迁移失败
     */
    void checkSchema(Connection connection, boolean validationOnly) throws SQLException {
        try (Statement statement = connection.createStatement();
                ResultSet tenant = statement.executeQuery("SELECT code FROM aic4j_tenant WHERE id=1")) {
            if (!tenant.next() || !"ailanggraph".equalsIgnoreCase(tenant.getString(1))) {
                throw new IllegalStateException("原工作区租户标识冲突，拒绝自动归属");
            }
        }
        Set<String> columns = new HashSet<>();
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery("""
                        SELECT TABLE_NAME, COLUMN_NAME, IS_NULLABLE, DATA_TYPE, COLLATION_NAME
                        FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE()
                        """)) {
            while (rows.next()) {
                String table = rows.getString(1);
                String field = rows.getString(2);
                if (!BUSINESS_TABLES.contains(table) && !SYSTEM_TABLES.contains(table)) continue;
                columns.add(table);
                columns.add(table + "." + field);
                // 两个实体仅大小写或尾空格不同时也必须分开。普通启动不得擅自重建旧表索引。
                if ("user_key".equals(field) && ("ai_memory_entry".equals(table) || "aic4j_memory_task".equals(table))
                        && !"utf8mb4_0900_bin".equals(rows.getString(5))) {
                    throw new IllegalStateException(table + ".user_key 排序规则异常，请备份后执行 --migrate");
                }
                // 租户边界必须有值。拒绝自行修改可空列或做有损类型转换。
                if ("tenant_id".equals(field) && (!"NO".equals(rows.getString(3)) || !"bigint".equals(rows.getString(4)))) {
                    throw new IllegalStateException(table + ".tenant_id 必须为 BIGINT NOT NULL，请核对历史数据");
                }
            }
        }
        for (String table : SYSTEM_TABLES) requireTable(columns, table);
        for (String table : BUSINESS_TABLES) requireTable(columns, table);
        for (String table : List.of("ai_memory_entry", "aic4j_memory_task")) {
            if (!columns.contains(table + ".user_key")) {
                throw new IllegalStateException("缺少字段 " + table + ".user_key，请核对历史实体归属与建表脚本");
            }
        }
        for (String table : BUSINESS_TABLES) {
            ensureColumn(connection, columns, validationOnly, table, "tenant_id",
                    "BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1', "
                            + "ADD INDEX idx_aic4j_tenant (tenant_id)");
        }
        ensureColumn(connection, columns, validationOnly, "aic4j_memory_semantic_config", "rerank_model_id",
                "BIGINT NULL COMMENT '重排序（Rerank）模型配置 ID；NULL=未设置'");
        ensureColumn(connection, columns, validationOnly, "aic4j_memory_mount", "default_entity_id",
                "VARCHAR(120) NULL COMMENT '百炼兼容接口默认实体 ID；NULL=请求未指定时跳过该库'");
        ensureColumn(connection, columns, validationOnly, "aic4j_kb_document", "tags_json",
                "MEDIUMTEXT NULL COMMENT '文档检索标签，JSON 数组；NULL=未设置'");
        ensureUniqueIndex(connection, validationOnly, "ai_model_config", "uk_model_provider_name", "tenant_id,provider,model");
        ensureUniqueIndex(connection, validationOnly, "aic4j_kb_settings", "uk_aic4j_kb_code", "tenant_id,knowledge_code");
        if (validationOnly) verifyTenantPermissions(connection);
    }

    /**
     * 一次只读检查所有租户的初始化标记，不按当前授权数量推断迁移状态。
     * 管理员已经撤销的技能或工具权限应当继续保持撤销。
     *
     * @param connection 当前数据库连接
     * @throws SQLException 无法读取租户权限状态
     */
    private void verifyTenantPermissions(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery("""
                        SELECT t.id FROM aic4j_tenant t
                        LEFT JOIN aic4j_rbac_init r ON t.id=r.id
                        LEFT JOIN aic4j_skill_permission_init s ON t.id=s.id
                        LEFT JOIN aic4j_tool_permission_init p ON t.id=p.id
                        WHERE r.id IS NULL OR s.id IS NULL OR p.id IS NULL LIMIT 1
                        """)) {
            if (rows.next()) throw new IllegalStateException("租户权限尚未完成初始化，请先单独执行 --migrate");
        }
    }

    /**
     * 表不存在时必须先执行与当前版本配套的建表脚本，不能直接补列。
     *
     * @param columns 当前库中可见的表名和完整列名
     * @param table 受管表名
     */
    private void requireTable(Set<String> columns, String table) {
        if (!columns.contains(table)) throw new IllegalStateException("缺少表 " + table + "，请先单独执行 --migrate");
    }

    /**
     * 只补齐未定义的列。拼接的标识符与定义全部来自上方的固定清单，不使用请求参数。
     *
     * @param connection 当前应用数据库连接
     * @param columns 已有的表名和字段名
     * @param validationOnly 生产启动只校验
     * @param table 业务表名
     * @param field 待检查的字段名
     * @param definition 包含中文注释的列定义
     * @throws SQLException 补列失败时中止迁移
     */
    private void ensureColumn(Connection connection, Set<String> columns, boolean validationOnly,
            String table, String field, String definition) throws SQLException {
        String name = table + "." + field;
        if (columns.contains(name)) return;
        if (validationOnly) throw new IllegalStateException("缺少字段 " + name + "，请先单独执行 --migrate");
        try (Statement statement = connection.createStatement()) {
            statement.execute("ALTER TABLE `" + table + "` ADD COLUMN `" + field + "` " + definition);
        }
    }

    /**
     * 检查唯一性、完整列和顺序。显式迁移时在同一条 ALTER 内替换旧索引，
     * 避免新索引因重复数据创建失败后，旧唯一约束已经被单独删除。
     *
     * @param connection 当前应用数据库连接
     * @param validationOnly 生产启动只校验
     * @param table 表名
     * @param index 租户内唯一索引名称
     * @param columns 按顺序排列的完整字段列表
     * @throws SQLException 索引检查或替换失败
     */
    private void ensureUniqueIndex(Connection connection, boolean validationOnly, String table,
            String index, String columns) throws SQLException {
        boolean present;
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX SEPARATOR ','),
                       MAX(NON_UNIQUE), COUNT(SUB_PART), COUNT(*)
                FROM information_schema.STATISTICS
                WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME=? AND INDEX_NAME=?
                """)) {
            statement.setString(1, table);
            statement.setString(2, index);
            try (ResultSet rows = statement.executeQuery()) {
                if (!rows.next()) throw new SQLException("无法核验索引 " + index);
                int count = rows.getInt(4);
                present = count > 0;
                if (columns.equals(rows.getString(1)) && rows.getInt(2) == 0 && rows.getInt(3) == 0
                        && count == columns.split(",").length) return;
            }
        }
        if (validationOnly) throw new IllegalStateException("唯一索引不匹配 " + index + "，请先单独执行 --migrate");
        String drop = present ? "DROP INDEX `" + index + "`, " : "";
        try (Statement statement = connection.createStatement()) {
            statement.execute("ALTER TABLE `" + table + "` " + drop + "ADD UNIQUE KEY `" + index + "` (" + columns + ")");
        }
    }
}
