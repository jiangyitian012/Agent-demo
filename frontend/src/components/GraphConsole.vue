<script>
import { request, jsonRequest } from '../api'
import VisualDebug from './VisualDebug.vue'
import { hasPermission } from '../permissions'

export default {
  components: { VisualDebug },
  data() {
    return {
      mode: 'debug', agents: [], providers: [], agentId: '', userKey: 'demo-user', sessionId: crypto.randomUUID(),
      message: '', messages: [], result: null, checkpoints: [], selected: 'nlu', sending: false, error: '',
      entitiesText: '{}',
      nodes: [
        { id: 'nlu', title: 'NLU', subtitle: '自然语言理解', description: '识别本轮意图与摘要' },
        { id: 'dst', title: 'DST', subtitle: '对话状态跟踪', description: '恢复并更新会话历史' },
        { id: 'dpl', title: 'DPL', subtitle: '对话策略规划', description: '选择技能及知识、记忆上下文' },
        { id: 'nlg', title: 'NLG', subtitle: '自然语言生成', description: '调用模型生成最终回复' }
      ]
    }
  },
  async mounted() {
    try {
      const values = await Promise.all([request('/catalog/agents'), hasPermission('tenant.models.read') ? request('/models/providers') : Promise.resolve([])])
      this.agents = values[0]; this.providers = values[1]
      if (this.agents.length) this.agentId = this.agents[0].id
    } catch (error) { this.error = error.message }
  },
  computed: {
    activeNode() { return this.nodes.find(function (item) { return item.id === this.selected }, this) },
    formatted() { return JSON.stringify(this.result ? this.result[this.selected] : { 提示: '发送消息后查看节点结果' }, null, 2) },
    currentAgent() { return this.agents.find(function (item) { return item.id === this.agentId }, this) }
  },
  methods: {
    reset() { this.sessionId = crypto.randomUUID(); this.messages = []; this.result = null; this.checkpoints = []; this.error = '' },
    async send() {
      if (!this.message.trim() || !this.agentId || this.sending) return
      const content = this.message.trim()
      this.sending = true; this.error = ''
      try {
        const memoryEntities = JSON.parse(this.entitiesText || '{}')
        if (!memoryEntities || Array.isArray(memoryEntities) || typeof memoryEntities !== 'object') throw new Error('记忆实体字段须为 JSON 对象')
        const result = await request('/graph/chat', jsonRequest('POST', {
          agentId: this.agentId, userId: this.userKey, sessionId: this.sessionId, message: content, memoryEntities
        }))
        this.messages.push({ role: 'user', text: content }, { role: 'assistant', text: result.response })
        this.message = ''; this.result = result
        await this.loadCheckpoints()
      } catch (error) { this.error = error.message } finally { this.sending = false }
    },
    async loadCheckpoints() {
      try {
        const params = new URLSearchParams({ agentId: String(this.agentId), userKey: this.userKey, sessionId: this.sessionId })
        this.checkpoints = await request('/graph/history?' + params.toString())
      } catch (error) { this.error = error.message }
    },
    async clearCheckpoints() {
      if (!window.confirm('确定删除当前会话的检查点吗？此操作无法撤销。')) return
      try {
        const params = new URLSearchParams({ agentId: String(this.agentId), userKey: this.userKey, sessionId: this.sessionId })
        await request('/graph/history?' + params.toString(), { method: 'DELETE' })
        this.reset()
      } catch (error) { this.error = error.message }
    },
    show(value) { return JSON.stringify(value, null, 2) }
  }
}
</script>

