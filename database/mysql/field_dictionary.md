# 数据库字段说明

每个字段的用途、默认值及本项目使用的状态编码含义，以实际服务端实现为准。
带 `NULL` 的字段说明“未设置”；枚举以外的厂商、模型标识或错误码由对应配置及厂商返回决定。
修改字段或状态代码时，应同步更新初始化 SQL、升级补丁和本字典。

## `ai_agent`

智能体配置表，保存模型、提示词、知识库和记忆库绑定。

| 字段 | 中文说明 |
| --- | --- |
| `id` | 智能体主键 ID；自动递增 |
| `name` | 智能体名称 |
| `description` | 说明和描述；NULL=未设置 |
| `provider` | 多模态服务商：DEEPSEEK=深度求索，OPENAI=OpenAI，NEW_API=自建兼容网关，EXTERNAL_GATEWAY=外部能力网关，OLLAMA=本地模型，OPENROUTER=多模型路由，GOOGLE_GEMINI=谷歌双子座，POLLINATIONS=Pollinations 聚合平台，MOONSHOT=月之暗面，SILICONFLOW=硅基流动，VOLCENGINE_ARK=火山方舟，HUNYUAN=腾讯混元，QIANFAN=百度千帆，MINIMAX=稀宇科技，XINGHUO=讯飞星火，ANTHROPIC=Claude 系列，XAI=Grok 系列，GROQ=Groq 推理服务，MISTRAL=法国 Mistral 模型，TOGETHER=Together AI 平台，PERPLEXITY=联网问答平台，COHERE=Cohere 语言模型，FIREWORKS=Fireworks AI 平台 |
| `model` | 厂商提供的模型标识或名称 |
| `prompt_id` | 绑定的提示词模板 ID；NULL=未设置 |
| `knowledge_id` | 关联的知识库 ID；NULL=未设置 |
| `memory_library_id` | 智能体绑定的默认记忆库 ID；NULL=未设置 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `ai_document`

知识文档表，保存文档正文及所属知识库。

| 字段 | 中文说明 |
| --- | --- |
| `id` | 知识文档主键 ID；自动递增 |
| `knowledge_id` | 关联的知识库 ID |
| `name` | 知识文档名称 |
| `content` | 知识文档原始文本内容 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `ai_knowledge`

知识库基础信息表，保存知识库名称和描述。

| 字段 | 中文说明 |
| --- | --- |
| `id` | 知识库主键 ID；自动递增 |
| `name` | 知识库名称 |
| `description` | 说明和描述；NULL=未设置 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `ai_memory_entry`

长期记忆条目表，按记忆库和用户标识保存记忆内容。

| 字段 | 中文说明 |
| --- | --- |
| `id` | 记忆条目主键 ID；自动递增 |
| `library_id` | 关联的记忆库 ID |
| `user_key` | 记忆所属实体标识，第三方调用时为隔离后的内部用户标识 |
| `content` | 长期记忆的文本内容 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `ai_memory_library`

记忆库基础信息表，保存记忆库名称和描述。

| 字段 | 中文说明 |
| --- | --- |
| `id` | 记忆库主键 ID；自动递增 |
| `name` | 记忆库名称 |
| `description` | 说明和描述；NULL=未设置 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `ai_model_config`

对话模型配置表，保存服务商、模型标识和加密后的密钥。

| 字段 | 中文说明 |
| --- | --- |
| `id` | 对话模型配置主键 ID；自动递增 |
| `name` | 对话模型配置名称 |
| `provider` | 检索服务商：BAILIAN=百炼向量与重排序，OPENAI=OpenAI 向量，GLM=智谱向量，NEW_API=自建兼容接口，OLLAMA=本地向量，EXTERNAL_GATEWAY=外部能力网关，SILICONFLOW=硅基流动，MISTRAL=法国 Mistral 模型，TOGETHER=Together AI 平台，FIREWORKS=Fireworks AI 平台，GOOGLE_GEMINI=谷歌双子座，VOLCENGINE_ARK=火山方舟，QIANFAN=百度千帆，OPENROUTER=多模型路由，COHERE=Cohere 重排序 |
| `model` | 厂商提供的模型标识或名称 |
| `key_ciphertext` | 加密保存的模型 API 密钥；空字符串表示待补充或该模型无需密钥 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `ai_prompt`

提示词模板表，保存提示词正文、名称和使用说明。

| 字段 | 中文说明 |
| --- | --- |
| `id` | 提示词模板主键 ID；自动递增 |
| `name` | 提示词模板名称 |
| `content` | 提示词模板正文，可包含约定的变量 |
| `description` | 说明和描述；NULL=未设置 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `aic4j_access_key`

第三方接入凭据表，仅保存令牌哈希和展示前缀。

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

接入凭据与接入方命名空间映射表

| 字段 | 中文说明 |
| --- | --- |
| `id` | 关联的接入凭据 ID |
| `scope_id` | 接入方命名空间 ID |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `aic4j_access_skill_scope`

第三方凭据与技能的授权关系；没有记录时不得使用该技能。

| 字段 | 中文说明 |
| --- | --- |
| `id` | 凭据技能授权主键 ID，自动递增 |
| `tenant_id` | 所属租户 ID |
| `access_key_id` | 授权的第三方接入凭据 ID |
| `skill_id` | 允许该凭据使用的技能 ID |
| `created_at` | 授权创建时间 |

## `aic4j_access_tool_scope`

第三方工具授权白名单，按租户、接入凭据和工具挂载逐项授权。

