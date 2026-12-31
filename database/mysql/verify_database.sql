-- 迁移后只读核对，先在客户端选择目标库。脚本不会查询业务内容、口令或密钥。
-- 标准空库应有 76 张表和 610 列。非 InnoDB 表、缺中文表注释及缺中文字段注释均为 0。
-- 额外建有同前缀表或自定义字段时，需按版本字典另行核对数量。
SELECT DATABASE() AS target_database, VERSION() AS mysql_version,
       COUNT(DISTINCT t.TABLE_NAME) AS table_count, COUNT(*) AS column_count,
       COUNT(DISTINCT CASE WHEN t.ENGINE <> 'InnoDB' THEN t.TABLE_NAME END) AS other_engines,
       COUNT(DISTINCT CASE WHEN t.TABLE_COMMENT NOT REGEXP '[一-龥]' THEN t.TABLE_NAME END) AS missing_table_comments,
       COALESCE(SUM(c.COLUMN_COMMENT NOT REGEXP '[一-龥]'), 0) AS missing_column_comments
  FROM information_schema.TABLES t
  JOIN information_schema.COLUMNS c ON c.TABLE_SCHEMA = t.TABLE_SCHEMA AND c.TABLE_NAME = t.TABLE_NAME
 WHERE t.TABLE_SCHEMA = DATABASE() AND t.TABLE_TYPE = 'BASE TABLE' AND t.TABLE_NAME REGEXP '^(ai|aic4j)_';

-- 标准库应有 76 个主键、28 个额外唯一索引、82 个普通索引。两个租户内唯一约束必须都有效。
WITH idx AS (
    SELECT TABLE_NAME, INDEX_NAME, MAX(NON_UNIQUE) AS ordinary, COUNT(SUB_PART) AS prefixes,
           COUNT(*) AS parts, GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX) AS fields
      FROM information_schema.STATISTICS
     WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME REGEXP '^(ai|aic4j)_'
     GROUP BY TABLE_NAME, INDEX_NAME
)
SELECT SUM(INDEX_NAME = 'PRIMARY') AS primary_keys,
       SUM(INDEX_NAME <> 'PRIMARY' AND ordinary = 0) AS other_unique_keys,
       SUM(ordinary = 1) AS ordinary_keys,
       SUM(ordinary = 0 AND prefixes = 0 AND
           ((TABLE_NAME = 'ai_model_config' AND INDEX_NAME = 'uk_model_provider_name'
             AND parts = 3 AND fields = 'tenant_id,provider,model')
         OR (TABLE_NAME = 'aic4j_kb_settings' AND INDEX_NAME = 'uk_aic4j_kb_code'
             AND parts = 2 AND fields = 'tenant_id,knowledge_code'))) AS valid_tenant_unique_keys
  FROM idx;

-- 两个长期记忆实体字段和一个表格原值字段必须精确匹配，合格列数为 3。
SELECT COUNT(*) AS exact_match_columns
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND COLLATION_NAME = 'utf8mb4_0900_bin'
   AND ((TABLE_NAME IN ('ai_memory_entry', 'aic4j_memory_task') AND COLUMN_NAME = 'user_key')
     OR (TABLE_NAME = 'aic4j_rag_cell' AND COLUMN_NAME = 'raw_value'));

-- 默认租户应为 1，启用的平台管理员至少 1 个，当前版本权限目录共 57 项，缺少初始化标记的租户应为 0。
-- 只检查初始化是否完成，不用实际授权条数判断是否需要重新授权。
SELECT (SELECT COUNT(*) FROM aic4j_tenant WHERE id = 1 AND LOWER(code) = 'ailanggraph') AS default_tenant,
       (SELECT COUNT(*) FROM aic4j_admin_user WHERE tenant_id = 0 AND role_name = 'PLATFORM_ADMIN' AND enabled = 1) AS active_admins,
       (SELECT COUNT(*) FROM aic4j_permission_catalog) AS permission_count,
       COUNT(*) AS uninitialized_tenants
  FROM aic4j_tenant t
  LEFT JOIN aic4j_rbac_init r ON t.id = r.id
  LEFT JOIN aic4j_skill_permission_init s ON t.id = s.id
  LEFT JOIN aic4j_tool_permission_init p ON t.id = p.id
 WHERE r.id IS NULL OR s.id IS NULL OR p.id IS NULL;
