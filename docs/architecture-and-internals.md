# AI 中台架构与技术实现

本文解释当前项目实际实现，配合控制台“使用文档”和源码阅读。它是一个独立的 AI 服务，第三方调用统一接口；不连接或依赖原 AI 中台的运行服务和数据库。

## 整体架构

```mermaid
flowchart TB
  U["第三方应用 / 控制台"] --> C["Controller：验证参数与接入凭据"]
  C --> G["GraphService：LangGraph4j StateGraph"]
  G --> NLU["NLU 理解"] --> DST["DST 状态"] --> DPL["DPL 路由"]
  DPL --> SKILL["Skill 授权选择"]
  SKILL -->|DIRECT| NLG["NLG 生成"]
  SKILL -->|CONTEXT| CTX["Context 检索"] --> NLG
  CTX --> KB["知识库：候选召回 20 / 重排序 5"]
  CTX --> MEM["长期记忆：记忆库 + 实体 ID"]
  NLG --> MA["模型适配：DeepSeek / GLM / 百炼"]
  G -."节点状态与检查点".-> REDIS["RedisSaver / Redisson"]
  KB --> MILVUS["Milvus：知识分片向量"]
  KB --> MYSQL["MySQL：文档、分片、版本、配置"]
  MEM --> MYSQL
  G -->|"回答后异步抽取"| TASK["记忆任务：原文校验 / 规则 / 审核"] --> MEM
```

主要分层：`controller` 是 HTTP 边界；`service` 定义能力；`service/impl` 组织图、知识、记忆、模型调用；`mapper` 使用 MyBatis-Plus 访问本项目数据表；`graph` 提供 LangGraph4j 节点；`model` 是对话与检索模型适配器。后台作业处理索引和抽取。前端仅访问本项目 `/api`。

## 从零理解图是怎样构建的

图的核心是 **State（共享数据）、Node（执行逻辑）、Edge（确定下一步）**。START 和 END 是图的特殊入口与出口标记，不是实际调用模型的节点。下面是本项目的真实路径：

```mermaid
flowchart LR
 START([START]) --> NLU[NLU] --> DST[DST] --> DPL[DPL]
 DPL --> SKILL[Skill：选择技能]
 SKILL -->|DIRECT| NLG[NLG]
 SKILL -->|CONTEXT| C[Context：知识与记忆] --> NLG
 NLG --> END([END])
```

### 1. State：节点之间带着什么数据

本项目用 `AgentState` 保存键值状态。传入的本轮消息、模型和智能体配置进入状态后，后续节点都能读取；每个节点返回需要更新的 Map，图引擎合并更新。当前图使用默认覆盖方式：同名字段的新值替换旧值，DST / NLG 先复制历史列表，再返回更新后的列表。框架也支持通过状态通道配置其他合并策略，不能把所有 LangGraph4j 图都理解成一律覆盖。

一次示意：

```text
输入：message = "语言=中文"
NLU 返回：nlu = {intent, summary, sentiment, entities: {语言: 中文}}
DST 返回：slots = {语言: 中文}，turn = 1，history = [...]
DPL 返回：route = DIRECT 或 CONTEXT
Context 返回：evidence = [...]，memories = [...]
NLG 返回：response = "..."，history = [...]
```

其中 `route`、`evidence` 和 `response` 分别负责路由、提供证据和返回答案。上述是字段示意；真实模型的理解结果以本次执行为准。检查点中的状态可能包含问题、提示词、知识与记忆内容，应按敏感数据保护。

### 2. Node：谁来处理状态

`graph/NluNode.java` 等类实现 `NodeAction<AgentState>`：`apply` 读取当前状态、执行逻辑、返回更新字段。NLU 是模型理解；DST 合并历史和槽位；DPL 决定路径；Context 检索知识和记忆；NLG 生成回答。图中的 `node_async` 将这些节点接入框架的异步节点接口；它不是要求业务代码使用 Java lambda。本项目节点本身仍调用原有服务。

### 3. Edge：下一步去哪

`GraphServiceImpl.createGraph` 添加以下节点和边：