| 字段 | 中文说明 |
| --- | --- |
| `id` | 第三方工具授权记录主键 ID；自动递增 |
| `tenant_id` | 授权所属租户 ID，由服务端授权上下文提供 |
| `access_key_id` | 具体的第三方接入凭据 ID，独立于实体共享范围 |
| `plugin_id` | 获准使用的智能体工具挂载 ID，移除挂载后授权失效 |
| `created_at` | 第三方获得该工具授权的时间 |

## `aic4j_admin_session`

管理端会话，仅保存会话令牌哈希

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

平台与租户管理账号，保存密码哈希及凭据状态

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

智能体上下文选项表，保存较早对话摘录开关。

| 字段 | 中文说明 |
| --- | --- |
| `id` | 关联的智能体 ID |
| `archive_enabled` | 较早对话摘录开关：1=开启，0=关闭；默认 0 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `aic4j_agent_options`

智能体运行选项表，保存对话轮数和语音能力配置。

| 字段 | 中文说明 |
| --- | --- |
| `id` | 关联的智能体 ID |
| `history_turns` | 短期记忆携带的历史对话轮数；0=仅本轮；默认 6 |
| `voice_mode` | 交互模式：TEXT=纯文本，CASCADE=语音识别、对话、语音合成三段式；默认 TEXT |
| `asr_config_id` | 语音识别（ASR）工具模型配置 ID；NULL=未设置 |
| `tts_config_id` | 语音合成（TTS）工具模型配置 ID；NULL=未设置 |
| `voice_id` | 语音合成音色：stella=海星女声，tide=暗潮男声；默认 stella |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `aic4j_agent_plugin`

智能体自定义工具挂载配置表。

| 字段 | 中文说明 |
| --- | --- |
| `id` | 智能体工具配置主键 ID；自动递增 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |
| `agent_id` | 挂载工具的智能体 ID |
| `tool_id` | 第三方请求使用的工具 ID |
| `name` | 工具名称 |
| `description` | 供模型判断使用时机的工具说明 |
| `protocol` | 工具协议：HTTP_JSON=独立 JSON 接口，MCP_HTTP=独立可流式 HTTP MCP，CATALOG=工具中心审核挂载 |
| `endpoint_url` | 管理员配置的工具服务地址；目录挂载为空字符串，调用时从服务中心读取 |
| `remote_name` | 服务中的原始工具名称；独立 HTTP_JSON 接口为空 |
| `schema_json` | 工具输入 JSON Schema |
| `auth_cipher` | 独立工具 Bearer 凭据密文；NULL=无凭据或由工具中心提供 |
| `enabled` | 是否启用：1=启用，0=停用；默认 1 |
| `created_at` | 创建时间 |
| `updated_at` | 最后更新时间 |

## `aic4j_agent_skill`

智能体技能挂载表，控制技能版本、触发方式和优先级。

| 字段 | 中文说明 |
| --- | --- |
| `id` | 智能体技能挂载主键 ID，自动递增 |
| `tenant_id` | 所属租户 ID |
| `agent_id` | 所属智能体 ID |
| `skill_id` | 挂载的技能 ID |
| `version_id` | 固定使用的已发布技能版本 ID |
| `trigger_mode` | 触发方式：AUTO=自动发现，EXPLICIT=仅显式指定；默认 AUTO |
| `priority` | 匹配优先级，数字越小越优先；默认 100 |
| `enabled` | 挂载是否启用：1=启用，0=停用；默认 1 |
| `created_at` | 挂载创建时间 |
| `updated_at` | 最近修改时间 |

## `aic4j_external_subject`

第三方实体隔离映射表

| 字段 | 中文说明 |
| --- | --- |
| `id` | 内部隔离实体 ID |
| `access_key_id` | 关联的第三方接入凭据 ID |
| `external_id` | 接入方传入的外部实体标识 |
| `created_at` | 创建时间 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `aic4j_graph_policy`

智能体图流程策略，控制回答是否经过模型校对

| 字段 | 中文说明 |
| --- | --- |
| `id` | 关联的智能体 ID，沿用智能体主键 |
| `tenant_id` | 所属租户 ID，由当前授权上下文提供 |
| `review_mode` | 回答校对策略，EVIDENCE=有知识证据时校对（默认），ALWAYS=始终校对，OFF=不额外调用模型校对 |

## `aic4j_kb_chunk`

知识分片表，保存文档版本拆分后的文本及向量索引状态。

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

知识分片元数据表，保存分片对应的结构化来源信息。

| 字段 | 中文说明 |
| --- | --- |
| `id` | 关联的知识分片 ID |
| `metadata_json` | 分片来源、章节等元数据的 JSON 内容 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `aic4j_kb_document`

知识文档元数据表，保存来源、状态和当前发布版本。

| 字段 | 中文说明 |
| --- | --- |
| `id` | 关联的知识文档 ID |
| `document_code` | 文档业务编码；NULL=未设置 |
| `source_type` | 文档来源：FILE=文件，TEXT=文本，URL=网页地址，API=接口；NULL=未设置 |
| `source_uri` | 文档来源地址或资源引用；NULL=未设置 |
| `language` | 文档语言编码，例如 zh-CN=简体中文；NULL=未设置 |
| `status` | 文档状态：DRAFT=草稿，PARSING=解析中，PARSED=已解析，PENDING=待处理，PUBLISHED=已发布，OFFLINE=已下线，FAILED=失败，DELETED=已删除；NULL=未设置 |
| `current_version_id` | 文档当前引用的已发布版本 ID；NULL=未设置 |
| `remark` | 备注说明；NULL=未设置 |
| `tags_json` | 文档检索标签，JSON 数组；NULL=未设置 |
| `created_at` | 创建时间；NULL=未设置 |
| `updated_at` | 最后更新时间；NULL=未设置 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `aic4j_kb_recall`

