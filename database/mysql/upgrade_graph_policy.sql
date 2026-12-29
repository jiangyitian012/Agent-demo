-- 仅新建策略表。原智能体没有行时仍按命中知识才校对，首次主动保存后才插入。
CREATE TABLE IF NOT EXISTS aic4j_graph_policy (
    id BIGINT NOT NULL PRIMARY KEY COMMENT '关联的智能体 ID，沿用智能体主键',
    tenant_id BIGINT NOT NULL COMMENT '所属租户 ID，由当前授权上下文提供',
    review_mode VARCHAR(16) NOT NULL DEFAULT 'EVIDENCE' COMMENT '回答校对策略，EVIDENCE=有知识证据时校对（默认），ALWAYS=始终校对，OFF=不额外调用模型校对',
    INDEX idx_graph_policy_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='智能体图流程策略，控制回答是否经过模型校对';
