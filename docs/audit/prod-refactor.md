# AI 中台代码重构审计报告

| 项目 | 结论 |
| --- | --- |
| 审计日期与分支 | 2026-12-31，`prod` |
| 本轮结论 | 源码可进入人工审阅。后端打包、173 个单元测试、5 个导航测试、控制台及离线文档浏览器回归通过。真实部署验收仍待进行。 |
| 远端基线 | `main` 的 `2cec85db71b7f23903ca791e2645a2afc6139ecd`。本轮按指定流程单独创建 `prod`，未合并到 `main`，未创建发布标签。 |
| 实际重构基线 | `1b856d0b5f2cbbead275a448b16e01d9039a9c42`。纳入当前工作区的 120 个已跟踪变更和 31 个关联新文件。排除历史运行报告、凭据和构建产物。 |
| 最终受测代码 | `4cd73c6`。相对实际重构基线，后端源码、前端源码和前端测试合计 128 个文件发生变化，含移动及测试。 |
| 审计依据 | [三份开发规范及校验值](../standards/README.md) ● [接口清单](../接口回归清单.md) ● [接入与验收说明](../接入改造与回归验收.md) |

**审阅建议**　先执行 `git diff 1b856d0 4cd73c6 --stat` 查看本轮优化，再单独对比 `git diff 2cec85d 1b856d0` 审核原工作区带入的模型、工具、权限、脚本和 SQL。两段变更的部署要求不同。

## 一、问题、改动和验收依据

| 发现 | 处置 | 核对入口 |
| --- | --- | --- |
| 65 个实现和辅助文件平铺，领域边界难以辨认 | 按职责分包，同步移动包内测试及源码链接。调度器改为依赖服务接口，任务枚举替代字符串分支 | `df49a21`、`03449de`，[调度测试](../../backend/src/test/java/com/aic4j/config/TenantScheduledJobsTest.java) |
| 图入口存在四层私有转发，调试、问答和恢复所需的配置难以核对 | [图服务](../../backend/src/main/java/com/aic4j/service/impl/conversation/GraphServiceImpl.java) 保留锁、回执与断点处理。[输入组装](../../backend/src/main/java/com/aic4j/service/impl/conversation/GraphInputAssembler.java) 重读配置和授权。保留外部方法签名，旧工具布尔标志不能代替一次性审批凭据 | `c92cb7f`，[输入测试](../../backend/src/test/java/com/aic4j/service/impl/conversation/GraphInputAssemblerTest.java) |
| 检查点和记忆读写分别判断实体优先级 | 共用 [MemoryEntityId.resolve](../../backend/src/main/java/com/aic4j/service/impl/memory/MemoryEntityId.java)。先按库取值，再读挂载字段。仅内置用户字段允许回退，指定库为空或自定义字段缺失时跳过该库 | [实体边界测试](../../backend/src/test/java/com/aic4j/service/impl/memory/MemoryEntityIdTest.java) |
| 记忆召回先逐条查询详情与事件，排序后再读一次 | [召回服务](../../backend/src/main/java/com/aic4j/service/impl/memory/MemoryRecall.java) 先筛选库和主体，再按 500 个主键一批查询。事件单独查，画像规则仅在一次挂载内复用。具体问题最多 5 条，概览问题按类型平衡后最多 20 条 | `185e4ab`，[5,000 条样本及状态测试](../../backend/src/test/java/com/aic4j/service/impl/memory/MemoryRecallTest.java) |
| 抽取和语义复核与事务写入混在一起，测试需要构造整个记忆管理服务 | [抽取组件](../../backend/src/main/java/com/aic4j/service/impl/memory/MemoryEvidenceExtractor.java) 集中校验回复长度、数组、复核结果数量和类型。复核异常交给任务失败流程，事件仍按独立规则处理 | `7b12c20`，[抽取与复核测试](../../backend/src/test/java/com/aic4j/service/impl/memory/MemoryStatementReviewTest.java) |
| BM25 和向量召回分别拼装来源，向量命中后可能遇到下线版本或错误归属 | [双路查询](../../backend/src/main/java/com/aic4j/service/impl/knowledge/KnowledgeSearch.java) 共用授权范围判断和引用结构。向量回表后核实知识库、文档、版本、分片关系及发布索引状态。显式空授权不请求向量模型 | `c277070`，[授权和引用测试](../../backend/src/test/java/com/aic4j/service/impl/knowledge/KnowledgeSearchTest.java) |
| 索引处理同时承担领取、续约、向量写入、重试和版本发布，失效任务更新可能覆盖新领取状态 | [索引处理器](../../backend/src/main/java/com/aic4j/service/impl/knowledge/KnowledgeIndexWorker.java) 按步骤处理，废弃旧任务时要求数据库状态仍为 PENDING。逐个核验分片连续性，检查向量条数，切换版本保留原事务边界 | `f277aac`，[领取、恢复、成功与隔离测试](../../backend/src/test/java/com/aic4j/service/impl/knowledge/KnowledgeIndexWorkerTest.java) |
| 登录后默认页、地址直达与组件跳转的菜单校验不集中 | [导航规则](../../frontend/src/shell/navigation.js) 按主体范围处理菜单、首屏和直达地址。[会话模块](../../frontend/src/shell/session.js) 集中处理身份缓存。工具页按钮原有权限检查保留，内部跳转增加统一校验，接口继续由服务端鉴权 | `3171d29`、`4cd73c6`，[导航测试](../../frontend/tests/navigation.test.mjs) |