知识召回记录表，记录查询、命中数、耗时和降级原因。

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

知识文件资源表，保存上传文件的名称、类型和原始内容。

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

知识库检索设置表，保存切片策略、向量模型和重排序模型。

| 字段 | 中文说明 |
| --- | --- |
| `id` | 关联的知识库 ID |
| `knowledge_code` | 知识库业务编码；NULL=未设置 |
| `business_scope` | 使用范围：AGENT=智能体，GLOBAL=全局，PRIVATE=私有；NULL=未设置 |
| `chunk_strategy` | 分片策略：SMART=智能推荐，ENTRY=按条目，SECTION=按章节条款，QUESTION=按问答，TEXT=按段落，AUTO=原有自动，CUSTOM=自定义长度，GENERAL=原有通用，PARAGRAPH=原有段落，QA=原有问答；NULL=未设置 |
| `status` | 知识库状态：ACTIVE=启用，INACTIVE=停用，DELETED=已删除；NULL=未设置 |
| `remark` | 备注说明；NULL=未设置 |
| `vector_instance_id` | 向量数据库连接配置 ID；NULL=未设置 |
| `embedding_model_id` | 向量化（Embedding）模型配置 ID；NULL=未设置 |
| `rerank_model_id` | 重排序（Rerank）模型配置 ID；NULL=未设置 |
| `created_at` | 创建时间；NULL=未设置 |
| `updated_at` | 最后更新时间；NULL=未设置 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `aic4j_kb_task`

知识索引任务表，保存索引进度、状态和重试信息。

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

## `aic4j_kb_unit`

知识文档完整条目表，关联分片并支持按租户和版本回取完整上下文。

| 字段 | 中文说明 |
| --- | --- |
| `id` | 完整知识条目主键 ID；自动递增 |
| `knowledge_id` | 所属知识库 ID |
| `document_id` | 所属文档 ID |
| `version_id` | 所属文档版本 ID；不同版本的条目相互独立 |
| `unit_no` | 完整条目在该文档版本中的顺序，从 1 开始 |
| `title` | 完整条目的标题，例如菜品名称或合同条款标题 |
| `content` | 完整条目正文，按原文顺序保存 |
| `pages_json` | 来源 PDF 物理页码数组的 JSON；空数组表示页码未知 |
| `source_resource_id` | 版本使用的原始文件资源 ID；NULL=未保存关联或旧文档 |
| `created_at` | 条目创建时间 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `aic4j_kb_version`

知识文档版本表，保存分片策略、发布状态和索引状态。

| 字段 | 中文说明 |
| --- | --- |
| `id` | 知识文档版本主键 ID；自动递增 |
| `knowledge_id` | 关联的知识库 ID |
| `document_id` | 关联的知识文档 ID |
| `version_no` | 知识文档版本号 |
| `chunk_strategy` | 分片策略：SMART=智能推荐，ENTRY=按条目，SECTION=按章节条款，QUESTION=按问答，TEXT=按段落，AUTO=原有自动，CUSTOM=自定义长度，GENERAL=原有通用，PARAGRAPH=原有段落，QA=原有问答；NULL=未设置 |
| `chunk_count` | 文档版本的分片数量；NULL=未设置 |
| `publish_status` | 发布状态：DRAFT=草稿，PUBLISHED=已发布，OFFLINE=已下线；NULL=未设置 |
| `vector_status` | 向量索引状态：ABSENT=未索引，PENDING=待索引，INDEXING=索引中，INDEXED=已索引，FAILED=失败，OFFLINE=已下线；NULL=未设置 |
| `action_reason` | 发布或下线操作填写的原因；NULL=未设置 |
| `created_at` | 创建时间；NULL=未设置 |
| `updated_at` | 最后更新时间；NULL=未设置 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `aic4j_memory_audit`

记忆审计表，记录记忆写入、更新、确认和删除操作。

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

待核实记忆变更表，保存操作类型和待匹配目标。

| 字段 | 中文说明 |
| --- | --- |
| `id` | 关联的待处理记忆条目 ID |
| `operation` | 待关联操作：UPDATE=更新，CANCEL=取消，COMPLETE=完成，DEFER=暂缓关联 |
| `target_text` | 待关联变更中模型识别出的目标描述；NULL=未设置 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `aic4j_memory_deferred_context`

待核实记忆上下文表，加密保存用于后续确认的上下文。

| 字段 | 中文说明 |
| --- | --- |
| `id` | 关联的待处理记忆条目 ID |
| `payload_cipher` | 加密保存的待关联事件上下文 |
| `expires_at` | 过期时间 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `aic4j_memory_detail`

记忆详情表，保存条目类型、规则字段和有效期状态。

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

事件记忆表，保存结构化日期、时区和来源信息。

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

开放接口请求幂等表，防止外部记忆写入任务重复提交。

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

记忆变更历史表，保存条目修改前的内容和状态。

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

事件历史详情表，保存事件修改前的起止日期。

| 字段 | 中文说明 |
| --- | --- |
| `id` | 关联的记忆变更历史 ID |
| `previous_start_date` | 变更前的事件开始日期；NULL=未设置 |
| `previous_end_date` | 变更前的事件结束日期（右边界）；NULL=未设置 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `aic4j_memory_library_meta`

记忆库元数据表，保存记忆库的创建和更新时间。

| 字段 | 中文说明 |
| --- | --- |
| `id` | 关联的记忆库 ID |
| `created_at` | 创建时间 |
| `updated_at` | 最后更新时间 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `aic4j_memory_migration`

历史记忆迁移审计和幂等记录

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

智能体记忆库挂载表，保存访问权限和实体标识配置。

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

记忆规则表，保存事实、事件、画像和技能的抽取规则。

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

