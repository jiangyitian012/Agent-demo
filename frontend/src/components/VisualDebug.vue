<script>
import { request, jsonRequest } from '../api'
import GraphBasics from './GraphBasics.vue'

/** 每次调用只恢复一个真实节点；继续运行由前端逐步推进以支持暂停。 */
export default {
  components: { GraphBasics },
  data() {
    return {
      agents: [], agentId: '', userId: 'demo-user', question: '', entitiesText: '{}',
      run: null, pendingRun: '', selected: 'nlu', breakpoints: [], busy: false, continuing: false, stopping: false,
      error: '', notice: '',
      nodes: [
        { id: 'nlu', title: 'NLU', subtitle: '理解输入', purpose: '解析本轮消息的意图、摘要、情绪和实体。' },
        { id: 'dst', title: 'DST', subtitle: '更新状态', purpose: '合并当前实体、会话历史和槽位。' },
        { id: 'dpl', title: 'DPL', subtitle: '选择路径', purpose: '根据智能体配置决定是否读取知识与记忆。' },
        { id: 'skill', title: 'Skill', subtitle: '技能发现', purpose: '在智能体和调用方授权范围内选择技能版本，并调整知识与记忆策略。' },
        { id: 'context', title: 'Context', subtitle: '知识与记忆', purpose: '执行知识召回、重排序与当前实体的记忆读取。' },
        { id: 'nlg', title: 'NLG', subtitle: '生成回答', purpose: '结合提示词、状态和上下文调用模型生成回复。' }
      ]
    }
  },
  async mounted() {
    try {
      this.agents = await request('/catalog/agents')
      if (this.agents.length) this.agentId = this.agents[0].id
      const saved = sessionStorage.getItem('aic4j-debug-run')
      if (saved) {
        try {
          this.run = await request('/graph/debug/' + saved)
          this.agentId = this.run.agentId; this.userId = this.run.userId; this.question = this.run.message
          this.selected = this.run.trace.length ? this.run.trace[this.run.trace.length - 1].node : this.run.nextNode
          this.notice = '已恢复本次调试的检查点。'
        } catch (error) { this.pendingRun = saved; this.error = '恢复调试失败：' + error.message + '。可刷新重试，或清理该调试记录。' }
      }
    } catch (error) { this.error = error.message }
  },
  beforeUnmount() { this.continuing = false },
  computed: {
    selectedNode() { return this.nodes.find(function (item) { return item.id === this.selected }, this) },
    selectedStep() { return this.run ? this.run.trace.find(function (item) { return item.node === this.selected }, this) : null },
    context() { return this.selectedStep && this.selected === 'context' ? this.selectedStep.output.contextDetail : null },
    statusLabel() {
      if (!this.run) return '未开始'
      if (this.stopping) return '正在停止'
      if (this.busy) return '正在执行 ' + this.name(this.run.nextNode)
      if (this.run.status === 'COMPLETED') return '已完成'
      return '已暂停，下一步：' + this.name(this.run.nextNode)
    }
  },
  methods: {
    name(id) { const node = this.nodes.find(function (item) { return item.id === id }); return node ? node.title : id },
    resultStatus(value) {
      const names = { SUCCESS: '成功', FAILED: '失败', NOT_RUN: '未执行', NOT_CONFIGURED: '未配置', NO_CANDIDATES: '无候选', READ: '已读取', MISSING_ENTITY_ID: '缺少实体 ID', SEMANTIC: '语义排序', PARTIAL_SEMANTIC: '部分语义及文本排序', LEXICAL: '文本排序' }
      return names[value] || value
    },
    nodeState(id) {
      if (!this.run) return 'waiting'
      if (this.busy && this.run.nextNode === id) return 'running'
      if (this.run.trace.some(function (item) { return item.node === id })) return 'done'
      if (this.run.status === 'PAUSED' && this.run.nextNode === id) return 'paused'
      if (id === 'context' && this.run.trace.some(function (item) { return item.node === 'dpl' && item.output.route === 'DIRECT' })) return 'skipped'
      if (this.run.status === 'COMPLETED' && id === 'context') return 'skipped'
      return 'waiting'
    },
    nodeStateLabel(id) {
      const names = { waiting: '等待执行', running: '执行中', done: '已执行', paused: '暂停在此之前', skipped: '本次未经过' }
      return names[this.nodeState(id)]
    },
    pretty(value) { return JSON.stringify(value === undefined ? null : value, null, 2) },
    async start() {
      if (this.busy || this.run || this.pendingRun || !this.agentId || !this.question.trim() || !this.userId.trim()) return
      this.busy = true; this.error = ''; this.notice = ''
      try {
        const memoryEntities = JSON.parse(this.entitiesText || '{}')
        if (!memoryEntities || Array.isArray(memoryEntities) || typeof memoryEntities !== 'object') throw new Error('自定义实体字段必须是 JSON 对象')
        this.run = await request('/graph/debug', jsonRequest('POST', {
          agentId: this.agentId, userId: this.userId, message: this.question.trim(), memoryEntities
        }))
        sessionStorage.setItem('aic4j-debug-run', this.run.runId)
        this.selected = this.run.nextNode
        this.notice = '已创建独立调试线程，暂停在第一个节点之前。'
      } catch (error) { this.error = error.message } finally { this.busy = false }
    },
    async step() {
      if (!this.run || this.busy || this.run.status !== 'PAUSED') return false
      const node = this.run.nextNode
      this.busy = true; this.error = ''; this.notice = ''; this.selected = node
      try {
        this.run = await request('/graph/debug/' + this.run.runId + '/step', jsonRequest('POST', { checkpointId: this.run.checkpointId }))
        this.selected = node
        return true
      } catch (error) { this.error = error.message; this.continuing = false; return false }
      finally {
        this.busy = false
        if (this.stopping) await this.finishStop()
      }
    },
    async continueRun() {
      if (!this.run || this.busy || this.continuing || this.run.status !== 'PAUSED') return
      this.continuing = true; let first = true
      while (this.continuing && this.run && this.run.status === 'PAUSED') {
        if (!first && this.breakpoints.includes(this.run.nextNode)) {
          this.notice = '已在 ' + this.name(this.run.nextNode) + ' 节点之前命中断点。'; break
        }
        const ok = await this.step()
        if (!ok) break
        first = false
      }
      this.continuing = false
    },
    pause() {
      this.continuing = false
      this.notice = this.busy ? '当前节点结束后暂停，不再执行下一节点。' : '已暂停。'
    },
    async stop() {
      this.continuing = false; this.stopping = true
      if (this.busy) { this.notice = '当前节点结束后清理本次调试检查点。'; return }
      await this.finishStop()
    },
    async finishStop() {
      if (!this.run) { this.stopping = false; return }
      try {
        await request('/graph/debug/' + this.run.runId, { method: 'DELETE' })
        sessionStorage.removeItem('aic4j-debug-run'); this.run = null; this.selected = 'nlu'
        this.notice = '本次调试检查点已清理，可以输入新问题。'; this.error = ''
      } catch (error) { this.error = error.message }
      finally { this.stopping = false }
    },
    async discardPending() {
      if (!this.pendingRun || this.busy) return
      this.busy = true
      try {
        await request('/graph/debug/' + this.pendingRun, { method: 'DELETE' })
        sessionStorage.removeItem('aic4j-debug-run'); this.pendingRun = ''; this.error = ''
        this.notice = '未恢复的调试检查点已清理。'
      } catch (error) { this.error = error.message }
      finally { this.busy = false }
    }
  }
}
</script>

