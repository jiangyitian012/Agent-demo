import { http } from './request';
import api from './api';
import type { KnowledgeBase, KnowledgeChunk, KnowledgeChunkSearchParams, KnowledgeDocument, KnowledgeDocumentPayload, KnowledgeDocumentQueryParams, KnowledgeDocumentChunkPreviewResult, KnowledgeDocumentResourcePreviewPayload, KnowledgeDocumentUploadResult, KnowledgePayload, KnowledgeQaPayload, KnowledgeQaResponse, KnowledgeQueryParams, KnowledgeRecallAudit, KnowledgeRecallPayload, KnowledgeRecallResult, KnowledgeVersionActionPayload, KnowledgeStatusPayload, KnowledgeUploadPolicy, KnowledgeVersion, } from '@/types/knowledge';
export function queryKnowledgeBases(params: KnowledgeQueryParams) {
    return http.getPage<KnowledgeBase>(api.knowledge.query, params);
}
export function createKnowledgeBase(data: KnowledgePayload) {
    return http.post<KnowledgeBase>(api.knowledge.query, data);
}
export function updateKnowledgeBase(knowledgeId: number, data: KnowledgePayload) {
    return http.put<KnowledgeBase>(`${api.knowledge.query}/${knowledgeId}`, data);
}
export function updateKnowledgeStatus(knowledgeId: number, data: KnowledgeStatusPayload) {
    return http.post<KnowledgeBase>(`${api.knowledge.query}/${knowledgeId}/status`, data);
}
export function deleteKnowledgeBase(knowledgeId: number) {
    return http.delete<boolean>(`${api.knowledge.query}/${knowledgeId}`);
}
export function queryKnowledgeDocuments(params: KnowledgeDocumentQueryParams) {
    return http.getPage<KnowledgeDocument>(api.knowledge.documents, params);
}
export function createKnowledgeDocument(data: KnowledgeDocumentPayload) {
    return http.post<KnowledgeDocument>(api.knowledge.documents, data);
}
export function previewKnowledgeDocumentUpload(data: FormData) {
    return http.postMultipart<KnowledgeDocumentChunkPreviewResult>(api.knowledge.uploadDocumentPreview, data);
}
export function previewKnowledgeDocumentFromResource(data: KnowledgeDocumentResourcePreviewPayload) {
    return http.post<KnowledgeDocumentChunkPreviewResult>(api.knowledge.uploadDocumentPreviewResource, data);
}
export function getKnowledgeUploadPolicy() {
    return http.get<KnowledgeUploadPolicy>(api.knowledge.uploadPolicy);
}
/** 主动释放已取消的预览，超时后服务端也会清理。 */
export function cancelKnowledgePreview(token: string) {
    return http.delete(`${api.knowledge.query}/preview/${encodeURIComponent(token)}`);
}
export function uploadKnowledgeDocument(data: FormData) {
    return http.postMultipart<KnowledgeDocumentUploadResult>(api.knowledge.uploadDocument, data);
}
export function updateKnowledgeDocument(documentId: number, data: KnowledgeDocumentPayload) {
    return http.put<KnowledgeDocument>(`${api.knowledge.documents}/${documentId}`, data);
}
export function deleteKnowledgeDocument(documentId: number) {
    return http.delete<boolean>(`${api.knowledge.documents}/${documentId}`);
}
export function queryKnowledgeVersions(documentId: number, params?: {
    pageNo?: number;
    pageSize?: number;
}) {
    return http.getPage<KnowledgeVersion>(`${api.knowledge.documents}/${documentId}/versions`, params);
}
function versionAction(data: KnowledgeVersionActionPayload): KnowledgeVersionActionPayload {
    const random = typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function'
        ? crypto.randomUUID()
        : Date.now().toString(36) + '-' + Math.random().toString(36).slice(2);
    return { ...data, operationId: data.operationId || 'knowledge-' + random };
}
export function publishKnowledgeVersion(versionId: number, data: KnowledgeVersionActionPayload) {
    return http.post<KnowledgeVersion>(`${api.knowledge.versions}/${versionId}/publish`, versionAction(data));
}
export function offlineKnowledgeVersion(versionId: number, data: KnowledgeVersionActionPayload) {
    return http.post<KnowledgeVersion>(`${api.knowledge.versions}/${versionId}/offline`, versionAction(data));
}
export function queryKnowledgeChunks(versionId: number, params?: {
    pageNo?: number;
    pageSize?: number;
}) {
    return http.getPage<KnowledgeChunk>(`${api.knowledge.versions}/${versionId}/chunks`, params);
}
export function recallKnowledge(data: KnowledgeRecallPayload) {
    return http.post<KnowledgeRecallResult>(api.knowledge.recall, data);
}
export function queryKnowledgeRecallAudits(params: {
    knowledgeId?: number;
    pageNo?: number;
    pageSize?: number;
}) {
    return http.getPage<KnowledgeRecallAudit>(api.knowledge.recalls, params);
}
export function knowledgeQa(data: KnowledgeQaPayload) {
    return http.post<KnowledgeQaResponse>(api.knowledge.qa, data);
}
export function searchKnowledgeChunks(params: KnowledgeChunkSearchParams) {
    return http.getPage<KnowledgeChunk>(api.knowledge.chunkSearch, params);
}
export interface IndexTask {
    taskId: number;
    documentId: number;
    versionId: number;
    taskType: string;
    status: string;
    retryCount: number;
    lastErrorCode?: string;
    availableAt?: string;
    done?: number;
    total?: number;
}
export function queryIndexTasks(id: number) {
    return http.get<IndexTask[]>(`${api.knowledge.query}/${id}/index-tasks`);
}
export function replayIndexTask(id: number, taskId: number) {
    return http.post<string>(`${api.knowledge.query}/${id}/index-tasks/${taskId}/replay`, {});
}
export async function parseKnowledgeUpload(data: FormData) {
    const url = api.knowledge.uploadDocument + '/parse';
    const created = await http.postMultipart<{
        jobId: string;
    }>(url, data);
    const end = Date.now() + 240000;
    while (Date.now() < end) {
        await new Promise(function (resolve) {
            return setTimeout(resolve, 600);
        });
        const result = await http.post<KnowledgeDocumentChunkPreviewResult & {
            pending?: boolean;
        }>(url + '/' + created.data.jobId, {});
        if (!result.data.pending)
            return result;
    }
    throw new Error('文件解析超时，请重新预览');
}
export function confirmKnowledgeUpload(data: FormData, preview: KnowledgeDocumentChunkPreviewResult) {
    const url = api.knowledge.uploadDocument + '/commit';
    if (preview.contentBuffered) {
        return http.post<KnowledgeDocumentUploadResult>(url, { previewToken: preview.previewToken });
    }
    data.set('previewToken', preview.previewToken || '');
    if (data.has('resourceId')) {
        return http.post<KnowledgeDocumentUploadResult>(url + '/resource', Object.fromEntries(data.entries()));
    }
    return http.postMultipart<KnowledgeDocumentUploadResult>(url, data);
}

/** 分页与策略切换仅作用于当前租户的短期预览，不修改已发布版本。 */
export function previewKnowledgeUnits(token: string, start: number) {
    return http.get<KnowledgeDocumentChunkPreviewResult>('/knowledge/preview/' + encodeURIComponent(token) + '/units', { start: start });
}
/** 只读查看全部实际检索分片，不更改当前预览。 */
export function previewKnowledgeChunks(token: string, start: number) {
    return http.get<{ total: number; start: number; items: KnowledgeChunk[] }>('/knowledge/preview/' + encodeURIComponent(token) + '/chunks', { start: start });
}
export function resegmentKnowledgePreview(token: string, payload: Record<string, unknown>) {
    return http.post<KnowledgeDocumentChunkPreviewResult>('/knowledge/preview/' + encodeURIComponent(token) + '/resegment', payload);
}
