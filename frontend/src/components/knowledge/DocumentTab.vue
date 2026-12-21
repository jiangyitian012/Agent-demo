<script setup lang="ts">
import { useProductAccess } from '@/composables/useProductAccess';
const allowed = useProductAccess();
import { computed, reactive, ref, watch } from 'vue';
import { message, Modal } from 'ant-design-vue';
import type { SelectProps, TableColumnsType, UploadProps } from 'ant-design-vue';
import { ArrowLeftOutlined, CloudUploadOutlined, DeleteOutlined, FileTextOutlined, InboxOutlined, PlusOutlined, } from '@ant-design/icons-vue';
import { createKnowledgeDocument, deleteKnowledgeDocument, previewKnowledgeDocumentFromResource, previewKnowledgeDocumentUpload, parseKnowledgeUpload, confirmKnowledgeUpload, cancelKnowledgePreview, updateKnowledgeDocument, uploadKnowledgeDocument, } from '@/services/knowledge';
import { describeChunkMetadata } from '@/utils/knowledgeChunk';
import { http } from '@/services/request';
import { queryResourcePage } from '@/services/storage';
import { useDict } from '@/composables/useDict';
import { useKnowledgeUploadPolicy } from '@/composables/useKnowledgeUploadPolicy';
import { KNOWLEDGE_DICT, knowledgeStatusColor, knowledgeStatusLabel, useKnowledgeDetail, } from '@/composables/useKnowledgeDetail';
import { formatDateTime } from '@/utils/date';
import { getRequestErrorMessage } from '@/utils/requestError';
import type { KnowledgeChunk, KnowledgeDocument, KnowledgeDocumentChunkPreviewResult } from '@/types/knowledge';
import type { DataResponse } from '@/types/api';
import type { AicResource } from '@/types/storage';
const { selectedKnowledge, selectedDocument, selectedVersion, documents, versions, chunks, docLoading, activeTab, loadDocuments, loadKnowledgeBases, loadVersions, loadChunks, selectDocument, } = useKnowledgeDetail();
const { getDictOptions } = useDict();
// 文件大小上限跟着服务端的配置走，不在这里写死。
const { policy: uploadPolicy, policyLoading: uploadPolicyLoading, loadUploadPolicy } = useKnowledgeUploadPolicy();
const saving = ref(false);
const documentModalVisible = ref(false);
const uploadWizardVisible = ref(false);
const editingDocument = ref<KnowledgeDocument | null>(null);
const uploadStep = ref(0);
const uploadFile = ref<File | null>(null);
const uploadPreviewLoading = ref(false);
const uploadSubmitting = ref(false);
const rechunkOpen = ref(false);
const rechunkLoading = ref(false);
const rechunkDocument = ref<KnowledgeDocument | null>(null);
const rechunkResult = ref<{ chunkCount: number; chunkSamples: KnowledgeChunk[]; previewHash: string } | null>(null);
const rechunkSampleStart = ref(1);
const rechunkForm = reactive({ chunkStrategy: 'AUTO', maxChunkLength: 500, overlapLength: 20, normalizeWhitespace: false, removeUrlAndEmail: false });
let currentPreview: KnowledgeDocumentChunkPreviewResult | undefined;
let previewSettings = '';
function uploadSettings() {
    return JSON.stringify([selectedKnowledge.value?.knowledgeId, uploadSource.value, uploadResourceId.value,
        uploadFile.value?.name, uploadFile.value?.size, uploadFile.value?.lastModified, uploadForm]);
}
const uploadPreviewChunks = ref<KnowledgeChunk[]>([]);
const uploadCreatedChunkCount = ref(0);
type UploadSource = 'local' | 'resource';
const uploadSource = ref<UploadSource>('local');
const uploadResourceId = ref<number | null>(null);
const resourceOptions = ref<AicResource[]>([]);
const resourceLoading = ref(false);
const KNOWLEDGE_DOC_EXTENSIONS = ['doc', 'docx', 'pdf', 'md', 'txt', 'xls', 'xlsx', 'ppt', 'pptx', 'png', 'jpg', 'jpeg', 'webp', 'gif', 'bmp', 'tif', 'tiff'];
const OCR_EXTENSIONS = ['doc', 'docx', 'pdf', 'ppt', 'pptx', 'png', 'jpg', 'jpeg', 'webp', 'gif', 'bmp', 'tif', 'tiff'];
const LOCAL_EXTENSIONS = ['doc', 'docx', 'pdf', 'md', 'txt', 'xls', 'xlsx'];
const ocrModels = ref<Array<{ id: number; name: string }>>([]);
const documentForm = reactive({
    documentCode: '',
    title: '',
    sourceType: '',
    sourceUri: '',
    language: 'zh-CN',
    status: '',
    remark: '',
    tags: [] as string[],
});
const uploadForm = reactive({
    title: '',
    documentCode: '',
    language: 'zh-CN',
    chunkStrategy: 'AUTO',
    maxChunkLength: 500,
    overlapLength: 20,
    normalizeWhitespace: true,
    removeUrlAndEmail: false,
    parseMode: 'LOCAL',
    ocrConfigId: null as number | null,
});
const documentStatusOptions = computed(function () {
    return getDictOptions(KNOWLEDGE_DICT.documentStatus);
});
const sourceTypeOptions = computed(function () {
    return getDictOptions(KNOWLEDGE_DICT.sourceType);
});
const sourceLanguageOptions = computed(function () {
    return getDictOptions(KNOWLEDGE_DICT.sourceLanguage);
});
const chunkStrategyOptions = computed(function () {
    return getDictOptions(KNOWLEDGE_DICT.chunkStrategy);
});
const uploadStrategyOptions = computed(function () {
    return chunkStrategyOptions.value.filter(function (item) {
        return ['AUTO', 'CUSTOM'].includes(String(item.value));
    });
});
const isCustomChunkStrategy = computed(function () {
    return uploadForm.chunkStrategy === 'CUSTOM';
});
/** 在线资源模式当前选中的资源 */
const selectedResource = computed(function () {
    return resourceOptions.value.find(function (item) {
        return item.resourceId === uploadResourceId.value;
    }) || null;
});
/** 统一的“已选文件”元信息：本地文件或在线资源 */
const selectedFileMeta = computed(function () {
    if (uploadSource.value === 'local') {
        return uploadFile.value
            ? { name: uploadFile.value.name, size: uploadFile.value.size, mimeType: uploadFile.value.type || '' }
            : null;
    }
    if (selectedResource.value?.originalName) {
        return {
            name: selectedResource.value.originalName,
            size: Number(selectedResource.value.fileSize || 0),
            mimeType: selectedResource.value.mimeType || '',
        };
    }
    return null;
});
const resourceSelectOptions = computed(function () {
    return resourceOptions.value
        .filter(function (item) {
        return item.resourceId !== undefined && item.originalName;
    })
        .map(function (item) {
        return ({
            label: `${item.originalName}（${formatFileSize(Number(item.fileSize || 0))}）`,
            value: item.resourceId as number,
        });
    });
});
const filterResourceOption: SelectProps['filterOption'] = function (input, option) {
    const keyword = String(input || '').trim().toLowerCase();
    if (!keyword)
        return true;
    return String(option?.label || '').toLowerCase().includes(keyword);
};
const documentColumns: TableColumnsType = [
    { title: '文档', dataIndex: 'title', width: 240, fixed: 'left' },
    { title: '编码', dataIndex: 'documentCode', width: 180 },
    { title: '来源', dataIndex: 'sourceType', width: 120 },
    { title: '检索标签', dataIndex: 'tags', width: 180 },
    { title: '状态', dataIndex: 'status', width: 110 },
    { title: '分片数', dataIndex: 'chunkCount', width: 100 },
    { title: '更新时间', dataIndex: 'updatedAt', width: 180 },
    { title: '操作', key: 'operation', width: 290, fixed: 'right', align: 'right' },
];

