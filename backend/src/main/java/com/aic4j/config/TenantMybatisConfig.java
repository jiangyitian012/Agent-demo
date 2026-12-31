package com.aic4j.config;

import com.aic4j.security.TenantContext;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.handler.TenantLineHandler;
import com.baomidou.mybatisplus.extension.plugins.inner.TenantLineInnerInterceptor;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import javax.sql.DataSource;
import net.sf.jsqlparser.expression.Expression;
import net.sf.jsqlparser.expression.LongValue;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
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
            "aic4j_model_route", "aic4j_tool_server", "aic4j_tool_binding", "aic4j_access_tool_scope");
    private static final Set<String> SYSTEM_TABLES = Set.of(
            "aic4j_tenant", "aic4j_admin_user", "aic4j_admin_session", "aic4j_memory_migration",
            "aic4j_security_audit", "aic4j_permission_catalog", "aic4j_rbac_init", "aic4j_skill_permission_init",
            "aic4j_tool_permission_init");

    /**
     * 处理租户拦截器相关数据，并返回处理结果。
     * @param dataSource 数据库连接池。
     * @return 返回已注册租户行级隔离规则的 MyBatis-Plus 拦截器。
     * @throws Exception 数据处理、模型调用或外部依赖执行失败时抛出。
     */
    @Bean
    @DependsOnDatabaseInitialization
    public MybatisPlusInterceptor tenantInterceptor(DataSource dataSource) throws Exception {
        upgradeExistingTables(dataSource);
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
     * 补齐旧库缺失的租户、记忆和知识库字段，并将唯一索引调整为租户内唯一。
     * <p>
     * 先核实历史租户，再为缺列的表写入与初始化脚本一致的字段说明。
     * 已存在的列保留原定义，存量注释由 upgrade_column_comments.sql 单独更新。
     *
     * @param dataSource 当前应用数据源。
     * @throws Exception 历史租户归属冲突或表结构升级失败时中止启动。
     */
    private void upgradeExistingTables(DataSource dataSource) throws Exception {
        try (Connection connection = dataSource.getConnection()) {
            try (Statement statement = connection.createStatement();
                    ResultSet tenant = statement.executeQuery("SELECT code FROM aic4j_tenant WHERE id=1")) {
                if (!tenant.next() || !"ailanggraph".equalsIgnoreCase(tenant.getString(1)))
                    throw new IllegalStateException("原工作区租户标识冲突，拒绝自动归属");
            }
            DatabaseMetaData metadata = connection.getMetaData();
            for (String table : BUSINESS_TABLES) {
                boolean present;
                try (ResultSet columns = metadata.getColumns(connection.getCatalog(), null, table, "tenant_id")) {
                    present = columns.next();
                }
                if (!present) {
                    // 旧表没有租户标识，默认值 1 只用于接收原 aiLanggraph 工作区的数据。
                    try (Statement statement = connection.createStatement()) {
                        statement.execute("ALTER TABLE `" + table
                                + "` ADD COLUMN tenant_id BIGINT NOT NULL DEFAULT 1 "
                                + "COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1', "
                                + "ADD INDEX idx_aic4j_tenant (tenant_id)");
                    }
                }
            }
            // 只为旧记忆库配置增加可空字段，不修改既有记录或向量。
            boolean hasRerank;
            try (ResultSet columns = metadata.getColumns(connection.getCatalog(), null,
                    "aic4j_memory_semantic_config", "rerank_model_id")) { hasRerank = columns.next(); }
            if (!hasRerank) {
                try (Statement statement = connection.createStatement()) {
                    statement.execute("ALTER TABLE aic4j_memory_semantic_config ADD COLUMN rerank_model_id BIGINT NULL "
                            + "COMMENT '重排序（Rerank）模型配置 ID；NULL=未设置'");
                } catch (java.sql.SQLException error) {
                    // 多实例同时升级时，仅在另一实例已添加同一列的情况下继续。
                    try (ResultSet columns = metadata.getColumns(connection.getCatalog(), null,
                            "aic4j_memory_semantic_config", "rerank_model_id")) {
                        if (!columns.next()) throw error;
                    }
                }
            }
            // 仅增加可空默认实体配置；旧挂载和已有记忆不会被重写。
            boolean hasDefaultEntity;
            try (ResultSet columns = metadata.getColumns(connection.getCatalog(), null,
                    "aic4j_memory_mount", "default_entity_id")) { hasDefaultEntity = columns.next(); }
            if (!hasDefaultEntity) {
                try (Statement statement = connection.createStatement()) {
                    statement.execute("ALTER TABLE aic4j_memory_mount ADD COLUMN default_entity_id VARCHAR(120) NULL "
                            + "COMMENT '百炼兼容接口默认实体 ID；NULL=请求未指定时跳过该库'");
                } catch (java.sql.SQLException error) {
                    try (ResultSet columns = metadata.getColumns(connection.getCatalog(), null,
                            "aic4j_memory_mount", "default_entity_id")) {
                        if (!columns.next()) throw error;
                    }
                }
            }
            // 只增加可空标签列，保留现有文档与版本。
            boolean hasDocumentTags;
            try (ResultSet columns = metadata.getColumns(connection.getCatalog(), null,
                    "aic4j_kb_document", "tags_json")) { hasDocumentTags = columns.next(); }
            if (!hasDocumentTags) {
                try (Statement statement = connection.createStatement()) {
                    statement.execute("ALTER TABLE aic4j_kb_document ADD COLUMN tags_json MEDIUMTEXT NULL "
                            + "COMMENT '文档检索标签，JSON 数组；NULL=未设置'");
                } catch (java.sql.SQLException error) {
                    try (ResultSet columns = metadata.getColumns(connection.getCatalog(), null,
                            "aic4j_kb_document", "tags_json")) {
                        if (!columns.next()) throw error;
                    }
                }
            }
            updateUniqueIndex(connection, "ai_model_config", "uk_model_provider_name", "tenant_id,provider,model");
            updateUniqueIndex(connection, "aic4j_kb_settings", "uk_aic4j_kb_code", "tenant_id,knowledge_code");
        }
    }

    /**
     * 更新唯一索引并返回处理结果。
     * @param connection 数据库连接。
     * @param table 数据库表名。
     * @param index 字段序号。
     * @param columns 数据库字段列表。
     * @throws Exception 数据处理、模型调用或外部依赖执行失败时抛出。
     */
    private void updateUniqueIndex(Connection connection, String table, String index, String columns) throws Exception {
        String actual = "";
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX SEPARATOR ',') "
                        + "FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME=? AND INDEX_NAME=?")) {
            statement.setString(1, table); statement.setString(2, index);
            try (ResultSet result = statement.executeQuery()) {
                if (result.next() && result.getString(1) != null) actual = result.getString(1);
            }
        }
        if (columns.equals(actual)) return;
        try (Statement statement = connection.createStatement()) {
            if (!actual.isEmpty()) statement.execute("ALTER TABLE `" + table + "` DROP INDEX `" + index + "`");
            statement.execute("ALTER TABLE `" + table + "` ADD UNIQUE KEY `" + index + "` (" + columns + ")");
        }
    }
}
