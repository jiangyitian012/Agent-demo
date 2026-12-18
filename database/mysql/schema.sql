-- 所有表属于独立的 ai-lg4j 数据库。
CREATE TABLE IF NOT EXISTS ai_prompt (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, name VARCHAR(120) NOT NULL,
 content TEXT NOT NULL, description VARCHAR(500)
) DEFAULT CHARSET=utf8mb4 COMMENT='提示词模板表，保存提示词正文、名称和使用说明。';
CREATE TABLE IF NOT EXISTS ai_knowledge (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, name VARCHAR(120) NOT NULL,
 description VARCHAR(500)
) DEFAULT CHARSET=utf8mb4 COMMENT='知识库基础信息表，保存知识库名称和描述。';
CREATE TABLE IF NOT EXISTS ai_document (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, knowledge_id BIGINT NOT NULL,
 name VARCHAR(200) NOT NULL, content MEDIUMTEXT NOT NULL,
 INDEX idx_document_knowledge (knowledge_id)
) DEFAULT CHARSET=utf8mb4 COMMENT='知识文档表，保存文档正文及所属知识库。';
CREATE TABLE IF NOT EXISTS ai_memory_library (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, name VARCHAR(120) NOT NULL,
 description VARCHAR(500)
) DEFAULT CHARSET=utf8mb4 COMMENT='记忆库基础信息表，保存记忆库名称和描述。';
CREATE TABLE IF NOT EXISTS ai_memory_entry (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, library_id BIGINT NOT NULL,
 user_key VARCHAR(120) NOT NULL, content TEXT NOT NULL,
 INDEX idx_memory_user (library_id, user_key)
) DEFAULT CHARSET=utf8mb4 COMMENT='长期记忆条目表，按记忆库和用户标识保存记忆内容。';
CREATE TABLE IF NOT EXISTS ai_agent (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, name VARCHAR(120) NOT NULL,
 description VARCHAR(500), provider VARCHAR(30) NOT NULL,
 model VARCHAR(120) NOT NULL, prompt_id BIGINT, knowledge_id BIGINT, memory_library_id BIGINT
) DEFAULT CHARSET=utf8mb4 COMMENT='智能体配置表，保存模型、提示词、知识库和记忆库绑定。';
CREATE TABLE IF NOT EXISTS aic4j_agent_options (
 id BIGINT PRIMARY KEY, history_turns INT NOT NULL DEFAULT 6, voice_mode VARCHAR(20) NOT NULL DEFAULT 'TEXT',
 asr_config_id BIGINT, tts_config_id BIGINT, voice_id VARCHAR(30) NOT NULL DEFAULT 'stella'
) DEFAULT CHARSET=utf8mb4 COMMENT='智能体运行选项表，保存对话轮数和语音能力配置。';
CREATE TABLE IF NOT EXISTS aic4j_tool_model (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, name VARCHAR(120) NOT NULL, provider VARCHAR(30) NOT NULL,
 capability VARCHAR(16) NOT NULL, key_ciphertext TEXT NOT NULL,
 INDEX idx_aic4j_tool_capability (capability)
) DEFAULT CHARSET=utf8mb4 COMMENT='工具模型配置表，保存文档解析和语音模型密文配置。';
CREATE TABLE IF NOT EXISTS ai_model_config (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, name VARCHAR(120) NOT NULL,
 provider VARCHAR(30) NOT NULL, model VARCHAR(120) NOT NULL,
 key_ciphertext TEXT NOT NULL,
 UNIQUE KEY uk_model_provider_name (provider, model)
) DEFAULT CHARSET=utf8mb4 COMMENT='对话模型配置表，保存服务商、模型标识和加密后的密钥。';
INSERT INTO ai_prompt (id,name,content,description)
 SELECT 1,'通用助手','你是一个严谨、友好的 AI 助手。优先使用给定的上下文回答，不确定时如实说明。','内置示例提示词'
 WHERE NOT EXISTS (SELECT id FROM ai_prompt WHERE id=1);
INSERT INTO ai_agent (id,name,description,provider,model,prompt_id)
 SELECT 1,'智能助手','智能对话与 AI 能力配置','DEMO','local-demo',1
 WHERE NOT EXISTS (SELECT id FROM ai_agent WHERE id=1);