```java
StateGraph<AgentState> builder = new StateGraph<AgentState>(new StateFactory());
builder.addNode("nlu", node_async(debugNode("nlu", nlu, debug)));
builder.addNode("dst", node_async(debugNode("dst", dst, debug)));
builder.addNode("dpl", node_async(debugNode("dpl", dpl, debug)));
builder.addNode("skill", node_async(debugNode("skill", skill, debug)));
builder.addNode("context", node_async(debugNode("context", context, debug)));
builder.addNode("nlg", node_async(debugNode("nlg", nlg, debug)));
builder.addEdge(START, "nlu");
builder.addEdge("nlu", "dst");
builder.addEdge("dst", "dpl");
builder.addEdge("dpl", "skill");
builder.addConditionalEdges("skill", edge_async(new ContextRoute()),
        Map.of("CONTEXT", "context", "DIRECT", "nlg"));
builder.addEdge("context", "nlg");
builder.addEdge("nlg", END);
```

普通边固定选择下一个节点。条件边让 `ContextRoute` 读取 DPL 写入的 `route`，再从映射选择目标。`DIRECT` 和 `CONTEXT` 是本项目定义的路由值，不是框架强制规定的业务语义。
`debugNode` 在调试模式包装真实节点记录过程，在普通模式直接返回原节点。

### 4. 编译、执行、中断与恢复

`compile` 将定义好的状态图与 `CompileConfig` 组合为可执行图，并检查节点、边和中断等配置。正常图配置 RedisSaver 后通过 `invoke` 运行。不同请求根据智能体、用户和会话计算线程标识，RedisSaver 用于保存与恢复该线程的检查点；检查点是执行状态，不是完整业务数据库。

```java
CompileConfig config = CompileConfig.builder().checkpointSaver(redisSaver)
        .releaseThread(false).interruptBefore("nlu")
        .interruptAfter("nlu", "dst", "dpl", "context").build();
CompiledGraph<AgentState> debugGraph = builder.compile(config);
debugGraph.invoke(input, runnableConfig);                 // 暂停在 NLU 前
debugGraph.invoke(GraphInput.resume(), runnableConfig);   // 恢复并执行一个节点
```

可视化调试使用同一组真实节点与边，额外将每个节点包装为 `DebugNode` 以记录实际输入、输出、状态变化和耗时。调试图在 NLU 前及各节点完成后中断。点击“执行下一步”时后端使用当前检查点恢复一次，只执行一个图节点；检查点编号不匹配会拒绝重复或过期操作。前端“继续运行”按节点顺序推进，遇到勾选的节点前断点停下；“暂停”在当前节点完成后生效。正在进行的外部模型请求不能保证立即撤销。

调试使用独立随机线程，不写正常对话检查点，也不创建长期记忆抽取任务。Context 内展示同一次调用中的查询向量维度、向量候选、重排序前后分数、实际降级原因，以及记忆库、实体 ID、规则过滤和排序结果；不会为展示重复调用模型。停止并清理会删除该调试线程的检查点；页面刷新可根据当前浏览器会话恢复未清理的调试。Redis 可能包含调试状态，完成后建议点击清理。

调试粒度是图节点：Context 内的向量召回、重排序和记忆读取以详细执行记录展示，而不是独立的图节点断点。需要逐行查看 Java 变量时，可使用 IDE 的服务端调试器。

## 为什么使用 NLU / DST / DPL / NLG

四阶段是将复杂对话拆分为可理解、可观测的职责，不是框架规定的唯一架构。NLU 理解本轮、DST 维护当前会话、DPL 根据配置和轻量意图规则选路、NLG 结合上下文生成。拆分使你能够比较节点结果、定位错误、替换检索或模型策略；LangGraph4j 用共享状态、节点、边和检查点描述执行过程。

