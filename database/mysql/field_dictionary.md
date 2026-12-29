# 数据库字段说明

每个字段的用途、默认值及本项目使用的状态编码含义，以实际服务端实现为准。
带 `NULL` 的字段说明“未设置”；枚举以外的厂商、模型标识或错误码由对应配置及厂商返回决定。
修改字段或状态代码时，应同步更新初始化 SQL、升级补丁和本字典。

## `ai_agent`

| 字段 | 中文说明 |
| --- | --- |
| `id` | 智能体主键 ID；自动递增 |
| `name` | 智能体名称 |
| `description` | 说明和描述；NULL=未设置 |
| `provider` | 模型服务商编码：DEMO=本地演示，DEEPSEEK=深度求索，GLM=智谱，BAILIAN=阿里云百炼 |
| `model` | 厂商提供的模型标识或名称 |
| `prompt_id` | 绑定的提示词模板 ID；NULL=未设置 |
| `knowledge_id` | 关联的知识库 ID；NULL=未设置 |
| `memory_library_id` | 智能体绑定的默认记忆库 ID；NULL=未设置 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `ai_document`

| 字段 | 中文说明 |
| --- | --- |
| `id` | 知识文档主键 ID；自动递增 |
| `knowledge_id` | 关联的知识库 ID |
| `name` | 知识文档名称 |
| `content` | 知识文档原始文本内容 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `ai_knowledge`

| 字段 | 中文说明 |
| --- | --- |
| `id` | 知识库主键 ID；自动递增 |
| `name` | 知识库名称 |
| `description` | 说明和描述；NULL=未设置 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `ai_memory_entry`

| 字段 | 中文说明 |
| --- | --- |
| `id` | 记忆条目主键 ID；自动递增 |
| `library_id` | 关联的记忆库 ID |
| `user_key` | 记忆所属实体标识，第三方调用时为隔离后的内部用户标识 |
| `content` | 长期记忆的文本内容 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `ai_memory_library`

| 字段 | 中文说明 |
| --- | --- |
| `id` | 记忆库主键 ID；自动递增 |
| `name` | 记忆库名称 |
| `description` | 说明和描述；NULL=未设置 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `ai_model_config`

| 字段 | 中文说明 |
| --- | --- |
| `id` | 对话模型配置主键 ID；自动递增 |
| `name` | 对话模型配置名称 |
| `provider` | 模型服务商编码：DEMO=本地演示，DEEPSEEK=深度求索，GLM=智谱，BAILIAN=阿里云百炼 |
| `model` | 厂商提供的模型标识或名称 |
| `key_ciphertext` | 加密保存的模型 API 密钥 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `ai_prompt`

| 字段 | 中文说明 |
| --- | --- |
| `id` | 提示词模板主键 ID；自动递增 |
| `name` | 提示词模板名称 |
| `content` | 提示词模板正文，可包含约定的变量 |
| `description` | 说明和描述；NULL=未设置 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `aic4j_access_key`

| 字段 | 中文说明 |
| --- | --- |
| `id` | 接入凭据主键 ID；自动递增 |
| `name` | 接入凭据名称 |
| `agent_id` | 关联的智能体 ID |
| `token_hash` | 接入凭据的哈希摘要，数据库不保存凭据明文 |
| `prefix` | 接入凭据的展示前缀，不是完整令牌 |
| `enabled` | 启用状态：1=启用，0=停用；默认 1 |
| `created_at` | 创建时间 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `aic4j_access_key_scope`

| 字段 | 中文说明 |
| --- | --- |
| `id` | 关联的接入凭据 ID |
| `scope_id` | 接入方命名空间 ID |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `aic4j_admin_session`

| 字段 | 中文说明 |
| --- | --- |
| `id` | 管理会话令牌的哈希摘要 |
| `user_id` | 关联的管理账号 ID |
| `credential_version` | 账号凭据版本，修改密码或状态后递增以使旧会话失效 |
| `workspace_tenant_id` | 会话所属工作区租户 ID；0=平台工作区 |
| `csrf_token` | 当前会话的跨站请求伪造防护令牌 |
| `expires_at` | 过期时间 |
| `created_at` | 创建时间 |

## `aic4j_admin_user`