记忆语义索引配置表，保存向量模型和启用状态。

| 字段 | 中文说明 |
| --- | --- |
| `id` | 关联的记忆库 ID |
| `embedding_model_id` | 向量化（Embedding）模型配置 ID |
| `rerank_model_id` | 重排序（Rerank）模型配置 ID；NULL=未设置 |
| `enabled` | 启用状态：1=启用，0=停用；默认 1 |
| `updated_at` | 最后更新时间 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `aic4j_memory_task`

记忆抽取任务表，保存异步任务状态、重试次数和加密载荷。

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

记忆向量表，保存向量模型标识、向量维度和向量内容。

| 字段 | 中文说明 |
| --- | --- |
| `id` | 关联的记忆条目 ID |
| `model_id` | 生成该记忆向量的向量模型配置 ID |
| `content_hash` | 记忆内容摘要，用于判断向量是否需要更新 |
| `dimension` | 向量维度 |
| `vector_json` | 向量数组，JSON 格式 |
| `updated_at` | 最后更新时间 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `aic4j_model_route`

对话模型接入策略表，保存调用引擎、地址与超时策略。

| 字段 | 中文说明 |
| --- | --- |
| `id` | 对话模型配置 ID，与 ai_model_config.id 一一对应 |
| `tenant_id` | 所属租户 ID，由服务端授权上下文提供 |
| `engine` | 调用引擎：DIRECT=直接调用厂商协议，SPRING_AI=通过 Spring AI 客户端调用 |
| `base_url` | 模型服务根地址，包含版本路径，不包含凭据和查询参数 |
| `enabled` | 路由开关：1=启用，0=停用；默认 1，缺密钥时仍不可调用 |
| `tools_enabled` | 函数调用能力：1=允许模型规划工具，0=仅使用文本规划；默认 1 |
| `timeout_seconds` | 单次模型请求时限，单位秒，默认 90 秒，范围 5 至 180 |
| `updated_at` | 最近一次修改时间，精确到毫秒 |

## `aic4j_permission_catalog`

菜单和接口权限目录，权限编码由服务端注册

| 字段 | 中文说明 |
| --- | --- |
| `code` | 服务端注册的权限编码；menu=菜单，platform=平台，tenant=租户，tenants=租户管理，graph=图流程，agents=智能体，models=模型，prompts=提示词，knowledge=知识库，memory=记忆库，access=接入凭据，members=成员，roles=角色，permissions=权限，migration=迁移，docs=文档，read=查看，write=维护，recall=召回，run=执行，admin=管理员操作，grant=授权 |
| `label` | 权限展示名称 |
| `plane` | 权限所属范围：PLATFORM=平台管理，TENANT=租户工作区 |
| `kind` | 权限类型：MENU=菜单权限，API=接口权限 |
| `group_name` | 权限所属分组名称 |
| `enabled` | 启用状态：1=启用，0=停用；默认 1 |
| `sort_order` | 权限目录展示排序号，数字越小越靠前；默认 0 |

## `aic4j_rag_cell`

RAG 结构化表格单元格，保留原始行列和值

| 字段 | 中文说明 |
| --- | --- |
| `id` | 结构化表格单元格主键，自动递增 |
| `tenant_id` | 所属租户 ID，由服务端认证上下文写入 |
| `table_id` | 所属结构化表格 ID |
| `column_id` | 所属表格列 ID |
| `source_row` | 原始行号，从 1 开始 |
| `source_column` | 原始列号，从 1 开始 |
| `value_type` | 值类型：MISSING=缺失，EMPTY=空值，TEXT=文本，NUMBER=数值，DATETIME=日期，BOOLEAN=布尔，ERROR=错误 |
| `raw_value` | 单元格原始内容；空字符串表示原值为空或不可读取 |
| `display_value` | 按照源文档格式生成的显示值 |
| `number_value` | 可靠数值的十进制文本；NULL=没有可用数值 |
| `date_value` | 可靠的日期时间；NULL=没有可用日期 |
| `formula_text` | 原始公式；空字符串表示单元格不是公式 |
| `reliable` | 值可靠性：0=公式、错误或精度不确定，1=可直接匹配；默认 1 |
| `hidden_row` | 行可见性：0=可见，1=隐藏；默认 0 |

## `aic4j_rag_column`

RAG 结构化表格列，保留原始列号及表头

| 字段 | 中文说明 |
| --- | --- |
| `id` | 结构化表格列主键，自动递增 |
| `tenant_id` | 所属租户 ID，由服务端认证上下文写入 |
| `table_id` | 所属结构化表格 ID |
| `source_column` | 原始列号，从 1 开始 |
| `header_text` | 原始表头文本，空字符串表示表头为空 |
| `reliable` | 精确匹配可靠性：0=存在不确定内容，1=当前值可直接匹配；默认 1 |

## `aic4j_rag_grant`

第三方自动导入资料授权，正文和统计分别授予，未配置时均禁止

| 字段 | 中文说明 |
| --- | --- |
| `id` | 版本授权记录主键，自动递增 |
| `tenant_id` | 所属租户 ID，由服务端可信身份写入 |
| `key_id` | 第三方接入凭据 ID，不使用共享身份空间代替 |
| `version_id` | 授权的文档版本 ID，新版本须重新授权 |
| `allow_text` | 全文召回权限，包含可能敏感的表格原文：0=禁止，1=允许，默认禁止 |
| `allow_stats` | 全表统计权限：0=禁止，1=允许，默认禁止，不包含明细权限 |
| `updated_by` | 最近操作的租户成员账号 ID |
| `updated_at` | 授权最近修改时间，精确至微秒 |