/** 基于已有解析文本生成草稿，避免重新上传和覆盖当前版本。 */
async function previewRechunk(record: KnowledgeDocument) {
    if (!record.documentId) return;
    rechunkDocument.value = record; rechunkOpen.value = true; rechunkResult.value = null; rechunkSampleStart.value = 1;
    await refreshRechunk();
}
async function refreshRechunk() {
    if (!rechunkDocument.value?.documentId) return;
    rechunkLoading.value = true; rechunkResult.value = null;
    try {
        const result = await http.post<{ chunkCount: number; chunkSamples: KnowledgeChunk[]; previewHash: string }>(
            '/knowledge/documents/' + rechunkDocument.value.documentId + '/rechunk/preview',
            { ...rechunkForm, sampleStart: rechunkSampleStart.value });
        rechunkResult.value = result.data;
    } catch (error) { message.error(getRequestErrorMessage(error, '分片预览失败')); }
    finally { rechunkLoading.value = false; }
}
async function createRechunk() {
    if (!rechunkDocument.value?.documentId || !rechunkResult.value || rechunkLoading.value) return;
    rechunkLoading.value = true;
    try {
        await http.post('/knowledge/documents/' + rechunkDocument.value.documentId + '/rechunk',
            { ...rechunkForm, previewHash: rechunkResult.value.previewHash });
        const record = rechunkDocument.value;
        rechunkOpen.value = false;
        message.success('已创建草稿版本，请检查后发布。');
        await selectDocument(record);
    } catch (error) { message.error(getRequestErrorMessage(error, '创建草稿失败')); }
    finally { rechunkLoading.value = false; }
}
function resetDocumentForm() {
    Object.assign(documentForm, {
        documentCode: '',
        title: '',
        sourceType: sourceTypeOptions.value[0]?.value || '',
        sourceUri: '',
        language: 'zh-CN',
        status: documentStatusOptions.value[0]?.value || '',
        remark: '',
        tags: [],
    });
}
function resetUploadForm() {
    Object.assign(uploadForm, {
        title: '',
        documentCode: '',
        language: sourceLanguageOptions.value.find(function (item) {
            return item.value === 'zh-CN';
        })?.value || sourceLanguageOptions.value[0]?.value || '',
        chunkStrategy: uploadStrategyOptions.value.find(function (item) {
            return item.value === 'AUTO';
        })?.value || uploadStrategyOptions.value[0]?.value || '',
        maxChunkLength: 500,
        overlapLength: 20,
        normalizeWhitespace: true,
        removeUrlAndEmail: false,
        parseMode: 'LOCAL',
        ocrConfigId: null,
    });
    uploadStep.value = 0;
    uploadSource.value = 'local';
    uploadFile.value = null;
    uploadResourceId.value = null;
    uploadPreviewChunks.value = [];
    uploadCreatedChunkCount.value = 0;
}
function documentRow(record: KnowledgeDocument) {
    return {
        onClick: function () {
            return selectDocument(record);
        },
    };
}
function openUploadWizard() {
    if (!selectedKnowledge.value?.knowledgeId) {
        message.warning('请先选择知识库');
        return;
    }
    resetUploadForm();
    uploadWizardVisible.value = true;
    void loadUploadPolicy();
    void loadOcrModels();
}
async function loadOcrModels() {
    try {
        const response = await http.get<Array<{ id: number; name: string; capability: string }>>('/tool-models');
        ocrModels.value = response.data.filter(function (item) { return item.capability === 'OCR'; });
    } catch (error) { message.warning(getRequestErrorMessage(error, 'OCR 配置加载失败')); }
}
function closeUploadWizard() {
    if (uploadPreviewLoading.value || uploadSubmitting.value) {
        return;
    }
    uploadWizardVisible.value = false;
    void discardPreview();
    resetUploadForm();
}
async function discardPreview() {
    const token = currentPreview?.previewToken;
    currentPreview = undefined;
    if (token) {
        try { await cancelKnowledgePreview(token); }
        catch (error) { /* 预览可能已经提交或过期。 */ }
    }
}
const beforeUploadKnowledgeFile: UploadProps['beforeUpload'] = function (file) {
    const extension = file.name.split('.').pop()?.toLowerCase() || '';
    if (!KNOWLEDGE_DOC_EXTENSIONS.includes(extension)) {
        message.error('文件格式不受支持');
        return false;
    }
    if (file.size > uploadPolicy.value.maxFileBytes) {
        message.error(`知识文件不能超过 ${uploadPolicy.value.maxFileLabel}`);
        return false;
    }
    uploadFile.value = file as File;
    uploadResourceId.value = null;
    uploadForm.title = stripFileExtension(file.name);
    uploadPreviewChunks.value = [];
    uploadCreatedChunkCount.value = 0;
    return false;
};
function removeUploadFile() {
    uploadFile.value = null;
    uploadPreviewChunks.value = [];
    uploadCreatedChunkCount.value = 0;
}
/** 加载可选的在线文档资源（客户端过滤允许的文档扩展名） */
async function loadResourceOptions() {
    resourceLoading.value = true;
    try {
        const res = await queryResourcePage({ pageNo: 1, pageSize: 200 });
        if (res.code === 200) {
            resourceOptions.value = (res.data?.list || []).filter(function (item) {
                const extension = (item.originalName || '').split('.').pop()?.toLowerCase() || '';
                return KNOWLEDGE_DOC_EXTENSIONS.includes(extension);
            });
        }
        else {
            resourceOptions.value = [];
        }
    }
    catch (error) {
        resourceOptions.value = [];
        message.warning({
            content: getRequestErrorMessage(error, '资源列表加载失败'),
            key: 'request-error',
        });
    }
    finally {
        resourceLoading.value = false;
    }
}
function handleResourceSelect(value: number | string | undefined | null) {
    const resourceId = value === null || value === undefined || value === '' ? NaN : Number(value);
    uploadResourceId.value = Number.isNaN(resourceId) ? null : resourceId;
    uploadFile.value = null;
    const resource = selectedResource.value;
    if (resource?.originalName) {
        uploadForm.title = stripFileExtension(resource.originalName);
    }
    uploadPreviewChunks.value = [];
    uploadCreatedChunkCount.value = 0;
}
/** 切换上传方式时互斥清空两种来源与预览状态 */
watch(uploadSource, function (source) {
    uploadFile.value = null;
    uploadResourceId.value = null;
    uploadPreviewChunks.value = [];
    uploadCreatedChunkCount.value = 0;
    if (source === 'resource' && resourceOptions.value.length === 0 && !resourceLoading.value) {
        loadResourceOptions();
    }
});
function goResourceManage() { uploadSource.value = 'local'; }
function goUploadStep(nextStep: number) {
    if (nextStep === 1 && !validateUploadFileStep()) {
        return;
    }
    uploadStep.value = nextStep;
}
function validateUploadFileStep() {
    if (!selectedKnowledge.value?.knowledgeId) {
        message.warning('请先选择知识库');
        return false;
    }
    if (!sourceLanguageOptions.value.length || !uploadForm.language) {
        message.warning('未配置语种字典');
        return false;
    }
    if (uploadSource.value === 'local' && !uploadFile.value) {
        message.warning('请上传知识文件');
        return false;
    }
    if (uploadSource.value === 'resource' && !uploadResourceId.value) {
        message.warning('请从在线资源中选择文件');
        return false;
    }
    // 本地文件和在线资源走同一个上限；在线资源选的时候不拦，到这里才提示。
    if ((selectedFileMeta.value?.size ?? 0) > uploadPolicy.value.maxFileBytes) {
        message.error(`知识文件不能超过 ${uploadPolicy.value.maxFileLabel}`);
        return false;
    }
    if (!uploadForm.title.trim()) {
        message.warning('请输入文档名称');
        return false;
    }
    return true;
}
function validateSegmentStep() {
    if (!validateUploadFileStep()) {
        return false;
    }
    if (!uploadStrategyOptions.value.length || !uploadForm.chunkStrategy) {
        message.warning('未配置分片策略字典');
        return false;
    }
    if (isCustomChunkStrategy.value && uploadForm.overlapLength >= uploadForm.maxChunkLength) {
        message.warning('分段重叠长度必须小于分段最大长度');
        return false;
    }
    const extension = (selectedFileMeta.value?.name || '').split('.').pop()?.toLowerCase() || '';
    if (uploadForm.parseMode === 'OCR' && !uploadForm.ocrConfigId) { message.warning('请选择 OCR 模型'); return false; }
    if (uploadForm.parseMode === 'OCR' && !OCR_EXTENSIONS.includes(extension)) { message.warning('所选文件格式不支持 OCR，请使用本地解析'); return false; }
    if (uploadForm.parseMode === 'LOCAL' && !LOCAL_EXTENSIONS.includes(extension)) { message.warning('此文件需要选择 OCR 文档识别'); return false; }
    return true;
}
function buildUploadFormData() {
    if (!selectedKnowledge.value?.knowledgeId) {
        return null;
    }
    if (uploadSource.value === 'local' && !uploadFile.value) {
        return null;
    }
    if (uploadSource.value === 'resource' && !uploadResourceId.value) {
        return null;
    }
    const formData = new FormData();
    formData.append('knowledgeId', String(selectedKnowledge.value.knowledgeId));
    if (uploadSource.value === 'resource') {
        formData.append('resourceId', String(uploadResourceId.value));
    }
    else if (uploadFile.value) {
        formData.append('file', uploadFile.value);
    }
    formData.append('title', uploadForm.title.trim());
    if (uploadForm.documentCode.trim()) {
        formData.append('documentCode', uploadForm.documentCode.trim());
    }
    if (uploadForm.language) {
        formData.append('language', uploadForm.language);
    }
    if (uploadForm.chunkStrategy) {
        formData.append('chunkStrategy', uploadForm.chunkStrategy);
    }
    formData.append('maxChunkLength', String(uploadForm.maxChunkLength));
    formData.append('overlapLength', String(uploadForm.overlapLength));
    formData.append('normalizeWhitespace', String(uploadForm.normalizeWhitespace));
    formData.append('removeUrlAndEmail', String(uploadForm.removeUrlAndEmail));
    formData.append('parseMode', uploadForm.parseMode);
    if (uploadForm.ocrConfigId) formData.append('ocrConfigId', String(uploadForm.ocrConfigId));
    return formData;
}
async function previewUploadChunks() {
    if (!validateSegmentStep()) {
        return;
    }
    const settings = uploadSettings();
    await discardPreview();
    uploadPreviewChunks.value = [];
    uploadPreviewLoading.value = true;
    try {
        let res: DataResponse<KnowledgeDocumentChunkPreviewResult>;
        if (uploadSource.value === 'resource') {
            if (!uploadResourceId.value) {
                return;
            }
            res = await previewKnowledgeDocumentFromResource({
                resourceId: uploadResourceId.value,
                title: uploadForm.title.trim(),
                documentCode: uploadForm.documentCode.trim() || undefined,
                language: uploadForm.language,
                chunkStrategy: uploadForm.chunkStrategy,
                knowledgeId: selectedKnowledge.value?.knowledgeId,
                maxChunkLength: uploadForm.maxChunkLength,
                overlapLength: uploadForm.overlapLength,
                normalizeWhitespace: uploadForm.normalizeWhitespace,
                removeUrlAndEmail: uploadForm.removeUrlAndEmail,
                parseMode: uploadForm.parseMode,
                ocrConfigId: uploadForm.ocrConfigId || undefined,
            });
        }
        else {
            const formData = buildUploadFormData();
            if (!formData) {
                return;
            }
            res = uploadPolicy.value.asyncPreview
                ? await parseKnowledgeUpload(formData)
                : await previewKnowledgeDocumentUpload(formData);
        }
        if (res.code === 200) {
            if (settings !== uploadSettings()) {
                if (res.data?.previewToken) {
                    try { await cancelKnowledgePreview(res.data.previewToken); }
                    catch (error) { /* 预览可能已过期。 */ }
                }
                message.warning('分段设置已修改，请重新预览');
                return;
            }
            previewSettings = settings;
            currentPreview = res.data;
            uploadPreviewChunks.value = res.data?.chunkSamples || res.data?.chunks || [];
            if (uploadPreviewChunks.value.length > 0) {
                message.success(`已解析 ${res.data?.chunkCount || uploadPreviewChunks.value.length} 个分片，当前展示前 ${uploadPreviewChunks.value.length} 个`);
            }
            else {
                message.warning('没有有效的切片');
            }
        }
    }
    catch (error) {
        message.warning({
            content: getRequestErrorMessage(error, '知识文件解析失败'),
            key: 'request-error',
        });
    }
    finally {
        uploadPreviewLoading.value = false;
    }
}
async function submitUploadKnowledge() {
    if (!validateSegmentStep()) {
        return;
    }
    if (!uploadPreviewChunks.value.length) {
        message.warning('请先预览分段');
        return;
    }
    const formData = buildUploadFormData();
    if (!formData) {
        return;
    }
    uploadSubmitting.value = true;
    try {
        if (uploadSettings() !== previewSettings) {
            message.warning('文件或分段设置已修改，请重新预览');
            return;
        }
        const res = currentPreview?.previewToken && uploadPolicy.value.asyncPreview
            ? await confirmKnowledgeUpload(formData, currentPreview)
            : await uploadKnowledgeDocument(formData);
        if (res.code === 200) {
            uploadCreatedChunkCount.value = Number(res.data?.chunkCount || res.data?.chunks?.length || res.data?.version?.chunkCount || 0);
            message.success('知识已创建，分片待发布索引');
            uploadStep.value = 2;
            await Promise.all([loadDocuments(), loadKnowledgeBases()]);
            if (res.data?.document) {
                selectedDocument.value = res.data.document;
                await loadVersions();
            }
            if (res.data?.version) {
                selectedVersion.value = res.data.version;
                await loadChunks();
            }
            activeTab.value = 'chunks';
        }
    }
    catch (error) {
        message.warning({
            content: getRequestErrorMessage(error, '知识提交失败'),
            key: 'request-error',
        });
    }
    finally {
        uploadSubmitting.value = false;
    }
}
function stripFileExtension(fileName: string) {
    const index = fileName.lastIndexOf('.');
    return index > 0 ? fileName.slice(0, index) : fileName;
}
function formatFileSize(size: number) {
    if (size < 1024) {
        return `${size} B`;
    }
    if (size < 1024 * 1024) {
        return `${(size / 1024).toFixed(1)} KB`;
    }
    return `${(size / 1024 / 1024).toFixed(1)} MB`;
}
function openEditDocument(record: KnowledgeDocument) {
    editingDocument.value = record;
    Object.assign(documentForm, {
        documentCode: record.documentCode || '',
        title: record.title || '',
        sourceType: record.sourceType || '',
        sourceUri: record.sourceUri || '',
        language: record.language || 'zh-CN',
        status: record.status || '',
        remark: record.remark || '',
        tags: [...(record.tags || [])],
    });
    documentModalVisible.value = true;
}
async function saveDocument() {
    if (!selectedKnowledge.value?.knowledgeId)
        return;
    if (!documentForm.title.trim()) {
        message.warning('请输入文档标题');
        return;
    }
    if (documentForm.tags.length > 30 || documentForm.tags.some(function (tag) { return !tag.trim() || Array.from(tag).length > 100; })) {
        message.warning('标签最多 30 个，每个标签须为 1 至 100 个字符');
        return;
    }
    if (!editingDocument.value && !documentForm.documentCode.trim()) {
        message.warning('请输入文档编码');
        return;
    }
    saving.value = true;
    try {
        const payload = {
            knowledgeId: selectedKnowledge.value.knowledgeId,
            documentCode: documentForm.documentCode.trim(),
            title: documentForm.title.trim(),
            sourceType: documentForm.sourceType || undefined,
            sourceUri: documentForm.sourceUri.trim() || undefined,
            language: documentForm.language.trim() || undefined,
            status: documentForm.status || undefined,
            remark: documentForm.remark.trim() || undefined,
            tags: documentForm.tags,
        };
        const res = editingDocument.value?.documentId
            ? await updateKnowledgeDocument(editingDocument.value.documentId, payload)
            : await createKnowledgeDocument(payload);
        if (res.code === 200) {
            documentModalVisible.value = false;
            message.success(editingDocument.value ? '文档已更新' : '文档已创建');
            await loadDocuments();
            await loadKnowledgeBases();
        }
    }
    catch (error) {
        message.warning({
            content: getRequestErrorMessage(error, '知识文档保存失败'),
            key: 'request-error',
        });
    }
    finally {
        saving.value = false;
    }
}
function confirmDeleteDocument(record: KnowledgeDocument) {
    if (!record.documentId)
        return;
    Modal.confirm({
        title: '删除知识文档',
        content: `确定删除“${record.title}”吗？文档版本和分片会一并清理。`,
        okText: '删除',
        okType: 'danger',
        cancelText: '取消',
        async onOk() {
            try {
                const res = await deleteKnowledgeDocument(record.documentId!);
                if (res.code === 200) {
                    message.success('文档已删除');
                    if (selectedDocument.value?.documentId === record.documentId) {
                        selectedDocument.value = null;
                        versions.value = [];
                        chunks.value = [];
                    }
                    await loadDocuments();
                    await loadKnowledgeBases();
                }
            }
            catch (error) {
                message.warning({
                    content: getRequestErrorMessage(error, '知识文档删除失败'),
                    key: 'request-error',
                });
            }
        },
    });
}
resetDocumentForm();
defineExpose({
    openUploadWizard,
});
</script>