1. **NLU 自然语言理解：** `graph/NluNode.java` 读取本轮 message 和配置允许的最近 0–30 轮历史，历史输入受长度预算约束，生成意图、摘要、实体及独立检索问题 `searchQuery`。解析失败使用原文和本地规则兜底；短期记忆为 0 时不使用旧历史，检索问题最多 2000 字符。
2. **DST 对话状态跟踪：** `graph/DstNode.java` 从恢复的状态取历史、轮次和每轮实体，按智能体配置保留最近 0–30 轮用户和助手消息，合并当前实体并加入用户消息；0 轮只保留当前输入。可选的较早对话摘录默认关闭，开启后保存有限原文片段而非模型生成摘要；0 轮不使用摘录。`NlgNode` 在回答后再加入助手消息。槽位由窗口内的同名新值覆盖。
3. **DPL 对话策略规划：** `graph/DplNode.java` 结合资源挂载和明确的个人或文档问题，输出 CONTEXT 或 DIRECT；混合或不明确问题同时使用可用的知识和记忆。当前是可读的启发式规则，可能误判复杂意图，不是自主工具规划；每轮清空旧证据。
4. **Skill 技能选择：** `graph/SkillNode.java` 从当前智能体和调用方获授权的已发布版本中匹配技能，按版本策略调整知识与记忆检索。技能正文在生成时重新授权加载。
5. **Context 上下文：** `graph/ContextNode.java` 使用 NLU 的检索问题查询知识，改写问题无命中时最多以原话补查一次，并按接入方和实体读取长期记忆；默认候选 20、最终 5。节点返回知识模式、降级原因、记忆状态和实际证据。
6. **NLG 自然语言生成：** `graph/NlgNode.java` 把历史以原生用户/助手角色发送，再组合提示词、技能说明、槽位、完整证据和记忆。默认输入预算估算为 12000 token，实际分词数由厂商决定；超预算时优先保留当前问题和近期完整轮次，并标明未发送的证据。知识不足时提示模型说明不足，仍须检验模型输出。

`service/impl/GraphServiceImpl.java` 创建 `StateGraph<AgentState>`，通过 `addNode` 注册实现 `NodeAction` 的节点，通过 `addEdge` 和 `addConditionalEdges` 建边，再通过 `CompileConfig` 编译。每个节点读取共享状态、返回需要更新的 Map。执行路径：

```text
START → NLU → DST → DPL → Skill ┬─ DIRECT ─────────────→ NLG → END
                                └─ CONTEXT → Context ──→ NLG → END
```

`ContextRoute` 根据 Skill 节点确认的 route 选择分支，图完成后返回 `nlu`、`dst`、`dpl`、`skill`、`nlg`、`evidence`、`memories` 与回答。提示词模板支持 `{{user_key}}` 和 `{{message}}` 替换。图流程调试页面可观察节点结果和检查点。

## Redis 检查点与会话

`config/RedisGraphConfig.java` 为 LangGraph4j 创建基于 Redisson 的 RedisSaver，编译配置启用检查点。线程标识由租户、智能体 ID、隔离后的 userId 和 sessionId 确定；`aiLanggraph` 沿用原线程格式以保留已有会话。调试线程也按租户隔离，同一会话的图执行使用 Redisson 分布式锁，并校验记忆实体绑定。手动清理与多实例运行时仍应做好运维协调。

检查点包含近期历史、槽位及节点状态；长期记忆保存在 MySQL，按记忆库和实体 ID 隔离。用户更换 sessionId 后，旧会话状态不会自动带入，但相同实体的长期记忆仍可读取。清除当前会话检查点不会删除长期记忆，清除实体记忆也不会删除检查点。检查点默认不自动过期，保存的状态可能包含对话内容，部署时应规划保留期和 Redis 权限。

## 知识库：从文件到答案

```mermaid
flowchart LR
  FILE["上传文件"] --> TIKA["Tika 解析文本"] --> CHUNK["分片和重叠"]
  CHUNK --> VER["版本发布"] --> EMB["百炼 1024 维向量"] --> IDX["Milvus 索引"]
  Q["用户问题"] --> QEMB["问题向量"] --> RECALL["向量候选"]
  Q --> BM25["关键词 BM25 候选"]
  IDX --> RECALL --> FUSE["排名融合最多 20 条"]
  BM25 --> FUSE --> RERANK["重排序并保留最多 5 条"] --> ANSWER["NLG 参考证据回答"]
```