| 字段 | 中文说明 |
| --- | --- |
| `id` | 管理账号主键 ID；自动递增 |
| `tenant_id` | 账号所属范围 ID；0=平台账号，其他值=对应租户 ID；默认 0 |
| `username` | 管理端登录账号 |
| `password_hash` | 管理账号密码的不可逆哈希 |
| `role_name` | 账号类型：PLATFORM_ADMIN=平台管理员，PLATFORM_MEMBER=平台成员，TENANT_ADMIN=租户管理员，TENANT_MEMBER=租户成员 |
| `enabled` | 启用状态：1=启用，0=停用；默认 1 |
| `must_change_password` | 首次登录是否必须改密：1=必须修改，0=无需强制修改；默认 1 |
| `credential_version` | 账号凭据版本，修改密码或状态后递增以使旧会话失效；默认 1 |
| `failed_attempts` | 连续登录失败次数，达到阈值会触发暂时锁定；默认 0 |
| `locked_until` | 账号锁定截止时间；NULL=当前没有锁定截止时间 |
| `created_at` | 创建时间 |

## `aic4j_agent_context_options`

| 字段 | 中文说明 |
| --- | --- |
| `id` | 关联的智能体 ID |
| `archive_enabled` | 较早对话摘录开关：1=开启，0=关闭；默认 0 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `aic4j_agent_plugin`

| 字段 | 中文说明 |
| --- | --- |
| `id` | 智能体工具配置主键 ID；自动递增 |
| `tenant_id` | 所属租户 ID；默认 1 |
| `agent_id` | 挂载工具的智能体 ID |
| `tool_id` | 第三方请求使用的工具 ID |
| `name` | 工具名称 |
| `description` | 供模型判断使用时机的工具说明 |
| `protocol` | 工具协议：HTTP_JSON=JSON 接口，MCP_HTTP=可流式 HTTP MCP |
| `endpoint_url` | 管理员配置的工具服务地址 |
| `remote_name` | MCP 服务中的工具名称；HTTP_JSON 时为空 |
| `schema_json` | 工具输入 JSON Schema |
| `auth_cipher` | 工具 Bearer 凭据密文；NULL=无凭据 |
| `enabled` | 是否启用：1=启用，0=停用；默认 1 |
| `created_at` | 创建时间 |
| `updated_at` | 最后更新时间 |

## `aic4j_agent_options`

| 字段 | 中文说明 |
| --- | --- |
| `id` | 关联的智能体 ID |
| `history_turns` | 短期记忆携带的历史对话轮数；0=仅本轮；默认 6 |
| `voice_mode` | 交互模式：TEXT=纯文本，CASCADE=语音识别、对话、语音合成三段式；默认 TEXT |
| `asr_config_id` | 语音识别（ASR）工具模型配置 ID；NULL=未设置 |
| `tts_config_id` | 语音合成（TTS）工具模型配置 ID；NULL=未设置 |
| `voice_id` | 语音合成音色：stella=海星女声，tide=暗潮男声；默认 stella |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `aic4j_external_subject`

| 字段 | 中文说明 |
| --- | --- |
| `id` | 内部隔离实体 ID |
| `access_key_id` | 关联的第三方接入凭据 ID |
| `external_id` | 接入方传入的外部实体标识 |
| `created_at` | 创建时间 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `aic4j_kb_chunk`

| 字段 | 中文说明 |
| --- | --- |
| `id` | 知识分片主键 ID；自动递增 |
| `knowledge_id` | 关联的知识库 ID |
| `document_id` | 关联的知识文档 ID |
| `version_id` | 关联的知识文档版本 ID |
| `chunk_no` | 分片在文档版本中的序号 |
| `chunk_text` | 知识分片的文本内容 |
| `vector_status` | 向量索引状态：ABSENT=未索引，PENDING=待索引，INDEXING=索引中，INDEXED=已索引，FAILED=失败，OFFLINE=已下线；NULL=未设置 |
| `created_at` | 创建时间；NULL=未设置 |
| `updated_at` | 最后更新时间；NULL=未设置 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `aic4j_kb_chunk_meta`

| 字段 | 中文说明 |
| --- | --- |
| `id` | 关联的知识分片 ID |
| `metadata_json` | 分片来源、章节等元数据的 JSON 内容 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `aic4j_kb_document`

