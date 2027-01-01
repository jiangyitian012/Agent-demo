<script>
import PathComparison, { pathCounts } from './graph/PathComparison.vue'
import ReleaseChecks from './ReleaseChecks.vue'
import ReleasePerformance from './ReleasePerformance.vue'
import sample from '../data/release-checks.json'

/** 本地演示数据。切换场景只解释权限判断，不读取租户资源，不发出模型或工具请求。 */
const cases = [
  {
    title: '只查知识',
    question: '“文档第三章提到的超时策略是什么？”',
    steps: [
      ['理解问题', 'NLU 提取文档与章节，DST 只更新一次会话。'],
      ['选择资源', 'DPL 限定知识库、版本和第三方标签范围。'],
      ['取回证据', '先召回候选片段，再重排序，按条目去重并补齐上下文。'],
      ['生成与校对', 'NLG 根据证据回答。缺少可信内容时提示补充资料。']
    ],
    result: '本轮没有外部动作。挂载工具不会让每条消息都触发工具。'
  },
  {
    title: '授权后查询',
    question: '“查一下目前东京的时间。”',
    steps: [
      ['过滤目录', '已启用时间工具，智能体已挂载，调用方拥有使用权限。'],
      ['生成候选', '模型建议 current_time，平台校验时区参数 Asia/Tokyo。'],
      ['等待本人确认', '将动作写入待办和检查点，返回 NEEDS_CONFIRMATION。此时没有执行。'],
      ['复核后执行', '校验原身份、会话、令牌和配置，领取动作，读取时间并交给模型回答。']
    ],
    result: '在“使用文档 → 图流程调试 → 在线调试”中按以上步骤运行。时间由本机时钟提供，模型仍需支持函数调用。'
  },
  {
    title: '确认前撤权',
    question: '“上次请求停在待确认，管理员刚刚收回了工具授权。”',
    steps: [
      ['查询待办', '只使用原始用户、智能体、会话和凭据范围查询。'],
      ['重新鉴权', '核对授权版本、工具定义、凭据及智能体挂载。'],
      ['停止恢复', '权限或定义发生变化，旧请求不能带着历史权限继续执行。'],
      ['重新发起', '核实实际授权，必要时新建会话和请求，由本人重新确认。']
    ],
    result: '旧检查点仅保留进度。恢复时始终按当前权限裁决，不能用于绕过撤权。'
  }
]

export default {
  name: 'IntegrationGuide',
  components: { PathComparison, ReleaseChecks, ReleasePerformance },
  props: { showComparison: { type: Boolean, default: true } },
  data() { return { cases, pathCounts, index: 1, testedAt: sample.date } },
  computed: {
    selected() { return this.cases[this.index] }
  }
}
</script>

