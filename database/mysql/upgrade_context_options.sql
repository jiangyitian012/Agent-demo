-- 仅补充智能体上下文选项表；已有智能体和会话数据保持不变。
CREATE TABLE IF NOT EXISTS aic4j_agent_context_options (
 id BIGINT PRIMARY KEY COMMENT '关联的智能体 ID', archive_enabled BOOLEAN NOT NULL DEFAULT FALSE COMMENT '较早对话摘录开关：1=开启，0=关闭；默认 0',
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='智能体上下文选项表，保存较早对话摘录开关。';