## `aic4j_rag_import_job`

RAG 文件自动导入任务，记录租户、来源及处理状态

| 字段 | 中文说明 |
| --- | --- |
| `id` | 文档导入任务主键，自动递增 |
| `tenant_id` | 所属租户 ID，由服务端认证上下文写入 |
| `knowledge_id` | 目标知识库 ID |
| `resource_id` | 已保存的原始文件资源 ID |
| `version_id` | 生成的草稿版本 ID；NULL=尚未生成 |
| `title` | 导入文件的显示标题 |
| `request_key` | 同租户和知识库范围内的请求幂等键 |
| `status` | 任务状态：QUEUED=等待，PROCESSING=解析中，INDEXING=索引中，READY=可发布，READY_WITH_WARNING=可发布但存在提示，FAILED=失败 |
| `stage` | 处理阶段：PARSE=解析，OCR=图文识别，VERIFY=校验写入，INDEX=索引，DONE=完成 |
| `lease_token` | 当前任务租约标识；默认空字符串表示无租约 |
| `lease_until` | 租约到期时间；NULL=没有租约 |
| `retry_count` | 已发生的恢复次数；默认 0 表示尚未恢复 |
| `warning_text` | 文档质量提示；默认空字符串表示没有已发现的提示 |
| `last_error` | 面向用户的错误摘要；默认空字符串表示无错误 |
| `created_at` | 任务创建时间 |
| `updated_at` | 任务最后更新时间 |

## `aic4j_rag_import_target`

RAG 已有文档版本导入目标，记录发布版本快照以检测并发变化

| 字段 | 中文说明 |
| --- | --- |
| `job_id` | 关联的导入任务 ID，同时作为主键 |
| `tenant_id` | 所属租户 ID，由服务端认证上下文写入 |
| `knowledge_id` | 目标知识库 ID |
| `document_id` | 需要创建新版本的已有文档 ID |
| `expected_version_id` | 任务创建时当前发布版本 ID；NULL=当时没有发布版本 |
| `draft_version_id` | 本次任务生成的草稿版本 ID；NULL=草稿尚未创建 |

## `aic4j_rag_ocr_checkpoint`

自动文档导入的局部 OCR 恢复断点

| 字段 | 中文说明 |
| --- | --- |
| `id` | OCR 断点主键，自动递增 |
| `tenant_id` | 所属租户 ID，从后台任务上下文获取 |
| `job_id` | 自动导入任务 ID，仅在本次任务重试时复用 |
| `image_hash` | 图片内容 SHA-256 十六进制摘要，同一任务内定位相同图像 |
| `engine_version` | 本地识别模型及预处理版本，版本变化后重新识别 |
| `recognized_text` | 已确认完成的图片识别文本，空文本表示没有检测到文字 |
| `created_at` | 断点写入时间，任务提交后删除临时识别数据 |

## `aic4j_rag_table`

RAG 结构化表格，记录文档来源、版本和解析状态

| 字段 | 中文说明 |
| --- | --- |
| `id` | 结构化表格主键，自动递增 |
| `tenant_id` | 所属租户 ID，由服务端认证上下文写入 |
| `knowledge_id` | 所属知识库 ID |
| `document_id` | 所属文档 ID |
| `version_id` | 所属文档版本 ID |
| `sheet_name` | 原始工作表名称或文档表格的来源名称 |
| `sheet_index` | 原始工作表或文档表格序号，从 0 开始 |
| `header_row` | 候选表头的原始行号，从 1 开始 |
| `row_count` | 已读取的数据行数，Excel 跳过全空行；默认 0 表示尚无数据行 |
| `column_count` | 候选表头范围内的列数；默认 0 表示尚无列 |
| `complete` | 解析状态：0=尚未完整读取，1=已完整读取；默认 0 |
| `complex_header` | 结构可靠性：0=未检测到不确定结构，1=包含合并或图片等不确定结构；默认 0 |
| `hidden_sheet` | 工作表可见性：0=可见，1=隐藏；默认 0 |
| `created_at` | 创建时间 |

## `aic4j_rag_window`

第三方表格授权范围，与整版全文和整版统计互斥，更新人及时间见版本授权表

| 字段 | 中文说明 |
| --- | --- |
| `id` | 行列授权主键，自增 |
| `tenant_id` | 可信租户编号，禁止客户端指定 |
| `key_id` | 接入凭据编号，不共享其他凭据的权限 |
| `version_id` | 发布版本编号，发布新版本后须重新设置 |
| `table_id` | 本版本内唯一获准访问的表格编号 |
| `first_row` | 授权起始原始行号，包含本行，不得包含表头 |
| `last_row` | 授权结束原始行号，包含本行，空白行不计入快照 |
| `row_count` | 授权时核对的有效数据行数，读取时必须一致 |
| `column_list` | 允许读取和计算的字段编号，英文逗号分隔，禁止空集合 |
| `allow_rows` | 投影明细权限，0=禁止，1=允许，默认禁止 |
| `allow_stats` | 授权行列内统计，0=禁止，1=允许，默认禁止 |
| `allow_group` | 分组统计，0=禁止，1=允许，默认禁止且必须先开统计 |

## `aic4j_rbac_init`

租户权限初始化记录，防止重启时重复授权

| 字段 | 中文说明 |
| --- | --- |
| `id` | 已初始化权限的租户 ID |
| `completed_at` | 初始化完成时间 |

## `aic4j_rbac_role`

平台或租户自定义角色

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

角色与菜单或接口权限的授权关系

