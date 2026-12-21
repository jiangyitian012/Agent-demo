-- 所有表属于独立的 ai-lg4j 数据库。
CREATE TABLE IF NOT EXISTS ai_prompt (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '提示词模板主键 ID；自动递增', name VARCHAR(120) NOT NULL COMMENT '提示词模板名称',
 content TEXT NOT NULL COMMENT '提示词模板正文，可包含约定的变量', description VARCHAR(500) COMMENT '说明和描述；NULL=未设置',
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) DEFAULT CHARSET=utf8mb4 COMMENT='提示词模板表，保存提示词正文、名称和使用说明。';
CREATE TABLE IF NOT EXISTS ai_knowledge (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '知识库主键 ID；自动递增', name VARCHAR(120) NOT NULL COMMENT '知识库名称',
 description VARCHAR(500) COMMENT '说明和描述；NULL=未设置',
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) DEFAULT CHARSET=utf8mb4 COMMENT='知识库基础信息表，保存知识库名称和描述。';
CREATE TABLE IF NOT EXISTS ai_document (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '知识文档主键 ID；自动递增', knowledge_id BIGINT NOT NULL COMMENT '关联的知识库 ID',
 name VARCHAR(200) NOT NULL COMMENT '知识文档名称', content MEDIUMTEXT NOT NULL COMMENT '知识文档原始文本内容',
 INDEX idx_document_knowledge (knowledge_id),
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) DEFAULT CHARSET=utf8mb4 COMMENT='知识文档表，保存文档正文及所属知识库。';
CREATE TABLE IF NOT EXISTS ai_memory_library (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '记忆库主键 ID；自动递增', name VARCHAR(120) NOT NULL COMMENT '记忆库名称',
 description VARCHAR(500) COMMENT '说明和描述；NULL=未设置',
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) DEFAULT CHARSET=utf8mb4 COMMENT='记忆库基础信息表，保存记忆库名称和描述。';
CREATE TABLE IF NOT EXISTS ai_memory_entry (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '记忆条目主键 ID；自动递增', library_id BIGINT NOT NULL COMMENT '关联的记忆库 ID',
 user_key VARCHAR(120) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL COMMENT '记忆所属实体标识，第三方调用时为隔离后的内部用户标识', content TEXT NOT NULL COMMENT '长期记忆的文本内容',
 INDEX idx_memory_user (library_id, user_key),
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) DEFAULT CHARSET=utf8mb4 COMMENT='长期记忆条目表，按记忆库和用户标识保存记忆内容。';
CREATE TABLE IF NOT EXISTS ai_agent (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '智能体主键 ID；自动递增', name VARCHAR(120) NOT NULL COMMENT '智能体名称',
 description VARCHAR(500) COMMENT '说明和描述；NULL=未设置', provider VARCHAR(30) NOT NULL COMMENT '模型服务商编码：DEMO=本地演示，DEEPSEEK=深度求索，GLM=智谱，BAILIAN=阿里云百炼',
 model VARCHAR(120) NOT NULL COMMENT '厂商提供的模型标识或名称', prompt_id BIGINT COMMENT '绑定的提示词模板 ID；NULL=未设置', knowledge_id BIGINT COMMENT '关联的知识库 ID；NULL=未设置', memory_library_id BIGINT COMMENT '智能体绑定的默认记忆库 ID；NULL=未设置',
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) DEFAULT CHARSET=utf8mb4 COMMENT='智能体配置表，保存模型、提示词、知识库和记忆库绑定。';
CREATE TABLE IF NOT EXISTS aic4j_agent_plugin (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '智能体工具配置主键 ID；自动递增',
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；默认 1',
 agent_id BIGINT NOT NULL COMMENT '挂载工具的智能体 ID',
 tool_id VARCHAR(64) NOT NULL COMMENT '第三方请求使用的工具 ID',
 name VARCHAR(120) NOT NULL COMMENT '工具名称',
 description VARCHAR(1000) NOT NULL COMMENT '供模型判断使用时机的工具说明',
 protocol VARCHAR(32) NOT NULL COMMENT '工具协议：HTTP_JSON=JSON 接口，MCP_HTTP=可流式 HTTP MCP',
 endpoint_url VARCHAR(2000) NOT NULL COMMENT '管理员配置的工具服务地址',
 remote_name VARCHAR(120) COMMENT 'MCP 服务中的工具名称；HTTP_JSON 时为空',
 schema_json MEDIUMTEXT NOT NULL COMMENT '工具输入 JSON Schema',
 auth_cipher MEDIUMTEXT COMMENT '工具 Bearer 凭据密文；NULL=无凭据',
 enabled TINYINT NOT NULL DEFAULT 1 COMMENT '是否启用：1=启用，0=停用；默认 1',
 created_at DATETIME NOT NULL COMMENT '创建时间', updated_at DATETIME NOT NULL COMMENT '最后更新时间',
 UNIQUE KEY uk_aic4j_agent_plugin (tenant_id,agent_id,tool_id), INDEX idx_aic4j_tenant (tenant_id)
) DEFAULT CHARSET=utf8mb4 COMMENT='智能体自定义工具挂载配置表。';
CREATE TABLE IF NOT EXISTS aic4j_agent_options (
 id BIGINT PRIMARY KEY COMMENT '关联的智能体 ID', history_turns INT NOT NULL DEFAULT 6 COMMENT '短期记忆携带的历史对话轮数；0=仅本轮；默认 6', voice_mode VARCHAR(20) NOT NULL DEFAULT 'TEXT' COMMENT '交互模式：TEXT=纯文本，CASCADE=语音识别、对话、语音合成三段式；默认 TEXT',
 asr_config_id BIGINT COMMENT '语音识别（ASR）工具模型配置 ID；NULL=未设置', tts_config_id BIGINT COMMENT '语音合成（TTS）工具模型配置 ID；NULL=未设置', voice_id VARCHAR(30) NOT NULL DEFAULT 'stella' COMMENT '语音合成音色：stella=海星女声，tide=暗潮男声；默认 stella',
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) DEFAULT CHARSET=utf8mb4 COMMENT='智能体运行选项表，保存对话轮数和语音能力配置。';
CREATE TABLE IF NOT EXISTS aic4j_agent_context_options (
 id BIGINT PRIMARY KEY COMMENT '关联的智能体 ID', archive_enabled BOOLEAN NOT NULL DEFAULT FALSE COMMENT '较早对话摘录开关：1=开启，0=关闭；默认 0',
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) DEFAULT CHARSET=utf8mb4 COMMENT='智能体上下文选项表，保存较早对话摘录开关。';
CREATE TABLE IF NOT EXISTS aic4j_tool_model (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '工具模型配置主键 ID；自动递增', name VARCHAR(120) NOT NULL COMMENT '工具模型配置名称', provider VARCHAR(30) NOT NULL COMMENT '模型服务商编码：DEMO=本地演示，DEEPSEEK=深度求索，GLM=智谱，BAILIAN=阿里云百炼',
 capability VARCHAR(16) NOT NULL COMMENT '工具能力：OCR=文档识别，ASR=语音识别，TTS=语音合成', key_ciphertext TEXT NOT NULL COMMENT '加密保存的模型 API 密钥',
 INDEX idx_aic4j_tool_capability (capability),
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) DEFAULT CHARSET=utf8mb4 COMMENT='工具模型配置表，保存文档解析和语音模型密文配置。';
CREATE TABLE IF NOT EXISTS ai_model_config (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '对话模型配置主键 ID；自动递增', name VARCHAR(120) NOT NULL COMMENT '对话模型配置名称',
 provider VARCHAR(30) NOT NULL COMMENT '模型服务商编码：DEMO=本地演示，DEEPSEEK=深度求索，GLM=智谱，BAILIAN=阿里云百炼', model VARCHAR(120) NOT NULL COMMENT '厂商提供的模型标识或名称',
 key_ciphertext TEXT NOT NULL COMMENT '加密保存的模型 API 密钥',
 UNIQUE KEY uk_model_provider_name (provider, model),
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) DEFAULT CHARSET=utf8mb4 COMMENT='对话模型配置表，保存服务商、模型标识和加密后的密钥。';
INSERT INTO ai_prompt (id,name,content,description)
 SELECT 1,'通用助手','你是一个严谨、友好的 AI 助手。优先使用给定的上下文回答，不确定时如实说明。','内置示例提示词'
 WHERE NOT EXISTS (SELECT id FROM ai_prompt WHERE id=1);
