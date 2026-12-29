<script>
import { request, jsonRequest } from '../api'
import TechnicalGuide from './TechnicalGuide.vue'
import AccessRagGrants from './AccessRagGrants.vue'
import AccessSkillGrants from './AccessSkillGrants.vue'
import SkillGuide from './SkillGuide.vue'
import FeatureReference from './FeatureReference.vue'

/** 平台说明与第三方接入凭据管理。 */
export default {
  components: { TechnicalGuide, AccessRagGrants, AccessSkillGrants, SkillGuide, FeatureReference },
  props: { identity: { type: Object, required: true } },
  data() { return { tab: 'guide', agents: [], keys: [], form: { name: '', agentId: '', scopeKeyId: '' }, issued: '', error: '', notice: '' } },
  computed: {
    activeKeys() { return this.keys.filter(function (row) { return row.enabled }) },
    canManageAccess() { return this.identity.subjectTenantId > 0 && this.identity.permissions.includes('tenant.access.read') },
    canWriteAccess() { return this.identity.permissions.includes('tenant.access.write') && this.identity.permissions.includes('tenant.agents.read') }
  },
  async mounted() {
    if (this.canManageAccess) await this.refresh(); await this.$nextTick()
    const parts = window.location.hash.split('#')
    const target = parts.length > 2 ? document.getElementById(parts[2]) : null
    if (target) target.scrollIntoView({ block: 'start' })
  },
  methods: {
    async refresh() {
      try { const results = await Promise.all([this.identity.permissions.includes('tenant.agents.read') ? request('/catalog/agents') : Promise.resolve([]), request('/access-keys')]); this.agents = results[0]; this.keys = results[1] }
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
    <div class="tabs"><button :class="{ selected: tab === 'guide' }" @click="tab = 'guide'">平台架构</button><button :class="{ selected: tab === 'features' }" @click="tab = 'features'">功能详解</button><button :class="{ selected: tab === 'skills' }" @click="tab = 'skills'">技能库</button><button :class="{ selected: tab === 'access' }" @click="tab = 'access'">第三方接入</button></div>
    <section v-if="tab === 'guide'" id="start" class="card docs-card">
      <h2>整体架构</h2><p class="lead">统一接收用户请求，按图流程处理对话，并按智能体配置调用模型、知识与记忆。</p>
      <div class="architecture" role="img" aria-label="第三方请求进入 LangGraph4j 对话图，依次经过 NLU、DST、DPL、技能发现和 NLG，并连接模型、知识库、记忆库和 Redis 检查点。">
        <div class="architecture-entry">第三方应用 / 控制台</div><div class="arch-down">↓</div>
        <div class="architecture-graph"><div class="arch-title">LangGraph4j 对话图</div><div class="arch-nodes">
          <div><b>NLU</b><span>理解输入</span></div><i>→</i><div><b>DST</b><span>维护状态</span></div><i>→</i><div><b>DPL</b><span>选择处理路径</span></div><i>→</i><div><b>Skill</b><span>选择授权技能</span></div><i>→</i><div><b>NLG</b><span>生成回答</span></div>
        </div></div><div class="arch-down">↓</div><div class="arch-resources"><div>模型适配器<br><small>DeepSeek / GLM / 百炼</small></div><div>知识库<br><small>混合召回 / 重排序</small></div><div>记忆库<br><small>规则 / 抽取 / 召回</small></div><div>RedisSaver<br><small>会话检查点</small></div></div>
      </div>
      <h2>四个阶段分别做什么</h2>
      <div class="explain-grid"><article><b>NLU · 自然语言理解</b><p>识别当前消息的意图、摘要和用户明确给出的信息，为后续处理提供结构化输入。</p></article><article><b>DST · 对话状态跟踪</b><p>将本轮信息合并到会话状态和历史，使用检查点恢复同一用户、同一会话的上下文。</p></article><article><b>DPL · 对话策略规划</b><p>结合已绑定资源和问题内容选择处理路径；混合问题同时查询可用的知识和记忆。</p></article><article><b>NLG · 自然语言生成</b><p>将提示词、对话状态、检索证据和记忆交给配置的模型，生成最终回答。</p></article></div>
      <h2>为什么采用这套结构</h2><p class="body-copy">把理解、状态、策略和生成拆开，便于观察每一步的输入输出，定位错误，也便于单独替换模型和调整检索策略。LangGraph4j 将节点、条件边和共享状态显式组织成图；RedisSaver 将执行检查点保存到 Redis，使会话能够按标识恢复。技能根据授权进行发现，检查点不能代替权限校验或外部操作的幂等控制。</p>
      <h2>知识与记忆如何参与</h2><p class="body-copy">自动导入先解析和分片，写入向量并核验，发布后开始检索。默认结合 Milvus 向量召回与 BM25 文本召回，融合最多 20 条候选；重排序按正文评分并过滤相关性不足的结果，最多选 5 条交给大模型。向量不可用时可选择文本召回。检索效果还依赖分片长度、重叠、文档质量和问题表达。</p><p class="body-copy">记忆库通过事实、画像和技能规则管理长期信息；智能体可配置只读或读写挂载。读写挂载在对话后创建模型抽取任务，只保存有用户原文依据的内容。语义检索先限定记忆库和用户，再使用向量召回与重排序筛选相关记忆；可在记忆库的“语义检索”中选择重排序模型。模型不可用时降级为向量或文本排序，图调试会展示实际状态。记忆内容会发送至所选模型，可能产生费用。</p><p class="body-copy">引用知识的回答会增加一次模型校对，对照原文检查术语、数字、否定和页码；校对增加模型费用与响应时间，也不能保证完全准确。校对不可用时会明确提示，请按引用原文核验。</p>
      <h2>登录与权限隔离</h2><p class="body-copy">平台管理、租户管理员和租户成员分别登录。平台账号只管理租户、管理员、权限目录及历史迁移，不能进入模型、智能体、知识库、记忆库或图调试；租户管理员负责本租户的业务资源和普通成员。</p><p class="body-copy">平台在租户管理中设置菜单和接口权限上限，租户管理员建立自定义角色并将角色分配给成员。菜单权限控制入口，接口权限由服务端逐次校验；角色授权不能超过本人及租户的权限，撤销后已有会话的下一次请求立即生效。图流程和检查点可能包含知识及长期记忆，因此调试需要智能体、知识库与记忆库的查看权限；如果账号没有记忆写入权限，对话不会创建长期记忆抽取任务。新成员创建后需显式分配角色。</p><p class="body-copy">租户数据按租户隔离；同租户内拥有知识或记忆查看权限的成员可查看对应租户资源，并非逐条或按终端用户隔离。第三方接入仍按凭据、智能体及实体标识验证范围。</p>
      <TechnicalGuide />
    </section>
    <section v-else-if="tab === 'features'" class="card docs-card"><FeatureReference /></section>
    <section v-else-if="tab === 'skills'" class="card docs-card"><SkillGuide /></section>
    <section v-else class="card docs-card">
      <h2>第三方接入</h2><p class="body-copy">每个凭据绑定一个智能体，默认创建独立的接入方命名空间；管理员也可在创建时选择共享已有接入方，使同一接入方跨智能体复用已挂载的记忆库。不同接入方即使传入相同 ID 也会隔离。凭据只显示一次，服务端保存哈希；使用“轮换”可保留原接入方身份。</p><p class="body-copy">历史未分命名空间的记忆仍保留在本地管理端，不会自动归属于某个接入方，也不会被新命名空间自动读取。接入方必须验证最终用户与实体 ID 的归属；平台凭据本身只认证接入方。</p>
      <div v-if="error" class="error">{{ error }}</div><div v-if="notice" class="success">{{ notice }}</div>
      <template v-if="canManageAccess"><form v-if="canWriteAccess" class="access-form" @submit.prevent="createKey"><input v-model="form.name" placeholder="接入方名称" required><select v-model="form.agentId" required><option value="">选择智能体</option><option v-for="agent in agents" :key="agent.id" :value="agent.id">{{ agent.name }}</option></select><select v-model="form.scopeKeyId"><option value="">新建独立接入方</option><option v-for="row in activeKeys" :key="row.id" :value="row.id">共享 {{ row.name }}（{{ row.scopeId }}）</option></select><button class="primary">创建接入凭据</button></form><p class="body-copy">仅在两个凭据确实属于同一接入方时选择共享；共享后，相同实体可在双方均已挂载的记忆库中跨智能体读取记忆。</p>
      <div v-if="issued" class="issued"><strong>请立即复制并妥善保存，关闭后无法再次查看：</strong><code>{{ issued }}</code><button class="subtle" @click="copyToken">复制</button><button class="subtle" @click="issued = ''">已保存</button></div>
      <div class="table-wrap"><table><thead><tr><th>名称</th><th>智能体 ID</th><th>接入方空间</th><th>凭据前缀</th><th>状态</th><th>操作</th></tr></thead><tbody><tr v-for="row in keys" :key="row.id"><td>{{ row.name }}</td><td>{{ row.agentId }}</td><td>{{ row.scopeId }}</td><td>{{ row.prefix }}…</td><td>{{ row.enabled ? '启用' : '已停用' }}</td><td class="actions"><button v-if="row.enabled && canWriteAccess" @click="rotate(row)">轮换</button><button v-if="row.enabled && canWriteAccess" class="danger-text" @click="revoke(row)">停用</button></td></tr></tbody></table></div></template>
      <AccessRagGrants v-if="canManageAccess && identity.permissions.includes('tenant.knowledge.read')" :keys="keys"
        :editable="canWriteAccess && identity.permissions.includes('tenant.knowledge.write') && identity.permissions.includes('tenant.knowledge.recall')" />
      <AccessSkillGrants v-if="canManageAccess && identity.permissions.includes('tenant.skills.read')" :keys="keys" :editable="canWriteAccess" />
      <h2>百炼 Agent 2.0 兼容调用</h2>
      <p class="body-copy">第三方可信服务端可使用上面创建的本平台 API Key 调用 <code>POST /api/v1/apps/{APP_ID}/completion</code>；<code>APP_ID</code> 填凭据绑定的智能体 ID。这是本平台凭据，不是百炼模型密钥。请求格式参考 <a href="https://help.aliyun.com/zh/model-studio/new-agent-application-api-reference" target="_blank" rel="noopener noreferrer">百炼新版智能体应用 API</a>。</p>
      <pre v-pre>POST /api/v1/apps/9/completion
Authorization: Bearer &lt;本平台接入凭据&gt;
Content-Type: application/json

{
  "input": {
    "prompt": "我之前喜欢什么讲解方式？",
    "biz_params": {
      "user_defined_params": {
        "builtin_tools_agentstudio_memory": {
          "memory_stores": [
            { "memory_store_id": "7", "entity_id": "user-001" }
          ]
        }
      }
    }
  },
  "parameters": { "incremental_output": true }
}</pre>
      <p class="body-copy">响应包含 <code>output.text</code>、<code>output.session_id</code>、<code>output.finish_reason</code>、<code>usage.models</code> 和 <code>request_id</code>。后续对话在 <code>input.session_id</code> 中传入上次返回值；连续一小时无请求后会话失效。同一会话必须保持每个挂载库的实体不变，切换实体请新建会话。</p>
      <p class="body-copy">在请求头添加 <code>X-DashScope-SSE: enable</code> 开启真实模型流式输出。<code>incremental_output=true</code> 时拼接每个事件的 <code>output.text</code>；为 false 时每次返回当前累计文本。知识回答先生成草稿再流式输出校对结果，首字耗时可能较长。用量只统计对话模型返回的用量，向量和重排序费用不包含在内。</p>
      <p class="body-copy">每个 <code>memory_store_id</code> 必须是当前智能体已挂载的记忆库，<code>entity_id</code> 为该接入方下 4～64 个字符的稳定实体标识。可在挂载中设置默认实体；既没有传入实体也没有默认值时，该库不读取或写入长期记忆。不同用户应传入不同 ID；若设置了共用默认实体，省略 ID 的请求会共享该实体。每一轮请保持相同的库和实体参数。</p>
      <p class="body-copy">支持的 DeepSeek 和百炼模型可通过 <code>enable_thinking</code> 指定思考开关，设置 <code>has_thoughts=true</code> 可在 <code>output.thoughts</code> 接收真实思考内容；能否输出取决于模型。API Key 只认证可信接入方服务端，不证明请求中的实体属于当前用户。接入方必须先验证终端用户并在服务端确定实体 ID，不能把 API Key 交给浏览器或 App。用户令牌模式可将令牌绑定到单个用户，见下方。</p>
      <h2>文件与图片</h2><p class="body-copy">在 <code>input.file_list</code> 中传入文件 URL，在 <code>input.image_list</code> 中传入图片 URL 或 <code>data:image/png;base64,...</code>。图片会交给所选视觉模型处理；文件内容先解析，长文件按问题选取摘录。附件随授权会话加密暂存，连续一小时无请求后过期；下一轮传回同一 session_id 时可继续提问。</p>
      <pre v-pre>{ "input": {
  "prompt": "请结合文件和图片回答",
  "file_list": ["https://example.com/guide.pdf"],
  "image_list": ["https://example.com/chart.png"]
} }</pre>
      <p class="body-copy">每次最多 5 个文件，单文件不超过 32MB；会话解析文本最多 50 万字。图片支持 PNG、JPEG、WebP、GIF，最多 10 张、单张 8MB，会话内图片编码总量最多 12MB。解析不到文本的扫描文档需先 OCR 或导入知识库。长文件只向模型提供相关摘录，不保证全文总结完整。音视频文件暂不支持通过 file_list 解析。</p>
      <h2>知识标签与自定义工具</h2><p class="body-copy">在知识库文档的“编辑”中设置检索标签；第三方调用可通过 <code>builtin_tools_search_knowledgebases</code> 过滤。标签同组为“或”，多个条件组为“且”；过滤在向量和文本召回之前执行。标签用于检索，不代替用户授权。</p>
      <pre v-pre>{ "input": {
  "prompt": "查询相关资料和文章",
  "biz_params": { "user_defined_params": {
    "builtin_tools_search_knowledgebases": {
      "kb_search_configs": [
        { "id": "8", "search_filters": [{ "tags": ["技术", "产品"] }] }
      ]
    },
    "article_search": { "article_index": 2 }
  } }
} }</pre>
      <p class="body-copy">先在智能体配置的“自定义工具”中挂载 HTTP JSON 或 MCP Streamable HTTP 工具，配置工具 ID、说明、地址和输入 JSON Schema。模型判断需要时会实际调用已启用工具；请求中同名工具的参数覆盖模型生成的同名字段，并须通过 Schema 校验。工具凭据加密保存且不回显，最多执行 8 次工具调用。</p>
      <p class="body-copy">为保护服务器，附件与工具默认不能访问本机、私网及保留地址，下载时逐次校验重定向和 DNS。确需访问内网时，由平台管理员分别通过 <code>APP_ATTACHMENTS_TRUSTED_PRIVATE_HOSTS</code> 和 <code>APP_PLUGINS_TRUSTED_PRIVATE_HOSTS</code> 配置精确的主机及端口。当前不支持音视频文件预解析、非标签的知识过滤条件和旧式 MCP SSE 传输；不支持的参数会明确报错。</p>
      <h2>签发用户令牌</h2><p class="body-copy">第三方服务端先验证本系统登录用户，再使用接入凭据调用 <code>POST /api/open/v1/user-tokens</code>。请求头为 <code>Authorization: Bearer &lt;接入凭据&gt;</code>，令牌默认有效 900 秒，可指定 60～3600 秒。接入凭据只保存在可信服务端，不得交给浏览器或 App。</p>
      <pre>{ "agentId": 1, "userId": "external-user-001", "expiresInSeconds": 900 }</pre>
      <p class="body-copy">响应的 <code>accessToken</code> 是绑定用户与智能体的短期用户令牌；对话、记忆及语音接口使用此令牌。停用或轮换接入凭据会使已签发的用户令牌失效，也可调用 <code>DELETE /api/open/v1/agents/{agentId}/user-token</code> 撤销当前用户令牌。</p>
      <h2>调用接口</h2><p class="body-copy"><code>POST /api/open/v1/chat</code> · 请求头 <code>Authorization: Bearer &lt;用户令牌&gt;</code></p>
      <pre>{
  "agentId": 1,
  "userId": "external-user-001",
  "sessionId": "conversation-001",
  "message": "你好，请介绍一下知识库的用途。"
}</pre>
      <p class="body-copy">用户身份由令牌确定；请求中的 <code>userId</code>、<code>userKey</code> 可以省略，填写时必须与令牌一致。<code>memoryEntities</code> 中的值也必须与令牌用户一致，自定义挂载字段自动使用同一用户身份。旧版直接使用接入凭据调用业务接口需要升级为先签发用户令牌。响应中的 <code>response</code> 是回答，<code>nlu</code>、<code>dst</code>、<code>dpl</code>、<code>nlg</code> 和 <code>evidence</code> 可用于查看处理结果。</p>
      <p class="body-copy">同一 sessionId 的记忆实体和挂载身份固定；切换实体时请创建新 sessionId，否则接口返回冲突。<code>retrieval</code> 说明检索问题、实际模式和降级原因；<code>memoryWrite.status</code> 为 QUEUED 时表示任务已提交，尚不代表长期记忆已经生效。</p>
      <h2>第三方语音与记忆</h2><p class="body-copy">启用三段式语音后，可调用 <code>POST /api/open/v1/agents/{agentId}/voice/asr</code> 上传 WAV，调用 <code>POST /api/open/v1/agents/{agentId}/voice/tts</code> 合成音频。两个接口均使用绑定用户和智能体的短期令牌；文字对话仍调用聊天接口。</p><p class="body-copy">第三方记忆接口位于 <code>/api/open/v1/agents/{agentId}/memory-libraries/{libraryId}</code>：支持条目搜索、添加、异步抽取、任务查询与重试、更新、删除和按实体清除。添加和异步抽取须提供 <code>Idempotency-Key</code>；服务端按令牌用户、智能体挂载、读写权限及规则限制操作。</p>
      <p class="body-copy">对话结果 <code>memoryWrite.tasks</code> 中的 libraryId 与 taskId 可用于调用 <code>POST /api/open/v1/agents/{agentId}/memory-libraries/{libraryId}/tasks/{taskId}/query</code>；<code>entityId</code> 可以省略，填写时必须等于用户令牌绑定的 ID。</p>
      <h2>部署与边界</h2><p class="body-copy">管理账号登录后由服务端确定工作区，业务数据、后台任务和对外凭据按租户隔离。接入方仍须自行验证最终用户与实体 ID 的归属。对外部署时，应启用 HTTPS、保护管理接口，并实施流量限制和安全审计；请保护主密钥文件、数据库和 Redis 的访问权限。</p>
    </section>
  </div>
</template>

<style scoped>
.docs-card { padding: 28px; }.docs-card h2 { margin: 20px 0 10px; font-size: 16px; }.docs-card h2:first-child { margin-top: 0; }.lead,.body-copy { font-size: 14px; line-height: 1.8; color: #536980; }.architecture { margin: 22px 0 30px; text-align: center; }.architecture-entry { display: inline-block; padding: 10px 24px; background: #ecf3ff; border: 1px solid #b5cbff; border-radius: 8px; }.arch-down { padding: 5px; color: #7e9cc4; }.architecture-graph { padding: 18px; border: 1px solid #9cbdff; background: #f7faff; border-radius: 10px; }.arch-title { color: #1d4ed8; font-weight: 700; margin-bottom: 12px; }.arch-nodes,.arch-resources { display: flex; align-items: stretch; justify-content: center; gap: 10px; }.arch-nodes div,.arch-resources div { flex: 1; padding: 13px; background: white; border: 1px solid #dce7f5; border-radius: 7px; }.arch-nodes b,.arch-nodes span { display: block; }.arch-nodes b { color: #1d4ed8; margin-bottom: 5px; }.arch-nodes i { align-self: center; font-style: normal; color: #9aafc8; }.arch-resources small { color: #8294a9; }.explain-grid { display: grid; grid-template-columns: 1fr 1fr; gap: 12px; }.explain-grid article { padding: 14px; background: #f6f9fe; border-radius: 8px; }.explain-grid p { font-size: 13px; line-height: 1.7; }.access-form { display: flex; gap: 10px; margin: 20px 0; }.access-form input,.access-form select { max-width: 260px; }.issued { padding: 14px; margin: 12px 0; background: #eff8ff; border: 1px solid #add4fa; border-radius: 7px; }.issued strong,.issued code { display: block; margin-bottom: 8px; overflow-wrap: anywhere; }.docs pre { padding: 16px; background: #f4f7fb; border-radius: 7px; overflow: auto; line-height: 1.6; }@media(max-width: 900px) { .arch-nodes,.arch-resources,.access-form { flex-wrap: wrap; }.arch-nodes div,.arch-resources div { min-width: 35%; }.explain-grid { grid-template-columns: 1fr; } }
</style>
