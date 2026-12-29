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
  ('ai_agent','provider','模型服务商编码：DEMO=本地演示，DEEPSEEK=深度求索，GLM=智谱，BAILIAN=阿里云百炼'),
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
  ('ai_model_config','provider','模型服务商编码：DEMO=本地演示，DEEPSEEK=深度求索，GLM=智谱，BAILIAN=阿里云百炼'),
  ('ai_model_config','model','厂商提供的模型标识或名称'),
  ('ai_model_config','key_ciphertext','加密保存的模型 API 密钥'),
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
  ('aic4j_agent_plugin','tenant_id','所属租户 ID；默认 1'),
  ('aic4j_agent_plugin','agent_id','挂载工具的智能体 ID'),
  ('aic4j_agent_plugin','tool_id','第三方请求使用的工具 ID'),
  ('aic4j_agent_plugin','name','工具名称'),
  ('aic4j_agent_plugin','description','供模型判断使用时机的工具说明'),
  ('aic4j_agent_plugin','protocol','工具协议：HTTP_JSON=JSON 接口，MCP_HTTP=可流式 HTTP MCP'),
  ('aic4j_agent_plugin','endpoint_url','管理员配置的工具服务地址'),
  ('aic4j_agent_plugin','remote_name','MCP 服务中的工具名称；HTTP_JSON 时为空'),
  ('aic4j_agent_plugin','schema_json','工具输入 JSON Schema'),
  ('aic4j_agent_plugin','auth_cipher','工具 Bearer 凭据密文；NULL=无凭据'),
  ('aic4j_agent_plugin','enabled','是否启用：1=启用，0=停用；默认 1'),
  ('aic4j_agent_plugin','created_at','创建时间'),
  ('aic4j_agent_plugin','updated_at','最后更新时间'),
  ('aic4j_external_subject','id','内部隔离实体 ID'),
  ('aic4j_external_subject','access_key_id','关联的第三方接入凭据 ID'),
  ('aic4j_external_subject','external_id','接入方传入的外部实体标识'),
  ('aic4j_external_subject','created_at','创建时间'),
  ('aic4j_external_subject','tenant_id','所属租户 ID；1=aiLanggraph 历史租户；默认 1'),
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
  ('aic4j_memory_semantic_config','enabled','启用状态：1=启用，0=停用；默认 1'),
  ('aic4j_memory_semantic_config','updated_at','最后更新时间'),
  ('aic4j_memory_semantic_config','tenant_id','所属租户 ID；1=aiLanggraph 历史租户；默认 1'),
  ('aic4j_memory_semantic_config','rerank_model_id','重排序（Rerank）模型配置 ID；NULL=未设置'),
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
  ('aic4j_permission_catalog','code','服务端注册的权限编码；menu=菜单，platform=平台，tenant=租户，tenants=租户管理，graph=图流程，agents=智能体，models=模型，prompts=提示词，knowledge=知识库，memory=记忆库，access=接入凭据，members=成员，roles=角色，permissions=权限，migration=迁移，docs=文档，read=查看，write=维护，recall=召回，run=执行，admin=管理员操作，grant=授权'),
  ('aic4j_permission_catalog','label','权限展示名称'),
  ('aic4j_permission_catalog','plane','权限所属范围：PLATFORM=平台管理，TENANT=租户工作区'),
  ('aic4j_permission_catalog','kind','权限类型：MENU=菜单权限，API=接口权限'),
  ('aic4j_permission_catalog','group_name','权限所属分组名称'),
  ('aic4j_permission_catalog','enabled','启用状态：1=启用，0=停用；默认 1'),
  ('aic4j_permission_catalog','sort_order','权限目录展示排序号，数字越小越靠前；默认 0'),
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
  ('aic4j_retrieval_model','key_ciphertext','加密保存的模型 API 密钥'),
  ('aic4j_retrieval_model','created_at','创建时间'),
  ('aic4j_retrieval_model','updated_at','最后更新时间'),
  ('aic4j_retrieval_model','tenant_id','所属租户 ID；1=aiLanggraph 历史租户；默认 1'),
  ('aic4j_security_audit','id','安全审计记录主键 ID；自动递增'),
  ('aic4j_security_audit','operator_id','执行管理操作的账号 ID'),
  ('aic4j_security_audit','subject_tenant_id','操作者所属租户 ID；0=平台'),
  ('aic4j_security_audit','target_tenant_id','管理操作或历史迁移的目标租户 ID'),
  ('aic4j_security_audit','action','管理操作：TENANT_CREATE=创建租户，TENANT_ENABLE=启用租户，TENANT_DISABLE=停用租户，TENANT_ADMIN_CREATE=创建租户管理员，TENANT_ADMIN_ENABLE=启用租户管理员，TENANT_ADMIN_DISABLE=停用租户管理员，TENANT_ADMIN_PASSWORD_RESET=重置租户管理员密码，USER_CREATE=创建成员，USER_ENABLE=启用成员，USER_DISABLE=停用成员，USER_PASSWORD_RESET=重置成员密码，ROLE_CREATE=创建角色，ROLE_UPDATE=修改角色，ROLE_DELETE=删除角色，ROLE_GRANTS=角色授权，USER_ROLES=分配角色，TENANT_GRANTS=租户授权，PERMISSION_UPDATE=修改权限目录'),
  ('aic4j_security_audit','target_id','管理操作涉及的目标记录 ID；NULL=未设置'),
  ('aic4j_security_audit','created_at','创建时间'),
  ('aic4j_tenant','id','租户主键 ID；自动递增'),
  ('aic4j_tenant','code','租户登录编码，例如 ailanggraph=默认历史租户'),
  ('aic4j_tenant','name','租户名称'),
  ('aic4j_tenant','enabled','启用状态：1=启用，0=停用；默认 1'),
  ('aic4j_tenant','created_at','创建时间'),
  ('aic4j_tool_model','id','工具模型配置主键 ID；自动递增'),
  ('aic4j_tool_model','name','工具模型配置名称'),
  ('aic4j_tool_model','provider','模型服务商编码：DEMO=本地演示，DEEPSEEK=深度求索，GLM=智谱，BAILIAN=阿里云百炼'),
  ('aic4j_tool_model','capability','工具能力：OCR=文档识别，ASR=语音识别，TTS=语音合成'),
  ('aic4j_tool_model','key_ciphertext','加密保存的模型 API 密钥'),
  ('aic4j_tool_model','tenant_id','所属租户 ID；1=aiLanggraph 历史租户；默认 1'),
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
