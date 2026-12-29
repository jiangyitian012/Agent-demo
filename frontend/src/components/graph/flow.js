import { request, jsonRequest } from '../../api'

/**
 * 文档、单步断点和普通会话共享一份节点清单。
 * id 对应后端调试轨迹的 node，分组只用于展示，实际运行顺序以各轮 trace 为准。
 */
export const phases = [
  { title: '理解与决策', subtitle: '按本轮需求选择资源', nodes: [
    { id: 'nlu', title: 'NLU', subtitle: '理解和候选规划', purpose: '读取用户原话、有限历史与资源目录。普通问题共用一次结构化请求提取意图和候选计划，独立寒暄可在本地规划。', inspect: 'intent、entities、searchQuery、memoryQuery、planningRequestId' },
    { id: 'dst', title: 'DST', subtitle: '维护会话状态', purpose: '从检查点恢复历史、轮次和槽位。按历史窗口保留 0–30 轮，合并本轮实体和用户消息。补查和确认恢复跳过本步骤。', inspect: 'turn、historySize、historyTurns、archiveCount、slots' },
    { id: 'dpl', title: 'DPL', subtitle: '裁决资源计划', purpose: '核对规划结果、租户权限与已挂载资源。知识查询与个人记忆查询分别限域，判断是否必须先读取记忆。规划失败时不会默认查询所有资源。', inspect: 'planningRequestId、planningStatus、useKnowledge、useMemory、dependency' },
    { id: 'skill', title: 'Skill', subtitle: '选定授权技能', purpose: '检查技能版本、触发模式和输入 Schema。根据 INHERIT、REQUIRE 或 OFF 继承、要求或关闭检索，工具仍受挂载、技能与调用方权限限制。', inspect: 'skill、knowledgeMode、memoryMode、dpl、route' }
  ] },
  { title: '查找与判断', subtitle: '按证据缺口补查或澄清', nodes: [
    { id: 'context', title: 'Context', subtitle: '调度检索', purpose: '独立查询可并发。需要先确定资料时，先按实体读取记忆，再查有权访问的文档。知识命中与记忆结果分开返回，空结果和失败分开记录。', inspect: 'executionMode、branches、evidence、memories、retrieval' },
    { id: 'observe', title: 'Observe', subtitle: '评估证据', purpose: '检查目标、资料和依赖是否充分。可继续、在预算内补查一次或向用户澄清。补查不重新累加对话轮次。', inspect: 'observation.status、reason、missing、retryCount、route' },
    { id: 'clarify', title: 'Clarify', subtitle: '请求澄清', purpose: '缺少关键信息时明确询问所缺条件，例如让用户指定正确的书名。澄清消息直接提交，避免猜测文档内容。', inspect: '缺失信息、澄清问题、下一节点' }
  ] },
  { title: '工具与确认', subtitle: '仅在需要时进入', nodes: [
    { id: 'tool', title: 'Tool', subtitle: '准备操作', purpose: '校验所选技能资源及允许使用的工具，准备目标与具体参数。没有文件、脚本和外部工具的纯说明技能可跳过工具模型判断。', inspect: '执行范围、参数检查、工具结果' },
    { id: 'await', title: 'Await', subtitle: '暂停待确认', purpose: '保存本轮待办和检查点，展示工具、目标与参数。等待用户决定时释放会话锁，取消或过期时不执行对应操作。', inspect: '待确认动作、截止时间、检查点' },
    { id: 'execute', title: 'Execute', subtitle: '执行已确认动作', purpose: '重新核验用户、权限、检查点与动作。使用操作标识防止同一动作重复执行。写入结果未知时先核实下游状态。', inspect: '操作标识、执行状态、实际结果' }
  ] },
  { title: '生成与提交', subtitle: '只提交本轮最终结果', nodes: [
    { id: 'build', title: 'Build', subtitle: '组装上下文', purpose: '在输入预算内组合系统提示词、历史、槽位、证据、记忆、附件、工具结果与技能说明。若裁剪后缺少必需证据，先澄清查询范围。', inspect: '消息、证据筛选、输入预算' },
    { id: 'nlg', title: 'NLG', subtitle: '生成回答', purpose: '通过适配器调用配置的对话模型，生成自然语言或技能规定的结构化内容。需要校对时先保留草稿。', inspect: '模型、原始回答、用量' },
    { id: 'verify', title: 'Verify', subtitle: '校对草稿', purpose: '根据智能体校对策略复核草稿和可用资料，检查术语、数字、日期、否定和来源。校对会额外调用模型。失败时不对用户展示原稿，结构化技能返回错误。', inspect: '校对状态、修订结果' },
    { id: 'commit', title: 'Commit', subtitle: '提交回复', purpose: '完成输出检查并记录最终结果，结束当前轮。普通对话结束后按权限和挂载规则创建长期记忆任务，单步调试不创建抽取任务。', inspect: 'response、历史、最终状态' }
  ] }
]
export const graphNodes = phases.flatMap(function (phase) { return phase.nodes })

