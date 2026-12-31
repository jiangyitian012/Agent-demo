/**
 * 工作区导航回归。只加载本地构建文件，通过拦截请求模拟账号和退出，不触碰真实会话。
 * 构建后指定 CHROME_PATH 并执行 node tests/workspace-navigation.cjs。
 */
const { chromium } = require('playwright')
const assert = require('node:assert/strict')
const path = require('node:path')
const base = path.resolve(__dirname, '../dist')
const tenant = {
  userId: 7, username: 'ailanggraph', workspaceName: 'aiLanggraph', workspaceTenantId: 1,
  subjectTenantId: 1, role: 'TENANT_ADMIN', csrfToken: 'test-only',
  permissions: ['menu.tenant.docs', 'menu.tenant.graph', 'menu.tenant.models', 'menu.tenant.agents',
    'menu.tenant.tools', 'menu.tenant.skills', 'menu.tenant.prompts', 'menu.tenant.knowledge',
    'menu.tenant.memory', 'menu.tenant.members', 'menu.tenant.roles', 'tenant.members.write', 'tenant.roles.read', 'tenant.roles.write']
}

// 只模拟读取和弹窗，测试不提交成员、权限或迁移操作。
const grants = [
  { group: '知识库', label: '查看知识库', code: 'tenant.knowledge.read', kind: 'API', enabled: true },
  { group: '知识库', label: '知识库', code: 'menu.tenant.knowledge', kind: 'MENU', enabled: true }
]
const admin = {
  '/api/members': [{ id: 7, username: 'ailanggraph', role: 'TENANT_ADMIN', enabled: true },
    { id: 9, username: 'editor', role: 'TENANT_MEMBER', enabled: true }],
  '/api/members/9/roles': [11],
  '/api/roles': [{ id: 11, name: '知识管理员', description: '维护知识文档与检索设置' }],
  '/api/roles/catalog': grants,
  '/api/roles/11/permissions': { codes: [grants[0].code] },
  '/api/platform/tenants': [{ id: 1, name: '样例工作区', code: 'demo', enabled: true }],
  '/api/platform/tenants/1/permissions': { codes: [], catalog: grants },
  '/api/platform/permissions': grants,
  '/api/platform/memory-migrations/legacy': { total: 1, list: [
    { entryId: 1, libraryName: '测试库', sourceEntity: 'demo', type: 'FACT', status: 'ACTIVE', content: '模拟条目' }
  ] }
}

