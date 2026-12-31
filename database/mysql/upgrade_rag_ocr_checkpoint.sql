-- 仅创建自动导入的局部 OCR 断点，不修改任何历史文件、租户或知识版本。
CREATE TABLE IF NOT EXISTS aic4j_rag_ocr_checkpoint (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT 'OCR 断点主键，自动递增',
  tenant_id BIGINT NOT NULL COMMENT '所属租户 ID，从后台任务上下文获取',
  job_id BIGINT NOT NULL COMMENT '自动导入任务 ID，仅在本次任务重试时复用',
  image_hash CHAR(64) NOT NULL COMMENT '图片内容 SHA-256 十六进制摘要，同一任务内定位相同图像',
  engine_version VARCHAR(40) NOT NULL COMMENT '本地识别模型及预处理版本，版本变化后重新识别',
  recognized_text MEDIUMTEXT NOT NULL COMMENT '已确认完成的图片识别文本，空文本表示没有检测到文字',
  created_at DATETIME NOT NULL COMMENT '断点写入时间，任务提交后删除临时识别数据',
  PRIMARY KEY (id),
  UNIQUE KEY uk_rag_ocr_unit (tenant_id, job_id, image_hash, engine_version)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='自动文档导入的局部 OCR 恢复断点';