<template>
  <div class="page-heading"><div><div class="eyebrow">AI 工作空间</div><h1>可视化图调试</h1><p>对一个问题逐节点暂停，查看真实输入、输出和共享状态。</p></div><span class="debug-status">{{ statusLabel }}</span></div>
  <div v-if="error" class="error">{{ error }}</div><div v-if="notice" class="success">{{ notice }}</div>
  <section class="card debug-form">
    <div class="debug-fields"><label>智能体<select v-model="agentId" :disabled="!!run || busy"><option v-for="agent in agents" :key="agent.id" :value="agent.id">{{ agent.name }} · {{ agent.provider }} / {{ agent.model }}</option></select></label><label>实体 ID / userId<input v-model="userId" :disabled="!!run || busy" placeholder="输入稳定的用户 ID"></label></div>
    <label>本次问题<textarea v-model="question" :disabled="!!run || busy" rows="2" placeholder="例如：猫和狗有什么区别？"></textarea></label>
    <details class="extra"><summary>自定义记忆实体字段（可选）</summary><input v-model="entitiesText" :disabled="!!run || busy" placeholder='例如 {"customerId":"客户001"}'></details>
    <div class="controls"><button class="primary" :disabled="!!run || !!pendingRun || busy || !question.trim() || !userId.trim()" @click="start">开始调试</button><button class="subtle" :disabled="!run || busy || continuing || run.status !== 'PAUSED'" @click="step">执行下一步</button><button class="subtle" :disabled="!run || busy || continuing || run.status !== 'PAUSED'" @click="continueRun">继续运行</button><button class="subtle" :disabled="!continuing" @click="pause">暂停</button><button class="subtle" :disabled="!run || stopping" @click="stop">停止并清理</button><button v-if="pendingRun" class="subtle" :disabled="busy" @click="discardPending">清理未恢复记录</button></div>
    <p class="hint">调试使用独立检查点，只读取已有知识和长期记忆；不会写入正常会话或创建记忆抽取任务。暂停在节点边界生效，正在执行的模型请求会先结束。</p>
  </section>

  <section class="card flow-section"><div class="card-head"><div><h2>本次图执行路径</h2><p>点击节点查看详情；勾选“断点”后，继续运行会在该节点前暂停。</p></div><span class="pill">{{ run ? run.status === 'COMPLETED' ? '运行完成' : '可单步恢复' : '等待开始' }}</span></div>
    <div class="debug-flow"><span class="terminal">START<br><small>图入口</small></span><span class="arrow">→</span><template v-for="(node, index) in nodes" :key="node.id"><div class="node-wrap"><button class="debug-node" :class="[nodeState(node.id), { selected: selected === node.id }]" @click="selected = node.id"><strong>{{ node.title }}</strong><span>{{ node.subtitle }}</span><small>{{ nodeStateLabel(node.id) }}</small></button><label class="breakpoint"><input v-model="breakpoints" type="checkbox" :value="node.id"> 断点</label></div><span v-if="index < nodes.length - 1" class="arrow">→</span></template><span class="arrow">→</span><span class="terminal">END<br><small>图出口</small></span></div>
    <p class="hint flow-hint">DPL 为 DIRECT 时跳过 Context；为 CONTEXT 时执行 Context 后进入 NLG。知识召回、重排序和记忆读取是 Context 内的真实处理阶段。</p>
  </section>

  <div class="debug-workspace">
    <section class="card step-panel"><div class="card-head"><div><h2>{{ selectedNode ? selectedNode.title : '' }} · {{ selectedNode ? selectedNode.subtitle : '' }}</h2><p>{{ selectedNode ? selectedNode.purpose : '' }}</p></div><span class="pill">{{ nodeStateLabel(selected) }}</span></div>
      <div v-if="!selectedStep" class="empty">该节点尚未执行。开始调试后，点击“执行下一步”逐个推进。</div>
      <div v-else class="step-content"><div class="step-meta">实际执行耗时 {{ selectedStep.durationMs }} ms</div>
        <div v-if="selected === 'nlu' && selectedStep.output.nlu" class="readable"><h3>本次理解结果</h3><p>意图：{{ selectedStep.output.nlu.intent }} · 情绪：{{ selectedStep.output.nlu.sentiment }} · 方式：{{ selectedStep.output.nlu.method }}</p><p>摘要：{{ selectedStep.output.nlu.summary }}</p><p>检索问题：{{ selectedStep.output.nlu.searchQuery }}</p><p>识别实体：{{ pretty(selectedStep.output.nlu.entities) }}</p><details v-if="selectedStep.output.nluDetail && selectedStep.output.nluDetail.mode === 'MODEL'"><summary>查看实际模型提示词与原始返回</summary><pre>{{ pretty(selectedStep.output.nluDetail) }}</pre></details><p v-else>当前使用本地演示规则，没有调用 NLU 模型。</p></div>
        <div v-else-if="selected === 'dst' && selectedStep.output.dst" class="readable"><h3>会话状态更新</h3><p>第 {{ selectedStep.output.dst.turn }} 轮 · 近期历史 {{ selectedStep.output.dst.historySize }} 条</p><p>合并后的槽位：{{ pretty(selectedStep.output.dst.slots) }}</p></div>
        <div v-else-if="selected === 'dpl' && selectedStep.output.dpl" class="readable"><h3>本次路由决定</h3><p>知识库：{{ selectedStep.output.dpl.useKnowledge ? '使用' : '未使用' }} · 记忆库：{{ selectedStep.output.dpl.useMemory ? '使用' : '未使用' }}</p><p>选择 {{ selectedStep.output.dpl.mode }}：{{ selectedStep.output.dpl.mode === 'CONTEXT' ? '先读取知识与记忆，再进入 NLG' : '直接进入 NLG' }}。</p></div>
        <div v-else-if="selected === 'nlg' && selectedStep.output.nlg" class="readable"><h3>模型生成结果</h3><p>调用 {{ selectedStep.output.nlg.provider }} / {{ selectedStep.output.nlg.model }}</p><p>{{ selectedStep.output.nlg.response }}</p><details v-if="selectedStep.output.nlgDetail"><summary>查看发给模型的完整输入与返回</summary><pre>{{ pretty(selectedStep.output.nlgDetail) }}</pre></details></div>
        <details open><summary>节点输入</summary><pre>{{ pretty(selectedStep.input) }}</pre></details>
        <details :open="selected !== 'context'"><summary>节点输出</summary><pre>{{ pretty(selectedStep.output) }}</pre></details>
        <details><summary>共享状态变化（执行前 / 执行后）</summary><pre>{{ pretty(selectedStep.changes) }}</pre></details>
        <div v-if="context" class="context-details">
          <h3>知识召回与重排序</h3>
          <template v-if="context.knowledge && context.knowledge.vector">
            <p>实际模式：{{ context.knowledge.actualMode }}<span v-if="context.knowledge.degradeReason"> · {{ context.knowledge.degradeReason }}</span></p>
            <p>向量召回：{{ resultStatus(context.knowledge.vector.status) }} · 模型 ID {{ context.knowledge.vector.modelId || '未配置' }} · 维度 {{ context.knowledge.vector.dimension || '—' }} · 候选上限 {{ context.knowledge.vector.limit }}</p>
            <p v-if="context.knowledge.text">文本召回：{{ resultStatus(context.knowledge.text.status) }} · 候选 {{ context.knowledge.text.matchedCount || 0 }} 条；两路结果按排名融合。</p>
            <p v-if="context.knowledge.vector.embeddingLatencyMs !== undefined">问题向量化 {{ context.knowledge.vector.embeddingLatencyMs }} ms<span v-if="context.knowledge.vector.searchLatencyMs !== undefined"> · 向量库查询 {{ context.knowledge.vector.searchLatencyMs }} ms</span></p>
            <p v-if="context.knowledge.vector.reason">{{ context.knowledge.vector.reason }}</p>
            <div v-for="hit in context.knowledge.vector.candidates || []" :key="'v' + hit.chunkId" class="hit"><b>{{ hit.title }} · 分片 {{ hit.chunkId }}</b><span>向量分数 {{ hit.score }}</span><p>{{ hit.quoteText }}</p></div>
            <p>重排序：{{ resultStatus(context.knowledge.rerank.status) }} · 模型 ID {{ context.knowledge.rerank.modelId || '未配置' }} · 保留上限 {{ context.knowledge.rerank.topK }}<span v-if="context.knowledge.rerank.latencyMs !== undefined"> · {{ context.knowledge.rerank.latencyMs }} ms</span></p>
            <p v-if="context.knowledge.rerank.reason">{{ context.knowledge.rerank.reason }}</p>
            <div v-for="hit in context.knowledge.rerank.results || []" :key="'r' + hit.chunkId" class="hit"><b>{{ hit.title }} · 分片 {{ hit.chunkId }}</b><span>重排序分数 {{ hit.score }} · 原向量分数 {{ hit.vectorScore }}</span><p>{{ hit.quoteText }}</p></div>
            <template v-if="context.knowledge.textFallback.status === 'SUCCESS'"><p>文本降级：匹配 {{ context.knowledge.textFallback.matchedCount }} 条</p><div v-for="hit in context.knowledge.textFallback.candidates || []" :key="'t' + hit.chunkId" class="hit"><b>{{ hit.title }} · 分片 {{ hit.chunkId }}</b><span>文本分数 {{ hit.score }}</span><p>{{ hit.quoteText }}</p></div></template>
          </template><p v-else>{{ context.knowledge ? context.knowledge.reason : '本次未配置知识库。' }}</p>
          <h3>长期记忆读取</h3><p v-if="context.memory.status === 'FAILED'">{{ context.memory.reason }}</p><p v-else-if="!context.memory.libraries.length">智能体没有可读取的记忆挂载。</p><p>最终传入生成节点的记忆：{{ pretty(context.memory.memories) }}</p>
          <div v-for="lib in context.memory.libraries" :key="lib.libraryId" class="memory-detail"><b>记忆库 {{ lib.libraryId }} · {{ resultStatus(lib.status) }}</b><p>实体来源字段：{{ lib.entityIdField }} · 实际实体 ID：{{ lib.entityId || '缺失' }} · 权限：{{ lib.accessMode || '默认' }}</p><p v-if="lib.status === 'READ'">读取 {{ lib.found }} 条；状态或有效期过滤 {{ lib.inactiveOrExpired }} 条；规则过滤 {{ lib.filteredByRule }} 条；参与排序 {{ lib.eligible }} 条。排序方式：{{ resultStatus(lib.ranking.mode) }}<span v-if="lib.ranking.reason">（{{ lib.ranking.reason }}）</span><br>重排序：{{ resultStatus(lib.ranking.rerankStatus) }}<span v-if="lib.ranking.relevanceThreshold !== undefined"> · 相关性阈值 {{ lib.ranking.relevanceThreshold }}</span></p><div v-for="item in lib.selected || []" :key="item.entryId" class="hit"><b>记忆 {{ item.entryId }}</b><span v-if="lib.ranking.semanticScores && lib.ranking.semanticScores[item.entryId] !== undefined">语义分数 {{ lib.ranking.semanticScores[item.entryId] }}</span><span v-if="lib.ranking.rerankScores && lib.ranking.rerankScores[item.entryId] !== undefined">重排序分数 {{ lib.ranking.rerankScores[item.entryId] }}</span><p>{{ item.content }}</p></div></div>
        </div>
      </div>
    </section>
    <section class="card timeline-panel"><div class="card-head"><div><h2>执行记录</h2><p>每条记录来自当前调试线程的真实检查点。</p></div></div>
      <div class="timeline"><div v-if="!run || !run.trace.length" class="empty">节点执行后显示时间线。</div><button v-for="(item, index) in run ? run.trace : []" :key="index" class="timeline-row" @click="selected = item.node"><span>{{ index + 1 }}</span><strong>{{ name(item.node) }}</strong><small>{{ item.durationMs }} ms</small></button></div>
      <div v-if="run" class="runtime-info"><p>状态：{{ statusLabel }}</p><p>检查点：{{ run.checkpointId }}</p><p>调试 ID：{{ run.runId }}</p></div><div v-if="run && run.status === 'COMPLETED'" class="answer"><strong>最终回答</strong><p>{{ run.response }}</p></div>
    </section>
  </div>
  <details class="card basics"><summary>查看图如何构建：State、Node、Edge、START、END 与 compile</summary><GraphBasics /></details>
