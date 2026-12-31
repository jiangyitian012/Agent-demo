-- 新环境选用默认库名时，由建库账号单独执行。已有库不会被清空或更改默认排序规则。
-- 自定义库名请修改下方标识符，同时设置 SPRING_DATASOURCE_URL。此脚本不切换当前连接的目标库。
-- 要求 MySQL 支持 utf8mb4_0900_bin。建表、升级和权限初始化由同版本应用的 --migrate 完成。
CREATE DATABASE IF NOT EXISTS `ai-lg4j` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
