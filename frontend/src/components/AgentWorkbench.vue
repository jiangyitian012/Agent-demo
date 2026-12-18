<script>
import { request, jsonRequest } from '../api'
import AgentMemoryMounts from '../views/config/AgentMemoryMounts.vue'
import VoiceDebug from './VoiceDebug.vue'

/** 将模型、提示词、知识与记忆集中到智能体配置和调试工作区。 */
export default {
  components: { AgentMemoryMounts, VoiceDebug },
  props: { agent: { type: Object, required: true } },
  emits: ['back'],
  data() {
    return {
      form: { ...this.agent }, models: [], prompts: [], knowledge: [], error: '', notice: '', saving: false,
      userId: 'demo-user', sessionId: crypto.randomUUID(), message: '', messages: [], result: null, sending: false,
      entitiesText: '{}', toolModels: [], tab: 'text', executionNotice: '',
      settings: { historyTurns: 6, voiceMode: 'TEXT', asrConfigId: null, ttsConfigId: null, voiceId: 'stella' }, savedSettings: null
    }
  },
  async mounted() {
    try {
      const result = await Promise.all([request('/model-configs'), request('/catalog/prompts'), request('/catalog/knowledge'), request('/tool-models'), request('/agents/' + this.form.id + '/options')])
      this.models = result[0]; this.prompts = result[1]; this.knowledge = result[2]; this.toolModels = result[3]; this.settings = result[4]; this.savedSettings = { ...result[4] }
    } catch (error) { this.error = error.message }
  },
  computed: {
    prompt() { return this.prompts.find(function (item) { return item.id === this.form.promptId }, this) },
    asrModels() { return this.toolModels.filter(function (item) { return item.capability === 'ASR' }) },
    ttsModels() { return this.toolModels.filter(function (item) { return item.capability === 'TTS' }) }
  },
  methods: {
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
    newSession() { this.sessionId = crypto.randomUUID(); this.messages = []; this.result = null; this.executionNotice = '' },
    async send() {
      if (!this.message.trim() || !this.userId.trim() || this.sending) return
      this.sending = true; this.error = ''
      const content = this.message.trim()
      try {
        const memoryEntities = JSON.parse(this.entitiesText || '{}')
        if (!memoryEntities || Array.isArray(memoryEntities) || typeof memoryEntities !== 'object') throw new Error('记忆实体字段须为 JSON 对象')
        const result = await request('/graph/chat', jsonRequest('POST', {
          agentId: this.form.id, userId: this.userId.trim(), sessionId: this.sessionId, message: content, memoryEntities
        }))
        this.messages.push({ role: '用户', text: content }, { role: '智能体', text: result.response })
        this.message = ''; this.result = result
        const notes = []
        if (result.retrieval && result.retrieval.knowledgeReason) notes.push(result.retrieval.knowledgeReason)
        if (result.retrieval && result.retrieval.memoryStatus === 'FAILED') notes.push('长期记忆读取失败，请检查记忆库')
        if (result.memoryWrite && result.memoryWrite.status === 'FAILED') notes.push('长期记忆任务创建失败')
        if (result.memoryWrite && result.memoryWrite.status === 'QUEUED') notes.push('长期记忆正在异步抽取，可在记忆库任务中查看状态')
        this.executionNotice = notes.join('；')
      } catch (error) { this.error = error.message } finally { this.sending = false }
    }
  }
}
</script>

