# MySQL 数据库脚本

[初始化脚本](schema.sql) 包含本版的 76 张表和 610 个字段。[字段字典](field_dictionary.md) 按表名列出用途、字段含义、默认值和状态编码。修改字段或枚举时，请同步更新初始化脚本、相关增量脚本、注释补丁和字典。

## 初始化和升级

本地开发沿用 Spring SQL 初始化，依次执行 [正式结构](schema.sql) 和 [本地示例](demo.sql)。Maven 将 `mapper/` 中的查询复制到 classpath 下的 `database/mysql/mapper/`，由 `mybatis-plus.mapper-locations` 加载。

生产环境将迁移和服务启动分开。先在副本核实目标库、历史租户、备份和回退方案，使用部署环境注入的数据源配置，分别运行以下命令。

1. 迁移账号执行 `java -jar ai-center-langgraph4j-1.0.0.jar --migrate`。该进程不激活 `prod`，只创建缺少的表、补历史字段和索引、初始化权限及首个管理员。它不监听 HTTP，不启动后台任务或图，也不会重建示例智能体。成功后即退出。新库首次创建平台账号时，通过安全环境变量 `AIC4J_BOOTSTRAP_PASSWORD` 注入口令，或妥善保存程序生成的受限口令文件。
2. 服务账号执行 `java -jar ai-center-langgraph4j-1.0.0.jar --spring.profiles.active=prod`。保留业务读写权限，收回改表权限。即使旧配置写有 `spring.sql.init.mode=always`，生产初始化也只检查受管表、租户列、历史补列、关键唯一索引、权限和管理员。启动之后业务请求和调度照常读写。
3. 生产校验失败时停止发布并核对目标库。迁移仅由一个进程串行执行，正常完成后可重复运行。MySQL DDL 可能隐式提交，单独回滚应用不能撤销已完成的结构变更。

### 隔离演练要点

- 空库须先创建数据库。迁移和运行进程均通过 `SPRING_DATASOURCE_URL` 指向同一测试库，分别注入各自账号，核对服务端口与库名，避免连到默认的 `ai-lg4j`。初始密码至少 12 个字符，UTF-8 编码不超过 72 字节。迁移后检查默认租户、平台管理员及权限标记，确认没有演示提示词或智能体，再次迁移后行数应保持一致。
- 已有库仅在备份副本演练，先核对租户 1 确属 `aiLanggraph`，核查同租户内重复的模型和知识库编码。缺少历史归属、唯一键冲突或权限标记异常时先人工核对。迁移前后比对业务记录、权限撤销状态和历史管理员，不能用新口令覆盖既有账号。演练生产启动时使用隔离的 Redis 和文件目录，测试副本须避免调度访问外部生产服务。
- 迁移失败后检查实际已完成的语句，必要时从备份恢复。不要通过关闭生产校验来绕过缺列、缺索引或缺权限检查。

已有库请先备份数据库和主密钥。按需使用下列增量脚本补建缺少的表。它们和 `schema.sql` 都使用 `CREATE TABLE IF NOT EXISTS`，不会刷新已有表的注释。

| 功能 | 增量脚本 |
| --- | --- |
| 智能体历史对话摘录 | [upgrade_context_options.sql](upgrade_context_options.sql) |
| 完整知识条目 | [upgrade_knowledge_units.sql](upgrade_knowledge_units.sql) |
| 技能、版本、资源、挂载、授权、审核与评估 | [upgrade_skill_library.sql](upgrade_skill_library.sql) |
| 结构化知识表格、列与单元格 | [upgrade_rag_tables.sql](upgrade_rag_tables.sql) |
| 自动导入、版本目标、OCR 断点 | [upgrade_rag_import_job.sql](upgrade_rag_import_job.sql)、[upgrade_rag_import_target.sql](upgrade_rag_import_target.sql)、[upgrade_rag_ocr_checkpoint.sql](upgrade_rag_ocr_checkpoint.sql) |
| 第三方知识授权、行列范围 | [upgrade_rag_grant.sql](upgrade_rag_grant.sql)、[upgrade_rag_window.sql](upgrade_rag_window.sql) |
| 对话模型路由、工具服务、挂载、按凭据授权和初始化标记 | [upgrade_model_tools.sql](upgrade_model_tools.sql) |
| 图编排校对策略、工具确认与执行记录 | [upgrade_graph_policy.sql](upgrade_graph_policy.sql)、[upgrade_tool_operation.sql](upgrade_tool_operation.sql) |

