-- RAG 自动导入增量补丁，只创建新表，不更改现有业务数据。

CREATE TABLE IF NOT EXISTS aic4j_rag_import_job (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '文档导入任务主键，自动递增',
  tenant_id BIGINT NOT NULL COMMENT '所属租户 ID，由服务端认证上下文写入',
  knowledge_id BIGINT NOT NULL COMMENT '目标知识库 ID',
  resource_id BIGINT NOT NULL COMMENT '已保存的原始文件资源 ID',
  version_id BIGINT DEFAULT NULL COMMENT '生成的草稿版本 ID；NULL=尚未生成',
  title VARCHAR(200) NOT NULL COMMENT '导入文件的显示标题',
  request_key VARCHAR(80) NOT NULL COMMENT '同租户和知识库范围内的请求幂等键',
  status VARCHAR(24) NOT NULL COMMENT '任务状态：QUEUED=等待，PROCESSING=解析中，INDEXING=索引中，READY=可发布，READY_WITH_WARNING=可发布但存在提示，FAILED=失败',
  stage VARCHAR(24) NOT NULL COMMENT '处理阶段：PARSE=解析，OCR=图文识别，VERIFY=校验写入，INDEX=索引，DONE=完成',
  lease_token VARCHAR(64) NOT NULL DEFAULT '' COMMENT '当前任务租约标识；默认空字符串表示无租约',
  lease_until DATETIME DEFAULT NULL COMMENT '租约到期时间；NULL=没有租约',
  retry_count INT NOT NULL DEFAULT 0 COMMENT '已发生的恢复次数；默认 0 表示尚未恢复',
  warning_text VARCHAR(500) NOT NULL DEFAULT '' COMMENT '文档质量提示；默认空字符串表示没有已发现的提示',
  last_error VARCHAR(500) NOT NULL DEFAULT '' COMMENT '面向用户的错误摘要；默认空字符串表示无错误',
  created_at DATETIME NOT NULL COMMENT '任务创建时间',
  updated_at DATETIME NOT NULL COMMENT '任务最后更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_rag_import_request (tenant_id, knowledge_id, request_key),
  KEY idx_rag_import_poll (tenant_id, status, lease_until, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='RAG 文件自动导入任务，记录租户、来源及处理状态';