</template>

<style scoped>
.debug-status{padding:8px 12px;border-radius:7px;background:#eaf2ff;color:#2858ad;font-size:12px}.debug-form{padding:20px 22px;margin-bottom:20px}.debug-form label{display:block;color:#506782;font-size:12px}.debug-form textarea,.debug-form select,.debug-form input{margin:5px 0 12px}.debug-fields{display:grid;grid-template-columns:1fr 1fr;gap:12px}.extra summary{cursor:pointer;color:#58789e}.extra input{margin-top:8px}.controls{display:flex;flex-wrap:wrap;gap:8px;margin:12px 0}.hint{color:#7a8da5;font-size:12px;line-height:1.7;margin:8px 0}.flow-section{margin-bottom:20px}.debug-flow{display:flex;align-items:center;gap:9px;padding:0 22px}.terminal{align-self:flex-start;margin-top:20px;padding:8px;border-radius:18px;background:#edf3fc;color:#587291;text-align:center;font-size:11px}.terminal small{color:#93a5ba}.node-wrap{flex:1;min-width:0}.debug-node{width:100%;display:flex;flex-direction:column;align-items:flex-start;gap:6px;padding:15px;background:#f8fafe;border:1px solid #e0e9f6;border-radius:8px;text-align:left;color:#47607d}.debug-node strong{color:#2c5cd5}.debug-node span,.debug-node small{font-size:12px}.debug-node.done{background:#f0fbf6;border-color:#a8dfc1}.debug-node.paused{background:#fff8e9;border-color:#efca76}.debug-node.running{background:#eff5ff;border-color:#6d98ff}.debug-node.skipped{opacity:.55}.debug-node.selected{box-shadow:0 0 0 2px #c5d9ff}.breakpoint{display:flex;align-items:center;justify-content:center;gap:5px;font-size:12px;color:#7186a1;margin:8px 0}.breakpoint input{width:auto;margin:0}.arrow{color:#a8bcd7;font-size:20px;align-self:flex-start;margin-top:25px}.flow-hint{margin:2px 22px 18px}.debug-workspace{display:grid;grid-template-columns:minmax(0,1.4fr) minmax(300px,.6fr);gap:20px}.step-content{padding:0 22px 22px}.step-meta{color:#7890ac;font-size:12px;margin-bottom:12px}.step-content details{margin:12px 0}.step-content summary,.basics summary{cursor:pointer;font-weight:600;color:#315885}.step-content pre{padding:12px;background:#f5f8fc;border:1px solid #e8eef7;border-radius:6px;white-space:pre-wrap;word-break:break-word;max-height:280px;overflow:auto;color:#405d7b;font-size:12px;line-height:1.6}.readable{padding:12px 14px;margin:10px 0;background:#f1f6ff;border-radius:7px;color:#49617d;font-size:12px;line-height:1.7}.readable h3{color:#254a83;font-size:14px;margin:0 0 8px}.readable p{white-space:pre-wrap;margin:5px 0}.context-details h3{margin:20px 0 8px;color:#253d5e;font-size:14px}.context-details p,.runtime-info p{font-size:12px;color:#667d98;line-height:1.7}.hit,.memory-detail{padding:10px 12px;margin:8px 0;background:#f7f9fc;border:1px solid #e7eef7;border-radius:6px}.hit b,.hit span{display:block;font-size:12px}.hit span{color:#7990ab}.hit p{margin:5px 0;white-space:pre-wrap}.timeline{padding:0 22px}.timeline-row{display:flex;align-items:center;gap:10px;width:100%;padding:10px;text-align:left;background:#f8faff;border:1px solid #edf2fa;border-radius:6px;margin-bottom:8px;color:#48627f}.timeline-row span{display:grid;place-items:center;width:23px;height:23px;border-radius:50%;background:#e8f0ff;color:#275ed4}.timeline-row small{margin-left:auto;color:#8a9cb1}.runtime-info,.answer{margin:16px 22px;padding:12px;background:#f5f8fd;border-radius:6px;overflow-wrap:anywhere}.answer p{white-space:pre-wrap;font-size:13px;line-height:1.7}.basics{margin-top:20px;padding:20px 22px}@media(max-width:1100px){.debug-workspace{grid-template-columns:1fr}.debug-flow{flex-wrap:wrap}.node-wrap{min-width:29%}.arrow{display:none}}@media(max-width:700px){.debug-fields{grid-template-columns:1fr}.node-wrap{min-width:45%}}
</style>
