<script>
import sample from '../data/release-checks.json'

/** 各状态码说明对应隔离回归的实际操作。接口权限和实时服务健康由当前部署负责。 */
const labels = {
  200: '请求成功',
  201: '已创建资源',
  202: '已受理，等待后续处理',
  204: '操作成功，无需返回内容',
  400: '参数或资源范围无效',
  401: '身份无效或登录已失效',
  403: '权限不足',
  404: '找不到目标资源',
  409: '版本冲突或重复确认',
  413: '上传内容超过限制',
  429: '请求达到频率限制'
}

/** 只装载已审核的计数快照。由一份数据推导卡片和明细，避免手填多处总数。 */
export default {
  name: 'ReleaseChecks',
  data() { return { sample } },
  computed: {
    rows() {
      return Object.entries(this.sample.statuses).map(function ([code, value]) {
        return { code, value, label: labels[code] || '其他响应' }
      })
    },
    // 成功响应与拒绝场景分开统计，防止将有意触发的 4xx 解释为服务异常。
    successes() {
      let count = 0
      for (const row of this.rows) {
        if (row.code.startsWith('2')) count += row.value
      }
      return count
    },
    metrics() {
      let total = 0
      let denied = 0
      let failures = 0
      for (const row of this.rows) {
        total += row.value
        if (row.code.startsWith('4')) denied += row.value
        if (row.code.startsWith('5')) failures += row.value
      }
      return [
        { title: '至少成功一次的接口', value: this.sample.passed, unit: ' / ' + this.sample.routes },
        { title: '接口请求', value: total, unit: ' 次' },
        { title: '4xx 校验与冲突', value: denied, unit: ' 次' },
        { title: '5xx 服务异常', value: failures, unit: ' 次' }
      ]
    }
  }
}
</script>

<template>
  <div class="release-checks">
    <div class="counters" role="group" aria-label="隔离回归统计">
      <div v-for="counter in metrics" :key="counter.title">
        <span>{{ counter.title }}</span>
        <b>{{ counter.value.toLocaleString('zh-CN') }}<small>{{ counter.unit }}</small></b>
      </div>
    </div>
    <p>其中 {{ successes.toLocaleString('zh-CN') }} 次返回 2xx。4xx 均为预期的拒绝、冲突或参数校验。接口回归与下方两类压测分别统计。</p>
    <details>
      <summary>按响应码查看请求明细</summary>
      <p>每条接口按请求方法与路径模板去重。这里统计通过本地代理发送的测试请求，不含浏览器操作、模型调用和工具出站请求。</p>
      <table>
        <thead><tr><th scope="col">响应码</th><th scope="col">本轮含义</th><th scope="col">次数</th></tr></thead>
        <tbody>
          <tr v-for="row in rows" :key="row.code">
            <th scope="row">{{ row.code }}</th><td>{{ row.label }}</td>
            <td>{{ row.value.toLocaleString('zh-CN') }}</td>
          </tr>
        </tbody>
      </table>
      <p>4xx 包含主动提交错误参数、切换身份、重复确认和触发限流的测试。实际环境遇到 4xx 时，需按返回码核对当前请求。</p>
    </details>
  </div>
</template>

<style scoped>
.release-checks { font-size: 13px; line-height: 1.6; margin: 14px 0; }
.counters { display: grid; gap: 10px; grid-template-columns: repeat(4,minmax(0,1fr)); }
.counters div { display: grid; align-content: space-between; padding: 12px 14px; background: white; border: 1px solid #dfe8f5; border-radius: 8px; }
.counters b { display: block; font: 600 24px/1.2 system-ui,sans-serif; color: #1448be; margin-top: 6px; font-variant-numeric: tabular-nums; }
.counters small { font-weight: 400; font-size: 13px; color: #526887; }
summary { cursor: pointer; color: #164bbe; padding: 10px 0 4px; }
table { background: #fff; border-collapse: collapse; width: 100%; color: #334866; font-size: 13px; }
th, td { border-bottom: 1px solid #e4ecf5; text-align: left; padding: 6px 12px; }
th { color: #203a63; font-weight: 600; }
tr > :last-child { text-align: right; font-variant-numeric: tabular-nums; }
@media(max-width:900px) {
  .counters { grid-template-columns: repeat(2,minmax(0,1fr)); gap: 6px; }
  .counters div { padding: 10px; }
  .counters b { font-size: 19px; }
  th,td { padding: 6px; }
}
</style>