<template>
  <article class="integration">
    <slot />
    <h2 id="model-flow">模型、工具与图流程</h2>
    <p>模型负责理解与生成，工具负责查询或执行。LangGraph4j 在两者之间管理对话状态、资源权限、用户确认和断点恢复。更换模型调用方式时，知识库、长期记忆、技能和工具仍使用同一套授权规则。</p>
    <figure aria-label="两种模型调用方式共用一张对话图">
      <div class="layer"><b>控制台调试 · 第三方服务 · 用户令牌</b><small>认证 → 确定租户和智能体 → 校验实体与会话 → RedisSaver 恢复</small></div>
      <div class="arrow" aria-hidden="true">↓</div>
      <div class="layer graph"><b>LangGraph4j 对话图</b><small>NLU 理解与候选计划 → DST 更新状态 → DPL 裁决 → 按依赖执行 → NLG 与校对</small></div>
      <div class="arrow" aria-hidden="true">↙　↓　↘</div>
      <div class="branches">
        <section><b>选择模型引擎</b><small>同一配置只使用一种</small>
          <div>直连适配器<br><span>厂商兼容接口或能力网关</span></div>
          <div>Spring AI<br><span>ChatModel 与函数定义</span></div>
        </section>
        <section><b>准备授权上下文</b><small>按需要检索，证据不足时澄清</small>
          <div>知识库<br><span>分片、向量、文本与重排序</span></div>
          <div>长期记忆与技能<br><span>实体、访问范围与发布版本</span></div>
        </section>
        <section><b>执行受控动作</b><small>模型只提交候选操作</small>
          <div>核对操作<br><span>挂载、授权、参数、本人确认</span></div>
          <div>调用工具<br><span>执行记录、结果回传与核对</span></div>
        </section>
      </div>
      <figcaption>图中三列是可选能力。模型可在理解、工具规划和生成阶段分别调用，检索次序由问题依赖决定。</figcaption>
    </figure>

    <PathComparison v-if="showComparison" compare-integrations />
    <section aria-labelledby="prod-rollout">
      <h2 id="prod-rollout">生产部署与恢复</h2>
      <div class="rollout">
        <section><b>① 先升级副本</b><small>备份并确认可回退</small>
          <div><code>--migrate</code><br><span>使用升级账号单独运行。建表、校验租户索引并补齐权限后退出，不启动对话和调度。</span></div>
        </section>
        <section><b>② 再启动服务</b><small>启用 prod 配置</small>
          <div><code>--spring.profiles.active=prod</code><br><span>启动只检查结构和初始化状态。检查失败时停止启动，业务账号不需要改表权限。</span></div>
        </section>
        <section><b>③ 验证恢复</b><small>限流、重试与待办</small>
          <div>重复请求沿用原请求号<br><span>刷新待办，重新核对身份、版本和授权。若工具返回结果不明，先向下游核实再决定后续操作。</span></div>
        </section>
      </div>
      <p>两个命令分别执行。升级成功后，正常请求与后台任务仍会写业务数据。正式切换前，先在独立副本上演练重启和恢复，并校验数据库、主密钥、Redis 持久化及网络范围。</p>
    </section>
    <section class="checks" aria-labelledby="review-summary">
      <h2 id="review-summary">回归测试结果</h2>
      <p>{{ testedAt }} · <code>prod / 6cc4385</code> · 隔离环境验收。“{{ showComparison ? '接入与运行流程的变化' : '接入优化' }}”中的 {{ pathCounts.integrations }} 个场景均附验证结果。以下数据来自测试记录，打开本页不会调用模型或查询租户数据。</p>
      <ReleaseChecks />
      <dl>
        <dt>服务端</dt>
        <dd>Java 测试共 <b>263 / 263 通过</b>。主回归通过 259 项，另有 4 项依赖专用环境，分别补跑并通过。接口回归覆盖 15 组场景，包括跨租户、凭据隔离、令牌失效、配置错误与索引重试。</dd>
        <dt>前端</dt>
        <dd>构建、6 项导航测试和浏览器回归通过。覆盖图调试、在线与离线文档、知识检索与问答、工作空间、模型与工具、智能体、技能、记忆、权限和窄屏操作。</dd>
        <dt>真实服务</dt>
        <dd>DeepSeek 与百炼均经直连、Spring AI 完成对话。百炼验证 JSON 与 SSE 多轮回复、1024 维向量和重排序。DeepSeek 验证 OCR、语音识别及合成，语音输入用合成样本。</dd>
        <dt>本地协议</dt>
        <dd>用回环服务核对 24 个兼容对话入口的两套引擎、专用网关、MCP 三种传输与 HTTP 工具。向量检索用本机 Milvus 协议模拟服务。其他厂商账户、生产向量集群和物理音频设备仍需单独验证。</dd>
        <dt>联合调用</dt>
        <dd>第三方指定技能，查询已发布的茶园资料和本人偏好，再确认 MCP 目录查询。另一接入方不能代为批准。草稿和其他接入方的同名用户记忆均未进入模型上下文。</dd>
        <dt>行列权限</dt>
        <dd>一组样例全表合计 465，只开放前三行的金额列后合计为 6，明细被拒绝。另一组双租户测试把授权从第 2–11 行改为第 12–16 行，合计从 45 变为 60。撤销统计权限后查询被拒绝。</dd>
        <dt>数据库与索引</dt>
        <dd>此前的旧库副本连续迁移两次，仍为 76 张表、610 个字段，中文注释齐全。生产配置通过只读启动检查。部署时另行核对目标库结构与索引。</dd>
      </dl>
      <aside class="smoke-note"><b>2027-01-01 · 知识检索补测</b>
        <p>目录接口新建的文档默认是草稿。旧脚本直接提问时只读到了记忆。修复后先核对文档归属和唯一草稿，发布该版本并确认状态为 <code>PUBLISHED</code>，再用原问题提问，命中 1 条知识和 1 条本人记忆。解除挂载后，新会话未带入旧证据。</p>
      </aside>
    </section>
    <ReleasePerformance />
    <h2 id="model-paths">对照三种执行路径</h2>
    <div class="examples">
      <div class="choices" role="group" aria-label="选择调用示例">
        <button v-for="(item, i) in cases" :key="item.title" type="button" :aria-pressed="index === i" @click="index = i">{{ item.title }}</button>
      </div>
      <div aria-live="polite">
        <h3>{{ selected.question }}</h3>
        <ol class="steps">
          <li v-for="(step, i) in selected.steps" :key="step[0]"><b>{{ i + 1 }} · {{ step[0] }}</b><small>{{ step[1] }}</small></li>
        </ol>
        <p>{{ selected.result }}</p>
      </div>
    </div>

    <h2 id="model-engine">一、选择模型与引擎</h2>
    <ol>
      <li>进入“模型配置”并添加模型。服务商选项来自后端目录，模型 ID 填厂商控制台中的标识或部署名。基础地址应包含版本路径。Ollama 的回环地址指向运行后端的机器。</li>
      <li>需要凭据但暂时缺少 Key 时可以先保存。状态为“待补密钥”的模型不能发起调用。“已配置”表示已具备配置条件，使用“测试连接”才能验证模型、网络与额度。测试可能产生费用。</li>
      <li>选择直连或 Spring AI，同一请求不同时走两个引擎。直连可用已有厂商适配器、兼容接口或专用外部网关。Spring AI 适用于兼容 Chat Completions 的服务。切换前用相同问题验证文本、流式输出和函数调用。</li>
      <li>请求超时可设 5 至 180 秒。模型不支持原生函数调用时关闭该选项，保留文本规划与普通问答。需要访问外部工具时必须选择支持函数调用的模型并开启此选项。</li>
      <li>在“智能体开发”中选择并保存模型，到“使用文档 → 图流程调试 → 在线调试”核对本轮实际使用的引擎。第三方传入 <code>model_id</code> 时必须与该智能体绑定的模型一致。</li>
    </ol>
    <p>百炼检索使用 DashScope，兼容向量接口与重排序接口按能力分开选择。可从 1024 维、召回 20 条、重排 5 条开始评测。不同模型的向量即使同维也不能混用，更换时应创建新索引并完成重建和抽样验证，再发布切换。</p>
    <p>知识库详情的“RAG 问答调试”要单独选模型。当前账号须同时拥有知识召回和模型查看权限。提交时会校验所选配置，生成时再次比对。未命中时不发起回答生成。模型发生变化时请刷新并确认发送目标。</p>
    <p>“本实例调用”显示当前后端进程的对话模型统计。连续 5 次连接故障、超时、429 或服务端错误会暂时阻止普通调用。30 秒后仅放行一次探测。管理员可主动测试连接。配置错误应先修复，查看单实例计数时请注意实例重启和模型配置变化。</p>
    <p>外部网关使用 <code>/ai/capabilities/invoke</code>，按能力提交对话或向量请求。网关聚合响应按完整内容输出，不能据此判断逐字速度。DeepSeek OCR、ASR 和 TTS 仍单独配置。服务商提供的功能、地区、上下文长度和模型权限须逐个核实。</p>
    <p class="read">参考 <a href="https://docs.spring.io/spring-ai/reference/api/tools.html" target="_blank" rel="noopener noreferrer">Spring AI 工具调用</a>。平台关闭 SDK 内部工具自动执行，保留用户确认与恢复步骤。</p>

    <h2 id="model-tools">二、接入工具服务</h2>
    <div class="modes">
      <div><b>MCP · Streamable HTTP</b><p>优先选择。完成握手、发送初始化通知，再逐页读取 <code>tools/list</code>。服务可返回 JSON 或事件流。发现过程中不会调用 <code>tools/call</code>。</p></div>
      <div><b>传统 SSE 与 WebSocket</b><p>旧式 SSE 先建立事件通道，使用同源回传地址。WebSocket 是扩展方式，要求对端支持 JSON-RPC 文本消息。平台不会执行服务商提供的本机启动命令。</p></div>
      <div><b>HTTP · JSON 接口</b><p>为已有 API 登记固定的 POST 地址、工具名、说明和输入 JSON Schema。保存只验证定义。适合无需 MCP 服务的接口，复杂签名与参数转换可放在自有网关。</p></div>
      <div><b>平台内置</b><p>“当前时间”工具读取服务器时钟，可指定 IANA 时区，无需外部工具凭据。可先用它验证工具审核、挂载、确认和审计。</p></div>
    </div>
    <p>“工具模板”可按服务商、用途和参数检索 116 个示例操作。先核对所需凭据、输入字段和服务条款。选择 MCP 后以实际发现的清单为准。选择 HTTP 模板时，必须填写已开通的接口或自有网关地址，并检查入参是否与实际 POST 接口一致。</p>
    <p>预设中的百炼联网搜索、GitHub 和 Context7 需要核实服务范围与授权。地图、PDF 和协作类预设需填入已开通的服务地址。MiniMax 图片与视频预设是 HTTP 请求模板，确认提交可能产生费用。视频任务返回编号，后续状态需到服务方查询。</p>
    <p class="read">请核对 <a href="https://modelcontextprotocol.io/specification/2025-11-25/server/tools" target="_blank" rel="noopener noreferrer">MCP 工具规范</a>、<a href="https://help.aliyun.com/zh/model-studio/mcp-external-calls/" target="_blank" rel="noopener noreferrer">百炼外部调用配置</a> 和 <a href="https://platform.minimax.cn/docs/api-reference/video-generation-t2v" target="_blank" rel="noopener noreferrer">MiniMax 视频任务说明</a>。</p>

    <h2 id="model-review">三、从审核到第三方使用</h2>
    <ol>
      <li>在“MCP 与工具”添加服务，选择协议和认证方式。密钥只填在凭据框内。带凭据时应使用 HTTPS 或 WSS。平台不接受包含登录信息、查询参数或片段的工具地址。</li>
      <li>MCP 使用“连接并发现”。逐项展开“参数定义”，核对输入范围、计费、读写权限和数据去向，再勾选并保存。新工具默认关闭。发现失败时保留旧目录供核对，暂停调用。</li>
      <li>在智能体配置中选择“从目录挂载”，给工具一个稳定且唯一的 ID。选择范围受服务、工具开关及当前身份约束。若技能限制可用工具，还须符合当前发布版本的策略。</li>
      <li>使用控制台验证成功后，进入“使用文档 → 第三方接入 → 第三方工具授权”。针对每个接入凭据单独勾选挂载，保存后刷新核对。共享记忆空间不会共享工具权限。保存空列表即可撤销。</li>
      <li>第三方收到待确认状态后，向本人展示工具、目标、参数和有效期。查询、批准、取消的请求示例见“第三方接入”。同一响应有多个操作时逐项确认。下游宜按 <code>Idempotency-Key</code> 去重，执行结果不明时先对账。</li>
    </ol>
    <h3>最小权限分工</h3>
    <dl>
      <dt>服务维护人员</dt><dd>需要工具菜单、查看和编辑权限。能登记连接和审核定义，不自动获得智能体编辑或第三方授权权限。</dd>
      <dt>智能体开发人员</dt><dd>需要查看工具、挂载工具及智能体相关权限。调试外部工具还需使用权限，平台管理账号不能调试租户资源。</dd>
      <dt>接入管理员</dt><dd>需要接入凭据与工具授权权限。每个接入凭据只能选择已绑定智能体的工具。调用时还要检查租户权限上限。</dd>
    </dl>
    <h2 id="model-example">联合示例 · 为茶园资料核对目录编号</h2>
    <p>可以在独立测试租户复现上图的联合路径。示例中的查询工具由本地测试服务提供，如需手动操作，请先接入获准使用的只读目录查询服务。</p>
    <ol>
      <li>在知识库发布“茶园海拔为七百米”。再保存一份不同海拔的草稿，用来核对版本隔离。</li>
      <li>给同一智能体绑定知识库和事实记忆规则，以 <code>userId</code> 为实体。在目标接入方的用户令牌下写入“我喜欢喝茉莉花茶”。</li>
      <li>通过工具中心发现并启用目录查询工具 <code>lookup</code>，挂载到智能体。创建技能，设置知识和记忆为必需，工具只选该查询。审核发布后按指定版本挂载，设置为显式触发。</li>
      <li>给接入凭据分别授权技能和工具。用用户令牌提交问题、明确的技能版本和请求号。模型复述同一技能时只处理一次。模型不能改掉用户选择，技能节点仍会核对权限。</li>
      <li>看到 <code>NEEDS_CONFIRMATION</code> 时先检查参数。只有原身份可以同意，其他凭据下的同名用户无权批准。批准后应得到目录编号和已发布版本的公开引用。按原请求号重放时，目录服务不应再次收到查询。</li>
    </ol>
    <h2 id="model-debug">四、排障与上线检查</h2>
    <details><summary>连接失败或工具不出现</summary><p>先查协议、主机与端口、密钥及模型能力，再核对服务开关、工具选择、挂载状态和当前凭据授权。目录最多接收 128 个工具、20 页。工具响应上限为 1 MiB，超量请在对端缩小范围。</p></details>
    <details><summary>修改服务、密钥或参数后失效</summary><p>连接或认证变化需重新核对服务。工具定义变化需重新审核，过期挂载应解除后重新挂载，并重新授权。多人编辑时遇到版本冲突请刷新后复核。旧确认不能套用新参数。</p></details>
    <details><summary>生产环境怎么放行网络</summary><p>运维按实际需要设置 <code>AIC4J_MODEL_HOSTS</code>、<code>AIC4J_RETRIEVAL_HOSTS</code>、<code>AIC4J_VECTOR_HOSTS</code> 和 <code>AIC4J_TOOL_PRIVATE_HOSTS</code>，使用英文逗号分隔的精确主机与端口。只开放必要目标，禁止向不可信服务发送个人数据或内部文件。上线前应配置 TLS、入口限流、出站防火墙、密钥轮换和审计告警。</p></details>
    <details><summary>第三方收到 429 怎么办</summary><p>接入凭据和它签发的用户令牌共享每分钟 120 次的默认额度，整个租户默认每分钟 600 次。两层分别从首次通过开始计时 60 秒，按先到的上限拒绝。收到 <code>RateLimitExceeded</code> 时按响应头 <code>Retry-After</code> 的秒数等待。签发令牌也计入额度，撤销本人令牌不占额度。该限制按请求计数，不能代替模型费用预算。</p></details>
    <details><summary>超时和容量不足时如何处理</summary><p>模型、工具与向量数据库共享单个后端实例的出站并发预算，默认全局 48、每租户 12。繁忙时避免持续重试。外部写入中断时先核对待办、动作记录及下游结果，再决定是否需要新建请求。</p></details>
  </article>
