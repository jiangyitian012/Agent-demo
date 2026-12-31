<script>
import { request, jsonRequest } from '../api'
import { BugOutlined, MessageOutlined } from '@ant-design/icons-vue'
import { canRunGraph } from '../shell/navigation'
import VisualDebug from './VisualDebug.vue'
import FlowMap from './graph/FlowMap.vue'
import RetrievalTrace from './graph/RetrievalTrace.vue'
import ToolApproval from './graph/ToolApproval.vue'
import { nodeInfo, entities, pretty, submitTurn, needsConfirmation, pendingScopes, rememberScope, sessionNamespace } from './graph/flow'

/**
 * 普通会话保留正常的记忆写入与外部工具确认能力。与单步调试的 runId 相互独立。
 * 每轮使用同一个会话标识与用户身份，暂停时冻结实体绑定，恢复时不重复插入用户原话。
 */
export default {
  components: { BugOutlined, MessageOutlined, VisualDebug, FlowMap, ToolApproval, RetrievalTrace },
  props: { identity: { type: Object, required: true } },
  data() {
    return {
      mode: 'debug', owner: sessionNamespace(this.identity), saved: pendingScopes(), agents: [], agentId: '', userKey: 'demo-user', sessionId: crypto.randomUUID(),
      message: '', messages: [], result: null, checkpoints: [], selected: 'nlu', selectedIndex: -1,
      sending: false, error: '', loadError: '', entitiesText: '{}', scope: null, refreshing: false
    }
  },
  async mounted() {
    if (!this.canRun) return
    try {
      this.agents = await request('/catalog/agents')
      if (this.agents.length) this.agentId = this.agents[0].id
    } catch (error) { this.loadError = error.message }
  },
  computed: {
    canRun() { return canRunGraph(this.identity) },
    activeNode() { return nodeInfo(this.selected) },
    trace() { return this.result?.trace || [] },
    pending() { return needsConfirmation(this.result) },
    locked() { return this.pending || this.sending || this.refreshing },
    formatted() {
      if (!this.result) return ''
      const node = this.selected
      const step = this.trace[this.selectedIndex]
      const detail = { context: 'retrieval', observe: 'observation', commit: 'response' }[node] || node
      // 同名节点再次执行时，优先展示当时记录的摘要，不混入其他尝试的最终值。
      if (step && this.trace.slice(this.selectedIndex + 1).some(function (item) { return item.node === node })) return pretty(step)
      if (node === 'await' && this.pending) return pretty({ status: this.result.status, requestId: this.result.requestId, operationId: this.result.confirmation.operationId })
      if (!step && this.trace.length) return '本轮未经过该节点。'
      return pretty({ step, result: this.result[detail] })
    },
    currentAgent() { return this.agents.find(function (item) { return item.id === this.agentId }, this) }
  },
  methods: {
    pretty,
    reset() {
      this.sessionId = crypto.randomUUID(); this.messages = []; this.message = ''; this.result = null
      this.checkpoints = []; this.error = ''; this.scope = null; this.selected = 'nlu'; this.selectedIndex = -1
    },
    showChat() { this.mode = 'chat'; this.saved = pendingScopes() },
    async recover(scope) {
      if (this.locked) return
      this.refreshing = true; this.error = ''
      try {
        const result = await request('/graph/pending', jsonRequest('POST', scope))
        rememberScope(scope, result, this.owner)
        if (result.status === 'NONE') { this.error = '该会话已无待确认操作。'; return }
        this.reset()
        this.agentId = scope.agentId; this.userKey = scope.userId; this.sessionId = scope.sessionId
        this.entitiesText = JSON.stringify(scope.memoryEntities || {}); this.scope = scope
        // 过期待办会由服务端结束，本次刷新也可能直接取得最终回复。
        this.refreshing = false
        await this.accept(result)
      } catch (error) { this.error = error.message }
      finally { this.refreshing = false; this.saved = pendingScopes() }
    },
    selectNode(id, index) {
      this.selected = id
      this.selectedIndex = index >= 0 ? index : this.trace.map(function (item) { return item.node }).lastIndexOf(id)
    },
    async send() {
      if (!this.message.trim() || !this.userKey.trim() || !this.agentId || this.locked) return
      const content = this.message.trim()
      this.sending = true; this.error = ''
      try {
        this.scope = { agentId: this.agentId, userId: this.userKey, sessionId: this.sessionId, memoryEntities: entities(this.entitiesText) }
        const result = await submitTurn(this, this.scope, { message: content })
        this.messages.push({ role: 'user', text: content })
        this.message = ''
        await this.accept(result)
      } catch (error) { this.error = error.message; this.saved = pendingScopes() } finally { this.sending = false }
    },
    async accept(result) {
      this.result = result
      rememberScope(this.scope, result, this.owner); this.saved = pendingScopes()
      if (!this.pending) this.messages.push({ role: 'assistant', text: result.response || '本次操作已结束。' })
      const index = this.trace.length - 1
      this.selectNode(this.pending ? 'await' : this.trace[index]?.node || 'nlu', index)
      await this.loadCheckpoints()
    },
    async loadCheckpoints() {
      if (this.refreshing) return
      this.refreshing = true
      try {
        const params = new URLSearchParams({ agentId: String(this.agentId), userKey: this.userKey, sessionId: this.sessionId })
        this.checkpoints = await request('/graph/history?' + params.toString())
      } catch (error) { this.error = error.message } finally { this.refreshing = false }
    },
    async clearCheckpoints() {
      if (this.locked || !window.confirm('确定删除当前会话的检查点吗？此操作无法撤销。')) return
      this.refreshing = true
      try {
        const params = new URLSearchParams({ agentId: String(this.agentId), userKey: this.userKey, sessionId: this.sessionId })
        await request('/graph/history?' + params.toString(), { method: 'DELETE' })
        this.reset()
      } catch (error) { this.error = error.message } finally { this.refreshing = false }
    }
  }
}
</script>

