-- RAG 授权按租户、第三方凭据与发布版本隔离。未授权的自动导入资料默认不对第三方开放。
CREATE TABLE IF NOT EXISTS aic4j_rag_grant (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '版本授权记录主键，自动递增',
  tenant_id BIGINT NOT NULL COMMENT '所属租户 ID，由服务端可信身份写入',
  key_id BIGINT NOT NULL COMMENT '第三方接入凭据 ID，不使用共享身份空间代替',
  version_id BIGINT NOT NULL COMMENT '授权的文档版本 ID，新版本须重新授权',
  allow_text TINYINT(1) NOT NULL DEFAULT 0 COMMENT '全文召回权限，包含可能敏感的表格原文：0=禁止，1=允许，默认禁止',
  allow_stats TINYINT(1) NOT NULL DEFAULT 0 COMMENT '全表统计权限：0=禁止，1=允许，默认禁止，不包含明细权限',
  updated_by BIGINT NOT NULL COMMENT '最近操作的租户成员账号 ID',
  updated_at DATETIME(6) NOT NULL COMMENT '授权最近修改时间，精确至微秒',
  PRIMARY KEY (id),
  UNIQUE KEY uk_rag_grant (tenant_id, key_id, version_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='第三方自动导入资料授权，正文和统计分别授予，未配置时均禁止';
