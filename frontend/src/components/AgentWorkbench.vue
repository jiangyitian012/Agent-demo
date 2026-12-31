<script>
import { request, jsonRequest } from '../api'
import {
  ApiOutlined, ArrowLeftOutlined, AudioOutlined, BookOutlined, ControlOutlined, DatabaseOutlined,
  HistoryOutlined, MessageOutlined, PlusOutlined, SaveOutlined, SendOutlined, SoundOutlined, ThunderboltOutlined
} from '@ant-design/icons-vue'
import AgentConversation from './AgentConversation.vue'
import AgentPlugins from './AgentPlugins.vue'
import AgentSkillMounts from './AgentSkillMounts.vue'
import ToolApproval from './graph/ToolApproval.vue'
import RetrievalTrace from './graph/RetrievalTrace.vue'
import { entities, needsConfirmation, pretty, submitTurn, pendingScopes, rememberScope } from './graph/flow'
import VoiceDebug from './VoiceDebug.vue'
import { hasPermission } from '../permissions'

/** 将模型、提示词、知识与记忆集中到智能体配置和调试工作区。 */
export default {
  components: {
    AgentConversation, AgentPlugins, AgentSkillMounts, ToolApproval, RetrievalTrace, VoiceDebug,
    ApiOutlined, ArrowLeftOutlined, AudioOutlined, BookOutlined, ControlOutlined, DatabaseOutlined,
    HistoryOutlined, MessageOutlined, PlusOutlined, SaveOutlined, SendOutlined, SoundOutlined, ThunderboltOutlined
  },
  props: { agent: { type: Object, required: true }, readOnly: { type: Boolean, default: false } },
  emits: ['back'],
  data() {
    return {
      form: { promptId: null, knowledgeId: null, ...this.agent }, saved: pendingScopes(), models: [], prompts: [], knowledge: [], error: '', notice: '', saving: false,
      userId: 'demo-user', sessionId: crypto.randomUUID(), message: '', messages: [], result: null, sending: false, scope: null, voiceLocked: false, owner: sessionStorage.getItem('aic4j:graph-owner'),
      entitiesText: '{}', toolModels: [], tab: 'text', executionNotice: '', memoryTaskNotice: '', memoryTaskTimer: null, memoryTaskVersion: 0, fullSource: null,
      settings: { reviewMode: 'EVIDENCE', historyTurns: 6, historyArchiveEnabled: false, voiceMode: 'TEXT', asrConfigId: null, ttsConfigId: null, voiceId: 'stella' }, savedSettings: null
    }
  },
  async mounted() {
    try {
      const result = await Promise.all([hasPermission('tenant.models.read') ? request('/model-configs') : Promise.resolve([]), hasPermission('tenant.prompts.read') ? request('/catalog/prompts') : Promise.resolve([]), hasPermission('tenant.knowledge.read') ? request('/catalog/knowledge') : Promise.resolve([]), hasPermission('tenant.models.read') ? request('/tool-models') : Promise.resolve([]), request('/agents/' + this.form.id + '/options')])
      this.models = result[0].filter(function (item) { return item.ready !== false }); this.prompts = result[1]; this.knowledge = result[2]; this.toolModels = result[3].filter(function (item) { return item.ready !== false }); this.settings = { reviewMode: 'EVIDENCE', ...result[4] }; this.savedSettings = { ...this.settings }
    } catch (error) { this.error = error.message }
  },
  beforeUnmount() { this.stopMemoryTaskWatch() },
  computed: {
    canEditSettings() { return !this.readOnly && hasPermission('tenant.models.read') && hasPermission('tenant.prompts.read') && hasPermission('tenant.knowledge.read') && hasPermission('tenant.memory.read') },
    canReadTools() { return hasPermission('tenant.tools.read') },
    canBindTools() { return this.canEditSettings && hasPermission('tenant.tools.bind') },
    canReadSkills() { return hasPermission('tenant.skills.read') },
    canDebug() { return hasPermission('tenant.graph.run') && hasPermission('tenant.knowledge.read') && hasPermission('tenant.memory.read') },
    canReadMemory() { return hasPermission('tenant.memory.read') },
    canWriteMemory() { return hasPermission('tenant.memory.write') },
    routeSummary() {
      if (!this.result || !this.result.dpl) return null
      const lookup = { NOT_REQUIRED: '未查询（本轮不需要）', MISSING_ENTITY_ID: '缺少实体标识', BLOCKED: '尚未确定资料', TIMEOUT: '检索超时', NOT_CONFIGURED: '未配置', UNAVAILABLE: '不可用或无权限', NOT_EXECUTED: '规划不可用，未查询', HIT: '已命中', NO_HIT: '未命中', READ: '已读取', FAILED: '执行失败' }
      const planning = { FAST_PATH: '独立寒暄快速路由', MODEL_TOOL: '模型工具规划', MODEL_JSON: '结构化规划', NO_RESOURCES: '无可用资源', UNAVAILABLE: '规划不可用', FAILED: '规划失败' }
      const retrieval = this.result.retrieval || {}
      return { knowledge: lookup[retrieval.knowledgeStatus] || retrieval.knowledgeStatus || '—', memory: lookup[retrieval.memoryStatus] || retrieval.memoryStatus || '—', skill: this.result.skill && this.result.skill.name ? this.result.skill.name : '未触发', planning: planning[this.result.dpl.planningStatus] || this.result.dpl.planningStatus || '—' }
    },
    recoverable() {
      return this.saved.filter(function (scope) { return scope.agentId === this.form.id }, this)
    },
    pending() { return needsConfirmation(this.result) },
    locked() { return this.sending || this.pending || this.voiceLocked },
    prompt() { return this.prompts.find(function (item) { return item.id === this.form.promptId }, this) },
    asrModels() { return this.toolModels.filter(function (item) { return item.capability === 'ASR' }) },
    ttsModels() { return this.toolModels.filter(function (item) { return item.capability === 'TTS' }) }
  },
  methods: {
    pretty,
    selectModel(event) {
      const model = this.models.find(function (item) { return String(item.id) === event.target.value })
      if (model) { this.form.provider = model.provider; this.form.model = model.model }
    },
    async save() {
      this.saving = true; this.error = ''; this.notice = ''
      try {
        this.settings = await request('/agents/' + this.form.id + '/options/workspace', jsonRequest('PUT', { agent: this.form, options: this.settings })); this.savedSettings = { ...this.settings }
        this.notice = '智能体配置已保存。记忆挂载在其配置窗口中单独保存。'
      } catch (error) { this.error = error.message } finally { this.saving = false }
    },
    newSession() { this.stopMemoryTaskWatch(); this.sessionId = crypto.randomUUID(); this.messages = []; this.result = null; this.fullSource = null; this.scope = null; this.executionNotice = ''; this.memoryTaskNotice = '' },
    stopMemoryTaskWatch() {
      this.memoryTaskVersion++
      if (this.memoryTaskTimer) clearTimeout(this.memoryTaskTimer)
      this.memoryTaskTimer = null
    },
    watchMemoryTasks(tasks) {
      this.stopMemoryTaskWatch()
      const self = this; const version = this.memoryTaskVersion; let attempts = 0
      this.memoryTaskNotice = '长期记忆正在异步抽取…'
      async function poll() {
        if (version !== self.memoryTaskVersion) return
        try {
          const states = await Promise.all(tasks.map(function (item) {
            return request('/memory-libraries/' + encodeURIComponent(item.libraryId) + '/tasks/' + encodeURIComponent(item.taskId))
          }))
          if (version !== self.memoryTaskVersion) return
          const waiting = states.some(function (item) { return ['PENDING', 'RUNNING', 'RETRY'].includes(item.status) })
          const failed = states.some(function (item) { return ['FAILED', 'CANCELLED', 'EXPIRED'].includes(item.status) })
          if (waiting && ++attempts < 60) {
            self.memoryTaskNotice = '长期记忆正在异步抽取…'
            self.memoryTaskTimer = setTimeout(poll, 2000)
          } else if (waiting) self.memoryTaskNotice = '记忆仍在处理，可在记忆库的抽取任务中查看。'
          else if (failed) self.memoryTaskNotice = '部分记忆任务未完成，请在记忆库的抽取任务中查看。'
          else {
            const total = states.reduce(function (sum, item) { return sum + (Number(item.resultCount) || 0) }, 0)
            self.memoryTaskNotice = total ? '长期记忆抽取完成，新增或更新 ' + total + ' 条。' : '长期记忆抽取完成，本轮没有新增记忆。'
          }
        } catch (error) {
          if (version === self.memoryTaskVersion) self.memoryTaskNotice = '暂时无法读取记忆任务状态，请在记忆库中查看。'
        }
      }
      void poll()
    },
    sourceLabel(hit) {
      let page = ''
      try {
        const meta = typeof hit.metadataJson === 'string' ? JSON.parse(hit.metadataJson || '{}') : (hit.metadataJson || {})
        if (Array.isArray(hit.sourcePages) && hit.sourcePages.length) page = ' · PDF 第 ' + hit.sourcePages.join('、') + ' 页'
        else if (meta.pdfPage) page = ' · PDF 第 ' + meta.pdfPage + ' 页'
        else if (Array.isArray(meta.headingPath)) {
          const title = meta.headingPath.find(function (item) { return /^第\s*\d+\s*页$/.test(item) })
          if (title) page = ' · PDF ' + title
        }
      } catch (error) { /* 旧数据可能没有结构化页码。 */ }
      return (hit.title || '未命名文档') + (hit.unitTitle ? ' · ' + hit.unitTitle : '') + ' · 版本 ' + (hit.versionNo || '—') + page + ' · 分片 ' + hit.chunkId
    },
    async viewFullSource(id) {
      try { this.fullSource = await request('/knowledge/units/' + encodeURIComponent(id)) }
      catch (error) { this.error = error.message }
    },
    // 当前智能体产生的文本或语音待办可在文本区找回，恢复前由服务端核验身份。
    async restoreTool(scope) {
      if (this.locked || scope.agentId !== this.form.id) return
      this.sending = true; this.error = ''
      try {
        const result = await request('/graph/pending', jsonRequest('POST', scope))
        rememberScope(scope, result, this.owner)
        if (result.status === 'NONE') { this.notice = '当前会话已无待确认操作。'; return }
        this.newSession()
        this.scope = scope; this.sessionId = scope.sessionId; this.userId = scope.userId
        this.entitiesText = JSON.stringify(scope.memoryEntities || {})
        this.acceptResult(result)
      } catch (error) { this.error = error.message }
      finally { this.sending = false; this.saved = pendingScopes() }
    },
    async send() {
      if (!this.message.trim() || !this.userId.trim() || this.locked) return
      this.sending = true; this.error = ''
      const content = this.message.trim()
      try {
        this.scope = { agentId: this.form.id, userId: this.userId, sessionId: this.sessionId, memoryEntities: entities(this.entitiesText) }
        const result = await submitTurn(this, this.scope, { message: content })
        this.messages.push({ role: '用户', text: content }); this.message = ''
        this.acceptResult(result)
      } catch (error) { this.error = error.message } finally { this.sending = false; this.saved = pendingScopes() }
    },
    // 工具确认恢复的是原对话，所以这里只追加最终回答，不重复加入用户输入。
    acceptResult(result) {
        this.result = result; this.fullSource = null
        rememberScope(this.scope, result, this.owner)
        this.saved = pendingScopes()
        if (!this.pending) this.messages.push({ role: '智能体', text: result.response || '本次操作已结束。' })
        const notes = []
        if (result.retrieval && result.retrieval.knowledgeReason) notes.push(result.retrieval.knowledgeReason)
        if (result.retrieval && result.retrieval.knowledgeBudgetNote) notes.push(result.retrieval.knowledgeBudgetNote)
        if (result.retrieval && result.retrieval.memoryReason) notes.push(result.retrieval.memoryReason)
        if (result.memoryWrite && result.memoryWrite.status === 'FAILED') notes.push('长期记忆任务创建失败')
        if (result.memoryWrite && result.memoryWrite.status === 'NO_PERMISSION') notes.push('当前账号没有长期记忆写入权限，本轮未写入长期记忆')
        if (result.memoryWrite && result.memoryWrite.status === 'QUEUED') this.watchMemoryTasks(result.memoryWrite.tasks || [])
        else { this.stopMemoryTaskWatch(); this.memoryTaskNotice = '' }
        this.executionNotice = notes.join('；')

    }
  }
}
</script>