| 字段 | 中文说明 |
| --- | --- |
| `id` | 关联的知识文档 ID |
| `tags_json` | 文档检索标签，JSON 数组；NULL=未设置 |
| `document_code` | 文档业务编码；NULL=未设置 |
| `source_type` | 文档来源：FILE=文件，TEXT=文本，URL=网页地址，API=接口；NULL=未设置 |
| `source_uri` | 文档来源地址或资源引用；NULL=未设置 |
| `language` | 文档语言编码，例如 zh-CN=简体中文；NULL=未设置 |
| `status` | 文档状态：DRAFT=草稿，PARSING=解析中，PARSED=已解析，PENDING=待处理，PUBLISHED=已发布，OFFLINE=已下线，FAILED=失败，DELETED=已删除；NULL=未设置 |
| `current_version_id` | 文档当前引用的已发布版本 ID；NULL=未设置 |
| `remark` | 备注说明；NULL=未设置 |
| `created_at` | 创建时间；NULL=未设置 |
| `updated_at` | 最后更新时间；NULL=未设置 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `aic4j_kb_recall`

| 字段 | 中文说明 |
| --- | --- |
| `id` | 知识召回记录主键 ID；自动递增 |
| `knowledge_id` | 关联的知识库 ID |
| `request_id` | 本次召回请求的唯一标识；NULL=未设置 |
| `query_text` | 召回时输入的查询文本 |
| `top_k` | 召回或重排序最终返回的最大条数；NULL=未设置 |
| `hit_count` | 本次召回命中的分片数量；NULL=未设置 |
| `latency_ms` | 执行耗时，单位毫秒；NULL=未设置 |
| `result_status` | 召回结果：HIT=命中，NO_HIT=未命中，FAILED=失败；NULL=未设置 |
| `recall_mode` | 召回模式：HYBRID=向量和文本混合，MILVUS=向量召回，SQL_FALLBACK=SQL 文本降级，FAILED=失败；NULL=未设置 |
| `degrade_reason` | 召回降级或失败的原因；NULL=未设置 |
| `created_at` | 创建时间；NULL=未设置 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `aic4j_kb_resource`

| 字段 | 中文说明 |
| --- | --- |
| `id` | 上传文件资源主键 ID；自动递增 |
| `original_name` | 上传文件的原始名称；NULL=未设置 |
| `mime_type` | 文件媒体类型，例如 application/pdf=PDF 文档；NULL=未设置 |
| `file_size` | 上传文件大小，单位字节；NULL=未设置 |
| `content` | 上传文件的原始二进制内容 |
| `created_at` | 创建时间；NULL=未设置 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `aic4j_kb_settings`

| 字段 | 中文说明 |
| --- | --- |
| `id` | 关联的知识库 ID |
| `knowledge_code` | 知识库业务编码；NULL=未设置 |
| `business_scope` | 使用范围：AGENT=智能体，GLOBAL=全局，PRIVATE=私有；NULL=未设置 |
| `chunk_strategy` | 分片策略：AUTO=自动，CUSTOM=自定义，GENERAL=通用，PARAGRAPH=按段落，QA=问答；NULL=未设置 |
| `status` | 知识库状态：ACTIVE=启用，INACTIVE=停用，DELETED=已删除；NULL=未设置 |
| `remark` | 备注说明；NULL=未设置 |
| `vector_instance_id` | 向量数据库连接配置 ID；NULL=未设置 |
| `embedding_model_id` | 向量化（Embedding）模型配置 ID；NULL=未设置 |
| `rerank_model_id` | 重排序（Rerank）模型配置 ID；NULL=未设置 |
| `created_at` | 创建时间；NULL=未设置 |
| `updated_at` | 最后更新时间；NULL=未设置 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `aic4j_kb_task`

| 字段 | 中文说明 |
| --- | --- |
| `id` | 知识索引任务主键 ID；自动递增 |
| `knowledge_id` | 关联的知识库 ID |
| `document_id` | 关联的知识文档 ID |
| `version_id` | 关联的知识文档版本 ID |
| `task_type` | 索引任务类型：UPSERT_VECTOR=新增或更新向量索引；NULL=未设置 |
| `status` | 索引任务状态：PENDING=待处理，CLAIMED=处理中，SUCCEEDED=已完成，FAILED_RETRYING=等待重试，QUARANTINED=失败隔离，SUPERSEDED=已失效；NULL=未设置 |
| `retry_count` | 知识索引任务重试次数；NULL=未设置 |
| `last_error_code` | 最近一次索引失败的错误码，例如 INDEX_FAILED=索引失败；NULL=未设置 |
| `total` | 索引任务计划处理的总条数；NULL=未设置 |
| `done` | 已完成的索引条数；NULL=未设置 |
| `available_at` | 待处理任务可执行时间；处理中用于记录领取时间；NULL=未设置 |
| `created_at` | 创建时间；NULL=未设置 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `aic4j_kb_version`

