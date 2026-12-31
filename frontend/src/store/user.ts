/** 菜单仅用于展示；实际权限仍以服务端会话校验为准。 */
export function useUserStore() {
  return { hasPermission: function (permission: string) {
    let granted: string[] = []
    try { granted = JSON.parse(sessionStorage.getItem('aic4j:permissions') || '[]') } catch { return false }
    if (permission === 'ai:memory-library:api:manage') return granted.includes('tenant.memory.write')
    if (permission === 'ai:store-instance:api:list' || permission === 'ai:knowledge:api:audit') return granted.includes('tenant.knowledge.read')
    if (permission === 'ai:knowledge:api:qa') return granted.includes('tenant.knowledge.recall') && granted.includes('tenant.models.read')
    if (permission === 'ai:knowledge:api:recall') return granted.includes('tenant.knowledge.recall')
    if (permission.startsWith('ai:knowledge:api:')) return granted.includes('tenant.knowledge.write')
    return false
  } }
}
