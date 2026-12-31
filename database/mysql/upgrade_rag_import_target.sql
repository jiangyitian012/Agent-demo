-- 已有文档的新版本导入目标。仅创建新表，不修改现有文档或版本。
CREATE TABLE IF NOT EXISTS aic4j_rag_import_target (
  job_id BIGINT NOT NULL COMMENT '关联的导入任务 ID，同时作为主键',
  tenant_id BIGINT NOT NULL COMMENT '所属租户 ID，由服务端认证上下文写入',
  knowledge_id BIGINT NOT NULL COMMENT '目标知识库 ID',
  document_id BIGINT NOT NULL COMMENT '需要创建新版本的已有文档 ID',
  expected_version_id BIGINT DEFAULT NULL COMMENT '任务创建时当前发布版本 ID；NULL=当时没有发布版本',
  draft_version_id BIGINT DEFAULT NULL COMMENT '本次任务生成的草稿版本 ID；NULL=草稿尚未创建',
  PRIMARY KEY (job_id),
  UNIQUE KEY uk_rag_target_version (tenant_id, draft_version_id),
  KEY idx_rag_target_document (tenant_id, knowledge_id, document_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='RAG 已有文档版本导入目标，记录发布版本快照以检测并发变化';