**解析**是把 TXT、Markdown、DOC、DOCX、PDF、XLS、XLSX 等文件转换成文本，使用 Apache Tika，文件最大 32 MB。扫描文件可选择配置的 OCR 按页解析；复杂排版还原仍不保证完整。

**分片**是把长文拆成可以检索的小段。自动策略保留可识别的章节、问答、表格和列表，超长内容在自然边界附近切分；自定义策略根据长度和重叠切分。默认最大 500 字符、重叠参数 20 字符，可在文档处理时调整。章节路径、类型和块范围作为元数据保存；可识别的 OCR 页码记录为来源，符合目录特征的目录页不进入正文分片。该识别依赖解析文本格式，需人工抽查。预览和正式入库使用同一份解析结果。文档、分片及版本数据在 MySQL，发布后生成索引任务；索引成功后可参与检索。已有文档可在文档列表预览重新分片并创建草稿，原文、旧分片和当前生效版本不被覆盖，新版本发布且索引成功后才切换。

**向量化**把一段文字映射为一组数字，本项目建议百炼 `text-embedding-v4` 的 1024 维配置。相近语义通常能在向量空间中被找回，但数字不是原文和事实保证。索引用的文档模型和查询模型必须兼容，维度必须与集合一致；切换模型、维度或资源后应重新构建索引。

**召回**是根据问题初步寻找候选，不是直接生成答案。问题向量在 Milvus 中与已生效版本的分片向量比较，同时使用 BM25 匹配 MySQL 分片文本，并以 RRF 融合排名，默认最多取 20 条；候选数量只是上限。向量路默认最低 0.25，重排序默认最低 0.40；分数含义受模型影响，应使用实际问题评测后调整。**重排序**把问题和候选交给重排序模型重新评分，默认选择最多 5 条作为 NLG 证据。这两步在质量与计算成本之间提供调整空间；分片、数据质量和提问方式同样影响效果。

`KnowledgeManagementServiceImpl` 维护资源、版本、发布和召回；后台任务从 PENDING 变为 CLAIMED，成功后完成，失败被隔离为 QUARANTINED，可在处理任务中重试；超时的任务可恢复。新版本索引完成前，旧索引继续生效，完成后在数据库事务中切换；Milvus 与 MySQL 之间不构成跨库事务。重排序失败保留融合候选；允许降级时向量检索失败可退回 SQL 文本匹配，实际模式和原因写入召回记录。独立调度线程避免大文档索引阻塞记忆抽取。当前 BM25 会读取有效版本的分片到应用内计算，适合现阶段规模；大规模接入应迁移到专门的倒排索引服务。参数可通过 `app.knowledge.min-vector-score`、`app.knowledge.min-rerank-score` 和 `app.graph.max-context-estimated-tokens` 调整。

## 长期记忆：身份、写入、读取与清除

**身份规则：**长期记忆按“租户 + 接入方 + 记忆库 + 实体 ID”隔离；同一接入方的同一实体跨会话共享。图检查点按“租户 + 智能体 + 接入方内用户 + sessionId”隔离，并校验同一会话的挂载实体不能变化。新凭据默认创建独立接入方；管理员可明确选择共享同一租户已有接入方，使不同智能体在各自获授权挂载的记忆库中复用同一实体。原位轮换凭据保留命名空间。历史未分命名空间的数据保留在 aiLanggraph，不自动归属到任何第三方；接入方必须自行验证最终用户身份。

实体 ID 按原文精确比较，大小写、重音、Unicode 编码形式与首尾空格不同即属于不同实体；不接受空白或无法无损编码的标识。旧数据库即使默认不区分大小写，记忆读取、删除、关联和任务调度也使用二进制比较；本次升级不改动现有数据或向量。新版第三方接入不再去除实体 ID 首尾空格：此前带空格的输入可能曾被归到去空格后的标识，历史数据仍保留在原标识下，不会自动迁移。接入方须自行核验历史归属并保持标识一致。

挂载配置的实体来源填写字段名，例如 `userId`。控制台调试可显式选择实体。百炼兼容接口由可信接入方为各库指定实体，用户令牌接口则将所有挂载实体绑定令牌用户，客户端提供的实体如与令牌不一致则拒绝。实体属于哪个最终用户必须由接入方校验，历史数据不会移动或删除。