<template>
  <div v-if="!canRun" class="error">当前账号需要图运行、智能体查看、知识库查看和记忆库查看权限。</div>
  <template v-else>
  <div class="tabs session-tabs" role="group" aria-label="调试模式">
    <button type="button" :class="{ selected: mode === 'debug' }" :aria-pressed="mode === 'debug'" @click="mode = 'debug'">
      <BugOutlined aria-hidden="true" />可视化单步调试
    </button>
    <button type="button" :class="{ selected: mode === 'chat' }" :aria-pressed="mode === 'chat'" @click="showChat">
      <MessageOutlined aria-hidden="true" />普通对话与检查点<span v-if="saved.length"> · {{ saved.length }} 待核对</span>
    </button>
  </div>
  <VisualDebug v-if="mode === 'debug'" :agents="agents" :identity="identity" :load-error="loadError" />
  <template v-else>
  <div class="page-heading"><div><h1>图流程调试</h1><p>普通对话使用真实会话，按权限处理长期记忆。外部动作需要逐项确认。</p></div><button class="subtle" :disabled="locked" @click="reset">＋ 新建会话</button></div>
  <div v-if="error || loadError" class="error">{{ error || loadError }}</div>
  <section v-if="!pending && saved.length" class="resume-actions card">
    <strong>恢复未完成的工具确认</strong>
    <p>按原用户和实体重新核验。页面不会自动批准操作。</p>
    <button v-for="entry in saved" :key="entry.sessionId" type="button" :disabled="locked" class="subtle" @click="recover(entry)">
      智能体 {{ entry.agentId }} · {{ entry.userId }} · 会话 {{ entry.sessionId.slice(0, 8) }}
    </button>
  </section>
  <section class="card flow-card">
    <div class="card-head"><div><h2>对话处理流程</h2><p>节点按职责分组，选中节点或某次执行查看详情。</p></div><span class="pill">{{ pending ? '等待用户确认' : sending ? '正在执行' : result ? '本轮已结束' : '等待提问' }}</span></div>
    <div class="chart">
      <FlowMap :trace="trace" :next="pending ? 'await' : ''" :selected="selected" :selected-index="selectedIndex" :complete="!!result && !pending" @select="selectNode" />
      <RetrievalTrace :retrieval="result?.retrieval" :observation="result?.observation" />
    </div>
  </section>
  <div class="workspace">
    <section class="card chat-panel">
      <div class="card-head"><div><h2>对话调试</h2><p>{{ currentAgent ? currentAgent.provider + ' / ' + currentAgent.model : '请选择智能体' }}</p></div><span v-if="result?.modelEngine" class="pill">{{ result.modelEngine === 'DEMO' ? '本地演示' : result.modelEngine === 'SPRING_AI' ? 'Spring AI' : '厂商直连' }}{{ result.modelToolsEnabled === false ? ' · 文本规划' : '' }}</span></div>
      <div class="settings"><label>智能体<select v-model="agentId" :disabled="locked" @change="reset"><option v-for="agent in agents" :key="agent.id" :value="agent.id">{{ agent.name }}</option></select></label><label>实体 ID / userId<input v-model="userKey" :disabled="locked" @change="reset"></label></div>
      <details class="memory-entities"><summary>记忆实体字段（可选）</summary><input v-model="entitiesText" :disabled="locked" @change="reset" placeholder='例如 {"userId":"用户001"}'><p>切换实体字段后会自动创建新会话。</p></details>
      <div class="conversation">
        <div v-if="!messages.length && !pending" class="welcome"><div class="welcome-icon">✦</div><strong>开始一段对话</strong><p v-if="currentAgent && currentAgent.provider === 'DEMO'">当前为演示模式，回复由本地生成。</p><p v-else>发送消息后可查看节点结果与检查点。</p></div>
        <div v-for="(item, index) in messages" :key="index" class="message" :class="item.role"><div class="avatar">{{ item.role === 'user' ? '我' : 'AI' }}</div><div><small>{{ item.role === 'user' ? '用户' : '智能体' }}</small><div class="bubble">{{ item.text }}</div></div></div>
      </div>
      <div v-if="pending" class="tool-slot"><ToolApproval :action="result.confirmation" :scope="scope" @resolved="accept" @working="sending = $event" /></div>
      <form v-else class="composer" @submit.prevent="send"><textarea v-model="message" rows="3" placeholder="输入消息，按 Ctrl + Enter 发送" @keydown.ctrl.enter.prevent="send"></textarea><div><span>会话 {{ sessionId.slice(0, 8) }}</span><button class="primary" :disabled="locked || !agentId || !userKey.trim() || !message.trim()">{{ sending ? '运行中…' : '发送消息' }}</button></div></form>
    </section>
    <section class="card inspect-panel">
      <div class="card-head"><div><h2>运行结果</h2><p>当前节点 · {{ activeNode ? activeNode.subtitle : '' }}</p></div><span class="node-tag">{{ selected.toUpperCase() }}</span></div>
      <p class="node-purpose">{{ activeNode.purpose }}</p>
      <p class="node-purpose" v-if="result?.requestId">本轮请求 ID　{{ result.requestId }}</p><pre v-if="result">{{ formatted }}</pre>
      <div v-if="result" class="context-summary"><span>知识命中 {{ result.evidence?.length || 0 }}</span><span>记忆条目 {{ result.memories?.length || 0 }}</span><span>第 {{ result.dst?.turn ?? "—" }} 轮</span></div>
      <div class="checkpoint-head"><div><h2>检查点历史</h2><p>来自 RedisSaver 的真实图状态</p></div><div><button class="subtle" :disabled="!result || locked" @click="clearCheckpoints">删除</button> <button class="subtle" :disabled="!result || locked" @click="loadCheckpoints">刷新</button></div></div>
      <div class="checkpoint-list">
        <div v-if="!checkpoints.length" class="empty compact">发送消息后显示检查点</div>
        <details v-for="(item, index) in checkpoints" :key="item.checkpointId + index"><summary><strong>{{ item.node || 'START' }}</strong><span>下一个 {{ item.next || 'END' }}</span><small>{{ item.checkpointId.slice(0, 8) }}</small></summary><pre>{{ pretty(item.state) }}</pre></details>
      </div>
    </section>
  </div>
  </template>
  </template>
