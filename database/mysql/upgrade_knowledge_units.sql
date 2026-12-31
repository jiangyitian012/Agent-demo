-- 增量补丁：仅新增完整知识条目表；不会修改现有文档、分片、向量或版本。
CREATE TABLE IF NOT EXISTS aic4j_kb_unit (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '完整知识条目主键 ID；自动递增',
 knowledge_id BIGINT NOT NULL COMMENT '所属知识库 ID',
 document_id BIGINT NOT NULL COMMENT '所属文档 ID',
 version_id BIGINT NOT NULL COMMENT '所属文档版本 ID；不同版本的条目相互独立',
 unit_no INT NOT NULL COMMENT '完整条目在该文档版本中的顺序，从 1 开始',
 title VARCHAR(500) NOT NULL COMMENT '完整条目的标题，例如菜品名称或合同条款标题',
 content MEDIUMTEXT NOT NULL COMMENT '完整条目正文，按原文顺序保存',
 pages_json TEXT NOT NULL COMMENT '来源 PDF 物理页码数组的 JSON；空数组表示页码未知',
 source_resource_id BIGINT COMMENT '版本使用的原始文件资源 ID；NULL=未保存关联或旧文档',
 created_at DATETIME NOT NULL COMMENT '条目创建时间',
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_kb_unit_version (tenant_id, version_id, unit_no),
 INDEX idx_aic4j_kb_unit_document (tenant_id, knowledge_id, document_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='知识文档完整条目表，关联分片并支持按租户和版本回取完整上下文。';
