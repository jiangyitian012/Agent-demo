<script setup>
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'

/**
 * 系统全貌和四个原版路径示例。只用静态场景，不读取会话，也不触发模型和工具调用。
 * 每个条目保存节点标识、中文职责和可选说明。澄清是独立分支，不能再进入生成。
 */
const common = [['nlu', '理解与规划'], ['dst', '更新会话'], ['dpl', '策略与权限'], ['skill', '核验技能']]
const normal = [['build', '组装上下文'], ['nlg', '生成回答'], ['commit', '提交本轮']]
const review = [normal[0], normal[1], ['verify', '校对回答'], normal[2]]
const lookup = [['context', '按需检索', '知识库与长期记忆'], ['observe', '评估证据', '最多补查一次']]
const action = [['tool', '按需准备动作', '核对参数'], ['await', '暂停待确认', '保存检查点'], ['execute', '恢复执行', '重新核权后调用']]
const states = {
  overview: {tools: '挂载范围与逐凭据授权', rows: [common, lookup, action, [normal[0], normal[1], ['verify', '按需校对'], normal[2]]],
    note: '可跳过检索与工具 · 缺少必要资料时，clarify 澄清 → commit 提交'},
  direct: {knowledge: '本轮跳过检索', q: '“把这句话改得更简洁。”', rows: [common, normal], note: '无检索、无工具、未触发校对'},
  dependent: {q: '“上次我提到的那本书，第三章讲了什么？”', rows: [common,
    [['context', '先读记忆，再查知识', '确认书名后仅查该书第三章'], ['observe', '检查章节证据', '已命中']], review],
    note: '书名唯一 · 已取得授权版本 · 本例启用校对'},
  combined: {tools: '本例已核权并执行', q: '“查茶园海拔，结合我的茶饮偏好，用目录工具核对编号。”', rows: [common,
    [['context', '并行检索知识与记忆', '已发布的 700 米资料和本人偏好'], ['observe', '必需资料齐全', '进入工具分支']],
    [action[0], ['await', '本人确认', '重新校验授权'], ['execute', '查询 MCP 目录', '返回编号 419']], normal],
    note: '联合测试示例 · 草稿及其他凭据下的同名用户记忆已排除'},
  ambiguous: {knowledge: '仅查记忆，书名不唯一', q: '“上次我提到的那本书，第三章讲了什么？”', rows: [common,
    [['context', '读取实体记忆', '存在多个候选书名'], ['observe', '无法唯一定位', '停止查找章节']],
    [['clarify', '请用户补充书名'], ['commit', '提交澄清消息']]],
    note: '跳过外部工具与 NLG · 不创建长期记忆写入任务'}
}

const core = ['nlu', 'dst', 'dpl', 'nlg']
const conditional = ['context', 'observe', 'tool', 'await', 'execute', 'clarify']
const mode = ref('overview')
const current = computed(function () { return states[mode.value] })
const ingress = ref(null)
const wires = ref('')
let observer

/** 箭头连接插图的可见边缘。窄屏改为纵向，文字换行后仍按图标的实际位置计算。 */
function drawLinks() {
  const area = ingress.value.getBoundingClientRect()
  if (!area.width) return
  const arts = Array.from(ingress.value.querySelectorAll('.chip-art'), function (el) {
    return el.getBoundingClientRect()
  })
  let d = ''
  for (let i = 1; i < arts.length; i++) {
    const a = arts[i - 1]
    const b = arts[i]
    if (Math.abs(a.x - b.x) > 4) {
      d += `M${a.right - area.left + 3} ${a.top - area.top + a.height / 2}H${b.left - area.left - 3}m-5 -4l5 4l-5 4`
    } else {
      d += `M${a.left - area.left + a.width / 2} ${a.bottom - area.top}V${b.top - area.top - 2}m-4 -4l4 4l4 -4`
    }
  }
  wires.value = d
}