async function run() {
  const browser = await chromium.launch({ headless: true, executablePath: process.env.CHROME_PATH || undefined })
  try {
    const page = await browser.newPage({ viewport: { width: 1600, height: 920 }, serviceWorkers: 'block' })
    page.setDefaultTimeout(5000)
    const errors = []
    let identity = tenant
    let loggedOut = false
    page.on('pageerror', function (error) { errors.push(error.message) })
    await page.route('**/*', async function (route) {
      const req = route.request()
      const url = new URL(req.url())
      const resource = url.pathname
      if (url.origin === 'http://127.0.0.1:18791') {
        if (resource === '/api/auth/session') return route.fulfill({ json: identity })
        if (resource === '/api/auth/logout' && req.method() === 'POST') {
          loggedOut = req.headers()['x-aic4j-csrf'] === identity.csrfToken
          return route.fulfill({ status: 204 })
        }
        if (req.method() === 'GET' && Object.hasOwn(admin, resource)) return route.fulfill({ json: admin[resource] })
        if (resource === '/api/catalog/prompts') return route.fulfill({ json: [] })
        if (resource === '/' || resource.startsWith('/assets/')) {
          return route.fulfill({ path: path.join(base, resource === '/' ? 'index.html' : resource.slice(1)) })
        }
      }
      errors.push(resource)
      return route.abort()
    })
    async function preview(name) {
      if (process.env.AIC4J_TEST_PREVIEWS) {
        await page.screenshot({ animations: 'disabled', path: path.join(process.env.AIC4J_TEST_PREVIEWS, name + '.png') })
      }
    }
    function button(name) { return page.getByRole('button', { name, exact: true }) }
    const account = page.locator('.account-toggle')
    const menu = page.locator('#account-actions')
    await page.goto('http://127.0.0.1:18791/#/docs')
    await page.locator('#overview').waitFor()
    assert.deepEqual(await page.locator('.side-label').allTextContents(), ['AI 开发', '数据资源', '组织与权限'])
    assert.equal(await page.locator('.side-link .side-icon').count(), 9)
    assert.equal(await page.locator('.account-name').innerText(), '租户管理员')
    await preview('workspace')
    await account.click()
    await menu.waitFor()
    assert.match(await menu.innerText(), /ailanggraph/)
    await preview('account')
    await page.keyboard.press('Escape')
    assert.equal(await account.getAttribute('aria-expanded'), 'false')
    await page.keyboard.press('Enter')
    await page.keyboard.press('Tab')
    assert.equal(await button('修改密码').evaluate(function (node) { return node === document.activeElement }), true)
    await button('修改密码').click()
    await page.locator('.password-screen').waitFor()
    await button('取消').click()
    await account.click()
    await page.locator('.location').click()
    assert.equal(await menu.isVisible(), false)

    // 同一份授权菜单在桌面、抽屉间切换，不能留下遮罩或丢失选中状态。
    await page.setViewportSize({ width: 390, height: 844 })
    await button('打开导航').click()
    await page.locator('dialog.sidebar[open]').waitFor()
    await preview('drawer')
    await page.keyboard.press('Escape')
    await button('打开导航').click()
    await button('提示词模板').click()
    await page.locator('dialog.sidebar[open]').waitFor({ state: 'hidden' })
    await button('打开导航').click()
    await page.setViewportSize({ width: 1440, height: 920 })
    await page.locator('aside.sidebar').waitFor()
    assert.equal(await page.locator('.side-link[aria-current=page]').innerText(), '提示词模板')
    await preview('selected')
    await button('使用文档').click()
    await page.locator('#overview').waitFor()
    console.log('PASS 租户分组、桌面选中、账号菜单键盘交互、改密取消、移动抽屉和横竖屏切换')

    async function management(name, text) {
      await page.locator('.sidebar').getByRole('button', { name, exact: true }).click()
      await page.locator('.management tbody').getByText(text, { exact: true }).first().waitFor()
      for (const width of [1440, 390]) {
        await page.setViewportSize({ width, height: 910 })
        assert.ok(await page.evaluate(function () {
          return document.documentElement.scrollWidth <= window.innerWidth
        }), name + ' 不应发生页面横向溢出 ' + width)
        await preview('admin-' + name + '-' + width)
      }
      await page.setViewportSize({ width: 1440, height: 910 })
    }
    await management('成员管理', 'editor')
    await button('分配角色').click()
    await page.locator('.role-option').waitFor()
    await button('取消').click()
    await management('角色管理', '知识管理员')
    await button('权限').click()
    await page.locator('.grant-options').waitFor()
    await preview('grants')
    assert.equal(await page.locator('.grant-options :checked').count(), 1)
    await button('关闭').click()
    await button('使用文档').click()
    await page.locator('#overview').waitFor()
    identity = { ...tenant, subjectTenantId: 0, role: 'PLATFORM_ADMIN', username: 'platform-owner',
      permissions: ['menu.platform.docs', 'menu.platform.tenants', 'menu.platform.permissions', 'menu.tenant.models',
        'menu.platform.migration', 'platform.tenants.write', 'platform.tenants.grant', 'platform.permissions.write'] }
    await page.reload()
    await page.locator('#overview').waitFor()
    assert.deepEqual(await page.locator('.side-link').allTextContents(), ['租户管理', '权限目录', '历史记忆归属'])
    await management('租户管理', '样例工作区')
    await button('权限上限').click()
    await page.locator('.grant-options').waitFor()
    await button('关闭').click()
    await management('权限目录', '查看知识库')
    await management('历史记忆归属', '模拟条目')
    await button('使用文档').click()
    await page.locator('#overview').waitFor()
    console.log('PASS 成员、角色、租户、权限目录和历史记忆管理，桌面与窄屏显示、授权弹窗')
    assert.equal(await page.locator('.account-name').innerText(), 'platform-owner')
    identity = { ...tenant, username: 'example'.repeat(10), workspaceName: '很长的工作区名称'.repeat(9), permissions: ['menu.tenant.docs'] }
    await page.reload()
    await page.locator('#overview').waitFor()
    assert.equal(await page.locator('.sidebar').count(), 0)
    for (const width of [1366, 1024, 768, 390, 320]) {
      await page.setViewportSize({ width, height: 844 })
      await account.click()
      await menu.waitFor()
      assert.ok(await page.evaluate(function () {
        const rect = document.querySelector('#account-actions').getBoundingClientRect()
        const bar = document.querySelector('.topbar')
        return rect.left >= 0 && rect.right <= innerWidth && bar.scrollWidth <= bar.clientWidth
      }), '顶栏或账号浮层越界 ' + width)
      await page.keyboard.press('Escape')
    }
    await account.click()
    await button('退出登录').click()
    await page.locator('.login-submit').waitFor()
    assert.equal(loggedOut, true)
    assert.deepEqual(errors, [])
    console.log('PASS 平台权限、仅文档账号、超长名称适配与模拟退出')
  } finally {
    await browser.close()
  }
}
run().catch(function (error) { console.error(error); process.exitCode = 1 })