INSERT INTO ai_agent (id,name,description,provider,model,prompt_id)
 SELECT 1,'智能助手','智能对话与 AI 能力配置','DEMO','local-demo',1
 WHERE NOT EXISTS (SELECT id FROM ai_agent WHERE id=1);

-- 以下是独立项目新增的数据表，不修改参考项目或已有表中的记录。
CREATE TABLE IF NOT EXISTS aic4j_memory_library_meta (
 id BIGINT PRIMARY KEY COMMENT '关联的记忆库 ID', created_at DATETIME NOT NULL COMMENT '创建时间', updated_at DATETIME NOT NULL COMMENT '最后更新时间',
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) DEFAULT CHARSET=utf8mb4 COMMENT='记忆库元数据表，保存记忆库的创建和更新时间。';
CREATE TABLE IF NOT EXISTS aic4j_memory_rule (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '记忆规则主键 ID；自动递增', library_id BIGINT NOT NULL COMMENT '关联的记忆库 ID',
 type VARCHAR(16) NOT NULL COMMENT '规则类型：FACT=事实及事件，PROFILE=用户画像，SKILL=技能', name VARCHAR(120) NOT NULL COMMENT '记忆规则名称', description VARCHAR(500) COMMENT '说明和描述；NULL=未设置',
 instruction TEXT COMMENT '记忆提取指令；NULL=未设置', auto_update BOOLEAN NOT NULL DEFAULT TRUE COMMENT '是否自动更新记忆：1=自动写入，0=需人工确认；默认 1', ttl_days INT COMMENT '记忆有效期，单位天；NULL=不设置有效期',
 extraction_mode VARCHAR(20) NOT NULL DEFAULT 'INSTRUCTION' COMMENT '抽取模式：INSTRUCTION=按指令抽取，INTELLIGENT=智能抽取；默认 INSTRUCTION', fields_json MEDIUMTEXT COMMENT '画像字段定义的 JSON 数据；code=字段编码，name=字段名称，cardinality=SINGLE 表示单值、MULTI 表示多值；NULL=未设置',
 created_at DATETIME NOT NULL COMMENT '创建时间', updated_at DATETIME NOT NULL COMMENT '最后更新时间',
 INDEX idx_aic4j_rule_library (library_id),
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) DEFAULT CHARSET=utf8mb4 COMMENT='记忆规则表，保存事实、事件、画像和技能的抽取规则。';
CREATE TABLE IF NOT EXISTS aic4j_memory_detail (
 id BIGINT PRIMARY KEY COMMENT '关联的记忆条目 ID', rule_id BIGINT COMMENT '关联的记忆规则 ID；NULL=未设置', agent_id BIGINT COMMENT '关联的智能体 ID；NULL=未设置', source_id VARCHAR(120) COMMENT '来源请求或任务标识；NULL=未设置',
 type VARCHAR(16) COMMENT '记忆类型：FACT=事实，EVENT=事件，PROFILE=画像，SKILL=技能；NULL=未设置', field_name VARCHAR(120) COMMENT '画像字段名称或技能名称；NULL=未设置', field_code VARCHAR(64) COMMENT '画像字段编码；NULL=未设置',
 status VARCHAR(20) COMMENT '记忆条目状态：ACTIVE=有效，PENDING=待确认，DEFERRED=待关联，EXPIRED=已过期，SUPERSEDED=已替代；NULL=未设置', event_time VARCHAR(80) COMMENT '事件时间的原文描述；NULL=未设置', event_state VARCHAR(20) COMMENT '事件状态：PLANNED=计划中，DONE=已完成，CANCELLED=已取消，UNKNOWN=未知；NULL=未设置',
 captured_at DATETIME COMMENT '记忆采集时间；NULL=未设置', expires_at DATETIME COMMENT '过期时间；NULL=未设置',
 INDEX idx_aic4j_detail_rule (rule_id),
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) DEFAULT CHARSET=utf8mb4 COMMENT='记忆详情表，保存条目类型、规则字段和有效期状态。';
CREATE TABLE IF NOT EXISTS aic4j_memory_event (
 id BIGINT PRIMARY KEY COMMENT '关联的记忆条目 ID', start_date DATE COMMENT '事件开始日期；NULL=未设置', end_date DATE COMMENT '事件结束日期（时间范围右边界）；NULL=未设置', precision_name VARCHAR(16) COMMENT '事件日期精度：DAY=具体日期，WEEK=周，RANGE=日期区间；NULL=未设置',
 timezone_name VARCHAR(40) COMMENT '事件日期使用的时区，例如 Asia/Shanghai=中国标准时间；NULL=未设置', last_source_at DATETIME COMMENT '事件最近一次来源任务时间；NULL=未设置', last_source_task_id BIGINT COMMENT '事件最近一次来源任务 ID；NULL=未设置',
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) DEFAULT CHARSET=utf8mb4 COMMENT='事件记忆表，保存结构化日期、时区和来源信息。';
CREATE TABLE IF NOT EXISTS aic4j_memory_deferred (
 id BIGINT PRIMARY KEY COMMENT '关联的待处理记忆条目 ID', operation VARCHAR(20) NOT NULL COMMENT '待关联操作：UPDATE=更新，CANCEL=取消，COMPLETE=完成，DEFER=暂缓关联', target_text VARCHAR(80) COMMENT '待关联变更中模型识别出的目标描述；NULL=未设置',
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) DEFAULT CHARSET=utf8mb4 COMMENT='待核实记忆变更表，保存操作类型和待匹配目标。';
CREATE TABLE IF NOT EXISTS aic4j_memory_deferred_context (
   id BIGINT PRIMARY KEY COMMENT '关联的待处理记忆条目 ID', payload_cipher LONGTEXT NOT NULL COMMENT '加密保存的待关联事件上下文', expires_at DATETIME NOT NULL COMMENT '过期时间',
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) DEFAULT CHARSET=utf8mb4 COMMENT='待核实记忆上下文表，加密保存用于后续确认的上下文。';
CREATE TABLE IF NOT EXISTS aic4j_memory_semantic_config (
 id BIGINT PRIMARY KEY COMMENT '关联的记忆库 ID', embedding_model_id BIGINT NOT NULL COMMENT '向量化（Embedding）模型配置 ID', rerank_model_id BIGINT COMMENT '重排序（Rerank）模型配置 ID；NULL=未设置', enabled BOOLEAN NOT NULL DEFAULT TRUE COMMENT '启用状态：1=启用，0=停用；默认 1',
 updated_at DATETIME NOT NULL COMMENT '最后更新时间',
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) DEFAULT CHARSET=utf8mb4 COMMENT='记忆语义索引配置表，保存向量模型和启用状态。';
CREATE TABLE IF NOT EXISTS aic4j_memory_vector (
 id BIGINT PRIMARY KEY COMMENT '关联的记忆条目 ID', model_id BIGINT NOT NULL COMMENT '生成该记忆向量的向量模型配置 ID', content_hash CHAR(64) NOT NULL COMMENT '记忆内容摘要，用于判断向量是否需要更新',
 dimension INT NOT NULL COMMENT '向量维度', vector_json MEDIUMTEXT NOT NULL COMMENT '向量数组，JSON 格式', updated_at DATETIME NOT NULL COMMENT '最后更新时间',
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) DEFAULT CHARSET=utf8mb4 COMMENT='记忆向量表，保存向量模型标识、向量维度和向量内容。';
CREATE TABLE IF NOT EXISTS aic4j_memory_history (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '记忆变更历史主键 ID；自动递增', library_id BIGINT NOT NULL COMMENT '关联的记忆库 ID', entry_id BIGINT NOT NULL COMMENT '关联的记忆条目 ID',
 operation VARCHAR(24) NOT NULL COMMENT '历史变更操作：MANUAL_UPDATE=人工修改，CONFIRM=人工确认，UPDATE=更新，CANCEL=取消，COMPLETE=完成，REPLACE=替换', previous_content TEXT COMMENT '变更前的记忆正文；NULL=未设置', previous_event_time VARCHAR(80) COMMENT '变更前的事件时间原文；NULL=未设置',
 previous_event_state VARCHAR(20) COMMENT '变更前的事件状态：PLANNED=计划中，DONE=已完成，CANCELLED=已取消，UNKNOWN=未知；NULL=未设置', source_id VARCHAR(120) COMMENT '来源请求或任务标识；NULL=未设置', created_at DATETIME NOT NULL COMMENT '创建时间',
 INDEX idx_aic4j_history_entry (library_id,entry_id),
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) DEFAULT CHARSET=utf8mb4 COMMENT='记忆变更历史表，保存条目修改前的内容和状态。';
CREATE TABLE IF NOT EXISTS aic4j_memory_history_event (
 id BIGINT PRIMARY KEY COMMENT '关联的记忆变更历史 ID', previous_start_date DATE COMMENT '变更前的事件开始日期；NULL=未设置', previous_end_date DATE COMMENT '变更前的事件结束日期（右边界）；NULL=未设置',
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) DEFAULT CHARSET=utf8mb4 COMMENT='事件历史详情表，保存事件修改前的起止日期。';
CREATE TABLE IF NOT EXISTS aic4j_memory_audit (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '记忆审计记录主键 ID；自动递增', library_id BIGINT NOT NULL COMMENT '关联的记忆库 ID', entry_id BIGINT NOT NULL COMMENT '关联的记忆条目 ID',
 rule_id BIGINT COMMENT '关联的记忆规则 ID；NULL=未设置', subject_ref VARCHAR(256) COMMENT '记忆所属实体的引用标识；NULL=未设置', agent_id BIGINT COMMENT '关联的智能体 ID；NULL=未设置', source_id VARCHAR(120) COMMENT '来源请求或任务标识；NULL=未设置',
 type VARCHAR(16) COMMENT '记忆类型：FACT=事实，EVENT=事件，PROFILE=画像，SKILL=技能；NULL=未设置', action VARCHAR(24) COMMENT '记忆操作：ADD=新增，UPDATE=修改，AUTO_UPDATE=自动改期，AUTO_CANCEL=自动取消，AUTO_COMPLETE=自动完成，DEFER=待关联，RESOLVE=自动关联，MANUAL_RESOLVE=人工关联，SUPERSEDE=替代，CONFIRM=确认，DELETE=删除，MIGRATE=迁移；NULL=未设置', before_status VARCHAR(20) COMMENT '操作前的记忆状态：ACTIVE=有效，PENDING=待确认，DEFERRED=待关联，EXPIRED=已过期，SUPERSEDED=已替代，DELETED=已删除；NULL=未设置', after_status VARCHAR(20) COMMENT '操作后的记忆状态：ACTIVE=有效，PENDING=待确认，DEFERRED=待关联，EXPIRED=已过期，SUPERSEDED=已替代，DELETED=已删除；NULL=未设置',
 actor_kind VARCHAR(20) COMMENT '操作者类型：AUTOMATIC=自动抽取，MEMBER=后台成员，OPEN_API=第三方接口，PLATFORM=平台操作；NULL=未设置', created_at DATETIME NOT NULL COMMENT '创建时间',
 INDEX idx_aic4j_audit_library (library_id,id),
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) DEFAULT CHARSET=utf8mb4 COMMENT='记忆审计表，记录记忆写入、更新、确认和删除操作。';
CREATE TABLE IF NOT EXISTS aic4j_memory_mount (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '记忆库挂载主键 ID；自动递增', agent_id BIGINT NOT NULL COMMENT '关联的智能体 ID', library_id BIGINT NOT NULL COMMENT '关联的记忆库 ID',
 access_mode VARCHAR(20) NOT NULL COMMENT '挂载权限：READ_ONLY=只读，READ_WRITE=读写', usage_hint VARCHAR(500) COMMENT '记忆库挂载的用途说明；NULL=未设置', rule_ids_json MEDIUMTEXT COMMENT '挂载允许使用的记忆规则 ID 列表，JSON 格式；NULL=未设置',
 entity_id_field VARCHAR(120) COMMENT '记忆挂载的实体标识来源字段，例如 userId；NULL=未设置', default_entity_id VARCHAR(120) COMMENT '百炼兼容接口默认实体 ID；NULL=请求未指定时跳过该库', UNIQUE KEY uk_aic4j_memory_mount (agent_id,library_id),
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) DEFAULT CHARSET=utf8mb4 COMMENT='智能体记忆库挂载表，保存访问权限和实体标识配置。';
CREATE TABLE IF NOT EXISTS aic4j_memory_task (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '记忆抽取任务主键 ID；自动递增', library_id BIGINT NOT NULL COMMENT '关联的记忆库 ID', agent_id BIGINT NOT NULL COMMENT '关联的智能体 ID',
 rule_id BIGINT NOT NULL COMMENT '关联的记忆规则 ID', user_key VARCHAR(120) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL COMMENT '记忆所属实体标识，第三方调用时为隔离后的内部用户标识', source_id VARCHAR(120) NOT NULL COMMENT '来源请求或任务标识',
 status VARCHAR(24) NOT NULL COMMENT '记忆任务状态：PENDING=待处理，RUNNING=运行中，RETRY=待重试，COMPLETED=已完成，COMPLETED_EMPTY=完成但无新增，FAILED=失败，CANCELLED=已取消，EXPIRED=已过期', attempt_count INT NOT NULL DEFAULT 0 COMMENT '任务已尝试次数；默认 0', result_count INT NOT NULL DEFAULT 0 COMMENT '任务或请求处理得到的记忆条目数量；默认 0',
 error_code VARCHAR(40) COMMENT '任务失败错误码：EXTRACTION_FAILED=抽取失败，LEASE_EXPIRED=执行租约过期，BINDING_CHANGED=记忆挂载配置已变更；NULL=未设置', payload_cipher MEDIUMTEXT COMMENT '加密保存的待抽取对话内容；NULL=未设置', created_at DATETIME NOT NULL COMMENT '创建时间',
 updated_at DATETIME NOT NULL COMMENT '最后更新时间', expires_at DATETIME NOT NULL COMMENT '过期时间',
 INDEX idx_aic4j_task_library (library_id,id), INDEX idx_aic4j_task_work (status,updated_at),
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) DEFAULT CHARSET=utf8mb4 COMMENT='记忆抽取任务表，保存异步任务状态、重试次数和加密载荷。';
CREATE TABLE IF NOT EXISTS aic4j_memory_external_request (
 id CHAR(36) PRIMARY KEY COMMENT '外部记忆请求 ID', agent_id BIGINT NOT NULL COMMENT '关联的智能体 ID', library_id BIGINT NOT NULL COMMENT '关联的记忆库 ID',
 subject_ref CHAR(64) NOT NULL COMMENT '记忆所属实体的引用标识', idempotency_hash CHAR(64) NOT NULL COMMENT '幂等键摘要，用于识别重复请求', payload_hash CHAR(64) NOT NULL COMMENT '请求内容摘要，用于识别幂等请求内容是否一致',
 status VARCHAR(24) NOT NULL COMMENT '外部记忆请求状态：PROCESSING=处理中，ACCEPTED=已受理，COMPLETED=已完成，COMPLETED_EMPTY=完成但无新增', result_count INT NOT NULL DEFAULT 0 COMMENT '任务或请求处理得到的记忆条目数量；默认 0', created_at DATETIME NOT NULL COMMENT '创建时间',
 UNIQUE KEY uk_aic4j_memory_external (agent_id,library_id,subject_ref,idempotency_hash),
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) DEFAULT CHARSET=utf8mb4 COMMENT='开放接口请求幂等表，防止外部记忆写入任务重复提交。';
CREATE TABLE IF NOT EXISTS aic4j_kb_settings (
 id BIGINT PRIMARY KEY COMMENT '关联的知识库 ID', knowledge_code VARCHAR(120) COMMENT '知识库业务编码；NULL=未设置', business_scope VARCHAR(20) COMMENT '使用范围：AGENT=智能体，GLOBAL=全局，PRIVATE=私有；NULL=未设置', chunk_strategy VARCHAR(20) COMMENT '分片策略：AUTO=自动，CUSTOM=自定义，GENERAL=通用，PARAGRAPH=按段落，QA=问答；NULL=未设置',
 status VARCHAR(20) COMMENT '知识库状态：ACTIVE=启用，INACTIVE=停用，DELETED=已删除；NULL=未设置', remark VARCHAR(500) COMMENT '备注说明；NULL=未设置', vector_instance_id BIGINT COMMENT '向量数据库连接配置 ID；NULL=未设置', embedding_model_id BIGINT COMMENT '向量化（Embedding）模型配置 ID；NULL=未设置', rerank_model_id BIGINT COMMENT '重排序（Rerank）模型配置 ID；NULL=未设置',
 created_at DATETIME COMMENT '创建时间；NULL=未设置', updated_at DATETIME COMMENT '最后更新时间；NULL=未设置',
 UNIQUE KEY uk_aic4j_kb_code (knowledge_code),
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) DEFAULT CHARSET=utf8mb4 COMMENT='知识库检索设置表，保存切片策略、向量模型和重排序模型。';
CREATE TABLE IF NOT EXISTS aic4j_kb_document (
 id BIGINT PRIMARY KEY COMMENT '关联的知识文档 ID', document_code VARCHAR(120) COMMENT '文档业务编码；NULL=未设置', source_type VARCHAR(20) COMMENT '文档来源：FILE=文件，TEXT=文本，URL=网页地址，API=接口；NULL=未设置', source_uri VARCHAR(500) COMMENT '文档来源地址或资源引用；NULL=未设置',
 language VARCHAR(20) COMMENT '文档语言编码，例如 zh-CN=简体中文；NULL=未设置', status VARCHAR(20) COMMENT '文档状态：DRAFT=草稿，PARSING=解析中，PARSED=已解析，PENDING=待处理，PUBLISHED=已发布，OFFLINE=已下线，FAILED=失败，DELETED=已删除；NULL=未设置', current_version_id BIGINT COMMENT '文档当前引用的已发布版本 ID；NULL=未设置', remark VARCHAR(500) COMMENT '备注说明；NULL=未设置',
 tags_json MEDIUMTEXT COMMENT '文档检索标签，JSON 数组；NULL=未设置', created_at DATETIME COMMENT '创建时间；NULL=未设置', updated_at DATETIME COMMENT '最后更新时间；NULL=未设置',
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) DEFAULT CHARSET=utf8mb4 COMMENT='知识文档元数据表，保存来源、状态和当前发布版本。';
CREATE TABLE IF NOT EXISTS aic4j_kb_version (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '知识文档版本主键 ID；自动递增', knowledge_id BIGINT NOT NULL COMMENT '关联的知识库 ID', document_id BIGINT NOT NULL COMMENT '关联的知识文档 ID',
 version_no VARCHAR(40) NOT NULL COMMENT '知识文档版本号', chunk_strategy VARCHAR(20) COMMENT '分片策略：AUTO=自动，CUSTOM=自定义，GENERAL=通用，PARAGRAPH=按段落，QA=问答；NULL=未设置', chunk_count INT COMMENT '文档版本的分片数量；NULL=未设置', publish_status VARCHAR(20) COMMENT '发布状态：DRAFT=草稿，PUBLISHED=已发布，OFFLINE=已下线；NULL=未设置',
 vector_status VARCHAR(20) COMMENT '向量索引状态：ABSENT=未索引，PENDING=待索引，INDEXING=索引中，INDEXED=已索引，FAILED=失败，OFFLINE=已下线；NULL=未设置', action_reason VARCHAR(500) COMMENT '发布或下线操作填写的原因；NULL=未设置', created_at DATETIME COMMENT '创建时间；NULL=未设置', updated_at DATETIME COMMENT '最后更新时间；NULL=未设置',
 INDEX idx_aic4j_kb_version (document_id,id),
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) DEFAULT CHARSET=utf8mb4 COMMENT='知识文档版本表，保存分片策略、发布状态和索引状态。';
CREATE TABLE IF NOT EXISTS aic4j_kb_chunk (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '知识分片主键 ID；自动递增', knowledge_id BIGINT NOT NULL COMMENT '关联的知识库 ID', document_id BIGINT NOT NULL COMMENT '关联的知识文档 ID',
 version_id BIGINT NOT NULL COMMENT '关联的知识文档版本 ID', chunk_no INT NOT NULL COMMENT '分片在文档版本中的序号', chunk_text MEDIUMTEXT NOT NULL COMMENT '知识分片的文本内容', vector_status VARCHAR(20) COMMENT '向量索引状态：ABSENT=未索引，PENDING=待索引，INDEXING=索引中，INDEXED=已索引，FAILED=失败，OFFLINE=已下线；NULL=未设置',
 created_at DATETIME COMMENT '创建时间；NULL=未设置', updated_at DATETIME COMMENT '最后更新时间；NULL=未设置', INDEX idx_aic4j_kb_chunk_version (version_id,chunk_no),
 INDEX idx_aic4j_kb_chunk_knowledge (knowledge_id,id),
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) DEFAULT CHARSET=utf8mb4 COMMENT='知识分片表，保存文档版本拆分后的文本及向量索引状态。';
CREATE TABLE IF NOT EXISTS aic4j_kb_chunk_meta (
 id BIGINT PRIMARY KEY COMMENT '关联的知识分片 ID', metadata_json TEXT NOT NULL COMMENT '分片来源、章节等元数据的 JSON 内容',
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) DEFAULT CHARSET=utf8mb4 COMMENT='知识分片元数据表，保存分片对应的结构化来源信息。';
CREATE TABLE IF NOT EXISTS aic4j_kb_recall (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '知识召回记录主键 ID；自动递增', knowledge_id BIGINT NOT NULL COMMENT '关联的知识库 ID', request_id VARCHAR(100) COMMENT '本次召回请求的唯一标识；NULL=未设置',
 query_text TEXT NOT NULL COMMENT '召回时输入的查询文本', top_k INT COMMENT '召回或重排序最终返回的最大条数；NULL=未设置', hit_count INT COMMENT '本次召回命中的分片数量；NULL=未设置', latency_ms BIGINT COMMENT '执行耗时，单位毫秒；NULL=未设置', result_status VARCHAR(20) COMMENT '召回结果：HIT=命中，NO_HIT=未命中，FAILED=失败；NULL=未设置',
 recall_mode VARCHAR(24) COMMENT '召回模式：HYBRID=向量和文本混合，MILVUS=向量召回，SQL_FALLBACK=SQL 文本降级，FAILED=失败；NULL=未设置', degrade_reason VARCHAR(500) COMMENT '召回降级或失败的原因；NULL=未设置', created_at DATETIME COMMENT '创建时间；NULL=未设置',
 INDEX idx_aic4j_kb_recall (knowledge_id,id),
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) DEFAULT CHARSET=utf8mb4 COMMENT='知识召回记录表，记录查询、命中数、耗时和降级原因。';
CREATE TABLE IF NOT EXISTS aic4j_kb_task (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '知识索引任务主键 ID；自动递增', knowledge_id BIGINT NOT NULL COMMENT '关联的知识库 ID', document_id BIGINT NOT NULL COMMENT '关联的知识文档 ID',
 version_id BIGINT NOT NULL COMMENT '关联的知识文档版本 ID', task_type VARCHAR(30) COMMENT '索引任务类型：UPSERT_VECTOR=新增或更新向量索引；NULL=未设置', status VARCHAR(30) COMMENT '索引任务状态：PENDING=待处理，CLAIMED=处理中，SUCCEEDED=已完成，FAILED_RETRYING=等待重试，QUARANTINED=失败隔离，SUPERSEDED=已失效；NULL=未设置', retry_count INT COMMENT '知识索引任务重试次数；NULL=未设置',
 last_error_code VARCHAR(80) COMMENT '最近一次索引失败的错误码，例如 INDEX_FAILED=索引失败；NULL=未设置', total INT COMMENT '索引任务计划处理的总条数；NULL=未设置', done INT COMMENT '已完成的索引条数；NULL=未设置', available_at DATETIME COMMENT '待处理任务可执行时间；处理中用于记录领取时间；NULL=未设置', created_at DATETIME COMMENT '创建时间；NULL=未设置',
 INDEX idx_aic4j_kb_task (knowledge_id,id),
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) DEFAULT CHARSET=utf8mb4 COMMENT='知识索引任务表，保存索引进度、状态和重试信息。';
CREATE TABLE IF NOT EXISTS aic4j_kb_resource (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '上传文件资源主键 ID；自动递增', original_name VARCHAR(255) COMMENT '上传文件的原始名称；NULL=未设置', mime_type VARCHAR(120) COMMENT '文件媒体类型，例如 application/pdf=PDF 文档；NULL=未设置',
 file_size BIGINT COMMENT '上传文件大小，单位字节；NULL=未设置', content LONGBLOB NOT NULL COMMENT '上传文件的原始二进制内容', created_at DATETIME COMMENT '创建时间；NULL=未设置',
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) DEFAULT CHARSET=utf8mb4 COMMENT='知识文件资源表，保存上传文件的名称、类型和原始内容。';
CREATE TABLE IF NOT EXISTS aic4j_retrieval_model (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '检索模型配置主键 ID；自动递增', name VARCHAR(120) NOT NULL COMMENT '检索模型配置名称', model_type VARCHAR(20) NOT NULL COMMENT '检索模型类型：EMBEDDING=向量化，RERANK=重排序',
 provider VARCHAR(30) NOT NULL COMMENT '模型服务商编码：DEMO=本地演示，DEEPSEEK=深度求索，GLM=智谱，BAILIAN=阿里云百炼', model VARCHAR(120) NOT NULL COMMENT '厂商提供的模型标识或名称', base_url VARCHAR(500) NOT NULL COMMENT '服务连接地址',
 dimension INT COMMENT '向量维度；NULL=未设置', key_ciphertext TEXT NOT NULL COMMENT '加密保存的模型 API 密钥', created_at DATETIME NOT NULL COMMENT '创建时间', updated_at DATETIME NOT NULL COMMENT '最后更新时间',
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) DEFAULT CHARSET=utf8mb4 COMMENT='检索模型配置表，保存向量化与重排序模型连接配置。';
CREATE TABLE IF NOT EXISTS aic4j_vector_config (
 id BIGINT PRIMARY KEY COMMENT '当前租户的向量数据库配置 ID', name VARCHAR(120) NOT NULL COMMENT '向量数据库配置名称', base_url VARCHAR(500) NOT NULL COMMENT '服务连接地址',
 token_ciphertext TEXT NOT NULL COMMENT '加密保存的向量数据库访问凭据', created_at DATETIME NOT NULL COMMENT '创建时间', updated_at DATETIME NOT NULL COMMENT '最后更新时间',
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) DEFAULT CHARSET=utf8mb4 COMMENT='向量数据库连接配置表，保存连接地址和加密后的访问凭据。';
CREATE TABLE IF NOT EXISTS aic4j_access_key (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '接入凭据主键 ID；自动递增', name VARCHAR(120) NOT NULL COMMENT '接入凭据名称', agent_id BIGINT NOT NULL COMMENT '关联的智能体 ID',
 token_hash CHAR(64) NOT NULL COMMENT '接入凭据的哈希摘要，数据库不保存凭据明文', prefix VARCHAR(24) NOT NULL COMMENT '接入凭据的展示前缀，不是完整令牌', enabled BOOLEAN NOT NULL DEFAULT TRUE COMMENT '启用状态：1=启用，0=停用；默认 1',
 created_at DATETIME NOT NULL COMMENT '创建时间', UNIQUE KEY uk_aic4j_access_hash (token_hash),
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) DEFAULT CHARSET=utf8mb4 COMMENT='第三方接入凭据表，仅保存令牌哈希和展示前缀。';