<template>
  <div class="page-heading"><div><button class="subtle" @click="$emit('back')">← 返回智能体</button><h1>{{ form.name }} · 配置</h1><p>集中配置模型、知识和记忆，并用实体 ID 进行对话调试。</p></div><button class="primary" :disabled="saving" @click="save">{{ saving ? '保存中…' : '保存配置' }}</button></div>
  <div v-if="error" class="error">{{ error }}</div><div v-if="notice" class="success">{{ notice }}</div>
  <div class="agent-workbench">
    <section class="card setup">
      <h2>模型与提示词</h2>
      <div class="form-field"><label>选择已配置的模型</label><select @change="selectModel"><option value="">{{ form.provider }} / {{ form.model }}</option><option v-for="item in models" :key="item.id" :value="item.id">{{ item.name }} · {{ item.provider }} / {{ item.model }}</option></select><p>当前：{{ form.provider }} / {{ form.model }}</p></div>
      <div class="form-field"><label>提示词模板</label><select v-model="form.promptId"><option :value="null">使用默认提示词</option><option v-for="item in prompts" :key="item.id" :value="item.id">{{ item.name }}</option></select><pre v-if="prompt">{{ prompt.content }}</pre><p>在“提示词模板”中维护模板内容。</p></div>
      <h2>短期记忆</h2><div class="form-field"><label>携带历史对话轮数</label><input v-model.number="settings.historyTurns" type="number" min="0" max="30" step="1"><p>每轮包含用户消息和智能体回答；0 表示只使用当前输入。长期记忆不受此设置影响。</p></div>
      <h2>语音管线</h2><div class="form-field"><label>交互方式</label><select v-model="settings.voiceMode"><option value="TEXT">纯文本（仅对话模型）</option><option value="CASCADE">三段式（识别 → 对话 → 合成）</option></select></div>
      <template v-if="settings.voiceMode === 'CASCADE'"><div class="form-field"><label>识别 ASR</label><select v-model="settings.asrConfigId"><option :value="null">选择语音识别模型</option><option v-for="item in asrModels" :key="item.id" :value="item.id">{{ item.name }}</option></select></div><div class="form-field"><label>对话 LLM</label><input :value="form.provider + ' / ' + form.model" disabled></div><div class="form-field"><label>合成 TTS</label><select v-model="settings.ttsConfigId"><option :value="null">选择语音合成模型</option><option v-for="item in ttsModels" :key="item.id" :value="item.id">{{ item.name }}</option></select></div><div class="form-field"><label>音色</label><select v-model="settings.voiceId"><option value="stella">海星 · 女声</option><option value="tide">暗潮 · 男声</option></select><p>模型在“模型配置”中维护；配置保存后可使用语音调试。</p></div></template>
      <h2>知识库</h2><div class="form-field"><label>绑定知识库</label><select v-model="form.knowledgeId"><option :value="null">不使用知识库</option><option v-for="item in knowledge" :key="item.id" :value="item.id">{{ item.name }}</option></select><p>已配置向量和重排序模型时，默认召回 20 条并保留最相关的 5 条。</p></div>
      <h2>长期记忆</h2><p class="hint">挂载记忆库并指定实体 ID 来源。相同实体在不同会话中可使用同一份长期记忆。</p><AgentMemoryMounts :agent-id="form.id" :editable="true" />
    </section>
    <section class="card debug">
      <div class="card-head"><div><h2>对话调试</h2><p>调试使用已保存的智能体配置。</p></div><button class="subtle" @click="newSession">新建会话</button></div>
      <div class="form-field"><label>实体 ID / userId</label><input v-model="userId" @change="newSession" placeholder="输入接入方的稳定用户 ID"><p>更换会话保留同一实体的长期记忆；更换实体 ID 将隔离记忆。</p></div>
      <details><summary>自定义记忆实体字段（可选）</summary><input v-model="entitiesText" @change="newSession" placeholder='例如 {"customerId":"客户001"}'><p class="hint">切换实体字段后会自动创建新会话，避免混用历史。</p></details>
      <div class="debug-tabs"><button :class="{ active: tab === 'text' }" @click="tab = 'text'">文本调试</button><button :class="{ active: tab === 'voice' }" @click="tab = 'voice'">语音调试</button></div>
      <template v-if="tab === 'text'"><div class="chat"><div v-if="!messages.length" class="hint">保存配置后发送消息，查看回答和当前图运行结果。</div><div v-for="(item, index) in messages" :key="index" class="chat-message"><strong>{{ item.role }}</strong><p>{{ item.text }}</p></div></div>
      <form @submit.prevent="send"><textarea v-model="message" rows="3" placeholder="输入消息" @keydown.ctrl.enter.prevent="send"></textarea><div class="send-row"><span class="hint">会话 {{ sessionId.slice(0, 8) }}</span><button class="primary" :disabled="sending || !userId.trim()">{{ sending ? '运行中…' : '发送' }}</button></div></form>
      <p v-if="executionNotice" class="hint">{{ executionNotice }}</p><details v-if="result && result.evidence && result.evidence.length"><summary>查看知识来源（{{ result.evidence.length }} 条）</summary><p v-for="hit in result.evidence" :key="hit.chunkId"><strong>{{ hit.title }} · 分片 {{ hit.chunkId }}</strong><br>{{ hit.quoteText }}</p></details>
      <details v-if="result"><summary>查看图执行结果</summary><pre>{{ JSON.stringify(result, null, 2) }}</pre></details></template>
      <VoiceDebug v-else-if="savedSettings" :key="sessionId" :agent-id="form.id" :user-id="userId" :session-id="sessionId" :settings="savedSettings" :entities-text="entitiesText" />
    </section>
  </div>
</template>

<style scoped>
.agent-workbench{display:grid;grid-template-columns:minmax(360px,1fr) minmax(360px,1fr);gap:20px}.setup,.debug{padding:24px}.setup h2{margin:20px 0 10px}.setup h2:first-child{margin-top:0}.form-field p,.hint{font-size:12px;color:#71839a;line-height:1.6}.setup pre,.debug pre{white-space:pre-wrap;word-break:break-word;max-height:220px;overflow:auto;padding:12px;background:#f5f8fc;border-radius:6px}.chat{min-height:180px;max-height:420px;overflow:auto;margin:20px 0;padding:16px;background:#f7f9fc;border-radius:8px}.chat-message{margin-bottom:16px}.chat-message p{white-space:pre-wrap;margin:6px 0}.send-row{display:flex;justify-content:space-between;align-items:center;margin:10px 0}.debug details{margin:12px 0}.debug summary{cursor:pointer;color:#41628a}.debug-tabs{display:flex;gap:10px;border-bottom:1px solid #dce7f5;margin-top:18px}.debug-tabs button{background:none;border:0;border-bottom:2px solid transparent;padding:10px;cursor:pointer}.debug-tabs button.active{border-color:#2558e5;color:#2558e5}@media(max-width:1050px){.agent-workbench{grid-template-columns:1fr}}
</style>
