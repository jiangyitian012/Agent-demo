# AI Center LangGraph4j

这是独立的 AI 服务端与控制台。后端使用 Spring Boot、MyBatis-Plus、LangGraph4j 和基于 Redisson 的 RedisSaver。可按模型配置选择直连或 Spring AI。代码包名为 `com.aic4j`，业务数据保存在独立的 `ai-lg4j` 数据库中。前后端不依赖原 AI 中台服务。

控制台的“使用文档 → 平台架构”保留原有七种对话流程，第二组增加十三种接入、检索与写入优化对照。“模型与工具”可查看模型、MCP、第三方授权和测试结果。部署及回归范围见 [接入改造与回归验收](docs/接入改造与回归验收.md)。

## 开发与审阅

- [开发规范与三份 PDF 原件](docs/standards/README.md)
- [中台代码重构审计报告](docs/audit/prod-refactor.md)

## 目录

- `backend`：后端代码和 Maven 配置。
- `database/mysql`：MySQL 建表、现有表注释升级及 Mapper XML。
- `database/milvus`：Milvus 向量集合与索引实现说明。
- `frontend`：Vue 控制台；顶部“使用文档”包含架构图和第三方接入说明。
- `docs/langgraph4j-guide.md`：图的结构、节点职责与调试路径。
- `docs/architecture-and-internals.md`：完整架构图、各技术实现、知识检索与长期记忆原理。
- `docs/skill-library.md`：技能库架构、版本管理、第三方授权、图流程和沙箱配置。
- `frontend/src/docs/function-reference.md`：当前实现的逐项功能详解；“使用文档 → 功能详解”直接展示同一份内容，包含概念、解决的问题、工作过程和注意事项。
- `scripts`：启动脚本与基础验证脚本。

## 本地启动

仓库不包含本机配置文件 `backend/src/main/resources/application.yml` 和运行时密钥 `backend/data/master.key`。首次克隆后，将 `application-example.yml` 复制为 `application.yml`，并通过环境变量设置 `DB_PASSWORD`；模型密钥可在控制台中配置。不要提交本机配置文件、主密钥或构建产物。

打包时排除开发机的 `application.yml`。JAR 默认读取公开的环境变量模板和外置的 Spring 配置。生产环境请注入数据库口令、Redis 连接与持久化主密钥路径，按需使用 `SPRING_CONFIG_ADDITIONAL_LOCATION`。开发机使用 `scripts/start.ps1` 时会额外加载本地配置。更换配置无需把口令打回包内。

准备 JDK 17、Maven、Node.js 20.19 以上或 22.12 以上，以及 MySQL、Redis 和 Milvus。默认 MySQL 地址为 `127.0.0.1:3307`，Redis 地址为 `127.0.0.1:6380`；向量数据库在控制台模型配置页面维护。

首次使用时创建独立数据库，以下语句不会删除现有库：

```sql
CREATE DATABASE IF NOT EXISTS `ai-lg4j` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
```

本地开发默认补建表、初始化权限并载入示例，历史资源归入 `aiLanggraph`。**生产部署请先在备份副本上执行独立升级**，使用数据库升级账号运行 `java -jar <jar> --migrate`。升级成功后换用业务账号，执行 `java -jar <jar> --spring.profiles.active=prod`。两条命令不能合并，详见[数据库演练说明](database/mysql/README.md)。

本地开发可使用以下命令。

```powershell
Set-Location .\backend
mvn spring-boot:run
```

另开终端启动前端：

```powershell
Set-Location .\frontend
npm ci
npm run dev
```

控制台默认为 http://127.0.0.1:18112 ，后端默认为 http://127.0.0.1:28092 ，均默认只监听本机。Windows 用户也可从项目根目录运行 `.\scripts\start.ps1`。环境变量包括 `DB_HOST`、`DB_PORT`、`DB_USER`、`DB_PASSWORD`、`REDIS_HOST`、`REDIS_PORT`、`REDIS_PASSWORD`、`REDIS_DATABASE` 和 `SERVER_PORT`；单独启动前端时，可用 `VITE_API_TARGET` 指定后端地址。

首次启动且没有管理账号时，系统生成随机平台管理员初始密码，账号为 `admin`，凭据文件位于 `backend/data/initial-admin.txt`，文件访问权限会收紧。平台账号登录时租户编码留空；首次登录必须修改密码。密码修改成功后原会话失效，初始凭据文件可安全删除。也可在首次启动前通过 `AIC4J_BOOTSTRAP_PASSWORD` 提供至少 12 字符的初始密码，此时不生成凭据文件。不要将密码、密钥文件或本地配置提交到版本控制。

