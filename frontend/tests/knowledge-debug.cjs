/**
 * 先执行 npm run build，再运行 node tests/knowledge-debug.cjs。
 * 所有请求均由浏览器内存拦截，避免访问真实模型、知识库和检索记录。
 */
const { chromium } = require('playwright')
const assert = require('node:assert/strict')
const path = require('node:path')
const calls = []
const permissions = ['menu.tenant.knowledge', 'tenant.knowledge.read', 'menu.tenant.docs', 'tenant.knowledge.recall', 'tenant.models.read']
const hit = { title: '换机手册', chunkId: 9, chunkCode: 'C09', score: 0.83, quoteText: 'E17 需要先检查备份。' }

function reply(request, resource) {
  if (resource === '/api/auth/session') return {
    userId: 6, username: '检索调试员', role: 'TENANT_MEMBER', subjectTenantId: 3,
    workspaceTenantId: 3, permissions, csrfToken: 'offline'
  }
  if (resource === '/api/knowledge') return { list: [{ knowledgeId: 42, knowledgeName: '测试资料', status: 'ACTIVE' }], total: 1 }
  if (resource === '/api/knowledge/recall' || resource === '/api/knowledge/qa') {
    const body = request.postDataJSON()
    calls.push(body)
    return { hits: [hit], hitCount: 1, recallMode: 'HYBRID', resultStatus: 'HIT', latencyMs: 12, answer: '请先检查备份。' }
  }
  if (resource === '/api/knowledge/recalls') {
    return { list: calls.map(function (item, id) {
      return { id, queryText: item.queryText || item.question, resultStatus: 'HIT', hitCount: 1, recallMode: 'HYBRID', latencyMs: 12 }
    }), total: calls.length }
  }
  if (resource.startsWith('/api/knowledge/')) return { list: [], total: 0 }
  return []
}

async function run() {
  const browser = await chromium.launch({ headless: true, executablePath: process.env.CHROME_PATH || undefined })
  const context = await browser.newContext({ viewport: { width: 1440, height: 920 }, serviceWorkers: 'block' })
  const page = await context.newPage()
  const errors = []
  page.setDefaultTimeout(8000)
  page.on('pageerror', function (error) { errors.push(error.message) })
  await page.route('**/*', async function (route) {
    const resource = new URL(route.request().url()).pathname
    if (resource.startsWith('/api/')) return route.fulfill({ json: reply(route.request(), resource) })
    if (resource !== '/' && !resource.startsWith('/assets/')) return route.fulfill({ status: 404 })
    return route.fulfill({ path: path.join(__dirname, '../dist', resource === '/' ? 'index.html' : resource.slice(1)) })
  })
  async function preview(name) {
    if (process.env.AIC4J_TEST_PREVIEWS) await page.screenshot({ path: path.join(process.env.AIC4J_TEST_PREVIEWS, name + '.png') })
  }
  function tab(name) { return page.getByRole('tab', { name, exact: true }) }
  const search = page.locator('.search-tab')
  const qa = page.locator('.qa-tab')
  const rerun = page.getByRole('button', { name: /重新执行上次检索/ })
  try {
    await page.goto('http://127.0.0.1:18791/#/knowledge')
    await page.locator('.knowledge-name-button').first().click()
    await tab('检索记录').click()
    assert.ok(await rerun.isDisabled())
    await tab('检索调试').click()
    await search.locator('.knowledge-help').getByText(/BM25/).waitFor()
    await search.locator('textarea').fill('换手机后提示 E17')
    await search.locator('input[role=spinbutton]').first().fill('30')
    await search.locator('input[role=spinbutton]').last().fill('4')
    await search.locator('.ant-checkbox-wrapper').click()
    await search.getByText('执行检索').click()
    await search.locator('.hit-card').waitFor()
    assert.equal(calls[0].candidateK, 30)
    assert.equal(calls[0].topK, 4)
    assert.equal(calls[0].allowSqlFallback, true)
    await preview('kb-search')
    // 修改草稿后重跑，必须使用上一次真实提交的问题与参数。
    await search.locator('textarea').fill('未提交的草稿')
    await search.locator('input[role=spinbutton]').last().fill('1')
    await tab('检索记录').click()
    await page.locator('.recall-tab .ant-table').getByText('换手机后提示 E17').waitFor()
    await preview('kb-history')
    await rerun.click()
    await search.locator('.hit-card').waitFor()
    assert.equal(calls.length, 2)
    assert.deepEqual(calls[1], calls[0])
    await tab('RAG 问答调试').click()
    await qa.locator('.knowledge-help').getByText(/3,500/).waitFor()
    await qa.locator('.qa-model').click()
    await page.locator('.ant-select-item-option-content').filter({ hasText: '本地演示' }).click()
    await qa.locator('textarea').fill('E17 怎么解决？')
    await qa.getByText('开始问答').click()
    await qa.locator('.qa-answer-text').getByText('请先检查备份。').waitFor()
    assert.equal(calls[2].topK, 5)
    assert.equal(calls[2].target, 'DEMO')
    await preview('kb-qa')
    await page.setViewportSize({ width: 390, height: 860 })
    // 窄屏下说明和流程图应在容器内换行。
    async function fits(element) {
      return element.scrollWidth <= element.clientWidth + 1
    }
    assert.ok(await qa.locator('.knowledge-help').evaluate(fits))
    await preview('kb-mobile')
    await qa.getByRole('link', { name: /查看检索原理/ }).click()
    await page.locator('#guide-knowledge .retrieval-guide').getByText(/RRF/).first().waitFor()
    assert.ok(await page.locator('.retrieval-guide').evaluate(fits))
    await preview('kb-guide')
    await page.getByRole('button', { name: '功能详解' }).click()
    await page.locator('#feature-reference-search').fill('检索调试')
    await page.locator('.feature-item').filter({ hasText: '51. 检索调试' }).getByText(/允许降级/).first().waitFor()
    await page.setViewportSize({ width: 1440, height: 920 })
    permissions.splice(2)
    await page.reload()
    await page.locator('.sidebar').getByText('知识库', { exact: true }).click()
    await page.locator('.knowledge-name-button').first().click()
    await tab('检索记录').click()
    assert.equal(await tab('检索调试').count(), 0)
    assert.equal(await tab('RAG 问答调试').count(), 0)
    assert.equal(await rerun.count(), 0)
    assert.equal(await page.getByText('查看检索原理').count(), 0)
    assert.deepEqual(errors, [])
    console.log('PASS 检索参数与重跑、问答选模、使用文档及只读权限')
  } catch (error) {
    await preview('kb-error')
    throw error
  } finally {
    await browser.close()
  }
}
run().catch(function (error) { console.error(error); process.exitCode = 1 })