<template>
  <div class="document-tab">
    <div class="document-tab-toolbar">
      <a-button v-if="allowed('ai:knowledge:api:create')" type="primary" @click="openUploadWizard">
        <template #icon>
          <PlusOutlined />
        </template>
        新增知识
      </a-button>
    </div>
    <a-table
      row-key="documentId"
      :columns="documentColumns"
      :data-source="documents"
      :loading="docLoading"
      :pagination="{ pageSize: 6, showSizeChanger: false }"
      :scroll="{ x: 1260 }"
      @row="documentRow"
    >
      <template #emptyText>
        <a-empty description="暂无文档，请通过新增知识上传文件" />
      </template>
      <template #bodyCell="{ column, record }">
        <template v-if="column.dataIndex === 'title'">
          <div class="main-cell">
            <strong>{{ record.title }}</strong>
            <span>{{ record.remark || '暂无说明' }}</span>
          </div>
        </template>
        <template v-else-if="column.dataIndex === 'sourceType'">
          {{ knowledgeStatusLabel(KNOWLEDGE_DICT.sourceType, record.sourceType) }}
        </template>
        <template v-else-if="column.dataIndex === 'tags'">
          <a-space v-if="record.tags?.length" wrap><a-tag v-for="tag in record.tags" :key="tag" color="blue">{{ tag }}</a-tag></a-space>
          <span v-else>—</span>
        </template>
        <template v-else-if="column.dataIndex === 'status'">
          <a-tag :color="knowledgeStatusColor(KNOWLEDGE_DICT.documentStatus, record.status)">
            {{ knowledgeStatusLabel(KNOWLEDGE_DICT.documentStatus, record.status) }}
          </a-tag>
        </template>
        <template v-else-if="column.dataIndex === 'updatedAt'">
          {{ formatDateTime(record.updatedAt) }}
        </template>
        <template v-else-if="column.key === 'operation'">
          <a-space @click.stop>
            <a-button size="small" @click="selectDocument(record)">
              版本
            </a-button>
            <a-button v-if="allowed('ai:knowledge:api:update')" size="small" @click="previewRechunk(record)">重新分片</a-button>
            <a-button v-if="allowed('ai:knowledge:api:update')" size="small" @click="openEditDocument(record)">
              编辑
            </a-button>
            <a-button v-if="allowed('ai:knowledge:api:delete')" size="small" danger @click="confirmDeleteDocument(record)">
              删除
            </a-button>
          </a-space>
        </template>
      </template>
    </a-table>

    <a-modal v-model:open="rechunkOpen" title="重新分片" ok-text="创建草稿版本" cancel-text="取消"
      :confirm-loading="rechunkLoading" :ok-button-props="{ disabled: !rechunkResult || rechunkLoading }" @ok="createRechunk">
      <a-alert type="info" show-icon message="使用已保存的解析文本生成新草稿。原文和当前生效版本保留；确认发布并完成索引后新版本才生效。" style="margin-bottom: 16px" />
      <a-space wrap>
        <span>分片长度</span><a-input-number v-model:value="rechunkForm.maxChunkLength" :min="100" :max="4000" @change="rechunkResult = null" />
        <span>重叠长度</span><a-input-number v-model:value="rechunkForm.overlapLength" :min="0" :max="2000" @change="rechunkResult = null" />
        <span>从第</span><a-input-number v-model:value="rechunkSampleStart" :min="1" :max="rechunkResult?.chunkCount || undefined" /><span>片查看</span>
        <a-button :loading="rechunkLoading" @click="refreshRechunk">重新预览</a-button>
      </a-space>
      <p v-if="rechunkResult">预计 {{ rechunkResult.chunkCount }} 个分片，以下最多展示 50 个：</p>
      <div v-if="rechunkResult" style="max-height: 360px; overflow: auto">
        <article v-for="chunk in rechunkResult.chunkSamples" :key="chunk.chunkNo" class="chunk-preview-card">
          <span>分片 {{ chunk.chunkNo }} · {{ describeChunkMetadata(chunk.metadataJson) }}</span><p>{{ chunk.chunkText }}</p>
        </article>
      </div>
    </a-modal>

    <a-modal
      class="knowledge-upload-modal"
      :open="uploadWizardVisible"
      :footer="null"
      :width="1080"
      destroy-on-close
      @cancel="closeUploadWizard"
    >
      <section class="upload-wizard">
        <header class="wizard-header">
          <a-button type="link" class="back-button" @click="uploadStep === 0 ? closeUploadWizard() : goUploadStep(uploadStep - 1)">
            <ArrowLeftOutlined />
          </a-button>
          <h2>新增知识</h2>
        </header>

        <a-steps :current="uploadStep" class="wizard-steps">
          <a-step title="上传文件" />
          <a-step title="文档解析和分段策略" />
          <a-step title="完成" />
        </a-steps>

        <div v-if="uploadStep === 0" class="wizard-step-body upload-file-step">
          <section class="language-panel">
            <span>选择文档语种：</span>
            <a-select
              v-model:value="uploadForm.language"
              class="language-select"
              :disabled="sourceLanguageOptions.length === 0"
              :placeholder="sourceLanguageOptions.length ? '请选择语种' : '未配置语种字典'"
            >
              <a-select-option v-for="item in sourceLanguageOptions" :key="item.value" :value="item.value">{{ item.label }}</a-select-option>
            </a-select>
          </section>

          <section class="language-panel source-panel">
            <span>上传方式：</span>
            <a-radio-group v-model:value="uploadSource">
              <a-radio-button value="local">本地文件</a-radio-button>
              <a-radio-button value="resource">在线资源</a-radio-button>
            </a-radio-group>
          </section>

          <template v-if="uploadSource === 'local'">
            <a-upload-dragger
              v-if="!uploadFile"
              :before-upload="beforeUploadKnowledgeFile"
              :show-upload-list="false"
              :disabled="uploadPolicyLoading"
              accept=".doc,.docx,.pdf,.md,.txt,.xls,.xlsx,.ppt,.pptx,.png,.jpg,.jpeg,.webp,.gif,.bmp,.tif,.tiff"
              class="upload-dropzone"
            >
              <p class="ant-upload-drag-icon">
                <InboxOutlined />
              </p>
              <p class="ant-upload-text">点击上传或拖拽文件至此处</p>
              <p class="ant-upload-hint">
                支持 PDF、Office、文本和图片；图片及 PPT 请选择 OCR。最多 1 个文件，文件不超过 {{ uploadPolicy.maxFileLabel }}。
              </p>
            </a-upload-dragger>

            <section v-else class="selected-file-card">
              <div class="file-main">
                <FileTextOutlined />
                <div>
                  <strong>{{ uploadFile.name }}</strong>
                  <span>{{ formatFileSize(uploadFile.size) }}</span>
                </div>
              </div>
              <a-button type="text" danger @click="removeUploadFile">
                <DeleteOutlined />
              </a-button>
            </section>
          </template>

          <section v-else class="resource-picker-panel">
            <div class="resource-picker-row">
              <a-select
                :value="uploadResourceId"
                class="resource-select"
                show-search
                allow-clear
                :filter-option="filterResourceOption"
                :loading="resourceLoading"
                :options="resourceSelectOptions"
                placeholder="从已上传资源中选择文件"
                @change="handleResourceSelect"
              />
              <a-button type="link" @click="goResourceManage">
                <template #icon><CloudUploadOutlined /></template>
                上传新的本地文件
              </a-button>
            </div>
            <p v-if="!resourceLoading && resourceSelectOptions.length === 0" class="resource-empty-hint">
              暂无可用的文档资源，可先前往资源管理上传 DOC、DOCX、PDF、MD、TXT、XLS、XLSX 文件
            </p>
            <section v-if="selectedFileMeta" class="selected-file-card">
              <div class="file-main">
                <FileTextOutlined />
                <div>
                  <strong>{{ selectedFileMeta.name }}</strong>
                  <span>{{ formatFileSize(selectedFileMeta.size) }}</span>
                </div>
              </div>
              <div class="resource-file-extra">
                <a-tag v-if="selectedFileMeta.mimeType" color="blue">{{ selectedFileMeta.mimeType }}</a-tag>
                <a-tag>在线资源</a-tag>
              </div>
            </section>
          </section>

          <div v-if="selectedFileMeta" class="two-col upload-title-grid">
            <a-form-item label="文档名称" required>
              <a-input v-model:value="uploadForm.title" placeholder="默认取文件名，可修改" />
            </a-form-item>
            <a-form-item label="知识ID">
              <a-input v-model:value="uploadForm.documentCode" placeholder="留空自动生成" />
            </a-form-item>
          </div>
        </div>

        <div v-else-if="uploadStep === 1" class="wizard-step-body segment-step">
          <section class="segment-config">
            <h3>分段策略</h3>
            <p>设置预处理和分段策略，预览分段会真实调用后端解析和分片。</p>
            <a-form-item label="文档解析方式"><a-select v-model:value="uploadForm.parseMode"><a-select-option value="LOCAL">本地文本解析</a-select-option><a-select-option value="OCR">DeepSeek OCR 识别</a-select-option></a-select></a-form-item>
            <a-form-item v-if="uploadForm.parseMode === 'OCR'" label="OCR 模型" required><a-select v-model:value="uploadForm.ocrConfigId" placeholder="请先在模型配置中添加 OCR"><a-select-option v-for="item in ocrModels" :key="item.id" :value="item.id">{{ item.name }}</a-select-option></a-select><p>文件将发送至所选 OCR 服务；大文档可能需要较长时间。</p></a-form-item>
            <a-radio-group v-model:value="uploadForm.chunkStrategy" class="segment-options">
              <label v-for="item in uploadStrategyOptions" :key="item.value" class="segment-option">
                <a-radio :value="item.value">{{ item.label }}</a-radio>
              </label>
            </a-radio-group>
            <a-empty v-if="uploadStrategyOptions.length === 0" description="未配置分片策略字典" />

            <div v-if="isCustomChunkStrategy" class="custom-segment-grid">
              <a-form-item label="分段最大长度">
                <a-input-number v-model:value="uploadForm.maxChunkLength" :min="100" :max="4000" addon-after="字符" />
              </a-form-item>
              <a-form-item label="分段重叠长度">
                <a-input-number v-model:value="uploadForm.overlapLength" :min="0" :max="2000" addon-after="字符" />
              </a-form-item>
            </div>

            <div class="preprocess-panel">
              <strong>文本预处理规则</strong>
              <a-checkbox v-model:checked="uploadForm.normalizeWhitespace">合并连续空格和制表符，保留章节换行</a-checkbox>
              <a-checkbox v-model:checked="uploadForm.removeUrlAndEmail">删除所有 URL 和电子邮件地址</a-checkbox>
            </div>

            <a-button type="primary" ghost :loading="uploadPreviewLoading" @click="previewUploadChunks">
              预览分段
            </a-button>
          </section>

          <section class="segment-preview">
            <div class="preview-title">
              <span>预览</span>
              <a-tag>{{ uploadPreviewChunks.length }} 分段</a-tag>
            </div>
            <div v-if="uploadPreviewLoading" class="preview-state">正在处理分段，请稍候...</div>
            <a-empty v-else-if="uploadPreviewChunks.length === 0" description="没有有效的切片" />
            <div v-else class="chunk-preview-list">
              <article v-for="chunk in uploadPreviewChunks" :key="chunk.chunkNo" class="chunk-preview-card">
                <span>分片 {{ chunk.chunkNo }}</span>
                <div v-if="describeChunkMetadata(chunk.metadataJson)">{{ describeChunkMetadata(chunk.metadataJson) }}</div>
                <p>{{ chunk.chunkText }}</p>
              </article>
            </div>
          </section>
        </div>

        <div v-else class="wizard-step-body completion-step">
          <a-result
            status="success"
            title="知识已创建"
            :sub-title="`已创建 ${uploadCreatedChunkCount || uploadPreviewChunks.length} 个分片，当前为草稿版本，发布后才会写入 Milvus 并参与召回。`"
          />
        </div>

        <footer class="wizard-footer">
          <template v-if="uploadStep === 0">
            <a-button @click="closeUploadWizard">取消</a-button>
            <a-button type="primary" @click="goUploadStep(1)">下一步</a-button>
          </template>
          <template v-else-if="uploadStep === 1">
            <a-button @click="goUploadStep(0)">上一步</a-button>
            <a-button :loading="uploadPreviewLoading" @click="previewUploadChunks">预览分段</a-button>
            <a-button type="primary" :loading="uploadSubmitting" @click="submitUploadKnowledge">确认创建</a-button>
          </template>
          <template v-else>
            <a-button type="primary" @click="closeUploadWizard">完成</a-button>
          </template>
        </footer>
      </section>
    </a-modal>

    <a-modal
      :title="editingDocument ? '编辑文档' : '新增文档'"
      :open="documentModalVisible"
      :confirm-loading="saving"
      ok-text="确定"
      cancel-text="取消"
      @ok="saveDocument"
      @cancel="documentModalVisible = false"
    >
      <a-form layout="vertical">
        <div class="two-col">
          <a-form-item label="文档编码" required>
            <a-input v-model:value="documentForm.documentCode" :disabled="Boolean(editingDocument)" placeholder="例如 PRODUCT_FAQ_001" />
          </a-form-item>
          <a-form-item label="文档标题" required>
            <a-input v-model:value="documentForm.title" placeholder="请输入文档标题" />
          </a-form-item>
        </div>
        <div class="two-col">
          <a-form-item label="来源类型">
            <a-select v-model:value="documentForm.sourceType" :disabled="sourceTypeOptions.length === 0" :placeholder="sourceTypeOptions.length ? '请选择来源类型' : '未配置来源类型字典'">
              <a-select-option v-for="item in sourceTypeOptions" :key="item.value" :value="item.value">{{ item.label }}</a-select-option>
            </a-select>
          </a-form-item>
          <a-form-item label="语种">
            <a-input v-model:value="documentForm.language" placeholder="例如 zh-CN" />
          </a-form-item>
        </div>
        <a-form-item label="来源地址">
          <a-input v-model:value="documentForm.sourceUri" placeholder="请输入文件地址、网页地址或来源说明" />
        </a-form-item>
        <a-form-item label="检索标签" extra="输入标签并按回车；第三方调用可按文档标签过滤。">
          <a-select v-model:value="documentForm.tags" mode="tags" :max-tag-count="5" placeholder="例如：产品、技术文档" />
        </a-form-item>
        <div class="two-col">
          <a-form-item label="状态">
            <a-select v-model:value="documentForm.status" :disabled="documentStatusOptions.length === 0" :placeholder="documentStatusOptions.length ? '请选择状态' : '未配置文档状态字典'">
              <a-select-option v-for="item in documentStatusOptions" :key="item.value" :value="item.value">{{ item.label }}</a-select-option>
            </a-select>
          </a-form-item>
        </div>
        <a-form-item label="备注">
          <a-textarea v-model:value="documentForm.remark" :rows="3" placeholder="请输入文档说明" />
        </a-form-item>
      </a-form>
    </a-modal>
  </div>
