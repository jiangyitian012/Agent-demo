-- ai-center-langgraph4j 现有数据库字段中文注释补丁（MySQL 8.0/8.4）。
-- 请在单个连接中先选择目标数据库，再执行整个脚本；请先备份并选择业务低峰。
-- 补丁从 information_schema 读取现有字段类型、可空性、默认值、字符集、排序规则及自增属性。
-- 仅修改注释，不删除记录或索引；DDL 会产生元数据锁，失败后可在排除原因后再次执行。
-- 如果字段缺失、存在生成列/其他 EXTRA 属性或 SQL 模式含 NO_BACKSLASH_ESCAPES，预检查会在任何 ALTER 之前拒绝执行。
SET NAMES utf8mb4;
SET @aic4j_old_group_concat_max_len = @@SESSION.group_concat_max_len;
SET @aic4j_old_lock_wait_timeout = @@SESSION.lock_wait_timeout;
SET SESSION group_concat_max_len = 1048576;
SET SESSION lock_wait_timeout = 10;
DROP TEMPORARY TABLE IF EXISTS `_aic4j_field_comment_patch`;
CREATE TEMPORARY TABLE `_aic4j_field_comment_patch` (
  `table_name` VARCHAR(64) NOT NULL, `column_name` VARCHAR(64) NOT NULL,
  `description` VARCHAR(1024) NOT NULL, PRIMARY KEY (`table_name`,`column_name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
INSERT INTO `_aic4j_field_comment_patch` (`table_name`,`column_name`,`description`) VALUES
  ('ai_agent','id','智能体主键 ID；自动递增'),
  ('ai_agent','name','智能体名称'),
  ('ai_agent','description','说明和描述；NULL=未设置'),
  ('ai_agent','provider','多模态服务商：DEEPSEEK=深度求索，OPENAI=OpenAI，NEW_API=自建兼容网关，EXTERNAL_GATEWAY=外部能力网关，OLLAMA=本地模型，OPENROUTER=多模型路由，GOOGLE_GEMINI=谷歌双子座，POLLINATIONS=Pollinations 聚合平台，MOONSHOT=月之暗面，SILICONFLOW=硅基流动，VOLCENGINE_ARK=火山方舟，HUNYUAN=腾讯混元，QIANFAN=百度千帆，MINIMAX=稀宇科技，XINGHUO=讯飞星火，ANTHROPIC=Claude 系列，XAI=Grok 系列，GROQ=Groq 推理服务，MISTRAL=法国 Mistral 模型，TOGETHER=Together AI 平台，PERPLEXITY=联网问答平台，COHERE=Cohere 语言模型，FIREWORKS=Fireworks AI 平台'),
  ('ai_agent','model','厂商提供的模型标识或名称'),
  ('ai_agent','prompt_id','绑定的提示词模板 ID；NULL=未设置'),
  ('ai_agent','knowledge_id','关联的知识库 ID；NULL=未设置'),
  ('ai_agent','memory_library_id','智能体绑定的默认记忆库 ID；NULL=未设置'),
  ('ai_agent','tenant_id','所属租户 ID；1=aiLanggraph 历史租户；默认 1'),
  ('ai_document','id','知识文档主键 ID；自动递增'),
  ('ai_document','knowledge_id','关联的知识库 ID'),
  ('ai_document','name','知识文档名称'),
  ('ai_document','content','知识文档原始文本内容'),
  ('ai_document','tenant_id','所属租户 ID；1=aiLanggraph 历史租户；默认 1'),
  ('ai_knowledge','id','知识库主键 ID；自动递增'),
  ('ai_knowledge','name','知识库名称'),
  ('ai_knowledge','description','说明和描述；NULL=未设置'),
  ('ai_knowledge','tenant_id','所属租户 ID；1=aiLanggraph 历史租户；默认 1'),
  ('ai_memory_entry','id','记忆条目主键 ID；自动递增'),
  ('ai_memory_entry','library_id','关联的记忆库 ID'),
  ('ai_memory_entry','user_key','记忆所属实体标识，第三方调用时为隔离后的内部用户标识'),
  ('ai_memory_entry','content','长期记忆的文本内容'),
  ('ai_memory_entry','tenant_id','所属租户 ID；1=aiLanggraph 历史租户；默认 1'),
  ('ai_memory_library','id','记忆库主键 ID；自动递增'),
  ('ai_memory_library','name','记忆库名称'),
  ('ai_memory_library','description','说明和描述；NULL=未设置'),
  ('ai_memory_library','tenant_id','所属租户 ID；1=aiLanggraph 历史租户；默认 1'),
  ('ai_model_config','id','对话模型配置主键 ID；自动递增'),
  ('ai_model_config','name','对话模型配置名称'),
  ('ai_model_config','provider','检索服务商：BAILIAN=百炼向量与重排序，OPENAI=OpenAI 向量，GLM=智谱向量，NEW_API=自建兼容接口，OLLAMA=本地向量，EXTERNAL_GATEWAY=外部能力网关，SILICONFLOW=硅基流动，MISTRAL=法国 Mistral 模型，TOGETHER=Together AI 平台，FIREWORKS=Fireworks AI 平台，GOOGLE_GEMINI=谷歌双子座，VOLCENGINE_ARK=火山方舟，QIANFAN=百度千帆，OPENROUTER=多模型路由，COHERE=Cohere 重排序'),
  ('ai_model_config','model','厂商提供的模型标识或名称'),
  ('ai_model_config','key_ciphertext','加密保存的模型 API 密钥；空字符串表示待补充或该模型无需密钥'),
  ('ai_model_config','tenant_id','所属租户 ID；1=aiLanggraph 历史租户；默认 1'),
  ('ai_prompt','id','提示词模板主键 ID；自动递增'),
  ('ai_prompt','name','提示词模板名称'),
  ('ai_prompt','content','提示词模板正文，可包含约定的变量'),
  ('ai_prompt','description','说明和描述；NULL=未设置'),
  ('ai_prompt','tenant_id','所属租户 ID；1=aiLanggraph 历史租户；默认 1'),
  ('aic4j_access_key','id','接入凭据主键 ID；自动递增'),
  ('aic4j_access_key','name','接入凭据名称'),
  ('aic4j_access_key','agent_id','关联的智能体 ID'),
  ('aic4j_access_key','token_hash','接入凭据的哈希摘要，数据库不保存凭据明文'),
  ('aic4j_access_key','prefix','接入凭据的展示前缀，不是完整令牌'),
  ('aic4j_access_key','enabled','启用状态：1=启用，0=停用；默认 1'),
  ('aic4j_access_key','created_at','创建时间'),
  ('aic4j_access_key','tenant_id','所属租户 ID；1=aiLanggraph 历史租户；默认 1'),
  ('aic4j_access_key_scope','id','关联的接入凭据 ID'),
  ('aic4j_access_key_scope','scope_id','接入方命名空间 ID'),
  ('aic4j_access_key_scope','tenant_id','所属租户 ID；1=aiLanggraph 历史租户；默认 1'),
  ('aic4j_access_skill_scope','id','凭据技能授权主键 ID，自动递增'),
  ('aic4j_access_skill_scope','tenant_id','所属租户 ID'),
  ('aic4j_access_skill_scope','access_key_id','授权的第三方接入凭据 ID'),
  ('aic4j_access_skill_scope','skill_id','允许该凭据使用的技能 ID'),
  ('aic4j_access_skill_scope','created_at','授权创建时间'),
  ('aic4j_access_tool_scope','id','第三方工具授权记录主键 ID；自动递增'),
  ('aic4j_access_tool_scope','tenant_id','授权所属租户 ID，由服务端授权上下文提供'),
  ('aic4j_access_tool_scope','access_key_id','具体的第三方接入凭据 ID，独立于实体共享范围'),
  ('aic4j_access_tool_scope','plugin_id','获准使用的智能体工具挂载 ID，移除挂载后授权失效'),
  ('aic4j_access_tool_scope','created_at','第三方获得该工具授权的时间'),
  ('aic4j_admin_session','id','管理会话令牌的哈希摘要'),
  ('aic4j_admin_session','user_id','关联的管理账号 ID'),
  ('aic4j_admin_session','credential_version','账号凭据版本，修改密码或状态后递增以使旧会话失效'),
  ('aic4j_admin_session','workspace_tenant_id','会话所属工作区租户 ID；0=平台工作区'),
  ('aic4j_admin_session','csrf_token','当前会话的跨站请求伪造防护令牌'),
  ('aic4j_admin_session','expires_at','过期时间'),
  ('aic4j_admin_session','created_at','创建时间'),
  ('aic4j_admin_user','id','管理账号主键 ID；自动递增'),
  ('aic4j_admin_user','tenant_id','账号所属范围 ID；0=平台账号，其他值=对应租户 ID；默认 0'),
  ('aic4j_admin_user','username','管理端登录账号'),
  ('aic4j_admin_user','password_hash','管理账号密码的不可逆哈希'),
  ('aic4j_admin_user','role_name','账号类型：PLATFORM_ADMIN=平台管理员，PLATFORM_MEMBER=平台成员，TENANT_ADMIN=租户管理员，TENANT_MEMBER=租户成员'),
  ('aic4j_admin_user','enabled','启用状态：1=启用，0=停用；默认 1'),
  ('aic4j_admin_user','must_change_password','首次登录是否必须改密：1=必须修改，0=无需强制修改；默认 1'),
  ('aic4j_admin_user','credential_version','账号凭据版本，修改密码或状态后递增以使旧会话失效；默认 1'),
  ('aic4j_admin_user','failed_attempts','连续登录失败次数，达到阈值会触发暂时锁定；默认 0'),
  ('aic4j_admin_user','locked_until','账号锁定截止时间；NULL=当前没有锁定截止时间'),
  ('aic4j_admin_user','created_at','创建时间'),
  ('aic4j_agent_context_options','id','关联的智能体 ID'),
  ('aic4j_agent_context_options','archive_enabled','较早对话摘录开关：1=开启，0=关闭；默认 0'),
  ('aic4j_agent_context_options','tenant_id','所属租户 ID；1=aiLanggraph 历史租户；默认 1'),
  ('aic4j_agent_options','id','关联的智能体 ID'),
  ('aic4j_agent_options','history_turns','短期记忆携带的历史对话轮数；0=仅本轮；默认 6'),
  ('aic4j_agent_options','voice_mode','交互模式：TEXT=纯文本，CASCADE=语音识别、对话、语音合成三段式；默认 TEXT'),
  ('aic4j_agent_options','asr_config_id','语音识别（ASR）工具模型配置 ID；NULL=未设置'),
  ('aic4j_agent_options','tts_config_id','语音合成（TTS）工具模型配置 ID；NULL=未设置'),
  ('aic4j_agent_options','voice_id','语音合成音色：stella=海星女声，tide=暗潮男声；默认 stella'),
  ('aic4j_agent_options','tenant_id','所属租户 ID；1=aiLanggraph 历史租户；默认 1'),
  ('aic4j_agent_plugin','id','智能体工具配置主键 ID；自动递增'),
  ('aic4j_agent_plugin','tenant_id','所属租户 ID；1=aiLanggraph 历史租户；默认 1'),
  ('aic4j_agent_plugin','agent_id','挂载工具的智能体 ID'),
  ('aic4j_agent_plugin','tool_id','第三方请求使用的工具 ID'),
  ('aic4j_agent_plugin','name','工具名称'),
  ('aic4j_agent_plugin','description','供模型判断使用时机的工具说明'),
  ('aic4j_agent_plugin','protocol','工具协议：HTTP_JSON=独立 JSON 接口，MCP_HTTP=独立可流式 HTTP MCP，CATALOG=工具中心审核挂载'),
  ('aic4j_agent_plugin','endpoint_url','管理员配置的工具服务地址；目录挂载为空字符串，调用时从服务中心读取'),
  ('aic4j_agent_plugin','remote_name','服务中的原始工具名称；独立 HTTP_JSON 接口为空'),
  ('aic4j_agent_plugin','schema_json','工具输入 JSON Schema'),
  ('aic4j_agent_plugin','auth_cipher','独立工具 Bearer 凭据密文；NULL=无凭据或由工具中心提供'),
  ('aic4j_agent_plugin','enabled','是否启用：1=启用，0=停用；默认 1'),
  ('aic4j_agent_plugin','created_at','创建时间'),
  ('aic4j_agent_plugin','updated_at','最后更新时间'),
  ('aic4j_agent_skill','id','智能体技能挂载主键 ID，自动递增'),
  ('aic4j_agent_skill','tenant_id','所属租户 ID'),
  ('aic4j_agent_skill','agent_id','所属智能体 ID'),
  ('aic4j_agent_skill','skill_id','挂载的技能 ID'),
  ('aic4j_agent_skill','version_id','固定使用的已发布技能版本 ID'),
  ('aic4j_agent_skill','trigger_mode','触发方式：AUTO=自动发现，EXPLICIT=仅显式指定；默认 AUTO'),
  ('aic4j_agent_skill','priority','匹配优先级，数字越小越优先；默认 100'),
  ('aic4j_agent_skill','enabled','挂载是否启用：1=启用，0=停用；默认 1'),
  ('aic4j_agent_skill','created_at','挂载创建时间'),
  ('aic4j_agent_skill','updated_at','最近修改时间'),
  ('aic4j_external_subject','id','内部隔离实体 ID'),
  ('aic4j_external_subject','access_key_id','关联的第三方接入凭据 ID'),
  ('aic4j_external_subject','external_id','接入方传入的外部实体标识'),
  ('aic4j_external_subject','created_at','创建时间'),
  ('aic4j_external_subject','tenant_id','所属租户 ID；1=aiLanggraph 历史租户；默认 1'),
  ('aic4j_graph_policy','id','关联的智能体 ID，沿用智能体主键'),
  ('aic4j_graph_policy','tenant_id','所属租户 ID，由当前授权上下文提供'),
  ('aic4j_graph_policy','review_mode','回答校对策略，EVIDENCE=有知识证据时校对（默认），ALWAYS=始终校对，OFF=不额外调用模型校对'),
  ('aic4j_kb_chunk','id','知识分片主键 ID；自动递增'),
  ('aic4j_kb_chunk','knowledge_id','关联的知识库 ID'),
  ('aic4j_kb_chunk','document_id','关联的知识文档 ID'),
  ('aic4j_kb_chunk','version_id','关联的知识文档版本 ID'),
  ('aic4j_kb_chunk','chunk_no','分片在文档版本中的序号'),
  ('aic4j_kb_chunk','chunk_text','知识分片的文本内容'),
  ('aic4j_kb_chunk','vector_status','向量索引状态：ABSENT=未索引，PENDING=待索引，INDEXING=索引中，INDEXED=已索引，FAILED=失败，OFFLINE=已下线；NULL=未设置'),
  ('aic4j_kb_chunk','created_at','创建时间；NULL=未设置'),
  ('aic4j_kb_chunk','updated_at','最后更新时间；NULL=未设置'),
  ('aic4j_kb_chunk','tenant_id','所属租户 ID；1=aiLanggraph 历史租户；默认 1'),
  ('aic4j_kb_chunk_meta','id','关联的知识分片 ID'),
  ('aic4j_kb_chunk_meta','metadata_json','分片来源、章节等元数据的 JSON 内容'),
  ('aic4j_kb_chunk_meta','tenant_id','所属租户 ID；1=aiLanggraph 历史租户；默认 1'),
  ('aic4j_kb_document','id','关联的知识文档 ID'),
  ('aic4j_kb_document','document_code','文档业务编码；NULL=未设置'),
  ('aic4j_kb_document','source_type','文档来源：FILE=文件，TEXT=文本，URL=网页地址，API=接口；NULL=未设置'),
  ('aic4j_kb_document','source_uri','文档来源地址或资源引用；NULL=未设置'),
  ('aic4j_kb_document','language','文档语言编码，例如 zh-CN=简体中文；NULL=未设置'),
  ('aic4j_kb_document','status','文档状态：DRAFT=草稿，PARSING=解析中，PARSED=已解析，PENDING=待处理，PUBLISHED=已发布，OFFLINE=已下线，FAILED=失败，DELETED=已删除；NULL=未设置'),
  ('aic4j_kb_document','current_version_id','文档当前引用的已发布版本 ID；NULL=未设置'),
  ('aic4j_kb_document','remark','备注说明；NULL=未设置'),
  ('aic4j_kb_document','tags_json','文档检索标签，JSON 数组；NULL=未设置'),
  ('aic4j_kb_document','created_at','创建时间；NULL=未设置'),
  ('aic4j_kb_document','updated_at','最后更新时间；NULL=未设置'),
  ('aic4j_kb_document','tenant_id','所属租户 ID；1=aiLanggraph 历史租户；默认 1'),
  ('aic4j_kb_recall','id','知识召回记录主键 ID；自动递增'),
  ('aic4j_kb_recall','knowledge_id','关联的知识库 ID'),
  ('aic4j_kb_recall','request_id','本次召回请求的唯一标识；NULL=未设置'),
  ('aic4j_kb_recall','query_text','召回时输入的查询文本'),
  ('aic4j_kb_recall','top_k','召回或重排序最终返回的最大条数；NULL=未设置'),
  ('aic4j_kb_recall','hit_count','本次召回命中的分片数量；NULL=未设置'),
  ('aic4j_kb_recall','latency_ms','执行耗时，单位毫秒；NULL=未设置'),
  ('aic4j_kb_recall','result_status','召回结果：HIT=命中，NO_HIT=未命中，FAILED=失败；NULL=未设置'),
  ('aic4j_kb_recall','recall_mode','召回模式：HYBRID=向量和文本混合，MILVUS=向量召回，SQL_FALLBACK=SQL 文本降级，FAILED=失败；NULL=未设置'),
  ('aic4j_kb_recall','degrade_reason','召回降级或失败的原因；NULL=未设置'),
  ('aic4j_kb_recall','created_at','创建时间；NULL=未设置'),
  ('aic4j_kb_recall','tenant_id','所属租户 ID；1=aiLanggraph 历史租户；默认 1'),
  ('aic4j_kb_resource','id','上传文件资源主键 ID；自动递增'),
  ('aic4j_kb_resource','original_name','上传文件的原始名称；NULL=未设置'),
  ('aic4j_kb_resource','mime_type','文件媒体类型，例如 application/pdf=PDF 文档；NULL=未设置'),
  ('aic4j_kb_resource','file_size','上传文件大小，单位字节；NULL=未设置'),
  ('aic4j_kb_resource','content','上传文件的原始二进制内容'),
  ('aic4j_kb_resource','created_at','创建时间；NULL=未设置'),
  ('aic4j_kb_resource','tenant_id','所属租户 ID；1=aiLanggraph 历史租户；默认 1'),
  ('aic4j_kb_settings','id','关联的知识库 ID'),
  ('aic4j_kb_settings','knowledge_code','知识库业务编码；NULL=未设置'),
  ('aic4j_kb_settings','business_scope','使用范围：AGENT=智能体，GLOBAL=全局，PRIVATE=私有；NULL=未设置'),
  ('aic4j_kb_settings','chunk_strategy','分片策略：SMART=智能推荐，ENTRY=按条目，SECTION=按章节条款，QUESTION=按问答，TEXT=按段落，AUTO=原有自动，CUSTOM=自定义长度，GENERAL=原有通用，PARAGRAPH=原有段落，QA=原有问答；NULL=未设置'),
  ('aic4j_kb_settings','status','知识库状态：ACTIVE=启用，INACTIVE=停用，DELETED=已删除；NULL=未设置'),
  ('aic4j_kb_settings','remark','备注说明；NULL=未设置'),
  ('aic4j_kb_settings','vector_instance_id','向量数据库连接配置 ID；NULL=未设置'),
  ('aic4j_kb_settings','embedding_model_id','向量化（Embedding）模型配置 ID；NULL=未设置'),
  ('aic4j_kb_settings','rerank_model_id','重排序（Rerank）模型配置 ID；NULL=未设置'),
  ('aic4j_kb_settings','created_at','创建时间；NULL=未设置'),
  ('aic4j_kb_settings','updated_at','最后更新时间；NULL=未设置'),
  ('aic4j_kb_settings','tenant_id','所属租户 ID；1=aiLanggraph 历史租户；默认 1'),
  ('aic4j_kb_task','id','知识索引任务主键 ID；自动递增'),
  ('aic4j_kb_task','knowledge_id','关联的知识库 ID'),
  ('aic4j_kb_task','document_id','关联的知识文档 ID'),
  ('aic4j_kb_task','version_id','关联的知识文档版本 ID'),
  ('aic4j_kb_task','task_type','索引任务类型：UPSERT_VECTOR=新增或更新向量索引；NULL=未设置'),
  ('aic4j_kb_task','status','索引任务状态：PENDING=待处理，CLAIMED=处理中，SUCCEEDED=已完成，FAILED_RETRYING=等待重试，QUARANTINED=失败隔离，SUPERSEDED=已失效；NULL=未设置'),
  ('aic4j_kb_task','retry_count','知识索引任务重试次数；NULL=未设置'),
  ('aic4j_kb_task','last_error_code','最近一次索引失败的错误码，例如 INDEX_FAILED=索引失败；NULL=未设置'),
  ('aic4j_kb_task','total','索引任务计划处理的总条数；NULL=未设置'),
  ('aic4j_kb_task','done','已完成的索引条数；NULL=未设置'),
  ('aic4j_kb_task','available_at','待处理任务可执行时间；处理中用于记录领取时间；NULL=未设置'),
  ('aic4j_kb_task','created_at','创建时间；NULL=未设置'),
  ('aic4j_kb_task','tenant_id','所属租户 ID；1=aiLanggraph 历史租户；默认 1'),
  ('aic4j_kb_unit','id','完整知识条目主键 ID；自动递增'),
  ('aic4j_kb_unit','knowledge_id','所属知识库 ID'),
  ('aic4j_kb_unit','document_id','所属文档 ID'),
  ('aic4j_kb_unit','version_id','所属文档版本 ID；不同版本的条目相互独立'),
  ('aic4j_kb_unit','unit_no','完整条目在该文档版本中的顺序，从 1 开始'),
  ('aic4j_kb_unit','title','完整条目的标题，例如菜品名称或合同条款标题'),
  ('aic4j_kb_unit','content','完整条目正文，按原文顺序保存'),
  ('aic4j_kb_unit','pages_json','来源 PDF 物理页码数组的 JSON；空数组表示页码未知'),
  ('aic4j_kb_unit','source_resource_id','版本使用的原始文件资源 ID；NULL=未保存关联或旧文档'),
  ('aic4j_kb_unit','created_at','条目创建时间'),
  ('aic4j_kb_unit','tenant_id','所属租户 ID；1=aiLanggraph 历史租户；默认 1'),
  ('aic4j_kb_version','id','知识文档版本主键 ID；自动递增'),
  ('aic4j_kb_version','knowledge_id','关联的知识库 ID'),
  ('aic4j_kb_version','document_id','关联的知识文档 ID'),
  ('aic4j_kb_version','version_no','知识文档版本号'),
  ('aic4j_kb_version','chunk_strategy','分片策略：SMART=智能推荐，ENTRY=按条目，SECTION=按章节条款，QUESTION=按问答，TEXT=按段落，AUTO=原有自动，CUSTOM=自定义长度，GENERAL=原有通用，PARAGRAPH=原有段落，QA=原有问答；NULL=未设置'),
  ('aic4j_kb_version','chunk_count','文档版本的分片数量；NULL=未设置'),
  ('aic4j_kb_version','publish_status','发布状态：DRAFT=草稿，PUBLISHED=已发布，OFFLINE=已下线；NULL=未设置'),
  ('aic4j_kb_version','vector_status','向量索引状态：ABSENT=未索引，PENDING=待索引，INDEXING=索引中，INDEXED=已索引，FAILED=失败，OFFLINE=已下线；NULL=未设置'),
  ('aic4j_kb_version','action_reason','发布或下线操作填写的原因；NULL=未设置'),
  ('aic4j_kb_version','created_at','创建时间；NULL=未设置'),
  ('aic4j_kb_version','updated_at','最后更新时间；NULL=未设置'),
  ('aic4j_kb_version','tenant_id','所属租户 ID；1=aiLanggraph 历史租户；默认 1'),
  ('aic4j_memory_audit','id','记忆审计记录主键 ID；自动递增'),
  ('aic4j_memory_audit','library_id','关联的记忆库 ID'),
  ('aic4j_memory_audit','entry_id','关联的记忆条目 ID'),
  ('aic4j_memory_audit','rule_id','关联的记忆规则 ID；NULL=未设置'),
  ('aic4j_memory_audit','subject_ref','记忆所属实体的引用标识；NULL=未设置'),
  ('aic4j_memory_audit','agent_id','关联的智能体 ID；NULL=未设置'),
  ('aic4j_memory_audit','source_id','来源请求或任务标识；NULL=未设置'),
  ('aic4j_memory_audit','type','记忆类型：FACT=事实，EVENT=事件，PROFILE=画像，SKILL=技能；NULL=未设置'),
  ('aic4j_memory_audit','action','记忆操作：ADD=新增，UPDATE=修改，AUTO_UPDATE=自动改期，AUTO_CANCEL=自动取消，AUTO_COMPLETE=自动完成，DEFER=待关联，RESOLVE=自动关联，MANUAL_RESOLVE=人工关联，SUPERSEDE=替代，CONFIRM=确认，DELETE=删除，MIGRATE=迁移；NULL=未设置'),
  ('aic4j_memory_audit','before_status','操作前的记忆状态：ACTIVE=有效，PENDING=待确认，DEFERRED=待关联，EXPIRED=已过期，SUPERSEDED=已替代，DELETED=已删除；NULL=未设置'),
  ('aic4j_memory_audit','after_status','操作后的记忆状态：ACTIVE=有效，PENDING=待确认，DEFERRED=待关联，EXPIRED=已过期，SUPERSEDED=已替代，DELETED=已删除；NULL=未设置'),
  ('aic4j_memory_audit','actor_kind','操作者类型：AUTOMATIC=自动抽取，MEMBER=后台成员，OPEN_API=第三方接口，PLATFORM=平台操作；NULL=未设置'),
  ('aic4j_memory_audit','created_at','创建时间'),
  ('aic4j_memory_audit','tenant_id','所属租户 ID；1=aiLanggraph 历史租户；默认 1'),
  ('aic4j_memory_deferred','id','关联的待处理记忆条目 ID'),
  ('aic4j_memory_deferred','operation','待关联操作：UPDATE=更新，CANCEL=取消，COMPLETE=完成，DEFER=暂缓关联'),
  ('aic4j_memory_deferred','target_text','待关联变更中模型识别出的目标描述；NULL=未设置'),
  ('aic4j_memory_deferred','tenant_id','所属租户 ID；1=aiLanggraph 历史租户；默认 1'),
  ('aic4j_memory_deferred_context','id','关联的待处理记忆条目 ID'),
  ('aic4j_memory_deferred_context','payload_cipher','加密保存的待关联事件上下文'),
  ('aic4j_memory_deferred_context','expires_at','过期时间'),
  ('aic4j_memory_deferred_context','tenant_id','所属租户 ID；1=aiLanggraph 历史租户；默认 1'),
  ('aic4j_memory_detail','id','关联的记忆条目 ID'),
  ('aic4j_memory_detail','rule_id','关联的记忆规则 ID；NULL=未设置'),
  ('aic4j_memory_detail','agent_id','关联的智能体 ID；NULL=未设置'),
  ('aic4j_memory_detail','source_id','来源请求或任务标识；NULL=未设置'),
  ('aic4j_memory_detail','type','记忆类型：FACT=事实，EVENT=事件，PROFILE=画像，SKILL=技能；NULL=未设置'),
  ('aic4j_memory_detail','field_name','画像字段名称或技能名称；NULL=未设置'),
  ('aic4j_memory_detail','field_code','画像字段编码；NULL=未设置'),
  ('aic4j_memory_detail','status','记忆条目状态：ACTIVE=有效，PENDING=待确认，DEFERRED=待关联，EXPIRED=已过期，SUPERSEDED=已替代；NULL=未设置'),
  ('aic4j_memory_detail','event_time','事件时间的原文描述；NULL=未设置'),
  ('aic4j_memory_detail','event_state','事件状态：PLANNED=计划中，DONE=已完成，CANCELLED=已取消，UNKNOWN=未知；NULL=未设置'),
  ('aic4j_memory_detail','captured_at','记忆采集时间；NULL=未设置'),
  ('aic4j_memory_detail','expires_at','过期时间；NULL=未设置'),
  ('aic4j_memory_detail','tenant_id','所属租户 ID；1=aiLanggraph 历史租户；默认 1'),
  ('aic4j_memory_event','id','关联的记忆条目 ID'),
  ('aic4j_memory_event','start_date','事件开始日期；NULL=未设置'),
  ('aic4j_memory_event','end_date','事件结束日期（时间范围右边界）；NULL=未设置'),
  ('aic4j_memory_event','precision_name','事件日期精度：DAY=具体日期，WEEK=周，RANGE=日期区间；NULL=未设置'),
  ('aic4j_memory_event','timezone_name','事件日期使用的时区，例如 Asia/Shanghai=中国标准时间；NULL=未设置'),
  ('aic4j_memory_event','last_source_at','事件最近一次来源任务时间；NULL=未设置'),
  ('aic4j_memory_event','last_source_task_id','事件最近一次来源任务 ID；NULL=未设置'),
  ('aic4j_memory_event','tenant_id','所属租户 ID；1=aiLanggraph 历史租户；默认 1'),
  ('aic4j_memory_external_request','id','外部记忆请求 ID'),
  ('aic4j_memory_external_request','agent_id','关联的智能体 ID'),
  ('aic4j_memory_external_request','library_id','关联的记忆库 ID'),
  ('aic4j_memory_external_request','subject_ref','记忆所属实体的引用标识'),
  ('aic4j_memory_external_request','idempotency_hash','幂等键摘要，用于识别重复请求'),
  ('aic4j_memory_external_request','payload_hash','请求内容摘要，用于识别幂等请求内容是否一致'),
  ('aic4j_memory_external_request','status','外部记忆请求状态：PROCESSING=处理中，ACCEPTED=已受理，COMPLETED=已完成，COMPLETED_EMPTY=完成但无新增'),
  ('aic4j_memory_external_request','result_count','任务或请求处理得到的记忆条目数量；默认 0'),
  ('aic4j_memory_external_request','created_at','创建时间'),
  ('aic4j_memory_external_request','tenant_id','所属租户 ID；1=aiLanggraph 历史租户；默认 1'),
  ('aic4j_memory_history','id','记忆变更历史主键 ID；自动递增'),
  ('aic4j_memory_history','library_id','关联的记忆库 ID'),
  ('aic4j_memory_history','entry_id','关联的记忆条目 ID'),
  ('aic4j_memory_history','operation','历史变更操作：MANUAL_UPDATE=人工修改，CONFIRM=人工确认，UPDATE=更新，CANCEL=取消，COMPLETE=完成，REPLACE=替换'),
  ('aic4j_memory_history','previous_content','变更前的记忆正文；NULL=未设置'),
  ('aic4j_memory_history','previous_event_time','变更前的事件时间原文；NULL=未设置'),
  ('aic4j_memory_history','previous_event_state','变更前的事件状态：PLANNED=计划中，DONE=已完成，CANCELLED=已取消，UNKNOWN=未知；NULL=未设置'),
  ('aic4j_memory_history','source_id','来源请求或任务标识；NULL=未设置'),
  ('aic4j_memory_history','created_at','创建时间'),
  ('aic4j_memory_history','tenant_id','所属租户 ID；1=aiLanggraph 历史租户；默认 1'),
  ('aic4j_memory_history_event','id','关联的记忆变更历史 ID'),
  ('aic4j_memory_history_event','previous_start_date','变更前的事件开始日期；NULL=未设置'),
  ('aic4j_memory_history_event','previous_end_date','变更前的事件结束日期（右边界）；NULL=未设置'),
  ('aic4j_memory_history_event','tenant_id','所属租户 ID；1=aiLanggraph 历史租户；默认 1'),
  ('aic4j_memory_library_meta','id','关联的记忆库 ID'),
  ('aic4j_memory_library_meta','created_at','创建时间'),
  ('aic4j_memory_library_meta','updated_at','最后更新时间'),
  ('aic4j_memory_library_meta','tenant_id','所属租户 ID；1=aiLanggraph 历史租户；默认 1'),
  ('aic4j_memory_migration','id','记忆迁移记录主键 ID；自动递增'),
  ('aic4j_memory_migration','source_entry_id','历史迁移的原记忆条目 ID'),
  ('aic4j_memory_migration','target_tenant_id','管理操作或历史迁移的目标租户 ID'),
  ('aic4j_memory_migration','target_library_id','历史迁移的目标记忆库 ID'),
  ('aic4j_memory_migration','target_entry_id','历史迁移后生成的目标记忆条目 ID'),
  ('aic4j_memory_migration','target_subject','历史迁移的目标实体标识'),
  ('aic4j_memory_migration','operator_id','执行管理操作的账号 ID'),
  ('aic4j_memory_migration','created_at','创建时间'),
  ('aic4j_memory_mount','id','记忆库挂载主键 ID；自动递增'),
  ('aic4j_memory_mount','agent_id','关联的智能体 ID'),
  ('aic4j_memory_mount','library_id','关联的记忆库 ID'),
  ('aic4j_memory_mount','access_mode','挂载权限：READ_ONLY=只读，READ_WRITE=读写'),
  ('aic4j_memory_mount','usage_hint','记忆库挂载的用途说明；NULL=未设置'),
  ('aic4j_memory_mount','rule_ids_json','挂载允许使用的记忆规则 ID 列表，JSON 格式；NULL=未设置'),
  ('aic4j_memory_mount','entity_id_field','记忆挂载的实体标识来源字段，例如 userId；NULL=未设置'),
  ('aic4j_memory_mount','default_entity_id','百炼兼容接口默认实体 ID；NULL=请求未指定时跳过该库'),
  ('aic4j_memory_mount','tenant_id','所属租户 ID；1=aiLanggraph 历史租户；默认 1'),
  ('aic4j_memory_rule','id','记忆规则主键 ID；自动递增'),
  ('aic4j_memory_rule','library_id','关联的记忆库 ID'),
  ('aic4j_memory_rule','type','规则类型：FACT=事实及事件，PROFILE=用户画像，SKILL=技能'),
  ('aic4j_memory_rule','name','记忆规则名称'),
  ('aic4j_memory_rule','description','说明和描述；NULL=未设置'),
  ('aic4j_memory_rule','instruction','记忆提取指令；NULL=未设置'),
  ('aic4j_memory_rule','auto_update','是否自动更新记忆：1=自动写入，0=需人工确认；默认 1'),
  ('aic4j_memory_rule','ttl_days','记忆有效期，单位天；NULL=不设置有效期'),
  ('aic4j_memory_rule','extraction_mode','抽取模式：INSTRUCTION=按指令抽取，INTELLIGENT=智能抽取；默认 INSTRUCTION'),
  ('aic4j_memory_rule','fields_json','画像字段定义的 JSON 数据；code=字段编码，name=字段名称，cardinality=SINGLE 表示单值、MULTI 表示多值；NULL=未设置'),
  ('aic4j_memory_rule','created_at','创建时间'),
  ('aic4j_memory_rule','updated_at','最后更新时间'),
  ('aic4j_memory_rule','tenant_id','所属租户 ID；1=aiLanggraph 历史租户；默认 1'),
  ('aic4j_memory_semantic_config','id','关联的记忆库 ID'),
  ('aic4j_memory_semantic_config','embedding_model_id','向量化（Embedding）模型配置 ID'),
  ('aic4j_memory_semantic_config','rerank_model_id','重排序（Rerank）模型配置 ID；NULL=未设置'),
  ('aic4j_memory_semantic_config','enabled','启用状态：1=启用，0=停用；默认 1'),
  ('aic4j_memory_semantic_config','updated_at','最后更新时间'),
  ('aic4j_memory_semantic_config','tenant_id','所属租户 ID；1=aiLanggraph 历史租户；默认 1'),
  ('aic4j_memory_task','id','记忆抽取任务主键 ID；自动递增'),
  ('aic4j_memory_task','library_id','关联的记忆库 ID'),
  ('aic4j_memory_task','agent_id','关联的智能体 ID'),
  ('aic4j_memory_task','rule_id','关联的记忆规则 ID'),
  ('aic4j_memory_task','user_key','记忆所属实体标识，第三方调用时为隔离后的内部用户标识'),
  ('aic4j_memory_task','source_id','来源请求或任务标识'),
  ('aic4j_memory_task','status','记忆任务状态：PENDING=待处理，RUNNING=运行中，RETRY=待重试，COMPLETED=已完成，COMPLETED_EMPTY=完成但无新增，FAILED=失败，CANCELLED=已取消，EXPIRED=已过期'),
  ('aic4j_memory_task','attempt_count','任务已尝试次数；默认 0'),
  ('aic4j_memory_task','result_count','任务或请求处理得到的记忆条目数量；默认 0'),
  ('aic4j_memory_task','error_code','任务失败错误码：EXTRACTION_FAILED=抽取失败，LEASE_EXPIRED=执行租约过期，BINDING_CHANGED=记忆挂载配置已变更；NULL=未设置'),
  ('aic4j_memory_task','payload_cipher','加密保存的待抽取对话内容；NULL=未设置'),
  ('aic4j_memory_task','created_at','创建时间'),
  ('aic4j_memory_task','updated_at','最后更新时间'),
  ('aic4j_memory_task','expires_at','过期时间'),
  ('aic4j_memory_task','tenant_id','所属租户 ID；1=aiLanggraph 历史租户；默认 1'),
  ('aic4j_memory_vector','id','关联的记忆条目 ID'),
  ('aic4j_memory_vector','model_id','生成该记忆向量的向量模型配置 ID'),
  ('aic4j_memory_vector','content_hash','记忆内容摘要，用于判断向量是否需要更新'),
  ('aic4j_memory_vector','dimension','向量维度'),
  ('aic4j_memory_vector','vector_json','向量数组，JSON 格式'),
  ('aic4j_memory_vector','updated_at','最后更新时间'),
  ('aic4j_memory_vector','tenant_id','所属租户 ID；1=aiLanggraph 历史租户；默认 1'),
  ('aic4j_model_route','id','对话模型配置 ID，与 ai_model_config.id 一一对应'),
  ('aic4j_model_route','tenant_id','所属租户 ID，由服务端授权上下文提供'),
  ('aic4j_model_route','engine','调用引擎：DIRECT=直接调用厂商协议，SPRING_AI=通过 Spring AI 客户端调用'),
  ('aic4j_model_route','base_url','模型服务根地址，包含版本路径，不包含凭据和查询参数'),
  ('aic4j_model_route','enabled','路由开关：1=启用，0=停用；默认 1，缺密钥时仍不可调用'),
  ('aic4j_model_route','tools_enabled','函数调用能力：1=允许模型规划工具，0=仅使用文本规划；默认 1'),
  ('aic4j_model_route','timeout_seconds','单次模型请求时限，单位秒，默认 90 秒，范围 5 至 180'),
  ('aic4j_model_route','updated_at','最近一次修改时间，精确到毫秒'),
  ('aic4j_permission_catalog','code','服务端注册的权限编码；menu=菜单，platform=平台，tenant=租户，tenants=租户管理，graph=图流程，agents=智能体，models=模型，prompts=提示词，knowledge=知识库，memory=记忆库，access=接入凭据，members=成员，roles=角色，permissions=权限，migration=迁移，docs=文档，read=查看，write=维护，recall=召回，run=执行，admin=管理员操作，grant=授权'),
  ('aic4j_permission_catalog','label','权限展示名称'),
  ('aic4j_permission_catalog','plane','权限所属范围：PLATFORM=平台管理，TENANT=租户工作区'),
  ('aic4j_permission_catalog','kind','权限类型：MENU=菜单权限，API=接口权限'),
  ('aic4j_permission_catalog','group_name','权限所属分组名称'),
  ('aic4j_permission_catalog','enabled','启用状态：1=启用，0=停用；默认 1'),
  ('aic4j_permission_catalog','sort_order','权限目录展示排序号，数字越小越靠前；默认 0'),
  ('aic4j_rag_cell','id','结构化表格单元格主键，自动递增'),
  ('aic4j_rag_cell','tenant_id','所属租户 ID，由服务端认证上下文写入'),
  ('aic4j_rag_cell','table_id','所属结构化表格 ID'),
  ('aic4j_rag_cell','column_id','所属表格列 ID'),
  ('aic4j_rag_cell','source_row','原始行号，从 1 开始'),
  ('aic4j_rag_cell','source_column','原始列号，从 1 开始'),
  ('aic4j_rag_cell','value_type','值类型：MISSING=缺失，EMPTY=空值，TEXT=文本，NUMBER=数值，DATETIME=日期，BOOLEAN=布尔，ERROR=错误'),
  ('aic4j_rag_cell','raw_value','单元格原始内容；空字符串表示原值为空或不可读取'),
  ('aic4j_rag_cell','display_value','按照源文档格式生成的显示值'),
  ('aic4j_rag_cell','number_value','可靠数值的十进制文本；NULL=没有可用数值'),
  ('aic4j_rag_cell','date_value','可靠的日期时间；NULL=没有可用日期'),
  ('aic4j_rag_cell','formula_text','原始公式；空字符串表示单元格不是公式'),
  ('aic4j_rag_cell','reliable','值可靠性：0=公式、错误或精度不确定，1=可直接匹配；默认 1'),
  ('aic4j_rag_cell','hidden_row','行可见性：0=可见，1=隐藏；默认 0'),
  ('aic4j_rag_column','id','结构化表格列主键，自动递增'),
  ('aic4j_rag_column','tenant_id','所属租户 ID，由服务端认证上下文写入'),
  ('aic4j_rag_column','table_id','所属结构化表格 ID'),
  ('aic4j_rag_column','source_column','原始列号，从 1 开始'),
  ('aic4j_rag_column','header_text','原始表头文本，空字符串表示表头为空'),
  ('aic4j_rag_column','reliable','精确匹配可靠性：0=存在不确定内容，1=当前值可直接匹配；默认 1'),
  ('aic4j_rag_grant','id','版本授权记录主键，自动递增'),
  ('aic4j_rag_grant','tenant_id','所属租户 ID，由服务端可信身份写入'),
  ('aic4j_rag_grant','key_id','第三方接入凭据 ID，不使用共享身份空间代替'),
  ('aic4j_rag_grant','version_id','授权的文档版本 ID，新版本须重新授权'),
  ('aic4j_rag_grant','allow_text','全文召回权限，包含可能敏感的表格原文：0=禁止，1=允许，默认禁止'),
  ('aic4j_rag_grant','allow_stats','全表统计权限：0=禁止，1=允许，默认禁止，不包含明细权限'),
  ('aic4j_rag_grant','updated_by','最近操作的租户成员账号 ID'),
  ('aic4j_rag_grant','updated_at','授权最近修改时间，精确至微秒'),
  ('aic4j_rag_import_job','id','文档导入任务主键，自动递增'),
  ('aic4j_rag_import_job','tenant_id','所属租户 ID，由服务端认证上下文写入'),
  ('aic4j_rag_import_job','knowledge_id','目标知识库 ID'),
  ('aic4j_rag_import_job','resource_id','已保存的原始文件资源 ID'),
  ('aic4j_rag_import_job','version_id','生成的草稿版本 ID；NULL=尚未生成'),
  ('aic4j_rag_import_job','title','导入文件的显示标题'),
  ('aic4j_rag_import_job','request_key','同租户和知识库范围内的请求幂等键'),
  ('aic4j_rag_import_job','status','任务状态：QUEUED=等待，PROCESSING=解析中，INDEXING=索引中，READY=可发布，READY_WITH_WARNING=可发布但存在提示，FAILED=失败'),
  ('aic4j_rag_import_job','stage','处理阶段：PARSE=解析，OCR=图文识别，VERIFY=校验写入，INDEX=索引，DONE=完成'),
  ('aic4j_rag_import_job','lease_token','当前任务租约标识；默认空字符串表示无租约'),
  ('aic4j_rag_import_job','lease_until','租约到期时间；NULL=没有租约'),
  ('aic4j_rag_import_job','retry_count','已发生的恢复次数；默认 0 表示尚未恢复'),
  ('aic4j_rag_import_job','warning_text','文档质量提示；默认空字符串表示没有已发现的提示'),
  ('aic4j_rag_import_job','last_error','面向用户的错误摘要；默认空字符串表示无错误'),
  ('aic4j_rag_import_job','created_at','任务创建时间'),
  ('aic4j_rag_import_job','updated_at','任务最后更新时间'),
  ('aic4j_rag_import_target','job_id','关联的导入任务 ID，同时作为主键'),
  ('aic4j_rag_import_target','tenant_id','所属租户 ID，由服务端认证上下文写入'),
  ('aic4j_rag_import_target','knowledge_id','目标知识库 ID'),
  ('aic4j_rag_import_target','document_id','需要创建新版本的已有文档 ID'),
  ('aic4j_rag_import_target','expected_version_id','任务创建时当前发布版本 ID；NULL=当时没有发布版本'),
  ('aic4j_rag_import_target','draft_version_id','本次任务生成的草稿版本 ID；NULL=草稿尚未创建'),
  ('aic4j_rag_ocr_checkpoint','id','OCR 断点主键，自动递增'),
  ('aic4j_rag_ocr_checkpoint','tenant_id','所属租户 ID，从后台任务上下文获取'),
  ('aic4j_rag_ocr_checkpoint','job_id','自动导入任务 ID，仅在本次任务重试时复用'),
  ('aic4j_rag_ocr_checkpoint','image_hash','图片内容 SHA-256 十六进制摘要，同一任务内定位相同图像'),
  ('aic4j_rag_ocr_checkpoint','engine_version','本地识别模型及预处理版本，版本变化后重新识别'),
  ('aic4j_rag_ocr_checkpoint','recognized_text','已确认完成的图片识别文本，空文本表示没有检测到文字'),
  ('aic4j_rag_ocr_checkpoint','created_at','断点写入时间，任务提交后删除临时识别数据'),
  ('aic4j_rag_table','id','结构化表格主键，自动递增'),
  ('aic4j_rag_table','tenant_id','所属租户 ID，由服务端认证上下文写入'),
  ('aic4j_rag_table','knowledge_id','所属知识库 ID'),
  ('aic4j_rag_table','document_id','所属文档 ID'),
  ('aic4j_rag_table','version_id','所属文档版本 ID'),
  ('aic4j_rag_table','sheet_name','原始工作表名称或文档表格的来源名称'),
  ('aic4j_rag_table','sheet_index','原始工作表或文档表格序号，从 0 开始'),
  ('aic4j_rag_table','header_row','候选表头的原始行号，从 1 开始'),
  ('aic4j_rag_table','row_count','已读取的数据行数，Excel 跳过全空行；默认 0 表示尚无数据行'),
  ('aic4j_rag_table','column_count','候选表头范围内的列数；默认 0 表示尚无列'),
  ('aic4j_rag_table','complete','解析状态：0=尚未完整读取，1=已完整读取；默认 0'),
  ('aic4j_rag_table','complex_header','结构可靠性：0=未检测到不确定结构，1=包含合并或图片等不确定结构；默认 0'),
  ('aic4j_rag_table','hidden_sheet','工作表可见性：0=可见，1=隐藏；默认 0'),
  ('aic4j_rag_table','created_at','创建时间'),
  ('aic4j_rag_window','id','行列授权主键，自增'),
  ('aic4j_rag_window','tenant_id','可信租户编号，禁止客户端指定'),
  ('aic4j_rag_window','key_id','接入凭据编号，不共享其他凭据的权限'),
  ('aic4j_rag_window','version_id','发布版本编号，发布新版本后须重新设置'),
  ('aic4j_rag_window','table_id','本版本内唯一获准访问的表格编号'),
  ('aic4j_rag_window','first_row','授权起始原始行号，包含本行，不得包含表头'),
  ('aic4j_rag_window','last_row','授权结束原始行号，包含本行，空白行不计入快照'),
  ('aic4j_rag_window','row_count','授权时核对的有效数据行数，读取时必须一致'),
  ('aic4j_rag_window','column_list','允许读取和计算的字段编号，英文逗号分隔，禁止空集合'),
  ('aic4j_rag_window','allow_rows','投影明细权限，0=禁止，1=允许，默认禁止'),
  ('aic4j_rag_window','allow_stats','授权行列内统计，0=禁止，1=允许，默认禁止'),
  ('aic4j_rag_window','allow_group','分组统计，0=禁止，1=允许，默认禁止且必须先开统计'),
  ('aic4j_rbac_init','id','已初始化权限的租户 ID'),
  ('aic4j_rbac_init','completed_at','初始化完成时间'),
  ('aic4j_rbac_role','id','角色主键 ID；自动递增'),
  ('aic4j_rbac_role','tenant_id','所属范围 ID；0=平台角色，其他值=对应租户 ID'),
  ('aic4j_rbac_role','code','角色唯一编码；member-default=默认成员，role_ 前缀=自定义角色'),
  ('aic4j_rbac_role','name','角色名称'),
  ('aic4j_rbac_role','description','说明和描述；NULL=未设置'),
  ('aic4j_rbac_role','builtin','角色是否内置：1=系统内置，0=自定义；默认 0'),
  ('aic4j_rbac_role','enabled','启用状态：1=启用，0=停用；默认 1'),
  ('aic4j_rbac_role','created_at','创建时间'),
  ('aic4j_rbac_role_permission','id','角色权限关联主键 ID；自动递增'),
  ('aic4j_rbac_role_permission','tenant_id','所属范围 ID；0=平台，其他值=对应租户 ID'),
  ('aic4j_rbac_role_permission','role_id','关联的角色 ID'),
  ('aic4j_rbac_role_permission','permission_code','权限编码，关联权限目录；menu=菜单，platform=平台，tenant=租户，tenants=租户管理，graph=图流程，agents=智能体，models=模型，prompts=提示词，knowledge=知识库，memory=记忆库，access=接入凭据，members=成员，roles=角色，permissions=权限，migration=迁移，docs=文档，read=查看，write=维护，recall=召回，run=执行，admin=管理员操作，grant=授权'),
  ('aic4j_rbac_tenant_grant','id','租户权限授权主键 ID；自动递增'),
  ('aic4j_rbac_tenant_grant','tenant_id','所属租户 ID；1=aiLanggraph 历史租户'),
  ('aic4j_rbac_tenant_grant','permission_code','权限编码，关联权限目录；menu=菜单，platform=平台，tenant=租户，tenants=租户管理，graph=图流程，agents=智能体，models=模型，prompts=提示词，knowledge=知识库，memory=记忆库，access=接入凭据，members=成员，roles=角色，permissions=权限，migration=迁移，docs=文档，read=查看，write=维护，recall=召回，run=执行，admin=管理员操作，grant=授权'),
  ('aic4j_rbac_user_role','id','用户角色关联主键 ID；自动递增'),
  ('aic4j_rbac_user_role','tenant_id','所属范围 ID；0=平台，其他值=对应租户 ID'),
  ('aic4j_rbac_user_role','user_id','关联的管理账号 ID'),
  ('aic4j_rbac_user_role','role_id','关联的角色 ID'),
  ('aic4j_retrieval_model','id','检索模型配置主键 ID；自动递增'),
  ('aic4j_retrieval_model','name','检索模型配置名称'),
  ('aic4j_retrieval_model','model_type','检索模型类型：EMBEDDING=向量化，RERANK=重排序'),
  ('aic4j_retrieval_model','provider','模型服务商编码：DEMO=本地演示，DEEPSEEK=深度求索，GLM=智谱，BAILIAN=阿里云百炼'),
  ('aic4j_retrieval_model','model','厂商提供的模型标识或名称'),
  ('aic4j_retrieval_model','base_url','服务连接地址'),
  ('aic4j_retrieval_model','dimension','向量维度；NULL=未设置'),
  ('aic4j_retrieval_model','key_ciphertext','加密保存的模型 API 密钥；空字符串表示待补充或该模型无需密钥'),
  ('aic4j_retrieval_model','created_at','创建时间'),
  ('aic4j_retrieval_model','updated_at','最后更新时间'),
  ('aic4j_retrieval_model','tenant_id','所属租户 ID；1=aiLanggraph 历史租户；默认 1'),
  ('aic4j_security_audit','id','安全审计记录主键 ID；自动递增'),
  ('aic4j_security_audit','operator_id','执行管理操作的账号 ID'),
  ('aic4j_security_audit','subject_tenant_id','操作者所属租户 ID；0=平台'),
  ('aic4j_security_audit','target_tenant_id','管理操作或历史迁移的目标租户 ID'),
  ('aic4j_security_audit','action','管理操作：TENANT_CREATE=创建租户，TENANT_ENABLE=启用租户，TENANT_DISABLE=停用租户，TENANT_ADMIN_CREATE=创建租户管理员，TENANT_ADMIN_ENABLE=启用租户管理员，TENANT_ADMIN_DISABLE=停用租户管理员，TENANT_ADMIN_PASSWORD_RESET=重置租户管理员密码，USER_CREATE=创建成员，USER_ENABLE=启用成员，USER_DISABLE=停用成员，USER_PASSWORD_RESET=重置成员密码，ROLE_CREATE=创建角色，ROLE_UPDATE=修改角色，ROLE_DELETE=删除角色，ROLE_GRANTS=角色授权，USER_ROLES=分配角色，TENANT_GRANTS=租户授权，PERMISSION_UPDATE=修改权限目录，TOOL_SERVER_CREATE=创建工具服务，TOOL_SERVER_UPDATE=修改工具服务，TOOL_SERVER_DELETE=删除工具服务，TOOL_PROBE_OK=发现成功，TOOL_PROBE_FAILED=发现失败，TOOL_SELECTION=审核工具开关，TOOL_BIND=挂载目录工具，TOOL_UNBIND=移除挂载，TOOL_CREATE=创建独立工具，TOOL_UPDATE=更新独立工具，TOOL_GRANT=调整凭据工具授权'),
  ('aic4j_security_audit','target_id','管理操作涉及的目标记录 ID；NULL=未设置'),
  ('aic4j_security_audit','created_at','创建时间'),
  ('aic4j_skill','id','技能主键 ID，自动递增'),
  ('aic4j_skill','tenant_id','所属租户 ID，运行时由服务端身份确定'),
  ('aic4j_skill','code','技能唯一编码，使用小写字母、数字和连字符'),
  ('aic4j_skill','name','技能显示名称'),
  ('aic4j_skill','description','技能用途及适用场景描述'),
  ('aic4j_skill','category','技能分类；空字符串表示未分类'),
  ('aic4j_skill','enabled','技能是否启用：1=启用，0=停用；默认 1'),
  ('aic4j_skill','created_at','创建时间'),
  ('aic4j_skill','updated_at','最近修改时间'),
  ('aic4j_skill_asset','id','技能资源主键 ID，自动递增'),
  ('aic4j_skill_asset','tenant_id','所属租户 ID'),
  ('aic4j_skill_asset','version_id','所属技能版本 ID'),
  ('aic4j_skill_asset','file_path','技能包内相对路径，仅允许 references、assets 或 scripts 目录'),
  ('aic4j_skill_asset','file_content','技能资源文件内容'),
  ('aic4j_skill_asset','file_size','文件大小，单位为字节'),
  ('aic4j_skill_evaluation','id','技能评估记录主键 ID，自动递增'),
  ('aic4j_skill_evaluation','tenant_id','所属租户 ID'),
  ('aic4j_skill_evaluation','skill_id','被评估技能 ID'),
  ('aic4j_skill_evaluation','version_id','本次使用的技能版本 ID'),
  ('aic4j_skill_evaluation','case_id','测试用例 ID'),
  ('aic4j_skill_evaluation','agent_id','运行测试的智能体 ID'),
  ('aic4j_skill_evaluation','status','评估状态：RUNNING=运行中，PASS=通过，FAIL=未通过，MANUAL=待人工评估，ERROR=执行出错'),
  ('aic4j_skill_evaluation','elapsed_ms','执行耗时，单位毫秒；NULL=尚未结束'),
  ('aic4j_skill_evaluation','input_tokens','模型输入 Token 数；NULL=模型未提供或尚未统计'),
  ('aic4j_skill_evaluation','output_tokens','模型输出 Token 数；NULL=模型未提供或尚未统计'),
  ('aic4j_skill_evaluation','created_at','评估开始时间'),
  ('aic4j_skill_evaluation','completed_at','评估结束时间；NULL=尚未结束'),
  ('aic4j_skill_permission_init','id','完成技能权限初始化的租户 ID'),
  ('aic4j_skill_permission_init','completed_at','技能权限初始化完成时间'),
  ('aic4j_skill_review','id','技能审核记录主键 ID，自动递增'),
  ('aic4j_skill_review','tenant_id','所属租户 ID'),
  ('aic4j_skill_review','skill_id','所属技能 ID'),
  ('aic4j_skill_review','version_id','审核的技能版本 ID'),
  ('aic4j_skill_review','operator_id','审核操作人 ID；0=系统测试'),
  ('aic4j_skill_review','action','审核动作：SUBMIT=提交审核，APPROVE=审核通过，REJECT=驳回'),
  ('aic4j_skill_review','note','审核说明；空字符串表示未填写'),
  ('aic4j_skill_review','created_at','审核操作时间'),
  ('aic4j_skill_run','id','技能运行记录主键 ID，自动递增'),
  ('aic4j_skill_run','tenant_id','所属租户 ID'),
  ('aic4j_skill_run','agent_id','执行技能的智能体 ID'),
  ('aic4j_skill_run','skill_id','执行的技能 ID'),
  ('aic4j_skill_run','version_id','本次固定执行的技能版本 ID'),
  ('aic4j_skill_run','access_key_id','第三方接入凭据 ID；NULL=管理端调用'),
  ('aic4j_skill_run','subject_hash','用户实体标识摘要，不保存明文用户标识'),
  ('aic4j_skill_run','trigger_source','触发来源：EXPLICIT=显式指定，RULE=规则匹配，MODEL=模型选择'),
  ('aic4j_skill_run','status','运行状态：RUNNING=执行中，SUCCESS=成功，FAILED=失败；默认 RUNNING'),
  ('aic4j_skill_run','detail_json','脱敏的技能选择和步骤信息，JSON 格式'),
  ('aic4j_skill_run','created_at','运行开始时间'),
  ('aic4j_skill_run','completed_at','运行结束时间；NULL=尚未结束'),
  ('aic4j_skill_test_case','id','技能测试用例主键 ID，自动递增'),
  ('aic4j_skill_test_case','tenant_id','所属租户 ID'),
  ('aic4j_skill_test_case','skill_id','所属技能 ID'),
  ('aic4j_skill_test_case','name','测试用例名称'),
  ('aic4j_skill_test_case','input_text','测试输入内容'),
  ('aic4j_skill_test_case','expected_text','人工配置的预期结果或检查说明'),
  ('aic4j_skill_test_case','created_at','测试用例创建时间'),
  ('aic4j_skill_test_case','updated_at','测试用例最近修改时间'),
  ('aic4j_skill_version','id','技能版本主键 ID，自动递增'),
  ('aic4j_skill_version','tenant_id','所属租户 ID'),
  ('aic4j_skill_version','skill_id','所属技能 ID'),
  ('aic4j_skill_version','version_no','版本号，例如 1.0.0'),
  ('aic4j_skill_version','status','版本状态：DRAFT=草稿，PENDING=待审核，PUBLISHED=已发布，OFFLINE=已下线；默认 DRAFT'),
  ('aic4j_skill_version','markdown','技能说明正文，采用 SKILL.md 格式'),
  ('aic4j_skill_version','triggers_json','自动触发词 JSON 数组；空数组表示不按关键词触发'),
  ('aic4j_skill_version','tool_ids_json','允许技能调用的智能体工具编码 JSON 数组；空数组表示不使用工具'),
  ('aic4j_skill_version','scripts_enabled','是否允许隔离执行技能脚本：1=允许，0=不允许；默认 0'),
  ('aic4j_skill_version','knowledge_mode','知识策略：INHERIT=继承图流程，REQUIRE=必须检索，OFF=不检索；默认 INHERIT'),
  ('aic4j_skill_version','memory_mode','记忆策略：INHERIT=继承图流程，REQUIRE=必须检索，OFF=不检索；默认 INHERIT'),
  ('aic4j_skill_version','input_schema_json','输入参数 JSON Schema；空对象表示未配置'),
  ('aic4j_skill_version','output_schema_json','输出参数 JSON Schema；空对象表示未配置'),
  ('aic4j_skill_version','created_at','版本创建时间'),
  ('aic4j_skill_version','published_at','发布时间；NULL=尚未发布'),
  ('aic4j_tenant','id','租户主键 ID；自动递增'),
  ('aic4j_tenant','code','租户登录编码，例如 ailanggraph=默认历史租户'),
  ('aic4j_tenant','name','租户名称'),
  ('aic4j_tenant','enabled','启用状态：1=启用，0=停用；默认 1'),
  ('aic4j_tenant','created_at','创建时间'),
  ('aic4j_tool_binding','id','对应智能体工具挂载 ID，即 aic4j_agent_plugin.id'),
  ('aic4j_tool_binding','tenant_id','挂载所属租户 ID，由服务端授权上下文提供'),
  ('aic4j_tool_binding','server_id','当前租户的工具服务 ID'),
  ('aic4j_tool_binding','signature','挂载时的服务、协议、地址、认证配置、工具名称、说明和输入约束摘要，发生变化须重新挂载'),
  ('aic4j_tool_model','id','工具模型配置主键 ID；自动递增'),
  ('aic4j_tool_model','name','工具模型配置名称'),
  ('aic4j_tool_model','provider','模型服务商编码：DEEPSEEK=深度求索，GLM=智谱，BAILIAN=阿里云百炼，OPENAI=OpenAI，NEW_API=自建兼容网关，EXTERNAL_GATEWAY=外部能力网关，OLLAMA=本地模型，OPENROUTER=多模型路由，GOOGLE_GEMINI=谷歌双子座，POLLINATIONS=Pollinations 聚合平台，MOONSHOT=月之暗面，SILICONFLOW=硅基流动，VOLCENGINE_ARK=火山方舟，HUNYUAN=腾讯混元，QIANFAN=百度千帆，MINIMAX=稀宇科技，XINGHUO=讯飞星火，ANTHROPIC=Claude 系列，XAI=Grok 系列，GROQ=Groq 推理服务，MISTRAL=法国 Mistral 模型，TOGETHER=Together AI 平台，PERPLEXITY=联网问答平台，COHERE=Cohere 语言模型，FIREWORKS=Fireworks AI 平台'),
  ('aic4j_tool_model','capability','工具能力：OCR=文档识别，ASR=语音识别，TTS=语音合成'),
  ('aic4j_tool_model','key_ciphertext','加密保存的模型 API 密钥；空字符串表示待补充或该模型无需密钥'),
  ('aic4j_tool_model','tenant_id','所属租户 ID；1=aiLanggraph 历史租户；默认 1'),
  ('aic4j_tool_operation','operation_id','动作摘要，绑定主体、轮次、工具配置与最终参数。同一轮重复动作沿用相同 ID'),
  ('aic4j_tool_operation','tenant_id','服务端认证的租户 ID，由租户拦截器写入，禁止使用调用方传入值'),
  ('aic4j_tool_operation','agent_id','本次对话使用的智能体 ID'),
  ('aic4j_tool_operation','scope_hash','租户、调用方、实体、智能体、会话与轮次的 SHA-256 摘要，不保存原始用户标识'),
  ('aic4j_tool_operation','tool_id','工具挂载编码，skill_run_script 表示经授权的技能脚本'),
  ('aic4j_tool_operation','token_hash','一次性确认凭据的 SHA-256 摘要，防止确认其他动作或复用旧授权'),
  ('aic4j_tool_operation','status','WAITING=等待确认，RUNNING=已领取执行权，SUCCESS=成功，UNKNOWN=结果未知须核对，CANCELLED=已取消，EXPIRED=授权已过期'),
  ('aic4j_tool_operation','result_cipher','成功后可重用的加密工具结果，NULL 表示无已确认结果'),
  ('aic4j_tool_operation','expires_at','确认凭据失效的 UTC 时间，过期后不再领取执行权'),
  ('aic4j_tool_operation','created_at','创建待确认动作的 UTC 时间'),
  ('aic4j_tool_operation','updated_at','最后一次状态变更的 UTC 时间'),
  ('aic4j_tool_permission_init','id','已完成工具中心权限初始化的租户 ID'),
  ('aic4j_tool_permission_init','completed_at','首次初始化工具中心权限上限的时间，后续重启不再自动追加权限'),
  ('aic4j_tool_server','id','工具服务主键 ID；自动递增'),
  ('aic4j_tool_server','tenant_id','所属租户 ID，由服务端授权上下文提供'),
  ('aic4j_tool_server','name','租户内唯一的工具服务名称'),
  ('aic4j_tool_server','description','工具服务说明；空字符串表示未填写'),
  ('aic4j_tool_server','protocol','连接协议：MCP_HTTP=可流式 HTTP，MCP_SSE=传统服务器推送事件，MCP_WS=双向 WebSocket，HTTP_JSON=普通 JSON 接口，LOCAL=平台内置工具'),
  ('aic4j_tool_server','endpoint_url','服务端固定的调用地址，不含密钥；内置工具使用空字符串'),
  ('aic4j_tool_server','auth_type','认证方式：NONE=无凭据，BEARER=持有者令牌，API_KEY=指定请求头携带密钥'),
  ('aic4j_tool_server','auth_header','API_KEY 认证使用的请求头名称，其他方式为空字符串'),
  ('aic4j_tool_server','auth_cipher','加密保存的服务凭据，NULL=未配置'),
  ('aic4j_tool_server','tools_json','工具目录，含远端名称、说明、输入参数约束和开关；空数组表示未发现工具'),
  ('aic4j_tool_server','enabled','服务开关：1=启用，0=停用；默认 1；实际调用还需通过校验并开启具体工具'),
  ('aic4j_tool_server','verify_status','校验状态：UNTESTED=尚未测试，PASSED=已验证，FAILED=验证失败，MANUAL=手工登记的接口'),
  ('aic4j_tool_server','verified_at','上一次连通性检测时间；NULL=从未测试'),
  ('aic4j_tool_server','revision','并发修改版本号，默认 1 表示首次保存；更新时递增，拒绝过期写入'),
  ('aic4j_tool_server','created_at','创建时间，精确到毫秒'),
  ('aic4j_tool_server','updated_at','最后修改时间，精确到毫秒'),
  ('aic4j_user_token','id','第三方用户访问令牌的哈希摘要'),
  ('aic4j_user_token','tenant_id','所属租户 ID；1=aiLanggraph 历史租户'),
  ('aic4j_user_token','access_key_id','关联的第三方接入凭据 ID'),
  ('aic4j_user_token','access_key_hash','签发时的接入凭据哈希，凭据轮换后旧令牌失效'),
  ('aic4j_user_token','agent_id','关联的智能体 ID'),
  ('aic4j_user_token','scope_id','接入方命名空间 ID'),
  ('aic4j_user_token','subject_id','令牌绑定的内部隔离实体 ID'),
  ('aic4j_user_token','expires_at','过期时间'),
  ('aic4j_user_token','created_at','创建时间'),
  ('aic4j_user_token','revoked','用户访问令牌撤销状态：1=已撤销，0=未撤销；默认 0'),
  ('aic4j_vector_config','id','当前租户的向量数据库配置 ID'),
  ('aic4j_vector_config','name','向量数据库配置名称'),
  ('aic4j_vector_config','base_url','服务连接地址'),
  ('aic4j_vector_config','token_ciphertext','加密保存的向量数据库访问凭据'),
  ('aic4j_vector_config','created_at','创建时间'),
  ('aic4j_vector_config','updated_at','最后更新时间'),
  ('aic4j_vector_config','tenant_id','所属租户 ID；1=aiLanggraph 历史租户；默认 1');

-- 预检查必须在第一个 ALTER 之前完成，防止用不完整字段定义覆盖现有属性。
SET @aic4j_expected = (SELECT COUNT(*) FROM `_aic4j_field_comment_patch`);
SET @aic4j_found = (SELECT COUNT(*) FROM `_aic4j_field_comment_patch` p
  JOIN information_schema.COLUMNS c ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name);
SET @aic4j_unsupported = (SELECT COUNT(*) FROM `_aic4j_field_comment_patch` p
  JOIN information_schema.COLUMNS c ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.EXTRA NOT IN ('','auto_increment') OR c.GENERATION_EXPRESSION <> '' OR c.IS_NULLABLE NOT IN ('YES','NO'));
SET @aic4j_guard = IF(DATABASE() IS NOT NULL AND @aic4j_expected=@aic4j_found AND @aic4j_unsupported=0 AND FIND_IN_SET('NO_BACKSLASH_ESCAPES', @@SESSION.sql_mode)=0,
  'DO 0', 'SELECT * FROM `aic4j_patch_precheck_failed_check_database_and_columns`');
PREPARE aic4j_comment_stmt FROM @aic4j_guard;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- ai_agent
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `ai_agent` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='ai_agent' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- ai_document
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `ai_document` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='ai_document' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- ai_knowledge
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `ai_knowledge` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='ai_knowledge' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- ai_memory_entry
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `ai_memory_entry` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='ai_memory_entry' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- ai_memory_library
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `ai_memory_library` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='ai_memory_library' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- ai_model_config
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `ai_model_config` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='ai_model_config' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- ai_prompt
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `ai_prompt` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='ai_prompt' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_access_key
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_access_key` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_access_key' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_access_key_scope
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_access_key_scope` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_access_key_scope' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_access_skill_scope
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_access_skill_scope` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_access_skill_scope' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_access_tool_scope
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_access_tool_scope` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_access_tool_scope' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_admin_session
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_admin_session` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_admin_session' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_admin_user
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_admin_user` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_admin_user' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_agent_context_options
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_agent_context_options` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_agent_context_options' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_agent_options
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_agent_options` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_agent_options' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_agent_plugin
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_agent_plugin` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_agent_plugin' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_agent_skill
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_agent_skill` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_agent_skill' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_external_subject
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_external_subject` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_external_subject' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_graph_policy
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_graph_policy` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_graph_policy' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_kb_chunk
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_kb_chunk` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_kb_chunk' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_kb_chunk_meta
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_kb_chunk_meta` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_kb_chunk_meta' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_kb_document
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_kb_document` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_kb_document' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_kb_recall
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_kb_recall` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_kb_recall' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_kb_resource
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_kb_resource` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_kb_resource' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_kb_settings
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_kb_settings` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_kb_settings' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_kb_task
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_kb_task` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_kb_task' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_kb_unit
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_kb_unit` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_kb_unit' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_kb_version
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_kb_version` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_kb_version' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_memory_audit
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_memory_audit` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_memory_audit' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_memory_deferred
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_memory_deferred` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_memory_deferred' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_memory_deferred_context
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_memory_deferred_context` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_memory_deferred_context' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_memory_detail
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_memory_detail` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_memory_detail' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_memory_event
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_memory_event` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_memory_event' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_memory_external_request
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_memory_external_request` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_memory_external_request' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_memory_history
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_memory_history` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_memory_history' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_memory_history_event
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_memory_history_event` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_memory_history_event' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_memory_library_meta
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_memory_library_meta` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_memory_library_meta' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_memory_migration
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_memory_migration` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_memory_migration' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_memory_mount
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_memory_mount` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_memory_mount' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_memory_rule
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_memory_rule` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_memory_rule' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_memory_semantic_config
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_memory_semantic_config` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_memory_semantic_config' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_memory_task
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_memory_task` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_memory_task' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_memory_vector
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_memory_vector` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_memory_vector' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_model_route
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_model_route` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_model_route' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_permission_catalog
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_permission_catalog` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_permission_catalog' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_rag_cell
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_rag_cell` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_rag_cell' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_rag_column
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_rag_column` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_rag_column' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_rag_grant
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_rag_grant` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_rag_grant' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_rag_import_job
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_rag_import_job` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_rag_import_job' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_rag_import_target
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_rag_import_target` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_rag_import_target' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_rag_ocr_checkpoint
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_rag_ocr_checkpoint` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_rag_ocr_checkpoint' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_rag_table
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_rag_table` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_rag_table' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_rag_window
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_rag_window` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_rag_window' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_rbac_init
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_rbac_init` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_rbac_init' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_rbac_role
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_rbac_role` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_rbac_role' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_rbac_role_permission
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_rbac_role_permission` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_rbac_role_permission' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_rbac_tenant_grant
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_rbac_tenant_grant` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_rbac_tenant_grant' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_rbac_user_role
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_rbac_user_role` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_rbac_user_role' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_retrieval_model
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_retrieval_model` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_retrieval_model' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_security_audit
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_security_audit` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_security_audit' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_skill
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_skill` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_skill' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_skill_asset
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_skill_asset` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_skill_asset' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_skill_evaluation
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_skill_evaluation` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_skill_evaluation' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_skill_permission_init
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_skill_permission_init` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_skill_permission_init' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_skill_review
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_skill_review` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_skill_review' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_skill_run
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_skill_run` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_skill_run' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_skill_test_case
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_skill_test_case` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_skill_test_case' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_skill_version
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_skill_version` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_skill_version' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_tenant
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_tenant` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_tenant' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_tool_binding
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_tool_binding` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_tool_binding' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_tool_model
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_tool_model` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_tool_model' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_tool_operation
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_tool_operation` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_tool_operation' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_tool_permission_init
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_tool_permission_init` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_tool_permission_init' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_tool_server
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_tool_server` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_tool_server' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_user_token
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_user_token` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_user_token' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- aic4j_vector_config
SET @aic4j_alter = (
  SELECT COALESCE(CONCAT('ALTER TABLE `aic4j_vector_config` ',
    GROUP_CONCAT(CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
      IF(c.CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME)),
      IF(c.IS_NULLABLE='NO', ' NOT NULL', ' NULL'),
      IF(c.COLUMN_DEFAULT IS NULL, IF(c.IS_NULLABLE='YES', ' DEFAULT NULL', ''), CONCAT(' DEFAULT ', QUOTE(c.COLUMN_DEFAULT))),
      IF(c.EXTRA='auto_increment', ' AUTO_INCREMENT', ''), ' COMMENT ', QUOTE(p.description))
      ORDER BY c.ORDINAL_POSITION SEPARATOR ', '), ', ALGORITHM=INPLACE, LOCK=NONE'), 'DO 0')
  FROM information_schema.COLUMNS c JOIN `_aic4j_field_comment_patch` p
    ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='aic4j_vector_config' AND BINARY c.COLUMN_COMMENT <> BINARY p.description
);
PREPARE aic4j_comment_stmt FROM @aic4j_alter;
EXECUTE aic4j_comment_stmt;
DEALLOCATE PREPARE aic4j_comment_stmt;

-- 返回剩余注释不一致的字段数；正常应为 0。
SELECT COUNT(*) AS `remaining_fields` FROM `_aic4j_field_comment_patch` p
  JOIN information_schema.COLUMNS c ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=p.table_name AND c.COLUMN_NAME=p.column_name
  WHERE BINARY c.COLUMN_COMMENT <> BINARY p.description;
DROP TEMPORARY TABLE `_aic4j_field_comment_patch`;
SET SESSION group_concat_max_len = @aic4j_old_group_concat_max_len;
SET SESSION lock_wait_timeout = @aic4j_old_lock_wait_timeout;