-- 以下是独立项目新增的数据表，不修改参考项目或已有表中的记录。
CREATE TABLE IF NOT EXISTS aic4j_memory_library_meta (
 id BIGINT PRIMARY KEY, created_at DATETIME NOT NULL, updated_at DATETIME NOT NULL
) DEFAULT CHARSET=utf8mb4 COMMENT='记忆库元数据表，保存记忆库的创建和更新时间。';
CREATE TABLE IF NOT EXISTS aic4j_memory_rule (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, library_id BIGINT NOT NULL,
 type VARCHAR(16) NOT NULL, name VARCHAR(120) NOT NULL, description VARCHAR(500),
 instruction TEXT, auto_update BOOLEAN NOT NULL DEFAULT TRUE, ttl_days INT,
 extraction_mode VARCHAR(20) NOT NULL DEFAULT 'INSTRUCTION', fields_json MEDIUMTEXT,
 created_at DATETIME NOT NULL, updated_at DATETIME NOT NULL,
 INDEX idx_aic4j_rule_library (library_id)
) DEFAULT CHARSET=utf8mb4 COMMENT='记忆规则表，保存事实、事件、画像和技能的抽取规则。';
CREATE TABLE IF NOT EXISTS aic4j_memory_detail (
 id BIGINT PRIMARY KEY, rule_id BIGINT, agent_id BIGINT, source_id VARCHAR(120),
 type VARCHAR(16), field_name VARCHAR(120), field_code VARCHAR(64),
 status VARCHAR(20), event_time VARCHAR(80), event_state VARCHAR(20),
 captured_at DATETIME, expires_at DATETIME,
 INDEX idx_aic4j_detail_rule (rule_id)
) DEFAULT CHARSET=utf8mb4 COMMENT='记忆详情表，保存条目类型、规则字段和有效期状态。';
CREATE TABLE IF NOT EXISTS aic4j_memory_event (
 id BIGINT PRIMARY KEY, start_date DATE, end_date DATE, precision_name VARCHAR(16),
 timezone_name VARCHAR(40), last_source_at DATETIME, last_source_task_id BIGINT
) DEFAULT CHARSET=utf8mb4 COMMENT='事件记忆表，保存结构化日期、时区和来源信息。';
CREATE TABLE IF NOT EXISTS aic4j_memory_deferred (
 id BIGINT PRIMARY KEY, operation VARCHAR(20) NOT NULL, target_text VARCHAR(80)
) DEFAULT CHARSET=utf8mb4 COMMENT='待核实记忆变更表，保存操作类型和待匹配目标。';
CREATE TABLE IF NOT EXISTS aic4j_memory_deferred_context (
   id BIGINT PRIMARY KEY, payload_cipher LONGTEXT NOT NULL, expires_at DATETIME NOT NULL
  ) DEFAULT CHARSET=utf8mb4 COMMENT='待核实记忆上下文表，加密保存用于后续确认的上下文。';
