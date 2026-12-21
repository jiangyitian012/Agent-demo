<template>
  <div class="skill-guide">
    <h2>技能库架构</h2><p>技能定义任务的操作方法，工具执行具体操作，知识库提供资料，记忆库保存当前实体的长期信息。技能只在所属租户、智能体和调用方共同授权的范围内运行。</p>
    <div class="diagram" role="img" aria-label="第三方或控制台经过身份授权进入 LangGraph4j 图流程，图流程连接技能库、知识库、记忆库、模型和受控工具。">
      <div class="diagram-entry">第三方应用 / 管理控制台</div><div class="arrow">↓</div><div class="diagram-entry">身份认证 · 租户和凭据权限</div><div class="arrow">↓</div>
      <div class="graph"><strong>LangGraph4j 对话图</strong><div class="nodes"><span>NLU<br><small>理解输入</small></span><b>→</b><span>DST<br><small>恢复状态</small></span><b>→</b><span>DPL<br><small>制定计划</small></span><b>→</b><span>Skill<br><small>选择技能</small></span><b>→</b><span>NLG<br><small>生成回答</small></span></div></div><div class="arrow">↓</div>
      <div class="resources"><span>技能版本与资源</span><span>知识库召回 / 重排序</span><span>用户长期记忆</span><span>模型与受控工具</span><span>RedisSaver 检查点</span></div>
    </div>
    <h2>一次技能调用的流程</h2><div class="flow" role="img" aria-label="授权、技能发现、加载技能、获取知识和记忆、调用工具、生成回答和记录审计。"><span>① 验证身份</span><b>→</b><span>② 匹配已授权技能</span><b>→</b><span>③ 固定已发布版本</span><b>→</b><span>④ 检索知识和记忆</span><b>→</b><span>⑤ 按需调用工具</span><b>→</b><span>⑥ 生成结果与审计</span></div>
    <p>NLU、DST、DPL、NLG 保持职责分离。技能节点位于 DPL 之后：可以继承已有检索计划，或者要求、关闭本次知识及记忆检索。没有匹配技能时继续原有对话路径。</p>
    <h2>创建和发布</h2><ol><li>在“技能库”创建技能，编码使用小写字母、数字和连字符。</li><li>创建版本，编写包含 name、description 和操作说明的 SKILL.md；配置触发词、允许调用的工具、知识与记忆策略。</li><li>根据需要上传 references、assets、scripts 目录下的资源，提交审核；有发布权限的成员通过后发布。发布后的版本不可修改。</li><li>在“智能体开发”中挂载已发布版本；切换挂载版本可回退到仍处于发布状态的旧版本。</li><li>在技能详情中配置测试用例并运行，查看图结果和技能运行记录。</li></ol>
    <pre v-pre>---
name: document-summary
description: 总结已授权知识库中的文档，适合用户要求归纳文档内容时使用。
---
# 操作步骤
1. 明确用户需要总结的内容。
2. 使用已授权知识与用户记忆，检查证据来源。
3. 按要求组织结果，资料不足时说明。</pre>
    <p>技能包可导入和导出 ZIP。目录名与 name 一致；资源保存在数据库，不直接将压缩包路径写入服务器。技能详情可以对比两个版本的说明、触发条件、工具授权和 Schema；资源文件需分别查看。输入 Schema 约束技能输入参数；输出 Schema 非空时要求模型返回符合 Schema 的 JSON。用例填写预期文本后按结果是否包含该文本进行评估；未填写预期时标记为人工评估。Token 仅记录模型实际返回的用量，不包含向量及重排序费用。</p>
    <h2>权限与隔离</h2><p>租户管理员将技能查看、编辑、发布、执行权限分配给成员。智能体需要先挂载技能，第三方接入凭据还需要单独授权；授权撤销、技能停用或版本下线后，后续工具调用会重新检查。用户令牌绑定的实体用于记忆隔离，不能仅凭请求中的 userId 获取其他人的记忆。</p>
    <p>记忆库中的 SKILL 类型表示某个实体的历史方法，与这里可以发布和挂载的平台技能是两种不同资源。</p>
    <h2>脚本与工具</h2><p>技能只能使用版本中明确列出的智能体工具，按需读取技能包资源。每次请求还需要明确确认后才能调用外部 HTTP/MCP 工具；未确认时模型不可调用这些工具。脚本执行默认关闭；如需执行 Python，必须为平台配置独立沙箱引擎、runsc 运行时及经过审核的本地镜像摘要，技能版本还需明确启用脚本。沙箱不挂载宿主机目录、不启用网络，并限制执行时间、进程数和资源。现有业务 Docker 不应作为技能沙箱。</p>
    <h2>第三方示例</h2><p>第三方服务端先使用接入凭据签发用户令牌，再使用该用户令牌调用对话接口。可省略 skill 进行自动匹配；明确指定时版本必须与该智能体挂载的版本一致。</p>
    <pre v-pre>POST /api/open/v1/chat
Authorization: Bearer &lt;用户令牌&gt;
Content-Type: application/json

{
  "agentId": 7,
  "sessionId": "session-001",
  "message": "请总结知识库中的文档",
  "skill": {
    "code": "document-summary",
    "version": "1.0.0",
    "input": {},
    "confirmTools": false
  }
}</pre>
    <p>百炼兼容接口也只会自动发现该接入凭据明确授权的技能。凭据、模型密钥和用户令牌不能放入技能正文或交给模型。</p>
  </div>
</template>

<style scoped>
.skill-guide{color:#384d68;line-height:1.8}.skill-guide h2{margin:28px 0 10px;color:#122440}.skill-guide p,.skill-guide li{font-size:14px}.skill-guide pre{white-space:pre-wrap;background:#f4f7fb;padding:16px;border-radius:8px;overflow:auto}.diagram{padding:22px;margin:18px 0;background:#f7faff;border:1px solid #dce7fa;border-radius:10px;text-align:center}.diagram-entry{display:inline-block;padding:9px 20px;background:#fff;border:1px solid #ccdbf8;border-radius:6px}.arrow{color:#9ab2d7}.graph{border:1px solid #b8cdf8;border-radius:8px;background:white;padding:15px}.nodes,.resources,.flow{display:flex;align-items:center;justify-content:center;gap:10px;flex-wrap:wrap;margin-top:12px}.nodes span,.resources span,.flow span{padding:10px 14px;background:#edf3ff;color:#2454da;border-radius:6px}.nodes small{color:#71839a}.nodes b,.flow b{color:#a7bbd8}.resources span{background:white;color:#536882;border:1px solid #dce7f8}.flow{padding:16px;background:#f7faff;border-radius:8px}
</style>
