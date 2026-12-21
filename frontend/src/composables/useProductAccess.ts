import { useUserStore } from '../store/user'
/** 按当前角色展示菜单；服务端执行最终鉴权。 */
export function useProductAccess() { return function (permission: string) { return useUserStore().hasPermission(permission) } }