| 字段 | 中文说明 |
| --- | --- |
| `id` | 角色权限关联主键 ID；自动递增 |
| `tenant_id` | 所属范围 ID；0=平台，其他值=对应租户 ID |
| `role_id` | 关联的角色 ID |
| `permission_code` | 权限编码，关联权限目录；menu=菜单，platform=平台，tenant=租户，tenants=租户管理，graph=图流程，agents=智能体，models=模型，prompts=提示词，knowledge=知识库，memory=记忆库，access=接入凭据，members=成员，roles=角色，permissions=权限，migration=迁移，docs=文档，read=查看，write=维护，recall=召回，run=执行，admin=管理员操作，grant=授权 |

## `aic4j_rbac_tenant_grant`

平台授予租户的菜单和接口权限上限

| 字段 | 中文说明 |
| --- | --- |
| `id` | 租户权限授权主键 ID；自动递增 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户 |
| `permission_code` | 权限编码，关联权限目录；menu=菜单，platform=平台，tenant=租户，tenants=租户管理，graph=图流程，agents=智能体，models=模型，prompts=提示词，knowledge=知识库，memory=记忆库，access=接入凭据，members=成员，roles=角色，permissions=权限，migration=迁移，docs=文档，read=查看，write=维护，recall=召回，run=执行，admin=管理员操作，grant=授权 |

## `aic4j_rbac_user_role`

管理账号与角色的租户内关联

| 字段 | 中文说明 |
| --- | --- |
| `id` | 用户角色关联主键 ID；自动递增 |
| `tenant_id` | 所属范围 ID；0=平台，其他值=对应租户 ID |
| `user_id` | 关联的管理账号 ID |
| `role_id` | 关联的角色 ID |

## `aic4j_retrieval_model`

检索模型配置表，保存向量化与重排序模型连接配置。

| 字段 | 中文说明 |
| --- | --- |
| `id` | 检索模型配置主键 ID；自动递增 |
| `name` | 检索模型配置名称 |
| `model_type` | 检索模型类型：EMBEDDING=向量化，RERANK=重排序 |
| `provider` | 模型服务商编码：DEMO=本地演示，DEEPSEEK=深度求索，GLM=智谱，BAILIAN=阿里云百炼 |
| `model` | 厂商提供的模型标识或名称 |
| `base_url` | 服务连接地址 |
| `dimension` | 向量维度；NULL=未设置 |
| `key_ciphertext` | 加密保存的模型 API 密钥；空字符串表示待补充或该模型无需密钥 |
| `created_at` | 创建时间 |
| `updated_at` | 最后更新时间 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `aic4j_security_audit`

租户与账号管理操作审计

| 字段 | 中文说明 |
| --- | --- |
| `id` | 安全审计记录主键 ID；自动递增 |
| `operator_id` | 执行管理操作的账号 ID |
| `subject_tenant_id` | 操作者所属租户 ID；0=平台 |
| `target_tenant_id` | 管理操作或历史迁移的目标租户 ID |
| `action` | 管理操作：TENANT_CREATE=创建租户，TENANT_ENABLE=启用租户，TENANT_DISABLE=停用租户，TENANT_ADMIN_CREATE=创建租户管理员，TENANT_ADMIN_ENABLE=启用租户管理员，TENANT_ADMIN_DISABLE=停用租户管理员，TENANT_ADMIN_PASSWORD_RESET=重置租户管理员密码，USER_CREATE=创建成员，USER_ENABLE=启用成员，USER_DISABLE=停用成员，USER_PASSWORD_RESET=重置成员密码，ROLE_CREATE=创建角色，ROLE_UPDATE=修改角色，ROLE_DELETE=删除角色，ROLE_GRANTS=角色授权，USER_ROLES=分配角色，TENANT_GRANTS=租户授权，PERMISSION_UPDATE=修改权限目录，TOOL_SERVER_CREATE=创建工具服务，TOOL_SERVER_UPDATE=修改工具服务，TOOL_SERVER_DELETE=删除工具服务，TOOL_PROBE_OK=发现成功，TOOL_PROBE_FAILED=发现失败，TOOL_SELECTION=审核工具开关，TOOL_BIND=挂载目录工具，TOOL_UNBIND=移除挂载，TOOL_CREATE=创建独立工具，TOOL_UPDATE=更新独立工具，TOOL_GRANT=调整凭据工具授权 |
| `target_id` | 管理操作涉及的目标记录 ID；NULL=未设置 |
| `created_at` | 创建时间 |

## `aic4j_skill`

技能库基础信息表，按租户保存可复用技能。

| 字段 | 中文说明 |
| --- | --- |
| `id` | 技能主键 ID，自动递增 |
| `tenant_id` | 所属租户 ID，运行时由服务端身份确定 |
| `code` | 技能唯一编码，使用小写字母、数字和连字符 |
| `name` | 技能显示名称 |
| `description` | 技能用途及适用场景描述 |
| `category` | 技能分类；空字符串表示未分类 |
| `enabled` | 技能是否启用：1=启用，0=停用；默认 1 |
| `created_at` | 创建时间 |
| `updated_at` | 最近修改时间 |

## `aic4j_skill_asset`

技能包资源表，保存参考资料、模板和脚本文件。

| 字段 | 中文说明 |
| --- | --- |
| `id` | 技能资源主键 ID，自动递增 |
| `tenant_id` | 所属租户 ID |
| `version_id` | 所属技能版本 ID |
| `file_path` | 技能包内相对路径，仅允许 references、assets 或 scripts 目录 |
| `file_content` | 技能资源文件内容 |
| `file_size` | 文件大小，单位为字节 |

## `aic4j_skill_evaluation`

技能测试评估记录表，保存用例、版本、结果和耗时。

