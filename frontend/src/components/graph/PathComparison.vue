<script>
import { integrationPaths } from './integrationPaths.js'
import {
  AuditOutlined, BookOutlined, BranchesOutlined, CheckCircleOutlined, CloudSyncOutlined,
  DatabaseOutlined, EditOutlined, FileSearchOutlined, FileTextOutlined, ForkOutlined,
  HistoryOutlined, NodeIndexOutlined, PauseCircleOutlined, SafetyCertificateOutlined,
  SolutionOutlined, ToolOutlined
} from '@ant-design/icons-vue'

/**
 * 对照图只读本地案例，不向后端发送问题，也不会消耗模型额度。
 * 每项依次是图标、操作和操作结果。先声明可复用的节点，再按场景组合。
 */
const understand = ['FileSearchOutlined', 'NLU 理解问题', '模型提取意图、实体与候选检索词']
const update = ['HistoryOutlined', 'DST 更新会话', '裁剪历史，合并槽位与本轮输入']
const plan = ['BranchesOutlined', 'DPL 再次请求模型', '规划知识、记忆、技能与外部工具']
const legacy = [understand, update, plan]
const combined = ['NodeIndexOutlined', '理解与规划共用一次请求', '参考历史，返回意图与候选执行计划']
const guard = ['SafetyCertificateOutlined', 'DST 更新一次，DPL 按权限裁决', '校验资源范围与技能策略']
const current = [combined, guard]
const generate = ['EditOutlined', 'NLG 生成回答', '根据上下文预算选用资料与近期历史']
const review = ['AuditOutlined', '对照资料校对', '核实术语、数字、页码和表述']
const knowledge = ['BookOutlined', '知识检索', '混合召回，按配置重排序与筛选']
const memory = ['DatabaseOutlined', '读取当前实体的记忆', '按规则、状态、有效期与相关性筛选']