```mermaid
flowchart LR
  SAY["本轮用户原话"] --> TASK["读写挂载：创建加密任务"]
  TASK --> EXTRACT["模型按规则抽取"] --> VALID["原文依据及敏感信息校验"]
  VALID --> SAVE["事实 / 画像 / 技能：生效或待确认"] --> DB["MySQL：库 + 实体 ID"]
  QUERY["新会话提问 + 相同实体 ID"] --> FILTER["挂载规则、状态、有效期筛选"]
  DB --> FILTER --> CONTEXT["作为上下文交给 NLG"]
```

规则区分事实与事件、用户画像、技能；可设置有效期和自动生效。回答之后，读写挂载将当前用户原话加密放入任务；调度器调用所选模型抽取候选，并检查原文依据与明显凭据，避免直接保存助手推测。任务输入加密，最长保留 24 小时；任务过期时间和记忆本身的规则有效期是两个不同概念。只读挂载只读取，不创建抽取任务。手工审核可确认待生效条目。

画像的单值字段更新时记录原值历史并标记已替代，晚到的旧消息不能覆盖新值；普通问题只使用当前值，明确询问“以前”等历史时才可能召回旧值并标明历史身份。对事件改期、取消、完成，只有能够确定唯一目标且时间有效时才自动更改；“那趟”等指代最多回看同一会话最近三条用户原话，跨会话只在唯一事实规则且仅有一个有效计划事件时关联。较早事件晚到时会重试较晚的待关联变更；存在多个候选时管理员可以在记忆详情中核对并手动关联。待关联内容作为不确定证据标注，不能当作已生效的变更。事件及规则实现是简化版，不能保证识别全部复杂指代。

读取时 `MemoryManagementServiceImpl` 先根据挂载、库、实体 ID 和已启用规则过滤，再排除待确认、过期或无效记录。启用语义检索后，`MemorySemanticServiceImpl` 使用向量初排最多 20 条，再由所选重排序模型评分；具体问题默认重排分数最低 0.50 且距最高分不超过 0.22，最多保留 5 条。未选择模型且租户恰有一个重排序模型时自动选择；服务不可用时降级并记录原因。记忆向量保存在本项目 MySQL，与知识库 Milvus 索引是两套机制。对话返回 `memoryWrite` 状态及任务 ID，同轮任务共享来源 ID；任务异步执行，QUEUED 不代表已经生效。

知识重排序对段落/列表去掉索引时附加的重复章节标题，以正文评分，但保留原始内容、标题及页码用于引用；默认相对最高分最多相差 0.25。NLG 对含知识证据的回答进行一次模型复核，记录 `nlg.validationStatus`；复核失败会显示提示。模型复核仍可能出错，且产生额外费用和延迟。

第三方身份流程：接入方服务端自行验证登录用户，使用智能体接入凭据请求 `POST /api/open/v1/user-tokens`，提交 `agentId` 和 `userId`；平台签发默认 15 分钟、最长 1 小时的用户令牌，只保存令牌摘要。业务接口认证令牌并检查所属租户、凭据版本、智能体及用户，停用/轮换接入凭据立即失效。客户端只持有短期令牌，接入凭据仅限可信服务端，公网必须使用 HTTPS。接入凭据持有者可以为其接入方的任意用户签发令牌，平台无法代替接入方验证其登录过程。原版业务接口直接使用接入凭据已不再允许，需要迁移。

## 模型适配与密钥

`ModelAdapter` 统一聊天接口，DeepSeek、GLM、百炼各有实现，公共实现处理 OpenAI 兼容调用。NLU 与 NLG 均使用智能体选择的模型；读写记忆的抽取任务也调用模型。百炼向量及重排序使用 DashScope Java SDK，分别在模型配置页测试。密钥与 Milvus 凭据 AES-GCM 加密后存 MySQL，接口不回显；`backend/data/master.key` 是解密所需的主密钥，必须与数据库分开安全备份。

