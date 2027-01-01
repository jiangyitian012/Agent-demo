<script setup>
// 仅保存验收报告中的汇总值。真实模型每轮校验编号回显，DEMO 每轮检查会话和回执。
// 同号重试会复用已提交的结果，单独列出，避免将其吞吐量当成新对话的处理能力。
const groups = [
  {
    title: '真实模型 · 第三方对话', passed: 46,
    method: '经前端代理和第三方用户令牌访问开放接口。每次新建会话，核对请求编号、随机八位数字回显及响应字段。共记录 92 次上游调用，失败和拒绝均为 0 次。',
    rows: [
      { name: 'DeepSeek', mode: 'deepseek-flash · 直连', workers: 2, requests: 6, qps: 1.72, p50: 1092, p95: 1300, p99: 1300 },
      { name: 'DeepSeek', mode: 'deepseek-flash · 直连', workers: 4, requests: 12, qps: 3.37, p50: 968, p95: 1706, p99: 1706 },
      { name: 'DeepSeek', mode: 'deepseek-flash · 直连', workers: 8, requests: 16, qps: 7.48, p50: 1000, p95: 1228, p99: 1228 },
      { name: '百炼', mode: 'qwen-plus · Spring AI', workers: 2, requests: 4, qps: 1.02, p50: 1868, p95: 2001, p99: 2001 },
      { name: '百炼', mode: 'qwen-plus · Spring AI', workers: 4, requests: 8, qps: 2.01, p50: 1896, p95: 2121, p99: 2121 }
    ],
    note: '每组仅有 4 至 16 个短对话样本，P95 和 P99 都落在本组最大值。模型、引擎与并发数不同，无法据此给厂商排名。'
  },
  {
    title: '平台链路 · 本地 DEMO 模型', passed: 560,
    method: '通过 HTTP 走完鉴权、LangGraph4j、独立 MySQL 和 Redis。临时提高测试租户和凭据的分钟配额，排除云模型耗时。限流单独验证，超额时返回 429 和 Retry-After。',
    rows: [
      { name: '独立会话', workers: 4, requests: 32, qps: 18.27, p50: 204, p95: 298, p99: 306 },
      { name: '独立会话', workers: 12, requests: 96, qps: 28.81, p50: 352, p95: 651, p99: 790 },
      { name: '独立会话', workers: 24, requests: 384, qps: 34.12, p50: 574, p95: 1634, p99: 2169 },
      { name: '同号重试', workers: 12, requests: 48, qps: 42.32, p50: 234, p95: 522, p99: 593 }
    ],
    note: '512 次独立会话与 48 次同号重试分开看。独立会话从 12 提到 24 并发时，吞吐量提高约 18%，P95 却升至原来的 2.5 倍。重试复用了已有结果。'
  }
]
// 汇总直接取各并发档位的实测请求数；通过数保留验收记录，便于与下方明细交叉检查。
function totalRequests(rows) {
  let count = 0
  for (const row of rows) count += row.requests
  return count
}
const metrics = [
  ['workers', '并发数'], ['requests', '请求数'], ['qps', '请求/秒'],
  ['p50', 'P50'], ['p95', 'P95'], ['p99', 'P99']
]
</script>