| 字段 | 中文说明 |
| --- | --- |
| `id` | 技能评估记录主键 ID，自动递增 |
| `tenant_id` | 所属租户 ID |
| `skill_id` | 被评估技能 ID |
| `version_id` | 本次使用的技能版本 ID |
| `case_id` | 测试用例 ID |
| `agent_id` | 运行测试的智能体 ID |
| `status` | 评估状态：RUNNING=运行中，PASS=通过，FAIL=未通过，MANUAL=待人工评估，ERROR=执行出错 |
| `elapsed_ms` | 执行耗时，单位毫秒；NULL=尚未结束 |
| `input_tokens` | 模型输入 Token 数；NULL=模型未提供或尚未统计 |
| `output_tokens` | 模型输出 Token 数；NULL=模型未提供或尚未统计 |
| `created_at` | 评估开始时间 |
| `completed_at` | 评估结束时间；NULL=尚未结束 |

## `aic4j_skill_permission_init`

技能权限迁移标记，防止重启时恢复被撤销的授权。

| 字段 | 中文说明 |
| --- | --- |
| `id` | 完成技能权限初始化的租户 ID |
| `completed_at` | 技能权限初始化完成时间 |

## `aic4j_skill_review`

技能版本审核记录表，保存提交、通过和驳回的操作轨迹。

| 字段 | 中文说明 |
| --- | --- |
| `id` | 技能审核记录主键 ID，自动递增 |
| `tenant_id` | 所属租户 ID |
| `skill_id` | 所属技能 ID |
| `version_id` | 审核的技能版本 ID |
| `operator_id` | 审核操作人 ID；0=系统测试 |
| `action` | 审核动作：SUBMIT=提交审核，APPROVE=审核通过，REJECT=驳回 |
| `note` | 审核说明；空字符串表示未填写 |
| `created_at` | 审核操作时间 |

## `aic4j_skill_run`

技能运行审计表，记录命中版本、授权主体摘要和运行结果。

| 字段 | 中文说明 |
| --- | --- |
| `id` | 技能运行记录主键 ID，自动递增 |
| `tenant_id` | 所属租户 ID |
| `agent_id` | 执行技能的智能体 ID |
| `skill_id` | 执行的技能 ID |
| `version_id` | 本次固定执行的技能版本 ID |
| `access_key_id` | 第三方接入凭据 ID；NULL=管理端调用 |
| `subject_hash` | 用户实体标识摘要，不保存明文用户标识 |
| `trigger_source` | 触发来源：EXPLICIT=显式指定，RULE=规则匹配，MODEL=模型选择 |
| `status` | 运行状态：RUNNING=执行中，SUCCESS=成功，FAILED=失败；默认 RUNNING |
| `detail_json` | 脱敏的技能选择和步骤信息，JSON 格式 |
| `created_at` | 运行开始时间 |
| `completed_at` | 运行结束时间；NULL=尚未结束 |

## `aic4j_skill_test_case`

技能测试用例表，供调试和回归评估使用。

| 字段 | 中文说明 |
| --- | --- |
| `id` | 技能测试用例主键 ID，自动递增 |
| `tenant_id` | 所属租户 ID |
| `skill_id` | 所属技能 ID |
| `name` | 测试用例名称 |
| `input_text` | 测试输入内容 |
| `expected_text` | 人工配置的预期结果或检查说明 |
| `created_at` | 测试用例创建时间 |
| `updated_at` | 测试用例最近修改时间 |

## `aic4j_skill_version`

技能版本表，保存操作说明、触发条件、资源策略和工具授权。

| 字段 | 中文说明 |
| --- | --- |
| `id` | 技能版本主键 ID，自动递增 |
| `tenant_id` | 所属租户 ID |
| `skill_id` | 所属技能 ID |
| `version_no` | 版本号，例如 1.0.0 |
| `status` | 版本状态：DRAFT=草稿，PENDING=待审核，PUBLISHED=已发布，OFFLINE=已下线；默认 DRAFT |
| `markdown` | 技能说明正文，采用 SKILL.md 格式 |
| `triggers_json` | 自动触发词 JSON 数组；空数组表示不按关键词触发 |
| `tool_ids_json` | 允许技能调用的智能体工具编码 JSON 数组；空数组表示不使用工具 |
| `scripts_enabled` | 是否允许隔离执行技能脚本：1=允许，0=不允许；默认 0 |
| `knowledge_mode` | 知识策略：INHERIT=继承图流程，REQUIRE=必须检索，OFF=不检索；默认 INHERIT |
| `memory_mode` | 记忆策略：INHERIT=继承图流程，REQUIRE=必须检索，OFF=不检索；默认 INHERIT |
| `input_schema_json` | 输入参数 JSON Schema；空对象表示未配置 |
| `output_schema_json` | 输出参数 JSON Schema；空对象表示未配置 |
| `created_at` | 版本创建时间 |
| `published_at` | 发布时间；NULL=尚未发布 |

## `aic4j_tenant`

租户主数据，停用时保留原有数据

| 字段 | 中文说明 |
| --- | --- |
| `id` | 租户主键 ID；自动递增 |
| `code` | 租户登录编码，例如 ailanggraph=默认历史租户 |
| `name` | 租户名称 |
| `enabled` | 启用状态：1=启用，0=停用；默认 1 |
| `created_at` | 创建时间 |

## `aic4j_tool_binding`

智能体与工具中心的挂载关系，凭据只保存在服务端配置中。

| 字段 | 中文说明 |
| --- | --- |
| `id` | 对应智能体工具挂载 ID，即 aic4j_agent_plugin.id |
| `tenant_id` | 挂载所属租户 ID，由服务端授权上下文提供 |
| `server_id` | 当前租户的工具服务 ID |
| `signature` | 挂载时的服务、协议、地址、认证配置、工具名称、说明和输入约束摘要，发生变化须重新挂载 |

