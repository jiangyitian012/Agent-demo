# Milvus 向量存储

Milvus 不使用 MySQL 式 SQL DDL。此项目通过 Milvus REST API 创建 collection、向量字段和索引，再执行写入与检索；相关实现位于 `backend/src/main/java/com/aic4j/service/impl/knowledge/KnowledgeManagementServiceImpl.java`。

因此这里不伪造 SQL 文件；collection 名称、字段维度和索引参数由知识库配置及运行时代码生成。
