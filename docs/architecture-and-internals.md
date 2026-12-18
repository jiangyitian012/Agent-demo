# AI 中台架构与技术实现

本文解释当前项目实际实现，配合控制台“使用文档”和源码阅读。它是一个独立的 AI 服务，第三方调用统一接口；不连接或依赖原 AI 中台的运行服务和数据库。

## 整体架构

```mermaid
flowchart TB
  U["第三方应用 / 控制台"] --> C["Controller：验证参数与接入凭据"]
  C --> G["GraphService：LangGraph4j StateGraph"]
  G --> NLU["NLU 理解"] --> DST["DST 状态"] --> DPL["DPL 路由"]
  DPL -->|DIRECT| NLG["NLG 生成"]
  DPL -->|CONTEXT| CTX["Context 检索"] --> NLG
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
 DPL -->|DIRECT| NLG[NLG]
 DPL -->|CONTEXT| C[Context：知识与记忆] --> NLG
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
builder.addNode("context", node_async(debugNode("context", context, debug)));
builder.addNode("nlg", node_async(debugNode("nlg", nlg, debug)));
builder.addEdge(START, "nlu");
builder.addEdge("nlu", "dst");
builder.addEdge("dst", "dpl");
builder.addConditionalEdges("dpl", edge_async(new ContextRoute()),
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

四阶段是将复杂对话拆分为可理解、可观测的职责，不是框架规定的唯一架构。NLU 理解本轮、DST 维护当前会话、DPL 根据配置选路、NLG 结合上下文生成。拆分使你能够比较节点结果、定位错误、替换检索或模型策略；LangGraph4j 用共享状态、节点、边和检查点描述执行过程。

1. **NLU 自然语言理解：** `graph/NluNode.java` 读取本轮 message 和配置允许的最近三轮历史，生成意图、摘要、实体及独立检索问题 `searchQuery`。解析失败使用原文和本地规则兜底；短期记忆为 0 时不使用旧历史，检索问题最多 2000 字符。
2. **DST 对话状态跟踪：** `graph/DstNode.java` 从恢复的状态取历史、轮次和每轮实体，按智能体配置保留最近 0–30 轮用户和助手消息，合并当前实体并加入用户消息；0 轮只保留当前输入。`NlgNode` 在回答后再加入助手消息。槽位由窗口内的同名新值覆盖。
3. **DPL 对话策略规划：** `graph/DplNode.java` 判断是否绑定知识或记忆，输出 CONTEXT 或 DIRECT。当前是可读的配置规则，不是自主工具规划；每轮清空旧证据。
4. **Context 上下文：** `graph/ContextNode.java` 使用 NLU 的检索问题查询知识，并按接入方和实体读取长期记忆；默认候选 20、最终 5。节点返回知识模式、降级原因、记忆状态和实际证据。
5. **NLG 自然语言生成：** `graph/NlgNode.java` 把提示词、历史、槽位、证据和记忆一起交给模型，输出回答。知识不足时提示模型说明不足，仍须检验模型输出。

`service/impl/GraphServiceImpl.java` 创建 `StateGraph<AgentState>`，通过 `addNode` 注册实现 `NodeAction` 的节点，通过 `addEdge` 和 `addConditionalEdges` 建边，再通过 `CompileConfig` 编译。每个节点读取共享状态、返回需要更新的 Map。执行路径：

```text
START → NLU → DST → DPL ┬─ DIRECT ─────────────→ NLG → END
                        └─ CONTEXT → Context ──→ NLG → END
```

`ContextRoute` 根据 DPL 输出的 route 选择分支，图完成后返回 `nlu`、`dst`、`dpl`、`nlg`、`evidence`、`memories` 与回答。提示词模板支持 `{{user_key}}` 和 `{{message}}` 替换。图流程调试页面可观察节点结果和检查点。

## Redis 检查点与会话

`config/RedisGraphConfig.java` 为 LangGraph4j 创建基于 Redisson 的 RedisSaver，编译配置启用检查点。线程标识由智能体 ID、隔离后的 userId 和 sessionId 计算；同一会话的图执行使用 Redisson 分布式锁，并校验记忆实体绑定。手动清理与多实例运行时仍应做好运维协调。

检查点包含近期历史、槽位及节点状态；长期记忆保存在 MySQL，按记忆库和实体 ID 隔离。用户更换 sessionId 后，旧会话状态不会自动带入，但相同实体的长期记忆仍可读取。清除当前会话检查点不会删除长期记忆，清除实体记忆也不会删除检查点。检查点默认不自动过期，保存的状态可能包含对话内容，部署时应规划保留期和 Redis 权限。

## 知识库：从文件到答案

```mermaid
flowchart LR
  FILE["上传文件"] --> TIKA["Tika 解析文本"] --> CHUNK["分片和重叠"]
  CHUNK --> VER["版本发布"] --> EMB["百炼 1024 维向量"] --> IDX["Milvus 索引"]
  Q["用户问题"] --> QEMB["问题向量"] --> RECALL["召回最多 20 候选"]
  IDX --> RECALL --> RERANK["重排序并保留最多 5 条"] --> ANSWER["NLG 参考证据回答"]
