import { reactive, ref, watch } from 'vue';
import { message } from 'ant-design-vue';
import { queryKnowledgeBases, queryKnowledgeChunks, queryKnowledgeDocuments, queryKnowledgeRecallAudits, queryKnowledgeVersions, } from '@/services/knowledge';
import { useDict } from '@/composables/useDict';
import { getRequestErrorMessage } from '@/utils/requestError';
import type { KnowledgeBase, KnowledgeChunk, KnowledgeDocument, KnowledgeRecallAudit, KnowledgeRecallPayload, KnowledgeVersion, } from '@/types/knowledge';
export const KNOWLEDGE_TAB_KEYS = ['documents', 'chunks', 'search', 'qa', 'versions', 'recall', 'tasks', 'evaluation'] as const;
export type KnowledgeTabKey = (typeof KNOWLEDGE_TAB_KEYS)[number];
export const KNOWLEDGE_DICT = {
    knowledgeStatus: 'aic_knowledge_status',
    documentStatus: 'aic_knowledge_document_status',
    sourceType: 'aic_knowledge_source_type',
    sourceLanguage: 'aic_agent_source_language',
    chunkStrategy: 'aic_knowledge_chunk_strategy',
    businessScope: 'aic_knowledge_business_scope',
    vectorStatus: 'aic_knowledge_vector_status',
    recallStatus: 'aic_knowledge_recall_status',
    recallMode: 'aic_knowledge_recall_mode',
} as const;
export const RECALL_LABEL_FALLBACK: Record<string, Record<string, string>> = {
    [KNOWLEDGE_DICT.knowledgeStatus]: {
        ACTIVE: '启用',
        INACTIVE: '停用',
        DELETED: '已删除',
    },
    [KNOWLEDGE_DICT.documentStatus]: {
        DRAFT: '草稿',
        PARSING: '解析中',
        PARSED: '已解析',
        PENDING: '待处理',
        PUBLISHED: '已发布',
        OFFLINE: '已下线',
        FAILED: '失败',
        DELETED: '已删除',
    },
    [KNOWLEDGE_DICT.sourceType]: {
        FILE: '文件',
        TEXT: '文本',
        URL: '网页',
        API: '接口',
    },
    [KNOWLEDGE_DICT.businessScope]: {
        AGENT: '智能体',
        GLOBAL: '全局',
        PRIVATE: '私有',
    },
    [KNOWLEDGE_DICT.vectorStatus]: {
        PENDING: '待索引',
        INDEXING: '索引中',
        INDEXED: '已索引',
        FAILED: '索引失败',
        OFFLINE: '已下线',
    },
    [KNOWLEDGE_DICT.recallStatus]: {
        HIT: '命中',
        NO_HIT: '未命中',
        FAILED: '失败',
    },
    [KNOWLEDGE_DICT.recallMode]: {
        HYBRID: '向量与文本混合召回',
        MILVUS: 'Milvus 向量召回',
        SQL_FALLBACK: 'SQL 降级召回',
        FAILED: '召回失败',
    },
};
const { getDictLabel, getDictColor } = useDict();
export function knowledgeStatusLabel(type: string, value?: unknown) {
    const normalized = value ? String(value).trim() : '';
    const fallback = normalized ? RECALL_LABEL_FALLBACK[type]?.[normalized.toUpperCase()] || '未配置字典' : '-';
    return getDictLabel(type, value, fallback);
}
export function knowledgeStatusColor(type: string, value?: unknown) {
    return getDictColor(type, value);
}
const selectedKnowledge = ref<KnowledgeBase | null>(null);
const selectedDocument = ref<KnowledgeDocument | null>(null);
const selectedVersion = ref<KnowledgeVersion | null>(null);
const activeTab = ref<KnowledgeTabKey>('documents');
const knowledgeList = ref<KnowledgeBase[]>([]);
const documents = ref<KnowledgeDocument[]>([]);
const versions = ref<KnowledgeVersion[]>([]);
const chunks = ref<KnowledgeChunk[]>([]);
const recallAudits = ref<KnowledgeRecallAudit[]>([]);
const loading = ref(false);
const docLoading = ref(false);
const versionLoading = ref(false);
const chunkLoading = ref(false);
const auditLoading = ref(false);
const query = reactive({
    keyword: '',
    status: '',
});
const lastSearch = ref<KnowledgeRecallPayload | null>(null);
const searchRerunCounter = ref(0);
async function loadKnowledgeBases() {
    loading.value = true;
    try {
        const res = await queryKnowledgeBases({
            keyword: query.keyword || undefined,
            status: query.status || undefined,
            pageNo: 1,
            pageSize: 1000,
        });
        knowledgeList.value = res.code === 200 ? (res.data?.list || []) : [];
        if (selectedKnowledge.value) {
            const latest = knowledgeList.value.find(function (item) {
                return item.knowledgeId === selectedKnowledge.value?.knowledgeId;
            });
            selectedKnowledge.value = latest || null;
        }
    }
    catch {
        knowledgeList.value = [];
        message.error('知识库列表加载失败');
    }
    finally {
        loading.value = false;
    }
}
async function loadDocuments() {
    if (!selectedKnowledge.value?.knowledgeId) {
        documents.value = [];
        return;
    }
    docLoading.value = true;
    try {
        const res = await queryKnowledgeDocuments({
            knowledgeId: selectedKnowledge.value.knowledgeId,
            pageNo: 1,
            pageSize: 1000,
        });
        documents.value = res.code === 200 ? (res.data?.list || []) : [];
        if (selectedDocument.value) {
            const latest = documents.value.find(function (item) {
                return item.documentId === selectedDocument.value?.documentId;
            });
            selectedDocument.value = latest || null;
        }
    }
    catch (error) {
        documents.value = [];
        selectedDocument.value = null;
        versions.value = [];
        chunks.value = [];
        message.warning({
            content: getRequestErrorMessage(error, '知识文档列表加载失败'),
            key: 'knowledge-documents-load-error',
        });
    }
    finally {
        docLoading.value = false;
    }
}
async function loadVersions() {
    if (!selectedDocument.value?.documentId) {
        versions.value = [];
        return;
    }
    versionLoading.value = true;
    try {
        const res = await queryKnowledgeVersions(selectedDocument.value.documentId, { pageNo: 1, pageSize: 1000 });
        versions.value = res.code === 200 ? (res.data?.list || []) : [];
    }
    catch (error) {
        versions.value = [];
        selectedVersion.value = null;
        chunks.value = [];
        message.warning({
            content: getRequestErrorMessage(error, '知识版本列表加载失败'),
            key: 'knowledge-versions-load-error',
        });
    }
    finally {
        versionLoading.value = false;
    }
}
async function loadChunks() {
    if (!selectedVersion.value?.versionId) {
        chunks.value = [];
        return;
    }
    chunkLoading.value = true;
    try {
        const res = await queryKnowledgeChunks(selectedVersion.value.versionId, { pageNo: 1, pageSize: 1000 });
        chunks.value = res.code === 200 ? (res.data?.list || []) : [];
    }
    catch (error) {
        chunks.value = [];
        message.warning({
            content: getRequestErrorMessage(error, '知识分片列表加载失败'),
            key: 'knowledge-chunks-load-error',
        });
    }
    finally {
        chunkLoading.value = false;
    }
}
async function loadRecallAudits() {
    if (!selectedKnowledge.value?.knowledgeId) {
        recallAudits.value = [];
        return;
    }
    auditLoading.value = true;
    try {
        const res = await queryKnowledgeRecallAudits({
            knowledgeId: selectedKnowledge.value.knowledgeId,
            pageNo: 1,
            pageSize: 20,
        });
        recallAudits.value = res.code === 200 ? (res.data?.list || []) : [];
    }
    catch (error) {
        recallAudits.value = [];
        message.warning({
            content: getRequestErrorMessage(error, '检索记录加载失败'),
            key: 'knowledge-recall-audit-load-error',
        });
    }
    finally {
        auditLoading.value = false;
    }
}
async function selectKnowledge(record: KnowledgeBase) {
    lastSearch.value = null;
    selectedKnowledge.value = record;
    selectedDocument.value = null;
    selectedVersion.value = null;
    activeTab.value = 'documents';
    await Promise.all([loadDocuments(), loadRecallAudits()]);
}
async function selectDocument(record: KnowledgeDocument) {
    selectedDocument.value = record;
    selectedVersion.value = null;
    activeTab.value = 'versions';
    await loadVersions();
}
async function selectVersion(record: KnowledgeVersion) {
    selectedVersion.value = record;
    activeTab.value = 'chunks';
    await loadChunks();
}
function backToKnowledgeList() {
    selectedKnowledge.value = null;
    selectedDocument.value = null;
    selectedVersion.value = null;
    documents.value = [];
    versions.value = [];
    chunks.value = [];
    recallAudits.value = [];
    lastSearch.value = null;
    activeTab.value = 'documents';
}
function requestSearchRerun() {
    if (!lastSearch.value) {
        return;
    }
    activeTab.value = 'search';
    searchRerunCounter.value += 1;
}
watch(activeTab, function (tab) {
    if (tab === 'documents')
        loadDocuments();
    if (tab === 'versions')
        loadVersions();
    if (tab === 'chunks')
        loadChunks();
    if (tab === 'recall')
        loadRecallAudits();
});
export function useKnowledgeDetail() {
    return {
        selectedKnowledge,
        selectedDocument,
        selectedVersion,
        activeTab,
        knowledgeList,
        documents,
        versions,
        chunks,
        recallAudits,
        loading,
        docLoading,
        versionLoading,
        chunkLoading,
        auditLoading,
        query,
        lastSearch,
        searchRerunCounter,
        loadKnowledgeBases,
        loadDocuments,
        loadVersions,
        loadChunks,
        loadRecallAudits,
        selectKnowledge,
        selectDocument,
        selectVersion,
        backToKnowledgeList,
        requestSearchRerun,
        knowledgeStatusLabel,
        knowledgeStatusColor,
    };
}