| 字段 | 中文说明 |
| --- | --- |
| `id` | 知识文档版本主键 ID；自动递增 |
| `knowledge_id` | 关联的知识库 ID |
| `document_id` | 关联的知识文档 ID |
| `version_no` | 知识文档版本号 |
| `chunk_strategy` | 分片策略：AUTO=自动，CUSTOM=自定义，GENERAL=通用，PARAGRAPH=按段落，QA=问答；NULL=未设置 |
| `chunk_count` | 文档版本的分片数量；NULL=未设置 |
| `publish_status` | 发布状态：DRAFT=草稿，PUBLISHED=已发布，OFFLINE=已下线；NULL=未设置 |
| `vector_status` | 向量索引状态：ABSENT=未索引，PENDING=待索引，INDEXING=索引中，INDEXED=已索引，FAILED=失败，OFFLINE=已下线；NULL=未设置 |
| `action_reason` | 发布或下线操作填写的原因；NULL=未设置 |
| `created_at` | 创建时间；NULL=未设置 |
| `updated_at` | 最后更新时间；NULL=未设置 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `aic4j_memory_audit`

| 字段 | 中文说明 |
| --- | --- |
| `id` | 记忆审计记录主键 ID；自动递增 |
| `library_id` | 关联的记忆库 ID |
| `entry_id` | 关联的记忆条目 ID |
| `rule_id` | 关联的记忆规则 ID；NULL=未设置 |
| `subject_ref` | 记忆所属实体的引用标识；NULL=未设置 |
| `agent_id` | 关联的智能体 ID；NULL=未设置 |
| `source_id` | 来源请求或任务标识；NULL=未设置 |
| `type` | 记忆类型：FACT=事实，EVENT=事件，PROFILE=画像，SKILL=技能；NULL=未设置 |
| `action` | 记忆操作：ADD=新增，UPDATE=修改，AUTO_UPDATE=自动改期，AUTO_CANCEL=自动取消，AUTO_COMPLETE=自动完成，DEFER=待关联，RESOLVE=自动关联，MANUAL_RESOLVE=人工关联，SUPERSEDE=替代，CONFIRM=确认，DELETE=删除，MIGRATE=迁移；NULL=未设置 |
| `before_status` | 操作前的记忆状态：ACTIVE=有效，PENDING=待确认，DEFERRED=待关联，EXPIRED=已过期，SUPERSEDED=已替代，DELETED=已删除；NULL=未设置 |
| `after_status` | 操作后的记忆状态：ACTIVE=有效，PENDING=待确认，DEFERRED=待关联，EXPIRED=已过期，SUPERSEDED=已替代，DELETED=已删除；NULL=未设置 |
| `actor_kind` | 操作者类型：AUTOMATIC=自动抽取，MEMBER=后台成员，OPEN_API=第三方接口，PLATFORM=平台操作；NULL=未设置 |
| `created_at` | 创建时间 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `aic4j_memory_deferred`

| 字段 | 中文说明 |
| --- | --- |
| `id` | 关联的待处理记忆条目 ID |
| `operation` | 待关联操作：UPDATE=更新，CANCEL=取消，COMPLETE=完成，DEFER=暂缓关联 |
| `target_text` | 待关联变更中模型识别出的目标描述；NULL=未设置 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `aic4j_memory_deferred_context`

| 字段 | 中文说明 |
| --- | --- |
| `id` | 关联的待处理记忆条目 ID |
| `payload_cipher` | 加密保存的待关联事件上下文 |
| `expires_at` | 过期时间 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `aic4j_memory_detail`