</template>

<style scoped>
.integration { color: #425a76; line-height: 1.85; font-size: 14px; overflow-wrap: anywhere; }
h2, h3, b, dt, summary { color: #142e54; }
h2 { font-size: 18px; margin: 30px 0 10px; }
h2:first-child { margin-top: 0; }
h3 { font-size: 15px; margin: 16px 0 6px; }
p { margin: 6px 0 10px; }
ol { padding-left: 22px; }
li { margin: 7px 0; padding-left: 4px; }
code { color: #164dc3; background: #edf4ff; border-radius: 4px; padding: 2px 5px; }
a { color: #2056cc; text-underline-offset: 3px; }
small, figcaption, .read { display: block; font-size: 13px; color: #536e8c; }
figure, .examples { margin: 18px 0; background: #f6f9ff; border: 1px solid #dfebfc; border-radius: 10px; padding: 20px; }
figure { text-align: center; }
.layer, :is(.branches, .rollout) section, .steps li, .modes div { background: #fff; border: 1px solid #d8e5f7; border-radius: 8px; padding: 13px 16px; }
.graph { border-color: #94b7f9; background: #eaf2ff; }
.graph b { color: #164ab7; }
.arrow { color: #7896cb; line-height: 28px; font-size: 17px; }
:is(.branches, .rollout), .steps, .modes { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 12px; }
:is(.branches, .rollout) section div { overflow-wrap: anywhere; border-top: 1px solid #e5edf8; padding-top: 9px; margin-top: 9px; color: #254e9f; }
:is(.branches, .rollout) span { color: #607895; font-size: 13px; }
figcaption { margin: 16px 0 0; }
.choices { display: flex; gap: 8px; flex-wrap: wrap; }
.choices button { border: 1px solid #d9e4f7; border-radius: 6px; color: #2452a3; padding: 6px 12px; background: white; }
.choices button[aria-pressed=true] { background: #2050d5; color: white; border-color: #2050d5; }
.steps { grid-template-columns: repeat(4, minmax(0, 1fr)); padding: 0; list-style: none; margin: 10px 0; }
.steps small { margin-top: 5px; }
.examples p { margin: 0; color: #295997; }
.modes { grid-template-columns: repeat(2, minmax(0, 1fr)); margin: 10px 0 15px; }
.modes p { margin-bottom: 0; }
dl { display: grid; grid-template-columns: auto minmax(0,1fr); gap: 8px 20px; }
dt { font-weight: 600; }
dd { margin: 0; }
.checks { margin: 18px 0 28px; padding: 18px 20px; background: #f7faff; border: 1px solid #dfebfe; border-radius: 10px; }
.checks dl { margin: 14px 0 0; }
.checks dt { color: #194eae; }
.smoke-note { margin-top: 16px; border-left: 3px solid #558bff; padding-left: 14px; }
.smoke-note p { margin: 3px 0 0; }
details { padding: 12px 0; border-bottom: 1px solid #e8eff9; }
summary { cursor: pointer; }
details p { margin: 8px 0 0; }
@media(max-width:1100px) {
  .steps { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  :is(.branches, .rollout), .modes { grid-template-columns: 1fr; }
  :is(.branches, .rollout) section { padding: 12px; }
}
@media(max-width:600px) {
  dl, .steps { grid-template-columns: 1fr; gap: 4px; }
  .steps li { margin: 2px 0; }
  dt { margin-top: 8px; }
  figure, .examples, .checks { padding: 12px; }
  .choices button { padding: 6px 8px; font-size: 12px; }
}
</style>