/** 假设规划成功且未额外重试，凡涉及知识校对均以知识命中为前提。 */
const paths = {
  dependent: {
    name: '先从记忆确定资料', question: '上次我提过的那本书，第三章讲了什么？',
    captions: ['固定顺序', '按依赖执行'],
    old: legacy.concat([
      ['FileTextOutlined', '先查知识，再读记忆', '检索时可能尚未确定目标书名'],
      ['EditOutlined', 'NLG 汇总已有结果', '当前轮次无法直接回到知识节点']
    ]),
    now: current.concat([
      ['DatabaseOutlined', '先找出用户提到的书名', '存在多个候选或未找到时，停下来澄清'],
      ['BookOutlined', '书名明确后才查第三章', '仍须核验文档范围与访问权限'],
      ['AuditOutlined', '命中后生成并校对', '只引用确认的文档版本']
    ]),
    note: '依赖决定顺序。若前一步没有给出唯一书名，后一步暂停，避免答错书。',
    scope: '假设近期对话中没有书名。记忆只提供定位线索，文档权限仍由服务端校验。'
  },
  mixed: {
    name: '结合个人背景查资料', question: '结合我的技术背景，讲解书里的 Agent 记忆机制。',
    captions: ['4 次', '3 次'],
    old: legacy.concat([['FileTextOutlined', '先知识，后记忆', '资料查完后才查个人背景'], generate, review]),
    now: current.concat([
      ['ForkOutlined', '知识与记忆并行', '查书中原文的同时查个人背景'],
      ['SolutionOutlined', '按来源汇合证据', '书中结论与个性化示例分开标注'], generate, review
    ]),
    note: '已知资料主题，背景只影响举例。两项可以同时查，仍保留知识校对。'
  },
  skill: {
    name: '知识与讲解技能', question: '用已选的讲解技能，按书中的定义解释 Agent。',
    captions: ['5 次', '3 次'],
    old: legacy.concat([
      ['SafetyCertificateOutlined', '技能授权与知识召回', '版本校验通过，资料命中'],
      ['ToolOutlined', '工具模型判断', '本轮没有调用动作'],
      ['CheckCircleOutlined', '生成并校对', '两次模型请求']
    ]),
    now: current.concat([
      ['FileTextOutlined', '确认技能只含讲解说明', '无文件、脚本或外部工具需求'], knowledge,
      ['CheckCircleOutlined', '生成并校对', '应用说明并校验输出格式']
    ]),
    note: '仅含说明的技能可跳过空的工具判断。含脚本或动态资源的技能仍按授权和需要执行。'
  },
  knowledge: {
    name: '仅查知识库', question: '书里是怎么定义 Agent 的？',
    captions: ['4 次', '3 次'],
    old: legacy.concat([knowledge, generate, review]),
    now: current.concat([knowledge, ['FileSearchOutlined', '核查资料是否命中', '缺少依据时说明缺口'], generate, review]),
    note: '减少一次重复推理，保留资料校对。个人记忆无需参与。'
  },
  memory: {
    name: '仅查个人记忆', question: '我之前说过自己最常用什么编程语言吗？',
    captions: ['3 次', '2 次'],
    old: legacy.concat([memory, generate]),
    now: current.concat([memory, ['EditOutlined', '结合记忆与时间范围回答', '未命中时不能断言用户从未说过']]),
    note: '近期历史足够时可以直接使用。本例需要跨会话读取长期记忆，无需查书。'
  },
  greeting: {
    name: '独立寒暄', question: '你好！', captions: ['3 次', '1 次'],
    old: legacy.concat([['EditOutlined', '生成问候', '跳过知识和记忆读取']]),
    now: [
      ['BranchesOutlined', '整句命中独立寒暄', '没有其他任务、附件或指定技能'],
      ['HistoryOutlined', 'DST 记录本轮', '本地生成直答计划'],
      ['EditOutlined', '按智能体风格回复', '仅回答需要调用模型']
    ],
    note: '“你好，帮我查书”不属于独立寒暄。含任务或依赖历史时仍需正常规划。'
  },
  tool: {
    name: '外部写入与确认', question: '把刚才的讲解保存到我的笔记。',
    captions: ['请求级确认', '具体动作确认'],
    old: legacy.concat([
      ['PauseCircleOutlined', '未确认时提示用户', '工具尚未执行'],
      ['ToolOutlined', '确认请求后重新规划', '按新计划筛选并校验工具'],
      ['EditOutlined', '在回答中使用工具结果', '由生成阶段组织工具推理']
    ]),
    now: [
      combined, ['SafetyCertificateOutlined', '校验权限与最终参数', '确定笔记本、标题和正文'],
      ['PauseCircleOutlined', '保存待办，暂停执行', '展示具体操作，等待确认'],
      ['CloudSyncOutlined', '确认后恢复，重新核权', '校验主体和参数摘要'],
      ['ToolOutlined', '执行已核准的工具', '同一操作复用已知结果'],
      ['CheckCircleOutlined', '根据真实结果答复', '结果未知先核对，避免重复写入']
    ],
    note: '用户修改目标或正文后需要重新确认。若下游无法查询结果，保留未知状态。',
    scope: '假设已挂载写笔记工具。等待期间不执行写入，拒绝或过期即结束该待办。'
  }
}

/** 平台架构、接入说明与离线文档共用同一份场景数量。 */
export const pathCounts = Object.freeze({
  original: Object.keys(paths).length,
  integrations: Object.keys(integrationPaths).length
})

export default {
  components: { AuditOutlined, BookOutlined, BranchesOutlined, CheckCircleOutlined, CloudSyncOutlined,
    DatabaseOutlined, EditOutlined, FileSearchOutlined, FileTextOutlined, ForkOutlined, HistoryOutlined,
    NodeIndexOutlined, PauseCircleOutlined, SafetyCertificateOutlined, SolutionOutlined, ToolOutlined },
  props: { compareIntegrations: { type: Boolean, default: false } },
  // 两份对照图独立保存选中项，切换新场景不影响原有七种对话示例。
  data() {
    return this.compareIntegrations ? { paths: integrationPaths, scenario: 'engines' } : { paths, scenario: 'dependent' }
  },
  computed: {
    active() { return this.paths[this.scenario] }
  }
}
</script>

