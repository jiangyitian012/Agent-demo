import { http } from './request'
/** 文件资源和向量实例由本项目的服务维护。 */
export function queryStoreInstances(type: string) { return http.get<any[]>('/knowledge/storage/instances', { type }) }
export function queryResourcePage(params: Record<string, unknown>) { return http.getPage<any>('/knowledge/storage/resources', params) }
