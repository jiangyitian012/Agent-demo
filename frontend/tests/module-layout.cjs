/**
 * 各业务模块的桌面、手机布局验收。仅允许读取构建资源及测试内存数据。
 * 构建后可通过 AIC4J_TEST_PREVIEWS 指定已存在的截图目录。
 */
const { chromium } = require('playwright')
const assert = require('node:assert/strict')
const path = require('node:path')
const origin = 'http://127.0.0.1:18791'
const sampleTime = '2026-12-18T13:45:00'
const permissions = ['tenant.graph.run', 'tenant.tools.bind', 'menu.tenant.docs']
for (const key of ['models', 'agents', 'prompts', 'tools', 'skills', 'knowledge', 'memory']) {
  permissions.push('menu.tenant.' + key, 'tenant.' + key + '.read', 'tenant.' + key + '.write')
}
const knowledge = [
  { id: 5, name: '智能体开发手册', description: '平台架构与智能体调试指南' },
  { id: 6, name: '研究资料', description: '检索与生成相关文档' },
  { id: 7, name: 'AI Agent 设计与工程实践', description: '工程案例' },
  { id: 8, name: '智能体入门知识库', description: '快速入门' },
  { id: 9, name: '川菜大全', description: '川菜食谱' },
  { id: 10, name: '通用分片验收 · 原书', description: '文档分片样例' }
]
const memory = [
  { id: 2, name: '学习偏好', description: '记录用户偏好的回答方式和语言' },
  { id: 3, name: '项目进度', description: '记录用户确认的关键里程碑' }
]
const prompts = [
  { id: 1, name: '通用助手', content: '优先根据用户提供的上下文回答问题，信息不足时主动询问。' },
  { id: 2, name: '资料整理', content: '按主题提炼资料中的关键结论，并标出每条结论的来源。' }
]
const model = { provider: 'DEEPSEEK', model: 'deepseek-flash' }
const data = {
  '/auth/session': { userId: 7, role: 'TENANT_ADMIN', workspaceTenantId: 1, subjectTenantId: 1, username: '演示账号', workspaceName: '演示工作区', permissions },
  '/models/providers': [{ code: 'DEEPSEEK', name: 'DeepSeek', engine: 'DIRECT', engines: ['DIRECT'] }, { code: 'BAILIAN', name: '百炼', engine: 'SPRING_AI', engines: ['SPRING_AI'] }],
  '/model-configs': [
    { id: 1, ...model, name: '通用对话', engine: 'DIRECT', enabled: true, ready: true, timeoutSeconds: 60, keyConfigured: true, toolsEnabled: true },
    { id: 2, name: '文档问答', model: 'qwen-plus', provider: 'BAILIAN', engine: 'SPRING_AI', enabled: true, timeoutSeconds: 90 }
  ],
  '/retrieval-models': [
    { id: 4, name: '文档向量化', model: 'text-embedding-v4', provider: 'BAILIAN', modelType: 'EMBEDDING', dimension: 1024, ready: true },
    { id: 5, name: '候选重排', model: 'gte-rerank-v2', provider: 'BAILIAN', modelType: 'RERANK', ready: true }
  ],
  '/retrieval-models/vector-store': { name: '本地 Milvus', baseUrl: 'http://127.0.0.1:19530' },
  '/tool-models': [{ id: 4, name: '语音识别', capability: 'ASR', provider: 'DEEPSEEK', ready: true }],
  '/tool-servers': [{
    id: 1, name: '日程助手', protocol: 'MCP_HTTP', endpointUrl: 'https://calendar.example.invalid/mcp', authType: 'BEARER',
    enabled: true, credentialReady: true, authConfigured: true, ready: true, verifyStatus: 'PASSED', verifiedAt: sampleTime, revision: 1, bindingCount: 1,
    tools: [
      { name: 'search_calendar', description: '按关键词查询现有日程', enabled: true },
      { name: 'create_event', description: '根据标题和时间创建日程', enabled: false }
    ]
  }],
  '/skills': [{ id: 7, name: '文档摘要', code: 'summarize-doc', category: '知识处理', enabled: true, description: '提取资料中的关键结论和出处' }],
  '/catalog/prompts': prompts, '/catalog/knowledge': knowledge, '/catalog/memory-libraries': memory,
  '/catalog/agents': [
    { id: 7, ...model, name: '智能助手', description: '结合知识库与历史偏好回答问题', promptId: 1, knowledgeId: 5, memoryLibraryId: 2 },
    { id: 8, ...model, name: '文档助手', description: '归纳资料并标注出处', promptId: 2, knowledgeId: 6 }
  ],
  '/agents/7/options': { reviewMode: 'EVIDENCE', historyTurns: 6, voiceMode: 'TEXT' },
  '/agents/7/plugins': [], '/agents/7/skills': [], '/memory-libraries/agents/7/mounts': [],
  '/memory-libraries': { total: memory.length, items: memory.map(function (item) {
    return { ...item, libraryId: String(item.id), createdAt: sampleTime }
  }) },
  '/knowledge': { total: knowledge.length, list: knowledge.map(function (item) {
    return { knowledgeId: item.id, knowledgeName: item.name, knowledgeCode: 'KB-00' + item.id, description: item.description,
      documentCount: 12, activeAgentCount: 1, status: 'ACTIVE', businessScope: '通用', updatedAt: sampleTime }
  }) }
}

