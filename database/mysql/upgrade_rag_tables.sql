-- RAG 结构化表格增量补丁。仅创建新表，不修改、删除或迁移既有记录。
-- 租户 ID 必须由服务端可信上下文写入，不能使用固定默认租户。
CREATE TABLE IF NOT EXISTS aic4j_rag_table (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '结构化表格主键，自动递增',
  tenant_id BIGINT NOT NULL COMMENT '所属租户 ID，由服务端认证上下文写入',
  knowledge_id BIGINT NOT NULL COMMENT '所属知识库 ID',
  document_id BIGINT NOT NULL COMMENT '所属文档 ID',
  version_id BIGINT NOT NULL COMMENT '所属文档版本 ID',
  sheet_name VARCHAR(255) NOT NULL COMMENT '原始工作表名称或文档表格的来源名称',
  sheet_index INT NOT NULL COMMENT '原始工作表或文档表格序号，从 0 开始',
  header_row INT NOT NULL COMMENT '候选表头的原始行号，从 1 开始',
  row_count INT NOT NULL DEFAULT 0 COMMENT '已读取的数据行数，Excel 跳过全空行；默认 0 表示尚无数据行',
  column_count INT NOT NULL DEFAULT 0 COMMENT '候选表头范围内的列数；默认 0 表示尚无列',
  complete TINYINT(1) NOT NULL DEFAULT 0 COMMENT '解析状态：0=尚未完整读取，1=已完整读取；默认 0',
  complex_header TINYINT(1) NOT NULL DEFAULT 0 COMMENT '结构可靠性：0=未检测到不确定结构，1=包含合并或图片等不确定结构；默认 0',
  hidden_sheet TINYINT(1) NOT NULL DEFAULT 0 COMMENT '工作表可见性：0=可见，1=隐藏；默认 0',
  created_at DATETIME NOT NULL COMMENT '创建时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_rag_table_sheet (tenant_id, version_id, sheet_index),
  KEY idx_rag_table_knowledge (tenant_id, knowledge_id, version_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='RAG 结构化表格，记录文档来源、版本和解析状态';

CREATE TABLE IF NOT EXISTS aic4j_rag_column (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '结构化表格列主键，自动递增',
  tenant_id BIGINT NOT NULL COMMENT '所属租户 ID，由服务端认证上下文写入',
  table_id BIGINT NOT NULL COMMENT '所属结构化表格 ID',
  source_column INT NOT NULL COMMENT '原始列号，从 1 开始',
  header_text VARCHAR(1024) NOT NULL COMMENT '原始表头文本，空字符串表示表头为空',
  reliable TINYINT(1) NOT NULL DEFAULT 1 COMMENT '精确匹配可靠性：0=存在不确定内容，1=当前值可直接匹配；默认 1',
  PRIMARY KEY (id),
  UNIQUE KEY uk_rag_column_source (tenant_id, table_id, source_column),
  KEY idx_rag_column_table (tenant_id, table_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='RAG 结构化表格列，保留原始列号及表头';

CREATE TABLE IF NOT EXISTS aic4j_rag_cell (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '结构化表格单元格主键，自动递增',
  tenant_id BIGINT NOT NULL COMMENT '所属租户 ID，由服务端认证上下文写入',
  table_id BIGINT NOT NULL COMMENT '所属结构化表格 ID',
  column_id BIGINT NOT NULL COMMENT '所属表格列 ID',
  source_row INT NOT NULL COMMENT '原始行号，从 1 开始',
  source_column INT NOT NULL COMMENT '原始列号，从 1 开始',
  value_type VARCHAR(16) NOT NULL COMMENT '值类型：MISSING=缺失，EMPTY=空值，TEXT=文本，NUMBER=数值，DATETIME=日期，BOOLEAN=布尔，ERROR=错误',
  raw_value MEDIUMTEXT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL COMMENT '单元格原始内容；空字符串表示原值为空或不可读取',
  display_value MEDIUMTEXT NOT NULL COMMENT '按照源文档格式生成的显示值',
  number_value VARCHAR(128) DEFAULT NULL COMMENT '可靠数值的十进制文本；NULL=没有可用数值',
  date_value DATETIME(6) DEFAULT NULL COMMENT '可靠的日期时间；NULL=没有可用日期',
  formula_text TEXT NOT NULL COMMENT '原始公式；空字符串表示单元格不是公式',
  reliable TINYINT(1) NOT NULL DEFAULT 1 COMMENT '值可靠性：0=公式、错误或精度不确定，1=可直接匹配；默认 1',
  hidden_row TINYINT(1) NOT NULL DEFAULT 0 COMMENT '行可见性：0=可见，1=隐藏；默认 0',
  PRIMARY KEY (id),
  UNIQUE KEY uk_rag_cell_position (tenant_id, table_id, source_row, source_column),
  KEY idx_rag_cell_query (tenant_id, table_id, column_id, reliable, source_row)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='RAG 结构化表格单元格，保留原始行列和值';
