-- 独立行列授权。没有记录时禁止第三方结构化明细，旧版全文及统计授权按原规则运行。
CREATE TABLE IF NOT EXISTS aic4j_rag_window (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '行列授权主键，自增',
  tenant_id BIGINT NOT NULL COMMENT '可信租户编号，禁止客户端指定',
  key_id BIGINT NOT NULL COMMENT '接入凭据编号，不共享其他凭据的权限',
  version_id BIGINT NOT NULL COMMENT '发布版本编号，发布新版本后须重新设置',
  table_id BIGINT NOT NULL COMMENT '本版本内唯一获准访问的表格编号',
  first_row INT NOT NULL COMMENT '授权起始原始行号，包含本行，不得包含表头',
  last_row INT NOT NULL COMMENT '授权结束原始行号，包含本行，空白行不计入快照',
  row_count INT NOT NULL COMMENT '授权时核对的有效数据行数，读取时必须一致',
  column_list VARCHAR(5376) NOT NULL COMMENT '允许读取和计算的字段编号，英文逗号分隔，禁止空集合',
  allow_rows TINYINT(1) NOT NULL DEFAULT 0 COMMENT '投影明细权限，0=禁止，1=允许，默认禁止',
  allow_stats TINYINT(1) NOT NULL DEFAULT 0 COMMENT '授权行列内统计，0=禁止，1=允许，默认禁止',
  allow_group TINYINT(1) NOT NULL DEFAULT 0 COMMENT '分组统计，0=禁止，1=允许，默认禁止且必须先开统计',
  PRIMARY KEY (id),
  UNIQUE KEY uk_rag_window (tenant_id,key_id,version_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='第三方表格授权范围，与整版全文和整版统计互斥，更新人及时间见版本授权表';