## 二、目录与调用路径

`com.aic4j` 保持 Controller → Service 接口 → Service 实现 → MyBatis-Plus Mapper。LangGraph4j 节点仍在 `graph`，供应商适配器仍在 `model`。下表只统计 [service/impl](../../backend/src/main/java/com/aic4j/service/impl) 下的 Java 文件。

| 子目录 | 文件数 | 主要职责 |
| --- | ---: | --- |
| access | 8 | 管理登录、凭据、主体与权限 |
| agent | 2 | 智能体选项和资源管理 |
| conversation | 3 | 图入口、初始状态、请求回执 |
| knowledge | 24 | 解析、预览、版本、授权、索引与检索 |
| memory | 15 | 实体绑定、记忆召回、事件关联、证据抽取与迁移 |
| model | 4 | 模型配置、服务调用、健康状态 |
| outbound | 1 | 实例与租户的出站并发限制 |
| retrieval | 1 | 知识与记忆的相关性阈值 |
| skill | 5 | 技能生命周期、执行与评测 |
| tool | 10 | 工具目录、连接、授权及动作执行 |

```mermaid
flowchart LR
    A[控制台或第三方入口] --> B[身份与权限检查]
    B --> C[GraphServiceImpl]
    C --> D[GraphInputAssembler]
    D --> E[LangGraph4j 对话图]
    D --> F[MemoryEntityId]
    E -->|按计划检索| G[KnowledgeSearch]
    E -->|按计划召回| H[MemoryRecall]
    H --> F
    E -->|允许写入时入队| I[记忆抽取任务]
    I --> J[MemoryEvidenceExtractor]
    J --> K[证据校验与事务写入]
    L[知识导入与版本管理] --> M[KnowledgeIndexWorker]
    M -->|版本可见后| G
```

以上图示聚焦本次调整的关系。断点、工具确认及规划分支的完整行为见 [平台架构](../architecture-and-internals.md)。

| 核心类 | 原行数 | 现行数 | 分离的职责 |
| --- | ---: | ---: | --- |
| GraphServiceImpl | 1,251 | 850 | 请求组装、实体绑定，移除重复转发 |
| KnowledgeManagementServiceImpl | 2,734 | 2,156 | 双路查询、索引执行、默认配置 |
| MemoryManagementServiceImpl | 2,757 | 2,400 | 召回、结果选择、证据抽取和复核 |

行数含注释和空行。单个服务的阅读范围缩小，新组件、中文注释和回归测试增加了总行数。仍有两个管理服务超过两千行。

## 三、回归结果与证据边界