onMounted(function () {
  observer = new ResizeObserver(drawLinks)
  observer.observe(ingress.value)
  drawLinks()
})
onBeforeUnmount(function () { observer.disconnect() })
</script>

<template>
  <div id="aic4j-arch-31">
    <svg aria-hidden="true" class="shape-defs" xmlns="http://www.w3.org/2000/svg">
      <defs>
        <g id="a31-plate">
          <path class="a31-edge" d="M0 48H78L80 51H2Z M78 0L80 3V51L78 48Z"/>
          <rect width="78" height="48" rx="1"/>
        </g>
        <g id="a31-input">
          <g transform="matrix(1 .25 -.55 .68 34 3)">
            <use href="#a31-plate"/>
            <path d="M0 9H78M18 9V48" class="a31-detail"/>
            <circle class="a31-hub" cx="6" cy="4.5" r="1.3"/><circle class="a31-hub" cx="11" cy="4.5" r="1.3"/>
            <path class="a31-mark" d="M4 15H14V19H4Z"/>
            <path class="a31-detail" d="M5 25H13M5 30H13M5 35H13M24 15H53M24 21H68M24 26H58"/>
            <rect class="a31-mark" x="24" y="33" width="47" height="9" rx="2"/>
            <path class="a31-trace" d="M29 37.5H44M63 35L66 37.5L63 40"/>
          </g>
        </g>
        <g id="a31-auth">
          <g transform="matrix(1 .25 -.55 .68 34 6)">
            <use href="#a31-plate"/>
            <circle cx="17" cy="17" r="6" class="a31-mark"/>
            <path class="a31-mark" d="M7 36Q7 24 17 24T27 36Z"/>
            <path class="a31-detail" d="M34 12H67M34 19H56M34 26H66M34 33H49"/>
          </g>
          <path class="a31-mark" d="M75 25L89 31V41Q88 50 75 57Q62 50 61 41V31Z"/>
          <path class="a31-trace" d="M68 40L73 45L82 35"/>
        </g>
        <g id="a31-session">
          <g transform="matrix(1 .25 -.55 .68 34 13)"><use href="#a31-plate"/></g>
          <g transform="matrix(1 .25 -.55 .68 34 7)"><use href="#a31-plate"/></g>
          <g transform="matrix(1 .25 -.55 .68 34 1)">
            <use href="#a31-plate"/>
            <path class="a31-detail" d="M9 11H69M9 24H69M9 37H69"/>
            <path class="a31-trace" d="M9 11H28M9 24H53M9 37H20"/>
            <circle class="a31-mark" cx="28" cy="11" r="4"/><circle class="a31-mark" cx="53" cy="24" r="4"/><circle class="a31-mark" cx="20" cy="37" r="4"/>
          </g>
        </g>
        <g id="a31-engine">
          <g transform="matrix(1 .25 -.55 .68 34 4)">
            <use href="#a31-plate"/>
            <path class="a31-detail" d="M14 13H30V25H43M14 35H30V25M44 25H64M44 11H64M44 37H64"/>
            <path class="a31-trace" d="M14 13L40 25L64 11M40 25L64 37M14 35L40 25"/>
            <circle cx="14" cy="13" r="5" class="a31-mark"/><circle cx="14" cy="35" r="5" class="a31-mark"/>
            <circle cx="40" cy="25" r="6" class="a31-hub"/><circle cx="64" cy="11" r="4" class="a31-mark"/><circle cx="64" cy="37" r="4" class="a31-mark"/>
          </g>
        </g>
        <g id="a31-evidence">
          <g transform="matrix(.72 .18 -.45 .66 27 5)">
            <rect class="a31-edge" x="4" y="5" width="54" height="67"/><rect width="54" height="67"/>
            <path class="a31-trace" d="M8 13H33M8 35H42"/>
            <path class="a31-detail" d="M8 21H46M8 28H46M8 42H46M8 49H33M8 56H41"/>
          </g>
          <g transform="translate(81 23)">
            <path class="a31-edge" d="M-22 0V28A22 8 0 0 0 22 28V0Z"/>
            <path class="a31-detail" d="M-22 10A22 8 0 0 0 22 10M-22 19A22 8 0 0 0 22 19"/>
            <ellipse class="a31-mark" rx="22" ry="8"/>
            <path class="a31-trace" d="M-13 13H-10M-13 22H-10M-13 31H-10"/>
          </g>
        </g>
        <g id="a31-tools">
          <g transform="matrix(1 .25 -.55 .68 34 4)">
            <use href="#a31-plate"/>
            <path class="a31-trace" d="M7 24H28M43 24H60M43 18H51V9H60M43 30H51V39H60"/>
            <rect x="27" y="12" width="16" height="24" rx="3" class="a31-mark"/>
            <path class="a31-trace" d="M31 24L34 27L39 20"/>
            <rect class="a31-mark" x="60" y="5" width="11" height="8" rx="1"/><rect class="a31-mark" x="60" y="20" width="11" height="8" rx="1"/><rect class="a31-mark" x="60" y="35" width="11" height="8" rx="1"/>
          </g>
        </g>
      </defs>
    </svg>
    <div class="graph-head">
      <h2>AI 中台架构</h2>
      <label class="form-label">
        <select id="a31-mode" v-model="mode" aria-label="查看系统或对话路径">
          <option value="overview">系统全貌</option>
          <option value="direct">直接回答</option>
          <option value="dependent">先读记忆，再查知识</option>
          <option value="combined">技能、知识、记忆与 MCP</option>
          <option value="ambiguous">资料不明确，向用户澄清</option>
        </select>
      </label>
    </div>
    <div ref="ingress" class="art-row ingress">
      <div class="anchor">
        <svg class="chip-art" viewBox="0 0 120 68" aria-hidden="true"><use href="#a31-input"/></svg>
        <div><strong>对话入口</strong><small>Vue 3 控制台 · 第三方 API</small></div>
      </div>
      <div class="anchor">
        <svg class="chip-art" viewBox="0 0 120 68" aria-hidden="true"><use href="#a31-auth"/></svg>
        <div><strong>Spring Boot 服务端</strong><small>身份、租户、权限与限流</small></div>
      </div>
      <div class="anchor">
        <svg class="chip-art" viewBox="0 0 120 68" aria-hidden="true"><use href="#a31-session"/></svg>
        <div><strong>智能体与会话</strong><small>加载配置 · 恢复检查点</small></div>
      </div>
      <svg class="wires" aria-hidden="true"><path :d="wires" /></svg>
    </div>
    <svg class="connect" aria-hidden="true">
      <svg x="83.333%" class="across-on-desk" overflow="visible"><path d="M0 5V21M-4 17L0 21L4 17"/></svg>
      <path d="M46 4V21M42 17L46 21L50 17" class="down-on-phone"/>
    </svg>
    <div class="graph">
      <div class="band"><h3>LangGraph4j · 14 个节点</h3><span>普通对话、百炼兼容与逐节点调试</span></div>
      <div id="a31-sequence" aria-live="polite" aria-atomic="true">
        <div v-if="current.q" class="sample">{{ current.q }}</div>
        <div v-for="row in current.rows" :key="row[0][0]" class="level">
          <template v-for="([id, title, hint], index) in row" :key="id">
            <svg v-if="index" class="join" viewBox="0 0 25 18" aria-hidden="true">
              <path d="M2 9H22M17 4L22 9L17 14" />
            </svg>
            <div class="flow-text" :class="{core: core.includes(id), conditional: conditional.includes(id)}">
              <span class="node-id">{{ id }}</span>
              <b>{{ title }}</b>
              <small v-if="hint">{{ hint }}</small>
            </div>
          </template>
        </div>
        <div class="bypass">{{ current.note }}</div>
      </div>
    </div>
    <svg aria-hidden="true" class="connect service-links">
      <g class="across-on-desk"><line x1="16.67%" x2="16.67%" y2="98%"/><line v-if="mode !== 'direct'" x1="50%" x2="50%" y2="98%"/><line v-if="mode === 'combined' || mode === 'overview'" x1="83.33%" x2="83.33%" y2="98%"/></g>
      <path d="M46 0V24" class="down-on-phone"/>
    </svg>
    <div class="art-row services">
      <div class="anchor">
        <svg class="chip-art" viewBox="0 0 120 68" aria-hidden="true"><use href="#a31-engine"/></svg>
        <div><strong>对话模型</strong><small>直连或 Spring AI</small><small>DeepSeek、百炼、GLM 等</small></div>
      </div>
      <div class="anchor">
        <svg class="chip-art" viewBox="0 0 120 68" aria-hidden="true"><use href="#a31-evidence"/></svg>
        <div><strong>知识与长期记忆</strong><small>{{ current.knowledge || '已发布文档 · 当前实体' }}</small><small>向量召回、文本检索与重排</small></div>
      </div>
      <div class="anchor">
        <svg class="chip-art" viewBox="0 0 120 68" aria-hidden="true"><use href="#a31-tools"/></svg>
        <div><strong>工具服务</strong><small>MCP、HTTP、内置工具</small><small>{{ current.tools || '本轮跳过工具' }}</small></div>
      </div>
    </div>
    <div class="stores" role="group" aria-label="数据和状态存储">
      <div class="detail"><b>MySQL</b><small>配置、版本、记忆与执行记录</small></div>
      <div class="detail"><b>Redis</b><small>RedisSaver 检查点、锁、限流</small></div>
      <div class="detail"><b>Milvus</b><small>知识库向量索引</small></div>
    </div>
  </div>
