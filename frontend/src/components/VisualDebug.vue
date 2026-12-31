<script>
import { request, jsonRequest } from '../api'
import { CaretRightOutlined, PauseOutlined, PlayCircleOutlined, ReloadOutlined, StepForwardOutlined, StopOutlined } from '@ant-design/icons-vue'
import GraphBasics from './GraphBasics.vue'
import FlowMap from './graph/FlowMap.vue'
import RetrievalTrace from './graph/RetrievalTrace.vue'
import { nodeInfo, graphNodes, sessionNamespace, pretty, entities } from './graph/flow'

/** 每次调用只恢复一个真实节点；继续运行由前端逐步推进以支持暂停。 */
export default {
  components: { CaretRightOutlined, PauseOutlined, PlayCircleOutlined, ReloadOutlined, StepForwardOutlined, StopOutlined, GraphBasics, FlowMap, RetrievalTrace },
  props: { identity: { type: Object, required: true }, agents: { type: Array, required: true }, loadError: String },
  data() {
    return {
      agentId: '', userId: 'demo-user', question: '', entitiesText: '{}',
      run: null, pendingRun: '', selected: 'nlu', selectedIndex: -1, breakpoints: [],
      busy: false, continuing: false, stopping: false, error: '', notice: '',
      costNames: { system: '系统提示', knowledge: '知识证据', memory: '长期记忆', archive: '历史摘录', attachments: '附件', tools: '工具结果', history: '近期历史' },
      storageKey: 'aic4j:debug:' + sessionNamespace(this.identity)
    }
  },
  watch: {
    agents: {
      immediate: true,
      handler(items) { if (!this.run && !this.agentId && items.length) this.agentId = items[0].id }
    },
    breakpoints() { this.remember() }
  },
  async mounted() {
    // 只缓存当前工作区的运行编号和断点，调试输入输出须经后台重新校验后获取。
    try {
      const saved = JSON.parse(sessionStorage.getItem(this.storageKey) || 'null')
      if (!saved) return
      if (Array.isArray(saved.breakpoints)) this.breakpoints = saved.breakpoints.filter(function (id) {
        return graphNodes.some(function (node) { return node.id === id })
      })
      if (typeof saved.runId === 'string' && /^[a-f0-9]{32}$/.test(saved.runId)) {
        this.pendingRun = saved.runId
        await this.restore()
      }
    } catch (error) { this.error = '无法读取当前调试指针，已忽略该指针。'; sessionStorage.removeItem(this.storageKey) }
  },
  // 切回调试指南时保留表单和断点，已发起的节点结束后不再自动推进。
  deactivated() { this.continuing = false },
  beforeUnmount() { this.continuing = false },
  computed: {
    costs() { return this.selectedStep?.output?.build || null },
    selectedNode() { return nodeInfo(this.selected) },
    selectedStep() {
      const item = this.run?.trace?.[this.selectedIndex]
      return item && item.node === this.selected ? item : null
    },
    context() { return this.selected === 'context' ? this.selectedStep?.output?.contextDetail : null },
    statusLabel() {
      if (!this.run) return '未开始'
      if (this.stopping) return '正在停止'
      if (this.busy) return '正在执行 ' + this.name(this.run.nextNode)
      if (this.run.status === 'COMPLETED') return '已完成'
      return '已暂停，下一步：' + this.name(this.run.nextNode)
    }
  },
  methods: {
    name(id) { return nodeInfo(id).title },
    resultStatus(value) {
      const names = { SUCCESS: '成功', FAILED: '失败', NOT_RUN: '未执行', NOT_CONFIGURED: '未配置', NO_CANDIDATES: '无候选', READ: '已读取', MISSING_ENTITY_ID: '缺少实体 ID', SEMANTIC: '语义排序', PARTIAL_SEMANTIC: '部分语义及文本排序', LEXICAL: '文本排序' }
      return names[value] || value
    },
    pretty,
    /** 从当次检查点提取简短结论，补查后仍保留第一次的判断理由。 */
    stepSummary(step) {
      const out = step.output || {}
      if (step.node === 'nlu') return out.nlu?.intent
      if (step.node === 'dst' && out.dst?.turn) return '第 ' + out.dst.turn + ' 轮'
      if (step.node === 'dpl') return out.dpl?.reason || out.dpl?.planningStatus
      if (step.node === 'skill') return out.skill?.name || '未选用技能'
      if (step.node === 'context') return out.retrieval?.executionMode
      if (step.node === 'observe') return out.observation?.reason || out.observation?.route
      if (step.node === 'build') return out.build?.status || (out.build?.total != null ? '估算 ' + out.build.total + ' Token' : '')
      if (step.node === 'nlg') return out.nlg?.model
      if (step.node === 'clarify') return out.clarification
      return out[step.node]?.status
    },
    nodeStateLabel(id) {
      if (this.selectedStep) return '第 ' + (this.selectedIndex + 1) + ' 步'
      if (this.run?.nextNode === id) return this.busy ? '执行中' : '等待执行'
      return this.run?.status === 'COMPLETED' ? '未经过' : '未执行'
    },
    // 补查会再次进入同一个节点，点击时间线时按序号取回对应快照，不能只按名称找第一条。
    selectNode(id, index) {
      this.selected = id
      this.selectedIndex = index >= 0 ? index : (this.run?.trace || []).map(function (item) { return item.node }).lastIndexOf(id)
    },
    remember() {
      sessionStorage.setItem(this.storageKey, JSON.stringify({
        runId: this.run?.runId || this.pendingRun || '', breakpoints: this.breakpoints
      }))
    },
    async restore() {
      const id = this.run?.runId || this.pendingRun
      if (!id || this.busy || this.continuing) return
      this.busy = true; this.error = ''
      try {
        const restored = await request('/graph/debug/' + id)
        this.run = restored; this.pendingRun = ''
        this.agentId = restored.agentId; this.userId = restored.userId; this.question = restored.message
        this.entitiesText = JSON.stringify(restored.memoryEntities || {})
        const last = restored.trace.length - 1
        this.selectNode(restored.trace[last]?.node || restored.nextNode, last)
        this.notice = '已取得服务端最新检查点，可检查上一步结果或继续运行。'
      } catch (error) { this.error = '恢复调试失败：' + error.message }
      finally { this.busy = false; if (this.stopping) await this.finishStop() }
    },
    forgetLocal() {
      this.pendingRun = ''; this.error = ''; this.remember()
      this.notice = '已移除本地指针，未更改服务端数据。'
    },
    async start() {
      if (this.busy || this.run || this.pendingRun || !this.agentId || !this.question.trim() || !this.userId.trim()) return
      this.busy = true; this.error = ''; this.notice = ''
      try {
        const memoryEntities = entities(this.entitiesText)
        this.run = await request('/graph/debug', jsonRequest('POST', {
          agentId: this.agentId, userId: this.userId, message: this.question.trim(), memoryEntities
        }))
        this.remember()
        this.selected = this.run.nextNode
        this.notice = '已创建独立调试线程，暂停在第一个节点之前。'
      } catch (error) { this.error = error.message } finally { this.busy = false }
    },
    async step() {
      if (!this.run || this.busy || this.stopping || this.run.status !== 'PAUSED') return false
      const node = this.run.nextNode
      this.busy = true; this.error = ''; this.notice = ''; this.selected = node; this.selectedIndex = -1
      try {
        this.run = await request('/graph/debug/' + this.run.runId + '/step', jsonRequest('POST', { checkpointId: this.run.checkpointId }))
        this.selectNode(node, this.run.trace.length - 1)
        return true
      } catch (error) { this.error = error.message; this.continuing = false; return false }
      finally {
        this.busy = false
        if (this.stopping) await this.finishStop()
      }
    },
    async continueRun() {
      if (!this.run || this.busy || this.stopping || this.continuing || this.run.status !== 'PAUSED') return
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
        this.run = null; this.selected = 'nlu'; this.selectedIndex = -1; this.remember()
        this.notice = '本次调试检查点已清理，可以输入新问题。'; this.error = ''
      } catch (error) { this.error = error.message }
      finally { this.stopping = false }
    },
    async discardPending() {
      if (!this.pendingRun || this.busy) return
      this.busy = true
      try {
        await request('/graph/debug/' + this.pendingRun, { method: 'DELETE' })
        this.pendingRun = ''; this.error = ''; this.remember()
        this.notice = '未恢复的调试检查点已清理。'
      } catch (error) { this.error = error.message }
      finally { this.busy = false }
    }
  }
}
</script>