</template>

<style scoped>
.document-tab-toolbar {
  display: flex;
  justify-content: flex-end;
  margin-bottom: 12px;
}

.main-cell {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.main-cell span {
  color: var(--aic-text-secondary);
}

.two-col {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;
}

.knowledge-upload-modal :deep(.ant-modal-content) {
  padding: 0;
}

.upload-wizard {
  min-height: 640px;
  background: var(--aic-surface);
}

.wizard-header {
  display: flex;
  align-items: center;
  height: 64px;
  padding: 0 24px;
  border-bottom: 1px solid var(--aic-border);
}

.back-button {
  display: inline-flex;
  align-items: center;
  padding-left: 0;
  color: var(--aic-primary);
}

.wizard-header h2 {
  margin: 0 0 0 8px;
  font-size: 22px;
  font-weight: 600;
}

.wizard-steps {
  width: 640px;
  margin: 24px auto 26px;
}

.wizard-step-body {
  min-height: 430px;
}

.upload-file-step {
  width: 700px;
  margin: 0 auto;
}

.language-panel,
.selected-file-card {
  display: flex;
  align-items: center;
  padding: 16px 20px;
  border: 1px solid #d8dee9;
  border-radius: 6px;
}

.language-panel {
  gap: 14px;
  margin-bottom: 16px;
}

.source-panel :deep(.ant-radio-button-wrapper) {
  height: 32px;
}

.resource-picker-panel {
  margin-bottom: 16px;
}

.resource-picker-row {
  display: flex;
  gap: 8px;
  align-items: center;
}

.resource-select {
  flex: 1;
  min-width: 0;
}

.resource-empty-hint {
  margin: 10px 0 0;
  color: #8a94a6;
  font-size: 13px;
}

.resource-file-extra {
  display: flex;
  gap: 8px;
  align-items: center;
}

.resource-picker-panel .selected-file-card {
  margin-top: 12px;
}

.language-select {
  width: 220px;
}

.upload-dropzone {
  display: block;
}

.selected-file-card {
  justify-content: space-between;
  margin-bottom: 16px;
}

.file-main {
  display: flex;
  gap: 12px;
  align-items: center;
}

.file-main :deep(.anticon) {
  color: #00a854;
  font-size: 22px;
}

.file-main div {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.file-main span {
  color: #8a94a6;
}

.upload-title-grid {
  margin-top: 4px;
}

.segment-step {
  display: grid;
  grid-template-columns: 1fr 0.78fr;
  min-height: 470px;
  border-top: 1px solid var(--aic-border);
  border-bottom: 1px solid var(--aic-border);
}

.segment-config {
  padding: 32px 28px;
}

.segment-config h3 {
  margin: 0 0 6px;
  font-size: 18px;
}

.segment-config > p {
  margin: 0 0 18px;
  color: var(--aic-text-secondary);
}

.segment-options {
  display: grid;
  gap: 10px;
  margin-bottom: 18px;
}

.segment-option {
  display: flex;
  align-items: center;
  min-height: 46px;
  padding: 0 16px;
  border: 1px solid #d8dee9;
  border-radius: 6px;
  cursor: pointer;
}

.segment-option:has(.ant-radio-wrapper-checked) {
  border-color: var(--aic-primary-border);
}

.custom-segment-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 18px;
  margin-bottom: 18px;
}

.preprocess-panel {
  display: grid;
  gap: 10px;
  margin-bottom: 20px;
}

.segment-preview {
  min-width: 0;
  padding: 28px 24px;
  background: #f7f8fb;
  border-left: 1px solid var(--aic-border);
}

.preview-title {
  display: flex;
  gap: 10px;
  align-items: center;
  margin-bottom: 16px;
  color: #00875a;
}

.preview-state {
  display: grid;
  place-items: center;
  height: 260px;
  color: var(--aic-text-secondary);
}

.chunk-preview-list {
  display: grid;
  gap: 12px;
  max-height: 350px;
  overflow: auto;
}

.chunk-preview-card {
  padding: 12px;
  background: var(--aic-surface);
  border: 1px solid var(--aic-border);
  border-radius: 6px;
}

.chunk-preview-card span {
  color: var(--aic-primary);
  font-size: 12px;
}

.chunk-preview-card p {
  max-height: 120px;
  margin: 6px 0 0;
  overflow: auto;
  color: var(--aic-text-secondary);
  white-space: pre-wrap;
}

.completion-step {
  display: grid;
  place-items: center;
}

.wizard-footer {
  display: flex;
  justify-content: center;
  gap: 12px;
  padding: 16px 24px;
  border-top: 1px solid var(--aic-border);
}
</style>