平台、租户管理员和租户成员分别登录。平台管理员只维护租户、租户管理员、权限目录和授权上限，不能进入租户的模型、智能体、知识库、记忆库和调试页面。现有内容属于名称为 `aiLanggraph`、编码为 `ailanggraph` 的租户；若该租户尚无管理员，平台管理员可在“租户管理 → 管理员”中创建，租户管理员首次登录需修改密码。租户管理员可管理本租户普通成员、创建角色并分配菜单与接口权限；新建成员需显式分配角色。

菜单权限只控制页面入口，服务端对每次请求分别校验接口权限，实际权限为平台权限目录、租户授权上限与用户角色授权的交集，授权变更对已有会话立即生效。角色不能授予本人没有的权限；图执行和检查点可能包含知识与记忆，调试还需要智能体、知识库及记忆库查看权限。没有记忆写入权限的控制台成员对话时不会创建长期记忆抽取任务。同租户内获得知识或记忆查看权限的成员可访问该租户相应资源，这不是逐个终端用户的数据授权。

## 模型、知识与记忆

“模型配置”提供 25 个对话服务入口，包含 DeepSeek、智谱 GLM、百炼、OpenAI、Ollama 和自建兼容端点。支持先保存待补密钥的配置。有凭据且启用后可测试连接，厂商许可和实际能力以调用结果为准。24 个兼容入口可选择直连或 Spring AI，另有一个直连的专用能力网关。两种调用方式共用 LangGraph4j 的规划、权限、记忆、技能和断点恢复。除本地演示外，请先给租户配置模型，再绑定到智能体。

检索提供 14 个向量入口与 4 个重排入口。百炼检索通过 DashScope Java SDK 调用。知识库详情的问答需要账号具备模型查看和知识召回权限，明确选择接收知识片段的模型。默认建议 1024 维、召回 20 条候选、重排序保留 5 条。知识库可选择模型和本地 Milvus 实例，上传文档后预览分片、创建版本并发布；索引任务、召回记录、问答和对比结果可在知识库详情中查看。支持 TXT、Markdown、DOC、DOCX、PDF、XLS、XLSX 文本解析。

“文档与语音模型”可分别配置和测试 DeepSeek OCR、ASR 和 TTS，可选择复制同租户已启用的官方 DeepSeek 对话密钥。复制后独立保存，密钥轮换时也要更新对应配置。知识上传可选择本地解析或 OCR；自动分片保留可识别的章节、问答、表格和列表。智能体可设置携带 0–30 轮短期对话，以及纯文本或三段式语音管线。语音调试使用浏览器授权的麦克风录制 WAV，依次执行 ASR、对话和 TTS，并由当前扬声器播放；识别为整段处理。

知识上传及重新分片可选智能推荐、按条目、章节条款、问答、段落或自定义长度。预览只读展示实际检索分片，支持分页查看全部结果，无需逐条确认即可创建草稿。检索命中子片后按租户、知识库、文档和版本回取关联条目；模型上下文不足时会提示并保留可查看的来源。已有版本不自动改写；新增条目表的可重复执行补丁为 `database/mysql/upgrade_knowledge_units.sql`，启用自动建表时初始化脚本也会补建。

记忆库支持事实与事件、用户画像和技能规则，支持画像字段、有效期、确认、变更历史、抽取任务和按实体清除。智能体可挂载记忆库并选择只读或读写规则。读写挂载在会话完成后创建抽取任务；模型只分析用户本轮原话，服务端对结果进行原文与敏感信息校验，不将助手的推测直接保存为记忆。事件明确改期、取消或完成时，会核验唯一目标并保存变更历史；目标不明确时保留为待关联。记忆库可选启用语义索引，索引保存在本项目 MySQL，语义召回仍按库和实体隔离。

模型密钥及向量数据库凭据使用 AES-GCM 加密保存在独立数据库中，接口不会返回密文或明文。主密钥默认位于后端目录 `data/master.key`，备份数据库时必须一并安全备份；删除或替换该文件会使已有密钥无法解密。可通过 `AIC4J_MASTER_KEY_FILE` 指定路径。请勿将密钥放进源码或版本控制。

## 图流程和操作确认

普通对话、语音转写后的提问和单步调试使用同一张条件图。详见[图流程与断点](docs/langgraph4j-guide.md)和[技能确认协议](docs/skill-library.md)。新增表脚本为 `database/mysql/upgrade_graph_policy.sql` 和 `database/mysql/upgrade_tool_operation.sql`，已同步到初始化脚本。已有智能体默认在命中知识时校对。

## 第三方接入

打开控制台顶部“使用文档”，在“第三方接入”中创建绑定智能体的凭据。凭据只展示一次，服务端保存 SHA-256 哈希。

