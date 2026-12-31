<script>
import RouteDiagram from './graph/RouteDiagram.vue'
import { phases } from './graph/flow'
import GraphBasics from './GraphBasics.vue'
import RetrievalGuide from './knowledge/RetrievalGuide.vue'
export default {
  components: { GraphBasics, RouteDiagram, RetrievalGuide },
  data() { return { phases } },
  methods: {
    jump(id) {
      const section = document.getElementById(id)
      if (section) section.scrollIntoView({ behavior: 'smooth', block: 'start' })
    }
  }
}
</script>

<template>
  <div class="technical-guide">
    <h2>技术实现与原理</h2>
    <p>以下按一次请求的真实执行顺序说明。图节点、检索和记忆抽取均可在控制台对应页面检查；源码位置相对于 <code>backend/src/main/java/com/aic4j/</code>。</p>
    <GraphBasics />
    <nav><a href="#guide-graph" @click.prevent="jump('guide-graph')">图与节点</a><a href="#guide-checkpoint" @click.prevent="jump('guide-checkpoint')">会话与检查点</a><a href="#guide-knowledge" @click.prevent="jump('guide-knowledge')">知识库</a><a href="#entity" @click.prevent="jump('entity')">长期记忆</a><a href="#guide-model" @click.prevent="jump('guide-model')">模型与安全</a><a href="#guide-tenant" @click.prevent="jump('guide-tenant')">租户与权限</a><a href="#guide-try" @click.prevent="jump('guide-try')">动手验证</a></nav>

    <section id="guide-graph"><h3>1. 图编排与技术实现</h3>
      <RouteDiagram />
      <h4>每个节点如何处理状态</h4>
      <div v-for="phase in phases" :key="phase.title" class="node-docs">
        <strong>{{ phase.title }}</strong>
        <div v-for="node in phase.nodes" :key="node.id" class="node-row">
          <b>{{ node.title }} · {{ node.subtitle }}</b>
          <div><p>{{ node.purpose }}</p><small>观察项　{{ node.inspect }}</small></div>
        </div>
      </div>
      <h4>资源是怎样选出来的</h4>
      <p><code>NluNode</code> 对独立寒暄可生成 FAST_PATH。其余请求结合 <code>SemanticRoutePlanner</code> 生成结构化提议，优先使用模型工具调用，格式异常时允许 JSON 回退。<code>DplNode</code> 核对当前有权使用的资源。规划中的检索意图、候选技能和工具列表还须经过 <code>SkillNode</code> 的版本与资源约束。目录之外的工具不能仅凭提示词启用。</p>
      <p><code>DstNode</code> 默认携带最近 6 轮历史，窗口可设 0–30 轮。启用历史摘录可为超出窗口的内容保留有限上下文，0 轮时不使用。槽位只代表有限的会话信息，不能替代已经生效的用户画像。</p>
      <h4>为什么有的检索并行，有的必须串行</h4>
      <p><code>ContextNode</code> 按计划执行。独立检索由 <code>RetrievalDispatcher</code> 在有界工作池运行，各自接收租户、管理身份和标签范围快照，分支完成后再合并结果。资源拥堵、超时、无命中和未授权的处理不同。当检索依赖明确的资料名称时，先检查本轮与近期问题里用户明确说过的书名。只有一个候选时，按 USER_TITLE 核验授权版本。没有书名时可通过 MEMORY_FIRST 读取记忆再定位文档。若有多个候选或无法确认唯一资料，转入 Clarify 提问。</p>
      <p><code>ObservationNode</code> 根据检索状态和证据缺口决定 CONTINUE、RETRY 或 CLARIFY。单项查询未命中可换用原问题，混合查询仅在原话有合适主题时补查知识。相同查询不重复执行，最多补查一次。强制资源缺失或无法确定完整统计范围时先澄清，可选资源不足时仍可根据已有材料作答。</p>
      <p>排查时先看 <code>retrieval.executionMode</code> 与各分支。若所有挂载都没有实体标识，记忆状态为 MISSING_ENTITY_ID。定位资料时，MISSING 表示无匹配，AMBIGUOUS 表示资料不唯一，BLOCKED 表示知识分支缺少前置条件。无法从用户信息中安全拆分检索主题时，queryRestricted 为 true，NEEDS_TOPIC 提示补充主题。NO_HIT 表示已查但没有命中。超时或异常需排查服务，不能据此推断资料不存在。</p>
      <h4>工具和模型的执行边界</h4>
      <p><code>ToolNode</code> 准备实际操作。遇到待确认动作时，普通图在 Await 之后暂停。提交批准或取消后，从 Execute 恢复。若下一动作仍需批准，会再次暂停。结果未知或已取消时走 Clarify，不能让生成模型推测成功。</p>
      <p><code>ContextBuilderNode</code> 在默认估算 12000 Token 的输入预算内筛选知识、记忆和历史，分别记录预估占用。若裁剪后缺少必需证据，Build 返回 REQUIRED_MISSING 并转到 Clarify，请用户缩小范围。模型不会在缺少必要材料时继续生成。</p>
      <p><code>NlgNode</code> 生成草稿，<code>VerifierNode</code> 依据智能体设置决定是否参与。EVIDENCE 在有知识依据时校对，ALWAYS 对生成内容启用校对，OFF 跳过模型校对。演示模型和程序生成的澄清不需要模型复核。</p>
      <p><code>CommitNode</code> 提交澄清文本、通过校对的结果或无需校对的回答。校对失败时，普通回答仅提示校对不可用，不把原稿交给用户或语音合成。结构化技能校对或格式检查失败会报错。即使关闭校对，知识引用编号仍须校验。这样同一轮只追加一次最终回复。</p>
      <p>百炼兼容 SSE 把进度与正文分开。<code>event:progress</code> 只含请求标识和当前阶段，可显示“检索中”“生成中”“校对中”。知识回答先检查引用再发送完整正文。调试界面仅向获授权成员展示中间状态。</p>
    </section>

    <section id="guide-checkpoint"><h3>2. RedisSaver、会话与状态恢复</h3>
      <p><code>config/RedisGraphConfig.java</code> 通过 Redisson 创建 RedisSaver，编译图时传入检查点保存器。线程按租户、智能体 ID、用户身份和 sessionId 区分，控制台还会绑定当前管理账号。单步调试使用独立的运行编号、租户和账号。旧检查点不会在新的账号范围中自动合并。图流程调试页可查看真实检查点和节点状态。</p>
      <p>在“可视化单步调试”中选择智能体和实体，勾选 Observe 断点后开始。继续运行将停在待执行的 Observe 之前。刷新同一标签页后，页面按租户和账号找回运行编号，并向服务端核验检查点。再次继续时若发生补查，会在下一次 Observe 前重新暂停。点击执行路径中的两次 Context 可分别检查首查与补查。</p>
      <p>单步调试不执行真实外部工具和脚本，不写入普通对话的长期记忆。遇到过期检查点请先刷新，不能重复使用旧编号。普通对话若需要授权，在操作卡核对工具、目标、参数和截止时间后决定批准或取消。刷新后可在“普通对话与检查点”中重新核验待办。恢复不新增用户问题。</p>
      <p><b>检查点能保留多久？</b>新建普通会话默认保留 7 天，逐节点调试默认 24 小时，百炼兼容会话的检查点保留 61 分钟。每次写入会延长线程和当前快照的期限，旧快照按各自的写入时间过期。查看历史不会续期。升级前已永久保存的普通和调试线程维持原有策略。</p>
      <p>保留时间与智能体的短期记忆轮数分别控制存储时间和模型能看到的对话轮数。最新快照丢失而索引仍在时，恢复会停止。先核对待办与工具执行记录，避免从旧节点重复执行。检查点过期不会自动删除 MySQL 中的长期记忆。</p>
      <p>同一标签页仅记录断点、调试编号和核验待办所需的智能体、会话、用户及实体字段。页面不会持久化操作令牌。若确认请求超时，先按“刷新待办”核验状态。没有待办时应核对操作记录，不能自动补发写入。</p>
      <p>普通图使用 <code>requestId</code> 区分本轮提问。<code>TurnReceipts</code> 按会话和请求号查找短期加密回执，再核验内容与授权范围。<code>ToolOperationLedger</code> 单独记录具体动作，区分执行中、成功、取消、已过期和结果不明。二者分别处理请求重试与真实操作的重复执行风险。</p>
      <p>检查点保存的是图状态和近期对话；它不是长期记忆库。新建 sessionId 后，旧会话历史不会自动带入，但同一记忆库与同一 userId 的已生效长期记忆仍可被召回。清除检查点不会删除长期记忆，清除长期记忆也不会删除检查点。百炼兼容接口的会话一小时无请求后失效，检查点使用独立键并在稍后过期；控制台现有检查点不受影响。</p>
    </section>

    <section id="guide-knowledge"><h3>3. 知识库：解析、分片、召回与重排序</h3>
      <RetrievalGuide />
      <p><b>无边框表怎么恢复？</b>没有网格线时，用文字坐标寻找连续对齐的列，至少三列且连续多行才能形成候选。缺值保留列位置，折行按基线距离尝试续接。重复表头和可能跨页的记录只保留按页证据。截图仍走 OCR，不能直接视作可靠统计数据。</p>
      <div class="diagram">第三方用户令牌 → 租户、凭据及智能体 → 生效版本<br>
        全文授权 → 版本和标签过滤 → 语义召回及引用<br>
        限制行列 → 校验工作表和字段 → 行号区间过滤 → 明细投影或授权统计<br>
        变更权限 → 分离旧会话 → 下次查询重新核验</div>
      <p>选择“限制行列”后，该版本关闭全文召回。按凭据授权后，每个用户都只能访问同一批准范围内的列。原始行号含首尾，分组要单独授权。操作示例见“功能详解”。</p>
      <div class="diagram">上传或复用文件 → 后台任务 → 按文档、页面和区域自动路由<br>
        原生文本与标题 ／ 表格行列 ／ 本地图像 OCR → 来源块与检索分片 → 自动校验<br>
        草稿 → 向量索引与读回核对 → 人工发布版本 → 生效快照</div>
      <p><b>旧接口保存的正文什么时候能被检索？</b>目录接口新增文本时，先建文档元数据，再将正文切成草稿分片。检查并发布所需版本后才可召回。历史资料保留原有兼容读取方式，不能借编辑草稿的接口覆盖生效版本。</p>
      <p><b>如何自动分片？</b>系统按标题、段落、问答、列表和代码结构组织正文，长段优先按句末切分，保留所属父块。Excel 按工作表、原始行列和字段读取。CSV 以逗号分隔，支持引号和单元格内换行。单文件上限 32 MB，无需运营逐片检查。</p>
      <p><b>如何处理复杂版面？</b>本地 PDF SDK 读取阅读顺序和坐标。文字直接解析，图片区域交给本地 OCR，无可读内容的页尝试整页识别。来源不明、合并、跨页和图片表格不做强制拼接及全表统计。识别提示会随任务展示。</p>
      <div class="diagram">用户问题 → NLU 理解 → DST 会话状态 → DPL 校验资源并分流<br>
        资料问答 → 文档标签与凭据授权 → 向量与关键词召回 → 重排 → 父块证据<br>
        明确统计 → 版本与列授权 → 完整性检查 → 全表计算 → 结构化证据<br>
        可用证据与授权记忆 → Observe → Build → NLG → 按需 Verify → Commit</div>
      <p><b>为什么要分两条路径？</b>向量检索适合寻找相似内容，无法通过前五条命中推断总数。询问“状态为CANCEL的行数”时，只有一个授权版本中的字段可唯一匹配，才会计算已解析快照的全量结果。复杂条件可在“版本信息 → 表格查询”设置。</p>
      <p><b>新版本如何切换？</b>先建索引再发布。索引失败时保留旧版本，重试优先恢复确认过的进度。同一基线下有多个草稿时只接受第一个成功发布的版本。恢复旧版会重新读取历史原件并生成新草稿。</p>
      <p><b>对外怎么授权？</b>自动导入版本的全文召回和统计分别授权。只有统计需求时不要授予全文，防止原始行和标识符进入回答。更换版本后需要重新授权。</p>
      <p><b>完整条目与召回：</b>较长条目内部可有多个检索分片，每片携带标题和所属条目标识。召回并排序后按条目去重，在同一租户、知识库、文档与版本内回取条目全文；不会无条件拼接相邻片。旧版本没有关联时继续按原分片返回。模型输入预算不足时退回命中片段并提示，管理端可查看完整条目；OCR 和模型生成均可能出错，应对照原文。</p>
      <p><b>什么是向量？</b>向量模型把文字转成一组数字；本方案使用 1024 维，以便用向量相似度找到意思接近的内容。它不是原文，也不等于事实是否正确。文档分片和问题需要使用相互匹配的模型与维度，修改配置后应重新索引。</p>
      <p><b>什么是召回？</b>在已生效版本中，默认按向量语义和 BM25 关键词寻找候选，再用排名融合得到最多 20 条。向量分数默认低于 0.25 的候选不进入向量路；关键词匹配有助于保留专有名词和编号。默认阈值需结合模型及真实问题评测调整，候选数量是上限而非保证。</p>
      <p><b>什么是重排序？</b>启用重排序后，模型结合问题与候选正文重新判断相关性。默认低于 0.40 或距最高分超过 0.25 的结果不作为证据。通过筛选的候选按完整条目去重，默认最多返回 5 条。重排序失败时保留融合候选；向量召回失败且允许降级时使用 SQL 文本匹配，并返回原因。智能体图流程中的 Verify 默认对有知识依据的草稿再次调用模型校对原文，校对不保证完全准确，也会产生费用与延迟。新文档版本索引完成前旧版继续生效；导入新版本不会删除原文和旧版本。</p>
      <p>自动导入的草稿先异步建立索引，失败后可在导入记录中重试；可在知识库查看版本、分片、检索记录和问答效果。实现：<code>service/impl/knowledge/KnowledgeManagementServiceImpl.java</code>、<code>RetrievalModelServiceImpl.java</code>、<code>model/BailianRetrievalAdapter.java</code>。</p>
      <p><b>标签过滤：</b>在文档编辑中维护标签，百炼兼容请求可按知识库传入标签条件。系统先确定符合标签的文档及其发布版本，再进行向量和文本召回；同组标签满足一个即可，不同组都需满足。未命中时不扩大到其他文档；标签过滤本身不是权限控制。</p>
    </section>

    <section id="entity"><h3>4. 长期记忆：实体 ID、写入与读取</h3>
      <div class="diagram">记忆库 A + userId=用户甲 + 会话 1 → 写入长期记忆<br>记忆库 A + userId=用户甲 + 会话 2 → 读取同一份记忆<br>记忆库 A + userId=用户乙 → 独立记忆，不能读取用户甲的内容</div>
      <p><b>实体 ID 是什么？</b>由接入方提供的稳定标识，可以是 userId、客户 ID 等。标识按原文精确比较，大小写、重音和首尾空格不同即为不同实体，调用方应始终传入一致的值。第三方请求按接入方命名空间隔离；创建凭据时可明确选择共享已有接入方，以便跨智能体共享同一记忆库。轮换凭据保留命名空间，管理端仍保留历史未分命名空间的记录。</p>
      <p><b>如何写入？</b>智能体以“读写”方式挂载规则后，图完成一次回答，服务为当前用户原话创建加密的异步抽取任务。模型依据事实、画像或技能规则提取候选，服务校验原文依据并过滤明显凭据信息；按规则直接生效或等待确认。一次对话的各规则任务共享来源标识；任务支持重试，输入在 24 小时后过期清理。界面显示排队与完成状态，排队不代表记忆已写入。只读挂载不会创建抽取任务。</p>
      <p><b>如何保留偏好原意？</b>自动抽取的普通事实和用户画像保存本轮完整原话，避免从中截掉否定、程度或上下文；模型另行复核候选是否属于当前实体并符合规则；复核会增加一次模型调用，失败时任务重试，仍可能出现漏抽或错选字段。原话超过 1000 个 UTF-16 代码单元时不会截断保存；请在抽取任务和记忆详情中核对结果，避免在一条输入中混入无关或敏感内容。</p>
      <p><b>如何读取？</b>上下文节点先限定已挂载的库、规则和实体，再过滤状态、有效期和相关性。NLU 可从混合问题提炼个人记忆查询，避免书籍内容淹没用户偏好。语义检索在记忆库单独启用：向量初排最多 20 条，然后使用所选重排序模型进一步判断相关性，具体问题最多保留 5 条。未选择时，租户恰有一个重排序模型则自动使用；模型不可用会降级并显示原因。相关记忆会发送给模型，可能产生费用。记忆向量保存在 MySQL，与知识库 Milvus 索引分别配置。调试页面显示实际排序方式、分数、阈值和最终记忆。</p>
      <p><b>多人同时更新会怎样？</b>服务用 <code>MemoryWriteGuard</code> 按租户、记忆库和精确实体标识获取 Redisson 锁。编辑、迁移和抽取任务在同一范围内按顺序写入。事务提交或回滚后才释放。等待超过两秒会提示冲突，请刷新核对后再提交。</p>
      <p><b>记忆如何变化？</b>画像单值字段更新会保存旧值并标记“已替代”；普通提问只使用当前值，明确询问“以前”等历史时才可能召回旧值并标注其历史身份。事件可识别改期、取消和完成。对“那趟”等指代，系统可回看同一会话最近三条用户原话；跨会话仅在唯一事实规则及唯一计划事件时匹配。无法唯一确定时保留待关联状态，可由管理人员核对并选择同实体、同规则下的目标。事件按来源时间处理，较早事件晚到时重试待关联变更。规则的有效期与任务输入的 24 小时保留期不同。</p>
      <p><b>自定义来源：</b>控制台调试可选择挂载实体；百炼兼容调用可为每个库传独立实体 ID，同一会话不能中途切换。第三方服务端必须先验证用户并确定实体归属；API Key 本身不认证最终用户。若使用短期用户令牌，所有库实体必须与令牌用户一致。</p>
      <p>实现：<code>service/impl/memory/MemoryManagementServiceImpl.java</code>、<code>MemorySemanticServiceImpl.java</code>、<code>service/impl/memory/MemoryEvidence.java</code> 和记忆库 controller / mapper。</p>
    </section>

    <section id="guide-model"><h3>5. 模型配置、适配与数据安全</h3>
      <p>控制台支持 DeepSeek、GLM、百炼等模型以及兼容接口和自建网关。直连适配器与 Spring AI 共用图状态、检索和确认流程，详见“模型与工具”。百炼检索通过 DashScope SDK 调用，其他向量与重排序模型按各自协议适配。DeepSeek OCR、ASR、TTS 使用独立工具接口，也可单独配置和测试。知识库导入由服务端自动选择本地解析与本地 OCR。</p>
      <p>智能体可选择三段式语音：浏览器经用户授权录制麦克风，编码为单声道 16 kHz PCM WAV；后端调用 ASR 识别，文字进入相同对话图，再调用 TTS 生成 WAV 并由浏览器播放。当前为整段录音识别，不是实时流式语音。声音使用系统当前的麦克风和扬声器设置。</p>
      <p>数据库中配置的对话模型默认最多生成 2048 token，可通过服务端配置 <code>app.models.max-output-tokens</code> 调整；厂商返回长度截断时回答会提示可能未完成。知识和记忆会被提示为参考数据，但仍需结合网关权限和模型输出校验防范提示注入。</p>
      <p>模型密钥和向量库凭据使用 AES-GCM 加密保存在 MySQL，服务端接口不回显密钥；主密钥文件 <code>backend/data/master.key</code> 须安全备份，丢失后无法解密已有配置。第三方凭据仅创建时显示，数据库保存哈希。具体接入请求和部署边界见“第三方接入”。</p>
      <p>第三方附件按会话加密保存于 Redis，并在一小时后过期；图片只发送给支持视觉的模型，长文件根据问题选取部分摘录。模型只能提出当前身份获准使用的工具。平台检查目录版本、挂载、授权和 JSON Schema 后，请本人逐项确认，再由服务端调用固定地址。</p>
    </section>

    <section id="guide-tenant"><h3>6. 租户、登录和历史迁移</h3>
      <p>平台账号固定平台管理范围，不能切换到租户业务工作区；租户账号固定所属租户。平台管理租户、管理员和权限上限，租户管理员管理本租户资源、角色与普通成员。角色的菜单和接口权限分别配置，服务端逐次校验并即时应用撤权。密码修改、账号停用或租户停用会使相应会话失效。</p>
      <p>MyBatis-Plus 为业务表读写追加租户条件；百炼兼容接口按接入凭据校验租户和智能体，实体由可信第三方服务端确定。用户令牌接口额外绑定用户，并校验记忆库和规则。Redis 会话、知识索引、上传预览及后台任务同样以可信租户范围执行。租户须配置自己的模型密钥；服务地址须在平台允许的主机列表中。</p>
      <p>原有内容保存在 <b>aiLanggraph</b> 租户。历史记忆未自动归属第三方：平台管理员在平台工作区的“历史记忆归属”逐条选定目标，预览后确认复制。原记录、事件和历史保留；冲突或源内容变化时拒绝覆盖，向量索引由目标租户重新生成。</p>
      <p>平台凭据只认证接入方；最终用户与实体 ID 的归属仍由接入方验证。同租户知识或记忆查看权限覆盖对应资源，并非逐条终端用户授权。上线时还需 HTTPS、网络访问控制、限流和审计。</p>
    </section>

    <section id="guide-try"><h3>7. 建议按此顺序验证</h3><ol>
      <li>在模型配置中测试对话、向量和重排序模型，在知识库配置向量数据库。</li>
      <li>上传文件，在导入记录中等待索引成功，再发布版本。可在「检索调试」核对原文，或查看表格统计。</li>
      <li>创建记忆规则，在智能体配置中绑定知识库并以读写方式挂载记忆库，实体字段填写 userId。</li>
      <li>以 userId=甲 发送明确的个人偏好，等待抽取任务完成；新建会话继续用甲提问，再切换 userId=乙 验证隔离。</li>
      <li>在图流程调试中查看实际执行路径、检索时间轴、模型请求与检查点；第三方服务端验证用户后签发用户令牌，再使用令牌调用相同智能体。</li>
    </ol><p>阅读源码时从 <code>GraphController</code> 或 <code>OpenChatController</code> 进入 <code>GraphServiceImpl.run</code>，再看 <code>ConversationGraph.compile</code> 的节点与条件边。<code>DebugNode</code> 汇总每步耗时、实际模型请求与用量。单步图还记录输入、输出和变化字段。</p></section>
  </div>