<template>
  <section class="paths" :id="compareIntegrations ? 'integration-comparison' : 'path-comparison'"
    :aria-label="compareIntegrations ? '模型与工具接入对照' : '对话路径对照'">
    <div class="paths-head">
      <div v-if="compareIntegrations"><span>AI 中台 · 模型与工具接入对照</span><h3>接入与运行流程的变化</h3></div>
      <div v-else><span>AI 中台 · 对话路径对照</span><h3>同一个问题，两种执行路径</h3></div>
      <label>{{ compareIntegrations ? '优化场景' : '用户场景' }}
        <select v-model="scenario">
          <option v-for="(item, id) in paths" :key="id" :value="id">{{ item.name }}</option>
        </select>
      </label>
    </div>
    <div aria-live="polite">
      <div class="question">“{{ active.question }}”</div>
      <p class="entry">{{ active.entry || '共同入口　身份与租户校验 → 加载智能体 → Redis 恢复会话' }}</p>
      <div class="compare">
        <section v-for="(version, index) in ['old', 'now']" :key="version" :class="version">
          <header><strong>{{ index ? '优化后' : '优化前' }}</strong><span>{{ active.captions[index] }}</span></header>
          <ol>
            <li v-for="(step, i) in active[version]" :key="i">
              <span class="symbol" aria-hidden="true"><component :is="step[0]" /></span>
              <div><strong>{{ step[1] }}</strong><p>{{ step[2] }}</p></div>
            </li>
          </ol>
        </section>
      </div>
      <footer><strong>{{ active.note }}</strong>
        <p>{{ active.scope || '次数按规划成功且无重试的示例估算。涉及知识检索时假设资料命中并启用校对。仅含同步对话模型请求，向量化、重排序和后台抽取另计。' }} 本图为静态示例，不发送问题。</p>
        <aside v-if="active.check" class="verified-case" aria-label="本次验证">
          <span><CheckCircleOutlined aria-hidden="true" /> {{ active.check.kind }}</span>
          <p>{{ active.check.result }}</p>
        </aside>
      </footer>
    </div>
  </section>
</template>

<style scoped>
.paths{container-type:inline-size;margin:24px 0;padding:22px;border:1px solid #dfe8f4;border-radius:12px;color:#203858;background:#fff}
.paths-head,.compare header,.paths-head label{display:flex;align-items:center;justify-content:space-between;flex-wrap:wrap;gap:8px}
.paths-head span,.paths-head label,.paths p{font-size:13px;color:#566d89;line-height:1.6}
.paths-head h3{color:#162e50;font-size:18px;margin:5px 0}
.paths-head select{width:auto;min-width:188px;color:#203858}
.question{font-size:17px;line-height:1.7;color:#112c50;font-weight:600;margin-top:16px}
.compare{display:grid;grid-template-columns:1fr 1fr;gap:22px;margin:16px 0}
.old{--line:#3269cc;--tint:#eef5ff}
.now{--line:#cf5c12;--tint:#fff3e8}
.compare header{background:var(--tint);border-top:2px solid var(--line);padding:12px 16px}
.compare ol{padding:0 12px;list-style:none;margin:4px 0}
.compare li{display:grid;grid-template-columns:42px 1fr;gap:16px;position:relative;align-items:center;min-height:79px;padding:12px 0}
.symbol{display:grid;place-items:center;color:var(--line);background:var(--tint);width:42px;height:42px;border-radius:11px;font-size:22px}
.compare li:not(:last-child):after{content:'↓';color:var(--line);position:absolute;bottom:-11px;left:0;width:42px;text-align:center}
.compare p{margin:3px 0 0}
.paths footer{padding-top:16px;border-top:1px solid #e1e9f2;line-height:1.7}
.verified-case{margin-top:12px;display:flex;align-items:baseline;gap:12px;flex-wrap:wrap;padding:12px 14px;background:#f1f8fa;border-radius:8px}
.verified-case span{display:inline-flex;align-items:center;gap:6px;color:#066a68;font-size:13px;font-weight:600}
.verified-case p{margin:0;flex:1 1 300px;color:#294a60}
@container(max-width:680px){.compare{grid-template-columns:1fr}.paths-head select{max-width:100%;min-width:0}.compare li{gap:10px}.compare ol{padding:0}}
</style>