<template>
  <button class="page-back" type="button" @click="$emit('back')">
    <ArrowLeftOutlined aria-hidden="true" />返回智能体
  </button>
  <div class="page-heading agent-heading">
    <div>
      <div class="agent-title"><h1>{{ form.name }}</h1><span>智能体配置</span></div>
      <p>配置模型、知识和记忆，保存后即可在对话中验证效果。</p>
    </div>
    <button v-if="canEditSettings" class="primary" :disabled="saving || locked" @click="save">
      <SaveOutlined aria-hidden="true" /> {{ saving ? '保存中…' : '保存配置' }}
    </button>
  </div>
  <div v-if="error" class="error" role="alert">{{ error }}</div>
  <div v-if="notice" class="success" role="status">{{ notice }}</div>
  <div class="agent-workbench" :class="{ 'setup-only': !canDebug }">
    <div class="setup">
      <p v-if="!readOnly && !canEditSettings" class="hint">编辑配置需要查看模型、提示词、知识库和记忆库。</p>
      <fieldset :disabled="!canEditSettings || locked" class="settings-fields">
        <section class="card settings-block">
          <h2><ControlOutlined aria-hidden="true" />模型与提示词</h2>
          <div class="form-field">
            <label for="agent-model">对话模型</label>
            <select id="agent-model" @change="selectModel">
              <option value="">{{ form.provider }} / {{ form.model }}</option>
              <option v-for="item in models" :key="item.id" :value="item.id">{{ item.name }} · {{ item.provider }} / {{ item.model }} · {{ item.engine === 'SPRING_AI' ? 'Spring AI' : '直连' }}</option>
            </select>
          </div>
          <div class="form-field">
            <label for="agent-prompt">提示词模板</label>
            <select id="agent-prompt" v-model="form.promptId">
              <option :value="null">使用默认提示词</option>
              <option v-for="item in prompts" :key="item.id" :value="item.id">{{ item.name }}</option>
            </select>
            <div v-if="prompt" class="prompt-preview">
              <div class="preview-label">模板预览 <span>可在“提示词模板”中编辑</span></div>
              <pre>{{ prompt.content }}</pre>
            </div>
          </div>
          <div class="form-field">
            <label for="review-mode">回答校对策略</label>
            <select id="review-mode" v-model="settings.reviewMode">
              <option value="EVIDENCE">有知识证据时校对（默认）</option>
              <option value="ALWAYS">始终校对</option>
              <option value="OFF">关闭模型校对</option>
            </select>
            <p>校对会额外调用模型检查草稿。关闭后仍保留格式和权限校验，请对照原文检查引用。</p>
          </div>
        </section>

        <section class="card settings-block">
          <h2><HistoryOutlined aria-hidden="true" />短期记忆</h2>
          <div class="form-field">
            <div class="turns">
              <label for="history-turns">携带历史对话轮数</label>
              <div><input id="history-turns" v-model.number="settings.historyTurns" type="number" min="0" max="30" step="1">轮</div>
            </div>
            <p>一问一答为一轮，最多保留 30 轮。设为 0 时只使用本次输入，长期记忆不受影响。</p>
          </div>
          <div class="form-field">
            <label class="archive-toggle">保留较早对话摘录
              <input v-model="settings.historyArchiveEnabled" type="checkbox" role="switch" :disabled="settings.historyTurns === 0">
            </label>
            <p>从本次会话更早的消息中保留部分原文，随检查点保存。关闭或轮数设为 0 后，后续请求不再使用摘录。</p>
          </div>
        </section>

        <section class="card settings-block">
          <h2><SoundOutlined aria-hidden="true" />语音管线</h2>
          <div class="form-field">
            <label for="agent-voice">交互方式</label>
            <select id="agent-voice" v-model="settings.voiceMode">
              <option value="TEXT">纯文本（仅对话模型）</option>
              <option value="CASCADE">三段式（识别 → 对话 → 合成）</option>
            </select>
          </div>
          <template v-if="settings.voiceMode === 'CASCADE'">
            <div class="voice-fields">
              <div class="form-field"><label for="agent-asr">识别 ASR</label>
                <select id="agent-asr" v-model="settings.asrConfigId"><option :value="null">选择语音识别模型</option><option v-for="item in asrModels" :key="item.id" :value="item.id">{{ item.name }}</option></select>
              </div>
              <div class="form-field"><label for="agent-llm">对话 LLM</label><input id="agent-llm" :value="form.provider + ' / ' + form.model" disabled></div>
              <div class="form-field"><label for="agent-tts">合成 TTS</label>
                <select id="agent-tts" v-model="settings.ttsConfigId"><option :value="null">选择语音合成模型</option><option v-for="item in ttsModels" :key="item.id" :value="item.id">{{ item.name }}</option></select>
              </div>
              <div class="form-field"><label for="agent-voice-id">音色</label>
                <select id="agent-voice-id" v-model="settings.voiceId"><option value="stella">海星 · 女声</option><option value="tide">暗潮 · 男声</option></select>
              </div>
            </div>
            <p class="hint">模型在“模型配置”中维护。保存配置后可使用语音调试。</p>
          </template>
        </section>

        <section class="card settings-block">
          <h2><BookOutlined aria-hidden="true" />知识库</h2>
          <div class="form-field">
            <label for="agent-knowledge">绑定知识库</label>
            <select id="agent-knowledge" v-model="form.knowledgeId"><option :value="null">不使用知识库</option><option v-for="item in knowledge" :key="item.id" :value="item.id">{{ item.name }}</option></select>
            <p>配置向量和重排序模型后，默认召回 20 条，保留最相关的 5 条。</p>
          </div>
          <h2><DatabaseOutlined aria-hidden="true" />长期记忆</h2>
          <p class="hint">挂载记忆库并指定实体 ID 来源。同一实体可跨会话使用长期记忆。</p>
          <AgentMemoryMounts v-if="canReadMemory" :agent-id="form.id" :editable="canEditSettings && canWriteMemory" />
        </section>

        <section class="card settings-block">
          <h2><ApiOutlined aria-hidden="true" />MCP 与工具</h2>
          <AgentPlugins v-if="canReadTools" :agent-id="form.id" :editable="canBindTools" />
          <p v-else class="hint">当前账号没有工具查看权限。</p>
          <h2><ThunderboltOutlined aria-hidden="true" />技能库</h2>
          <AgentSkillMounts v-if="canReadSkills" :agent-id="Number(form.id)" :editable="canEditSettings" />
          <p v-else class="hint">当前账号没有技能查看权限。</p>
        </section>
      </fieldset>
    </div>

    <section v-if="canDebug" class="card debug">
      <div class="debug-heading">
        <h2><MessageOutlined aria-hidden="true" />对话调试</h2>
        <button class="subtle" :disabled="locked" @click="newSession"><PlusOutlined aria-hidden="true" /> 新建会话</button>
      </div>
      <p class="hint">调试使用已保存的智能体配置。</p>
      <div class="form-field">
        <label for="debug-user">实体 ID / userId</label>
        <input id="debug-user" v-model="userId" :disabled="locked" @change="newSession" placeholder="输入接入方的稳定用户 ID">
        <p>新会话保留同一实体的长期记忆。ID 区分大小写和首尾空格。</p>
      </div>
      <details class="entities"><summary>自定义记忆实体字段（可选）</summary>
        <input v-model="entitiesText" :disabled="locked" @change="newSession" aria-label="自定义记忆实体字段" placeholder='例如 {"customerId":"客户001"}'>
        <p class="hint">更换实体字段会自动创建会话，避免混用历史。</p>
      </details>
      <div class="debug-tabs" role="group" aria-label="调试方式">
        <button :class="{ active: tab === 'text' }" :aria-pressed="tab === 'text'" :disabled="locked" @click="tab = 'text'"><MessageOutlined aria-hidden="true" />文本调试</button>
        <button :class="{ active: tab === 'voice' }" :aria-pressed="tab === 'voice'" :disabled="locked" @click="tab = 'voice'"><AudioOutlined aria-hidden="true" />语音调试</button>
      </div>
      <template v-if="tab === 'text'">
        <div v-if="!pending && recoverable.length" class="resume-tools">
          <p class="hint">切换至原会话，重新核对未完成的工具操作</p>
          <button v-for="entry in recoverable" :key="entry.sessionId" class="subtle" :disabled="locked" @click="restoreTool(entry)">
            {{ entry.userId }} · {{ entry.sessionId.slice(0, 8) }}
          </button>
        </div>
        <AgentConversation class="chat" :messages="messages" />
        <ToolApproval v-if="pending" :scope="scope" :action="result.confirmation" @resolved="acceptResult" @working="sending = $event" />
        <form v-else class="message-box" @submit.prevent="send">
          <textarea v-model="message" rows="2" placeholder="输入消息" aria-label="输入消息" @keydown.ctrl.enter.prevent="send"></textarea>
          <div class="send-row">
            <span class="hint">会话 {{ sessionId.slice(0, 8) }}</span>
            <small>Ctrl + Enter</small>
            <button class="primary" :disabled="locked || !message.trim() || !userId.trim()">
              <SendOutlined aria-hidden="true" /> {{ sending ? '运行中…' : '发送' }}
            </button>
          </div>
        </form>
        <p v-if="executionNotice" class="hint">{{ executionNotice }}</p>
        <p v-if="memoryTaskNotice" class="hint" aria-live="polite">{{ memoryTaskNotice }}</p>
        <div v-if="routeSummary" class="route-summary">
          <strong>本轮资源使用</strong>
          <p>知识库：{{ routeSummary.knowledge }}　·　长期记忆：{{ routeSummary.memory }}</p>
          <p>技能：{{ routeSummary.skill }}　·　规划状态：{{ routeSummary.planning }}</p>
        </div>
        <details v-if="result && result.evidence && result.evidence.length">
          <summary>查看知识来源（{{ result.evidence.length }} 条）</summary>
          <div v-for="hit in result.evidence" :key="hit.chunkId">
            <p><strong>{{ sourceLabel(hit) }}</strong><br>{{ hit.quoteText }}</p>
            <p v-if="hit.unitStatus === 'PARTIAL_TO_MODEL'" class="hint">完整条目超出上下文预算，本次仅将命中片段发送给模型。</p>
            <button v-if="hit.unitId && hit.unitStatus === 'PARTIAL_TO_MODEL' && canDebug" class="subtle" @click="viewFullSource(hit.unitId)">查看完整条目</button>
            <pre v-if="fullSource && fullSource.unitId === hit.unitId">{{ fullSource.content }}</pre>
          </div>
        </details>
        <RetrievalTrace v-if="result" :retrieval="result.retrieval" :observation="result.observation" />
        <details v-if="result"><summary>查看图执行结果</summary><pre>{{ pretty(result) }}</pre></details>
      </template>
      <VoiceDebug v-else-if="savedSettings" :key="sessionId" :agent-id="form.id" :user-id="userId" :session-id="sessionId" :settings="savedSettings" :entities-text="entitiesText" @locked="voiceLocked = $event" />
    </section>
  </div>
