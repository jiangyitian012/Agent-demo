/**
 * 构建后执行的图调试界面回归。需要本机 Playwright 和 Chromium，浏览器路径可由
 * CHROME_PATH 指定。启动命令为 node tests/graph-regression.cjs。
 * 所有 URL 均由 Playwright 截获，调试步进与操作确认使用内存数据，绝不访问实际服务。
 */
const { chromium } = require('playwright')
const assert = require('node:assert/strict')
const path = require('node:path')
const fs = require('node:fs')
const checkArchitecture = require('./architecture-diagram.cjs')
const base = path.resolve(__dirname, '../dist')
const permissions = [
  'menu.tenant.graph', 'menu.tenant.docs', 'menu.tenant.agents', 'tenant.graph.run',
  'menu.tenant.skills', 'tenant.skills.read', 'tenant.skills.run', 'menu.tenant.memory', 'menu.tenant.knowledge',
  'tenant.agents.read', 'tenant.memory.read', 'tenant.knowledge.read', 'tenant.agents.write',
  'tenant.models.read', 'tenant.prompts.read'
]
const owner = {
  userId: 2, username: '审计账号', role: 'TENANT_ADMIN', subjectTenantId: 1,
  workspaceTenantId: 1, workspaceName: '测试工作区', permissions, csrfToken: 'test-csrf'
}
const agent = { id: 7, name: '测试助手', provider: 'DEMO', model: 'local' }
const steps = ['nlu','dst','dpl','skill','context','observe','context','observe','build','nlg','verify','commit']
const runId = '1'.repeat(32)
const debugPath = '/api/graph/debug/' + runId
let login = owner
let run
let pending
let wanted
let reads = 0
let chats = 0
let saved
let deleted = false
let rejectNext = false
let rejectChat = false
let lastRequest = ''
const decisions = []
const errors = []

/** 只返回模拟节点的结构化摘要，刻意让两次 Context 具有不同的尝试序号。 */
function output(node, index) {
  if (node === 'context') {
    const retry = index === 6
    const branches = [{ branch: 'knowledge', status: 'HIT', latencyMs: 5, startedAt: 10, finishedAt: 15, hitCount: 1, attempt: retry ? 2 : 1 }]
    if (!retry) branches.push({ branch: 'memory', status: 'READ', latencyMs: 2, startedAt: 11, finishedAt: 13, hitCount: 1, attempt: 1 })
    return { retrieval: { executionMode: retry ? 'RETRY' : 'PARALLEL', branches }, contextDetail: { branches } }
  }
  if (node === 'observe') return { observation: { route: index === 5 ? 'RETRY' : 'CONTINUE', missing: [], retryCount: index === 5 ? 0 : 1 } }
  if (node === 'build') return { build: { limit: 512, total: 123, knowledge: 70, memory: 33 } }
  if (node === 'commit') return { response: '调试回答' }
  if (node === 'nlg') return { nlg: { provider: 'DEMO', reviewRequired: true }, draft: '草稿内容' }
  return { [node]: { planningRequestId: 'plan-once' } }
}