/** 对历史版本或未知节点保留实际标识，不把它们显示成其他节点。 */
export function nodeInfo(id) {
  return graphNodes.find(function (node) { return node.id === id }) || { id, title: id || '—', subtitle: '执行记录' }
}

/** 会话级凭据不应出现在可展开或可复制的 JSON 故障详情里。 */
export function pretty(value) {
  return JSON.stringify(value === undefined ? null : value, function (key, item) {
    if (/^(token|confirmationToken|authorization|apiKey|password|secret|csrfToken)$/i.test(key)) return '已隐藏'
    return item
  }, 2)
}

/** 所有对话入口共用相同实体字段约束，保持标识的大小写和空白。 */
export function entities(text) {
  const value = JSON.parse(text || '{}')
  if (!value || typeof value !== 'object' || Array.isArray(value)) throw new Error('记忆实体字段须为 JSON 对象')
  for (const id of Object.values(value)) {
    if (typeof id !== 'string' || !id.trim()) throw new Error('记忆实体标识须为非空字符串')
  }
  return value
}

export function needsConfirmation(result) {
  return Boolean(result && result.status === 'NEEDS_CONFIRMATION' && result.confirmation)
}

/**
 * 原轮次仅传确认信息，用户不能编辑已冻结的参数。后端会再次核验租户、会话和动作。
 * 拒绝也必须提交给后端，才能结束待办并释放本次会话。
 */
export function decideTool(scope, action, approved) {
  if (!action || !action.checkpointId || !action.token) throw new Error('待确认动作缺少有效检查点，请核对此次会话。')
  return request('/graph/confirm', jsonRequest('POST', {
    agentId: scope.agentId, userId: scope.userId, sessionId: scope.sessionId,
    memoryEntities: scope.memoryEntities, checkpointId: action.checkpointId, token: action.token, approved
  }))
}

/**
 * 记录同一组件上一次未完成的发送。页面内原样重试沿用原 requestId，
 * 改变会话、问题、技能或身份时产生新编号。问题正文不写浏览器缓存。
 */
const submitted = new WeakMap()

export async function submitTurn(client, scope, fields, signal) {
  const body = { ...scope, ...fields }
  const serialized = JSON.stringify(body)
  const last = submitted.get(client)
  const requestId = last?.serialized === serialized ? last.requestId : crypto.randomUUID()
  submitted.set(client, { serialized, requestId })
  // 即使模型处理期间页面被关闭或中断，刷新后仍可用原作用域查询是否存在待办。
  cacheScope(scope, client.owner, true)
  const options = jsonRequest('POST', { ...body, requestId })
  if (signal) options.signal = signal
  const result = await request('/graph/chat', options)
  submitted.delete(client)
  rememberScope(scope, result, client.owner)
  return result
}

/**
 * 刷新后仅凭原身份与会话向服务端重新取回待办。只保存恢复所需的作用域，
 * 不保存问题、答复、工具参数或确认令牌。同一窗口多个智能体可以各自有待办。
 */
const pendingPrefix = 'aic4j:pending:'
export function sessionNamespace(identity) {
  return [identity.subjectTenantId, identity.workspaceTenantId, identity.userId].join(':')
}

export function pendingScopes() {
  const current = sessionStorage.getItem('aic4j:graph-owner')
  if (!current) return []
  const prefix = pendingPrefix + current + ':'
  const scopes = []
  for (let index = 0; index < sessionStorage.length; index++) {
    const key = sessionStorage.key(index)
    if (!key?.startsWith(prefix)) continue
    try {
      const scope = JSON.parse(sessionStorage.getItem(key))
      if (scope && scope.agentId && scope.userId && scope.sessionId) scopes.push(scope)
    } catch (error) { /* 只忽略损坏的会话指针，不触碰实际 Redis 检查点。 */ }
  }
  return scopes
}

export function rememberScope(scope, result, owner) {
  cacheScope(scope, owner, needsConfirmation(result))
}

function cacheScope(scope, owner, keep) {
  if (!owner || owner !== sessionStorage.getItem('aic4j:graph-owner')) return
  const key = pendingPrefix + owner + ':' + scope.sessionId
  if (!keep) sessionStorage.removeItem(key)
  else sessionStorage.setItem(key, JSON.stringify({
    agentId: scope.agentId, userId: scope.userId, sessionId: scope.sessionId, memoryEntities: scope.memoryEntities
  }))
}