</template>

<style scoped>
.agent-heading { align-items: center; gap: 16px; }
.agent-title { display: flex; align-items: center; gap: 12px; flex-wrap: wrap; }
.agent-heading .agent-title h1 { margin: 0; overflow-wrap: anywhere; }
.agent-title span {
  color: #2d5fc3; background: #e5efff; border-radius: 6px; padding: 4px 9px;
  font-size: 12px; font-weight: 500; line-height: 1.4;
}
.agent-heading .primary, .debug .send-row button, .debug-heading button {
  display: inline-flex; align-items: center; gap: 7px; flex-shrink: 0;
}
.agent-workbench { display: grid; grid-template-columns: minmax(0, 1fr) minmax(0, 1fr); gap: 22px; align-items: start; }
.agent-workbench.setup-only { grid-template-columns: minmax(0, 1fr); }
.settings-fields { border: none; margin: 0; padding: 0; min-width: 0; }
.setup, .debug, .settings-block, .form-field { min-width: 0; overflow-wrap: anywhere; }
.settings-block, .debug { padding: clamp(20px, 1.75vw, 28px); }
.settings-block + .settings-block { margin-top: 18px; }
.settings-block > h2, .debug-heading h2 {
  display: flex; align-items: center; gap: 10px; color: var(--aic-text);
  font-size: 17px; font-weight: 600; line-height: 1.45; margin: 0;
}
.settings-block > h2 { margin-bottom: 16px; }
.settings-block > h2:not(:first-child) { margin-top: 24px; padding-top: 22px; border-top: 1px solid var(--aic-border-soft); }
.settings-block > h2 .anticon, .debug-heading h2 .anticon {
  display: grid; place-items: center; font-size: 17px; width: 30px; height: 30px;
  color: #2563eb; background: #edf4ff; border-radius: 8px;
}
.agent-workbench .form-field { margin: 18px 0 0; }
.agent-workbench .form-field label { color: var(--aic-text-secondary); font-size: 14px; font-weight: 500; margin: 0 0 8px; }
.form-field p, .agent-workbench .hint, .route-summary p { font-size: 13px; color: var(--aic-text-muted); line-height: 1.7; margin: 7px 0 0; }
.prompt-preview { background: var(--aic-surface-muted); padding: 12px 14px; border-radius: 9px; margin-top: 10px; }
.preview-label { display: flex; justify-content: space-between; flex-wrap: wrap; gap: 6px; color: var(--aic-text-muted); font-size: 12px; }
.prompt-preview pre, .debug pre { overflow: auto; white-space: pre-wrap; word-break: break-word; margin: 6px 0 0; line-height: 1.7; }
.prompt-preview pre { font-family: inherit; font-size: 14px; max-height: 96px; color: var(--aic-text-secondary); }
.debug pre { max-height: 240px; padding: 12px; border-radius: 8px; background: var(--aic-surface-muted); }
.turns, .agent-workbench label.archive-toggle, .debug-heading {
  display: flex; align-items: center; justify-content: space-between; gap: 12px;
}
.agent-workbench .turns label { margin: 0; }
.turns div { display: flex; gap: 10px; align-items: center; color: var(--aic-text-secondary); }
.turns input { width: 86px; }
.archive-toggle { cursor: pointer; }
.archive-toggle input {
  appearance: none; cursor: pointer; padding: 3px; margin: 0; border: none; border-radius: 12px;
  width: 38px; height: 22px; min-height: 0; background: #bac8db;
}
.archive-toggle input::before { content: ''; display: block; width: 16px; height: 16px; background: white; border-radius: 50%; }
.archive-toggle input:checked { background: var(--aic-primary); }
.archive-toggle input:checked::before { transform: translateX(16px); }
.archive-toggle input:disabled { cursor: not-allowed; opacity: .55; }
.archive-toggle input:focus-visible, .debug-tabs button:focus-visible { outline: 2px solid var(--aic-primary); outline-offset: 3px; }
.voice-fields { display: grid; grid-template-columns: 1fr 1fr; column-gap: 14px; }
.settings-block :deep(.mounts) { padding: 6px 0 0; border: none; }
.debug-heading { flex-wrap: wrap; }
.debug-heading button { padding: 7px 12px; }
.debug details { margin-top: 12px; }
.debug details > input { margin-top: 8px; }
.debug summary { cursor: pointer; color: #3c62a1; font-size: 13px; }
.debug-tabs {
  display: flex; gap: 4px; margin-top: 20px; padding: 4px;
  background: var(--aic-surface-muted); border-radius: 10px;
}
.debug-tabs button {
  flex: 1; display: flex; align-items: center; justify-content: center; gap: 7px;
  border: 0; border-radius: 7px; padding: 9px 4px; color: var(--aic-text-muted); background: transparent;
}
.debug-tabs button:hover { color: var(--aic-primary); }
.debug-tabs button.active { color: var(--aic-primary); font-weight: 600; background: var(--aic-surface); box-shadow: 0 1px 5px #214a8521; }
.resume-tools button { margin: 6px 6px 0 0; white-space: normal; overflow-wrap: anywhere; }
.message-box { border: 1px solid var(--aic-border); padding: 12px; border-radius: 12px; }
.message-box:focus-within { border-color: #78a5ff; box-shadow: 0 0 0 3px #3b82f611; }
.message-box textarea, .message-box textarea:focus { display: block; resize: vertical; padding: 0; border: none; min-height: 60px; box-shadow: none; }
.send-row { display: flex; align-items: center; gap: 12px; margin-top: 8px; }
.send-row .hint { margin: 0 auto 0 0; font-size: 12px; }
.send-row small { color: var(--aic-text-muted); }
.route-summary { margin-top: 16px; padding: 14px; background: var(--aic-surface-muted); border-radius: 9px; }
/* 内容较短时让调试区跟随配置滚动，展开运行结果时恢复页面自然滚动。 */
@media(min-width: 1081px) and (min-height: 820px) {
  .debug:not(:has(.route-summary, details[open], .resume-tools, .voice-debug)) { position: sticky; top: 16px; }
}
@media(max-width: 1080px) {
  .agent-workbench { grid-template-columns: minmax(0, 1fr); gap: 18px; }
}
@media(max-width: 640px) {
  .agent-heading { flex-wrap: wrap; }
  .agent-workbench .settings-block, .agent-workbench .debug { padding: 16px; }
  .voice-fields { grid-template-columns: minmax(0, 1fr); }
  .send-row small { display: none; }
}
</style>