/** 模拟 Redis 的乐观锁和本轮确认契约，前端使用过期检查点时应先刷新。 */
function serve(request, resource) {
  const body = request.postDataJSON() || {}
  if (request.method() !== 'GET') assert.equal(request.headers()['x-aic4j-csrf'], owner.csrfToken)
  if (resource === '/api/auth/session') return login
  if (resource === '/api/catalog/agents') return [agent]
  if (resource === '/api/agents/7/options') return { historyTurns: 6, reviewMode: 'EVIDENCE', voiceMode: 'CASCADE', asrConfigId: 4, ttsConfigId: 5 }
  if (resource === '/api/skills') return [{ id: 3, name: '提醒技能', code: 'remind', enabled: true }]
  if (resource === '/api/tool-models') return [{ id: 4, capability: 'ASR' }, { id: 5, capability: 'TTS' }]
  if (resource === '/api/agents/7/options/workspace') { saved = body.options; return saved }
  if (resource === '/api/graph/debug') {
    assert.equal(body.agentId, agent.id)
    assert.equal(body.memoryEntities.customerId, 'user-a')
    run = { ...body, runId, checkpointId: 'cp0', status: 'PAUSED', nextNode: steps[0], trace: [] }
    return run
  }
  if (resource === debugPath && request.method() === 'GET') { reads++; return run }
  if (resource === debugPath && request.method() === 'DELETE') { deleted = true; return {} }
  if (resource === debugPath + '/step') {
    const index = run.trace.length
    assert.equal(body.checkpointId, run.checkpointId)
    const node = run.nextNode
    run.trace.push({ node, input: {}, changes: {}, output: output(node, index), durationMs: index + 1, modelCalls: node === 'nlu' ? 1 : 0 })
    run.nextNode = steps[index + 1]
    run.checkpointId = 'cp' + run.trace.length
    if (!run.nextNode) { run.status = 'COMPLETED'; run.response = '调试回答' }
    return run
  }
  if (resource === '/api/graph/chat') {
    assert.ok(body.requestId)
    if (body.skillCode) assert.equal(body.skillCode, 'remind')
    assert.equal(body.confirmTools, undefined)
    chats++
    wanted = { agentId: body.agentId, userId: body.userId, memoryEntities: body.memoryEntities, sessionId: body.sessionId }
    pending = {
      status: 'NEEDS_CONFIRMATION', requestId: body.requestId,
      confirmation: { name: '创建提醒', toolId: 'alert', token: 'local-confirmation-secret',
        checkpointId: 'pending-cp', operationId: 'job-' + chats, arguments: { time: '9:00' },
        protocol: 'HTTP', target: '本地日历', expiresAt: '2035-01-01T00:00:00Z' }
    }
    return pending
  }
  if (resource === '/api/graph/pending') { assert.deepEqual(body, wanted); return pending }
  if (resource === '/api/graph/confirm') {
    assert.deepEqual(body, { ...wanted, checkpointId: 'pending-cp', token: pending.confirmation.token, approved: body.approved })
    decisions.push(body.approved)
    pending = null
    return { response: body.approved ? '提醒已创建' : '已取消提醒', trace: [{ node: 'commit' }] }
  }
  return []
}