-- 第三方实体映射；旧版未分命名空间的记忆保留原样。
CREATE TABLE IF NOT EXISTS aic4j_external_subject (
 id VARCHAR(80) PRIMARY KEY COMMENT '内部隔离实体 ID', access_key_id BIGINT NOT NULL COMMENT '关联的第三方接入凭据 ID', external_id VARCHAR(120) NOT NULL COMMENT '接入方传入的外部实体标识',
 created_at DATETIME NOT NULL COMMENT '创建时间', INDEX idx_aic4j_external_subject_key (access_key_id),
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) DEFAULT CHARSET=utf8mb4 COMMENT='第三方实体隔离映射表';
CREATE TABLE IF NOT EXISTS aic4j_access_key_scope (
 id BIGINT PRIMARY KEY COMMENT '关联的接入凭据 ID', scope_id BIGINT NOT NULL COMMENT '接入方命名空间 ID', INDEX idx_aic4j_access_scope (scope_id),
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) DEFAULT CHARSET=utf8mb4 COMMENT='接入凭据与接入方命名空间映射表';

-- 用户令牌只保存摘要，关联签发时的密钥版本；轮换或停用密钥后令牌立即失效。
CREATE TABLE IF NOT EXISTS aic4j_user_token (
 id CHAR(64) PRIMARY KEY COMMENT '第三方用户访问令牌的哈希摘要', tenant_id BIGINT NOT NULL COMMENT '所属租户 ID；1=aiLanggraph 历史租户', access_key_id BIGINT NOT NULL COMMENT '关联的第三方接入凭据 ID',
 access_key_hash CHAR(64) NOT NULL COMMENT '签发时的接入凭据哈希，凭据轮换后旧令牌失效', agent_id BIGINT NOT NULL COMMENT '关联的智能体 ID', scope_id BIGINT NOT NULL COMMENT '接入方命名空间 ID',
 subject_id VARCHAR(80) NOT NULL COMMENT '令牌绑定的内部隔离实体 ID', expires_at DATETIME NOT NULL COMMENT '过期时间', created_at DATETIME NOT NULL COMMENT '创建时间',
 revoked BOOLEAN NOT NULL DEFAULT FALSE COMMENT '用户访问令牌撤销状态：1=已撤销，0=未撤销；默认 0', INDEX idx_aic4j_user_token_expiry (tenant_id, expires_at)
) DEFAULT CHARSET=utf8mb4 COMMENT='第三方用户短期访问令牌';