| 字段 | 中文说明 |
| --- | --- |
| `id` | 关联的记忆条目 ID |
| `rule_id` | 关联的记忆规则 ID；NULL=未设置 |
| `agent_id` | 关联的智能体 ID；NULL=未设置 |
| `source_id` | 来源请求或任务标识；NULL=未设置 |
| `type` | 记忆类型：FACT=事实，EVENT=事件，PROFILE=画像，SKILL=技能；NULL=未设置 |
| `field_name` | 画像字段名称或技能名称；NULL=未设置 |
| `field_code` | 画像字段编码；NULL=未设置 |
| `status` | 记忆条目状态：ACTIVE=有效，PENDING=待确认，DEFERRED=待关联，EXPIRED=已过期，SUPERSEDED=已替代；NULL=未设置 |
| `event_time` | 事件时间的原文描述；NULL=未设置 |
| `event_state` | 事件状态：PLANNED=计划中，DONE=已完成，CANCELLED=已取消，UNKNOWN=未知；NULL=未设置 |
| `captured_at` | 记忆采集时间；NULL=未设置 |
| `expires_at` | 过期时间；NULL=未设置 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `aic4j_memory_event`

| 字段 | 中文说明 |
| --- | --- |
| `id` | 关联的记忆条目 ID |
| `start_date` | 事件开始日期；NULL=未设置 |
| `end_date` | 事件结束日期（时间范围右边界）；NULL=未设置 |
| `precision_name` | 事件日期精度：DAY=具体日期，WEEK=周，RANGE=日期区间；NULL=未设置 |
| `timezone_name` | 事件日期使用的时区，例如 Asia/Shanghai=中国标准时间；NULL=未设置 |
| `last_source_at` | 事件最近一次来源任务时间；NULL=未设置 |
| `last_source_task_id` | 事件最近一次来源任务 ID；NULL=未设置 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `aic4j_memory_external_request`

| 字段 | 中文说明 |
| --- | --- |
| `id` | 外部记忆请求 ID |
| `agent_id` | 关联的智能体 ID |
| `library_id` | 关联的记忆库 ID |
| `subject_ref` | 记忆所属实体的引用标识 |
| `idempotency_hash` | 幂等键摘要，用于识别重复请求 |
| `payload_hash` | 请求内容摘要，用于识别幂等请求内容是否一致 |
| `status` | 外部记忆请求状态：PROCESSING=处理中，ACCEPTED=已受理，COMPLETED=已完成，COMPLETED_EMPTY=完成但无新增 |
| `result_count` | 任务或请求处理得到的记忆条目数量；默认 0 |
| `created_at` | 创建时间 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `aic4j_memory_history`

| 字段 | 中文说明 |
| --- | --- |
| `id` | 记忆变更历史主键 ID；自动递增 |
| `library_id` | 关联的记忆库 ID |
| `entry_id` | 关联的记忆条目 ID |
| `operation` | 历史变更操作：MANUAL_UPDATE=人工修改，CONFIRM=人工确认，UPDATE=更新，CANCEL=取消，COMPLETE=完成，REPLACE=替换 |
| `previous_content` | 变更前的记忆正文；NULL=未设置 |
| `previous_event_time` | 变更前的事件时间原文；NULL=未设置 |
| `previous_event_state` | 变更前的事件状态：PLANNED=计划中，DONE=已完成，CANCELLED=已取消，UNKNOWN=未知；NULL=未设置 |
| `source_id` | 来源请求或任务标识；NULL=未设置 |
| `created_at` | 创建时间 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `aic4j_memory_history_event`

| 字段 | 中文说明 |
| --- | --- |
| `id` | 关联的记忆变更历史 ID |
| `previous_start_date` | 变更前的事件开始日期；NULL=未设置 |
| `previous_end_date` | 变更前的事件结束日期（右边界）；NULL=未设置 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `aic4j_memory_library_meta`

| 字段 | 中文说明 |
| --- | --- |
| `id` | 关联的记忆库 ID |
| `created_at` | 创建时间 |
| `updated_at` | 最后更新时间 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `aic4j_memory_migration`

| 字段 | 中文说明 |
| --- | --- |
| `id` | 记忆迁移记录主键 ID；自动递增 |
| `source_entry_id` | 历史迁移的原记忆条目 ID |
| `target_tenant_id` | 管理操作或历史迁移的目标租户 ID |
| `target_library_id` | 历史迁移的目标记忆库 ID |
| `target_entry_id` | 历史迁移后生成的目标记忆条目 ID |
| `target_subject` | 历史迁移的目标实体标识 |
| `operator_id` | 执行管理操作的账号 ID |
| `created_at` | 创建时间 |

## `aic4j_memory_mount`

