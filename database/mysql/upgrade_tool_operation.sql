-- 新增对话工具动作账本。保持已存在工具、技能、会话及记忆数据不变。
CREATE TABLE IF NOT EXISTS aic4j_tool_operation (
    operation_id CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '动作摘要，绑定主体、轮次、工具配置与最终参数。同一轮重复动作沿用相同 ID',
    tenant_id BIGINT NOT NULL COMMENT '服务端认证的租户 ID，由租户拦截器写入，禁止使用调用方传入值',
    agent_id BIGINT NOT NULL COMMENT '本次对话使用的智能体 ID',
    scope_hash CHAR(64) NOT NULL COMMENT '租户、调用方、实体、智能体、会话与轮次的 SHA-256 摘要，不保存原始用户标识',
    tool_id VARCHAR(128) NOT NULL COMMENT '工具挂载编码，skill_run_script 表示经授权的技能脚本',
    token_hash CHAR(64) NOT NULL COMMENT '一次性确认凭据的 SHA-256 摘要，防止确认其他动作或复用旧授权',
    status VARCHAR(16) NOT NULL COMMENT 'WAITING=等待确认，RUNNING=已领取执行权，SUCCESS=成功，UNKNOWN=结果未知须核对，CANCELLED=已取消，EXPIRED=授权已过期',
    result_cipher MEDIUMTEXT NULL COMMENT '成功后可重用的加密工具结果，NULL 表示无已确认结果',
    expires_at DATETIME(3) NOT NULL COMMENT '确认凭据失效的 UTC 时间，过期后不再领取执行权',
    created_at DATETIME(3) NOT NULL COMMENT '创建待确认动作的 UTC 时间',
    updated_at DATETIME(3) NOT NULL COMMENT '最后一次状态变更的 UTC 时间',
    PRIMARY KEY (operation_id),
    KEY idx_tool_operation_scope (tenant_id, agent_id, scope_hash),
    KEY idx_tool_operation_status (tenant_id, status, expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='智能体外部工具及技能脚本执行账本，跨检查点恢复时防止重复执行';