<template>
  <div class="page-heading"><div><h1>可视化图调试</h1><p>逐步运行一次提问，查看每个节点的输入、输出和状态变化。</p></div><span class="debug-status">{{ statusLabel }}</span></div>
  <div v-if="error || loadError" class="error">{{ error || loadError }}</div><div v-if="notice" class="success">{{ notice }}</div>
  <section class="card debug-form">
    <div class="debug-fields"><label>智能体<select v-model="agentId" :disabled="!!run || busy"><option v-for="agent in agents" :key="agent.id" :value="agent.id">{{ agent.name }} · {{ agent.provider }} / {{ agent.model }}</option></select></label><label>实体 ID / userId<input v-model="userId" :disabled="!!run || busy" placeholder="输入稳定的用户 ID"></label></div>
    <label>本次问题<textarea v-model="question" :disabled="!!run || busy" rows="2" placeholder="例如：猫和狗有什么区别？"></textarea></label>
    <details class="extra"><summary>自定义记忆实体字段（可选）</summary><input v-model="entitiesText" :disabled="!!run || busy" placeholder='例如 {"customerId":"客户001"}'></details>
    <div class="controls">
      <button class="primary" :disabled="!!run || !!pendingRun || busy || !agentId || !question.trim() || !userId.trim()" @click="start"><PlayCircleOutlined aria-hidden="true" />开始调试</button>
      <button class="subtle" :disabled="!run || busy || stopping || continuing || run.status !== 'PAUSED'" @click="step"><StepForwardOutlined aria-hidden="true" />执行下一步</button>
      <button class="subtle" :disabled="!run || busy || stopping || continuing || run.status !== 'PAUSED'" @click="continueRun"><CaretRightOutlined aria-hidden="true" />继续运行</button>
      <button class="subtle" :disabled="!continuing" @click="pause"><PauseOutlined aria-hidden="true" />暂停</button>
      <button class="subtle" :disabled="!run || stopping" @click="stop"><StopOutlined aria-hidden="true" />停止并清理</button>
      <button v-if="pendingRun || run" class="subtle" :disabled="busy || continuing || stopping" @click="restore"><ReloadOutlined aria-hidden="true" />刷新检查点</button>
      <button v-if="pendingRun" class="subtle" @click="forgetLocal" :disabled="busy">忽略本地指针</button>
      <button v-if="pendingRun" class="subtle" :disabled="busy" @click="discardPending">清理未恢复记录</button></div>
    <p class="hint">调试使用独立检查点，可能产生模型和检索费用。不会写入正常会话、创建记忆抽取任务或真实执行外部工具和脚本。暂停在节点边界生效，正在执行的模型请求会先结束。</p>
  </section>

  <section class="card flow-section"><div class="card-head"><div><h2>本次图执行路径</h2><p>点击节点查看详情；勾选“断点”后，继续运行会在该节点前暂停。</p></div><span class="pill">{{ run ? run.status === 'COMPLETED' ? '运行完成' : '可单步恢复' : '等待开始' }}</span></div>
    <div class="map-area">
      <FlowMap debugging v-model:breakpoints="breakpoints" :selected="selected" :selected-index="selectedIndex"
        :trace="run?.trace || []" :next="run?.nextNode" :complete="run?.status === 'COMPLETED'"
        :running="busy && !!run" @select="selectNode" />
      <p class="hint">断点按当前账号与工作区保存在此标签页。补查可能再次经过同一节点，请从实际执行路径选择一次具体记录。调试跳过真实工具确认。</p>
    </div>
  </section>

  <div class="debug-workspace">
    <section class="card step-panel"><div class="card-head"><div><h2>{{ selectedNode ? selectedNode.title : '' }} · {{ selectedNode ? selectedNode.subtitle : '' }}</h2><p>{{ selectedNode ? selectedNode.purpose : '' }}</p></div><span class="pill">{{ nodeStateLabel(selected) }}</span></div>
      <div v-if="!selectedStep" class="empty">{{ run?.status === 'COMPLETED' ? '本次路径未经过该节点。' : '该节点尚未执行。可通过“执行下一步”逐个推进。' }}</div>
      <div v-else class="step-content"><div class="step-meta">实际耗时 {{ selectedStep.durationMs }} ms
          <span v-if="selectedStep.modelCalls != null"> · 模型请求 {{ Array.isArray(selectedStep.modelCalls) ? selectedStep.modelCalls.length : selectedStep.modelCalls }} 次</span>
          <p v-if="selectedStep.requestId">{{ selected === 'dpl' ? '复用规划请求' : '请求 ID' }}　{{ selectedStep.modelRequestIds?.length ? selectedStep.modelRequestIds.join('、') : selectedStep.requestId }}</p>
          <p v-if="selectedStep.output.nlu?.planningRequestId || selectedStep.output.dpl?.planningRequestId">规划 ID　{{ selectedStep.output.nlu?.planningRequestId || selectedStep.output.dpl?.planningRequestId }}</p>
          <p v-if="selectedStep.usage">模型用量　输入 {{ selectedStep.usage.input_tokens ?? '—' }} / 输出 {{ selectedStep.usage.output_tokens ?? '—' }} Token（以厂商回传为准）</p>
        </div>
        <RetrievalTrace :retrieval="selectedStep.output.retrieval" :observation="selectedStep.output.observation" />
        <div v-if="selected === 'nlu' && selectedStep.output.nlu" class="readable"><h3>本次理解结果</h3><p>意图：{{ selectedStep.output.nlu.intent }} · 情绪：{{ selectedStep.output.nlu.sentiment }} · 方式：{{ selectedStep.output.nlu.method }}</p><p>摘要：{{ selectedStep.output.nlu.summary }}</p><p>检索问题：{{ selectedStep.output.nlu.searchQuery }}</p><p>识别实体：{{ pretty(selectedStep.output.nlu.entities) }}</p><details v-if="selectedStep.output.nluDetail"><summary>查看本次理解与规划详情</summary><pre>{{ pretty(selectedStep.output.nluDetail) }}</pre></details></div>
        <div v-else-if="selected === 'dst' && selectedStep.output.dst" class="readable"><h3>会话状态更新</h3><p>第 {{ selectedStep.output.dst.turn }} 轮 · 近期历史 {{ selectedStep.output.dst.historySize }} 条</p><p>合并后的槽位：{{ pretty(selectedStep.output.dst.slots) }}</p></div>
        <div v-else-if="selected === 'dpl' && selectedStep.output.dpl" class="readable"><h3>本次路由决定</h3><p>知识库：{{ selectedStep.output.dpl.useKnowledge ? '使用' : '未使用' }} · 记忆库：{{ selectedStep.output.dpl.useMemory ? '使用' : '未使用' }}</p><p>计划 {{ selectedStep.output.dpl.mode }} · {{ selectedStep.output.dpl.planningStatus }} · {{ selectedStep.output.dpl.reason }}</p><p v-if="selectedStep.output.dpl.dependency">依赖关系　{{ selectedStep.output.dpl.dependency === 'MEMORY_FIRST' ? '先定位用户记忆中的目标' : '允许独立查询' }}</p>
          <p v-if="selectedStep.output.dpl.documentSource">资料定位依据　{{ selectedStep.output.dpl.documentSource === 'USER_TITLE' ? '用户在对话中明确给出的标题' : '当前实体的记忆' }}</p></div>
        <div v-else-if="selected === 'skill'" class="readable"><h3>技能与资源策略</h3>
          <p>{{ selectedStep.output.skill?.name || selectedStep.output.skill?.code || '本轮未选择技能' }}</p>
          <p v-if="selectedStep.output.skill?.code">知识 {{ selectedStep.output.skill.knowledgeMode }} · 记忆 {{ selectedStep.output.skill.memoryMode }}</p>
        </div>
        <div v-else-if="selected === 'build' && costs?.status === 'REQUIRED_MISSING'" class="readable">
          <h3>上下文预算 · 必需证据不足</h3><p>{{ selectedStep.output.clarification }}</p>
        </div>
        <div v-else-if="selected === 'build' && costs" class="readable"><h3>上下文预算 · 估算 {{ costs.total }} / {{ costs.limit }} Token</h3>
          <div v-for="(title,key) in costNames" :key="key" class="cost">
            <span>{{ title }}</span><progress :value="costs[key] || 0" :max="costs.limit || 1"></progress><b>{{ costs[key] || 0 }}</b>
          </div>
          <p>分项为估计值，整体还包括当前问题与格式等开销。模型用量以服务商返回为准。</p>
        </div>
        <div v-else-if="selected === 'tool'" class="readable"><h3>工具准备</h3><p>状态　{{ selectedStep.output.tool?.status || '本轮无工具操作' }}</p><p>单步图不会真实执行外部操作或脚本。</p></div>
        <div v-else-if="selected === 'nlg' && selectedStep.output.nlg" class="readable"><h3>模型生成草稿</h3><p>调用 {{ selectedStep.output.nlg.provider }} / {{ selectedStep.output.nlg.model }} · {{ selectedStep.output.nlg.reviewRequired ? '进入校对' : '无需校对' }}</p><p>{{ selectedStep.output.draft || selectedStep.output.nlg.response }}</p><details v-if="selectedStep.output.nlgDetail"><summary>查看发给模型的完整输入与返回</summary><pre>{{ pretty(selectedStep.output.nlgDetail) }}</pre></details></div>
        <div v-else-if="selected === 'verify'" class="readable"><h3>回答校对 · {{ selectedStep.output.verify?.status }}</h3><p>{{ selectedStep.output.checkedText }}</p></div>
        <div v-else-if="selected === 'commit' || selected === 'clarify'" class="readable"><h3>{{ selected === 'clarify' ? '澄清问题' : '本轮提交' }}</h3><p>{{ selectedStep.output.response || selectedStep.output.clarification || '见节点输出' }}</p></div>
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
            <p v-if="context.knowledge.rerank">重排序：{{ resultStatus(context.knowledge.rerank?.status) }} · 模型 ID {{ context.knowledge.rerank?.modelId || '未配置' }} · 保留上限 {{ context.knowledge.rerank?.topK }}<span v-if="context.knowledge.rerank?.latencyMs !== undefined"> · {{ context.knowledge.rerank?.latencyMs }} ms</span></p>
            <p v-if="context.knowledge.rerank?.reason">{{ context.knowledge.rerank?.reason }}</p>
            <div v-for="hit in context.knowledge.rerank?.results || []" :key="'r' + hit.chunkId" class="hit"><b>{{ hit.title }} · 分片 {{ hit.chunkId }}</b><span>重排序分数 {{ hit.score }} · 原向量分数 {{ hit.vectorScore }}</span><p>{{ hit.quoteText }}</p></div>
            <template v-if="context.knowledge.textFallback?.status === 'SUCCESS'"><p>文本降级：匹配 {{ context.knowledge.textFallback.matchedCount }} 条</p><div v-for="hit in context.knowledge.textFallback.candidates || []" :key="'t' + hit.chunkId" class="hit"><b>{{ hit.title }} · 分片 {{ hit.chunkId }}</b><span>文本分数 {{ hit.score }}</span><p>{{ hit.quoteText }}</p></div></template>
          </template><p v-else>{{ context.knowledge ? context.knowledge.reason : '本步骤没有执行知识检索。' }}</p>
          <h3>长期记忆读取</h3><p v-if="context.memory?.status === 'FAILED'">{{ context.memory?.reason }}</p><p v-else-if="!context.memory?.libraries?.length">{{ context.memory?.reason || '本步骤没有记忆库明细。' }}</p><p>记忆候选（Build 按预算筛选）：{{ pretty(context.memory?.memories || []) }}</p>
          <div v-for="lib in context.memory?.libraries" :key="lib.libraryId" class="memory-detail"><b>记忆库 {{ lib.libraryId }} · {{ resultStatus(lib.status) }}</b><p>实体来源字段：{{ lib.entityIdField }} · 实际实体 ID：{{ lib.entityId || '缺失' }} · 权限：{{ lib.accessMode || '默认' }}</p><p v-if="lib.status === 'READ'">读取 {{ lib.found }} 条；状态或有效期过滤 {{ lib.inactiveOrExpired }} 条；规则过滤 {{ lib.filteredByRule }} 条；参与排序 {{ lib.eligible }} 条。排序方式：{{ resultStatus(lib.ranking?.mode) }}<span v-if="lib.ranking?.reason">（{{ lib.ranking?.reason }}）</span><br>重排序：{{ resultStatus(lib.ranking?.rerankStatus) }}<span v-if="lib.ranking?.relevanceThreshold !== undefined"> · 相关性阈值 {{ lib.ranking?.relevanceThreshold }}</span></p><div v-for="item in lib.selected || []" :key="item.entryId" class="hit"><b>记忆 {{ item.entryId }}</b><span v-if="lib.ranking?.semanticScores && lib.ranking?.semanticScores[item.entryId] !== undefined">语义分数 {{ lib.ranking?.semanticScores[item.entryId] }}</span><span v-if="lib.ranking?.rerankScores && lib.ranking?.rerankScores[item.entryId] !== undefined">重排序分数 {{ lib.ranking?.rerankScores[item.entryId] }}</span><p>{{ item.content }}</p></div></div>
        </div>
      </div>
    </section>
    <section class="card timeline-panel"><div class="card-head"><div><h2>执行记录</h2><p>每条记录来自当前调试线程的真实检查点。</p></div></div>
      <div class="timeline"><div v-if="!run || !run.trace.length" class="empty">节点执行后显示时间线。</div><button v-for="(item, index) in run ? run.trace : []" :key="index" class="timeline-row" @click="selectNode(item.node, index)" :class="{picked: selectedIndex === index}"><span>{{ index + 1 }}</span><strong>{{ name(item.node) }}</strong><small>{{ item.durationMs }} ms</small>
        <div v-if="stepSummary(item)" class="timeline-note">{{ stepSummary(item) }}</div>
        <div v-if="item.modelCalls" class="timeline-note">模型请求 {{ item.modelCalls }} 次 · 输入 {{ item.usage?.input_tokens ?? '—' }} / 输出 {{ item.usage?.output_tokens ?? '—' }} Token</div></button></div>
      <div v-if="run" class="runtime-info"><p>状态：{{ statusLabel }}</p><p>检查点：{{ run.checkpointId }}</p><p>调试 ID：{{ run.runId }}</p></div><div v-if="run && run.status === 'COMPLETED'" class="answer"><strong>最终回答</strong><p>{{ run.response }}</p></div>
    </section>
  </div>
  <details class="card basics"><summary>查看图如何构建：State、Node、Edge、START、END 与 compile</summary><GraphBasics /></details>
