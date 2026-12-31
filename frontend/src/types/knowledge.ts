import type { PageQueryParams } from './api'

export type KnowledgeStatus = 'DRAFT' | 'ACTIVE' | 'INACTIVE'
export type KnowledgeDocumentStatus = 'DRAFT' | 'PUBLISHED' | 'OFFLINE'
export type KnowledgePublishStatus = 'DRAFT' | 'PUBLISHED' | 'OFFLINE'

export interface KnowledgeBase {
  knowledgeId?: number
  knowledgeCode?: string
  knowledgeName?: string
  description?: string
  businessScope?: string
  embeddingModelConfigId?: number
  rerankModelConfigId?: number
  vectorCollection?: string
  vectorInstanceId?: number
  chunkStrategy?: string
  status?: KnowledgeStatus | string
  remark?: string
  documentCount?: number
  activeAgentCount?: number
  createdAt?: string
  updatedAt?: string
}

export interface KnowledgeQueryParams extends PageQueryParams {
  keyword?: string
  knowledgeCode?: string
  knowledgeName?: string
  businessScope?: string
  status?: string
}

export interface KnowledgePayload {
  knowledgeCode?: string
  knowledgeName: string
  description?: string
  businessScope?: string
  embeddingModelConfigId?: number
  rerankModelConfigId?: number
  vectorInstanceId?: number
  chunkStrategy?: string
  status?: string
  remark?: string
}

export interface KnowledgeStatusPayload {
  status: string
}

export interface KnowledgeDocument {
  documentId?: number
  knowledgeId?: number
  documentCode?: string
  title?: string
  sourceType?: string
  sourceUri?: string
  language?: string
  status?: KnowledgeDocumentStatus | string
  currentVersionId?: number
  chunkCount?: number
  contentHash?: string
  metadataJson?: string
  tags?: string[]
  remark?: string
  createdAt?: string
  updatedAt?: string
}

export interface KnowledgeDocumentQueryParams extends PageQueryParams {
  knowledgeId?: number
  documentCode?: string
  title?: string
  status?: string
}

export interface KnowledgeDocumentPayload {
  knowledgeId?: number
  documentCode?: string
  title: string
  sourceType?: string
  sourceUri?: string
  language?: string
  status?: string
  contentHash?: string
  metadataJson?: string
  tags?: string[]
  remark?: string
}

export interface KnowledgeVersion {
  versionId?: number
  documentId?: number
  versionNo?: string
  sourceHash?: string
  parserVersion?: string
  chunkStrategy?: string
  chunkCount?: number
  auditStatus?: string
  publishStatus?: KnowledgePublishStatus | string
  desiredStatus?: string
  effectiveVectorStatus?: string
  desiredVectorRevision?: number
  effectiveVectorRevision?: number
  effectiveAt?: string
  expireAt?: string
  submittedBy?: number
  reviewedBy?: number
  reviewComment?: string
  metadataJson?: string
  createdAt?: string
  updatedAt?: string
}

export interface KnowledgeVersionActionPayload {
  operationId?: string
  reason?: string
  reviewComment?: string
  effectiveAt?: string
  expireAt?: string
  rollbackFromVersion?: string
}

export interface KnowledgeChunk {
  chunkId?: number
  documentVersionId?: number
  chunkCode?: string
  chunkNo?: number
  chunkText?: string
  contentHash?: string
  tokenCount?: number
  vectorStatus?: string
  metadataJson?: string
  createdAt?: string
  updatedAt?: string
}

export interface KnowledgeDocumentChunkPreviewResult {
  fileName?: string
  chunkCount?: number
  chunks?: KnowledgeChunk[]
  chunkSamples?: KnowledgeChunk[]
  previewToken?: string
  expiresAtEpochMs?: number
  textSummary?: string
  estTokensRough?: number
  contentBuffered?: boolean
  unitCount?: number
  unitStart?: number
  unitSamples?: KnowledgeUnitPreview[]
  reviewCount?: number
  recommendedStrategy?: string
  recommendation?: string
  sourceAvailable?: boolean
}

/** 上传预览中的完整条目，来源页使用 PDF 物理页码。 */
export interface KnowledgeUnitPreview {
  unitNo: number
  unitKey: string
  title: string
  content: string
  sourcePages: number[]
  needsReview: boolean
  chunkCount: number
}

export interface KnowledgeDocumentResourcePreviewPayload {
  title?: string
  documentCode?: string
  language?: string
  chunkStrategy?: string
  resourceId: number
  parseMode?: string
  ocrConfigId?: number
  knowledgeId?: number
  maxChunkLength: number
  overlapLength: number
  normalizeWhitespace: boolean
  removeUrlAndEmail: boolean
}

export interface KnowledgeDocumentUploadResult {
  document?: KnowledgeDocument
  version?: KnowledgeVersion
  chunkCount?: number
  chunks?: KnowledgeChunk[]
}

export interface KnowledgeRecallPayload {
  knowledgeId?: number
  knowledgeIds?: number[]
  agentId?: string
  requestId?: string
  queryText: string
  topK?: number
  candidateK?: number
  caller?: string
  recallMode?: string
  allowSqlFallback?: boolean
}

export interface KnowledgeRecallHit {
  /** 来源页码归属完整条目。 */
  sourcePages?: number[]
  unitTitle?: string
  matchedQuoteText?: string
  /** 只在问答时提供，空字符串表示该条未进入模型上下文。 */
  modelQuoteText?: string
  knowledgeId?: number
  documentId?: number
  documentCode?: string
  versionNo?: string
  versionId?: number
  chunkId?: number
  chunkCode?: string
  title?: string
  sourceUri?: string
  quoteText?: string
  score?: number
  metadataJson?: string
}

export interface KnowledgeRecallResult {
  requestId?: string
  auditId?: number
  hitCount?: number
  resultStatus?: string
  recallMode?: string
  degradeReason?: string
  latencyMs?: number
  hits?: KnowledgeRecallHit[]
  /** 各检索阶段耗时（毫秒），后端暂未返回，需防御性渲染 */
  stageMetrics?: Record<string, number>
}

export interface KnowledgeRecallAudit {
  id?: number
  knowledgeId?: number
  agentId?: string
  requestId?: string
  queryText?: string
  topK?: number
  hitCount?: number
  matchedChunkIds?: string
  latencyMs?: number
  resultStatus?: string
  recallMode?: string
  degradeReason?: string
  createdAt?: string
  updatedAt?: string
}

export interface KnowledgeQaPayload {
  modelConfigId: number
  target: string
  knowledgeId: number
  question: string
  topK?: number
}

export type KnowledgeQaHit = KnowledgeRecallHit

export interface KnowledgeQaTokenUsage {
  promptTokens?: number
  completionTokens?: number
  totalTokens?: number
}

export interface KnowledgeQaResponse {
  answer?: string
  hits?: KnowledgeQaHit[]
  latencyMs?: number
  tokenUsage?: KnowledgeQaTokenUsage
}

export interface KnowledgeChunkSearchParams extends PageQueryParams {
  knowledgeId: number
  keyword: string
}

export interface KnowledgeChunkSearchResult {
  list?: KnowledgeChunk[]
  total?: number
}

/** 知识文件的上传限制：上限配置在服务端，上传前按它校验和提示 */
export interface KnowledgeUploadPolicy {
  asyncPreview?: boolean
  maxFileBytes: number
  maxFileLabel: string
}
