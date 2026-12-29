<script>
/**
 * 检索时间轴使用同一轮中的毫秒时间戳计算相对起点，直观看到两路是否重叠。
 * 补查在单独步骤执行，以 attempt 标明次数。没有分支时不模拟时间或命中量。
 */
export default {
  props: { retrieval: { type: Object, default: null }, observation: { type: Object, default: null } },
  computed: {
    mode() {
      const modes = { PARALLEL: '知识与记忆并行', MEMORY_FIRST: '记忆优先，先确认目标', KNOWLEDGE_ONLY: '仅查询知识', MEMORY_ONLY: '仅读取记忆', RETRY: '只读补查' }
      return modes[this.retrieval?.executionMode] || this.retrieval?.executionMode || '检索明细'
    },
    branches() { return Array.isArray(this.retrieval?.branches) ? this.retrieval.branches : [] },
    start() { return Math.min(...this.branches.map(function (x) { return x.startedAt })) },
    span() { return Math.max(1, Math.max(...this.branches.map(function (x) { return x.finishedAt })) - this.start) }
  },
  methods: {
    place(branch) {
      const offset = (branch.startedAt - this.start) / this.span
      const length = (branch.finishedAt - branch.startedAt) / this.span
      return { left: 100 * offset + '%', width: 100 * length + '%' }
    },
    name(branch) { return { knowledge: '知识库', memory: '记忆库' }[branch] || branch },
    status(value) {
      return { HIT: '命中', SUCCESS: '成功', READ: '已读取', NO_HIT: '无命中', NOT_REQUIRED: '本轮无需求', NOT_CONFIGURED: '未配置', UNAVAILABLE: '不可用或无权限', FAILED: '失败', TIMEOUT: '超时', SKIPPED: '已跳过', MISSING_ENTITY_ID: '缺少实体标识', RESOLVED: '已定位', AMBIGUOUS: '资料不唯一', MISSING: '资料缺失', BLOCKED: '前置条件未满足', CONTINUE: '继续', RETRY: '补查', CLARIFY: '澄清' }[value] || value
    }
  }
}
</script>
<template>
  <div v-if="branches.length || observation?.route || retrieval?.executionMode" class="branches">
    <strong v-if="branches.length">{{ mode }}</strong>
    <div class="branch" v-for="(row, i) in branches" :key="i">
      <span>{{ name(row.branch) }} · 第 {{ row.attempt || 1 }} 次</span>
      <div class="track" :aria-label="name(row.branch) + ' 起始偏移 ' + (row.startedAt - start) + ' 毫秒'">
        <i :class="{memory: row.branch === 'memory'}" :style="place(row)"></i>
      </div>
      <small>+{{ row.startedAt - start }} ms · {{ row.latencyMs }} ms · {{ status(row.status) }} · {{ row.hitCount }} 条</small>
    </div>
    <p v-if="retrieval?.knowledgeStatus || retrieval?.memoryStatus">
      <span v-if="retrieval.knowledgeStatus">知识库　{{ status(retrieval.knowledgeStatus) }}</span>
      <span v-if="retrieval.memoryStatus">　记忆库　{{ status(retrieval.memoryStatus) }}</span>
    </p>
    <p v-if="retrieval?.queryRestricted || observation?.status === 'NEEDS_TOPIC'">请补充可独立检索的资料主题，避免把个人信息带入知识查询。</p>
    <p v-if="retrieval?.documentResolution">目标资料　{{ status(retrieval.documentResolution) }}</p>
    <div v-if="observation?.route" class="reason"><strong>证据判断 · {{ status(observation.route) }}</strong>
      <p>{{ observation.reason }}<span v-if="observation.retryCount">　补查 {{ observation.retryCount }} 次</span></p>
      <p v-if="observation.missing?.length">缺失项　{{ observation.missing.map(name).join('、') }}</p>
    </div>
  </div>
</template>
<style scoped>
.branches{font-size:13px;line-height:1.7;padding:12px 14px;background:#f4f8fd;border-radius:7px;margin:12px 0;color:#264669;container-type:inline-size}
.branch{display:grid;grid-template-columns:auto minmax(60px,1fr) auto;align-items:center;gap:8px;margin-top:8px;font-size:12px}
.track{height:9px;background:#e6edf6;position:relative;border-radius:5px}
.track i{position:absolute;height:100%;border-radius:5px;background:#4270ce;min-width:2px}
.track i.memory{background:#19947e}.branch small{font-size:12px;font-variant-numeric:tabular-nums}
.branch+.reason{margin-top:12px;border-top:1px solid #d7e1ee;padding-top:10px}.reason p{color:#486687}
@container(max-width:420px){.branch{grid-template-columns:auto minmax(60px,1fr)}.branch small{grid-column:1/-1}}
</style>
