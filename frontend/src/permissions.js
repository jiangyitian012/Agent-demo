/** 前端仅根据会话权限控制展示，实际授权由服务端执行。 */
export function hasPermission(code) {
  try { return JSON.parse(sessionStorage.getItem('aic4j:permissions') || '[]').includes(code) } catch (error) { return false }
}
