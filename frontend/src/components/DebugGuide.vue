<script setup>
import { ref } from 'vue'
import GraphBasics from './GraphBasics.vue'
import { nodeInfo } from './graph/flow'

defineProps({ allowDebug: Boolean })
defineEmits(['start'])

// 只展示案例的关键节点。复用调试器的节点名和检查字段，示例不读取用户数据。
const points = [
  ['nlu', '识别“那本书”指向历史信息，提取“第三章”作为本轮要查的内容。'],
  ['dpl', '先确认允许读哪份记忆、查哪个知识库。看 dependency，确认是否要先取得书名。'],
  ['context', '先按实体读取记忆。如果只找到《智能体入门》，再在允许访问的版本中查找第三章。'],
  ['observe', '检查证据是否足以作答。如果找到了两本不同的书且无法确定目标，应先请用户确认书名。'],
  ['build', '检查第三章的证据是否进入本轮上下文。检索命中后，还要经过筛选和输入长度限制。'],
  ['commit', '核对最终答复引用的书名、章节与来源。如果本轮需要澄清，这里应显示追问。']
]
const current = ref(2)
</script>

<template>
  <article class="debug-guide">
    <h2 id="debug-intro">图流程调试</h2>
    <p>回答缺少依据时，沿着执行路径检查系统如何理解问题、查到了哪些资料，以及最终交给模型的内容。</p>
    <div class="modes">
      <div><strong>可视化单步调试</strong><p>检查一次提问。可在节点前暂停，逐步查看输入、输出和状态变化。使用独立检查点，不创建长期记忆抽取任务，也不真实执行外部工具或脚本。</p></div>
      <div><strong>普通对话与检查点</strong><p>验证连续追问、记忆写入和工具确认。普通对话使用真实会话，可能按挂载规则写入长期记忆。确认操作前请核对目标和参数。</p></div>
    </div>
    <p v-if="allowDebug" class="tip">下方示例可直接点选。切换到“在线调试”后使用当前工作区的配置，调用模型和检索服务可能产生费用。</p>
    <p v-else class="tip">当前账号可阅读示例。在线调试需要租户账号，并具备图流程调试菜单、图运行、智能体查看、知识库查看和记忆库查看权限。</p>

    <h3 id="debug-example">跟着一个问题看节点</h3>
    <div class="example">
      <small>示例 · 选一个关键节点查看检查方法</small>
      <blockquote>“上次我提到的那本书，第三章讲了什么？”</blockquote>
      <div class="points" role="group" aria-label="示例关键节点">
        <button v-for="([id], index) in points" :key="id" type="button"
          :aria-pressed="index === current" @click="current = index">{{ nodeInfo(id).title }}</button>
      </div>
      <div aria-live="polite">
        <strong>{{ nodeInfo(points[current][0]).subtitle }}</strong>
        <p>{{ points[current][1] }}</p>
        <small>检查字段　{{ nodeInfo(points[current][0]).inspect }}</small>
      </div>
    </div>
    <p>示例只选取几个关键节点。实际运行时，节点分组展示各自的职责，时间线按执行先后排列。重复出现的 Context 或 Observe 可能代表补查，请分别查看对应的执行记录。</p>

    <h3 id="debug-step">单步运行与断点</h3>
    <ol>
      <li>选择“在线调试 → 可视化单步调试”。准备好已挂载知识库和记忆库的测试智能体，确认知识库里有目标章节，测试实体的记忆里有对应的书名。</li>
      <li>选择智能体，填写稳定的实体 ID 和本次问题。记忆库若使用自定义实体字段，可展开填写 <code>{"customerId":"reader-01"}</code>，字段名要与挂载配置一致。</li>
      <li>点击“开始调试”，检查状态是否停在首节点前。勾选 Context 与 Observe 的“断点”，点击“继续运行”。如果走了检索分支，会先停在 Context 执行前，此时可核对 DPL 的计划。</li>
      <li>点“执行下一步”完成当前节点。依次展开“节点输入”“节点输出”“共享状态变化”，对照“长期记忆读取”和“知识召回与重排序”。再运行 Observe，核对是否继续生成、补查或澄清。</li>
    </ol>
    <p>“继续运行”从当前位置向前执行，到下一个命中的断点或结束时停下。点“暂停”后会先完成当前节点。被路由跳过的节点不会命中断点。</p>
    <button v-if="allowDebug" class="primary" type="button" @click="$emit('start')">进入在线调试 →</button>

    <h3 id="debug-restore">恢复与清理检查点</h3>
    <p>断点决定在哪里停，检查点保存已经执行到哪里。暂停后记下最后一步和下一节点，在同一浏览器标签页刷新在线调试页。恢复后核对执行记录和下一节点，再点“执行下一步”。前面的步骤应保留，已完成的节点无需从头重跑。<RouterLink :to="{ path: '/docs', hash: '#review-recovery' }">查看断点恢复实测结果</RouterLink></p>
    <p>遇到检查点冲突时，先点“刷新检查点”同步服务端进度。浏览器按账号和工作区保存运行编号与断点。“忽略本地指针”只移除当前标签页的运行引用。“停止并清理”和“清理未恢复记录”会删除对应调试检查点，确认无需恢复后再操作。</p>

    <h3 id="debug-session">普通对话与检查点</h3>
    <p>选择“普通对话与检查点”，在同一会话中发出问题和追问。点击执行路径中的节点，在“运行结果”核对轮次和证据，展开“检查点历史”查看下一节点及状态。新建会话会重置短期上下文，同一实体在授权范围内仍可读取已生效的长期记忆。</p>
    <p>测试工具时，请核对动作、参数和截止时间。刷新后如有待办，可在“恢复未完成的工具确认”中选择原会话，核实结果后再确认或取消。执行结果不明时先核对下游记录，避免重复操作。</p>

    <h3 id="debug-diagnose">检索与回答排查</h3>
    <dl>
      <dt>没走检索分支</dt><dd>看 DPL 的资源计划和 Skill 的策略。检查知识库挂载、访问范围以及技能是否关闭检索。</dd>
      <dt>查不到用户记忆</dt><dd>核对实体 ID、挂载库、规则、有效期和记忆状态。单步调试不会生成长期记忆，验证写入请用普通对话和专用测试实体。</dd>
      <dt>有候选却没引用</dt><dd>逐项对照 Context 的召回与重排序结果、Observe 的证据判断和 Build 的输入预算。最后核对 NLG 草稿、按需执行的 Verify 和 Commit 最终回复。</dd>
    </dl>
    <section id="debug-build"><GraphBasics /></section>
  </article>
