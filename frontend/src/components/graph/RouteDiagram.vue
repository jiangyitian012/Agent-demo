<template>
  <figure class="routes" aria-label="对话调度、补查和工具确认流程">
    <div class="row"><b>START</b> → NLU 理解与候选规划 → DST 合并状态 → DPL 核验计划 → Skill 选择授权版本</div>
    <div class="fork" aria-hidden="true">↓</div>
    <div class="branches">
      <article><strong>直接回答</strong><p>无需查库或调用工具</p><div>跳过 Context</div></article>
      <article><strong>检索证据</strong><p>Context 按依赖调度</p><div>知识 ∥ 记忆<br>或 记忆 → 目标资料</div><p>↓ Observe 检查证据</p>
        <div>缺口可补 → 回到 Context 一次<br>需用户指定 → Clarify → Commit</div>
      </article>
      <article><strong>使用工具</strong><p>按本轮计划进入 Tool</p><div>技能资料 / 工具参数校验</div>
        <p>外部动作 ↓ Await 暂停</p><div>批准 → Execute 复核与执行<br>拒绝或过期 → Execute 停止动作<br>结果不明或停止 → Clarify → Commit</div>
      </article>
    </div>
    <div class="fork" aria-hidden="true">↓</div>
    <div class="row last">
      <strong>Build 组装上下文</strong>
      <div>预算内证据充足 → NLG 生成草稿 → 按需 Verify 校对 → Commit 校验并提交 → <b>END</b></div>
      <div>裁剪后缺少必需证据 → Clarify 请求缩小范围 → Commit 提交 → <b>END</b></div>
    </div>
    <figcaption>任务可组合。既要查资料又要用工具时，先取得必要依据。澄清路径跳过回答草稿。普通图按权限创建记忆任务，单步图仅保留独立调试状态。</figcaption>
  </figure>
</template>

<style scoped>
.routes{margin:18px 0;text-align:center;line-height:1.8;font-size:13px;color:#28486f;container-type:inline-size}
.row{background:#f0f6ff;border:1px solid #d7e6ff;border-radius:8px;padding:12px}
.last{background:#f3f0ff;border-color:#dfd8ff;color:#504087}.fork{color:#4578c4;font-size:17px}
.branches{display:grid;grid-template-columns:1fr 1.35fr 1.35fr;gap:14px}
article{padding:14px;border:1px solid #dbe6f1;border-radius:8px;background:#fbfcfe}
article div{padding:8px;border-radius:6px;background:#edf4fb;line-height:1.8}
article:nth-child(2) div{background:#e9f7f4;color:#175f57}
article:nth-child(3) div{background:#fff4e5;color:#82520c}
article p,figcaption{font-size:13px;color:#506785;margin:8px 0}
figcaption{text-align:left}
@container(max-width:680px){.branches{grid-template-columns:1fr}}
</style>
