<script>
import { phases, nodeInfo } from './flow'

/** 四组表示节点职责，底部的时间线才是本次实际经过的节点，补查节点按执行次数逐项显示。 */
export default {
  props: {
    trace: { type: Array, default() { return [] } },
    selected: { type: String, default: 'nlu' },
    selectedIndex: { type: Number, default: -1 },
    next: { type: String, default: '' },
    complete: Boolean, running: Boolean, debugging: Boolean, guide: Boolean,
    breakpoints: { type: Array, default() { return [] } }
  },
  emits: ['select', 'update:breakpoints'],
  data() { return { phases } },
  computed: {
    details() { return nodeInfo(this.selected) },
    totals() {
      let elapsed = 0
      let calls = 0
      let measured = false
      for (const step of this.trace) {
        elapsed += Number(step.durationMs || 0)
        if (step.modelCalls != null) {
          calls += Array.isArray(step.modelCalls) ? step.modelCalls.length : Number(step.modelCalls)
          measured = true
        }
      }
      return this.trace.length + ' 步 · 节点累计 ' + elapsed + ' ms' + (measured ? ' · 模型请求 ' + calls + ' 次' : '')
    }
  },
  methods: {
    info: nodeInfo,
    count(id) { return this.trace.filter(function (step) { return step.node === id }).length },
    state(id) {
      if (id === this.next && !this.complete) return this.running ? 'running' : 'paused'
      if (this.count(id)) return 'done'
      if (this.complete) return 'skipped'
      return 'waiting'
    },
    label(id) {
      const count = this.count(id)
      return { waiting: '未执行', running: '执行中', paused: id === 'await' ? '等待确认' : '下一步', done: count > 1 ? '已执行 ' + count + ' 次' : '已执行', skipped: '已跳过' }[this.state(id)]
    },
    toggle(id) {
      const next = this.breakpoints.filter(function (value) { return value !== id })
      if (next.length === this.breakpoints.length) next.push(id)
      this.$emit('update:breakpoints', next)
    }
  }
}
</script>

<template>
  <div class="flow-map">
    <div v-if="guide" class="external">
      <strong>控制台 · 第三方 · 兼容接口</strong>
      <span>文字或语音识别 → 校验身份与资源范围 → 加载智能体 → 恢复 Redis 会话</span>
    </div>
    <div class="stages" aria-label="图节点分组">
      <section v-for="(phase, index) in phases" :key="phase.title" class="phase">
        <header><strong>0{{ index + 1 }}　{{ phase.title }}</strong><small>{{ phase.subtitle }}</small></header>
        <div v-for="node in phase.nodes" :key="node.id" class="station" :class="[state(node.id), {current: selected === node.id}]">
          <button type="button" :aria-pressed="selected === node.id" @click="$emit('select', node.id, -1)">
            <b>{{ node.title }}</b><span>{{ node.subtitle }}</span>
            <small v-if="!guide && (trace.length || next || complete)">{{ label(node.id) }}</small>
          </button>
          <label v-if="debugging" :class="{ marked: breakpoints.includes(node.id) }">
            <input type="checkbox" :checked="breakpoints.includes(node.id)" :aria-label="node.title + ' 断点'" @change="toggle(node.id)">断点
          </label>
        </div>
      </section>
    </div>
    <div v-if="guide" class="external">
      <strong>正常完成 · 会话与记忆</strong>
      <span>返回最终内容 → 按需合成语音　｜　读写挂载按规则入队 → 后台抽取、校验与索引</span>
    </div>
    <div v-if="guide" class="focus"><strong>{{ details.title }} · {{ details.subtitle }}</strong>
      <p>{{ details.purpose }}</p><small>调试时关注　{{ details.inspect }}</small>
    </div>
    <div v-else-if="trace.length" class="route">
      <div class="trace-top"><strong>实际执行路径</strong><span>{{ totals }}</span></div>
      <div class="hops">
        <span>START</span>
        <template v-for="(step, index) in trace" :key="index">
          <span aria-hidden="true">→</span>
          <button type="button" :class="{active: selectedIndex === index}" @click="$emit('select', step.node, index)">{{ info(step.node).title }}<small v-if="step.durationMs != null">{{ step.durationMs }} ms</small></button>
        </template>
        <span v-if="complete">→ END</span><span v-else-if="next">→ {{ info(next).title }}</span>
      </div>
    </div>
    <p v-else-if="!guide" class="hint">选中节点可查看职责。运行后将在此显示实际顺序、耗时与补查次数。</p>
  </div>
</template>

<style scoped>
.flow-map{container-type:inline-size;color:#263c58;font-size:13px;line-height:1.5}
.stages{display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:12px}
.phase{--tone:#205ac5;--base:#eff5ff;border-radius:9px;padding:10px;background:var(--base)}
.phase:nth-child(2){--tone:#09766d;--base:#eef9f6}
.phase:nth-child(3){--tone:#9b5212;--base:#fff6e9}
.phase:nth-child(4){--tone:#6c46b6;--base:#f5f2ff}
.phase header{padding:2px 4px 6px;color:var(--tone)}
.phase header strong,.phase header small{display:block}
.phase header small{font-size:12px;margin-top:3px;color:#55697f}
.station{background:white;border:1px solid #dfe6f0;border-radius:7px;margin-top:7px;display:flex;align-items:center;min-height:50px}
.station button{display:flex;flex-wrap:wrap;align-items:center;gap:3px 8px;text-align:left;flex:1;font-size:13px;background:transparent;border:0;padding:9px 10px;color:#344b69}
.station button b{color:var(--tone);font-weight:650}
.station small{display:block;width:100%;color:#69809b;font-size:11px}
.station.done small{color:#037458}.station.paused small{color:#9c590a}.station.running small{color:#165bcc}
.station.skipped{background:#ffffff90}.station.current,.station:hover{border-color:var(--tone)}
.station.current{box-shadow:0 0 0 1px var(--tone)}.station.paused{background:#fff7df;border-color:#d3a246}
.station label{cursor:pointer;display:flex;align-items:center;gap:4px;font-size:11px;white-space:nowrap;color:#637690;padding:10px 7px 10px 2px}
.station input{margin:0;width:auto;accent-color:#c24132}.station label.marked{color:#b42e25}
.external,.focus,.route{border:1px solid #dde7f3;border-radius:8px;padding:13px 16px;background:#f8fafe;margin-top:14px}
.external{display:flex;gap:7px 18px;align-items:center;flex-wrap:wrap}
.external:first-child{margin:0 0 14px}.external span,.focus p,.hint{color:#526882;font-size:13px;line-height:1.65}
.focus small{font-size:12px;color:#3760a0;margin-top:6px;display:block}
.trace-top{display:flex;align-items:center;justify-content:space-between;gap:8px;flex-wrap:wrap}
.trace-top span,.hops span{color:#596f89;font-size:12px}
.hops{display:flex;align-items:center;gap:6px;flex-wrap:wrap;margin-top:10px}
.hops button{border:1px solid #d8e4f2;background:#fff;color:#244c85;border-radius:6px;padding:5px 8px;font-size:12px}
.hops button.active{border-color:#5b8cdc;background:#e8f0ff}.hops small{display:block;color:#647995}
.hint{margin:14px 0 0}
@container(max-width:940px){.stages{grid-template-columns:repeat(2,minmax(0,1fr))}}
@container(max-width:490px){.stages{grid-template-columns:1fr}}
</style>
