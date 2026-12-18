/** 本机独立控制台不接入旧项目的租户和权限服务。 */
export function useUserStore() {
  return { hasPermission: function (_permission: string) { return true } }
}
