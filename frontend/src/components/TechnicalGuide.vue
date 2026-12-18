<script>
import GraphBasics from './GraphBasics.vue'
export default {
  components: { GraphBasics },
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
    <nav><a href="#guide-graph" @click.prevent="jump('guide-graph')">图与节点</a><a href="#guide-checkpoint" @click.prevent="jump('guide-checkpoint')">会话与检查点</a><a href="#guide-knowledge" @click.prevent="jump('guide-knowledge')">知识库</a><a href="#entity" @click.prevent="jump('entity')">长期记忆</a><a href="#guide-model" @click.prevent="jump('guide-model')">模型与安全</a><a href="#guide-try" @click.prevent="jump('guide-try')">动手验证</a></nav>

    <section id="guide-graph"><h3>1. 图编排与四个节点</h3>
      <p><b>为什么拆成四步？</b>把用户理解、会话状态、处理策略、回答生成分别放在节点，可以逐步查看输入输出、定位错误、独立调整路由或模型。LangGraph4j 把节点、共享状态和条件边明确组织起来；它不会自动保证模型回答正确。</p>
      <div class="diagram">START → NLU → DST → DPL ┬─ DIRECT ─────────────→ NLG → END<br>　　　　　　　　　　　　 └─ CONTEXT → 知识和记忆读取 → NLG</div>
      <p><b>NLU（自然语言理解）：</b>读取本轮 message 和允许使用的最近历史，返回意图、摘要、实体以及用于检索的独立问题。追问时尝试消解“它、那次”等指代；最多参考最近三轮，短期记忆为 0 时不读旧历史。模型输出无法解析时使用本地规则；检索问题最长 2000 字符。</p>
      <p><b>DST（对话状态跟踪）：</b>从检查点恢复历史和每轮实体，按智能体配置保留最近 0–30 轮用户及助手消息，再加入本轮消息并合并槽位。0 轮表示只使用当前输入。发送“语言=中文”，再发第二条消息，可在 DST 结果中观察槽位。</p>
      <p><b>DPL（对话策略规划）：</b>根据智能体是否配置知识或记忆选择路径。都没有时直接生成；任一存在时先运行上下文节点。当前是基于配置的轻量规则，不是模型自动规划或工具调用。每轮清除上一轮证据，避免错误沿用。</p>
      <p><b>上下文节点：</b>使用 NLU 的检索问题召回已生效知识，并按记忆库和实体 ID 读取相关长期记忆，返回 evidence、memories 和检索状态。<b>NLG（自然语言生成）：</b>组合提示词、历史、槽位、证据与记忆；检索失败时明确告知模型，知识内容只作为数据。历史输入最多 24000 字符，优先保留最近消息。</p>
      <p><b>框架对应关系：</b><code>GraphServiceImpl</code> 创建 <code>StateGraph&lt;AgentState&gt;</code>，节点实现 <code>NodeAction</code> 并返回状态更新；普通边顺序执行，<code>addConditionalEdges</code> 根据 DPL 路由，编译后使用 <code>invoke</code> 运行。四个节点分别在 <code>graph/NluNode.java</code>、<code>DstNode.java</code>、<code>DplNode.java</code>、<code>NlgNode.java</code>，检索在 <code>ContextNode.java</code>。</p>
    </section>

    <section id="guide-checkpoint"><h3>2. RedisSaver、会话与状态恢复</h3>
      <p><code>config/RedisGraphConfig.java</code> 通过 Redisson 创建 RedisSaver，编译图时传入检查点保存器。每个线程 ID 由智能体 ID、userId 和 sessionId 计算；三者相同恢复同一会话，任一变化产生独立会话。图流程调试页可查看真实检查点和节点状态。</p>
      <p>检查点保存的是图状态和近期对话；它不是长期记忆库。新建 sessionId 后，旧会话历史不会自动带入，但同一记忆库与同一 userId 的已生效长期记忆仍可被召回。清除检查点不会删除长期记忆，清除长期记忆也不会删除检查点。</p>
    </section>

    <section id="guide-knowledge"><h3>3. 知识库：解析、分片、召回与重排序</h3>
      <div class="diagram">上传文件 → Tika 解析 → 分片 → 创建版本 / 发布 → 生成 1024 维向量 → Milvus 建索引<br>用户提问 → 问题向量化 → 向量召回最多 20 条 → 重排序 → 选择最多 5 条 → NLG</div>
      <p><b>什么是分片？</b>把长文切成可检索的小段。自动策略优先保留章节、问答、表格和列表，超长内容按自然边界拆分；自定义策略按长度切分并允许重叠。默认最大 500 字符、重叠参数 20 字符，可在上传时调整。分片保留章节和类型信息，单文件上限 32 MB。</p>
      <p><b>什么是向量？</b>向量模型把文字转成一组数字；本方案使用 1024 维，以便用向量相似度找到意思接近的内容。它不是原文，也不等于事实是否正确。文档分片和问题需要使用相互匹配的模型与维度，修改配置后应重新索引。</p>
      <p><b>什么是召回？</b>先用问题向量在已发布版本的 Milvus 索引中筛选候选段。默认最多 20 条是候选上限，并不保证一定有 20 条；候选太少可能漏掉相关内容，太多会增加后续开销。</p>
      <p><b>什么是重排序？</b>重排序模型结合问题与每条候选重新判断相关性，默认保留最多 5 条作为回答证据。重排序失败时保留向量候选；向量召回失败且允许降级时使用 SQL 文本匹配，并返回原因。文本匹配不是语义检索。新文档版本索引完成前，旧版继续生效；首次发布无旧版时可按配置使用文本降级。</p>
      <p>发布后的索引任务异步执行，失败后可在处理任务中重试；可在知识库查看版本、分片、召回记录和问答效果。实现：<code>service/impl/KnowledgeManagementServiceImpl.java</code>、<code>RetrievalModelServiceImpl.java</code>、<code>model/BailianRetrievalAdapter.java</code>。</p>
    </section>

    <section id="entity"><h3>4. 长期记忆：实体 ID、写入与读取</h3>
      <div class="diagram">记忆库 A + userId=用户甲 + 会话 1 → 写入长期记忆<br>记忆库 A + userId=用户甲 + 会话 2 → 读取同一份记忆<br>记忆库 A + userId=用户乙 → 独立记忆，不能读取用户甲的内容</div>
      <p><b>实体 ID 是什么？</b>由接入方提供的稳定标识，可以是 userId、客户 ID 等。第三方请求按接入方命名空间隔离；创建凭据时可明确选择共享已有接入方，以便跨智能体共享同一记忆库。轮换凭据保留命名空间，管理端仍保留历史未分命名空间的记录。</p>
      <p><b>如何写入？</b>智能体以“读写”方式挂载规则后，图完成一次回答，服务为当前用户原话创建加密的异步抽取任务。模型依据事实、画像或技能规则提取候选，服务校验原文依据并过滤明显凭据信息；按规则直接生效或等待确认。任务支持重试，输入在 24 小时后过期清理。只读挂载不会创建抽取任务。</p>
      <p><b>如何读取？</b>上下文节点先限定已挂载的库、规则和实体，再过滤状态、有效期和相关性。语义分数默认最低 0.30，缺失向量时对相应条目使用文本匹配；明确要求回顾用户记忆时可返回概览。记忆向量保存在本项目 MySQL，与知识库的 Milvus 索引分别配置。调试页面显示候选、过滤数量和最终进入 NLG 的记忆。</p>
      <p><b>记忆如何变化？</b>画像单值字段更新会保存旧值历史；事件可识别改期、取消和完成。对“那趟”等指代，系统可回看同一会话最近三条用户原话；跨会话仅在唯一事实规则及唯一计划事件时匹配。无法唯一确定时保留待关联状态，可由管理人员核对并选择同实体、同规则下的目标。事件按来源时间处理，较早事件晚到时重试待关联变更。规则的有效期与任务输入的 24 小时保留期不同。</p>
      <p><b>自定义来源：</b>挂载字段为 <code>userId</code> 时使用请求中的 userId；也可通过 <code>memoryEntities.userId</code> 指定。若字段为 <code>customerId</code>，须传 <code>memoryEntities.customerId</code>。同一会话的实体绑定不能中途切换；变更时新建会话。只有会话中的挂载指向唯一实体时，抽取任务才使用最近原话解析事件指代。</p>
      <p>实现：<code>service/impl/MemoryManagementServiceImpl.java</code>、<code>MemorySemanticServiceImpl.java</code>、<code>service/impl/MemoryEvidence.java</code> 和记忆库 controller / mapper。</p>
    </section>

    <section id="guide-model"><h3>5. 模型配置、适配与数据安全</h3>
      <p>控制台可配置和测试 DeepSeek、GLM、百炼对话模型；百炼向量与重排序模型通过 DashScope SDK 适配。DeepSeek OCR、ASR、TTS 使用独立工具接口，也可单独配置和测试。上传文档可选择本地解析或 OCR；OCR 按页识别，识别不完整时会报错。</p>
      <p>智能体可选择三段式语音：浏览器经用户授权录制麦克风，编码为单声道 16 kHz PCM WAV；后端调用 ASR 识别，文字进入相同对话图，再调用 TTS 生成 WAV 并由浏览器播放。当前为整段录音识别，不是实时流式语音。声音使用系统当前的麦克风和扬声器设置。</p>
      <p>数据库中配置的对话模型默认最多生成 2048 token，可通过服务端配置 <code>app.models.max-output-tokens</code> 调整；厂商返回长度截断时回答会提示可能未完成。知识和记忆会被提示为参考数据，但仍需结合网关权限和模型输出校验防范提示注入。</p>
      <p>模型密钥和向量库凭据使用 AES-GCM 加密保存在 MySQL，服务端接口不回显密钥；主密钥文件 <code>backend/data/master.key</code> 须安全备份，丢失后无法解密已有配置。第三方凭据仅创建时显示，数据库保存哈希。具体接入请求和部署边界见“第三方接入”。</p>
    </section>

    <section id="guide-try"><h3>6. 建议按此顺序验证</h3><ol>
      <li>在模型配置中测试对话、向量和重排序模型，在知识库配置向量数据库。</li>
      <li>上传文档，查看分片，创建并发布版本，等待索引成功；在召回页检查候选、分数和重排序结果。</li>
      <li>创建记忆规则，在智能体配置中绑定知识库并以读写方式挂载记忆库，实体字段填写 userId。</li>
      <li>以 userId=甲 发送明确的个人偏好，等待抽取任务完成；新建会话继续用甲提问，再切换 userId=乙 验证隔离。</li>
      <li>在图流程调试中查看四个节点、证据和检查点；使用第三方接入凭据调用相同智能体。</li>
    </ol><p>完整代码阅读路径和技术边界见项目 <code>docs/langgraph4j-guide.md</code> 和 <code>docs/architecture-and-internals.md</code>。</p></section>
  </div>
</template>

<style scoped>
.technical-guide{color:#536980;font-size:14px;line-height:1.85}.technical-guide h2{color:#182840;margin-top:34px}.technical-guide h3{color:#233c5b;margin:32px 0 12px}.technical-guide section{scroll-margin-top:20px}.technical-guide p{margin:10px 0}.technical-guide nav{display:flex;gap:14px;flex-wrap:wrap;margin:16px 0}.technical-guide nav a{color:#2464dc}.diagram{white-space:pre-wrap;overflow:auto;background:#f2f7ff;border:1px solid #d6e5fb;border-radius:8px;padding:16px;color:#23466f;font-family:monospace;line-height:1.9}.technical-guide li{margin:6px 0}.technical-guide code{color:#2354a2;overflow-wrap:anywhere}
</style>