### 百炼 Agent 2.0 兼容调用

可信第三方服务端可以按 [百炼新版智能体应用 API](https://help.aliyun.com/zh/model-studio/new-agent-application-api-reference) 的格式调用本平台。`APP_ID` 使用凭据绑定的智能体数字 ID；API Key 是本平台生成的接入凭据，不是百炼模型密钥。

```http
POST /api/v1/apps/9/completion
Authorization: Bearer <本平台接入凭据>
Content-Type: application/json

{
  "input": {
    "prompt": "我之前喜欢什么讲解方式？",
    "biz_params": {
      "user_defined_params": {
        "builtin_tools_agentstudio_memory": {
          "memory_stores": [{"memory_store_id": "7", "entity_id": "user-001"}]
        }
      }
    }
  },
  "parameters": {"incremental_output": true}
}
```

响应返回 `output.text`、`output.session_id`、`output.finish_reason`、`output.thoughts`、`output.doc_references`、`usage.models` 和 `request_id`。后续对话把返回的 session ID 填入 `input.session_id`，并保持相同的各库实体；连续一小时无请求后会话失效。每个库可在智能体挂载中设置默认实体，请求中指定的实体优先；某库既无请求实体又无默认实体时不访问该库。默认实体会被省略该库实体的请求共享，多用户系统应显式传入用户所属的实体 ID。

添加 `X-DashScope-SSE: enable` 使用真实模型 SSE，`incremental_output=true` 时按顺序拼接文本片段，`false` 时每条事件返回当前累计文本。DeepSeek 和支持思考开关的百炼模型可传 `enable_thinking`；传 `has_thoughts=true` 才返回模型提供的真实思考内容。`usage.models` 只累计模型实际返回的对话模型用量，不包括向量与重排序用量。知识回答会先生成草稿，再流式输出经过模型校对的结果。

接入凭据只能证明第三方服务端身份，不能证明请求中的 `entity_id` 属于当前最终用户。第三方必须先在自己的服务端完成登录和实体归属校验，并防止客户端自行替换实体；不要将接入凭据交给浏览器。实体 ID 由接入方提供，或在记忆库挂载中设置默认值；平台不会自动为最终用户下发实体 ID。平台还保留下面的用户令牌方式，令牌调用本兼容接口时，各库实体必须与令牌中的用户一致。

#### 文件、图片、标签与工具参数

```json
{
  "input": {
    "prompt": "结合文件和图片查询资料",
    "file_list": ["https://example.com/guide.pdf"],
    "image_list": ["https://example.com/chart.png"],
    "biz_params": {
      "user_defined_params": {
        "builtin_tools_search_knowledgebases": {
          "kb_search_configs": [{"id": "8", "search_filters": [{"tags": ["技术", "产品"]}]}]
        },
        "article_search": {"article_index": 2}
      }
    }
  }
}
```

`file_list` 接收最多 5 个文件 URL，单文件 32MB；Tika 解析会话文本上限 50 万字，长文件按问题选取部分摘录，全文总结可能不完整。`image_list` 接收 URL 或 PNG/JPEG/WebP/GIF 的 Base64 Data URL，最多 10 张、单张 8MB，会话内编码总量最多 12MB；需使用支持视觉的模型。附件加密保存在 Redis 的授权会话中，随一小时会话过期，不写入图检查点。音视频文件预解析尚未接入。

知识库文档可在“编辑”中维护标签。请求中的标签同组为或、跨组为且；在向量和文本召回前过滤文档的已发布版本。标签用于检索，不是访问控制。未知知识库、非标签条件或未挂载的工具会明确报错。

在智能体配置中挂载 `HTTP_JSON` 或 `MCP_HTTP` 工具，并填写工具 ID、服务地址、说明和输入 JSON Schema。模型提出调用后，平台合并请求参数并校验 Schema，待用户确认目标与参数后才发送到固定地址；每次请求最多执行 8 次工具调用。插件 Bearer 凭据加密存储，不回显。旧版独立挂载仍可使用。

工具中心可登记 MCP Streamable HTTP、传统 SSE、WebSocket 扩展、固定 HTTP JSON 或内置时间工具。服务发现只读取目录，审核工具后再挂载到智能体。“使用文档 → 第三方接入”按接入凭据分别勾选允许的挂载，默认不授权。共享记忆空间不共享工具。收到 `NEEDS_CONFIRMATION` 请展示目标与参数，操作人在原会话逐项确认。`approvalAllowed=false` 表示只能取消，前端应清除旧参数。

附件和工具下载默认拒绝本机、私网及保留地址，并固定 DNS、逐次检查文件重定向；确需访问可信内网时，管理员可分别设置 `APP_ATTACHMENTS_TRUSTED_PRIVATE_HOSTS`、`AIC4J_TOOL_PRIVATE_HOSTS`，值为逗号分隔的 `主机:端口`。这些选项属于平台网络授权，不能由第三方请求指定。具体模型的视觉和思考模式支持情况以服务商为准。

### 用户令牌与记忆、语音接口

第三方服务端先验证自己的登录用户，再调用以下接口签发短期用户令牌。接入凭据只保存在服务端。

```http
POST /api/open/v1/user-tokens
Authorization: Bearer <接入凭据>
Content-Type: application/json

{"agentId": 1, "userId": "external-user-001", "expiresInSeconds": 900}
```

将响应中的 `accessToken` 用于对话、记忆和语音接口：

```http
POST /api/open/v1/chat
Authorization: Bearer <用户令牌>
Content-Type: application/json

{
  "agentId": 1,
  "userId": "external-user-001",
  "sessionId": "conversation-001",
  "message": "你好"
}
```

令牌绑定用户和智能体，`sessionId` 用于区分该用户的 Redis 会话；同一实体可跨会话共享长期记忆。`userId`、`userKey`、`memoryEntities` 与记忆接口的 `entityId` 如填写必须与令牌用户一致，自定义挂载字段也绑定同一用户。令牌默认 900 秒、最长 3600 秒，接入凭据停用或轮换会使其失效。平台信任接入方对用户的认证，不能替代接入方的登录校验。旧版直接使用接入凭据调用业务接口需迁移到短期用户令牌。

原工作区未绑定第三方命名空间的历史记忆保留在 `aiLanggraph`。获授权的平台管理人员可在“历史记忆归属”逐项选择目标租户、已挂载的记忆库、规则、接入凭据和实体 ID，预览后确认复制；源记录保留，重复提交不会重复复制。目标有冲突或源内容在预览后变化时会拒绝迁移。

对外部署需要 HTTPS 网关、限流、审计以及数据库、Redis、Milvus 的访问控制。检索模型和向量服务地址由平台主机白名单约束，可分别设置 `AIC4J_RETRIEVAL_HOSTS` 和 `AIC4J_VECTOR_HOSTS`（逗号分隔的 `主机:端口`），修改后重启服务；不要将管理接口直接暴露在不可信网络。

第三方可在 `/api/open/v1/agents/{agentId}/memory-libraries/{libraryId}` 下搜索和管理授权记忆、提交异步抽取与查询任务；新增和抽取要求 `Idempotency-Key`。语音接口为 `/api/open/v1/agents/{agentId}/voice/asr` 和 `/tts`，同样使用短期用户令牌。详细字段见 [架构与技术实现](docs/architecture-and-internals.md)。

## 已知边界

- 文件上限为 32 MB；解析预览使用本进程有限队列和短期内存，重启后需要重新预览，大文档的 OCR 可能需要较长时间。
- 向量索引任务在当前单实例进程中执行，失败后在“处理任务”中手动重试；尚无分布式任务租约和跨库事务。
- 记忆抽取通过模型生成 JSON，事件关联需要唯一证据；歧义会保留待关联并可手动处理，复杂指代与原 AI 中台的完整生产机制仍有差异。
- 控制台 RedisSaver 检查点默认不会自动过期，可能包含对话内容；可在调试页清除当前会话。百炼兼容调用使用独立检查点，一小时会话到期后稍后自动过期。记忆写入和历史迁移共用 Redisson 实体锁，并在事务结束后释放。多实例需要相同的主库、主密钥、Redis 数据库和限流命名空间。预览等部分状态仍在进程内，完整高可用需要额外部署与演练。
- 模型输出和文本召回结果不构成事实保证；检索效果受切片、问题表达和模型配置共同影响。

## 验证

完整隔离回归及依赖见 [回归验收](docs/接入改造与回归验收.md) 和 [逐接口结果](docs/接口回归清单.md)。在项目根目录运行 `python -B scripts/verify_release.py`，会构建前后端、运行浏览器及离线文档测试，使用独立空库与空闲 Redis 测试库验证跨进程恢复。添加 `--live` 会额外调用已配置的 DeepSeek 与百炼模型并产生费用，请先核实测试配置。

仅查看交互流程图时，安装前端依赖后执行 `node frontend/scripts/export-flow.mjs`，打开 `.run/AI-流程对照.html`。用 `node frontend/tests/flow-preview.cjs` 可在本机 Playwright 环境验证断网访问。

下列普通命令只运行当前环境满足条件的用例。

```powershell
Set-Location .\backend
mvn test
Set-Location ..\frontend
npm run build
```
