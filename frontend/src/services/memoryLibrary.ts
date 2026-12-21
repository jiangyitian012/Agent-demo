import { http } from './request';

/** 配置当前记忆库的可选语义索引。 */
export function getMemorySemantic(id: string) {
    return http.get<{ enabled: boolean; embeddingModelId: number | null; rerankModelId: number | null; effectiveRerankModelId: number | null; eligibleCount: number; indexedCount: number }>(`/memory-libraries/${encodeURIComponent(id)}/semantic`);
}
export function saveMemorySemantic(id: string, enabled: boolean, embeddingModelId: number | null, rerankModelId: number | null) {
    return http.put(`/memory-libraries/${encodeURIComponent(id)}/semantic`, { enabled, embeddingModelId, rerankModelId: rerankModelId ?? null });
}
/** 按实体 ID 列出当前库内已有长期记忆的对象。 */
export function listMemorySubjects(id: string, userId: string, page: number, pageSize: number) {
    return http.get<{ items: Array<{ userId: string; displayUserId?: string; sourceName?: string; entryCount: number }>; total: number }>(`/memory-libraries/${encodeURIComponent(id)}/subjects`, { userId, page, pageSize });
}
export interface MemoryLibrary {
    libraryId: string;
    name: string;
    description: string;
    createdAt: string;
    updatedAt: string;
}
export interface ProfileField {
    code: string;
    name: string;
    description: string;
    initialValue: string;
    cardinality?: 'SINGLE' | 'MULTI';
}
export type MemoryRuleType = 'FACT' | 'PROFILE' | 'SKILL';
export interface MemoryRule {
    ruleId: string;
    libraryId: string;
    type: MemoryRuleType;
    name: string;
    description: string;
    instruction: string;
    autoUpdate: boolean;
    ttlDays: number | null;
    extractionMode: 'INSTRUCTION' | 'INTELLIGENT';
    fields: ProfileField[];
}
export type MemoryRuleInput = Omit<MemoryRule, 'ruleId' | 'libraryId'>;
export interface MemoryLibraryPage {
    items: MemoryLibrary[];
    total: number;
    page: number;
    pageSize: number;
}
export interface MemoryLibraryInput {
    name: string;
    description: string;
}
const path = '/memory-libraries';
export const listMemoryLibraries = function (page = 1, pageSize = 20) {
    return http.get<MemoryLibraryPage>(path, { page, pageSize });
};
export const createMemoryLibrary = function (input: MemoryLibraryInput) {
    return http.post<MemoryLibrary>(path, input);
};
export const updateMemoryLibrary = function (id: string, input: MemoryLibraryInput) {
    return http.put<MemoryLibrary>(`${path}/${encodeURIComponent(id)}`, input);
};
export const deleteMemoryLibrary = function (id: string) {
    return http.delete(`${path}/${encodeURIComponent(id)}`);
};
export const listMemoryRules = function (id: string) {
    return http.get<MemoryRule[]>(`${path}/${encodeURIComponent(id)}/rules`);
};
export const createMemoryRule = function (id: string, input: MemoryRuleInput) {
    return http.post<MemoryRule>(`${path}/${encodeURIComponent(id)}/rules`, input);
};
export const updateMemoryRule = function (id: string, ruleId: string, input: MemoryRuleInput) {
    return http.put<MemoryRule>(`${path}/${encodeURIComponent(id)}/rules/${encodeURIComponent(ruleId)}`, input);
};
export const deleteMemoryRule = function (id: string, ruleId: string) {
    return http.delete(`${path}/${encodeURIComponent(id)}/rules/${encodeURIComponent(ruleId)}`);
};
export interface MemoryMount {
    libraryId: string;
    name: string;
    accessMode: 'READ_ONLY' | 'READ_WRITE';
    usageHint: string;
    ruleIds: string[];
    entityIdField: string;
    defaultEntityId: string;
}
export interface MemoryEntry {
    entryId: string;
    ruleId: string;
    subjectRef: string;
    agentId: number;
    sourceId: string;
    type: 'PROFILE' | 'FACT' | 'EVENT' | 'SKILL';
    fieldName: string;
    fieldCode: string;
    content: string;
    eventTime: string;
    eventState: string;
    status: string;
    capturedAt: string;
    expiresAt: string | null;
    eventStartDate?: string | null;
    eventEndDate?: string | null;
    eventTimePrecision?: string;
    eventTimezone?: string;
    lastSourceAt?: string | null;
    deferredOperation?: string;
    deferredTarget?: string;
}
export interface MemoryEntryHistory {
    historyId: string;
    operation: string;
    previousContent: string;
    previousEventTime: string;
    previousEventState: string;
    previousStartDate: string | null;
    previousEndDate: string | null;
    sourceId: string;
    sourceTime: string;
    createdAt: string;
}
const mountsPath = function (id: number) {
    return `${path}/agents/${id}/mounts`;
};
const entriesPath = function (id: string) {
    return `${path}/${encodeURIComponent(id)}/entries`;
};
export const listMemoryMounts = function (id: number) {
    return http.get<MemoryMount[]>(mountsPath(id));
};
export const bindMemoryLibrary = function (agentId: number, id: string, input: Omit<MemoryMount, 'libraryId' | 'name'>) {
    return http.put(`${mountsPath(agentId)}/${encodeURIComponent(id)}`, input);
};
export const unbindMemoryLibrary = function (agentId: number, id: string) {
    return http.delete(`${mountsPath(agentId)}/${encodeURIComponent(id)}`);
};
export const searchMemoryEntries = function (id: string, input: {
    type: string;
    keyword: string;
    externalUserId: string;
    page: number;
}) {
    return http.post<{
        items: MemoryEntry[];
        total: number;
    }>(`${entriesPath(id)}/search`, input);
};
export const listMemoryEntryHistory = function (id: string, entryId: string) {
    return http.get<MemoryEntryHistory[]>(`${entriesPath(id)}/${encodeURIComponent(entryId)}/history`);
};
/** 待关联事件只返回同一实体、同一规则下的有效候选。 */
export const getMemoryEventCandidates = function (id: string, entryId: string) {
    return http.get<MemoryEntry[]>(`${entriesPath(id)}/${encodeURIComponent(entryId)}/event-candidates`);
};
export const resolveMemoryEvent = function (id: string, entryId: string, targetEntryId: string) {
    return http.post(`${entriesPath(id)}/${encodeURIComponent(entryId)}/resolve-event`, { targetEntryId });
};
export const forgetMemorySubject = function (id: string, entityId: string) {
    return http.deleteBody<{
        deletedCount: number;
    }>(`${path}/${encodeURIComponent(id)}/subject-memories`, { entityId });
};
export const confirmMemoryEntry = function (id: string, entryId: string) {
    return http.put(`${entriesPath(id)}/${encodeURIComponent(entryId)}/confirm`);
};
export const updateMemoryEntry = function (id: string, entryId: string, input: {
    content: string;
    eventTime: string;
    eventState: string;
}) {
    return http.put(`${entriesPath(id)}/${encodeURIComponent(entryId)}`, input);
};
export const removeMemoryEntry = function (id: string, entryId: string) {
    return http.delete(`${entriesPath(id)}/${encodeURIComponent(entryId)}`);
};
export interface MemoryAuditRecord {
    auditId: string;
    entryId: string;
    ruleId: string;
    subjectRef: string;
    agentId: number;
    sourceId: string;
    type: string;
    action: string;
    beforeStatus: string;
    afterStatus: string;
    actorKind: string;
    actorUserId: number | null;
    createdAt: string;
}
export const listMemoryAudit = function (id: string, page = 1) {
    return http.get<{
        items: MemoryAuditRecord[];
        total: number;
    }>(`${path}/${encodeURIComponent(id)}/audit`, { page });
};
export interface MemoryExtractTask {
    taskId: string;
    agentId: number;
    ruleId: string;
    status: string;
    attemptCount: number;
    resultCount: number;
    errorCode: string;
    createdAt: string;
    updatedAt: string;
    expiresAt: string;
    retryable: boolean;
}
export const listMemoryTasks = function (id: string, page = 1) {
    return http.get<{
        items: MemoryExtractTask[];
        total: number;
    }>(`${path}/${encodeURIComponent(id)}/tasks`, { page });
};
export const retryMemoryTask = function (id: string, taskId: string) {
    return http.post(`${path}/${encodeURIComponent(id)}/tasks/${encodeURIComponent(taskId)}/retry`);
};