async function run() {
  const browser = await chromium.launch({ headless: true, executablePath: process.env.CHROME_PATH || undefined })
  try {
    const errors = []
    const page = await browser.newPage({ serviceWorkers: 'block' })
    page.setDefaultTimeout(6500)
    page.on('pageerror', function (error) { errors.push(error.message) })
    await page.route('**/*', async function (route) {
      const req = route.request()
      const url = new URL(req.url())
      const resource = url.pathname
      if (req.method() === 'GET' && url.origin === origin) {
        if (resource.startsWith('/api/') && Object.hasOwn(data, resource.slice(4))) {
          return route.fulfill({ json: data[resource.slice(4)] })
        }
        if (resource === '/' || resource.startsWith('/assets/')) {
          return route.fulfill({ path: path.join(__dirname, '../dist', resource === '/' ? 'index.html' : resource.slice(1)) })
        }
      }
      errors.push(req.method() + ' ' + resource)
      return route.abort()
    })
    async function check(name, width) {
      await page.mouse.move(0, 0)
      const extra = await page.evaluate(async function () {
        await document.fonts.ready
        window.scrollTo(0, 0)
        return document.documentElement.scrollWidth - window.innerWidth
      })
      if (extra > 0) errors.push(name + ' ' + width + 'px 页面溢出 ' + extra + 'px')
      if (process.env.AIC4J_TEST_PREVIEWS) {
        await page.screenshot({ animations: 'disabled', path: path.join(process.env.AIC4J_TEST_PREVIEWS, 'module-' + name + '-' + width + '.png') })
      }
    }
    // 弹层绘制在顶层，必须连同页面一起截取，单独截取表单元素会漏掉选项。
    async function preview(name, width) {
      if (!process.env.AIC4J_TEST_PREVIEWS) return
      await page.screenshot({ animations: 'disabled', path: path.join(process.env.AIC4J_TEST_PREVIEWS, 'select-' + name + '-' + width + '.png') })
    }
    const supportsPicker = await page.evaluate(function () {
      return CSS.supports('(appearance: base-select) and selector(select::picker(select))') && CSS.supports('selector(select:open)')
    })
    async function openPicker(field) {
      await field.evaluate(function (item) { item.scrollIntoView({ block: 'center' }) })
      await field.click()
      await page.locator('select:open').waitFor()
      assert.equal(await field.evaluate(function (item) { return getComputedStyle(item, '::picker(select)').appearance }), 'base-select')
    }
    for (const width of [1600, 390]) {
      await page.setViewportSize({ width, height: width === 390 ? 844 : 930 })
      await page.goto(origin + '/')
      for (const [name, label, sample] of [
        ['models', '模型配置', '通用对话'], ['tools', 'MCP 与工具', '日程助手'],
        ['skills', '技能库', '文档摘要'], ['knowledge', '知识库', '智能体开发手册'],
        ['memory', '记忆库', '学习偏好'], ['prompts', '提示词模板', '通用助手'],
        ['agents', '智能体开发', '智能助手']
      ]) {
        if (width === 390) await page.getByRole('button', { name: '打开导航' }).click()
        await page.locator('.sidebar .side-link').filter({ hasText: label }).click()
        await page.locator('.main').getByText(sample, { exact: true }).first().waitFor()
        await check(name, width)
        if (name === 'models' && supportsPicker) {
          // 确认 Esc 只关闭选项列表，并保留弹窗中当前服务商。
          await page.getByRole('button', { name: '＋ 添加模型' }).click()
          const provider = page.locator('#model-provider')
          await openPicker(provider)
          await preview('provider', width)
          await page.keyboard.press('Escape')
          await page.locator('select:open').waitFor({ state: 'detached' })
          assert.equal(await provider.inputValue(), 'DEEPSEEK')
          await page.keyboard.press('Escape')
          await provider.waitFor({ state: 'detached' })
        }
        if (name === 'tools' && supportsPicker) {
          // 长列表用 End 到达末尾，选项应滚入可视范围。取消后不应用模板。
          for (const [button, selector] of [['＋ 添加服务', '#preset'], ['工具模板', 'select[aria-label="选择模板场景"]']]) {
            await page.getByRole('button', { name: button, exact: true }).click()
            const menu = page.locator(selector)
            const initial = await menu.inputValue()
            await openPicker(menu)
            await page.keyboard.press('End')
            const last = menu.locator('option').last()
            await last.waitFor()
            assert.ok(await last.evaluate(function (option) {
              const rect = option.getBoundingClientRect()
              return option.matches(':focus') && rect.bottom <= window.innerHeight && rect.top >= 0
            }), '长列表末项应取得焦点且位于视窗内')
            await preview(selector === '#preset' ? 'tools' : 'templates', width)
            await page.keyboard.press('Escape')
            assert.equal(await menu.inputValue(), initial)
            await page.keyboard.press('Escape')
            await menu.waitFor({ state: 'detached' })
          }
        }
        if (name === 'knowledge') {
          const filter = page.locator('.knowledge-toolbar .toolbar-select')
          await filter.click()
          const popup = page.locator('.ant-select-dropdown:visible')
          const selected = popup.locator('.ant-select-item-option-selected')
          await selected.waitFor()
          assert.equal(await selected.innerText(), '全部状态')
          await popup.locator('.ant-select-item-option').nth(1).hover()
          await preview('filter', width)
          await page.keyboard.press('Escape')
          await popup.waitFor({ state: 'hidden' })
        }
      }
      await page.getByRole('button', { name: '配置', exact: true }).first().click()
      await page.locator('#review-mode').waitFor()
      await page.locator('.agent-workbench').getByText(prompts[0].content, { exact: true }).waitFor()
      await check('agent-config', width)
      if (supportsPicker) {
        const field = page.locator('#agent-knowledge')
        await openPicker(field)
        await preview('knowledge', width)
        await page.keyboard.press('ArrowDown')
        await page.keyboard.press('Enter')
        assert.equal(await field.inputValue(), '6')
        await openPicker(field)
        await page.keyboard.press('Home')
        await page.keyboard.press('Enter')
        assert.equal(await field.evaluate(function (item) { return item.selectedIndex }), 0)
        // 极长的资源名在选项内换行，不应把下拉面板撑到旁边的调试区域。
        const last = field.locator('option').last()
        await last.evaluate(function (option) { option.textContent = '知识库文档与接口说明'.repeat(20) })
        await openPicker(field)
        const bounds = await field.boundingBox()
        const item = await last.boundingBox()
        assert.ok(item.x >= bounds.x && item.x + item.width <= bounds.x + bounds.width + 1)
        await page.keyboard.press('Escape')
        console.log('已验证模型与工具弹窗、长列表和知识库下拉选择', width, 'px')
      }
      console.log('已核对 7 个模块列表和智能体配置页', width, 'px')
    }
    assert.deepEqual(errors, [])
    console.log('PASS 全部页面宽度均在视窗内，未请求外部服务')
  } finally {
    await browser.close()
  }
}
run().catch(function (error) { console.error(error); process.exitCode = 1 })