</template>

<style scoped>
.node-docs{border:1px solid #e0e8f4;border-radius:8px;overflow:hidden;margin:12px 0 16px}
.node-docs>strong{display:block;padding:10px 15px;color:#244e93;background:#f1f6ff;font-size:14px}
.node-row{display:grid;grid-template-columns:190px minmax(0,1fr);gap:8px 16px;padding:12px 15px;border-top:1px solid #edf2f8}
.node-row b{color:#243c5b}.node-row p{margin:0}.node-row small{display:block;margin-top:5px;overflow-wrap:anywhere;color:#4b6b96;font-size:12px}
@media(max-width:930px){.node-row{grid-template-columns:1fr}}

.technical-guide{color:#536980;font-size:14px;line-height:1.85}.technical-guide h2{color:#182840;margin-top:34px}.technical-guide h3{color:#233c5b;margin:32px 0 12px}.technical-guide section{scroll-margin-top:20px}.technical-guide p{margin:10px 0}.technical-guide nav{display:flex;gap:14px;flex-wrap:wrap;margin:16px 0}.technical-guide nav a{color:#2464dc}.diagram{white-space:pre-wrap;overflow:auto;background:#f2f7ff;border:1px solid #d6e5fb;border-radius:8px;padding:16px;color:#23466f;font-family:monospace;line-height:1.9}.technical-guide li{margin:6px 0}.technical-guide code{color:#2354a2;overflow-wrap:anywhere}
</style>
