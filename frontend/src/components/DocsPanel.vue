<script>
import { request, jsonRequest } from '../api'
import TechnicalGuide from './TechnicalGuide.vue'

/** 平台说明与第三方接入凭据管理。 */
export default {
  components: { TechnicalGuide },
  data() { return { tab: 'guide', agents: [], keys: [], form: { name: '', agentId: '', scopeKeyId: '' }, issued: '', error: '', notice: '' } },
  computed: { activeKeys() { return this.keys.filter(function (row) { return row.enabled }) } },
  async mounted() {
    await this.refresh(); await this.$nextTick()
    const parts = window.location.hash.split('#')
    const target = parts.length > 2 ? document.getElementById(parts[2]) : null
    if (target) target.scrollIntoView({ block: 'start' })
  },
  methods: {
    async refresh() {
      try { const results = await Promise.all([request('/catalog/agents'), request('/access-keys')]); this.agents = results[0]; this.keys = results[1] }
      catch (error) { this.error = error.message }
    },
    async createKey() {
      try {
        const payload = { name: this.form.name, agentId: Number(this.form.agentId) }
        if (this.form.scopeKeyId) payload.scopeKeyId = Number(this.form.scopeKeyId)
        const result = await request('/access-keys', jsonRequest('POST', payload))
        this.issued = result.token; this.form.name = ''; this.form.scopeKeyId = ''; this.error = ''; await this.refresh()
      } catch (error) { this.error = error.message }
    },
    async revoke(row) {
      if (!window.confirm('停用后，使用该凭据的第三方将无法继续调用。确认停用？')) return
      try { await request('/access-keys/' + row.id, { method: 'DELETE' }); await this.refresh(); this.notice = '接入凭据已停用。' }
      catch (error) { this.error = error.message }
    },
    async rotate(row) {
      if (!window.confirm('轮换后旧凭据立即失效，新凭据仍使用原来的实体命名空间。确认轮换？')) return
      try { const result = await request('/access-keys/' + row.id + '/rotate', { method: 'POST' }); this.issued = result.token; this.notice = '凭据已轮换，请立即保存新凭据。'; this.error = ''; await this.refresh() }
      catch (error) { this.error = error.message }
    },
    async copyToken() {
      try { await navigator.clipboard.writeText(this.issued); this.notice = '凭据已复制。' }
      catch (error) { this.error = '复制失败，请手动复制。' }
    }
  }
}
</script>