</template>

<style scoped>
.cost{display:grid;grid-template-columns:72px 1fr 48px;align-items:center;gap:10px;font-size:12px;margin-bottom:5px}
.cost progress{width:100%;accent-color:#2d6cda;height:10px}.cost b{text-align:right}
.step-panel,.timeline-panel{min-width:0}
.step-content,.answer,.readable{overflow-wrap:anywhere}.step-panel .pill{white-space:nowrap;margin-left:8px}

.debug-status { padding: 7px 12px; border-radius: 7px; background: var(--aic-primary-soft); color: var(--aic-primary); font-size: 13px; }
.debug-form { padding: 24px; margin-bottom: 20px; }
.debug-form label { display: block; min-width: 0; color: #3f5673; font-size: 14px; line-height: 1.65; }
.debug-form textarea, .debug-form select, .debug-form input { display: block; margin: 7px 0 16px; }
.debug-form textarea { min-height: 84px; }
.debug-fields { display: grid; grid-template-columns: 1fr 1fr; gap: 16px; }
.extra summary { cursor: pointer; color: #42638a; font-size: 13px; }
.extra input { margin-top: 10px; }
.controls { display: flex; flex-wrap: wrap; gap: 10px; margin: 20px 0 14px; }
.hint { color: var(--aic-text-muted); font-size: 13px; line-height: 1.7; margin: 8px 0; }
.debug-form .hint { background: #f6f9fd; padding: 12px 14px; border-radius: 8px; margin-bottom: 0; }
@media(max-width: 760px) {
  .debug-form { padding: 16px; }
  .debug-fields { gap: 0; }
  .controls button { padding-inline: 10px; flex: 1 1 122px; }
}
.flow-section{margin-bottom:20px}.map-area{padding:0 22px 16px}.step-meta p{overflow-wrap:anywhere}.timeline-row.picked{border-color:#89acf4;background:#edf4ff}.debug-workspace{display:grid;grid-template-columns:minmax(0,1.4fr) minmax(300px,.6fr);gap:20px}.step-content{padding:0 22px 22px}.step-meta{color:#7890ac;font-size:12px;margin-bottom:12px}.step-content details{margin:12px 0}.step-content summary,.basics summary{cursor:pointer;font-weight:600;color:#315885}.step-content pre{padding:12px;background:#f5f8fc;border:1px solid #e8eef7;border-radius:6px;white-space:pre-wrap;word-break:break-word;max-height:280px;overflow:auto;color:#405d7b;font-size:12px;line-height:1.6}.readable{padding:12px 14px;margin:10px 0;background:#f1f6ff;border-radius:7px;color:#49617d;font-size:12px;line-height:1.7}.readable h3{color:#254a83;font-size:14px;margin:0 0 8px}.readable p{white-space:pre-wrap;margin:5px 0}.context-details h3{margin:20px 0 8px;color:#253d5e;font-size:14px}.context-details p,.runtime-info p{font-size:12px;color:#667d98;line-height:1.7}.hit,.memory-detail{padding:10px 12px;margin:8px 0;background:#f7f9fc;border:1px solid #e7eef7;border-radius:6px}.hit b,.hit span{display:block;font-size:12px}.hit span{color:#7990ab}.hit p{margin:5px 0;white-space:pre-wrap}.timeline{padding:0 22px}.timeline-note{width:100%;padding-left:33px;overflow-wrap:anywhere;line-height:1.5;font-size:12px;color:#516887}.timeline-row{display:flex;align-items:center;flex-wrap:wrap;gap:4px 10px;width:100%;padding:10px;text-align:left;background:#f8faff;border:1px solid #edf2fa;border-radius:6px;margin-bottom:8px;color:#48627f}.timeline-row span{display:grid;place-items:center;width:23px;height:23px;border-radius:50%;background:#e8f0ff;color:#275ed4}.timeline-row small{margin-left:auto;color:#8a9cb1}.runtime-info,.answer{margin:16px 22px;padding:12px;background:#f5f8fd;border-radius:6px;overflow-wrap:anywhere}.answer p{white-space:pre-wrap;font-size:13px;line-height:1.7}.basics{margin-top:20px;padding:20px 22px}@media(max-width:1100px){.debug-workspace{grid-template-columns:1fr}}@media(max-width:700px){.debug-fields{grid-template-columns:1fr}}
</style>
