# 从项目代码学习 LangGraph4j

## 先看完整路径

```mermaid
flowchart LR
    Client["控制台 / 第三方应用"] --> API["聊天接口 + 接入凭据"]
    API --> NLU["NLU：理解输入"] --> DST["DST：维护会话状态"] --> DPL["DPL：选择路径"]
    DPL -->|直接回复| NLG["NLG：调用模型生成回答"]
    DPL -->|需要上下文| Context["知识 / 记忆检索"] --> NLG
    Context --> KB["知识库：向量召回 20 → 重排序 5"]
    Context --> Memory["记忆库：规则、抽取、隔离召回"]
    DST -.检查点.-> Redis["RedisSaver + Redisson"]
    NLG --> Adapter["模型适配器：DeepSeek / GLM / 百炼"]
```

将理解、状态、策略和生成分开，可以查看每个环节的输入输出，定位错误，并独立调整模型与检索策略。LangGraph4j 用节点和条件边描述路径，检查点负责恢复会话状态；这并不意味着框架自动提供事实核验、业务规则或生产环境权限管理。

```text
START
  → NLU
  → DST
  → DPL
      ├─ DIRECT ─────────────────→ NLG → END
      └─ CONTEXT → 知识和记忆读取 → NLG → END
```

入口在 `backend/src/main/java/com/aic4j/service/impl/GraphServiceImpl.java`。构造函数创建 `StateGraph<AgentState>`，注册节点和边，最后调用 `compile`。控制器调用服务执行编译后的图。

| 阶段 | 文件 | 输入与输出 |
| --- | --- | --- |
| NLU | `graph/NluNode.java` | 接收本轮消息，输出意图、摘要、情绪与实体 |
| DST | `graph/DstNode.java` | 读取检查点恢复的历史与槽位，合并本轮实体并增加轮次 |
| DPL | `graph/DplNode.java` | 根据智能体是否挂载知识或记忆生成路由决策 |
| 上下文 | `graph/ContextNode.java` | 查询当前智能体的知识和当前用户的记忆 |
| NLG | `graph/NlgNode.java` | 使用提示词、历史和上下文生成回复 |

## 状态如何传递

`AgentState` 是图运行过程的共享状态。节点实现 `NodeAction<AgentState>`，读取已有值并返回需要更新的 `Map`。图运行器将更新并入状态，再将结果传给后续节点。

本项目使用默认的覆盖更新方式。DST 和 NLG 先复制历史列表，再返回完整列表。DPL 每轮清空证据和记忆，避免上一次检索结果进入不需要检索的下一轮。

## 条件边如何工作

`GraphServiceImpl` 通过 `addConditionalEdges` 为 DPL 定义两条路由。DPL 输出 `route`，`ContextRoute` 读取该值。需要上下文时执行 `context` 节点，否则直接执行 NLG。

可以创建两个智能体，一个绑定知识库，另一个不绑定，然后分别对话。在控制台的检查点历史中比较是否经过 `context`。

## 检查点与多轮会话

`RedisGraphConfig` 使用官方 `RedisSaver`，并注入 Redisson 客户端。图编译时设置检查点保存器和 `releaseThread(false)`。

执行时，服务根据智能体 ID、用户标识与会话标识计算线程 ID，放进 `RunnableConfig`。同一个线程 ID 的后续请求会恢复之前的状态。不同用户、会话或智能体使用不同的线程 ID。

控制台通过 `getStateHistory` 展示节点名、下一个节点、检查点 ID 和状态。可以先发送“语言=中文”，再发送另一条消息，观察 DST 的轮次与保留的槽位。

## 模型适配器

`ModelAdapter` 定义统一的 `chat` 接口。DeepSeek、GLM、百炼分别实现适配器，公共父类负责 OpenAI 兼容 HTTP 请求。模型配置的密钥加密保存在 MySQL 中，模型名由智能体配置指定。

演示模式无需外网，适合先观察图。切换到真实模型后，NLU 和 NLG 会真正调用选定的模型服务商。

## 知识和记忆

文档先通过 Apache Tika 解析、预览和切片，发布后创建向量索引任务。百炼向量模型将切片转换为向量，保存在本项目命名空间的 Milvus 集合；检索默认召回最多 20 条，再由百炼重排序模型选择最相关的 5 条。文本降级、实际召回模式和原因均会记录。切片质量、问题表达、候选数量和模型本身都会影响结果。

记忆库通过规则配置事实、画像或技能。智能体以只读或读写方式挂载；读写挂载会在对话后创建加密输入的抽取任务。抽取只分析用户本轮原话，服务端校验结果是否有原文依据并过滤明显的凭据信息。已确认、未过期的记忆按库和实体标识召回；自定义实体字段从第三方请求的 `memoryEntities` 获取。单值画像的新值生效时会保留旧值的变更历史；事件改期、取消或完成时，只有目标唯一且来源时间有效才自动变更。可选语义检索将有效记忆的派生向量保存在本项目 MySQL，并在同一实体范围内排序。

## 可以继续学习的框架能力

当前主图演示状态、节点、普通边、条件边、编译、检查点和跨轮恢复。LangGraph4j 还支持子图、流式事件、并行分支和中断恢复。本项目没有将这些能力接入控制台，可继续阅读 [LangGraph4j 1.8 文档](https://langgraph4j.github.io/langgraph4j/1.8/) 并在独立示例中实验。

## 建议的调试顺序

1. 使用演示智能体发送两条消息，查看四个节点输出和检查点。
2. 添加知识文档、记忆条目，绑定到智能体，观察条件边进入上下文节点。
3. 使用不同用户标识发送相同问题，观察记忆隔离。
4. 配置模型密钥并切换模型，观察 NLU 与 NLG 的真实调用。
5. 重启后端，再使用相同智能体、用户和会话标识调用 API，观察 Redis 保存的状态是否恢复。

更多技术细节、知识分片与召回、记忆写入及实体身份示例参见 [架构与技术实现](architecture-and-internals.md)。