-- 平台账号、租户账号和业务数据独立于参考项目，现有工作区归入 aiLanggraph 租户。
CREATE TABLE IF NOT EXISTS aic4j_tenant (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '租户主键 ID；自动递增', code VARCHAR(64) NOT NULL COMMENT '租户登录编码，例如 ailanggraph=默认历史租户', name VARCHAR(120) NOT NULL COMMENT '租户名称',
 enabled BOOLEAN NOT NULL DEFAULT TRUE COMMENT '启用状态：1=启用，0=停用；默认 1', created_at DATETIME NOT NULL COMMENT '创建时间',
 UNIQUE KEY uk_aic4j_tenant_code (code)
) DEFAULT CHARSET=utf8mb4 COMMENT='租户主数据，停用时保留原有数据';
INSERT INTO aic4j_tenant (id,code,name,enabled,created_at)
 SELECT 1,'ailanggraph','aiLanggraph',TRUE,NOW()
 WHERE NOT EXISTS (SELECT id FROM aic4j_tenant WHERE id=1);
CREATE TABLE IF NOT EXISTS aic4j_admin_user (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '管理账号主键 ID；自动递增', tenant_id BIGINT NOT NULL DEFAULT 0 COMMENT '账号所属范围 ID；0=平台账号，其他值=对应租户 ID；默认 0',
 username VARCHAR(80) NOT NULL COMMENT '管理端登录账号', password_hash VARCHAR(100) NOT NULL COMMENT '管理账号密码的不可逆哈希', role_name VARCHAR(30) NOT NULL COMMENT '账号类型：PLATFORM_ADMIN=平台管理员，PLATFORM_MEMBER=平台成员，TENANT_ADMIN=租户管理员，TENANT_MEMBER=租户成员',
 enabled BOOLEAN NOT NULL DEFAULT TRUE COMMENT '启用状态：1=启用，0=停用；默认 1', must_change_password BOOLEAN NOT NULL DEFAULT TRUE COMMENT '首次登录是否必须改密：1=必须修改，0=无需强制修改；默认 1',
 credential_version INT NOT NULL DEFAULT 1 COMMENT '账号凭据版本，修改密码或状态后递增以使旧会话失效；默认 1', failed_attempts INT NOT NULL DEFAULT 0 COMMENT '连续登录失败次数，达到阈值会触发暂时锁定；默认 0',
 locked_until DATETIME COMMENT '账号锁定截止时间；NULL=当前没有锁定截止时间', created_at DATETIME NOT NULL COMMENT '创建时间',
 UNIQUE KEY uk_aic4j_user_name (tenant_id,username)
) DEFAULT CHARSET=utf8mb4 COMMENT='平台与租户管理账号，保存密码哈希及凭据状态';
CREATE TABLE IF NOT EXISTS aic4j_admin_session (
 id CHAR(64) PRIMARY KEY COMMENT '管理会话令牌的哈希摘要', user_id BIGINT NOT NULL COMMENT '关联的管理账号 ID', credential_version INT NOT NULL COMMENT '账号凭据版本，修改密码或状态后递增以使旧会话失效',
 workspace_tenant_id BIGINT NOT NULL DEFAULT 0 COMMENT '会话所属工作区租户 ID；0=平台工作区', csrf_token VARCHAR(64) NOT NULL COMMENT '当前会话的跨站请求伪造防护令牌',
 expires_at DATETIME NOT NULL COMMENT '过期时间', created_at DATETIME NOT NULL COMMENT '创建时间',
 INDEX idx_aic4j_session_user (user_id), INDEX idx_aic4j_session_expiry (expires_at)
) DEFAULT CHARSET=utf8mb4 COMMENT='管理端会话，仅保存会话令牌哈希';
CREATE TABLE IF NOT EXISTS aic4j_memory_migration (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '记忆迁移记录主键 ID；自动递增', source_entry_id BIGINT NOT NULL COMMENT '历史迁移的原记忆条目 ID', target_tenant_id BIGINT NOT NULL COMMENT '管理操作或历史迁移的目标租户 ID',
 target_library_id BIGINT NOT NULL COMMENT '历史迁移的目标记忆库 ID', target_entry_id BIGINT NOT NULL COMMENT '历史迁移后生成的目标记忆条目 ID', target_subject VARCHAR(120) NOT NULL COMMENT '历史迁移的目标实体标识',
 operator_id BIGINT NOT NULL COMMENT '执行管理操作的账号 ID', created_at DATETIME NOT NULL COMMENT '创建时间',
 UNIQUE KEY uk_aic4j_migration_target (source_entry_id,target_tenant_id,target_library_id,target_subject),
 INDEX idx_aic4j_migration_entry (target_entry_id)
) DEFAULT CHARSET=utf8mb4 COMMENT='历史记忆迁移审计和幂等记录';
CREATE TABLE IF NOT EXISTS aic4j_security_audit (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '安全审计记录主键 ID；自动递增', operator_id BIGINT NOT NULL COMMENT '执行管理操作的账号 ID', subject_tenant_id BIGINT NOT NULL COMMENT '操作者所属租户 ID；0=平台',
 target_tenant_id BIGINT NOT NULL COMMENT '管理操作或历史迁移的目标租户 ID', action VARCHAR(40) NOT NULL COMMENT '管理操作：TENANT_CREATE=创建租户，TENANT_ENABLE=启用租户，TENANT_DISABLE=停用租户，TENANT_ADMIN_CREATE=创建租户管理员，TENANT_ADMIN_ENABLE=启用租户管理员，TENANT_ADMIN_DISABLE=停用租户管理员，TENANT_ADMIN_PASSWORD_RESET=重置租户管理员密码，USER_CREATE=创建成员，USER_ENABLE=启用成员，USER_DISABLE=停用成员，USER_PASSWORD_RESET=重置成员密码，ROLE_CREATE=创建角色，ROLE_UPDATE=修改角色，ROLE_DELETE=删除角色，ROLE_GRANTS=角色授权，USER_ROLES=分配角色，TENANT_GRANTS=租户授权，PERMISSION_UPDATE=修改权限目录', target_id BIGINT COMMENT '管理操作涉及的目标记录 ID；NULL=未设置',
 created_at DATETIME NOT NULL COMMENT '创建时间', INDEX idx_aic4j_security_audit (target_tenant_id,id)
) DEFAULT CHARSET=utf8mb4 COMMENT='租户与账号管理操作审计';