| 字段 | 中文说明 |
| --- | --- |
| `id` | 记忆库挂载主键 ID；自动递增 |
| `agent_id` | 关联的智能体 ID |
| `library_id` | 关联的记忆库 ID |
| `access_mode` | 挂载权限：READ_ONLY=只读，READ_WRITE=读写 |
| `usage_hint` | 记忆库挂载的用途说明；NULL=未设置 |
| `rule_ids_json` | 挂载允许使用的记忆规则 ID 列表，JSON 格式；NULL=未设置 |
| `entity_id_field` | 记忆挂载的实体标识来源字段，例如 userId；NULL=未设置 |
| `default_entity_id` | 百炼兼容接口默认实体 ID；NULL=请求未指定时跳过该库 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `aic4j_memory_rule`

| 字段 | 中文说明 |
| --- | --- |
| `id` | 记忆规则主键 ID；自动递增 |
| `library_id` | 关联的记忆库 ID |
| `type` | 规则类型：FACT=事实及事件，PROFILE=用户画像，SKILL=技能 |
| `name` | 记忆规则名称 |
| `description` | 说明和描述；NULL=未设置 |
| `instruction` | 记忆提取指令；NULL=未设置 |
| `auto_update` | 是否自动更新记忆：1=自动写入，0=需人工确认；默认 1 |
| `ttl_days` | 记忆有效期，单位天；NULL=不设置有效期 |
| `extraction_mode` | 抽取模式：INSTRUCTION=按指令抽取，INTELLIGENT=智能抽取；默认 INSTRUCTION |
| `fields_json` | 画像字段定义的 JSON 数据；code=字段编码，name=字段名称，cardinality=SINGLE 表示单值、MULTI 表示多值；NULL=未设置 |
| `created_at` | 创建时间 |
| `updated_at` | 最后更新时间 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `aic4j_memory_semantic_config`

| 字段 | 中文说明 |
| --- | --- |
| `id` | 关联的记忆库 ID |
| `embedding_model_id` | 向量化（Embedding）模型配置 ID |
| `enabled` | 启用状态：1=启用，0=停用；默认 1 |
| `updated_at` | 最后更新时间 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |
| `rerank_model_id` | 重排序（Rerank）模型配置 ID；NULL=未设置 |

## `aic4j_memory_task`

| 字段 | 中文说明 |
| --- | --- |
| `id` | 记忆抽取任务主键 ID；自动递增 |
| `library_id` | 关联的记忆库 ID |
| `agent_id` | 关联的智能体 ID |
| `rule_id` | 关联的记忆规则 ID |
| `user_key` | 记忆所属实体标识，第三方调用时为隔离后的内部用户标识 |
| `source_id` | 来源请求或任务标识 |
| `status` | 记忆任务状态：PENDING=待处理，RUNNING=运行中，RETRY=待重试，COMPLETED=已完成，COMPLETED_EMPTY=完成但无新增，FAILED=失败，CANCELLED=已取消，EXPIRED=已过期 |
| `attempt_count` | 任务已尝试次数；默认 0 |
| `result_count` | 任务或请求处理得到的记忆条目数量；默认 0 |
| `error_code` | 任务失败错误码：EXTRACTION_FAILED=抽取失败，LEASE_EXPIRED=执行租约过期，BINDING_CHANGED=记忆挂载配置已变更；NULL=未设置 |
| `payload_cipher` | 加密保存的待抽取对话内容；NULL=未设置 |
| `created_at` | 创建时间 |
| `updated_at` | 最后更新时间 |
| `expires_at` | 过期时间 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `aic4j_memory_vector`

| 字段 | 中文说明 |
| --- | --- |
| `id` | 关联的记忆条目 ID |
| `model_id` | 生成该记忆向量的向量模型配置 ID |
| `content_hash` | 记忆内容摘要，用于判断向量是否需要更新 |
| `dimension` | 向量维度 |
| `vector_json` | 向量数组，JSON 格式 |
| `updated_at` | 最后更新时间 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `aic4j_permission_catalog`