<template>
  <div class="tabs"><button :class="{ selected: mode === 'debug' }" @click="mode = 'debug'">可视化单步调试</button><button :class="{ selected: mode === 'chat' }" @click="mode = 'chat'">普通对话与检查点</button></div>
  <VisualDebug v-if="mode === 'debug'" />
  <template v-else>
  <div class="page-heading"><div><div class="eyebrow">AI 工作空间</div><h1>图流程调试</h1><p>运行一次对话，观察状态如何在四个节点之间流转。</p></div><button class="subtle" @click="reset">＋ 新建会话</button></div>
  <div v-if="error" class="error">{{ error }}</div>
  <section class="card flow-card">
    <div class="card-head"><div><h2>对话处理流程</h2><p>点击节点查看最近一次执行结果</p></div><span class="pill">RedisSaver 已启用</span></div>
    <div class="flow">
      <template v-for="(node, index) in nodes" :key="node.id"><button class="node" :class="{ chosen: selected === node.id }" @click="selected = node.id"><span class="node-number">0{{ index + 1 }}</span><strong>{{ node.title }}</strong><span>{{ node.subtitle }}</span><small>{{ node.description }}</small></button><div v-if="index < nodes.length - 1" class="flow-arrow">→</div></template>
    </div>
    <p class="flow-explanation">DPL 后会按权限选择技能并调整资源计划，再决定直接回复或先读取知识与记忆。检查点历史中可查看实际路径。</p>
  </section>
  <div class="workspace">
    <section class="card chat-panel">
      <div class="card-head"><div><h2>对话调试</h2><p>{{ currentAgent ? currentAgent.provider + ' / ' + currentAgent.model : '请选择智能体' }}</p></div><span class="live-dot">● 本地</span></div>
      <div class="settings"><label>智能体<select v-model="agentId" @change="reset"><option v-for="agent in agents" :key="agent.id" :value="agent.id">{{ agent.name }}</option></select></label><label>实体 ID / userId<input v-model="userKey" @change="reset"></label></div>
      <details class="memory-entities"><summary>记忆实体字段（可选）</summary><input v-model="entitiesText" @change="reset" placeholder='例如 {"userId":"用户001"}'><p>切换实体字段后会自动创建新会话。</p></details>
      <div class="conversation">
        <div v-if="!messages.length" class="welcome"><div class="welcome-icon">✦</div><strong>开始一段对话</strong><p v-if="currentAgent && currentAgent.provider === 'DEMO'">当前为演示模式，回复由本地生成。</p><p v-else>发送消息后可查看节点结果与检查点。</p></div>
        <div v-for="(item, index) in messages" :key="index" class="message" :class="item.role"><div class="avatar">{{ item.role === 'user' ? '我' : 'AI' }}</div><div><small>{{ item.role === 'user' ? '用户' : '智能体' }}</small><div class="bubble">{{ item.text }}</div></div></div>
      </div>
      <form class="composer" @submit.prevent="send"><textarea v-model="message" rows="3" placeholder="输入消息，按 Ctrl + Enter 发送" @keydown.ctrl.enter.prevent="send"></textarea><div><span>会话 {{ sessionId.slice(0, 8) }}</span><button class="primary" :disabled="sending || !agentId">{{ sending ? '运行中…' : '发送消息' }}</button></div></form>
    </section>
    <section class="card inspect-panel">
      <div class="card-head"><div><h2>运行结果</h2><p>当前节点 · {{ activeNode ? activeNode.subtitle : '' }}</p></div><span class="node-tag">{{ selected.toUpperCase() }}</span></div>
      <pre>{{ formatted }}</pre>
      <div v-if="result" class="context-summary"><span>知识命中 {{ result.evidence.length }}</span><span>记忆条目 {{ result.memories.length }}</span><span>第 {{ result.dst.turn }} 轮</span></div>
      <div class="checkpoint-head"><div><h2>检查点历史</h2><p>来自 RedisSaver 的真实图状态</p></div><div><button class="subtle" :disabled="!result" @click="clearCheckpoints">删除</button> <button class="subtle" :disabled="!result" @click="loadCheckpoints">刷新</button></div></div>
      <div class="checkpoint-list">
        <div v-if="!checkpoints.length" class="empty compact">发送消息后显示检查点</div>
        <details v-for="(item, index) in checkpoints" :key="item.checkpointId + index"><summary><strong>{{ item.node || 'START' }}</strong><span>下一个 {{ item.next || 'END' }}</span><small>{{ item.checkpointId.slice(0, 8) }}</small></summary><pre>{{ show(item.state) }}</pre></details>
      </div>
    </section>
  </div>
  </template>
</template>
