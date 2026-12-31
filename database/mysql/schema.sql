-- 所有表属于独立的 ai-lg4j 数据库。
CREATE TABLE IF NOT EXISTS ai_prompt (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '提示词模板主键 ID；自动递增', name VARCHAR(120) NOT NULL COMMENT '提示词模板名称',
 content TEXT NOT NULL COMMENT '提示词模板正文，可包含约定的变量', description VARCHAR(500) COMMENT '说明和描述；NULL=未设置',
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='提示词模板表，保存提示词正文、名称和使用说明。';
CREATE TABLE IF NOT EXISTS ai_knowledge (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '知识库主键 ID；自动递增', name VARCHAR(120) NOT NULL COMMENT '知识库名称',
 description VARCHAR(500) COMMENT '说明和描述；NULL=未设置',
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='知识库基础信息表，保存知识库名称和描述。';
CREATE TABLE IF NOT EXISTS ai_document (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '知识文档主键 ID；自动递增', knowledge_id BIGINT NOT NULL COMMENT '关联的知识库 ID',
 name VARCHAR(200) NOT NULL COMMENT '知识文档名称', content MEDIUMTEXT NOT NULL COMMENT '知识文档原始文本内容',
 INDEX idx_document_knowledge (knowledge_id),
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='知识文档表，保存文档正文及所属知识库。';
CREATE TABLE IF NOT EXISTS ai_memory_library (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '记忆库主键 ID；自动递增', name VARCHAR(120) NOT NULL COMMENT '记忆库名称',
 description VARCHAR(500) COMMENT '说明和描述；NULL=未设置',
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='记忆库基础信息表，保存记忆库名称和描述。';
CREATE TABLE IF NOT EXISTS ai_memory_entry (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '记忆条目主键 ID；自动递增', library_id BIGINT NOT NULL COMMENT '关联的记忆库 ID',
 user_key VARCHAR(120) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL COMMENT '记忆所属实体标识，第三方调用时为隔离后的内部用户标识', content TEXT NOT NULL COMMENT '长期记忆的文本内容',
 INDEX idx_memory_user (library_id, user_key),
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='长期记忆条目表，按记忆库和用户标识保存记忆内容。';
CREATE TABLE IF NOT EXISTS ai_agent (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '智能体主键 ID；自动递增', name VARCHAR(120) NOT NULL COMMENT '智能体名称',
 description VARCHAR(500) COMMENT '说明和描述；NULL=未设置', provider VARCHAR(30) NOT NULL COMMENT '多模态服务商：DEEPSEEK=深度求索，OPENAI=OpenAI，NEW_API=自建兼容网关，EXTERNAL_GATEWAY=外部能力网关，OLLAMA=本地模型，OPENROUTER=多模型路由，GOOGLE_GEMINI=谷歌双子座，POLLINATIONS=Pollinations 聚合平台，MOONSHOT=月之暗面，SILICONFLOW=硅基流动，VOLCENGINE_ARK=火山方舟，HUNYUAN=腾讯混元，QIANFAN=百度千帆，MINIMAX=稀宇科技，XINGHUO=讯飞星火，ANTHROPIC=Claude 系列，XAI=Grok 系列，GROQ=Groq 推理服务，MISTRAL=法国 Mistral 模型，TOGETHER=Together AI 平台，PERPLEXITY=联网问答平台，COHERE=Cohere 语言模型，FIREWORKS=Fireworks AI 平台',
 model VARCHAR(120) NOT NULL COMMENT '厂商提供的模型标识或名称', prompt_id BIGINT COMMENT '绑定的提示词模板 ID；NULL=未设置', knowledge_id BIGINT COMMENT '关联的知识库 ID；NULL=未设置', memory_library_id BIGINT COMMENT '智能体绑定的默认记忆库 ID；NULL=未设置',
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='智能体配置表，保存模型、提示词、知识库和记忆库绑定。';
CREATE TABLE IF NOT EXISTS aic4j_agent_plugin (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '智能体工具配置主键 ID；自动递增',
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 agent_id BIGINT NOT NULL COMMENT '挂载工具的智能体 ID',
 tool_id VARCHAR(64) NOT NULL COMMENT '第三方请求使用的工具 ID',
 name VARCHAR(120) NOT NULL COMMENT '工具名称',
 description VARCHAR(1000) NOT NULL COMMENT '供模型判断使用时机的工具说明',
 protocol VARCHAR(32) NOT NULL COMMENT '工具协议：HTTP_JSON=独立 JSON 接口，MCP_HTTP=独立可流式 HTTP MCP，CATALOG=工具中心审核挂载',
 endpoint_url VARCHAR(2000) NOT NULL COMMENT '管理员配置的工具服务地址；目录挂载为空字符串，调用时从服务中心读取',
 remote_name VARCHAR(120) COMMENT '服务中的原始工具名称；独立 HTTP_JSON 接口为空',
 schema_json MEDIUMTEXT NOT NULL COMMENT '工具输入 JSON Schema',
 auth_cipher MEDIUMTEXT COMMENT '独立工具 Bearer 凭据密文；NULL=无凭据或由工具中心提供',
 enabled TINYINT NOT NULL DEFAULT 1 COMMENT '是否启用：1=启用，0=停用；默认 1',
 created_at DATETIME NOT NULL COMMENT '创建时间', updated_at DATETIME NOT NULL COMMENT '最后更新时间',
 UNIQUE KEY uk_aic4j_agent_plugin (tenant_id,agent_id,tool_id), INDEX idx_aic4j_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='智能体自定义工具挂载配置表。';
CREATE TABLE IF NOT EXISTS aic4j_agent_options (
 id BIGINT PRIMARY KEY COMMENT '关联的智能体 ID', history_turns INT NOT NULL DEFAULT 6 COMMENT '短期记忆携带的历史对话轮数；0=仅本轮；默认 6', voice_mode VARCHAR(20) NOT NULL DEFAULT 'TEXT' COMMENT '交互模式：TEXT=纯文本，CASCADE=语音识别、对话、语音合成三段式；默认 TEXT',
 asr_config_id BIGINT COMMENT '语音识别（ASR）工具模型配置 ID；NULL=未设置', tts_config_id BIGINT COMMENT '语音合成（TTS）工具模型配置 ID；NULL=未设置', voice_id VARCHAR(30) NOT NULL DEFAULT 'stella' COMMENT '语音合成音色：stella=海星女声，tide=暗潮男声；默认 stella',
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='智能体运行选项表，保存对话轮数和语音能力配置。';
CREATE TABLE IF NOT EXISTS aic4j_agent_context_options (
 id BIGINT PRIMARY KEY COMMENT '关联的智能体 ID', archive_enabled BOOLEAN NOT NULL DEFAULT FALSE COMMENT '较早对话摘录开关：1=开启，0=关闭；默认 0',
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='智能体上下文选项表，保存较早对话摘录开关。';
CREATE TABLE IF NOT EXISTS aic4j_tool_model (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '工具模型配置主键 ID；自动递增', name VARCHAR(120) NOT NULL COMMENT '工具模型配置名称', provider VARCHAR(30) NOT NULL COMMENT '模型服务商编码：DEEPSEEK=深度求索，GLM=智谱，BAILIAN=阿里云百炼，OPENAI=OpenAI，NEW_API=自建兼容网关，EXTERNAL_GATEWAY=外部能力网关，OLLAMA=本地模型，OPENROUTER=多模型路由，GOOGLE_GEMINI=谷歌双子座，POLLINATIONS=Pollinations 聚合平台，MOONSHOT=月之暗面，SILICONFLOW=硅基流动，VOLCENGINE_ARK=火山方舟，HUNYUAN=腾讯混元，QIANFAN=百度千帆，MINIMAX=稀宇科技，XINGHUO=讯飞星火，ANTHROPIC=Claude 系列，XAI=Grok 系列，GROQ=Groq 推理服务，MISTRAL=法国 Mistral 模型，TOGETHER=Together AI 平台，PERPLEXITY=联网问答平台，COHERE=Cohere 语言模型，FIREWORKS=Fireworks AI 平台',
 capability VARCHAR(16) NOT NULL COMMENT '工具能力：OCR=文档识别，ASR=语音识别，TTS=语音合成', key_ciphertext TEXT NOT NULL COMMENT '加密保存的模型 API 密钥；空字符串表示待补充或该模型无需密钥',
 INDEX idx_aic4j_tool_capability (capability),
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='工具模型配置表，保存文档解析和语音模型密文配置。';
CREATE TABLE IF NOT EXISTS ai_model_config (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '对话模型配置主键 ID；自动递增', name VARCHAR(120) NOT NULL COMMENT '对话模型配置名称',
 provider VARCHAR(30) NOT NULL COMMENT '检索服务商：BAILIAN=百炼向量与重排序，OPENAI=OpenAI 向量，GLM=智谱向量，NEW_API=自建兼容接口，OLLAMA=本地向量，EXTERNAL_GATEWAY=外部能力网关，SILICONFLOW=硅基流动，MISTRAL=法国 Mistral 模型，TOGETHER=Together AI 平台，FIREWORKS=Fireworks AI 平台，GOOGLE_GEMINI=谷歌双子座，VOLCENGINE_ARK=火山方舟，QIANFAN=百度千帆，OPENROUTER=多模型路由，COHERE=Cohere 重排序', model VARCHAR(120) NOT NULL COMMENT '厂商提供的模型标识或名称',
 key_ciphertext TEXT NOT NULL COMMENT '加密保存的模型 API 密钥；空字符串表示待补充或该模型无需密钥',
 UNIQUE KEY uk_model_provider_name (tenant_id, provider, model),
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='对话模型配置表，保存服务商、模型标识和加密后的密钥。';
-- 以下是独立项目新增的数据表，不修改参考项目或已有表中的记录。
CREATE TABLE IF NOT EXISTS aic4j_memory_library_meta (
 id BIGINT PRIMARY KEY COMMENT '关联的记忆库 ID', created_at DATETIME NOT NULL COMMENT '创建时间', updated_at DATETIME NOT NULL COMMENT '最后更新时间',
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='记忆库元数据表，保存记忆库的创建和更新时间。';
CREATE TABLE IF NOT EXISTS aic4j_memory_rule (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '记忆规则主键 ID；自动递增', library_id BIGINT NOT NULL COMMENT '关联的记忆库 ID',
 type VARCHAR(16) NOT NULL COMMENT '规则类型：FACT=事实及事件，PROFILE=用户画像，SKILL=技能', name VARCHAR(120) NOT NULL COMMENT '记忆规则名称', description VARCHAR(500) COMMENT '说明和描述；NULL=未设置',
 instruction TEXT COMMENT '记忆提取指令；NULL=未设置', auto_update BOOLEAN NOT NULL DEFAULT TRUE COMMENT '是否自动更新记忆：1=自动写入，0=需人工确认；默认 1', ttl_days INT COMMENT '记忆有效期，单位天；NULL=不设置有效期',
 extraction_mode VARCHAR(20) NOT NULL DEFAULT 'INSTRUCTION' COMMENT '抽取模式：INSTRUCTION=按指令抽取，INTELLIGENT=智能抽取；默认 INSTRUCTION', fields_json MEDIUMTEXT COMMENT '画像字段定义的 JSON 数据；code=字段编码，name=字段名称，cardinality=SINGLE 表示单值、MULTI 表示多值；NULL=未设置',
 created_at DATETIME NOT NULL COMMENT '创建时间', updated_at DATETIME NOT NULL COMMENT '最后更新时间',
 INDEX idx_aic4j_rule_library (library_id),
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='记忆规则表，保存事实、事件、画像和技能的抽取规则。';
CREATE TABLE IF NOT EXISTS aic4j_memory_detail (
 id BIGINT PRIMARY KEY COMMENT '关联的记忆条目 ID', rule_id BIGINT COMMENT '关联的记忆规则 ID；NULL=未设置', agent_id BIGINT COMMENT '关联的智能体 ID；NULL=未设置', source_id VARCHAR(120) COMMENT '来源请求或任务标识；NULL=未设置',
 type VARCHAR(16) COMMENT '记忆类型：FACT=事实，EVENT=事件，PROFILE=画像，SKILL=技能；NULL=未设置', field_name VARCHAR(120) COMMENT '画像字段名称或技能名称；NULL=未设置', field_code VARCHAR(64) COMMENT '画像字段编码；NULL=未设置',
 status VARCHAR(20) COMMENT '记忆条目状态：ACTIVE=有效，PENDING=待确认，DEFERRED=待关联，EXPIRED=已过期，SUPERSEDED=已替代；NULL=未设置', event_time VARCHAR(80) COMMENT '事件时间的原文描述；NULL=未设置', event_state VARCHAR(20) COMMENT '事件状态：PLANNED=计划中，DONE=已完成，CANCELLED=已取消，UNKNOWN=未知；NULL=未设置',
 captured_at DATETIME COMMENT '记忆采集时间；NULL=未设置', expires_at DATETIME COMMENT '过期时间；NULL=未设置',
 INDEX idx_aic4j_detail_rule (rule_id),
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='记忆详情表，保存条目类型、规则字段和有效期状态。';
CREATE TABLE IF NOT EXISTS aic4j_memory_event (
 id BIGINT PRIMARY KEY COMMENT '关联的记忆条目 ID', start_date DATE COMMENT '事件开始日期；NULL=未设置', end_date DATE COMMENT '事件结束日期（时间范围右边界）；NULL=未设置', precision_name VARCHAR(16) COMMENT '事件日期精度：DAY=具体日期，WEEK=周，RANGE=日期区间；NULL=未设置',
 timezone_name VARCHAR(40) COMMENT '事件日期使用的时区，例如 Asia/Shanghai=中国标准时间；NULL=未设置', last_source_at DATETIME COMMENT '事件最近一次来源任务时间；NULL=未设置', last_source_task_id BIGINT COMMENT '事件最近一次来源任务 ID；NULL=未设置',
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='事件记忆表，保存结构化日期、时区和来源信息。';
CREATE TABLE IF NOT EXISTS aic4j_memory_deferred (
 id BIGINT PRIMARY KEY COMMENT '关联的待处理记忆条目 ID', operation VARCHAR(20) NOT NULL COMMENT '待关联操作：UPDATE=更新，CANCEL=取消，COMPLETE=完成，DEFER=暂缓关联', target_text VARCHAR(80) COMMENT '待关联变更中模型识别出的目标描述；NULL=未设置',
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='待核实记忆变更表，保存操作类型和待匹配目标。';
CREATE TABLE IF NOT EXISTS aic4j_memory_deferred_context (
   id BIGINT PRIMARY KEY COMMENT '关联的待处理记忆条目 ID', payload_cipher LONGTEXT NOT NULL COMMENT '加密保存的待关联事件上下文', expires_at DATETIME NOT NULL COMMENT '过期时间',
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='待核实记忆上下文表，加密保存用于后续确认的上下文。';
CREATE TABLE IF NOT EXISTS aic4j_memory_semantic_config (
 id BIGINT PRIMARY KEY COMMENT '关联的记忆库 ID', embedding_model_id BIGINT NOT NULL COMMENT '向量化（Embedding）模型配置 ID', rerank_model_id BIGINT COMMENT '重排序（Rerank）模型配置 ID；NULL=未设置', enabled BOOLEAN NOT NULL DEFAULT TRUE COMMENT '启用状态：1=启用，0=停用；默认 1',
 updated_at DATETIME NOT NULL COMMENT '最后更新时间',
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='记忆语义索引配置表，保存向量模型和启用状态。';
CREATE TABLE IF NOT EXISTS aic4j_memory_vector (
 id BIGINT PRIMARY KEY COMMENT '关联的记忆条目 ID', model_id BIGINT NOT NULL COMMENT '生成该记忆向量的向量模型配置 ID', content_hash CHAR(64) NOT NULL COMMENT '记忆内容摘要，用于判断向量是否需要更新',
 dimension INT NOT NULL COMMENT '向量维度', vector_json MEDIUMTEXT NOT NULL COMMENT '向量数组，JSON 格式', updated_at DATETIME NOT NULL COMMENT '最后更新时间',
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='记忆向量表，保存向量模型标识、向量维度和向量内容。';
CREATE TABLE IF NOT EXISTS aic4j_memory_history (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '记忆变更历史主键 ID；自动递增', library_id BIGINT NOT NULL COMMENT '关联的记忆库 ID', entry_id BIGINT NOT NULL COMMENT '关联的记忆条目 ID',
 operation VARCHAR(24) NOT NULL COMMENT '历史变更操作：MANUAL_UPDATE=人工修改，CONFIRM=人工确认，UPDATE=更新，CANCEL=取消，COMPLETE=完成，REPLACE=替换', previous_content TEXT COMMENT '变更前的记忆正文；NULL=未设置', previous_event_time VARCHAR(80) COMMENT '变更前的事件时间原文；NULL=未设置',
 previous_event_state VARCHAR(20) COMMENT '变更前的事件状态：PLANNED=计划中，DONE=已完成，CANCELLED=已取消，UNKNOWN=未知；NULL=未设置', source_id VARCHAR(120) COMMENT '来源请求或任务标识；NULL=未设置', created_at DATETIME NOT NULL COMMENT '创建时间',
 INDEX idx_aic4j_history_entry (library_id,entry_id),
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='记忆变更历史表，保存条目修改前的内容和状态。';
CREATE TABLE IF NOT EXISTS aic4j_memory_history_event (
 id BIGINT PRIMARY KEY COMMENT '关联的记忆变更历史 ID', previous_start_date DATE COMMENT '变更前的事件开始日期；NULL=未设置', previous_end_date DATE COMMENT '变更前的事件结束日期（右边界）；NULL=未设置',
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='事件历史详情表，保存事件修改前的起止日期。';
CREATE TABLE IF NOT EXISTS aic4j_memory_audit (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '记忆审计记录主键 ID；自动递增', library_id BIGINT NOT NULL COMMENT '关联的记忆库 ID', entry_id BIGINT NOT NULL COMMENT '关联的记忆条目 ID',
 rule_id BIGINT COMMENT '关联的记忆规则 ID；NULL=未设置', subject_ref VARCHAR(256) COMMENT '记忆所属实体的引用标识；NULL=未设置', agent_id BIGINT COMMENT '关联的智能体 ID；NULL=未设置', source_id VARCHAR(120) COMMENT '来源请求或任务标识；NULL=未设置',
 type VARCHAR(16) COMMENT '记忆类型：FACT=事实，EVENT=事件，PROFILE=画像，SKILL=技能；NULL=未设置', action VARCHAR(24) COMMENT '记忆操作：ADD=新增，UPDATE=修改，AUTO_UPDATE=自动改期，AUTO_CANCEL=自动取消，AUTO_COMPLETE=自动完成，DEFER=待关联，RESOLVE=自动关联，MANUAL_RESOLVE=人工关联，SUPERSEDE=替代，CONFIRM=确认，DELETE=删除，MIGRATE=迁移；NULL=未设置', before_status VARCHAR(20) COMMENT '操作前的记忆状态：ACTIVE=有效，PENDING=待确认，DEFERRED=待关联，EXPIRED=已过期，SUPERSEDED=已替代，DELETED=已删除；NULL=未设置', after_status VARCHAR(20) COMMENT '操作后的记忆状态：ACTIVE=有效，PENDING=待确认，DEFERRED=待关联，EXPIRED=已过期，SUPERSEDED=已替代，DELETED=已删除；NULL=未设置',
 actor_kind VARCHAR(20) COMMENT '操作者类型：AUTOMATIC=自动抽取，MEMBER=后台成员，OPEN_API=第三方接口，PLATFORM=平台操作；NULL=未设置', created_at DATETIME NOT NULL COMMENT '创建时间',
 INDEX idx_aic4j_audit_library (library_id,id),
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='记忆审计表，记录记忆写入、更新、确认和删除操作。';
CREATE TABLE IF NOT EXISTS aic4j_memory_mount (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '记忆库挂载主键 ID；自动递增', agent_id BIGINT NOT NULL COMMENT '关联的智能体 ID', library_id BIGINT NOT NULL COMMENT '关联的记忆库 ID',
 access_mode VARCHAR(20) NOT NULL COMMENT '挂载权限：READ_ONLY=只读，READ_WRITE=读写', usage_hint VARCHAR(500) COMMENT '记忆库挂载的用途说明；NULL=未设置', rule_ids_json MEDIUMTEXT COMMENT '挂载允许使用的记忆规则 ID 列表，JSON 格式；NULL=未设置',
 entity_id_field VARCHAR(120) COMMENT '记忆挂载的实体标识来源字段，例如 userId；NULL=未设置', default_entity_id VARCHAR(120) COMMENT '百炼兼容接口默认实体 ID；NULL=请求未指定时跳过该库', UNIQUE KEY uk_aic4j_memory_mount (agent_id,library_id),
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='智能体记忆库挂载表，保存访问权限和实体标识配置。';
CREATE TABLE IF NOT EXISTS aic4j_memory_task (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '记忆抽取任务主键 ID；自动递增', library_id BIGINT NOT NULL COMMENT '关联的记忆库 ID', agent_id BIGINT NOT NULL COMMENT '关联的智能体 ID',
 rule_id BIGINT NOT NULL COMMENT '关联的记忆规则 ID', user_key VARCHAR(120) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL COMMENT '记忆所属实体标识，第三方调用时为隔离后的内部用户标识', source_id VARCHAR(120) NOT NULL COMMENT '来源请求或任务标识',
 status VARCHAR(24) NOT NULL COMMENT '记忆任务状态：PENDING=待处理，RUNNING=运行中，RETRY=待重试，COMPLETED=已完成，COMPLETED_EMPTY=完成但无新增，FAILED=失败，CANCELLED=已取消，EXPIRED=已过期', attempt_count INT NOT NULL DEFAULT 0 COMMENT '任务已尝试次数；默认 0', result_count INT NOT NULL DEFAULT 0 COMMENT '任务或请求处理得到的记忆条目数量；默认 0',
 error_code VARCHAR(40) COMMENT '任务失败错误码：EXTRACTION_FAILED=抽取失败，LEASE_EXPIRED=执行租约过期，BINDING_CHANGED=记忆挂载配置已变更；NULL=未设置', payload_cipher MEDIUMTEXT COMMENT '加密保存的待抽取对话内容；NULL=未设置', created_at DATETIME NOT NULL COMMENT '创建时间',
 updated_at DATETIME NOT NULL COMMENT '最后更新时间', expires_at DATETIME NOT NULL COMMENT '过期时间',
 INDEX idx_aic4j_task_library (library_id,id), INDEX idx_aic4j_task_work (status,updated_at),
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='记忆抽取任务表，保存异步任务状态、重试次数和加密载荷。';
CREATE TABLE IF NOT EXISTS aic4j_memory_external_request (
 id CHAR(36) PRIMARY KEY COMMENT '外部记忆请求 ID', agent_id BIGINT NOT NULL COMMENT '关联的智能体 ID', library_id BIGINT NOT NULL COMMENT '关联的记忆库 ID',
 subject_ref CHAR(64) NOT NULL COMMENT '记忆所属实体的引用标识', idempotency_hash CHAR(64) NOT NULL COMMENT '幂等键摘要，用于识别重复请求', payload_hash CHAR(64) NOT NULL COMMENT '请求内容摘要，用于识别幂等请求内容是否一致',
 status VARCHAR(24) NOT NULL COMMENT '外部记忆请求状态：PROCESSING=处理中，ACCEPTED=已受理，COMPLETED=已完成，COMPLETED_EMPTY=完成但无新增', result_count INT NOT NULL DEFAULT 0 COMMENT '任务或请求处理得到的记忆条目数量；默认 0', created_at DATETIME NOT NULL COMMENT '创建时间',
 UNIQUE KEY uk_aic4j_memory_external (agent_id,library_id,subject_ref,idempotency_hash),
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='开放接口请求幂等表，防止外部记忆写入任务重复提交。';
CREATE TABLE IF NOT EXISTS aic4j_kb_settings (
 id BIGINT PRIMARY KEY COMMENT '关联的知识库 ID', knowledge_code VARCHAR(120) COMMENT '知识库业务编码；NULL=未设置', business_scope VARCHAR(20) COMMENT '使用范围：AGENT=智能体，GLOBAL=全局，PRIVATE=私有；NULL=未设置', chunk_strategy VARCHAR(20) COMMENT '分片策略：SMART=智能推荐，ENTRY=按条目，SECTION=按章节条款，QUESTION=按问答，TEXT=按段落，AUTO=原有自动，CUSTOM=自定义长度，GENERAL=原有通用，PARAGRAPH=原有段落，QA=原有问答；NULL=未设置',
 status VARCHAR(20) COMMENT '知识库状态：ACTIVE=启用，INACTIVE=停用，DELETED=已删除；NULL=未设置', remark VARCHAR(500) COMMENT '备注说明；NULL=未设置', vector_instance_id BIGINT COMMENT '向量数据库连接配置 ID；NULL=未设置', embedding_model_id BIGINT COMMENT '向量化（Embedding）模型配置 ID；NULL=未设置', rerank_model_id BIGINT COMMENT '重排序（Rerank）模型配置 ID；NULL=未设置',
 created_at DATETIME COMMENT '创建时间；NULL=未设置', updated_at DATETIME COMMENT '最后更新时间；NULL=未设置',
 UNIQUE KEY uk_aic4j_kb_code (tenant_id, knowledge_code),
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='知识库检索设置表，保存切片策略、向量模型和重排序模型。';
CREATE TABLE IF NOT EXISTS aic4j_kb_document (
 id BIGINT PRIMARY KEY COMMENT '关联的知识文档 ID', document_code VARCHAR(120) COMMENT '文档业务编码；NULL=未设置', source_type VARCHAR(20) COMMENT '文档来源：FILE=文件，TEXT=文本，URL=网页地址，API=接口；NULL=未设置', source_uri VARCHAR(500) COMMENT '文档来源地址或资源引用；NULL=未设置',
 language VARCHAR(20) COMMENT '文档语言编码，例如 zh-CN=简体中文；NULL=未设置', status VARCHAR(20) COMMENT '文档状态：DRAFT=草稿，PARSING=解析中，PARSED=已解析，PENDING=待处理，PUBLISHED=已发布，OFFLINE=已下线，FAILED=失败，DELETED=已删除；NULL=未设置', current_version_id BIGINT COMMENT '文档当前引用的已发布版本 ID；NULL=未设置', remark VARCHAR(500) COMMENT '备注说明；NULL=未设置',
 tags_json MEDIUMTEXT COMMENT '文档检索标签，JSON 数组；NULL=未设置', created_at DATETIME COMMENT '创建时间；NULL=未设置', updated_at DATETIME COMMENT '最后更新时间；NULL=未设置',
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='知识文档元数据表，保存来源、状态和当前发布版本。';
CREATE TABLE IF NOT EXISTS aic4j_kb_version (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '知识文档版本主键 ID；自动递增', knowledge_id BIGINT NOT NULL COMMENT '关联的知识库 ID', document_id BIGINT NOT NULL COMMENT '关联的知识文档 ID',
 version_no VARCHAR(40) NOT NULL COMMENT '知识文档版本号', chunk_strategy VARCHAR(20) COMMENT '分片策略：SMART=智能推荐，ENTRY=按条目，SECTION=按章节条款，QUESTION=按问答，TEXT=按段落，AUTO=原有自动，CUSTOM=自定义长度，GENERAL=原有通用，PARAGRAPH=原有段落，QA=原有问答；NULL=未设置', chunk_count INT COMMENT '文档版本的分片数量；NULL=未设置', publish_status VARCHAR(20) COMMENT '发布状态：DRAFT=草稿，PUBLISHED=已发布，OFFLINE=已下线；NULL=未设置',
 vector_status VARCHAR(20) COMMENT '向量索引状态：ABSENT=未索引，PENDING=待索引，INDEXING=索引中，INDEXED=已索引，FAILED=失败，OFFLINE=已下线；NULL=未设置', action_reason VARCHAR(500) COMMENT '发布或下线操作填写的原因；NULL=未设置', created_at DATETIME COMMENT '创建时间；NULL=未设置', updated_at DATETIME COMMENT '最后更新时间；NULL=未设置',
 INDEX idx_aic4j_kb_version (document_id,id),
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='知识文档版本表，保存分片策略、发布状态和索引状态。';
CREATE TABLE IF NOT EXISTS aic4j_kb_chunk (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '知识分片主键 ID；自动递增', knowledge_id BIGINT NOT NULL COMMENT '关联的知识库 ID', document_id BIGINT NOT NULL COMMENT '关联的知识文档 ID',
 version_id BIGINT NOT NULL COMMENT '关联的知识文档版本 ID', chunk_no INT NOT NULL COMMENT '分片在文档版本中的序号', chunk_text MEDIUMTEXT NOT NULL COMMENT '知识分片的文本内容', vector_status VARCHAR(20) COMMENT '向量索引状态：ABSENT=未索引，PENDING=待索引，INDEXING=索引中，INDEXED=已索引，FAILED=失败，OFFLINE=已下线；NULL=未设置',
 created_at DATETIME COMMENT '创建时间；NULL=未设置', updated_at DATETIME COMMENT '最后更新时间；NULL=未设置', INDEX idx_aic4j_kb_chunk_version (version_id,chunk_no),
 INDEX idx_aic4j_kb_chunk_knowledge (knowledge_id,id),
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='知识分片表，保存文档版本拆分后的文本及向量索引状态。';
CREATE TABLE IF NOT EXISTS aic4j_kb_chunk_meta (
 id BIGINT PRIMARY KEY COMMENT '关联的知识分片 ID', metadata_json TEXT NOT NULL COMMENT '分片来源、章节等元数据的 JSON 内容',
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='知识分片元数据表，保存分片对应的结构化来源信息。';
CREATE TABLE IF NOT EXISTS aic4j_kb_unit (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '完整知识条目主键 ID；自动递增',
 knowledge_id BIGINT NOT NULL COMMENT '所属知识库 ID',
 document_id BIGINT NOT NULL COMMENT '所属文档 ID',
 version_id BIGINT NOT NULL COMMENT '所属文档版本 ID；不同版本的条目相互独立',
 unit_no INT NOT NULL COMMENT '完整条目在该文档版本中的顺序，从 1 开始',
 title VARCHAR(500) NOT NULL COMMENT '完整条目的标题，例如菜品名称或合同条款标题',
 content MEDIUMTEXT NOT NULL COMMENT '完整条目正文，按原文顺序保存',
 pages_json TEXT NOT NULL COMMENT '来源 PDF 物理页码数组的 JSON；空数组表示页码未知',
 source_resource_id BIGINT COMMENT '版本使用的原始文件资源 ID；NULL=未保存关联或旧文档',
 created_at DATETIME NOT NULL COMMENT '条目创建时间',
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_kb_unit_version (tenant_id, version_id, unit_no),
 INDEX idx_aic4j_kb_unit_document (tenant_id, knowledge_id, document_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='知识文档完整条目表，关联分片并支持按租户和版本回取完整上下文。';
CREATE TABLE IF NOT EXISTS aic4j_kb_recall (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '知识召回记录主键 ID；自动递增', knowledge_id BIGINT NOT NULL COMMENT '关联的知识库 ID', request_id VARCHAR(100) COMMENT '本次召回请求的唯一标识；NULL=未设置',
 query_text TEXT NOT NULL COMMENT '召回时输入的查询文本', top_k INT COMMENT '召回或重排序最终返回的最大条数；NULL=未设置', hit_count INT COMMENT '本次召回命中的分片数量；NULL=未设置', latency_ms BIGINT COMMENT '执行耗时，单位毫秒；NULL=未设置', result_status VARCHAR(20) COMMENT '召回结果：HIT=命中，NO_HIT=未命中，FAILED=失败；NULL=未设置',
 recall_mode VARCHAR(24) COMMENT '召回模式：HYBRID=向量和文本混合，MILVUS=向量召回，SQL_FALLBACK=SQL 文本降级，FAILED=失败；NULL=未设置', degrade_reason VARCHAR(500) COMMENT '召回降级或失败的原因；NULL=未设置', created_at DATETIME COMMENT '创建时间；NULL=未设置',
 INDEX idx_aic4j_kb_recall (knowledge_id,id),
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='知识召回记录表，记录查询、命中数、耗时和降级原因。';
CREATE TABLE IF NOT EXISTS aic4j_kb_task (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '知识索引任务主键 ID；自动递增', knowledge_id BIGINT NOT NULL COMMENT '关联的知识库 ID', document_id BIGINT NOT NULL COMMENT '关联的知识文档 ID',
 version_id BIGINT NOT NULL COMMENT '关联的知识文档版本 ID', task_type VARCHAR(30) COMMENT '索引任务类型：UPSERT_VECTOR=新增或更新向量索引；NULL=未设置', status VARCHAR(30) COMMENT '索引任务状态：PENDING=待处理，CLAIMED=处理中，SUCCEEDED=已完成，FAILED_RETRYING=等待重试，QUARANTINED=失败隔离，SUPERSEDED=已失效；NULL=未设置', retry_count INT COMMENT '知识索引任务重试次数；NULL=未设置',
 last_error_code VARCHAR(80) COMMENT '最近一次索引失败的错误码，例如 INDEX_FAILED=索引失败；NULL=未设置', total INT COMMENT '索引任务计划处理的总条数；NULL=未设置', done INT COMMENT '已完成的索引条数；NULL=未设置', available_at DATETIME COMMENT '待处理任务可执行时间；处理中用于记录领取时间；NULL=未设置', created_at DATETIME COMMENT '创建时间；NULL=未设置',
 INDEX idx_aic4j_kb_task (knowledge_id,id),
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='知识索引任务表，保存索引进度、状态和重试信息。';
CREATE TABLE IF NOT EXISTS aic4j_kb_resource (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '上传文件资源主键 ID；自动递增', original_name VARCHAR(255) COMMENT '上传文件的原始名称；NULL=未设置', mime_type VARCHAR(120) COMMENT '文件媒体类型，例如 application/pdf=PDF 文档；NULL=未设置',
 file_size BIGINT COMMENT '上传文件大小，单位字节；NULL=未设置', content LONGBLOB NOT NULL COMMENT '上传文件的原始二进制内容', created_at DATETIME COMMENT '创建时间；NULL=未设置',
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='知识文件资源表，保存上传文件的名称、类型和原始内容。';
CREATE TABLE IF NOT EXISTS aic4j_retrieval_model (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '检索模型配置主键 ID；自动递增', name VARCHAR(120) NOT NULL COMMENT '检索模型配置名称', model_type VARCHAR(20) NOT NULL COMMENT '检索模型类型：EMBEDDING=向量化，RERANK=重排序',
 provider VARCHAR(30) NOT NULL COMMENT '模型服务商编码：DEMO=本地演示，DEEPSEEK=深度求索，GLM=智谱，BAILIAN=阿里云百炼', model VARCHAR(120) NOT NULL COMMENT '厂商提供的模型标识或名称', base_url VARCHAR(500) NOT NULL COMMENT '服务连接地址',
 dimension INT COMMENT '向量维度；NULL=未设置', key_ciphertext TEXT NOT NULL COMMENT '加密保存的模型 API 密钥；空字符串表示待补充或该模型无需密钥', created_at DATETIME NOT NULL COMMENT '创建时间', updated_at DATETIME NOT NULL COMMENT '最后更新时间',
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='检索模型配置表，保存向量化与重排序模型连接配置。';
CREATE TABLE IF NOT EXISTS aic4j_vector_config (
 id BIGINT PRIMARY KEY COMMENT '当前租户的向量数据库配置 ID', name VARCHAR(120) NOT NULL COMMENT '向量数据库配置名称', base_url VARCHAR(500) NOT NULL COMMENT '服务连接地址',
 token_ciphertext TEXT NOT NULL COMMENT '加密保存的向量数据库访问凭据', created_at DATETIME NOT NULL COMMENT '创建时间', updated_at DATETIME NOT NULL COMMENT '最后更新时间',
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='向量数据库连接配置表，保存连接地址和加密后的访问凭据。';
CREATE TABLE IF NOT EXISTS aic4j_access_key (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '接入凭据主键 ID；自动递增', name VARCHAR(120) NOT NULL COMMENT '接入凭据名称', agent_id BIGINT NOT NULL COMMENT '关联的智能体 ID',
 token_hash CHAR(64) NOT NULL COMMENT '接入凭据的哈希摘要，数据库不保存凭据明文', prefix VARCHAR(24) NOT NULL COMMENT '接入凭据的展示前缀，不是完整令牌', enabled BOOLEAN NOT NULL DEFAULT TRUE COMMENT '启用状态：1=启用，0=停用；默认 1',
 created_at DATETIME NOT NULL COMMENT '创建时间', UNIQUE KEY uk_aic4j_access_hash (token_hash),
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='第三方接入凭据表，仅保存令牌哈希和展示前缀。';

-- 第三方实体映射；旧版未分命名空间的记忆保留原样。
CREATE TABLE IF NOT EXISTS aic4j_external_subject (
 id VARCHAR(80) PRIMARY KEY COMMENT '内部隔离实体 ID', access_key_id BIGINT NOT NULL COMMENT '关联的第三方接入凭据 ID', external_id VARCHAR(120) NOT NULL COMMENT '接入方传入的外部实体标识',
 created_at DATETIME NOT NULL COMMENT '创建时间', INDEX idx_aic4j_external_subject_key (access_key_id),
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='第三方实体隔离映射表';
CREATE TABLE IF NOT EXISTS aic4j_access_key_scope (
 id BIGINT PRIMARY KEY COMMENT '关联的接入凭据 ID', scope_id BIGINT NOT NULL COMMENT '接入方命名空间 ID', INDEX idx_aic4j_access_scope (scope_id),
 tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属租户 ID；1=aiLanggraph 历史租户；默认 1',
 INDEX idx_aic4j_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='接入凭据与接入方命名空间映射表';

-- 用户令牌只保存摘要，关联签发时的密钥版本；轮换或停用密钥后令牌立即失效。
CREATE TABLE IF NOT EXISTS aic4j_user_token (
 id CHAR(64) PRIMARY KEY COMMENT '第三方用户访问令牌的哈希摘要', tenant_id BIGINT NOT NULL COMMENT '所属租户 ID；1=aiLanggraph 历史租户', access_key_id BIGINT NOT NULL COMMENT '关联的第三方接入凭据 ID',
 access_key_hash CHAR(64) NOT NULL COMMENT '签发时的接入凭据哈希，凭据轮换后旧令牌失效', agent_id BIGINT NOT NULL COMMENT '关联的智能体 ID', scope_id BIGINT NOT NULL COMMENT '接入方命名空间 ID',
 subject_id VARCHAR(80) NOT NULL COMMENT '令牌绑定的内部隔离实体 ID', expires_at DATETIME NOT NULL COMMENT '过期时间', created_at DATETIME NOT NULL COMMENT '创建时间',
 revoked BOOLEAN NOT NULL DEFAULT FALSE COMMENT '用户访问令牌撤销状态：1=已撤销，0=未撤销；默认 0', INDEX idx_aic4j_user_token_expiry (tenant_id, expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='第三方用户短期访问令牌';

-- 平台账号、租户账号和业务数据独立于参考项目，现有工作区归入 aiLanggraph 租户。
CREATE TABLE IF NOT EXISTS aic4j_tenant (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '租户主键 ID；自动递增', code VARCHAR(64) NOT NULL COMMENT '租户登录编码，例如 ailanggraph=默认历史租户', name VARCHAR(120) NOT NULL COMMENT '租户名称',
 enabled BOOLEAN NOT NULL DEFAULT TRUE COMMENT '启用状态：1=启用，0=停用；默认 1', created_at DATETIME NOT NULL COMMENT '创建时间',
 UNIQUE KEY uk_aic4j_tenant_code (code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='租户主数据，停用时保留原有数据';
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
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='平台与租户管理账号，保存密码哈希及凭据状态';
CREATE TABLE IF NOT EXISTS aic4j_admin_session (
 id CHAR(64) PRIMARY KEY COMMENT '管理会话令牌的哈希摘要', user_id BIGINT NOT NULL COMMENT '关联的管理账号 ID', credential_version INT NOT NULL COMMENT '账号凭据版本，修改密码或状态后递增以使旧会话失效',
 workspace_tenant_id BIGINT NOT NULL DEFAULT 0 COMMENT '会话所属工作区租户 ID；0=平台工作区', csrf_token VARCHAR(64) NOT NULL COMMENT '当前会话的跨站请求伪造防护令牌',
 expires_at DATETIME NOT NULL COMMENT '过期时间', created_at DATETIME NOT NULL COMMENT '创建时间',
 INDEX idx_aic4j_session_user (user_id), INDEX idx_aic4j_session_expiry (expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='管理端会话，仅保存会话令牌哈希';
CREATE TABLE IF NOT EXISTS aic4j_memory_migration (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '记忆迁移记录主键 ID；自动递增', source_entry_id BIGINT NOT NULL COMMENT '历史迁移的原记忆条目 ID', target_tenant_id BIGINT NOT NULL COMMENT '管理操作或历史迁移的目标租户 ID',
 target_library_id BIGINT NOT NULL COMMENT '历史迁移的目标记忆库 ID', target_entry_id BIGINT NOT NULL COMMENT '历史迁移后生成的目标记忆条目 ID', target_subject VARCHAR(120) NOT NULL COMMENT '历史迁移的目标实体标识',
 operator_id BIGINT NOT NULL COMMENT '执行管理操作的账号 ID', created_at DATETIME NOT NULL COMMENT '创建时间',
 UNIQUE KEY uk_aic4j_migration_target (source_entry_id,target_tenant_id,target_library_id,target_subject),
 INDEX idx_aic4j_migration_entry (target_entry_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='历史记忆迁移审计和幂等记录';
CREATE TABLE IF NOT EXISTS aic4j_security_audit (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '安全审计记录主键 ID；自动递增', operator_id BIGINT NOT NULL COMMENT '执行管理操作的账号 ID', subject_tenant_id BIGINT NOT NULL COMMENT '操作者所属租户 ID；0=平台',
 target_tenant_id BIGINT NOT NULL COMMENT '管理操作或历史迁移的目标租户 ID', action VARCHAR(40) NOT NULL COMMENT '管理操作：TENANT_CREATE=创建租户，TENANT_ENABLE=启用租户，TENANT_DISABLE=停用租户，TENANT_ADMIN_CREATE=创建租户管理员，TENANT_ADMIN_ENABLE=启用租户管理员，TENANT_ADMIN_DISABLE=停用租户管理员，TENANT_ADMIN_PASSWORD_RESET=重置租户管理员密码，USER_CREATE=创建成员，USER_ENABLE=启用成员，USER_DISABLE=停用成员，USER_PASSWORD_RESET=重置成员密码，ROLE_CREATE=创建角色，ROLE_UPDATE=修改角色，ROLE_DELETE=删除角色，ROLE_GRANTS=角色授权，USER_ROLES=分配角色，TENANT_GRANTS=租户授权，PERMISSION_UPDATE=修改权限目录，TOOL_SERVER_CREATE=创建工具服务，TOOL_SERVER_UPDATE=修改工具服务，TOOL_SERVER_DELETE=删除工具服务，TOOL_PROBE_OK=发现成功，TOOL_PROBE_FAILED=发现失败，TOOL_SELECTION=审核工具开关，TOOL_BIND=挂载目录工具，TOOL_UNBIND=移除挂载，TOOL_CREATE=创建独立工具，TOOL_UPDATE=更新独立工具，TOOL_GRANT=调整凭据工具授权', target_id BIGINT COMMENT '管理操作涉及的目标记录 ID；NULL=未设置',
 created_at DATETIME NOT NULL COMMENT '创建时间', INDEX idx_aic4j_security_audit (target_tenant_id,id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='租户与账号管理操作审计';

-- 权限目录由代码注册，角色、授权和成员关联按租户隔离；已有业务记录不变。
CREATE TABLE IF NOT EXISTS aic4j_permission_catalog (
 code VARCHAR(100) PRIMARY KEY COMMENT '服务端注册的权限编码；menu=菜单，platform=平台，tenant=租户，tenants=租户管理，graph=图流程，agents=智能体，models=模型，prompts=提示词，knowledge=知识库，memory=记忆库，access=接入凭据，members=成员，roles=角色，permissions=权限，migration=迁移，docs=文档，read=查看，write=维护，recall=召回，run=执行，admin=管理员操作，grant=授权', label VARCHAR(120) NOT NULL COMMENT '权限展示名称', plane VARCHAR(16) NOT NULL COMMENT '权限所属范围：PLATFORM=平台管理，TENANT=租户工作区',
 kind VARCHAR(16) NOT NULL COMMENT '权限类型：MENU=菜单权限，API=接口权限', group_name VARCHAR(80) NOT NULL COMMENT '权限所属分组名称', enabled BOOLEAN NOT NULL DEFAULT TRUE COMMENT '启用状态：1=启用，0=停用；默认 1',
 sort_order INT NOT NULL DEFAULT 0 COMMENT '权限目录展示排序号，数字越小越靠前；默认 0'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='菜单和接口权限目录，权限编码由服务端注册';
CREATE TABLE IF NOT EXISTS aic4j_rbac_role (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '角色主键 ID；自动递增', tenant_id BIGINT NOT NULL COMMENT '所属范围 ID；0=平台角色，其他值=对应租户 ID', code VARCHAR(80) NOT NULL COMMENT '角色唯一编码；member-default=默认成员，role_ 前缀=自定义角色',
 name VARCHAR(120) NOT NULL COMMENT '角色名称', description VARCHAR(500) COMMENT '说明和描述；NULL=未设置', builtin BOOLEAN NOT NULL DEFAULT FALSE COMMENT '角色是否内置：1=系统内置，0=自定义；默认 0',
 enabled BOOLEAN NOT NULL DEFAULT TRUE COMMENT '启用状态：1=启用，0=停用；默认 1', created_at DATETIME NOT NULL COMMENT '创建时间',
 UNIQUE KEY uk_aic4j_role_code (tenant_id,code), INDEX idx_aic4j_role_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='平台或租户自定义角色';
CREATE TABLE IF NOT EXISTS aic4j_rbac_role_permission (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '角色权限关联主键 ID；自动递增', tenant_id BIGINT NOT NULL COMMENT '所属范围 ID；0=平台，其他值=对应租户 ID', role_id BIGINT NOT NULL COMMENT '关联的角色 ID',
 permission_code VARCHAR(100) NOT NULL COMMENT '权限编码，关联权限目录；menu=菜单，platform=平台，tenant=租户，tenants=租户管理，graph=图流程，agents=智能体，models=模型，prompts=提示词，knowledge=知识库，memory=记忆库，access=接入凭据，members=成员，roles=角色，permissions=权限，migration=迁移，docs=文档，read=查看，write=维护，recall=召回，run=执行，admin=管理员操作，grant=授权',
 UNIQUE KEY uk_aic4j_role_permission (tenant_id,role_id,permission_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='角色与菜单或接口权限的授权关系';
CREATE TABLE IF NOT EXISTS aic4j_rbac_user_role (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '用户角色关联主键 ID；自动递增', tenant_id BIGINT NOT NULL COMMENT '所属范围 ID；0=平台，其他值=对应租户 ID', user_id BIGINT NOT NULL COMMENT '关联的管理账号 ID',
 role_id BIGINT NOT NULL COMMENT '关联的角色 ID', UNIQUE KEY uk_aic4j_user_role (tenant_id,user_id,role_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='管理账号与角色的租户内关联';
CREATE TABLE IF NOT EXISTS aic4j_rbac_tenant_grant (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '租户权限授权主键 ID；自动递增', tenant_id BIGINT NOT NULL COMMENT '所属租户 ID；1=aiLanggraph 历史租户', permission_code VARCHAR(100) NOT NULL COMMENT '权限编码，关联权限目录；menu=菜单，platform=平台，tenant=租户，tenants=租户管理，graph=图流程，agents=智能体，models=模型，prompts=提示词，knowledge=知识库，memory=记忆库，access=接入凭据，members=成员，roles=角色，permissions=权限，migration=迁移，docs=文档，read=查看，write=维护，recall=召回，run=执行，admin=管理员操作，grant=授权',
 UNIQUE KEY uk_aic4j_tenant_grant (tenant_id,permission_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='平台授予租户的菜单和接口权限上限';
CREATE TABLE IF NOT EXISTS aic4j_rbac_init (
 id BIGINT PRIMARY KEY COMMENT '已初始化权限的租户 ID', completed_at DATETIME NOT NULL COMMENT '初始化完成时间'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='租户权限初始化记录，防止重启时重复授权';


-- 技能库增量补丁：仅新增本项目的表，不修改已有业务数据。
CREATE TABLE IF NOT EXISTS aic4j_skill (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '技能主键 ID，自动递增',
 tenant_id BIGINT NOT NULL COMMENT '所属租户 ID，运行时由服务端身份确定',
 code VARCHAR(64) NOT NULL COMMENT '技能唯一编码，使用小写字母、数字和连字符',
 name VARCHAR(120) NOT NULL COMMENT '技能显示名称',
 description VARCHAR(1024) NOT NULL COMMENT '技能用途及适用场景描述',
 category VARCHAR(80) NOT NULL DEFAULT '' COMMENT '技能分类；空字符串表示未分类',
 enabled TINYINT(1) NOT NULL DEFAULT 1 COMMENT '技能是否启用：1=启用，0=停用；默认 1',
 created_at DATETIME NOT NULL COMMENT '创建时间',
 updated_at DATETIME NOT NULL COMMENT '最近修改时间',
 UNIQUE KEY uk_skill_tenant_code (tenant_id,code), KEY idx_skill_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='技能库基础信息表，按租户保存可复用技能。';

CREATE TABLE IF NOT EXISTS aic4j_skill_version (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '技能版本主键 ID，自动递增',
 tenant_id BIGINT NOT NULL COMMENT '所属租户 ID',
 skill_id BIGINT NOT NULL COMMENT '所属技能 ID',
 version_no VARCHAR(40) NOT NULL COMMENT '版本号，例如 1.0.0',
 status VARCHAR(16) NOT NULL DEFAULT 'DRAFT' COMMENT '版本状态：DRAFT=草稿，PENDING=待审核，PUBLISHED=已发布，OFFLINE=已下线；默认 DRAFT',
 markdown MEDIUMTEXT NOT NULL COMMENT '技能说明正文，采用 SKILL.md 格式',
 triggers_json TEXT NOT NULL COMMENT '自动触发词 JSON 数组；空数组表示不按关键词触发',
 tool_ids_json TEXT NOT NULL COMMENT '允许技能调用的智能体工具编码 JSON 数组；空数组表示不使用工具',
 scripts_enabled TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否允许隔离执行技能脚本：1=允许，0=不允许；默认 0',
 knowledge_mode VARCHAR(12) NOT NULL DEFAULT 'INHERIT' COMMENT '知识策略：INHERIT=继承图流程，REQUIRE=必须检索，OFF=不检索；默认 INHERIT',
 memory_mode VARCHAR(12) NOT NULL DEFAULT 'INHERIT' COMMENT '记忆策略：INHERIT=继承图流程，REQUIRE=必须检索，OFF=不检索；默认 INHERIT',
 input_schema_json TEXT NOT NULL COMMENT '输入参数 JSON Schema；空对象表示未配置',
 output_schema_json TEXT NOT NULL COMMENT '输出参数 JSON Schema；空对象表示未配置',
 created_at DATETIME NOT NULL COMMENT '版本创建时间',
 published_at DATETIME NULL COMMENT '发布时间；NULL=尚未发布',
 UNIQUE KEY uk_skill_version (tenant_id,skill_id,version_no), KEY idx_skill_version_status (tenant_id,skill_id,status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='技能版本表，保存操作说明、触发条件、资源策略和工具授权。';

CREATE TABLE IF NOT EXISTS aic4j_skill_asset (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '技能资源主键 ID，自动递增',
 tenant_id BIGINT NOT NULL COMMENT '所属租户 ID',
 version_id BIGINT NOT NULL COMMENT '所属技能版本 ID',
 file_path VARCHAR(500) NOT NULL COMMENT '技能包内相对路径，仅允许 references、assets 或 scripts 目录',
 file_content MEDIUMBLOB NOT NULL COMMENT '技能资源文件内容',
 file_size BIGINT NOT NULL COMMENT '文件大小，单位为字节',
 UNIQUE KEY uk_skill_asset_path (tenant_id,version_id,file_path), KEY idx_skill_asset_version (tenant_id,version_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='技能包资源表，保存参考资料、模板和脚本文件。';

CREATE TABLE IF NOT EXISTS aic4j_agent_skill (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '智能体技能挂载主键 ID，自动递增',
 tenant_id BIGINT NOT NULL COMMENT '所属租户 ID',
 agent_id BIGINT NOT NULL COMMENT '所属智能体 ID',
 skill_id BIGINT NOT NULL COMMENT '挂载的技能 ID',
 version_id BIGINT NOT NULL COMMENT '固定使用的已发布技能版本 ID',
 trigger_mode VARCHAR(12) NOT NULL DEFAULT 'AUTO' COMMENT '触发方式：AUTO=自动发现，EXPLICIT=仅显式指定；默认 AUTO',
 priority INT NOT NULL DEFAULT 100 COMMENT '匹配优先级，数字越小越优先；默认 100',
 enabled TINYINT(1) NOT NULL DEFAULT 1 COMMENT '挂载是否启用：1=启用，0=停用；默认 1',
 created_at DATETIME NOT NULL COMMENT '挂载创建时间',
 updated_at DATETIME NOT NULL COMMENT '最近修改时间',
 UNIQUE KEY uk_agent_skill (tenant_id,agent_id,skill_id), KEY idx_agent_skill_enabled (tenant_id,agent_id,enabled)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='智能体技能挂载表，控制技能版本、触发方式和优先级。';

CREATE TABLE IF NOT EXISTS aic4j_skill_run (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '技能运行记录主键 ID，自动递增',
 tenant_id BIGINT NOT NULL COMMENT '所属租户 ID',
 agent_id BIGINT NOT NULL COMMENT '执行技能的智能体 ID',
 skill_id BIGINT NOT NULL COMMENT '执行的技能 ID',
 version_id BIGINT NOT NULL COMMENT '本次固定执行的技能版本 ID',
 access_key_id BIGINT NULL COMMENT '第三方接入凭据 ID；NULL=管理端调用',
 subject_hash CHAR(64) NOT NULL COMMENT '用户实体标识摘要，不保存明文用户标识',
 trigger_source VARCHAR(16) NOT NULL COMMENT '触发来源：EXPLICIT=显式指定，RULE=规则匹配，MODEL=模型选择',
 status VARCHAR(16) NOT NULL DEFAULT 'RUNNING' COMMENT '运行状态：RUNNING=执行中，SUCCESS=成功，FAILED=失败；默认 RUNNING',
 detail_json MEDIUMTEXT NOT NULL COMMENT '脱敏的技能选择和步骤信息，JSON 格式',
 created_at DATETIME NOT NULL COMMENT '运行开始时间',
 completed_at DATETIME NULL COMMENT '运行结束时间；NULL=尚未结束',
 KEY idx_skill_run_tenant (tenant_id,created_at), KEY idx_skill_run_agent (tenant_id,agent_id,created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='技能运行审计表，记录命中版本、授权主体摘要和运行结果。';

CREATE TABLE IF NOT EXISTS aic4j_skill_test_case (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '技能测试用例主键 ID，自动递增',
 tenant_id BIGINT NOT NULL COMMENT '所属租户 ID',
 skill_id BIGINT NOT NULL COMMENT '所属技能 ID',
 name VARCHAR(120) NOT NULL COMMENT '测试用例名称',
 input_text TEXT NOT NULL COMMENT '测试输入内容',
 expected_text TEXT NOT NULL COMMENT '人工配置的预期结果或检查说明',
 created_at DATETIME NOT NULL COMMENT '测试用例创建时间',
 updated_at DATETIME NOT NULL COMMENT '测试用例最近修改时间',
 KEY idx_skill_case (tenant_id,skill_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='技能测试用例表，供调试和回归评估使用。';

CREATE TABLE IF NOT EXISTS aic4j_access_skill_scope (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '凭据技能授权主键 ID，自动递增',
 tenant_id BIGINT NOT NULL COMMENT '所属租户 ID',
 access_key_id BIGINT NOT NULL COMMENT '授权的第三方接入凭据 ID',
 skill_id BIGINT NOT NULL COMMENT '允许该凭据使用的技能 ID',
 created_at DATETIME NOT NULL COMMENT '授权创建时间',
 UNIQUE KEY uk_access_skill_scope (tenant_id,access_key_id,skill_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='第三方凭据与技能的授权关系；没有记录时不得使用该技能。';

CREATE TABLE IF NOT EXISTS aic4j_skill_permission_init (
 id BIGINT PRIMARY KEY COMMENT '完成技能权限初始化的租户 ID',
 completed_at DATETIME NOT NULL COMMENT '技能权限初始化完成时间'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='技能权限迁移标记，防止重启时恢复被撤销的授权。';

CREATE TABLE IF NOT EXISTS aic4j_skill_review (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '技能审核记录主键 ID，自动递增',
 tenant_id BIGINT NOT NULL COMMENT '所属租户 ID',
 skill_id BIGINT NOT NULL COMMENT '所属技能 ID',
 version_id BIGINT NOT NULL COMMENT '审核的技能版本 ID',
 operator_id BIGINT NOT NULL COMMENT '审核操作人 ID；0=系统测试',
 action VARCHAR(16) NOT NULL COMMENT '审核动作：SUBMIT=提交审核，APPROVE=审核通过，REJECT=驳回',
 note VARCHAR(500) NOT NULL DEFAULT '' COMMENT '审核说明；空字符串表示未填写',
 created_at DATETIME NOT NULL COMMENT '审核操作时间',
 KEY idx_skill_review (tenant_id,version_id,created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='技能版本审核记录表，保存提交、通过和驳回的操作轨迹。';

CREATE TABLE IF NOT EXISTS aic4j_skill_evaluation (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '技能评估记录主键 ID，自动递增',
 tenant_id BIGINT NOT NULL COMMENT '所属租户 ID',
 skill_id BIGINT NOT NULL COMMENT '被评估技能 ID',
 version_id BIGINT NOT NULL COMMENT '本次使用的技能版本 ID',
 case_id BIGINT NOT NULL COMMENT '测试用例 ID',
 agent_id BIGINT NOT NULL COMMENT '运行测试的智能体 ID',
 status VARCHAR(16) NOT NULL COMMENT '评估状态：RUNNING=运行中，PASS=通过，FAIL=未通过，MANUAL=待人工评估，ERROR=执行出错',
 elapsed_ms BIGINT NULL COMMENT '执行耗时，单位毫秒；NULL=尚未结束',
 input_tokens BIGINT NULL COMMENT '模型输入 Token 数；NULL=模型未提供或尚未统计',
 output_tokens BIGINT NULL COMMENT '模型输出 Token 数；NULL=模型未提供或尚未统计',
 created_at DATETIME NOT NULL COMMENT '评估开始时间',
 completed_at DATETIME NULL COMMENT '评估结束时间；NULL=尚未结束',
 KEY idx_skill_evaluation (tenant_id,skill_id,created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='技能测试评估记录表，保存用例、版本、结果和耗时。';

-- RAG 结构化表格增量补丁。仅创建新表，不修改、删除或迁移既有记录。
-- 租户 ID 必须由服务端可信上下文写入，不能使用固定默认租户。
CREATE TABLE IF NOT EXISTS aic4j_rag_table (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '结构化表格主键，自动递增',
  tenant_id BIGINT NOT NULL COMMENT '所属租户 ID，由服务端认证上下文写入',
  knowledge_id BIGINT NOT NULL COMMENT '所属知识库 ID',
  document_id BIGINT NOT NULL COMMENT '所属文档 ID',
  version_id BIGINT NOT NULL COMMENT '所属文档版本 ID',
  sheet_name VARCHAR(255) NOT NULL COMMENT '原始工作表名称或文档表格的来源名称',
  sheet_index INT NOT NULL COMMENT '原始工作表或文档表格序号，从 0 开始',
  header_row INT NOT NULL COMMENT '候选表头的原始行号，从 1 开始',
  row_count INT NOT NULL DEFAULT 0 COMMENT '已读取的数据行数，Excel 跳过全空行；默认 0 表示尚无数据行',
  column_count INT NOT NULL DEFAULT 0 COMMENT '候选表头范围内的列数；默认 0 表示尚无列',
  complete TINYINT(1) NOT NULL DEFAULT 0 COMMENT '解析状态：0=尚未完整读取，1=已完整读取；默认 0',
  complex_header TINYINT(1) NOT NULL DEFAULT 0 COMMENT '结构可靠性：0=未检测到不确定结构，1=包含合并或图片等不确定结构；默认 0',
  hidden_sheet TINYINT(1) NOT NULL DEFAULT 0 COMMENT '工作表可见性：0=可见，1=隐藏；默认 0',
  created_at DATETIME NOT NULL COMMENT '创建时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_rag_table_sheet (tenant_id, version_id, sheet_index),
  KEY idx_rag_table_knowledge (tenant_id, knowledge_id, version_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='RAG 结构化表格，记录文档来源、版本和解析状态';

CREATE TABLE IF NOT EXISTS aic4j_rag_column (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '结构化表格列主键，自动递增',
  tenant_id BIGINT NOT NULL COMMENT '所属租户 ID，由服务端认证上下文写入',
  table_id BIGINT NOT NULL COMMENT '所属结构化表格 ID',
  source_column INT NOT NULL COMMENT '原始列号，从 1 开始',
  header_text VARCHAR(1024) NOT NULL COMMENT '原始表头文本，空字符串表示表头为空',
  reliable TINYINT(1) NOT NULL DEFAULT 1 COMMENT '精确匹配可靠性：0=存在不确定内容，1=当前值可直接匹配；默认 1',
  PRIMARY KEY (id),
  UNIQUE KEY uk_rag_column_source (tenant_id, table_id, source_column),
  KEY idx_rag_column_table (tenant_id, table_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='RAG 结构化表格列，保留原始列号及表头';

CREATE TABLE IF NOT EXISTS aic4j_rag_cell (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '结构化表格单元格主键，自动递增',
  tenant_id BIGINT NOT NULL COMMENT '所属租户 ID，由服务端认证上下文写入',
  table_id BIGINT NOT NULL COMMENT '所属结构化表格 ID',
  column_id BIGINT NOT NULL COMMENT '所属表格列 ID',
  source_row INT NOT NULL COMMENT '原始行号，从 1 开始',
  source_column INT NOT NULL COMMENT '原始列号，从 1 开始',
  value_type VARCHAR(16) NOT NULL COMMENT '值类型：MISSING=缺失，EMPTY=空值，TEXT=文本，NUMBER=数值，DATETIME=日期，BOOLEAN=布尔，ERROR=错误',
  raw_value MEDIUMTEXT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL COMMENT '单元格原始内容；空字符串表示原值为空或不可读取',
  display_value MEDIUMTEXT NOT NULL COMMENT '按照源文档格式生成的显示值',
  number_value VARCHAR(128) DEFAULT NULL COMMENT '可靠数值的十进制文本；NULL=没有可用数值',
  date_value DATETIME(6) DEFAULT NULL COMMENT '可靠的日期时间；NULL=没有可用日期',
  formula_text TEXT NOT NULL COMMENT '原始公式；空字符串表示单元格不是公式',
  reliable TINYINT(1) NOT NULL DEFAULT 1 COMMENT '值可靠性：0=公式、错误或精度不确定，1=可直接匹配；默认 1',
  hidden_row TINYINT(1) NOT NULL DEFAULT 0 COMMENT '行可见性：0=可见，1=隐藏；默认 0',
  PRIMARY KEY (id),
  UNIQUE KEY uk_rag_cell_position (tenant_id, table_id, source_row, source_column),
  KEY idx_rag_cell_query (tenant_id, table_id, column_id, reliable, source_row)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='RAG 结构化表格单元格，保留原始行列和值';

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

-- 仅新建策略表。原智能体没有行时仍按命中知识才校对，首次主动保存后才插入。
CREATE TABLE IF NOT EXISTS aic4j_graph_policy (
    id BIGINT NOT NULL PRIMARY KEY COMMENT '关联的智能体 ID，沿用智能体主键',
    tenant_id BIGINT NOT NULL COMMENT '所属租户 ID，由当前授权上下文提供',
    review_mode VARCHAR(16) NOT NULL DEFAULT 'EVIDENCE' COMMENT '回答校对策略，EVIDENCE=有知识证据时校对（默认），ALWAYS=始终校对，OFF=不额外调用模型校对',
    INDEX idx_graph_policy_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='智能体图流程策略，控制回答是否经过模型校对';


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