```

**解析**是把 TXT、Markdown、DOC、DOCX、PDF、XLS、XLSX 等文件转换成文本，使用 Apache Tika，文件最大 32 MB。扫描图片的 OCR 与复杂排版还原不在当前能力范围。

**分片**是把长文拆成可以检索的小段。自动策略保留可识别的章节、问答、表格和列表，超长内容在自然边界附近切分；自定义策略根据长度和重叠切分。默认最大 500 字符、重叠参数 20 字符，可在文档处理时调整。章节路径、类型和块范围作为元数据保存，预览和正式入库使用同一份解析结果。文档、分片及版本数据在 MySQL，发布后生成索引任务；索引成功后可参与检索。

**向量化**把一段文字映射为一组数字，本项目建议百炼 `text-embedding-v4` 的 1024 维配置。相近语义通常能在向量空间中被找回，但数字不是原文和事实保证。索引用的文档模型和查询模型必须兼容，维度必须与集合一致；切换模型、维度或资源后应重新构建索引。

**召回**是根据问题初步寻找候选，不是直接生成答案。问题向量在 Milvus 中与已发布版本的分片向量比较，默认最多取 20 条；候选数量只是上限。**重排序**把问题和候选交给重排序模型重新评分，默认选择最多 5 条作为 NLG 证据。这两步在质量与计算成本之间提供调整空间；分片、数据质量和提问方式同样影响效果。

`KnowledgeManagementServiceImpl` 维护资源、版本、发布和召回；后台任务从 PENDING 变为 CLAIMED，成功后完成，失败被隔离为 QUARANTINED，可在处理任务中重试；超时的任务可恢复。新版本索引完成前，旧索引继续生效，完成后在数据库事务中切换；Milvus 与 MySQL 之间不构成跨库事务。重排序失败保留向量候选；允许降级时向量检索失败可退回 SQL 文本匹配，实际模式和原因写入召回记录。独立调度线程避免大文档索引阻塞记忆抽取。

## 长期记忆：身份、写入、读取与清除

**身份规则：**长期记忆按“接入方 + 记忆库 + 实体 ID”隔离；同一接入方的同一实体跨会话共享。图检查点按“智能体 + 接入方内用户 + sessionId”隔离，并校验同一会话的挂载实体不能变化。新凭据默认创建独立接入方；管理员可明确选择共享已有接入方，使不同智能体在各自获授权挂载的记忆库中复用同一实体。原位轮换凭据保留命名空间。历史未分命名空间的数据仍保留，不自动归属到任何第三方；接入方必须自行验证最终用户身份。

挂载配置的实体来源填写字段名，例如 `userId`；调用方请求填写实际 ID，例如 `user-001`。`userId` 挂载默认读取请求中的 userId，旧请求的 userKey 仍然兼容；若同时传入，两者须一致。`memoryEntities.userId` 可显式覆盖该挂载的实体。如果配置的是 `customerId` 等自定义字段，必须在 `memoryEntities` 对象中传相应的实际 ID；缺少字段则该挂载不读写。调用方必须验证用户和实体归属，避免用户冒用其他人的 ID；当前平台没有自行鉴别最终用户的身份。

```mermaid
flowchart LR
  SAY["本轮用户原话"] --> TASK["读写挂载：创建加密任务"]
  TASK --> EXTRACT["模型按规则抽取"] --> VALID["原文依据及敏感信息校验"]
  VALID --> SAVE["事实 / 画像 / 技能：生效或待确认"] --> DB["MySQL：库 + 实体 ID"]
  QUERY["新会话提问 + 相同实体 ID"] --> FILTER["挂载规则、状态、有效期筛选"]
  DB --> FILTER --> CONTEXT["作为上下文交给 NLG"]
