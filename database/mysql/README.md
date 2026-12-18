# MySQL 数据库脚本

- `schema.sql`：新建项目表并安全补齐演示基础数据；34 张表均带中文表级 `COMMENT`。
- `upgrade_table_comments.sql`：为已经创建的表补充同一组中文表注释，只变更表注释元数据。
- `mapper/`：MyBatis Mapper XML 查询。Maven 会将其复制到应用 classpath 的 `database/mysql/mapper/`。

后端通过 `spring.sql.init.schema-locations` 加载建表脚本，通过 `mybatis-plus.mapper-locations` 加载 Mapper XML。
