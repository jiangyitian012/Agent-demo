import type { PageQueryParams } from './api'

export type StoreCategory = 'VECTOR' | 'SEARCH' | 'OBJECT'
export type StoreInstanceStatus = 'ACTIVE' | 'INACTIVE'

export interface StoreInstance {
  instanceId?: number
  instanceCode?: string
  instanceName?: string
  category?: StoreCategory | string
  backendType?: string
  endpoint?: string
  hasAuth?: boolean
  extraConfig?: Record<string, unknown> | null
  isDefault?: boolean
  status?: StoreInstanceStatus | string
  createdAt?: string
  updatedAt?: string
}

export interface StoreInstanceQueryParams extends PageQueryParams {
  category?: string
  keyword?: string
  backendType?: string
  status?: string
}

export interface StoreInstancePayload {
  instanceCode?: string
  instanceName: string
  category?: string
  backendType: string
  endpoint: string
  authConfigRef?: string
  extraConfig?: Record<string, unknown>
  isDefault?: boolean
  status?: StoreInstanceStatus | string
}

export interface StoreInstanceTestPayload {
  backendType: string
  endpoint: string
  authConfigRef?: string
  extraConfig?: Record<string, unknown>
}

export interface StoreInstanceTestResult {
  success?: boolean
  message?: string
  latencyMs?: number
}

export type ResourceBizType = 'GENERAL' | 'DOCUMENT' | 'AVATAR'

export interface AicResource {
  resourceId?: number
  storageKey?: string
  originalName?: string
  fileSize?: number
  mimeType?: string
  storageType?: string
  bizType?: string
  bizId?: string | number
  createdAt?: string
}

export interface ResourcePageParams extends PageQueryParams {
  bizType?: string
  keyword?: string
}