| 字段 | 中文说明 |
| --- | --- |
| `code` | 服务端注册的权限编码；menu=菜单，platform=平台，tenant=租户，tenants=租户管理，graph=图流程，agents=智能体，models=模型，prompts=提示词，knowledge=知识库，memory=记忆库，access=接入凭据，members=成员，roles=角色，permissions=权限，migration=迁移，docs=文档，read=查看，write=维护，recall=召回，run=执行，admin=管理员操作，grant=授权 |
| `label` | 权限展示名称 |
| `plane` | 权限所属范围：PLATFORM=平台管理，TENANT=租户工作区 |
| `kind` | 权限类型：MENU=菜单权限，API=接口权限 |
| `group_name` | 权限所属分组名称 |
| `enabled` | 启用状态：1=启用，0=停用；默认 1 |
| `sort_order` | 权限目录展示排序号，数字越小越靠前；默认 0 |

## `aic4j_rbac_init`

| 字段 | 中文说明 |
| --- | --- |
| `id` | 已初始化权限的租户 ID |
| `completed_at` | 初始化完成时间 |

## `aic4j_rbac_role`

| 字段 | 中文说明 |
| --- | --- |
| `id` | 角色主键 ID；自动递增 |
| `tenant_id` | 所属范围 ID；0=平台角色，其他值=对应租户 ID |
| `code` | 角色唯一编码；member-default=默认成员，role_ 前缀=自定义角色 |
| `name` | 角色名称 |
| `description` | 说明和描述；NULL=未设置 |
| `builtin` | 角色是否内置：1=系统内置，0=自定义；默认 0 |
| `enabled` | 启用状态：1=启用，0=停用；默认 1 |
| `created_at` | 创建时间 |

## `aic4j_rbac_role_permission`

| 字段 | 中文说明 |
| --- | --- |
| `id` | 角色权限关联主键 ID；自动递增 |
| `tenant_id` | 所属范围 ID；0=平台，其他值=对应租户 ID |
| `role_id` | 关联的角色 ID |
| `permission_code` | 权限编码，关联权限目录；menu=菜单，platform=平台，tenant=租户，tenants=租户管理，graph=图流程，agents=智能体，models=模型，prompts=提示词，knowledge=知识库，memory=记忆库，access=接入凭据，members=成员，roles=角色，permissions=权限，migration=迁移，docs=文档，read=查看，write=维护，recall=召回，run=执行，admin=管理员操作，grant=授权 |

## `aic4j_rbac_tenant_grant`

| 字段 | 中文说明 |
| --- | --- |
| `id` | 租户权限授权主键 ID；自动递增 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户 |
| `permission_code` | 权限编码，关联权限目录；menu=菜单，platform=平台，tenant=租户，tenants=租户管理，graph=图流程，agents=智能体，models=模型，prompts=提示词，knowledge=知识库，memory=记忆库，access=接入凭据，members=成员，roles=角色，permissions=权限，migration=迁移，docs=文档，read=查看，write=维护，recall=召回，run=执行，admin=管理员操作，grant=授权 |

## `aic4j_rbac_user_role`

| 字段 | 中文说明 |
| --- | --- |
| `id` | 用户角色关联主键 ID；自动递增 |
| `tenant_id` | 所属范围 ID；0=平台，其他值=对应租户 ID |
| `user_id` | 关联的管理账号 ID |
| `role_id` | 关联的角色 ID |

## `aic4j_retrieval_model`

| 字段 | 中文说明 |
| --- | --- |
| `id` | 检索模型配置主键 ID；自动递增 |
| `name` | 检索模型配置名称 |
| `model_type` | 检索模型类型：EMBEDDING=向量化，RERANK=重排序 |
| `provider` | 模型服务商编码：DEMO=本地演示，DEEPSEEK=深度求索，GLM=智谱，BAILIAN=阿里云百炼 |
| `model` | 厂商提供的模型标识或名称 |
| `base_url` | 服务连接地址 |
| `dimension` | 向量维度；NULL=未设置 |
| `key_ciphertext` | 加密保存的模型 API 密钥 |
| `created_at` | 创建时间 |
| `updated_at` | 最后更新时间 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `aic4j_security_audit`