</template>
<style scoped>
.session-tabs { padding: 0 6px; gap: 12px; margin-bottom: 22px; border-bottom: 1px solid var(--aic-border); }
.session-tabs button {
  display: inline-flex; align-items: center; justify-content: center; gap: 7px; border-radius: 0;
  border-bottom: 2px solid transparent; padding: 10px 8px; font-size: 14px;
}
.session-tabs .selected { border-bottom-color: var(--aic-primary); color: var(--aic-primary); background: transparent; }
.session-tabs .anticon { font-size: 16px; }
.workspace .settings label { min-width: 0; }
@media(max-width: 760px) {
  .session-tabs { gap: 4px; padding: 0; }
  .main .session-tabs button { padding: 10px 4px; flex: 1 1 120px; font-size: 13px; white-space: normal; flex-wrap: wrap; }
  .settings { flex-direction: column; padding: 0 16px 16px; }
  .checkpoint-head, .context-summary { flex-wrap: wrap; gap: 8px; }
  .checkpoint-head .subtle { padding: 6px 10px; }
}

.resume-actions{padding:16px 22px;margin-bottom:18px}.resume-actions button{margin:8px 8px 0 0;white-space:normal;overflow-wrap:anywhere}
.chart,.tool-slot,.node-purpose{padding:0 22px 18px}.node-purpose{color:#516880;font-size:13px;line-height:1.7}.inspect-panel,.chat-panel{min-width:0}.tabs{flex-wrap:wrap}
</style>