## `aic4j_tool_model`

工具模型配置表，保存文档解析和语音模型密文配置。

| 字段 | 中文说明 |
| --- | --- |
| `id` | 工具模型配置主键 ID；自动递增 |
| `name` | 工具模型配置名称 |
| `provider` | 模型服务商编码：DEEPSEEK=深度求索，GLM=智谱，BAILIAN=阿里云百炼，OPENAI=OpenAI，NEW_API=自建兼容网关，EXTERNAL_GATEWAY=外部能力网关，OLLAMA=本地模型，OPENROUTER=多模型路由，GOOGLE_GEMINI=谷歌双子座，POLLINATIONS=Pollinations 聚合平台，MOONSHOT=月之暗面，SILICONFLOW=硅基流动，VOLCENGINE_ARK=火山方舟，HUNYUAN=腾讯混元，QIANFAN=百度千帆，MINIMAX=稀宇科技，XINGHUO=讯飞星火，ANTHROPIC=Claude 系列，XAI=Grok 系列，GROQ=Groq 推理服务，MISTRAL=法国 Mistral 模型，TOGETHER=Together AI 平台，PERPLEXITY=联网问答平台，COHERE=Cohere 语言模型，FIREWORKS=Fireworks AI 平台 |
| `capability` | 工具能力：OCR=文档识别，ASR=语音识别，TTS=语音合成 |
| `key_ciphertext` | 加密保存的模型 API 密钥；空字符串表示待补充或该模型无需密钥 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |

## `aic4j_tool_operation`

智能体外部工具及技能脚本执行账本，跨检查点恢复时防止重复执行

| 字段 | 中文说明 |
| --- | --- |
| `operation_id` | 动作摘要，绑定主体、轮次、工具配置与最终参数。同一轮重复动作沿用相同 ID |
| `tenant_id` | 服务端认证的租户 ID，由租户拦截器写入，禁止使用调用方传入值 |
| `agent_id` | 本次对话使用的智能体 ID |
| `scope_hash` | 租户、调用方、实体、智能体、会话与轮次的 SHA-256 摘要，不保存原始用户标识 |
| `tool_id` | 工具挂载编码，skill_run_script 表示经授权的技能脚本 |
| `token_hash` | 一次性确认凭据的 SHA-256 摘要，防止确认其他动作或复用旧授权 |
| `status` | WAITING=等待确认，RUNNING=已领取执行权，SUCCESS=成功，UNKNOWN=结果未知须核对，CANCELLED=已取消，EXPIRED=授权已过期 |
| `result_cipher` | 成功后可重用的加密工具结果，NULL 表示无已确认结果 |
| `expires_at` | 确认凭据失效的 UTC 时间，过期后不再领取执行权 |
| `created_at` | 创建待确认动作的 UTC 时间 |
| `updated_at` | 最后一次状态变更的 UTC 时间 |

## `aic4j_tool_permission_init`

工具中心权限迁移标记，确保租户主动撤销的授权不会在重启后恢复。

| 字段 | 中文说明 |
| --- | --- |
| `id` | 已完成工具中心权限初始化的租户 ID |
| `completed_at` | 首次初始化工具中心权限上限的时间，后续重启不再自动追加权限 |

## `aic4j_tool_server`

租户工具中心，集中管理 MCP 服务、HTTP 接口、内置工具和已审核的工具目录。

| 字段 | 中文说明 |
| --- | --- |
| `id` | 工具服务主键 ID；自动递增 |
| `tenant_id` | 所属租户 ID，由服务端授权上下文提供 |
| `name` | 租户内唯一的工具服务名称 |
| `description` | 工具服务说明；空字符串表示未填写 |
| `protocol` | 连接协议：MCP_HTTP=可流式 HTTP，MCP_SSE=传统服务器推送事件，MCP_WS=双向 WebSocket，HTTP_JSON=普通 JSON 接口，LOCAL=平台内置工具 |
| `endpoint_url` | 服务端固定的调用地址，不含密钥；内置工具使用空字符串 |
| `auth_type` | 认证方式：NONE=无凭据，BEARER=持有者令牌，API_KEY=指定请求头携带密钥 |
| `auth_header` | API_KEY 认证使用的请求头名称，其他方式为空字符串 |
| `auth_cipher` | 加密保存的服务凭据，NULL=未配置 |
| `tools_json` | 工具目录，含远端名称、说明、输入参数约束和开关；空数组表示未发现工具 |
| `enabled` | 服务开关：1=启用，0=停用；默认 1；实际调用还需通过校验并开启具体工具 |
| `verify_status` | 校验状态：UNTESTED=尚未测试，PASSED=已验证，FAILED=验证失败，MANUAL=手工登记的接口 |
| `verified_at` | 上一次连通性检测时间；NULL=从未测试 |
| `revision` | 并发修改版本号，默认 1 表示首次保存；更新时递增，拒绝过期写入 |
| `created_at` | 创建时间，精确到毫秒 |
| `updated_at` | 最后修改时间，精确到毫秒 |

## `aic4j_user_token`

第三方用户短期访问令牌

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

向量数据库连接配置表，保存连接地址和加密后的访问凭据。

| 字段 | 中文说明 |
| --- | --- |
| `id` | 当前租户的向量数据库配置 ID |
| `name` | 向量数据库配置名称 |
| `base_url` | 服务连接地址 |
| `token_ciphertext` | 加密保存的向量数据库访问凭据 |
| `created_at` | 创建时间 |
| `updated_at` | 最后更新时间 |
| `tenant_id` | 所属租户 ID；1=aiLanggraph 历史租户；默认 1 |
