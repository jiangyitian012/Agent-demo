-- 模型接入与工具中心。仅新建扩展表，既有模型与单独挂载的工具无需迁移。
CREATE TABLE IF NOT EXISTS aic4j_model_route (
 id BIGINT NOT NULL PRIMARY KEY COMMENT '对话模型配置 ID，与 ai_model_config.id 一一对应',
 tenant_id BIGINT NOT NULL COMMENT '所属租户 ID，由服务端授权上下文提供',
 engine VARCHAR(20) NOT NULL COMMENT '调用引擎：DIRECT=直接调用厂商协议，SPRING_AI=通过 Spring AI 客户端调用',
 base_url VARCHAR(500) NOT NULL COMMENT '模型服务根地址，包含版本路径，不包含凭据和查询参数',
 enabled TINYINT(1) NOT NULL DEFAULT 1 COMMENT '路由开关：1=启用，0=停用；默认 1，缺密钥时仍不可调用',
 tools_enabled TINYINT(1) NOT NULL DEFAULT 1 COMMENT '函数调用能力：1=允许模型规划工具，0=仅使用文本规划；默认 1',
 timeout_seconds INT NOT NULL DEFAULT 90 COMMENT '单次模型请求时限，单位秒，默认 90 秒，范围 5 至 180',
 updated_at DATETIME(3) NOT NULL COMMENT '最近一次修改时间，精确到毫秒',
 INDEX idx_model_route_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='对话模型接入策略表，保存调用引擎、地址与超时策略。';

CREATE TABLE IF NOT EXISTS aic4j_tool_server (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY COMMENT '工具服务主键 ID；自动递增',
 tenant_id BIGINT NOT NULL COMMENT '所属租户 ID，由服务端授权上下文提供',
 name VARCHAR(120) NOT NULL COMMENT '租户内唯一的工具服务名称',
 description VARCHAR(500) NOT NULL COMMENT '工具服务说明；空字符串表示未填写',
 protocol VARCHAR(20) NOT NULL COMMENT '连接协议：MCP_HTTP=可流式 HTTP，MCP_SSE=传统服务器推送事件，MCP_WS=双向 WebSocket，HTTP_JSON=普通 JSON 接口，LOCAL=平台内置工具',
 endpoint_url VARCHAR(2000) NOT NULL COMMENT '服务端固定的调用地址，不含密钥；内置工具使用空字符串',
 auth_type VARCHAR(16) NOT NULL COMMENT '认证方式：NONE=无凭据，BEARER=持有者令牌，API_KEY=指定请求头携带密钥',
 auth_header VARCHAR(64) NOT NULL COMMENT 'API_KEY 认证使用的请求头名称，其他方式为空字符串',
 auth_cipher TEXT NULL COMMENT '加密保存的服务凭据，NULL=未配置',
 tools_json MEDIUMTEXT NOT NULL COMMENT '工具目录，含远端名称、说明、输入参数约束和开关；空数组表示未发现工具',
 enabled TINYINT(1) NOT NULL DEFAULT 1 COMMENT '服务开关：1=启用，0=停用；默认 1；实际调用还需通过校验并开启具体工具',
 verify_status VARCHAR(16) NOT NULL COMMENT '校验状态：UNTESTED=尚未测试，PASSED=已验证，FAILED=验证失败，MANUAL=手工登记的接口',
 verified_at DATETIME(3) NULL COMMENT '上一次连通性检测时间；NULL=从未测试',
 revision BIGINT NOT NULL DEFAULT 1 COMMENT '并发修改版本号，默认 1 表示首次保存；更新时递增，拒绝过期写入',
 created_at DATETIME(3) NOT NULL COMMENT '创建时间，精确到毫秒',
 updated_at DATETIME(3) NOT NULL COMMENT '最后修改时间，精确到毫秒',
 UNIQUE KEY uk_tool_server_name (tenant_id, name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='租户工具中心，集中管理 MCP 服务、HTTP 接口、内置工具和已审核的工具目录。';

CREATE TABLE IF NOT EXISTS aic4j_tool_binding (
 id BIGINT NOT NULL PRIMARY KEY COMMENT '对应智能体工具挂载 ID，即 aic4j_agent_plugin.id',
 tenant_id BIGINT NOT NULL COMMENT '挂载所属租户 ID，由服务端授权上下文提供',
 server_id BIGINT NOT NULL COMMENT '当前租户的工具服务 ID',
 signature CHAR(64) NOT NULL COMMENT '挂载时的服务、协议、地址、认证配置、工具名称、说明和输入约束摘要，发生变化须重新挂载',
 INDEX idx_tool_binding_server (tenant_id,server_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='智能体与工具中心的挂载关系，凭据只保存在服务端配置中。';

CREATE TABLE IF NOT EXISTS aic4j_access_tool_scope (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY COMMENT '第三方工具授权记录主键 ID；自动递增',
 tenant_id BIGINT NOT NULL COMMENT '授权所属租户 ID，由服务端授权上下文提供',
 access_key_id BIGINT NOT NULL COMMENT '具体的第三方接入凭据 ID，独立于实体共享范围',
 plugin_id BIGINT NOT NULL COMMENT '获准使用的智能体工具挂载 ID，移除挂载后授权失效',
 created_at DATETIME(3) NOT NULL COMMENT '第三方获得该工具授权的时间',
 UNIQUE KEY uk_access_tool_scope (tenant_id,access_key_id,plugin_id),
 INDEX idx_access_tool_plugin (tenant_id,plugin_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='第三方工具授权白名单，按租户、接入凭据和工具挂载逐项授权。';

CREATE TABLE IF NOT EXISTS aic4j_tool_permission_init (
 id BIGINT NOT NULL PRIMARY KEY COMMENT '已完成工具中心权限初始化的租户 ID',
 completed_at DATETIME NOT NULL COMMENT '首次初始化工具中心权限上限的时间，后续重启不再自动追加权限'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='工具中心权限迁移标记，确保租户主动撤销的授权不会在重启后恢复。';
