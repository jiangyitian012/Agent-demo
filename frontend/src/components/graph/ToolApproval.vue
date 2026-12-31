<script>
import { pretty, decideTool } from './flow'
import { request, jsonRequest } from '../../api'

/**
 * 只展示服务端已经冻结的动作。本组件不会缓存确认凭据，也不根据问题重新生成工具参数。
 * 页面必须保持原用户、会话、实体和智能体，后端将据此复核待确认的检查点。
 */
export default {
  props: { action: { type: Object, required: true }, scope: { type: Object, required: true } },
  emits: ['resolved', 'working'],
  data() { return { busy: false, error: '' } },
  computed: {
    expiry() {
      const value = this.action.expiresAt
      if (!value) return ''
      const date = new Date(value)
      return Number.isNaN(date.getTime()) ? value : date.toLocaleString()
    }
  },
  methods: {
    pretty,
    // 网络超时后只查询原会话，不自动重放上一次的批准请求。
    async refresh() {
      if (this.busy) return
      this.busy = true; this.error = ''
      this.$emit('working', true)
      try {
        const result = await request('/graph/pending', jsonRequest('POST', this.scope))
        if (result.status === 'NONE') result.response = '当前会话已无待确认操作，请核对执行记录。'
        this.$emit('resolved', result, result.status === 'NEEDS_CONFIRMATION')
      } catch (error) { this.error = error.message }
      finally { this.busy = false; this.$emit('working', false) }
    },
    async decide(approved) {
      if (this.busy || (approved && this.action.approvalAllowed === false)) return
      this.busy = true; this.error = ''
      this.$emit('working', true)
      try {
        const result = await decideTool(this.scope, this.action, approved)
        this.$emit('resolved', result, approved)
      } catch (error) {
        this.error = error.message + '。请先核对操作状态，避免重复提交。'
      } finally {
        this.busy = false
        this.$emit('working', false)
      }
    }
  }
}
</script>

<template>
  <section class="approval" aria-label="待确认的具体操作">
    <div class="headline"><strong>确认本轮操作</strong><span>{{ action.protocol }}</span></div>
    <p v-if="action.approvalAllowed === false" role="alert">配置或授权已变化，原操作无法继续。请取消后新建会话。</p>
    <p v-else>请核对工具、目标及参数。确认后将从当前检查点继续，取消则不执行这项操作。</p>
    <dl v-if="action.approvalAllowed !== false">
      <dt>工具</dt><dd>{{ action.name || action.toolId }} <small v-if="action.name">{{ action.toolId }}</small></dd>
      <dt>目标</dt><dd>{{ action.target || '以工具配置为准' }}</dd>
      <dt>参数</dt><dd><pre>{{ pretty(action.arguments) }}</pre></dd>
      <dt>操作编号</dt><dd>{{ action.operationId }}</dd>
      <template v-if="expiry"><dt>有效至</dt><dd>{{ expiry }}</dd></template>
    </dl>
    <div v-if="error" role="alert" class="error">{{ error }}</div>
    <div class="buttons"><button type="button" class="subtle" :disabled="busy" @click="refresh">刷新待办</button>
      <button class="subtle" type="button" :disabled="busy" @click="decide(false)">取消操作</button>
      <button v-if="action.approvalAllowed !== false" type="button" class="primary" :disabled="busy" @click="decide(true)">{{ busy ? '正在处理…' : '确认并继续' }}</button>
    </div>
  </section>
</template>

<style scoped>
.approval{padding:16px;margin:14px 0;background:#fffbf2;border:1px solid #f1d5a2;border-radius:9px;font-size:13px;color:#5b421e}
.approval .headline,.approval .buttons{display:flex;gap:10px;justify-content:space-between;align-items:center;flex-wrap:wrap}
.approval .buttons{justify-content:flex-end}
.approval p{font-size:12px;color:#7f582a;line-height:1.7}
.approval dl{display:grid;grid-template-columns:60px minmax(0,1fr);gap:8px;line-height:1.5}
.approval dd{margin:0;word-break:break-word}.approval pre{margin:0;white-space:pre-wrap;overflow-wrap:anywhere;background:white;padding:10px;border-radius:5px;text-align:left;font-size:12px;color:#4b402e;max-height:230px;overflow:auto}
</style>