<template>
  <div class="docs">
    <div class="page-heading"><div><div class="eyebrow">AI 能力服务</div><h1>使用文档</h1><p>了解平台架构、知识检索和第三方接入方式。文档随平台功能持续更新。</p></div></div>
    <div class="tabs"><button :class="{ selected: tab === 'guide' }" @click="tab = 'guide'">平台架构</button><button :class="{ selected: tab === 'access' }" @click="tab = 'access'">第三方接入</button></div>
    <section v-if="tab === 'guide'" id="start" class="card docs-card">
      <h2>整体架构</h2><p class="lead">统一接收用户请求，按图流程处理对话，并按智能体配置调用模型、知识与记忆。</p>
      <div class="architecture" role="img" aria-label="第三方请求进入 LangGraph4j 对话图，依次经过 NLU、DST、DPL、NLG，并连接模型、知识库、记忆库和 Redis 检查点。">
        <div class="architecture-entry">第三方应用 / 控制台</div><div class="arch-down">↓</div>
        <div class="architecture-graph"><div class="arch-title">LangGraph4j 对话图</div><div class="arch-nodes">
          <div><b>NLU</b><span>理解输入</span></div><i>→</i><div><b>DST</b><span>维护状态</span></div><i>→</i><div><b>DPL</b><span>选择处理路径</span></div><i>→</i><div><b>NLG</b><span>生成回答</span></div>
        </div></div><div class="arch-down">↓</div><div class="arch-resources"><div>模型适配器<br><small>DeepSeek / GLM / 百炼</small></div><div>知识库<br><small>向量召回 / 重排序</small></div><div>记忆库<br><small>规则 / 抽取 / 召回</small></div><div>RedisSaver<br><small>会话检查点</small></div></div>
      </div>
      <h2>四个阶段分别做什么</h2>
      <div class="explain-grid"><article><b>NLU · 自然语言理解</b><p>识别当前消息的意图、摘要和用户明确给出的信息，为后续处理提供结构化输入。</p></article><article><b>DST · 对话状态跟踪</b><p>将本轮信息合并到会话状态和历史，使用检查点恢复同一用户、同一会话的上下文。</p></article><article><b>DPL · 对话策略规划</b><p>根据智能体是否绑定知识库或记忆库选择处理路径；有上下文时先检索，再交给生成节点。</p></article><article><b>NLG · 自然语言生成</b><p>将提示词、对话状态、检索证据和记忆交给配置的模型，生成最终回答。</p></article></div>
      <h2>为什么采用这套结构</h2><p class="body-copy">把理解、状态、策略和生成拆开，便于观察每一步的输入输出，定位错误，也便于单独替换模型和调整检索策略。LangGraph4j 将节点、条件边和共享状态显式组织成图；RedisSaver 将执行检查点保存到 Redis，使会话能够按标识恢复。当前策略是轻量实现，复杂意图路由或人工审批可以在图中继续扩展。</p>
      <h2>知识与记忆如何参与</h2><p class="body-copy">知识文档先解析和切片，发布后由向量模型生成索引。默认从 Milvus 召回最多 20 条候选，再由重排序模型保留 5 条交给大模型；可在检索页调整数量。向量不可用时可选择文本召回。检索效果还依赖分片长度、重叠、文档质量和问题表达。</p><p class="body-copy">记忆库通过事实、画像和技能规则管理长期信息；智能体可配置只读或读写挂载。读写挂载在对话后创建模型抽取任务，只保存有用户原文依据的内容。事件改期、取消或完成时会校验目标并记录历史；也可选择向量模型，在同一实体范围内进行语义排序。</p>
      <TechnicalGuide />
    </section>
    <section v-else class="card docs-card">
      <h2>第三方接入</h2><p class="body-copy">每个凭据绑定一个智能体，默认创建独立的接入方命名空间；管理员也可在创建时选择共享已有接入方，使同一接入方跨智能体复用已挂载的记忆库。不同接入方即使传入相同 ID 也会隔离。凭据只显示一次，服务端保存哈希；使用“轮换”可保留原接入方身份。</p><p class="body-copy">历史未分命名空间的记忆仍保留在本地管理端，不会自动归属于某个接入方，也不会被新命名空间自动读取。接入方必须验证最终用户与实体 ID 的归属；平台凭据本身只认证接入方。</p>
      <div v-if="error" class="error">{{ error }}</div><div v-if="notice" class="success">{{ notice }}</div>
      <form class="access-form" @submit.prevent="createKey"><input v-model="form.name" placeholder="接入方名称" required><select v-model="form.agentId" required><option value="">选择智能体</option><option v-for="agent in agents" :key="agent.id" :value="agent.id">{{ agent.name }}</option></select><select v-model="form.scopeKeyId"><option value="">新建独立接入方</option><option v-for="row in activeKeys" :key="row.id" :value="row.id">共享 {{ row.name }}（{{ row.scopeId }}）</option></select><button class="primary">创建接入凭据</button></form><p class="body-copy">仅在两个凭据确实属于同一接入方时选择共享；共享后，相同实体可在双方均已挂载的记忆库中跨智能体读取记忆。</p>
      <div v-if="issued" class="issued"><strong>请立即复制并妥善保存，关闭后无法再次查看：</strong><code>{{ issued }}</code><button class="subtle" @click="copyToken">复制</button><button class="subtle" @click="issued = ''">已保存</button></div>
      <div class="table-wrap"><table><thead><tr><th>名称</th><th>智能体 ID</th><th>接入方空间</th><th>凭据前缀</th><th>状态</th><th>操作</th></tr></thead><tbody><tr v-for="row in keys" :key="row.id"><td>{{ row.name }}</td><td>{{ row.agentId }}</td><td>{{ row.scopeId }}</td><td>{{ row.prefix }}…</td><td>{{ row.enabled ? '启用' : '已停用' }}</td><td class="actions"><button v-if="row.enabled" @click="rotate(row)">轮换</button><button v-if="row.enabled" class="danger-text" @click="revoke(row)">停用</button></td></tr></tbody></table></div>
      <h2>调用接口</h2><p class="body-copy"><code>POST /api/open/v1/chat</code> · 请求头 <code>Authorization: Bearer &lt;接入凭据&gt;</code></p>
      <pre>{
  "agentId": 1,
  "userId": "external-user-001",
  "sessionId": "conversation-001",
  "message": "你好，请介绍一下知识库的用途。"
}</pre>
      <p class="body-copy">请求的 <code>userId</code> 作为会话用户及 userId 挂载的默认实体；旧版 <code>userKey</code> 仍可使用，同时填写时两个值必须一致。<code>memoryEntities</code> 可为挂载的其他来源字段提供实际实体 ID，也可显式覆盖 userId 挂载的实体。接入方必须验证实体归属。响应中的 <code>response</code> 是回答，<code>nlu</code>、<code>dst</code>、<code>dpl</code>、<code>nlg</code> 和 <code>evidence</code> 可用于查看处理结果。</p>
      <p class="body-copy">同一 sessionId 的记忆实体和挂载身份固定；切换实体时请创建新 sessionId，否则接口返回冲突。<code>retrieval</code> 说明检索问题、实际模式和降级原因；<code>memoryWrite.status</code> 为 QUEUED 时表示任务已提交，尚不代表长期记忆已经生效。</p>
      <h2>第三方语音与记忆</h2><p class="body-copy">启用三段式语音后，可调用 <code>POST /api/open/v1/agents/{agentId}/voice/asr</code> 上传 WAV，调用 <code>POST /api/open/v1/agents/{agentId}/voice/tts</code> 合成音频。两个接口均使用绑定该智能体的 Bearer 凭据；文字对话仍调用聊天接口。</p><p class="body-copy">第三方记忆接口位于 <code>/api/open/v1/agents/{agentId}/memory-libraries/{libraryId}</code>：支持条目搜索、添加、异步抽取、任务查询与重试、更新、删除和按实体清除。添加和异步抽取须提供 <code>Idempotency-Key</code>；服务端按智能体挂载、读写权限、规则及 <code>entityId</code> 限制操作。</p>
      <p class="body-copy">对话结果 <code>memoryWrite.tasks</code> 中的 libraryId 与 taskId 可用于调用 <code>POST /api/open/v1/agents/{agentId}/memory-libraries/{libraryId}/tasks/{taskId}/query</code>，请求体填写实际实体 ID：<code>{ "entityId": "external-user-001" }</code>。如果挂载使用 customerId，填对应的 customerId。</p>
      <h2>部署与边界</h2><p class="body-copy">当前控制台默认只监听本机地址。对外部署时，应通过 HTTPS 网关只转发 <code>/api/open/v1</code>，限制管理接口的访问，并在网关实施访问频率控制、终端实体身份校验和审计。请保护主密钥文件、数据库和 Redis 的访问权限；当前版本没有完整租户隔离、流式语音和高可用部署能力。</p>
    </section>
  </div>