</template>

<style scoped>
.debug-guide a { color: #2056cc; text-underline-offset: 3px; }
.debug-guide { color: #425975; font-size: 15px; line-height: 1.85; overflow-wrap: anywhere; }
.debug-guide h2, .debug-guide h3, .debug-guide strong { color: #152d50; font-weight: 600; }
.debug-guide h2 { font-size: 23px; margin: 0 0 8px; }
.debug-guide h3, #debug-build { font-size: 19px; margin: 26px 0 12px; padding-top: 16px; border-top: 1px solid #e7eef7; }
.debug-guide p { margin: 8px 0; font-size: inherit; color: inherit; line-height: inherit; }
.modes { display: grid; grid-template-columns: 1fr 1fr; gap: 20px; margin: 20px 0 8px; }
.modes > div { padding-left: 14px; border-left: 3px solid #8bb4ff; }
.debug-guide .tip, .example small { color: #536e91; font-size: 13px; }
.example { border-radius: 10px; background: #f3f8ff; padding: 18px 22px; }
.example blockquote { margin: 6px 0 12px; font-size: 18px; font-weight: 600; color: #143e7e; }
.points { display: flex; gap: 7px; flex-wrap: wrap; margin-bottom: 16px; }
.points button { color: #355276; font-size: 14px; padding: 5px 14px; background: white; border: 1px solid #dbe5f6; border-radius: 6px; }
.points button:hover, .points button[aria-pressed=true] { color: #1355d2; border-color: #71a0fc; background: #e4efff; }
.debug-guide ol { padding-left: 22px; }
.debug-guide li { margin-bottom: 10px; }
.debug-guide li::marker, .debug-guide code { color: #2358c5; }
.debug-guide dt { color: #213d65; font-weight: 600; }
.debug-guide dd { margin: 3px 0 13px; }
#debug-build :deep(.graph-basics), #debug-build :deep(.graph-basics p) { font-size: 14px; line-height: 1.8; }
@media(max-width: 760px) {
  .modes { grid-template-columns: 1fr; gap: 10px; }
  .debug-guide { font-size: 14px; }
  .example { padding: 14px; }
  .points { display: grid; grid-template-columns: repeat(3, minmax(0,1fr)); }
  .points button { padding: 6px 0; }
  .debug-guide :deep(.graph-basics .parts) { grid-template-columns: minmax(0, 1fr); }
}
</style>