-- 权限目录由代码注册，角色、授权和成员关联按租户隔离；已有业务记录不变。
CREATE TABLE IF NOT EXISTS aic4j_permission_catalog (
 code VARCHAR(100) PRIMARY KEY COMMENT '服务端注册的权限编码；menu=菜单，platform=平台，tenant=租户，tenants=租户管理，graph=图流程，agents=智能体，models=模型，prompts=提示词，knowledge=知识库，memory=记忆库，access=接入凭据，members=成员，roles=角色，permissions=权限，migration=迁移，docs=文档，read=查看，write=维护，recall=召回，run=执行，admin=管理员操作，grant=授权', label VARCHAR(120) NOT NULL COMMENT '权限展示名称', plane VARCHAR(16) NOT NULL COMMENT '权限所属范围：PLATFORM=平台管理，TENANT=租户工作区',
 kind VARCHAR(16) NOT NULL COMMENT '权限类型：MENU=菜单权限，API=接口权限', group_name VARCHAR(80) NOT NULL COMMENT '权限所属分组名称', enabled BOOLEAN NOT NULL DEFAULT TRUE COMMENT '启用状态：1=启用，0=停用；默认 1',
 sort_order INT NOT NULL DEFAULT 0 COMMENT '权限目录展示排序号，数字越小越靠前；默认 0'
) DEFAULT CHARSET=utf8mb4 COMMENT='菜单和接口权限目录，权限编码由服务端注册';
CREATE TABLE IF NOT EXISTS aic4j_rbac_role (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '角色主键 ID；自动递增', tenant_id BIGINT NOT NULL COMMENT '所属范围 ID；0=平台角色，其他值=对应租户 ID', code VARCHAR(80) NOT NULL COMMENT '角色唯一编码；member-default=默认成员，role_ 前缀=自定义角色',
 name VARCHAR(120) NOT NULL COMMENT '角色名称', description VARCHAR(500) COMMENT '说明和描述；NULL=未设置', builtin BOOLEAN NOT NULL DEFAULT FALSE COMMENT '角色是否内置：1=系统内置，0=自定义；默认 0',
 enabled BOOLEAN NOT NULL DEFAULT TRUE COMMENT '启用状态：1=启用，0=停用；默认 1', created_at DATETIME NOT NULL COMMENT '创建时间',
 UNIQUE KEY uk_aic4j_role_code (tenant_id,code), INDEX idx_aic4j_role_tenant (tenant_id)
) DEFAULT CHARSET=utf8mb4 COMMENT='平台或租户自定义角色';
CREATE TABLE IF NOT EXISTS aic4j_rbac_role_permission (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '角色权限关联主键 ID；自动递增', tenant_id BIGINT NOT NULL COMMENT '所属范围 ID；0=平台，其他值=对应租户 ID', role_id BIGINT NOT NULL COMMENT '关联的角色 ID',
 permission_code VARCHAR(100) NOT NULL COMMENT '权限编码，关联权限目录；menu=菜单，platform=平台，tenant=租户，tenants=租户管理，graph=图流程，agents=智能体，models=模型，prompts=提示词，knowledge=知识库，memory=记忆库，access=接入凭据，members=成员，roles=角色，permissions=权限，migration=迁移，docs=文档，read=查看，write=维护，recall=召回，run=执行，admin=管理员操作，grant=授权',
 UNIQUE KEY uk_aic4j_role_permission (tenant_id,role_id,permission_code)
) DEFAULT CHARSET=utf8mb4 COMMENT='角色与菜单或接口权限的授权关系';
CREATE TABLE IF NOT EXISTS aic4j_rbac_user_role (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '用户角色关联主键 ID；自动递增', tenant_id BIGINT NOT NULL COMMENT '所属范围 ID；0=平台，其他值=对应租户 ID', user_id BIGINT NOT NULL COMMENT '关联的管理账号 ID',
 role_id BIGINT NOT NULL COMMENT '关联的角色 ID', UNIQUE KEY uk_aic4j_user_role (tenant_id,user_id,role_id)
) DEFAULT CHARSET=utf8mb4 COMMENT='管理账号与角色的租户内关联';
CREATE TABLE IF NOT EXISTS aic4j_rbac_tenant_grant (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '租户权限授权主键 ID；自动递增', tenant_id BIGINT NOT NULL COMMENT '所属租户 ID；1=aiLanggraph 历史租户', permission_code VARCHAR(100) NOT NULL COMMENT '权限编码，关联权限目录；menu=菜单，platform=平台，tenant=租户，tenants=租户管理，graph=图流程，agents=智能体，models=模型，prompts=提示词，knowledge=知识库，memory=记忆库，access=接入凭据，members=成员，roles=角色，permissions=权限，migration=迁移，docs=文档，read=查看，write=维护，recall=召回，run=执行，admin=管理员操作，grant=授权',
 UNIQUE KEY uk_aic4j_tenant_grant (tenant_id,permission_code)
) DEFAULT CHARSET=utf8mb4 COMMENT='平台授予租户的菜单和接口权限上限';
CREATE TABLE IF NOT EXISTS aic4j_rbac_init (
 id BIGINT PRIMARY KEY COMMENT '已初始化权限的租户 ID', completed_at DATETIME NOT NULL COMMENT '初始化完成时间'
) DEFAULT CHARSET=utf8mb4 COMMENT='租户权限初始化记录，防止重启时重复授权';
