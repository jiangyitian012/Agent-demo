-- 早期版本的 user_key 继承表排序规则，可能把大小写、重音或尾部空格不同的实体视为相同。
-- 在同一连接中先选择目标库。请先备份并暂停相关写入，DDL 会隐式提交，可能重建表或索引。
-- 仅调整两列的比较规则并保留标准说明，不转换字符集，不修改实体值。中断后可核对再重跑。
SET NAMES utf8mb4;

-- 两列必须同时符合历史定义。遇到缺表、长度变化、自定义默认值等情况，两个 ALTER 都不执行。
SET @aic4j_identity_ok = 0;
SELECT COUNT(*) = 2,
       MAX(c.TABLE_NAME = 'ai_memory_entry' AND c.COLLATION_NAME <> 'utf8mb4_0900_bin'),
       MAX(c.TABLE_NAME = 'aic4j_memory_task' AND c.COLLATION_NAME <> 'utf8mb4_0900_bin')
  INTO @aic4j_identity_ok, @aic4j_entry_needs_bin, @aic4j_task_needs_bin
  FROM information_schema.COLUMNS c
  JOIN information_schema.TABLES t ON t.TABLE_SCHEMA = c.TABLE_SCHEMA AND t.TABLE_NAME = c.TABLE_NAME
 WHERE c.TABLE_SCHEMA = DATABASE() AND t.TABLE_TYPE = 'BASE TABLE'
   AND CAST(c.TABLE_NAME AS BINARY) IN ('ai_memory_entry', 'aic4j_memory_task')
   AND c.COLUMN_NAME = 'user_key' AND c.DATA_TYPE = 'varchar' AND c.CHARACTER_MAXIMUM_LENGTH = 120
   AND c.CHARACTER_SET_NAME = 'utf8mb4' AND c.IS_NULLABLE = 'NO' AND c.COLUMN_DEFAULT IS NULL
   AND c.EXTRA = '' AND c.GENERATION_EXPRESSION = ''
   AND EXISTS (SELECT 1 FROM information_schema.COLLATIONS WHERE COLLATION_NAME = 'utf8mb4_0900_bin');

-- 预检失败时明确报错。即使客户端选择遇错继续，后续两条语句仍分别受预检结果约束。
SET @aic4j_identity_sql = IF(@aic4j_identity_ok, 'DO 0',
    'SELECT `aic4j_identity_precheck_failed_verify_database_user_key_and_collation`');
PREPARE aic4j_identity_stmt FROM @aic4j_identity_sql;
EXECUTE aic4j_identity_stmt;
DEALLOCATE PREPARE aic4j_identity_stmt;

SET @aic4j_identity_def = ' MODIFY COLUMN user_key VARCHAR(120) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL COMMENT ''记忆所属实体标识，第三方调用时为隔离后的内部用户标识''';
SET @aic4j_identity_sql = IF(@aic4j_identity_ok AND @aic4j_entry_needs_bin,
    CONCAT('ALTER TABLE ai_memory_entry', @aic4j_identity_def), 'DO 0');
PREPARE aic4j_identity_stmt FROM @aic4j_identity_sql;
EXECUTE aic4j_identity_stmt;
DEALLOCATE PREPARE aic4j_identity_stmt;

SET @aic4j_identity_sql = IF(@aic4j_identity_ok AND @aic4j_task_needs_bin,
    CONCAT('ALTER TABLE aic4j_memory_task', @aic4j_identity_def), 'DO 0');
PREPARE aic4j_identity_stmt FROM @aic4j_identity_sql;
EXECUTE aic4j_identity_stmt;
DEALLOCATE PREPARE aic4j_identity_stmt;