</template>

<style scoped>
.docs-card { padding: 28px; }.docs-card h2 { margin: 20px 0 10px; font-size: 16px; }.docs-card h2:first-child { margin-top: 0; }.lead,.body-copy { font-size: 14px; line-height: 1.8; color: #536980; }.architecture { margin: 22px 0 30px; text-align: center; }.architecture-entry { display: inline-block; padding: 10px 24px; background: #ecf3ff; border: 1px solid #b5cbff; border-radius: 8px; }.arch-down { padding: 5px; color: #7e9cc4; }.architecture-graph { padding: 18px; border: 1px solid #9cbdff; background: #f7faff; border-radius: 10px; }.arch-title { color: #1d4ed8; font-weight: 700; margin-bottom: 12px; }.arch-nodes,.arch-resources { display: flex; align-items: stretch; justify-content: center; gap: 10px; }.arch-nodes div,.arch-resources div { flex: 1; padding: 13px; background: white; border: 1px solid #dce7f5; border-radius: 7px; }.arch-nodes b,.arch-nodes span { display: block; }.arch-nodes b { color: #1d4ed8; margin-bottom: 5px; }.arch-nodes i { align-self: center; font-style: normal; color: #9aafc8; }.arch-resources small { color: #8294a9; }.explain-grid { display: grid; grid-template-columns: 1fr 1fr; gap: 12px; }.explain-grid article { padding: 14px; background: #f6f9fe; border-radius: 8px; }.explain-grid p { font-size: 13px; line-height: 1.7; }.access-form { display: flex; gap: 10px; margin: 20px 0; }.access-form input,.access-form select { max-width: 260px; }.issued { padding: 14px; margin: 12px 0; background: #eff8ff; border: 1px solid #add4fa; border-radius: 7px; }.issued strong,.issued code { display: block; margin-bottom: 8px; overflow-wrap: anywhere; }.docs pre { padding: 16px; background: #f4f7fb; border-radius: 7px; overflow: auto; line-height: 1.6; }@media(max-width: 900px) { .arch-nodes,.arch-resources,.access-form { flex-wrap: wrap; }.arch-nodes div,.arch-resources div { min-width: 35%; }.explain-grid { grid-template-columns: 1fr; } }
</style>