CREATE TABLE IF NOT EXISTS aic4j_memory_semantic_config (
 id BIGINT PRIMARY KEY, embedding_model_id BIGINT NOT NULL, enabled BOOLEAN NOT NULL DEFAULT TRUE,
 updated_at DATETIME NOT NULL
) DEFAULT CHARSET=utf8mb4 COMMENT='记忆语义索引配置表，保存向量模型和启用状态。';
CREATE TABLE IF NOT EXISTS aic4j_memory_vector (
 id BIGINT PRIMARY KEY, model_id BIGINT NOT NULL, content_hash CHAR(64) NOT NULL,
 dimension INT NOT NULL, vector_json MEDIUMTEXT NOT NULL, updated_at DATETIME NOT NULL
) DEFAULT CHARSET=utf8mb4 COMMENT='记忆向量表，保存向量模型标识、向量维度和向量内容。';
CREATE TABLE IF NOT EXISTS aic4j_memory_history (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, library_id BIGINT NOT NULL, entry_id BIGINT NOT NULL,
 operation VARCHAR(24) NOT NULL, previous_content TEXT, previous_event_time VARCHAR(80),
 previous_event_state VARCHAR(20), source_id VARCHAR(120), created_at DATETIME NOT NULL,
 INDEX idx_aic4j_history_entry (library_id,entry_id)
) DEFAULT CHARSET=utf8mb4 COMMENT='记忆变更历史表，保存条目修改前的内容和状态。';
CREATE TABLE IF NOT EXISTS aic4j_memory_history_event (
 id BIGINT PRIMARY KEY, previous_start_date DATE, previous_end_date DATE
) DEFAULT CHARSET=utf8mb4 COMMENT='事件历史详情表，保存事件修改前的起止日期。';
CREATE TABLE IF NOT EXISTS aic4j_memory_audit (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, library_id BIGINT NOT NULL, entry_id BIGINT NOT NULL,
 rule_id BIGINT, subject_ref VARCHAR(256), agent_id BIGINT, source_id VARCHAR(120),
 type VARCHAR(16), action VARCHAR(24), before_status VARCHAR(20), after_status VARCHAR(20),
 actor_kind VARCHAR(20), created_at DATETIME NOT NULL,
 INDEX idx_aic4j_audit_library (library_id,id)
) DEFAULT CHARSET=utf8mb4 COMMENT='记忆审计表，记录记忆写入、更新、确认和删除操作。';
CREATE TABLE IF NOT EXISTS aic4j_memory_mount (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, agent_id BIGINT NOT NULL, library_id BIGINT NOT NULL,
 access_mode VARCHAR(20) NOT NULL, usage_hint VARCHAR(500), rule_ids_json MEDIUMTEXT,
 entity_id_field VARCHAR(120), UNIQUE KEY uk_aic4j_memory_mount (agent_id,library_id)
) DEFAULT CHARSET=utf8mb4 COMMENT='智能体记忆库挂载表，保存访问权限和实体标识配置。';
CREATE TABLE IF NOT EXISTS aic4j_memory_task (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, library_id BIGINT NOT NULL, agent_id BIGINT NOT NULL,
 rule_id BIGINT NOT NULL, user_key VARCHAR(120) NOT NULL, source_id VARCHAR(120) NOT NULL,
 status VARCHAR(24) NOT NULL, attempt_count INT NOT NULL DEFAULT 0, result_count INT NOT NULL DEFAULT 0,
 error_code VARCHAR(40), payload_cipher MEDIUMTEXT, created_at DATETIME NOT NULL,
 updated_at DATETIME NOT NULL, expires_at DATETIME NOT NULL,
 INDEX idx_aic4j_task_library (library_id,id), INDEX idx_aic4j_task_work (status,updated_at)
) DEFAULT CHARSET=utf8mb4 COMMENT='记忆抽取任务表，保存异步任务状态、重试次数和加密载荷。';
CREATE TABLE IF NOT EXISTS aic4j_memory_external_request (
 id CHAR(36) PRIMARY KEY, agent_id BIGINT NOT NULL, library_id BIGINT NOT NULL,
 subject_ref CHAR(64) NOT NULL, idempotency_hash CHAR(64) NOT NULL, payload_hash CHAR(64) NOT NULL,
 status VARCHAR(24) NOT NULL, result_count INT NOT NULL DEFAULT 0, created_at DATETIME NOT NULL,
 UNIQUE KEY uk_aic4j_memory_external (agent_id,library_id,subject_ref,idempotency_hash)
) DEFAULT CHARSET=utf8mb4 COMMENT='开放接口请求幂等表，防止外部记忆写入任务重复提交。';
CREATE TABLE IF NOT EXISTS aic4j_kb_settings (
 id BIGINT PRIMARY KEY, knowledge_code VARCHAR(120), business_scope VARCHAR(20), chunk_strategy VARCHAR(20),
 status VARCHAR(20), remark VARCHAR(500), vector_instance_id BIGINT, embedding_model_id BIGINT, rerank_model_id BIGINT,
 created_at DATETIME, updated_at DATETIME,
 UNIQUE KEY uk_aic4j_kb_code (knowledge_code)
) DEFAULT CHARSET=utf8mb4 COMMENT='知识库检索设置表，保存切片策略、向量模型和重排序模型。';
CREATE TABLE IF NOT EXISTS aic4j_kb_document (
 id BIGINT PRIMARY KEY, document_code VARCHAR(120), source_type VARCHAR(20), source_uri VARCHAR(500),
 language VARCHAR(20), status VARCHAR(20), current_version_id BIGINT, remark VARCHAR(500),
 created_at DATETIME, updated_at DATETIME
) DEFAULT CHARSET=utf8mb4 COMMENT='知识文档元数据表，保存来源、状态和当前发布版本。';
CREATE TABLE IF NOT EXISTS aic4j_kb_version (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, knowledge_id BIGINT NOT NULL, document_id BIGINT NOT NULL,
 version_no VARCHAR(40) NOT NULL, chunk_strategy VARCHAR(20), chunk_count INT, publish_status VARCHAR(20),
 vector_status VARCHAR(20), action_reason VARCHAR(500), created_at DATETIME, updated_at DATETIME,
 INDEX idx_aic4j_kb_version (document_id,id)
) DEFAULT CHARSET=utf8mb4 COMMENT='知识文档版本表，保存分片策略、发布状态和索引状态。';
CREATE TABLE IF NOT EXISTS aic4j_kb_chunk (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, knowledge_id BIGINT NOT NULL, document_id BIGINT NOT NULL,
 version_id BIGINT NOT NULL, chunk_no INT NOT NULL, chunk_text MEDIUMTEXT NOT NULL, vector_status VARCHAR(20),
 created_at DATETIME, updated_at DATETIME, INDEX idx_aic4j_kb_chunk_version (version_id,chunk_no),
 INDEX idx_aic4j_kb_chunk_knowledge (knowledge_id,id)
) DEFAULT CHARSET=utf8mb4 COMMENT='知识分片表，保存文档版本拆分后的文本及向量索引状态。';
CREATE TABLE IF NOT EXISTS aic4j_kb_chunk_meta (
 id BIGINT PRIMARY KEY, metadata_json TEXT NOT NULL
) DEFAULT CHARSET=utf8mb4 COMMENT='知识分片元数据表，保存分片对应的结构化来源信息。';
CREATE TABLE IF NOT EXISTS aic4j_kb_recall (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, knowledge_id BIGINT NOT NULL, request_id VARCHAR(100),
 query_text TEXT NOT NULL, top_k INT, hit_count INT, latency_ms BIGINT, result_status VARCHAR(20),
 recall_mode VARCHAR(24), degrade_reason VARCHAR(500), created_at DATETIME,
 INDEX idx_aic4j_kb_recall (knowledge_id,id)
) DEFAULT CHARSET=utf8mb4 COMMENT='知识召回记录表，记录查询、命中数、耗时和降级原因。';
CREATE TABLE IF NOT EXISTS aic4j_kb_task (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, knowledge_id BIGINT NOT NULL, document_id BIGINT NOT NULL,
 version_id BIGINT NOT NULL, task_type VARCHAR(30), status VARCHAR(30), retry_count INT,
 last_error_code VARCHAR(80), total INT, done INT, available_at DATETIME, created_at DATETIME,
 INDEX idx_aic4j_kb_task (knowledge_id,id)
) DEFAULT CHARSET=utf8mb4 COMMENT='知识索引任务表，保存索引进度、状态和重试信息。';
CREATE TABLE IF NOT EXISTS aic4j_kb_resource (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, original_name VARCHAR(255), mime_type VARCHAR(120),
 file_size BIGINT, content LONGBLOB NOT NULL, created_at DATETIME
) DEFAULT CHARSET=utf8mb4 COMMENT='知识文件资源表，保存上传文件的名称、类型和原始内容。';
CREATE TABLE IF NOT EXISTS aic4j_retrieval_model (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, name VARCHAR(120) NOT NULL, model_type VARCHAR(20) NOT NULL,
 provider VARCHAR(30) NOT NULL, model VARCHAR(120) NOT NULL, base_url VARCHAR(500) NOT NULL,
 dimension INT, key_ciphertext TEXT NOT NULL, created_at DATETIME NOT NULL, updated_at DATETIME NOT NULL
) DEFAULT CHARSET=utf8mb4 COMMENT='检索模型配置表，保存向量化与重排序模型连接配置。';
CREATE TABLE IF NOT EXISTS aic4j_vector_config (
 id BIGINT PRIMARY KEY, name VARCHAR(120) NOT NULL, base_url VARCHAR(500) NOT NULL,
 token_ciphertext TEXT NOT NULL, created_at DATETIME NOT NULL, updated_at DATETIME NOT NULL
) DEFAULT CHARSET=utf8mb4 COMMENT='向量数据库连接配置表，保存连接地址和加密后的访问凭据。';
CREATE TABLE IF NOT EXISTS aic4j_access_key (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, name VARCHAR(120) NOT NULL, agent_id BIGINT NOT NULL,
 token_hash CHAR(64) NOT NULL, prefix VARCHAR(24) NOT NULL, enabled BOOLEAN NOT NULL DEFAULT TRUE,
 created_at DATETIME NOT NULL, UNIQUE KEY uk_aic4j_access_hash (token_hash)
) DEFAULT CHARSET=utf8mb4 COMMENT='第三方接入凭据表，仅保存令牌哈希和展示前缀。';

-- 第三方实体映射；旧版未分命名空间的记忆保留原样。
CREATE TABLE IF NOT EXISTS aic4j_external_subject (
 id VARCHAR(80) PRIMARY KEY, access_key_id BIGINT NOT NULL, external_id VARCHAR(120) NOT NULL,
 created_at DATETIME NOT NULL, INDEX idx_aic4j_external_subject_key (access_key_id)
) DEFAULT CHARSET=utf8mb4 COMMENT='第三方实体隔离映射表';
CREATE TABLE IF NOT EXISTS aic4j_access_key_scope (
 id BIGINT PRIMARY KEY, scope_id BIGINT NOT NULL, INDEX idx_aic4j_access_scope (scope_id)
) DEFAULT CHARSET=utf8mb4 COMMENT='接入凭据与接入方命名空间映射表';