/** 文档中心使用页面内的静态内容，不向平台外发送搜索词。 */
async function checkDocsNavigation(page) {
  const search = page.getByRole('combobox', { name: '搜索使用文档' })
  const original = page.viewportSize()
  async function preview(name) {
    if (process.env.AIC4J_TEST_PREVIEWS) {
      await page.screenshot({ animations: 'disabled', path: path.join(process.env.AIC4J_TEST_PREVIEWS, 'docs-' + name + '.png') })
    }
  }
  await search.waitFor()
  await page.mouse.move(0, 0)
  await preview('home')
  // 每个目录项应能直接复制打开，且当前页面确实展示了对应的章节。
  for (const title of ['图流程调试', '技能库', '模型与工具', '第三方接入', '平台架构']) {
    await page.locator('.doc-head').getByRole('button', { name: title, exact: true }).click()
    await page.locator('.doc-head button[aria-pressed=true]').filter({ hasText: title }).waitFor()
    const validLinks = await page.locator('.directory .links a').evaluateAll(function (links) {
      return links.length > 0 && links.every(function (link) {
        const anchor = link.hash.split('#')[2]
        return link.hash.startsWith('#/docs#') && !!document.getElementById(anchor)
      })
    })
    assert.ok(validLinks, title + ' 的目录有无效链接')
  }
  await page.mouse.move(0, 0)
  await page.keyboard.press('Control+k')
  assert.ok(await search.evaluate(function (node) { return document.activeElement === node }))
  await search.fill('BM25')
  await page.locator('#doc-match-0').waitFor()
  await preview('search')
  await search.press('ArrowDown')
  assert.equal(await search.getAttribute('aria-activedescendant'), 'doc-match-1')
  await search.press('ArrowUp')
  assert.equal(await search.getAttribute('aria-activedescendant'), 'doc-match-0')
  await search.fill('无匹配的测试关键词007')
  await page.locator('#doc-matches [role=status]').waitFor()
  await search.press('Escape')
  assert.equal(await search.inputValue(), '')
  assert.equal(await search.getAttribute('aria-expanded'), 'false')
  await search.fill('断点恢复')
  await search.press('Enter')
  await page.locator('.links a[href="#/docs#guide-checkpoint"][aria-current]').waitFor()
  await preview('chapter')
  await page.getByRole('button', { name: '回到顶部' }).click()
  await page.waitForFunction(function () { return window.scrollY === 0 })
  await search.fill('图流程调试')
  await search.press('Enter')
  await page.locator('#debug-intro').waitFor()
  await page.locator('.points [aria-pressed=true]').filter({ hasText: 'Context' }).waitFor()
  await preview('debug')
  await page.locator('.points').getByRole('button', { name: 'Observe' }).click()
  await page.locator('.example').filter({ hasText: '确认书名' }).first().waitFor()
  // 调试指南直接跳转到恢复记录，搜索具体指标也能打开对应章节。
  await page.getByRole('link', { name: '查看断点恢复实测结果' }).click()
  await page.locator('.links a[href="#/docs#review-recovery"][aria-current]').waitFor()
  await search.fill('P95')
  await search.press('Enter')
  await page.locator('.links a[href="#/docs#review-load"][aria-current]').waitFor()
  await preview('load')
  await page.locator('.links a[href="#/docs#review-summary"]').click()
  await page.locator('.links a[href="#/docs#review-summary"][aria-current]').waitFor()
  await search.fill('BM25')
  await page.locator('#doc-matches [role=option]').filter({ hasText: '功能详解' }).first().click()
  await page.locator('.feature-item h3').first().waitFor()
  assert.ok(await page.evaluate(function () {
    const current = document.getElementById(location.hash.split('#').pop())
    return current?.classList.contains('feature-item') && Math.abs(current.getBoundingClientRect().top) < 30
  }))
  await page.getByRole('button', { name: '平台架构', exact: true }).click()
  await page.locator('.docs #start').waitFor()
  await page.setViewportSize({ width: 390, height: 844 })
  await preview('mobile')
  await page.locator('.doc-head').getByRole('button', { name: '图流程调试' }).click()
  await page.locator('#debug-intro').waitFor()
  await preview('debug-mobile')
  assert.ok(await page.evaluate(function () {
    return document.documentElement.scrollWidth <= window.innerWidth
  }), '窄屏指南应能直接阅读')
  await page.locator('.doc-head').getByRole('button', { name: '平台架构' }).click()
  await page.locator('#overview').waitFor()
  const menu = page.getByLabel('跳转到章节', { exact: true })
  await menu.selectOption('entity')
  await page.waitForFunction(function () {
    return Math.abs(document.getElementById('entity').getBoundingClientRect().top) < 30
  })
  await page.setViewportSize(original)
  await page.getByRole('button', { name: '使用文档', exact: true }).click()
  await page.waitForFunction(function () { return window.scrollY === 0 })
  console.log('PASS 文档搜索、键盘选择、功能定位、桌面目录及窄屏章节切换')
}

