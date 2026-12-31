<script>
import DebugGuide from './DebugGuide.vue'
import { canOpen, canRunGraph } from '../shell/navigation'
import DocHeader from './DocHeader.vue'
import DocDirectory from './DocDirectory.vue'
import { books, entries } from '../docs/chapters'
import { request, jsonRequest } from '../api'
import FlowMap from './graph/FlowMap.vue'
import ArchitectureDiagram from './graph/ArchitectureDiagram.vue'
import PathComparison, { pathCounts } from './graph/PathComparison.vue'
import TechnicalGuide from './TechnicalGuide.vue'
import IntegrationGuide from './IntegrationGuide.vue'
import AccessRagGrants from './AccessRagGrants.vue'
import AccessToolGrants from './AccessToolGrants.vue'
import AccessSkillGrants from './AccessSkillGrants.vue'
import SkillGuide from './SkillGuide.vue'
import FeatureReference from './FeatureReference.vue'

/** 平台说明与第三方接入凭据管理。 */
export default {
  components: { DebugGuide, DocHeader, DocDirectory, ArchitectureDiagram, FlowMap, PathComparison, TechnicalGuide, IntegrationGuide, AccessRagGrants, AccessToolGrants, AccessSkillGrants, SkillGuide, FeatureReference },
  props: { identity: { type: Object, required: true }, consoleActive: Boolean },
  data() { return { books, pathCounts, tab: 'guide', accessLoaded: false, selectedNode: 'nlu', agents: [], keys: [], form: { name: '', agentId: '', scopeKeyId: '' }, issued: '', error: '', notice: '' } },
  computed: {
    allowDocs() { return canOpen(this.identity, 'docs') },
    canOpenGraph() { return canOpen(this.identity, 'graph') },
    allowDebug() { return canRunGraph(this.identity) },
    activeKeys() { return this.keys.filter(function (row) { return row.enabled }) },
    canManageAccess() { return this.allowDocs && this.identity.subjectTenantId > 0 && this.identity.permissions.includes('tenant.access.read') },
    canWriteAccess() { return this.identity.permissions.includes('tenant.access.write') && this.identity.permissions.includes('tenant.agents.read') }
  },
  watch: {
    consoleActive(active) {
      if (active) this.focusDebugger()
      else if (this.allowDocs) this.showSection(this.$route.hash)
    }
  },
  mounted() {
    if (this.consoleActive) this.focusDebugger()
    else if (this.allowDocs) this.showSection(this.$route.hash)
  },
  methods: {
    /** 普通入口从头开始。带章节的地址先切换分类，再定位到对应标题。 */
    async showSection(hash) {
      if (!this.allowDocs || this.consoleActive) return
      const id = (hash || '').slice(1)
      const entry = entries.find(function (item) { return item.id === id })
      const category = Object.hasOwn(books, id)
      this.tab = entry ? entry.book : category ? id : 'guide'
      if (!entry) this.selectedNode = 'nlu'
      // 只在进入第三方接入时读取列表，调试台和静态说明不需要接入凭据。
      if (this.tab === 'access' && this.canManageAccess && !this.accessLoaded) this.refresh()
      // 从全局搜索进入时，清除可能遮住目标词条的上一次局部筛选。
      if (this.tab === 'features') this.$refs.reference?.clearFilters()
      await this.$nextTick()
      if (!this.$el.isConnected || hash !== this.$route.hash) return
      // 搜索命中调试首页时，同时保留上方的指南与在线调试切换按钮。
      const target = id === 'debug-intro' ? this.$refs.debuggerPanel
        : !category && id && id !== 'start' ? document.getElementById(id) : null
      if (target && this.$el.contains(target)) target.scrollIntoView({ block: 'start' })
      else window.scrollTo(0, 0)
    },
    /** 同一地址也能重复定位。切换目录不刷新凭据或修改接入配置。 */
    openSection(id) {
      const top = id === 'top'
      const target = top ? this.tab : id
      const hash = target === 'guide' ? '' : '#' + target
      if (this.$route.path === '/docs' && hash === this.$route.hash) this.showSection(hash)
      else this.$router.push({ path: '/docs', hash })
    },
    /** 必须由用户主动进入调试台。章节链接只定位说明，不自动恢复真实运行。 */
    openDebugger() {
      if (this.allowDebug && !this.consoleActive) this.$router.push('/docs/debug')
    },
    async focusDebugger() {
      this.tab = 'debug'
      await this.$nextTick()
      this.$refs.debuggerPanel?.scrollIntoView({ block: 'start' })
    },
    async refresh() {
      this.accessLoaded = true
      try { const results = await Promise.all([this.identity.permissions.includes('tenant.agents.read') ? request('/catalog/agents') : Promise.resolve([]), request('/access-keys')]); this.agents = results[0]; this.keys = results[1] }
      catch (error) { this.accessLoaded = false; this.error = error.message }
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
    <DocHeader v-if="allowDocs" :tab="tab" @open="openSection" />
    <div :class="{ 'debug-area': consoleActive }">
    <div v-if="tab === 'debug'" ref="debuggerPanel" class="debug-modes">
      <button v-if="allowDocs" type="button" :aria-pressed="!consoleActive" @click="openSection('debug-intro')">调试指南</button>
      <button v-if="allowDebug" type="button" :aria-pressed="consoleActive" @click="openDebugger">在线调试</button>
      <span v-if="consoleActive">使用当前租户的智能体，模型和检索调用可能产生费用。</span>
    </div>
    <!-- 仅在文档内切换时缓存调试表单。退出工作区后随文档一起销毁。 -->
    <KeepAlive v-if="canOpenGraph">
      <GraphConsole v-if="consoleActive" :identity="identity" />
    </KeepAlive>
    </div>
    <div v-if="allowDocs && !consoleActive" class="reading" :class="{ 'full-page': !books[tab].chapters.length }">
    <DocDirectory v-if="books[tab].chapters.length" :key="tab" :chapters="books[tab].chapters" @open="openSection" />
      <section v-if="tab === 'guide'" id="start" class="card docs-card">
      <div id="overview"><ArchitectureDiagram /></div>
      <h2 id="node-groups">整体架构 · 从问题到最终回复</h2>
      <p class="lead">LangGraph4j 负责状态和分支调度。以下按节点职责分组，点击节点查看技术实现。直答可以跳过检索，需要资料时按依赖顺序查证，外部操作先确认再继续。</p>
      <FlowMap guide :selected="selectedNode" @select="selectedNode = $event" />
      <h2>为什么保留四个核心职责</h2>
      <p class="body-copy">NLU 描述用户想做什么，DST 维护已经发生的对话，DPL 决定本轮获准做什么，NLG 组织回复。理解与候选规划可以共用一次模型请求，服务端仍然独立核验资源权限。一次补查或工具确认无需再把相同问题写入历史。检查点用于恢复进度，外部操作还须核验执行记录。</p>
      <PathComparison />
      <p class="body-copy">上方保留原有的 {{ pathCounts.original }} 种对话场景。下方新增 {{ pathCounts.integrations }} 种接入与检索场景，可按“优化场景”切换查看前后路径及验证结果。完整验收范围见“模型与工具”。</p>
      <PathComparison compare-integrations />
      <h2>知识与记忆如何参与</h2><p class="body-copy">自动导入先解析和分片，生成并核对向量索引，发布后才允许检索。明确的全表统计以授权快照为准，不能用检索到的部分片段推断总数。默认结合 Milvus 向量召回与 BM25 文本召回，融合最多 20 条候选；重排序后按关联条目去重并回取同版本内容，最多 5 条证据进入生成预算。向量不可用时可选择文本召回。检索效果还依赖分片长度、重叠、文档质量和问题表达。</p><p class="body-copy">记忆库通过事实、画像和技能规则管理长期信息；智能体可配置只读或读写挂载。有写入权限的读写挂载可在对话后创建模型抽取任务，只保存有用户原文依据的内容。语义检索先限定记忆库和用户，再使用向量召回与重排序筛选相关记忆；可在记忆库的“语义检索”中选择重排序模型。模型不可用时降级为向量或文本排序，图调试会展示实际状态。记忆内容会发送至所选模型，可能产生费用。</p><p class="body-copy">默认引用知识的回答会增加一次模型校对，对照原文检查术语、数字、否定和页码；校对增加模型费用与响应时间，也不能保证完全准确。普通回答校对失败时仅返回提示，未通过校对的草稿不会发送给用户。结构化技能校对失败会报错。</p>
      <h2>登录与权限隔离</h2><p class="body-copy">平台管理、租户管理员和租户成员分别登录。平台账号只管理租户、管理员、权限目录及历史迁移，不能进入模型、智能体、知识库、记忆库或图调试；租户管理员负责本租户的业务资源和普通成员。</p><p class="body-copy">平台在租户管理中设置菜单和接口权限上限，租户管理员建立自定义角色并将角色分配给成员。菜单权限控制入口，接口权限由服务端逐次校验；角色授权不能超过本人及租户的权限，撤销后已有会话的下一次请求立即生效。图流程和检查点可能包含知识及长期记忆，因此调试需要智能体、知识库与记忆库的查看权限；如果账号没有记忆写入权限，对话不会创建长期记忆抽取任务。新成员创建后需显式分配角色。</p><p class="body-copy">租户数据按租户隔离；同租户内拥有知识或记忆查看权限的成员可查看对应租户资源，并非逐条或按终端用户隔离。第三方接入仍按凭据、智能体及实体标识验证范围。</p>
      <TechnicalGuide />
    </section>
    <section v-else-if="tab === 'debug'" class="card docs-card">
      <DebugGuide :allow-debug="allowDebug" @start="openDebugger" />
    </section>
    <section v-else-if="tab === 'features'" class="card docs-card"><FeatureReference ref="reference" /></section>
    <section v-else-if="tab === 'integration'" class="card docs-card"><IntegrationGuide /></section>
    <section v-else-if="tab === 'skills'" class="card docs-card"><SkillGuide /></section>
    <section v-else class="card docs-card">
      <h2 id="access-start">第三方接入</h2><p class="body-copy">每个凭据绑定一个智能体，默认创建独立的接入方命名空间；管理员也可在创建时选择共享已有接入方，使同一接入方跨智能体复用已挂载的记忆库。不同接入方即使传入相同 ID 也会隔离。凭据只显示一次，服务端保存哈希；使用“轮换”可保留原接入方身份。</p><p class="body-copy">历史未分命名空间的记忆仍保留在本地管理端，不会自动归属于某个接入方，也不会被新命名空间自动读取。接入方必须验证最终用户与实体 ID 的归属；平台凭据本身只认证接入方。</p>
      <div v-if="error" class="error">{{ error }}</div><div v-if="notice" class="success">{{ notice }}</div>
      <template v-if="canManageAccess"><form v-if="canWriteAccess" class="access-form" @submit.prevent="createKey"><input v-model="form.name" placeholder="接入方名称" required><select v-model="form.agentId" required><option value="">选择智能体</option><option v-for="agent in agents" :key="agent.id" :value="agent.id">{{ agent.name }}</option></select><select v-model="form.scopeKeyId"><option value="">新建独立接入方</option><option v-for="row in activeKeys" :key="row.id" :value="row.id">共享 {{ row.name }}（{{ row.scopeId }}）</option></select><button class="primary">创建接入凭据</button></form><p class="body-copy">仅在两个凭据确实属于同一接入方时选择共享；共享后，相同实体可在双方均已挂载的记忆库中跨智能体读取记忆。</p>
      <div v-if="issued" class="issued"><strong>请立即复制并妥善保存，关闭后无法再次查看：</strong><code>{{ issued }}</code><button class="subtle" @click="copyToken">复制</button><button class="subtle" @click="issued = ''">已保存</button></div>
      <div class="table-wrap"><table><thead><tr><th>名称</th><th>智能体 ID</th><th>接入方空间</th><th>凭据前缀</th><th>状态</th><th>操作</th></tr></thead><tbody><tr v-for="row in keys" :key="row.id"><td>{{ row.name }}</td><td>{{ row.agentId }}</td><td>{{ row.scopeId }}</td><td>{{ row.prefix }}…</td><td>{{ row.enabled ? '启用' : '已停用' }}</td><td class="actions"><button v-if="row.enabled && canWriteAccess" @click="rotate(row)">轮换</button><button v-if="row.enabled && canWriteAccess" class="danger-text" @click="revoke(row)">停用</button></td></tr></tbody></table></div></template>
      <AccessRagGrants v-if="canManageAccess && identity.permissions.includes('tenant.knowledge.read')" :keys="keys"
        :editable="canWriteAccess && identity.permissions.includes('tenant.knowledge.write') && identity.permissions.includes('tenant.knowledge.recall')" />
      <AccessToolGrants v-if="canManageAccess && identity.permissions.includes('tenant.tools.read')" :keys="keys"
        :editable="canWriteAccess && identity.permissions.includes('tenant.tools.grant')" />
      <AccessSkillGrants v-if="canManageAccess && identity.permissions.includes('tenant.skills.read')" :keys="keys" :editable="canWriteAccess" />
      <h2 id="access-bailian">百炼 Agent 2.0 兼容调用</h2>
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
      <p class="body-copy">在请求头添加 <code>X-DashScope-SSE: enable</code> 开启真实模型流式输出。<code>incremental_output=true</code> 时拼接每个事件的 <code>output.text</code>；为 false 时每次返回当前累计文本。涉及知识引用的回答即使关闭模型校对，也会等待引用检查完成再发送完整正文。结构化技能会等待格式校验。用量只统计对话模型返回的用量，向量和重排序费用不包含在内。</p>
      <h3>流式进度与正文</h3>
      <p class="body-copy">收到 <code>event:progress</code> 时只更新等待提示。此类事件的 data 仅包含 <code>request_id</code> 和 <code>stage</code>。retrieving 表示检索中，generating 表示生成中，verifying 表示校对中。每轮只经过需要的阶段，进度不能拼入回答。流意外中断时，不能把最后一条进度当作完成信号。</p>
      <pre v-pre>event:progress
data:{"request_id":"本次请求标识","stage":"retrieving"}</pre>
      <p class="body-copy">每个 <code>memory_store_id</code> 必须是当前智能体已挂载的记忆库，<code>entity_id</code> 为该接入方下 4～64 个字符的稳定实体标识。可在挂载中设置默认实体；既没有传入实体也没有默认值时，该库不读取或写入长期记忆。不同用户应传入不同 ID；若设置了共用默认实体，省略 ID 的请求会共享该实体。每一轮请保持相同的库和实体参数。</p>
      <p class="body-copy">可省略 <code>parameters.model_id</code>，传入时必须与绑定模型一致。支持的 DeepSeek 和百炼模型可通过 <code>enable_thinking</code> 指定思考开关，设置 <code>has_thoughts=true</code> 可在 <code>output.thoughts</code> 接收真实思考内容；能否输出取决于模型。API Key 只认证可信接入方服务端，不证明请求中的实体属于当前用户。接入方必须先验证终端用户并在服务端确定实体 ID，不能把 API Key 交给浏览器或 App。用户令牌模式可将令牌绑定到单个用户，见下方。</p>
      <h2 id="access-files">文件与图片</h2><p class="body-copy">在 <code>input.file_list</code> 中传入文件 URL，在 <code>input.image_list</code> 中传入图片 URL 或 <code>data:image/png;base64,...</code>。图片会交给所选视觉模型处理；文件内容先解析，长文件按问题选取摘录。附件随授权会话加密暂存，连续一小时无请求后过期；下一轮传回同一 session_id 时可继续提问。</p>
      <pre v-pre>{ "input": {
  "prompt": "请结合文件和图片回答",
  "file_list": ["https://example.com/guide.pdf"],
  "image_list": ["https://example.com/chart.png"]
} }</pre>
      <p class="body-copy">每次最多 5 个文件，单文件不超过 32MB；会话解析文本最多 50 万字。图片支持 PNG、JPEG、WebP、GIF，最多 10 张、单张 8MB，会话内图片编码总量最多 12MB。解析不到文本的扫描文档需先 OCR 或导入知识库。长文件只向模型提供相关摘录，不保证全文总结完整。音视频文件暂不支持通过 file_list 解析。</p>
      <h2 id="access-tags">知识标签与自定义工具</h2><p class="body-copy">在知识库文档的“编辑”中设置检索标签；第三方调用可通过 <code>builtin_tools_search_knowledgebases</code> 过滤。标签同组为“或”，多个条件组为“且”；过滤在向量和文本召回之前执行。标签用于检索，不代替用户授权。</p>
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
      <p class="body-copy">在“MCP 与工具”登记服务、发现并审阅工具，然后从智能体配置挂载。也可使用已有独立工具。请在上面的“第三方工具授权”中按凭据单独授权，未勾选的工具对第三方默认关闭。模型提出候选操作，请求中的参数与模型参数合并后须通过 Schema 校验。工具凭据加密保存，不会在确认卡中显示。外部动作必须先确认。</p>
      <p class="body-copy">为保护服务器，附件与工具默认不能访问本机、私网及保留地址，下载时逐次校验重定向和 DNS。确需访问内网时，由平台管理员分别通过 <code>APP_ATTACHMENTS_TRUSTED_PRIVATE_HOSTS</code> 和 <code>AIC4J_TOOL_PRIVATE_HOSTS</code> 配置精确的主机及端口。平台支持 MCP Streamable HTTP、传统 SSE 和 WebSocket 扩展，详见“模型与工具”。当前不支持音视频文件预解析和非标签的知识过滤条件。</p>
      <h2 id="access-token">签发用户令牌</h2><p class="body-copy">第三方服务端先验证本系统登录用户，再使用接入凭据调用 <code>POST /api/open/v1/user-tokens</code>。请求头为 <code>Authorization: Bearer &lt;接入凭据&gt;</code>，令牌默认有效 900 秒，可指定 60～3600 秒。接入凭据只保存在可信服务端，不得交给浏览器或 App。</p>
      <pre>{ "agentId": 1, "userId": "external-user-001", "expiresInSeconds": 900 }</pre>
      <p class="body-copy">响应的 <code>accessToken</code> 是绑定用户与智能体的短期用户令牌；对话、记忆及语音接口使用此令牌。停用或轮换接入凭据会使已签发的用户令牌失效，也可调用 <code>DELETE /api/open/v1/agents/{agentId}/user-token</code> 撤销当前用户令牌。</p>
      <h2 id="access-chat">调用接口</h2><p class="body-copy"><code>POST /api/open/v1/chat</code> · 请求头 <code>Authorization: Bearer &lt;用户令牌&gt;</code></p>
      <pre>{
  "agentId": 1,
  "userId": "external-user-001",
  "sessionId": "conversation-001",
  "requestId": "turn-20261218-001",
  "message": "你好，请介绍一下知识库的用途。"
}</pre>
      <p class="body-copy">用户身份由令牌确定；请求中的 <code>userId</code>、<code>userKey</code> 可以省略，填写时必须与令牌一致。<code>memoryEntities</code> 中的值也必须与令牌用户一致，自定义挂载字段自动使用同一用户身份。旧版直接使用接入凭据调用业务接口需要升级为先签发用户令牌。正常完成后读取 <code>status</code>、<code>requestId</code> 和 <code>response</code>。<code>evidence</code> 只含引用信息，原始知识片段、记忆内容和内部节点轨迹不作为独立字段返回。</p>
      <p class="body-copy">同一 sessionId 的记忆实体和挂载身份固定；切换实体时请创建新 sessionId，否则接口返回冲突。<code>memoryWrite.status</code> 为 QUEUED 时表示任务已提交，尚不代表长期记忆已经生效。</p>
      <p class="body-copy">建议每轮传唯一的 <code>requestId</code>，使用 1–128 个字母、数字或 <code>_ . : -</code>。网络中断后重试同一个问题时，保持原授权、智能体配置、会话、请求号和输入不变。系统在回执有效时可返回已有结果。新问题要换请求号，即便内容相同。回执不能代替下游执行记录。</p>
      <h2 id="access-confirm">工具确认与取消</h2>
      <p class="body-copy">收到 <code>NEEDS_CONFIRMATION</code> 时暂停发送新问题。将 <code>confirmation</code> 中的工具名称、目标、参数及有效期展示给本人，不要把确认令牌写入日志。用户决定后使用原身份、原会话与实体绑定操作。遇到下一项待办时逐项核对。撤权、参数改变或过期时，不能沿用已有确认。</p>
      <p class="body-copy">刷新或网络超时时，先用相同用户令牌及原 <code>agentId</code>、<code>sessionId</code> 调用 <code>POST /api/open/v1/pending</code>。若返回 <code>NONE</code>，表示当前没有待办，无法据此判断先前操作是否成功。过期的操作可能直接返回结束提示。</p>
      <p class="body-copy">若 <code>confirmation.approvalAllowed</code> 为 <code>false</code>，权限或配置已变化。清空页面缓存的旧目标、参数和工具名称，只展示取消按钮。仍用当前检查点及令牌提交 <code>approved=false</code>。需要继续时请在新会话重新发起。</p>
      <p class="body-copy">用户令牌入口调用 <code>POST /api/open/v1/confirm</code>，使用原用户的 Authorization 请求头。批准传 true，取消传 false。只提交本次操作的检查点和确认令牌，不重发问题，也不使用布尔预授权。</p>
      <pre v-pre>{
  "agentId": 1,
  "sessionId": "conversation-001",
  "checkpointId": "从 confirmation.checkpointId 取值",
  "token": "从 confirmation.token 取值",
  "approved": true
}</pre>
      <p class="body-copy">兼容入口从 <code>output.confirmation</code> 读取待办，继续调用原 <code>/api/v1/apps/{APP_ID}/completion</code>。保留 <code>input.session_id</code>、实体与标签等原始约束，确认时无需再次传 prompt，也不能追加附件。只查待办时传 <code>"aic4j_confirmation": {}</code>，提交决定时在 parameters 中使用以下扩展字段。写入结果不明时先核对下游状态，避免重复提交。</p>
      <pre v-pre>{ "parameters": {
  "aic4j_confirmation": {
    "checkpointId": "待办检查点",
    "token": "本次操作令牌",
    "approved": false
  }
} }</pre>
      <h2 id="access-voice">第三方语音与记忆</h2><p class="body-copy">启用三段式语音后，可调用 <code>POST /api/open/v1/agents/{agentId}/voice/asr</code> 上传 WAV，调用 <code>POST /api/open/v1/agents/{agentId}/voice/tts</code> 合成音频。两个接口均使用绑定用户和智能体的短期令牌；文字对话仍调用聊天接口。</p><p class="body-copy">第三方记忆接口位于 <code>/api/open/v1/agents/{agentId}/memory-libraries/{libraryId}</code>：支持条目搜索、添加、异步抽取、任务查询与重试、更新、删除和按实体清除。添加和异步抽取须提供 <code>Idempotency-Key</code>；服务端按令牌用户、智能体挂载、读写权限及规则限制操作。</p>
      <p class="body-copy">对话结果 <code>memoryWrite.tasks</code> 中的 libraryId 与 taskId 可用于调用 <code>POST /api/open/v1/agents/{agentId}/memory-libraries/{libraryId}/tasks/{taskId}/query</code>；<code>entityId</code> 可以省略，填写时必须等于用户令牌绑定的 ID。</p>
      <h2 id="access-deploy">部署与边界</h2>
      <p class="body-copy">每次请求都重新核对令牌有效期、签发凭据、租户、智能体、命名空间和实体。共享实体的两把密钥分别限流，轮换一把不会让另一把失效。遇到 401 请核对登录态和凭据，遇到 429 按 <code>Retry-After</code> 等待，遇到 409 先核对原请求和待办。确认外部写入前，要求下游支持幂等与结果查询。</p>
      <p class="body-copy">管理账号登录后由服务端确定工作区，业务数据、后台任务和对外凭据按租户隔离。接入方仍须自行验证最终用户与实体 ID 的归属。对外部署时，应启用 HTTPS、保护管理接口，并实施流量限制和安全审计；请保护主密钥文件、数据库和 Redis 的访问权限。</p>
    </section>
    </div>
  </div>
</template>

<style scoped>
/* 异步加载调试台时预留一屏，让首次跳转准确停在模式切换处。 */
.debug-area { min-height: 100dvh; }
.debug-modes { display: flex; align-items: center; flex-wrap: wrap; gap: 6px; margin: 0 0 18px; scroll-margin-top: 14px; }
.debug-modes button { background: #fff; font-weight: 500; border: 1px solid #dce6f5; color: #35496a; border-radius: 7px; padding: 9px 20px; }
.debug-modes button:hover { border-color: #81afff; }
.debug-modes button[aria-pressed=true] { color: white; background: #225be5; border-color: #225be5; }
.debug-modes span { padding: 4px 8px; color: #536980; font-size: 13px; line-height: 1.7; }
.reading { display: grid; grid-template-columns: clamp(210px, 16vw, 250px) minmax(0, 1fr); gap: 20px; }
.reading.full-page { grid-template-columns: minmax(0, 1fr); }
.docs-card { min-width: 0; padding: clamp(22px, 2.3vw, 38px); border-color: #e4ebf5; }
.docs-card > h2 { margin: 32px 0 12px; padding-top: 22px; border-top: 1px solid #ebeff6; color: #152d50; font-weight: 600; font-size: 20px; line-height: 1.5; }
.docs-card > h2:first-child { margin-top: 0; padding-top: 0; border: 0; }
.docs-card :deep([id]) { scroll-margin-top: 16px; }
.lead,.body-copy { font-size: 15px; line-height: 1.9; color: #425975; overflow-wrap: anywhere; margin: 10px 0 16px; }
.docs-card :deep(.technical-guide p) { font-size: 15px; line-height: 1.9; color: #425975; overflow-wrap: anywhere; }
.docs-card :deep(.technical-guide h3) { padding-top: 16px; border-top: 1px solid #e8eef6; font-size: 19px; }
@media (max-width: 1099px) {
  .reading { grid-template-columns: minmax(0, 1fr); gap: 12px; }
}
@media (max-width: 760px) {
  .docs-card > h2, .docs-card :deep(.technical-guide h3) { font-size: 17px; }
  .lead, .body-copy, .docs-card :deep(.technical-guide p) { font-size: 14px; }
}
.access-form { display: flex; gap: 10px; margin: 20px 0; }.access-form input,.access-form select { max-width: 260px; }.issued { padding: 14px; margin: 12px 0; background: #eff8ff; border: 1px solid #add4fa; border-radius: 7px; }.issued strong,.issued code { display: block; margin-bottom: 8px; overflow-wrap: anywhere; }.docs pre { padding: 16px; background: #f4f7fb; border-radius: 7px; overflow: auto; line-height: 1.6; }@media(max-width: 900px) { .arch-nodes,.arch-resources,.access-form { flex-wrap: wrap; }.arch-nodes div,.arch-resources div { min-width: 35%; }.explain-grid { grid-template-columns: 1fr; } }
</style>