本地初始化和独立迁移时 `TenantMybatisConfig` 会核实历史租户，按需补建租户标识、重排序模型、默认实体和文档标签字段，并将对话模型与知识库编码的唯一索引调整为租户内唯一。旧业务表新增的 `tenant_id` 默认值 1 指历史租户 `aiLanggraph`。如果 ID 1 已被其他租户占用，启动会拒绝自动归属。

### 本次模型与工具升级

先核对连接目标并备份数据库与主密钥。在要升级的库使用 `upgrade_model_tools.sql` 补建五张表。该补丁只使用 `CREATE TABLE IF NOT EXISTS`，不覆盖原有的模型、密钥、挂载和历史记录。启用自动建表时，初始化脚本也包含这五张表。已有对话配置缺少路由时沿用原直连设置。

首次迁移或本地初始化按现有智能体、图执行和接入凭据权限补齐对应的租户工具权限上限，并写入初始化标记。不会自动修改普通成员角色或为现有第三方凭据授权工具。发布前请在角色和第三方接入页分别核对。回滚应用时保留新表和原记录，确认旧版不会绕过工具授权后才恢复外部入口。

## 更新已有表的中文注释

请先确认当前版本的表和字段均已存在。只需更新字段说明时可单独执行 [字段注释补丁](upgrade_column_comments.sql)。[表注释补丁](upgrade_table_comments.sql) 仅更新表的用途说明。以下命令在 MySQL 客户端的同一连接中执行。

```sql
USE `ai-lg4j`;
SOURCE D:/code-cc/langgraph4j/database/mysql/upgrade_table_comments.sql;
SOURCE D:/code-cc/langgraph4j/database/mysql/upgrade_column_comments.sql;
```

`SOURCE` 是 MySQL 命令行客户端命令。Navicat 等工具可直接打开 SQL 文件，在选定库后一次执行整个脚本。字段补丁需要创建临时表和执行 `ALTER TABLE` 的权限。它会检查缺失字段、生成列和不支持的扩展属性，按现有类型、可空性、默认值、字符集、排序规则及自增属性重建字段定义，只修改注释不同的列。成功后 `remaining_fields` 应为 0。

DDL 会隐式提交并取得元数据锁，建议在业务低峰执行。遇到错误请立即停止脚本，断开连接并排除原因后再完整执行。

## 只读核对

隔离库回归中的 `SchemaCommentsIntegrationTest` 会核对实际表和字段、两份注释补丁及本字典，还会检查开关的 0/1 说明和默认租户的含义。它仅在指定本地随机测试库时启用。

在目标库运行下列查询。本版标准库应返回 76 张表、610 个字段，两项缺失计数均为 0。查询只检查是否含中文。核对具体含义时，可在字段字典中查找 `enabled` 的 1 和 0、`OFFLINE` 的下线含义或 `chunk_strategy` 的分片策略。

```sql
SELECT COUNT(DISTINCT t.TABLE_NAME) AS table_count,
       COUNT(*) AS column_count,
       COUNT(DISTINCT CASE WHEN t.TABLE_COMMENT NOT REGEXP '[一-龥]'
                           THEN t.TABLE_NAME END) AS missing_table_comments,
       SUM(c.COLUMN_COMMENT NOT REGEXP '[一-龥]') AS missing_column_comments
FROM information_schema.TABLES t
JOIN information_schema.COLUMNS c
  ON c.TABLE_SCHEMA = t.TABLE_SCHEMA AND c.TABLE_NAME = t.TABLE_NAME
WHERE t.TABLE_SCHEMA = DATABASE() AND t.TABLE_TYPE = 'BASE TABLE'
  AND t.TABLE_NAME REGEXP '^(ai|aic4j)_';
```