</template>

<style>
/* 保持原图的 736px 画幅、配色和排版。所有规则限定在图内，控制台与离线文档共用。 */
#aic4j-arch-31 {
  color-scheme: light dark;
  --background: light-dark(#fff, #181818);
  --foreground: light-dark(#1a1c1f, #fff);
  --viz-series-1: light-dark(#339cff, #83c3ff);
  --viz-series-2: light-dark(#f3883b, #f59a56);
  background: var(--background);
  max-width: 736px;
  margin: 0 auto 26px;
  font: 16px/1.5 -apple-system-body, ui-sans-serif, -apple-system, system-ui, "Segoe UI", Helvetica, "Apple Color Emoji", Arial, sans-serif, "Segoe UI Emoji", "Segoe UI Symbol";
}
#aic4j-arch-31 h2, #aic4j-arch-31 h3 { margin: 0; color: inherit; font-family: inherit; font-size: 20px; font-weight: 600; line-height: 28px; }
#aic4j-arch-31 h3 { font-size: 18px; }
#aic4j-arch-31 .form-label { margin: 0 0 6px; min-width: 0; }
#aic4j-arch-31 select {
  --arrow: light-dark(rgb(0 0 0 / .6), rgb(255 255 255 / .75));
  --line: transparent calc(50% - .6px), var(--arrow) calc(50% - .6px) calc(50% + .6px), transparent calc(50% + .6px);
  appearance: none; display: block; width: 100%; min-width: min(208px, 100%); height: 36px;
  padding: 0 32px 0 12px; border-radius: 9999px; border: 1px solid color-mix(in srgb, var(--fg) 8%, transparent);
  font: inherit; font-size: 14px; line-height: 18px; color: var(--fg); cursor: pointer;
  background: linear-gradient(45deg, var(--line)) calc(100% - 20px) 50% / 5.12px 5.12px no-repeat,
    linear-gradient(135deg, var(--line)) calc(100% - 14.88px) 50% / 5.12px 5.12px no-repeat light-dark(#fff, #333);
}
#aic4j-arch-31 select:focus-visible { outline: 2px solid var(--flow); outline-offset: 1px; }
@media (pointer: coarse) {
  #aic4j-arch-31 select { height: 44px; font-size: 16px; }
}
#aic4j-arch-31 {
  --fg:var(--foreground);--paper:var(--background);
  --ink:color-mix(in srgb,var(--foreground) 48%,var(--background));
  --rule:color-mix(in srgb,var(--foreground) 20%,var(--background));
  --sub:color-mix(in srgb,var(--foreground) 74%,var(--background));
  --face:color-mix(in srgb,var(--foreground) 7%,var(--background));
  --flow:var(--viz-series-1);--res:var(--viz-series-2);
  --accentline:color-mix(in srgb,var(--flow) 73%,var(--foreground));
  --altline:color-mix(in srgb,var(--res) 72%,var(--foreground));
  container-type:inline-size;color:var(--fg);line-height:1.5;isolation:isolate;
}
#aic4j-arch-31 .graph-head {display:flex;align-items:center;flex-wrap:wrap;gap:10px 20px;padding-right:84px;margin-bottom:10px}
#aic4j-arch-31 .shape-defs {position:absolute;width:0;height:0;overflow:hidden}
#aic4j-arch-31 .art-row {display:grid;grid-template-columns:repeat(3,minmax(0,1fr));position:relative}
#aic4j-arch-31 .anchor {display:flex;align-items:center;flex-direction:column;gap:4px;text-align:center;min-width:0}
#aic4j-arch-31 .anchor strong,#aic4j-arch-31 .flow-text b,#aic4j-arch-31 .stores b {font-weight:500;display:block}
#aic4j-arch-31 .anchor small,#aic4j-arch-31 .flow-text small,#aic4j-arch-31 .stores small {color:var(--sub);font-size:12px;display:block;line-height:1.5}
#aic4j-arch-31 .chip-art {width:116px;height:66px;flex:none;fill:var(--paper);stroke:var(--ink);stroke-width:1.1;stroke-linecap:round;stroke-linejoin:round;--spot:var(--flow);--em:var(--accentline)}
#aic4j-arch-31 .services .chip-art {--spot:var(--res);--em:var(--altline);width:110px;height:63px}
.a31-edge {fill:var(--face)}
.a31-mark {stroke:var(--em);fill:color-mix(in srgb,var(--spot) 15%,var(--paper))}
.a31-trace {fill:none;stroke:var(--em);stroke-width:2}
.a31-detail {fill:none;stroke:var(--rule);stroke-width:1.2}
.a31-hub {fill:var(--em);stroke:var(--em)}
#aic4j-arch-31 .wires {display:block;position:absolute;inset:0;width:100%;height:100%;overflow:visible;pointer-events:none;fill:none;stroke:var(--accentline);stroke-width:1.4;stroke-linecap:round;stroke-linejoin:round}
#aic4j-arch-31 .graph {border:1px solid color-mix(in srgb,var(--flow) 39%,var(--paper));border-radius:13px;background:color-mix(in srgb,var(--flow) 4%,var(--paper));overflow:hidden}
#aic4j-arch-31 .band {display:flex;justify-content:space-between;align-items:center;gap:3px 12px;flex-wrap:wrap;padding:9px 15px;background:color-mix(in srgb,var(--flow) 10%,var(--paper))}
#aic4j-arch-31 .band h3 {color:color-mix(in srgb,var(--flow) 55%,var(--fg))}
#aic4j-arch-31 .band span {color:var(--sub);font-size:12px}
#aic4j-arch-31 .level {margin:0 14px;position:relative;padding:9px 0;display:flex;align-items:stretch}
#aic4j-arch-31 .level + .level {border-top:1px solid color-mix(in srgb,var(--flow) 20%,var(--paper))}
#aic4j-arch-31 .flow-text {display:flex;flex-direction:column;justify-content:center;min-width:0;flex:1;text-align:center;gap:2px}
#aic4j-arch-31 .flow-text b {font-size:14px;line-height:1.45}
#aic4j-arch-31 .flow-text .node-id {font:500 13px/1.4 ui-monospace,Consolas,monospace;color:color-mix(in srgb,var(--flow) 50%,var(--fg))}
#aic4j-arch-31 .flow-text.core .node-id {text-transform:uppercase;font-weight:600}
#aic4j-arch-31 .conditional {color:var(--altline)}
#aic4j-arch-31 .flow-text.conditional .node-id {color:color-mix(in srgb,var(--res) 55%,var(--fg))}
#aic4j-arch-31 .flow-text.conditional b {color:var(--fg)}
#aic4j-arch-31 .join {width:25px;height:18px;align-self:center;stroke:var(--accentline);stroke-width:1.45;fill:none;stroke-linejoin:round;stroke-linecap:round}
#aic4j-arch-31 .bypass {font-size:12px;line-height:1.6;padding:7px 13px;border-top:1px dashed color-mix(in srgb,var(--flow) 26%,var(--paper));text-align:center;color:var(--sub)}
#aic4j-arch-31 .connect {display:block;width:100%;height:26px;stroke:var(--accentline);stroke-width:1.35;fill:none;stroke-linejoin:round;stroke-linecap:round}
#aic4j-arch-31 .service-links {stroke:var(--altline);height:25px;stroke-dasharray:3 3}
#aic4j-arch-31 .services {margin-bottom:14px}
#aic4j-arch-31 .stores {display:grid;grid-template-columns:repeat(3,minmax(0,1fr));padding:12px 0 3px;border-top:1px solid var(--rule);text-align:center}
#aic4j-arch-31 .stores .detail {border-left:1px solid var(--rule);padding:0 4px}
#aic4j-arch-31 .stores .detail:first-child {border-left:0}
#aic4j-arch-31 .sample {padding:10px 14px 0;text-align:center;font-weight:500}
#aic4j-arch-31 .sample:empty {display:none}
#aic4j-arch-31 .down-on-phone {display:none}
@container (max-width:570px) {
  #aic4j-arch-31 .graph-head {padding-right:0;display:grid;grid-template-columns:minmax(0,1fr);gap:8px;margin-bottom:15px}
  #aic4j-arch-31 .art-row {grid-template-columns:minmax(0,1fr);gap:15px}
  #aic4j-arch-31 .anchor {flex-direction:row;text-align:left;gap:8px}
  #aic4j-arch-31 .anchor .chip-art {width:93px;height:48px}
  #aic4j-arch-31 .anchor small {display:inline}
  #aic4j-arch-31 .anchor small + small:before {content:' · '}
  #aic4j-arch-31 .level {flex-direction:column;gap:2px;margin:0 10px;padding:7px 0}
  #aic4j-arch-31 .flow-text {display:grid;grid-template-columns:minmax(74px,29%) minmax(0,1fr);align-items:center;column-gap:10px;text-align:left}
  #aic4j-arch-31 .flow-text .node-id {grid-column:1;grid-row:1 / span 2;align-self:center;text-align:center;font-size:12px}
  #aic4j-arch-31 .flow-text b,#aic4j-arch-31 .flow-text small {grid-column:2}
  #aic4j-arch-31 .join {transform:rotate(90deg);width:23px;height:13px;align-self:flex-start;margin-left:calc(max(37px,14.5%) - 11.5px)}
  #aic4j-arch-31 .down-on-phone {display:inline}
  #aic4j-arch-31 .across-on-desk {display:none}
  #aic4j-arch-31 .band {padding:9px 12px}
  #aic4j-arch-31 .bypass,#aic4j-arch-31 .sample {text-align:left}
  #aic4j-arch-31 .stores {grid-template-columns:1fr;gap:8px;text-align:left}
  #aic4j-arch-31 .stores .detail {display:grid;grid-template-columns:93px 1fr;gap:8px;border:0;padding:0}
  #aic4j-arch-31 .stores b {text-align:center}
  #aic4j-arch-31 .services {gap:7px}
}
</style>
