/**
 * 控制台入口清单。每一项分别声明租户与平台授权码，文档只从顶栏进入。
 * 菜单可见性服务于导航，接口及数据访问仍由服务端独立授权。
 */
const pages = [
  { id: 'graph', name: '图流程调试', tenant: 'graph', hidden: true },
  { id: 'models', group: 'AI 开发', name: '模型配置', tenant: 'models' },
  { id: 'agents', group: 'AI 开发', name: '智能体开发', tenant: 'agents' },
  { id: 'tools', group: 'AI 开发', name: 'MCP 与工具', tenant: 'tools' },
  { id: 'skills', group: 'AI 开发', name: '技能库', tenant: 'skills' },
  { id: 'prompts', group: 'AI 开发', name: '提示词模板', tenant: 'prompts' },
  { id: 'knowledge', group: '数据资源', name: '知识库', tenant: 'knowledge' },
  { id: 'memory-libraries', group: '数据资源', name: '记忆库', tenant: 'memory' },
  { id: 'tenants', group: '平台管理', name: '租户管理', platform: 'tenants' },
  { id: 'members', group: '组织与权限', name: '成员管理', tenant: 'members', platform: 'members' },
  { id: 'roles', group: '组织与权限', name: '角色管理', tenant: 'roles', platform: 'roles' },
  { id: 'permissions', group: '组织与权限', name: '权限目录', platform: 'permissions' },
  { id: 'migration', group: '数据管理', name: '历史记忆归属', platform: 'migration' },
  { id: 'docs', name: '使用文档', tenant: 'docs', platform: 'docs', hidden: true }
]

/** 路由只解析允许直达的页面，章节锚点由页面自身处理。 */
export function pageFromPath(path) {
  if (path === '/docs/debug') return 'graph'
  if (path === '/docs') return 'docs'
  if (path === '/development/memory') return 'memory-libraries'
  return null
}

/** 未知页面和无权限占位页使用统一的面包屑。 */
export function pageTitle(id) {
  return pages.find(function (page) { return page.id === id })?.name || '工作空间'
}

/** 使用登录主体判断管理范围，切换工作区不会赋予平台账号租户菜单。 */
export function canOpen(identity, id) {
  if (!Number.isSafeInteger(identity?.subjectTenantId) || identity.subjectTenantId < 0) return false
  if (!Array.isArray(identity.permissions)) return false
  const page = pages.find(function (item) { return item.id === id })
  const scope = identity.subjectTenantId === 0 ? 'platform' : 'tenant'
  const code = page?.[scope]
  return Boolean(code) && identity.permissions.includes('menu.' + scope + '.' + code)
}

/** 调试指南和在线调试共用权限判断。只有文档权限时可阅读示例，不能加载调试会话。 */
export function canRunGraph(identity) {
  if (!canOpen(identity, 'graph')) return false
  const required = ['tenant.graph.run', 'tenant.agents.read', 'tenant.knowledge.read', 'tenant.memory.read']
  return required.every(function (permission) { return identity.permissions.includes(permission) })
}

/** 侧栏顺序按业务入口排列，避免角色权限数组顺序影响首屏。 */
export function sidebar(identity) {
  return pages.filter(function (page) { return !page.hidden && canOpen(identity, page.id) })
}

/** 会话恢复后重新检查旧地址。只有文档权限时允许直接阅读文档。 */
export function landingPage(identity, preferred) {
  if (canOpen(identity, preferred)) return preferred
  const first = sidebar(identity)[0]
  if (first) return first.id
  if (canOpen(identity, 'docs')) return 'docs'
  // 兼容旧角色只分配了图调试菜单的情况，不因此授予其他文档访问权。
  return canOpen(identity, 'graph') ? 'graph' : 'none'
}