| 字段 | 中文说明 |
| --- | --- |
| `id` | 安全审计记录主键 ID；自动递增 |
| `operator_id` | 执行管理操作的账号 ID |
| `subject_tenant_id` | 操作者所属租户 ID；0=平台 |
| `target_tenant_id` | 管理操作或历史迁移的目标租户 ID |
| `action` | 管理操作：TENANT_CREATE=创建租户，TENANT_ENABLE=启用租户，TENANT_DISABLE=停用租户，TENANT_ADMIN_CREATE=创建租户管理员，TENANT_ADMIN_ENABLE=启用租户管理员，TENANT_ADMIN_DISABLE=停用租户管理员，TENANT_ADMIN_PASSWORD_RESET=重置租户管理员密码，USER_CREATE=创建成员，USER_ENABLE=启用成员，USER_DISABLE=停用成员，USER_PASSWORD_RESET=重置成员密码，ROLE_CREATE=创建角色，ROLE_UPDATE=修改角色，ROLE_DELETE=删除角色，ROLE_GRANTS=角色授权，USER_ROLES=分配角色，TENANT_GRANTS=租户授权，PERMISSION_UPDATE=修改权限目录 |
| `target_id` | 管理操作涉及的目标记录 ID；NULL=未设置 |
| `created_at` | 创建时间 |

## `aic4j_tenant`

| 字段 | 中文说明 |
| --- | --- |
| `id` | 租户主键 ID；自动递增 |
| `code` | 租户登录编码，例如 ailanggraph=默认历史租户 |
| `name` | 租户名称 |
| `enabled` | 启用状态：1=启用，0=停用；默认 1 |
| `created_at` | 创建时间 |

## `aic4j_tool_model`

| 字段 | 中文说明 |
| --- | --- |
| `id` | 工具模型配置主键 ID；自动递增 |
| `name` | 工具模型配置名称 |
| `provider` | 模型服务商编码：DEMO=本地演示，DEEPSEEK=深度求索，GLM=智谱，BAILIAN=阿里云百炼 |
| `capability` | 工具能力：OCR=文档识别，ASR=语音识别，TTS=语音合成 |
| `key_ciphertext` | 加密保存的模型 API 密钥 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `aic4j_user_token`

| 字段 | 中文说明 |
| --- | --- |
| `id` | 第三方用户访问令牌的哈希摘要 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户 |
| `access_key_id` | 关联的第三方接入凭据 ID |
| `access_key_hash` | 签发时的接入凭据哈希，凭据轮换后旧令牌失效 |
| `agent_id` | 关联的智能体 ID |
| `scope_id` | 接入方命名空间 ID |
| `subject_id` | 令牌绑定的内部隔离实体 ID |
| `expires_at` | 过期时间 |
| `created_at` | 创建时间 |
| `revoked` | 用户访问令牌撤销状态：1=已撤销，0=未撤销；默认 0 |

## `aic4j_vector_config`

| 字段 | 中文说明 |
| --- | --- |
| `id` | 当前租户的向量数据库配置 ID |
| `name` | 向量数据库配置名称 |
| `base_url` | 服务连接地址 |
| `token_ciphertext` | 加密保存的向量数据库访问凭据 |
| `created_at` | 创建时间 |
| `updated_at` | 最后更新时间 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |


## aic4j_graph_policy

| 字段 | 中文含义 |
|---|---|
| id | 关联的智能体 ID，沿用智能体主键 |
| tenant_id | 所属租户 ID，由当前授权上下文提供 |
| review_mode | 回答校对策略，EVIDENCE=有知识证据时校对（默认），ALWAYS=始终校对，OFF=不额外调用模型校对 |

## aic4j_tool_operation

| 字段 | 中文含义 |
|---|---|
| operation_id | 动作摘要，绑定主体、轮次、工具配置与最终参数。同一轮重复动作沿用相同 ID |
| tenant_id | 服务端认证的租户 ID，由租户拦截器写入，禁止使用调用方传入值 |
| agent_id | 本次对话使用的智能体 ID |
| scope_hash | 租户、调用方、实体、智能体、会话与轮次的 SHA-256 摘要，不保存原始用户标识 |
| tool_id | 工具挂载编码，skill_run_script 表示经授权的技能脚本 |
| token_hash | 一次性确认凭据的 SHA-256 摘要，防止确认其他动作或复用旧授权 |
| status | WAITING=等待确认，RUNNING=已领取执行权，SUCCESS=成功，UNKNOWN=结果未知须核对，CANCELLED=已取消，EXPIRED=授权已过期 |
| result_cipher | 成功后可重用的加密工具结果，NULL 表示无已确认结果 |
| expires_at | 确认凭据失效的 UTC 时间，过期后不再领取执行权 |
| created_at | 创建待确认动作的 UTC 时间 |
| updated_at | 最后一次状态变更的 UTC 时间 |