<template>
  <section class="benchmarks" aria-labelledby="review-load">
    <h2 id="review-load">真实模型与平台压测</h2>
    <p>吞吐量按本组完成的请求数除以整组耗时计算。延迟单位为毫秒，P50 是中位数，P95、P99 分别取耗时从低到高排列后第 95%、99% 位置的值。</p>
    <section v-for="group in groups" :key="group.title" class="sample">
      <h3>{{ group.title }}<span>{{ group.passed }} / {{ totalRequests(group.rows) }} 通过</span></h3>
      <p>{{ group.method }}</p>
      <table :aria-label="group.title">
        <thead><tr>
          <th scope="col">请求场景</th>
          <th v-for="[key, label] in metrics" :key="key" scope="col">{{ label }}</th>
        </tr></thead>
        <tbody>
          <tr v-for="row in group.rows" :key="row.name + row.workers">
            <th scope="row">{{ row.name }}<small v-if="row.mode">{{ row.mode }}</small></th>
            <td v-for="[key, label] in metrics" :key="key" :data-label="label">{{ row[key] }}</td>
          </tr>
        </tbody>
      </table>
      <p class="note">{{ group.note }}</p>
    </section>
    <p>本轮为单机短时采样。上线前应结合真实上下文长度、供应商配额与网络条件，在目标环境复测峰值和长时间稳定性。</p>
  </section>

  <section class="recovery" aria-labelledby="review-recovery">
    <h2 id="review-recovery">断点恢复与幂等验证</h2>
    <p>进程重启后，检查图是否从上次停下的位置继续。客户端重复提交时，检查同一请求或工具动作是否只生效一次。</p>
    <ol aria-label="冷启动恢复步骤">
      <li><b>暂停对话</b>完成 NLU，在 DST 执行前暂停。</li>
      <li><b>重启 Redis</b>等待 AOF 日志刷盘，再重启独立 Redis。</li>
      <li><b>恢复检查点</b>第二个 JVM 加载 prod 配置，从 DST 继续。</li>
      <li><b>核对提交</b>执行到 commit，核对回执、续问和重置。</li>
    </ol>
    <p class="trace">实测路径　nlu → <strong>dst</strong> → dpl → skill → context → observe → build → nlg → commit</p>
    <ul>
      <li><b>快照窗口</b>　上限设为 32，写入 45 个后保留 32 个。最新快照可以恢复，过期快照被拒绝，支持逐节点推进。</li>
      <li><b>重复请求</b>　48 次同号重试只新增 1 份回执和 1 条会话。原请求可重放，轮换接入凭据后旧用户令牌无法读取回执。</li>
      <li><b>工具待办</b>　恢复待确认动作后，4 次并发确认中 1 次完成、3 次返回 409，MCP 工具实际执行 1 次。撤销授权后只允许取消，其他接入方无法代为确认。</li>
    </ul>
    <p class="note">本轮验证已刷盘的数据在 Redis 和应用重启后可恢复。尚未刷盘时的突然断电、跨机房故障和下游外部写入仍需单独演练。</p>
  </section>
</template>

<style scoped>
.benchmarks, .recovery { container-type: inline-size; margin: 28px 0; min-width: 0; }
h2, h3, b, th { color: #142e54; }
h2 { font-size: 18px; margin: 0 0 10px; }
h3 { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; font-size: 16px; margin: 0; }
h3 span { background: #e7f8f3; color: #087257; font-size: 12px; border-radius: 5px; padding: 2px 8px; }
p { margin: 6px 0 12px; }
.sample { margin: 20px 0; }
.note { font-size: 13px; color: #526887; margin-top: 10px; }
table { border-collapse: separate; border-spacing: 0; width: 100%; font-size: 14px; border: 1px solid #dfe8f5; border-radius: 9px; overflow: hidden; }
th, td { text-align: right; padding: 9px 14px; font-variant-numeric: tabular-nums; }
thead th { background: #f1f6ff; font-size: 13px; }
tr > th:first-child { text-align: left; }
tbody :is(td, th) { border-top: 1px solid #e6edf8; }
tbody tr:hover { background: #f8fbff; }
small { display: block; font-size: 12px; color: #536e8c; font-weight: 400; }
ol { display: grid; grid-template-columns: repeat(4,minmax(0,1fr)); gap: 12px; list-style: none; padding: 0; counter-reset: stage; }
ol li { counter-increment: stage; font-size: 13px; padding-top: 10px; border-top: 2px solid #c1d8ff; }
ol b { display: block; font-size: 14px; }
ol b::before { content: counter(stage, decimal-leading-zero); color: #2060d5; margin-right: 8px; }
.trace { background: #f0f6ff; color: #1c4ea6; border-radius: 8px; padding: 10px 14px; font-size: 13px; }
ul { padding-left: 20px; }
ul li { margin: 6px 0; }
ul li::marker { color: #427bf2; }
/* 窄屏按场景分组显示六项指标，读数时不需要横向拖动。 */
@container (max-width: 650px) {
  thead { position: absolute; width: 1px; height: 1px; clip-path: inset(50%); overflow: hidden; }
  table, tbody { display: block; }
  tr { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); }
  tbody th { grid-column: 1 / -1; padding: 8px 12px; background: #f1f6ff; }
  small { display: inline-block; margin-left: 8px; }
  tbody td { border: 0; text-align: center; padding: 5px 0; }
  td::before { content: attr(data-label); display: block; color: #536e8c; font-size: 12px; }
  ol { grid-template-columns: 1fr 1fr; }
}
@container (max-width: 400px) {
  ol { grid-template-columns: 1fr; gap: 6px; }
  ol li { padding: 0 0 0 10px; border-top: 0; border-left: 2px solid #c1d8ff; }
}
</style>