```

规则区分事实与事件、用户画像、技能；可设置有效期和自动生效。回答之后，读写挂载将当前用户原话加密放入任务；调度器调用所选模型抽取候选，并检查原文依据与明显凭据，避免直接保存助手推测。任务输入加密，最长保留 24 小时；任务过期时间和记忆本身的规则有效期是两个不同概念。只读挂载只读取，不创建抽取任务。手工审核可确认待生效条目。

画像的单值字段更新时记录原值历史，晚到的旧消息不能覆盖新值。对事件改期、取消、完成，只有能够确定唯一目标且时间有效时才自动更改；“那趟”等指代最多回看同一会话最近三条用户原话，跨会话只在唯一事实规则且仅有一个有效计划事件时关联。较早事件晚到时会重试较晚的待关联变更；存在多个候选时管理员可以在记忆详情中核对并手动关联。待关联内容作为不确定证据标注，不能当作已生效的变更。事件及规则实现是简化版，不能保证识别全部复杂指代。

读取时 `MemoryManagementServiceImpl` 先根据挂载、库、实体 ID 和已启用规则过滤，再排除待确认、过期或无效记录。`MemorySemanticServiceImpl` 对可用向量按余弦分数筛选，默认阈值 0.30；没有向量的条目仅在文本相关时参与，明确请求记忆概览时可放宽。记忆向量保存在本项目 MySQL，与知识库 Milvus 索引是两套机制。对话返回 `memoryWrite` 状态及任务 ID；任务异步执行，QUEUED 不代表已经生效。

## 模型适配与密钥

`ModelAdapter` 统一聊天接口，DeepSeek、GLM、百炼各有实现，公共实现处理 OpenAI 兼容调用。NLU 与 NLG 均使用智能体选择的模型；读写记忆的抽取任务也调用模型。百炼向量及重排序使用 DashScope Java SDK，分别在模型配置页测试。密钥与 Milvus 凭据 AES-GCM 加密后存 MySQL，接口不回显；`backend/data/master.key` 是解密所需的主密钥，必须与数据库分开安全备份。

第三方在控制台创建绑定智能体的接入凭据，明文只显示一次，数据库保存哈希。具体 JSON 示例见 README 与控制台“第三方接入”。对外部署时，应通过 HTTPS 网关仅暴露开放接口，并在外部落实访问认证、实体身份验证、限流、日志审计与数据保留策略。当前实现没有完整多租户隔离、管理端登录授权、流式输出、分布式任务和高可用机制。

### OCR 与语音

DeepSeek 的 [OCR](https://api-docs.deepseek.com/zh-cn/guides/ocr/)、[ASR](https://api-docs.deepseek.com/zh-cn/guides/asr/) 和 [TTS](https://api-docs.deepseek.com/zh-cn/guides/tts/) 是独立工具接口，配置保存在本项目数据库。上传文档时可选 OCR 模型，后台解析并按页检查结果；OCR 报错或页面截断时不静默回退，需调整文件或选择本地解析。预览通过短期、限量的进程内队列保存，确认入库使用同一份内容；服务重启后未确认预览需重新提交。

智能体的三段式语音为浏览器麦克风 → 16 kHz 单声道 PCM WAV → ASR → 同一 LangGraph4j 对话图 → TTS WAV → 浏览器播放器。录音由用户点击开始，最长 60 秒；浏览器会请求麦克风权限。ASR 使用整段录音，不支持实时流式识别；TTS 使用官方 `stella` 或 `tide` 音色。第三方可通过智能体 Bearer 凭据调用 `/api/open/v1/agents/{agentId}/voice/asr` 和 `/tts`。

### 第三方记忆接口

路径前缀 `/api/open/v1/agents/{agentId}/memory-libraries/{libraryId}`，请求头 `Authorization: Bearer <凭据>`。`POST /entries/search` 传 `{"entityId":"user-001","keyword":"茶","limit":20}`；`POST /entries` 可按已挂载规则写入明确记忆；`POST /entries/extract-async` 传 `{"entityId":"user-001","ruleIds":[1],"text":"我喜欢茶"}` 创建抽取事件。两种写入要求 `Idempotency-Key`；对话返回的任务可调用 `POST /tasks/{taskId}/query` 并传同一实体 ID。条目更新、删除和清除要求读写挂载及相应规则授权。凭据只认证接入方，不替代接入方验证最终用户身份。

## 建议的端到端实验

1. 测试对话模型、1024 维向量模型、重排序模型以及 Milvus 连接。
2. 导入文档，检查分片，发布版本并等待索引，分别查看召回、重排序与实际运行模式。
3. 创建事实或画像规则，以读写方式为智能体挂载记忆库并指定 `userId`。
4. 用用户甲发送明确的偏好，等待记忆任务完成；为甲新建会话确认记忆可读取，再使用用户乙验证隔离。
5. 在图调试中比较 DIRECT 与 CONTEXT 的执行路径、四个节点输出、Redis 检查点及知识和记忆证据。
6. 依据实际应用特点调整分片、召回数量、提示词与规则，并用自己的评测数据验证结果。

源码在 `backend/src/main/java/com/aic4j/`；图细节参见 [LangGraph4j 代码阅读](langgraph4j-guide.md)。
