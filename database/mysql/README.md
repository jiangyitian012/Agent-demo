# MySQL 数据库脚本

- `schema.sql`：新建项目表并安全补齐演示基础数据；表和字段包含中文说明，状态编码及默认值在字段注释中解释。
- `upgrade_context_options.sql`：为已有安装安全补建智能体上下文选项表；不会修改现有记录。
- 启动时 `TenantMybatisConfig` 检查业务表并补充 `tenant_id`，旧数据默认归属 `aiLanggraph`（ID 1）；对话模型和知识库编码的唯一索引改为租户内唯一。升级前请按常规备份数据库与主密钥，升级不会删除记录。若发现 ID 1 已被其他租户占用，启动会拒绝自动归属。
- `upgrade_table_comments.sql`：为已经创建的表补充同一组中文表注释，只变更表注释元数据。
- `upgrade_column_comments.sql`：为现有数据库补充字段中文注释，执行前读取现有字段定义，保留类型、默认值、字符集、排序规则及自增属性；只对注释不同的字段执行变更，可重复执行。
- `field_dictionary.md`：字段中文说明和状态编码字典；字段或枚举变更时应同步维护建表脚本、升级补丁和字典。
- `mapper/`：MyBatis Mapper XML 查询。Maven 会将其复制到应用 classpath 的 `database/mysql/mapper/`。

后端通过 `spring.sql.init.schema-locations` 加载建表脚本，通过 `mybatis-plus.mapper-locations` 加载 Mapper XML。

升级已有数据库时，请先备份，并确认项目表结构已经完成当前版本的升级。在 MySQL 客户端的**同一连接**中选择目标库后执行整个脚本，例如：

```sql
USE `ai-lg4j`;
SOURCE D:/code-cc/langgraph4j/database/mysql/upgrade_column_comments.sql;
```

`SOURCE` 是 MySQL 命令行客户端命令；Navicat 等工具可直接打开 SQL 文件，在选定库后一次执行全部内容。脚本需要创建临时表和执行 `ALTER TABLE` 的权限；预检查发现字段缺失、生成列或不支持的字段扩展属性时会在修改前报错。补丁使用在线 DDL，但仍需取得短暂的元数据锁，建议在业务低峰执行；MySQL DDL 会隐式提交，遇到错误请先断开重连、排除原因后再执行整个补丁。成功后 `remaining_fields` 应为 0。
# 技能库增量表

`upgrade_skill_library.sql` 只创建技能、版本、资源、挂载、第三方授权、审计和测试等新表；每个表和字段都带中文注释，状态值和默认值也在字段说明中列出。

## 图编排及工具确认

现有库可依次执行 `upgrade_graph_policy.sql` 和 `upgrade_tool_operation.sql`，只增加两张表。完整建库脚本已包含这两张表。
