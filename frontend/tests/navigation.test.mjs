import assert from 'node:assert/strict'
import test from 'node:test'
import { canOpen, landingPage, pageFromPath, sidebar } from '../src/shell/navigation.js'

/** 主体范围必须来自登录响应，不能将工作区或权限字符串单独作为身份。 */
test('平台账号切换工作区后仍不能操作租户业务', function () {
  const identity = { subjectTenantId: 0, workspaceTenantId: 8,
    permissions: ['menu.platform.roles', 'menu.tenant.graph', 'menu.tenant.agents'] }
  assert.equal(canOpen(identity, 'agents'), false)
  assert.equal(landingPage(identity, 'graph'), 'roles')
})

test('工具入口不能越过智能体菜单限制', function () {
  const identity = { subjectTenantId: 8, permissions: ['menu.tenant.tools', 'tenant.tools.bind'] }
  assert.equal(canOpen(identity, 'agents'), false)
  assert.equal(landingPage(identity, 'agents'), 'tools')
})

test('仅授权文档时显示顶栏入口，禁止跳转到记忆库', function () {
  const identity = { subjectTenantId: 8, permissions: ['menu.tenant.docs'] }
  assert.deepEqual(sidebar(identity), [])
  assert.equal(landingPage(identity, pageFromPath('/development/memory')), 'docs')
  assert.equal(pageFromPath('/docs'), 'docs')
  assert.equal(pageFromPath('/unknown'), null)
})

test('未登录、异常权限格式和无权限时不开放业务页面', function () {
  assert.equal(landingPage(null, 'graph'), 'none')
  assert.equal(landingPage({ permissions: ['menu.tenant.graph'] }, 'graph'), 'none')
  assert.equal(landingPage({ subjectTenantId: 1, permissions: 'menu.tenant.graph' }, 'graph'), 'none')
  assert.equal(landingPage({ subjectTenantId: 1, permissions: [] }, 'graph'), 'none')
})

test('侧栏按产品顺序显示，已授权的记忆库直达地址优先', function () {
  const identity = { subjectTenantId: 1, permissions: ['menu.tenant.memory', 'menu.tenant.models'] }
  assert.equal(landingPage(identity, 'graph'), 'models')
  assert.equal(landingPage(identity, pageFromPath('/development/memory')), 'memory-libraries')
})