第三方在所属租户控制台创建绑定智能体的接入凭据，明文只显示一次，数据库保存哈希。可信服务端可以调用百炼兼容接口，也可以签发绑定最终用户的短期令牌。对外部署时，应使用 HTTPS 网关，并落实最终用户身份验证、限流、审计及数据保留策略；当前没有完整高可用机制。

### 百炼 Agent 2.0 兼容协议

`POST /api/v1/apps/{APP_ID}/completion` 使用本平台签发且绑定该智能体的 `Authorization: Bearer <API Key>`，可通过 `X-DashScope-WorkSpace` 校验所属租户。协议参考[百炼新版智能体应用 API](https://help.aliyun.com/zh/model-studio/new-agent-application-api-reference)。`input.prompt` 为本轮输入，`input.session_id` 可续接会话，`parameters.model_id` 可选择本租户已配置且名称唯一的模型；`input.biz_params.user_prompt_params` 可提供模板变量。

`input.biz_params.user_defined_params.builtin_tools_agentstudio_memory.memory_stores` 中，每项包含已挂载的 `memory_store_id` 和 4～64 字符的 `entity_id`。请求为指定库覆盖默认实体，未列出的库沿用挂载默认值，既无指定值也无默认值时跳过该库。一个库不能重复配置；同一会话的全部库实体必须保持一致。实体先映射到接入方命名空间，再按租户、库、规则和实体读取或写入长期记忆。同一实体可跨会话读取长期记忆。

首次调用由服务端创建随机 session ID，并绑定租户、智能体、接入方、用户令牌主体和各库实体；续接时逐项校验，连续一小时无请求后失效。图使用独立的 RedisSaver 键，检查点和索引在授权会话到期后自动过期，不改动原控制台检查点。`X-DashScope-SSE: enable` 接收真实模型流；增量模式拼接片段，累计模式取最新文本。知识回答先生成草稿，再流式输出模型对照证据后的校对结果。DeepSeek 和兼容的百炼模型支持按请求设置思考模式；只有 `has_thoughts=true` 才返回模型提供的思考内容。`usage.models` 汇总对话模型实际上报的用量，不包含向量和重排用量。

百炼 Java SDK 可使用自定义地址（以下 ID 和环境变量均为示例）：

```java
Application application = new Application("http://127.0.0.1:28092/api/v1");
JsonObject business = JsonParser.parseString(
        "{\"user_defined_params\":{\"builtin_tools_agentstudio_memory\":{"
        + "\"memory_stores\":[{\"memory_store_id\":\"7\",\"entity_id\":\"user-001\"}]}}}")
        .getAsJsonObject();
ApplicationParam request = ApplicationParam.builder()
        .appId("9").apiKey(System.getenv("AIC4J_API_KEY"))
        .prompt("我之前喜欢什么讲解方式？").bizParams(business)
        .incrementalOutput(true).build();
for (ApplicationResult event : application.streamCall(request).blockingIterable()) {
    System.out.print(event.getOutput().getText());
}
```

API Key 本身无法验证最终用户：掌握该 Key 的第三方可以请求该接入方空间内的其他实体，所以必须由可信服务端校验登录用户及实体归属。实体 ID 由接入方提供或使用挂载默认值，不由平台自动下发。需要向客户端签发凭据时可使用现有短期用户令牌；兼容接口使用该令牌时，每个实体必须与令牌用户一致。平台接入凭据不是百炼模型密钥。

#### 附件、标签与工具执行链

```mermaid
flowchart LR
  REQ[授权请求] --> FETCH[安全下载与文件解析]
  REQ --> PARAM[逐库标签与已挂载工具参数]
  FETCH --> TEMP[Redis 会话附件：加密与过期]
  PARAM --> FILTER[发布版本按标签过滤]
  FILTER --> RETRIEVE[向量 / BM25 召回与重排序]
  TEMP --> NLG[NLG 图节点]
  RETRIEVE --> NLG
  NLG --> PLAN[模型原生工具规划]
  PLAN --> TOOL[已挂载 HTTP JSON / MCP 工具]
  TOOL --> NLG
  NLG --> RESPONSE[真实模型同步或 SSE 回答]
```

`file_list` 接受最多 5 个文件 URL，单文件上限 32MB；使用 Tika 解析文本，解析后会话总文本上限 50 万字。超过上下文预算的长文件先按问题检索摘录，摘要问题均匀抽样；结果明确标记为部分摘录，因此不能保证长文件全文总结完整。`image_list` 接受 URL 或 PNG/JPEG/WebP/GIF Data URL，单张最多 8MB、会话最多 10 张且编码总量最多 12MB；图像以 OpenAI 兼容多模态内容块发送给所选模型。扫描文档无文本时明确报错，音视频文件预解析未接入。

附件在首次及后续请求中经同一会话锁合并，使用主密钥加密写入 Redis，连续一小时无请求后过期；它们不进入 LangGraph4j 检查点。授权会话绑定未通过时不能读取附件。下载使用 DNS 固定及地址检查，逐次验证重定向，默认拒绝本机、私网和保留地址；仅管理员的 `APP_ATTACHMENTS_TRUSTED_PRIVATE_HOSTS` 可为精确主机和端口设例外。

知识文档的 `tags_json` 保存标签数组；查询从 `builtin_tools_search_knowledgebases.kb_search_configs` 解析标签后，先限定允许的文档和已发布版本，再执行向量与 BM25 召回。标签同组 OR、跨组 AND。非标签条件会被拒绝，标签筛选不能代替最终用户权限校验。

智能体的 `aic4j_agent_plugin` 保存工具 ID、HTTP JSON 或 MCP Streamable HTTP 地址、说明和输入 JSON Schema；Bearer 凭据加密保存。模型使用原生工具调用选择启用的工具，第三方的 `user_defined_params.<TOOL_ID>` 覆盖同名模型参数；服务端进行 JSON Schema 校验后向固定地址请求，工具结果作为不可信数据传给最终回答模型。每次最多 8 次工具调用。插件默认不能访问本机或私网，管理员可通过 `APP_PLUGINS_TRUSTED_PRIVATE_HOSTS` 明确授权；不随客户端参数修改地址或鉴权。当前不支持旧式 MCP SSE、音视频预解析及非标签知识过滤，也不等同于百炼全部插件市场与发布管理功能。

## 租户、管理端认证与历史迁移

```mermaid
flowchart TD
  A[管理账号登录] --> B[验证密码和账号状态]
  B --> C[服务端会话：真实主体与当前工作区]
  C --> D[角色权限和 CSRF 校验]
  E[第三方服务端验证用户并签发令牌] --> F[用户令牌确定租户、智能体与用户]
  D --> G[可信租户上下文]
  F --> G
  G --> H[MyBatis-Plus 业务表租户过滤]
  G --> I[图检查点、知识索引和记忆任务]
  I --> J[接入方命名空间 + 实体 ID]
```

平台管理员、平台成员、租户管理员和租户成员的身份由登录会话确定。平台账号固定在平台范围，只处理租户、管理员、权限目录、角色及历史迁移；租户账号固定本租户，不能通过请求头选择其他租户。租户管理员维护本租户普通成员、角色和业务资源。平台对每个租户设置能力上限；角色对菜单和接口分别授权，角色只能授予操作人已拥有的权限。请求逐次读取权限目录、租户上限和角色授权，撤销对旧会话立即生效。未知接口默认拒绝，图调试额外要求知识库和记忆库查看权限以保护检查点内容；控制台对话在提交长期记忆抽取任务前再次校验记忆写权限。第三方对话仍按凭据和挂载权限处理。密码使用 BCrypt，连续 5 次错误会锁定 10 分钟；会话令牌只以哈希形式保存在数据库，浏览器使用 HttpOnly、SameSite Cookie，修改请求还校验会话绑定的 CSRF 值。改密、停用账号或停用租户后旧会话失效；管理操作保留审计记录。

首次启动若没有管理账号，自动生成的初始凭据保存在受限权限的 `backend/data/initial-admin.txt`；平台账号为 `admin`，首次登录必须改密。已有项目业务表增加的 `tenant_id` 默认是 1，对应 `aiLanggraph`，保留原始行、关联与旧 Redis 检查点；新增租户拥有独立的数据范围。`TenantMybatisConfig` 对业务表读写统一追加租户条件；平台认证表由专门服务校验。知识上传预览和后台知识/记忆任务显式携带或遍历租户上下文。Milvus 集合使用全局唯一的知识库和模型 ID，访问前先校验数据库中的租户归属；每个租户单独配置向量服务连接和模型密钥。

平台管理员在平台工作区进入“历史记忆归属”，逐项选择源记忆、目标租户、记忆库、规则、接入凭据及实体 ID。预览不会写入；确认时再次校验目标挂载、规则类型和画像字段，比较源记录指纹，冲突时拒绝覆盖。迁移复制记忆、事件元数据和变更历史，保留原记录并写入迁移审计；临时待关联上下文和向量索引不复制，目标租户可按自己的模型重新索引。相同目标重复提交幂等。实体锁目前只覆盖同一进程，不支持多个实例同时迁移同一实体。

应用按 MySQL 租户行级条件隔离；同一租户内的知识或记忆查看权限覆盖该类租户资源，并不是逐条或逐个终端用户授权。持有数据库、Redis 或 Milvus 管理权限的运维人员仍可访问底层数据；这些中间件必须独立限制访问。检索模型与向量服务连接受到平台配置的允许主机列表约束，避免租户通过服务地址任意访问内部网络。当前尚未实现完整分布式高可用。

### OCR 与语音

DeepSeek 的 [OCR](https://api-docs.deepseek.com/zh-cn/guides/ocr/)、[ASR](https://api-docs.deepseek.com/zh-cn/guides/asr/) 和 [TTS](https://api-docs.deepseek.com/zh-cn/guides/tts/) 是独立工具接口，配置保存在本项目数据库。上传文档时可选 OCR 模型，后台解析并按页检查结果；OCR 报错或页面截断时不静默回退，需调整文件或选择本地解析。预览通过短期、限量的进程内队列保存，确认入库使用同一份内容；服务重启后未确认预览需重新提交。

智能体的三段式语音为浏览器麦克风 → 16 kHz 单声道 PCM WAV → ASR → 同一 LangGraph4j 对话图 → TTS WAV → 浏览器播放器。录音由用户点击开始，最长 60 秒；浏览器会请求麦克风权限。ASR 使用整段录音，不支持实时流式识别；TTS 使用官方 `stella` 或 `tide` 音色。第三方可通过绑定用户和智能体的短期令牌调用 `/api/open/v1/agents/{agentId}/voice/asr` 和 `/tts`。

### 第三方记忆接口

路径前缀 `/api/open/v1/agents/{agentId}/memory-libraries/{libraryId}`，请求头 `Authorization: Bearer <用户令牌>`。`POST /entries/search` 可传 `{"keyword":"茶","limit":20}`；`POST /entries` 可按已挂载规则写入明确记忆；`POST /entries/extract-async` 传 `{"ruleIds":[1],"text":"我喜欢茶"}` 创建抽取事件。`entityId` 可省略，传入时必须与用户令牌一致。两种写入要求 `Idempotency-Key`；对话返回的任务可调用 `POST /tasks/{taskId}/query`。条目更新、删除和清除要求读写挂载及相应规则授权。

## 建议的端到端实验

1. 测试对话模型、1024 维向量模型、重排序模型以及 Milvus 连接。
2. 导入文档，检查分片，发布版本并等待索引，分别查看召回、重排序与实际运行模式。
3. 创建事实或画像规则，以读写方式为智能体挂载记忆库并指定 `userId`。
4. 用用户甲发送明确的偏好，等待记忆任务完成；为甲新建会话确认记忆可读取，再使用用户乙验证隔离。
5. 在图调试中比较 DIRECT 与 CONTEXT 的执行路径、四个节点输出、Redis 检查点及知识和记忆证据。
6. 依据实际应用特点调整分片、召回数量、提示词与规则，并用自己的评测数据验证结果。

源码在 `backend/src/main/java/com/aic4j/`；图细节参见 [LangGraph4j 代码阅读](langgraph4j-guide.md)。