| 验证项 | 本轮结果 | 解释 |
| --- | --- | --- |
| 后端基线 | 153 项通过 | 在叠加的原工作区源码上先建立对照 |
| 后端最终构建 | 41 个测试类，173 项通过，0 失败、0 错误、0 跳过 | 预先排除了 13 个需要外部环境的测试类。Maven clean package 生成 Spring Boot JAR，检查包内有 31 个服务实现，无本机 application.yml 或 master.key |
| 查询次数 | 5,000 条事实样本触发 10 次详情批查和 0 次事件查询 | Mockito 记录 Mapper 调用，未实测网络、SQL 耗时或吞吐。画像规则读取、语义排序和正文查询另计 |
| 前端 | 5 个导航测试通过，Vite 生产构建通过 | 核对平台、租户、仅文档、无菜单、异常身份与记忆库直达 |
| 浏览器 | 控制台 11 组检查及离线文档 4 组检查通过 | Playwright 使用本地 Chrome，控制台拦截 HTTP 并使用测试数据，离线文档覆盖 1440 和 390 像素。语音为模拟输入 |
| 接口兼容 | 33 个控制器，静态识别 214 个方法与路径组合 | 相对工作区基线仅 GraphController 调整请求构造，其映射注解不变。现有接口清单的历史结果不能充当本次实时调用证据 |
| 仓库与规范 | Git 差异空白检查通过。Java 文本扫描未发现 Lambda 或方法引用，旧实现类包引用已更新 | 本轮没有执行数据库升级、Docker 操作、真实模型请求或生产部署。三份 PDF 已核对标题、页数和 Git 对象内容 |

### 复验命令

从仓库根目录运行，后端使用 JDK 17 和 Maven，前端需要 Node.js 及 npm。浏览器用例要求 Node 能解析 Playwright，并能找到 Chromium 或设置 `CHROME_PATH`。下列筛选条件用于复现本次离线范围，后续新增测试仍需核对外部依赖。

```powershell
Push-Location backend
$tests = (Get-ChildItem src/test/java -Recurse -Filter '*Test.java' |
    Where-Object { -not (Select-String -LiteralPath $_.FullName -Quiet -Pattern 'SpringBootTest|EnabledIf|DataSource|System.getenv|SpringApplication') } |
    ForEach-Object { $_.BaseName }) -join ','
mvn -B "-Dtest=$tests" clean package
Pop-Location

Push-Location frontend
npm ci --no-audit --no-fund
node --test tests/navigation.test.mjs
npm run build
node scripts/export-flow.mjs
node tests/flow-preview.cjs
node tests/graph-regression.cjs
Pop-Location
```

## 四、未验证项与上线前检查

1. **存量库升级与启动。** 源码基线已带入五张模型路由及工具授权相关表和配置示例。重构阶段未新增 SQL。上线前需在隔离环境按 [数据库说明](../../database/mysql/README.md) 验证空库和存量升级，核对 [配置样例](../../backend/src/main/resources/application-example.yml) 的限流、模型和出站主机设置。禁止把本机密钥、访问口令或运行日志放入仓库。
2. **中间件联调。** 仍需在隔离 MySQL、Redis 和向量库验证租户条件、记忆批量查询、并发审批、索引租约交接与旧检查点恢复。尤其要验证索引回表期间版本下线，以及实体在排序期间被删除或修改。单轮详情快照仅限当前挂载，不提供跨系统强一致性保证。
3. **真实模型与负载。** 本轮没有测真实召回质量、付费模型表现、大文件峰值内存或 P95。建议使用同一组已脱敏文档和问题，分别记录命中率、重排结果、查询数和耗时。文本召回仍会构建内存语料，超大知识库需要单独压测。
4. **可维护性。** 记忆事件归并和知识版本管理仍较长。后续按独立事务边界逐块提取，补充真实并发测试。技能、沙箱及部分兼容服务仍有泛化注释，旧测试使用的部分 Spring 模拟注解有弃用警告。本轮只核对和改写涉及的流程。
5. **兼容与回退。** 外部 HTTP 路径保持原有声明。若仓库外的 Java 代码通过原实现类全名或反射加载，需要切换到服务接口或更新包路径。仅回退此次结构改造时，以 `1b856d0` 的源码在隔离环境重新构建验证，保留原工作区功能。代码回退不会撤销任何已经独立执行的数据库变更。
