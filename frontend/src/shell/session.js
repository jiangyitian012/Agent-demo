import { sessionNamespace } from '../components/graph/flow.js'

/**
 * 按管理端登录身份保存会话相关值。图的断点按主体和工作区分开，
 * 更新身份时只切换所属标识，不清空其他账号的调试内容。
 */
export function saveIdentity(identity) {
  sessionStorage.setItem('aic4j:graph-owner', sessionNamespace(identity))
  sessionStorage.setItem('aic4j:csrf', identity.csrfToken)
  sessionStorage.setItem('aic4j:role', identity.role)
  sessionStorage.setItem('aic4j:permissions', JSON.stringify(identity.permissions || []))
}

/** 登出和鉴权失效都清理相同字段，浏览器内的其他应用不受影响。 */
export function clearIdentity() {
  for (const key of ['graph-owner', 'csrf', 'role', 'permissions']) {
    sessionStorage.removeItem('aic4j:' + key)
  }
}

/** 其他标签页收到信号后重新核实会话，通知内容只包含时间。 */
export function notifyIdentityChange() {
  localStorage.setItem('aic4j:identity-change', String(Date.now()))
}