async function runSuite() {
  const browser = await chromium.launch({ headless: true, executablePath: process.env.CHROME_PATH || undefined })
  const context = await browser.newContext({ viewport: { width: 1440, height: 940 }, serviceWorkers: 'block' })
  const page = await context.newPage()
  page.setDefaultTimeout(15000)
  page.on('pageerror', function (error) { errors.push(error.message) })
  const scripts = new Set()
  await context.route('**/*', async function (route) {
    const resource = new URL(route.request().url()).pathname
    try {
      if (resource === '/api/auth/session' && !login)
        return await route.fulfill({ status: 401, json: { message: '需要登录' } })
      if (resource.startsWith('/api/')) {
        if (resource === '/api/voice/asr') {
          assert.ok(route.request().postDataBuffer().includes(Buffer.from('RIFF')))
          return await route.fulfill({ json: { text: '模拟语音提醒' } })
        }
        if (resource === '/api/graph/chat' && rejectChat) {
          rejectChat = false
          lastRequest = route.request().postDataJSON().requestId
          return await route.fulfill({ status: 503, json: { message: '模拟临时错误' } })
        }
        if (resource === '/api/graph/chat' && lastRequest) {
          assert.equal(lastRequest, route.request().postDataJSON().requestId)
          lastRequest = ''
        }
        if (rejectNext && resource.endsWith('/step')) {
          rejectNext = false
          return await route.fulfill({ status: 409, json: { message: '检查点已更新' } })
        }
        return await route.fulfill({ json: serve(route.request(), resource) })
      }
      if (resource !== '/' && !resource.startsWith('/assets/')) return await route.fulfill({ status: 404 })
      const asset = resource === '/' ? 'index.html' : resource.slice(1)
      if (asset.endsWith('.js')) scripts.add(asset)
      return await route.fulfill({ path: path.join(base, asset) })
    } catch (error) {
      errors.push(resource + ' ' + error.message)
      await route.fulfill({ status: 500, json: { message: error.message } })
    }
  })
  function button(name) { return page.getByRole('button', { name, exact: true }) }
  async function enterDebug() {
    assert.equal(await page.locator('.sidebar').getByText('图流程调试', { exact: true }).count(), 0)
    await button('使用文档').click()
    await page.locator('.doc-head').getByRole('button', { name: '图流程调试' }).click()
    await page.locator('#debug-intro').waitFor()
    assert.equal(await page.locator('.debug-form').count(), 0)
    await button('在线调试').click()
    await page.locator('.debug-form').waitFor()
    assert.match(page.url(), /#\/docs\/debug$/)
    assert.equal(await button('在线调试').getAttribute('aria-pressed'), 'true')
    assert.equal(await button('调试指南').getAttribute('aria-pressed'), 'false')
    if (process.env.AIC4J_TEST_PREVIEWS) {
      await page.screenshot({ animations: 'disabled', path: path.join(process.env.AIC4J_TEST_PREVIEWS, 'docs-console.png') })
    }
  }
  async function checkDocsStart() {
    await page.locator('.docs #start').waitFor()
    assert.equal(await page.locator('.docs .tabs .selected').innerText(), '平台架构')
    assert.equal(await page.evaluate(function () { return window.scrollY }), 0, '使用文档应从页面顶部开始')
    assert.ok(!page.url().includes('#entity'), '普通入口不能沿用上次的章节链接')
  }
  async function checkMemorySection() {
    await page.waitForFunction(function () {
      const section = document.getElementById('entity')
      return section && window.scrollY > 0 && Math.abs(section.getBoundingClientRect().top) < 30
    })
  }
  async function pauseAt(count) {
    await page.locator('.success').filter({ hasText: '命中断点' }).waitFor()
    assert.equal(await page.locator('.timeline-row').count(), count)
  }
  async function ordinary() { await page.locator('.tabs button').filter({ hasText: '普通对话' }).click() }
  async function send() {
    await page.fill('.composer textarea', '明早九点提醒我')
    await button('发送消息').click()
    await page.getByText('本地日历', { exact: true }).waitFor()
    assert.equal((await page.locator('body').innerText()).includes('local-confirmation-secret'), false)
    assert.equal(await page.evaluate(function () { return JSON.stringify(sessionStorage).includes('local-confirmation-secret') }), false)
  }
  try {
    // 以生产产物打开未登录页面，按实际收到的资源请求求和，避免把延迟下载误算成首屏。
    login = null
    await page.goto('http://127.0.0.1:18791/')
    await page.locator('.login-submit').waitFor()
    let bytes = 0
    for (const name of scripts) {
      assert.doesNotMatch(name, /libraryControls|libraryTables|KnowledgeBaseView|MemoryLibraryView|DocsPanel|ToolServerPanel/)
      bytes += require('node:fs').statSync(path.join(base, name)).size
    }
    assert.ok(bytes > 0 && bytes < 500000, '登录页面脚本大小异常')
    console.log('PASS 登录实际请求脚本', scripts.size, '个，共', bytes, '字节')
    login = owner
    await page.goto('http://127.0.0.1:18791/')
    await enterDebug()
    await page.waitForSelector('.debug-form option', { state: 'attached' })
    assert.equal(await page.locator('.debug-status').innerText(), '未开始')
    const toggle = page.getByLabel('Observe 断点', { exact: true })
    await toggle.check()
    await page.fill('.debug-form textarea', '请帮我对照偏好和资料')
    await button('调试指南').click()
    await page.locator('#debug-intro').waitFor()
    await button('在线调试').click()
    assert.equal(await page.locator('.debug-form textarea').inputValue(), '请帮我对照偏好和资料')
    assert.equal(await toggle.isChecked(), true)
    await page.locator('.extra summary').click()
    await page.fill('.extra input', '{"customerId":"user-a"}')
    await button('开始调试').click()
    rejectNext = true
    await button('执行下一步').click()
    await page.getByText('检查点已更新', { exact: true }).waitFor()
    await button('刷新检查点').click()
    await button('继续运行').click()
    await pauseAt(5)
    await page.reload()
    await page.waitForSelector('.timeline-row')
    assert.equal(await toggle.isChecked(), true)
    assert.equal(await page.locator('.extra input').inputValue(), '{"customerId":"user-a"}')
    assert.equal(await page.locator('.timeline-row').count(), 5)
    assert.equal(reads, 2)
    await button('继续运行').click()
    await pauseAt(7)
    assert.match(await page.locator('.step-content .branches').innerText(), /只读补查/)
    await page.locator('.hops button').nth(4).click()
    assert.match(await page.locator('.step-content .branches').innerText(), /知识与记忆并行/)
    await button('继续运行').click()
    await page.waitForSelector('.answer')
    assert.equal(await page.locator('.timeline-row').count(), steps.length)
    await page.locator('.timeline-row').nth(8).click()
    assert.equal(await page.locator('.cost progress').count(), 7)
    console.log('PASS 过期冲突、刷新恢复、两次断点、分支回放、上下文预算、完成')
    const before = reads
    login = { ...owner, userId: 10 }
    await page.reload()
    await page.waitForSelector('.debug-form textarea')
    assert.equal(await toggle.isChecked(), false)
    assert.equal(reads, before)
    login = owner
    await page.reload()
    await page.waitForSelector('.answer')
    await button('停止并清理').click()
    await page.getByText('未开始', { exact: true }).waitFor()
    assert.equal(deleted, true)
    console.log('PASS 同租户账号间断点隔离、重新读取已完成记录和清理')
    await ordinary()
    rejectChat = true
    await page.fill('.composer textarea', '明早九点提醒我')
    await button('发送消息').click()
    await page.getByText('模拟临时错误', { exact: true }).waitFor()
    await send()
    assert.equal(lastRequest, '')
    login = { ...owner, workspaceTenantId: 11, subjectTenantId: 11 }
    await page.reload()
    await ordinary()
    assert.equal(await page.locator('.resume-actions').count(), 0)
    login = owner
    await page.reload()
    await ordinary()
    await page.locator('.resume-actions button').click()
    await button('确认并继续').click()
    await page.getByText('提醒已创建', { exact: true }).waitFor()
    await send()
    await button('刷新待办').click()
    await button('取消操作').click()
    await page.getByText('已取消提醒', { exact: true }).waitFor()
    assert.deepEqual(decisions, [true, false])
    assert.equal(chats, 2)
    console.log('PASS 请求编号重试、跨租户隐藏待办、凭据隐藏、刷新恢复、批准与取消不重复发问')
    await button('使用文档').click()
    await page.waitForSelector('#path-comparison .question')
    await checkDocsNavigation(page)
    await checkArchitecture(page)
    await page.locator('.docs .links a[href="#/docs#node-groups"]').click()
    await page.locator('.docs .flow-map .station button').first().click()
    assert.equal(await page.locator('.docs .flow-map .station').count(), 14)
    assert.equal(await page.locator('#guide-graph .node-row').count(), 14)
    assert.match(await page.locator('#path-comparison .question').innerText(), /第三章/)
    assert.equal(await page.locator('#path-comparison option').count(), 7)
    const questions = new Set()
    for (let i = 0; i < 7; i++) {
      await page.selectOption('#path-comparison select', { index: i })
      questions.add(await page.locator('#path-comparison .question').innerText())
      assert.ok(await page.locator('#path-comparison .now li').count() >= 2)
    }
    assert.equal(questions.size, 7)
    // 新旧两组图分别有自己的数据和状态，防止在补充新流程时覆盖历史示例。
    const originalQuestion = await page.locator('#path-comparison .question').innerText()
    await page.getByText(/上方保留原有的 7 种对话场景。下方新增 13 种接入与检索场景/).waitFor()
    const comparisons = page.locator('#integration-comparison')
    assert.equal(await comparisons.locator('option').count(), 13)
    for (let i = 0; i < 13; i++) {
      await comparisons.locator('select').selectOption({ index: i })
      questions.add(await comparisons.locator('.question').innerText())
      assert.ok(await comparisons.locator('.old li').count() >= 2)
      assert.ok(await comparisons.locator('.now li').count() >= 3)
      assert.ok(await comparisons.locator('li .symbol svg').count() >= 5)
      assert.ok((await comparisons.locator('footer strong').innerText()).length > 10)
      assert.ok((await comparisons.getByLabel('本次验证').innerText()).length > 30)
    }
    assert.equal(questions.size, 20)
    assert.equal(await page.locator('#path-comparison .question').innerText(), originalQuestion)
    await button('模型与工具').click()
    assert.equal(await comparisons.count(), 1)
    const rollout = page.getByRole('region', { name: '生产部署与恢复' })
    assert.match(await rollout.innerText(), /--migrate/)
    assert.match(await rollout.innerText(), /--spring.profiles.active=prod/)
    const summary = await page.locator('.checks').innerText()
    assert.match(summary, /13 个场景均附验证结果/)
    assert.match(summary, /263 \/ 263 通过/)
    assert.match(summary, /869 次返回 2xx/)
    assert.match(summary, /PUBLISHED.*命中 1 条知识和 1 条本人记忆/)
    const recovery = page.getByRole('region', { name: '断点恢复与幂等验证' })
    assert.match(await recovery.innerText(), /48 次同号重试只新增 1 份回执和 1 条会话/)
    assert.match(await recovery.innerText(), /3 次返回 409，MCP 工具实际执行 1 次/)
    assert.match(await recovery.locator('.trace').innerText(), /nlu → dst → dpl .* → commit/i)
    const report = page.locator('.release-checks')
    await report.locator('summary').click()
    assert.match(await report.locator('tbody').innerText(), /请求达到频率限制/)
    assert.equal(await report.locator('.counters b').first().innerText(), '214 / 214')
    assert.match(await comparisons.locator('.question').innerText(), /Spring AI/)
    await comparisons.locator('select').selectOption('resume')
    await comparisons.locator('.verified-case').getByText(/3 次返回 409，实际调用 1 次/).waitFor()
    // 静态产物回归也可导出无租户内容的文档截图，供更新验收文档时核对。
    if (process.env.AIC4J_TEST_PREVIEWS) {
      await comparisons.screenshot({ path: path.join(process.env.AIC4J_TEST_PREVIEWS, 'docs-resume.png') })
      await report.screenshot({ path: path.join(process.env.AIC4J_TEST_PREVIEWS, 'docs-summary.png') })
    }
    await page.setViewportSize({ width: 390, height: 844 })
    await comparisons.getByText('恢复原请求', { exact: true }).waitFor()
    const samples = page.locator('.benchmarks')
    assert.ok(await samples.evaluate(function (node) { return node.scrollWidth <= node.clientWidth + 1 }))
    if (process.env.AIC4J_TEST_PREVIEWS) {
      await samples.screenshot({ path: path.join(process.env.AIC4J_TEST_PREVIEWS, 'docs-load-mobile.png') })
      await recovery.screenshot({ path: path.join(process.env.AIC4J_TEST_PREVIEWS, 'docs-recovery-mobile.png') })
    }
    assert.ok(await comparisons.evaluate(function (node) { return node.scrollWidth <= node.clientWidth + 1 }))
    await page.setViewportSize({ width: 1440, height: 900 })
    await button('功能详解').click()
    // 文档会持续迭代。逐条比较实际标题及顺序，比固定词条总数更容易发现遗漏。
    const source = fs.readFileSync(path.resolve(__dirname, '../src/docs/function-reference.md'), 'utf8')
    const headings = []
    for (const line of source.split(/\r?\n/)) {
      if (line.startsWith('### ')) headings.push(line.slice(4).trim())
    }
    assert.deepEqual(await page.locator('.feature-item h3').allTextContents(), headings)
    await page.locator('#feature-reference-search').fill('待办恢复与撤权')
    await page.locator('.feature-item').getByText(/approvalAllowed/).waitFor()
    await page.locator('#feature-reference-search').fill('语义检索')
    assert.ok(await page.locator('.feature-item').count() > 0)
    await page.locator('.doc-head').getByRole('button', { name: '技能库', exact: true }).click()
    await button('第三方接入').click()
    await page.locator('.docs pre').filter({ hasText: 'event:progress' }).waitFor()
    await page.locator('.docs code').filter({ hasText: '/api/open/v1/pending' }).waitFor()
    console.log('PASS 14 个节点技术文档、原 7 种对话场景、新 13 种接入对照、窄屏及各文档页签')
    // 接入凭据尚未返回时，章节也应立即可读。随后返回的数据不能抢回滚动位置。
    login = { ...owner, permissions: [...permissions, 'tenant.access.read'] }
    let releaseKeys
    const keysReady = new Promise(function (resolve) { releaseKeys = resolve })
    await page.route('**/api/access-keys', async function (route) {
      await keysReady
      await route.fulfill({ json: [] })
    }, { times: 1 })
    const keysResponse = page.waitForResponse('**/api/access-keys')
    await page.goto('http://127.0.0.1:18791/#/docs#entity')
    await page.reload()
    await checkMemorySection()
    await button('第三方接入').click()
    await page.locator('#access-start').waitFor()
    await button('使用文档').click()
    await checkDocsStart()
    releaseKeys()
    await keysResponse
    await page.waitForLoadState('networkidle')
    await checkDocsStart()
    login = owner
    // 从智能体的字段示例进入第 4 节后，切回业务页再打开文档应从头开始。
    await page.goto('http://127.0.0.1:18791/#/docs#entity')
    await checkMemorySection()
    await enterDebug()
    await button('使用文档').click()
    await checkDocsStart()
    await page.locator('.docs .links a[href="#/docs#entity"]').click()
    await checkMemorySection()
    await button('第三方接入').click()
    await button('使用文档').click()
    await checkDocsStart()
    for (const [menu, link] of [['记忆库', '使用文档'], ['知识库', '查看使用文档']]) {
      await page.locator('.sidebar').getByText(menu, { exact: true }).click()
      await page.getByRole('link', { name: link, exact: true }).click()
      await checkDocsStart()
    }
    console.log('PASS 文档首页、重复点击、知识库和记忆库入口、独立章节链接和目录定位')
    await page.getByText('智能体开发', { exact: true }).click()
    await button('配置').click()
    await page.waitForSelector('#review-mode')
    // 使用模拟配置检查返回导航与小屏分栏，不访问真实智能体数据。
    for (const width of [390, 1440]) {
      await page.setViewportSize({ width, height: 930 })
      await page.locator('.page-back').waitFor()
      assert.ok(await page.evaluate(function () {
        const back = document.querySelector('.page-back').getBoundingClientRect()
        const heading = document.querySelector('.page-heading h1').getBoundingClientRect()
        return document.documentElement.scrollWidth <= window.innerWidth && back.bottom + 6 < heading.top
      }), '智能体导航与标题应分行且无横向溢出 ' + width)
      if (process.env.AIC4J_TEST_PREVIEWS) {
        await page.screenshot({ animations: 'disabled', path: path.join(process.env.AIC4J_TEST_PREVIEWS, 'agent-' + width + '.png') })
      }
    }
    await page.selectOption('#review-mode', 'ALWAYS')
    await button('保存配置').click()
    await page.getByText('智能体配置已保存', { exact: false }).waitFor()
    assert.equal(saved.reviewMode, 'ALWAYS')
    await page.fill('textarea[placeholder="输入消息"]', '明早九点提醒我')
    await button('发送').click()
    await page.getByText('本地日历', { exact: true }).waitFor()
    await page.getByRole('button', { name: /^(←\s*)?返回智能体$/ }).click()
    await button('配置').click()
    await page.locator('.resume-tools button').click()
    await button('取消操作').click()
    await page.getByText('已取消提醒', { exact: true }).waitFor()
    assert.deepEqual(decisions, [true, false, false])
    console.log('PASS 智能体校对策略保存与真实会话入口的确认交互')
    // 模拟一帧静音 PCM，仅检验识别后的图交互，完全不访问物理麦克风。
    await page.evaluate(function () {
      navigator.mediaDevices.getUserMedia = async function () { return { getTracks() { return [] } } }
      window.AudioContext = class {
        sampleRate = 16000
        async resume() {}
        close() {}
        createMediaStreamSource() { return { connect() {}, disconnect() {} } }
        createScriptProcessor() {
          return {
            disconnect() {},
            connect() {
              const source = this
              setTimeout(function () {
                source.onaudioprocess({ inputBuffer: { getChannelData() { return new Float32Array(8000) } } })
                window.sampleReady = true
              }, 0)
            }
          }
        }
      }
    })
    await button('语音调试').click()
    await page.locator('.voice-actions .primary').click()
    await page.waitForFunction(function () { return window.sampleReady })
    await button('结束录音并发送').click()
    await page.getByText('模拟语音提醒', { exact: true }).waitFor()
    await button('取消操作').click()
    await page.locator('.voice-debug').getByText('已取消提醒', { exact: true }).waitFor()
    assert.equal(await button('文本调试').isEnabled(), true)
    console.log('PASS 模拟录音、语音识别后使用同一图、操作取消和解锁')
    await page.getByText('技能库', { exact: true }).first().click()
    await button('详情').click()
    await page.locator('.detail label select').selectOption('7')
    await page.getByLabel('测试内容', { exact: true }).fill('请创建明天的提醒')
    await button('运行技能').click()
    await button('取消操作').click()
    await page.locator('.result').filter({ hasText: '已取消提醒' }).waitFor()
    assert.deepEqual(decisions, [true, false, false, false, false])
    console.log('PASS 手动技能测试使用具体操作确认')
    // 文档菜单和图调试权限独立。直达调试地址也不能绕过菜单或资源读取权限。
    const beforeDenied = reads
    login = { ...owner, permissions: ['menu.tenant.docs'] }
    await page.goto('http://127.0.0.1:18791/#/docs/debug')
    await page.reload()
    await button('使用文档').click()
    await page.locator('.doc-head').getByRole('button', { name: '图流程调试' }).click()
    await page.locator('#debug-intro').waitFor()
    assert.equal(await button('在线调试').count(), 0)
    assert.equal(await page.locator('.debug-form').count(), 0)
    assert.equal(reads, beforeDenied)
    login = { ...owner, permissions: permissions.filter(function (name) { return name !== 'menu.tenant.docs' }) }
    await page.reload()
    await button('使用文档').click()
    await page.locator('.debug-form').waitFor()
    assert.equal(await page.locator('.doc-head, #path-comparison').count(), 0)
    console.log('PASS 图调试改从使用文档进入，阅读与调试分权，保留原调试角色入口和表单')
    login = { ...owner, permissions: ['menu.tenant.graph'] }
    await page.reload()
    await page.getByText('当前账号需要图运行', { exact: false }).waitFor()
    assert.equal(await page.locator('.debug-form').count(), 0)
    await page.evaluate(function () { location.hash = '#/docs' })
    await page.waitForLoadState('networkidle')
    assert.equal(await page.locator('#path-comparison').count(), 0)
    console.log('PASS 未授权图调试与文档路由')
    assert.deepEqual(errors, [])
  } catch (error) {
    console.error('页面错误', errors, error.message)
    if (!page.isClosed()) {
      const detail = await page.locator('body').innerText({timeout: 1000}).catch(function () { return '' })
      console.error(detail.slice(0, 750))
    }
    throw error
  } finally {
    await browser.close()
  }
}
runSuite().catch(function (error) { console.error(error); process.exitCode = 1 })
