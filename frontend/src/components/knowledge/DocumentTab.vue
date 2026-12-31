<script setup lang="ts">
import { useProductAccess } from '@/composables/useProductAccess';
const allowed = useProductAccess();
import { computed, reactive, ref } from 'vue';
import { message, Modal } from 'ant-design-vue';
import type { TableColumnsType } from 'ant-design-vue';
import { createKnowledgeDocument, deleteKnowledgeDocument, updateKnowledgeDocument } from '@/services/knowledge';
import RagExcelImport from './RagExcelImport.vue';
import { useDict } from '@/composables/useDict';
import { KNOWLEDGE_DICT, knowledgeStatusColor, knowledgeStatusLabel, useKnowledgeDetail, } from '@/composables/useKnowledgeDetail';
import { formatDateTime } from '@/utils/date';
import { getRequestErrorMessage } from '@/utils/requestError';
import type { KnowledgeDocument } from '@/types/knowledge';
const { selectedKnowledge, selectedDocument, documents, versions, chunks, docLoading, loadDocuments, loadKnowledgeBases, loadVersions, selectDocument, } = useKnowledgeDetail();
const { getDictOptions } = useDict();
const saving = ref(false);
const documentModalVisible = ref(false);
const editingDocument = ref<KnowledgeDocument | null>(null);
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
const documentStatusOptions = computed(function () {
    return getDictOptions(KNOWLEDGE_DICT.documentStatus);
});
const sourceTypeOptions = computed(function () {
    return getDictOptions(KNOWLEDGE_DICT.sourceType);
});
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
function documentRow(record: KnowledgeDocument) {
    return {
        onClick: function () {
            return selectDocument(record);
        },
    };
}

// 两处“新增知识”复用同一窗口，运营只选择文件，服务端判定版面和切分方式。
const importer = ref<InstanceType<typeof RagExcelImport> | null>(null);
function openUploadWizard() {
    void importer.value?.openImport();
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

/** 自动导入完成后刷新文档和当前已选文档的版本列表。 */
async function refreshAfterAutomaticImport() {
    await loadDocuments();
    if (selectedDocument.value?.documentId) await loadVersions();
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
    <div class="document-tab-toolbar library-bar">
      <p>文档按版本维护，发布后可用于智能体检索。</p>
      <RagExcelImport ref="importer" v-if="allowed('ai:knowledge:api:create')" :knowledge-id="selectedKnowledge?.knowledgeId" @completed="loadDocuments" />
    </div>
    <a-table
      class="library-table"
      row-key="documentId"
      :columns="documentColumns"
      :data-source="documents"
      :loading="docLoading"
      :pagination="{ pageSize: 6, showSizeChanger: false }"
      :scroll="{ x: 1260 }"
      @row="documentRow"
    >
      <template #emptyText>
        <a-empty :description="allowed('ai:knowledge:api:create') ? '还没有原始文档，点击“新增知识”上传文件。' : '暂无可查看的原始文档'" />
      </template>
      <template #bodyCell="{ column, record }">
        <template v-if="column.dataIndex === 'title'">
          <div class="main-cell">
            <strong>{{ record.title }}</strong>
            <span v-if="record.remark">{{ record.remark }}</span>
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
          <a-space class="row-actions" :size="4" @click.stop>
            <a-button type="link" size="small" @click="selectDocument(record)">
              版本
            </a-button>
            <RagExcelImport v-if="allowed('ai:knowledge:api:create')" :knowledge-id="selectedKnowledge?.knowledgeId" :document-id="record.documentId" :document-title="record.title" @completed="refreshAfterAutomaticImport" />
            <a-button v-if="allowed('ai:knowledge:api:update')" type="link" size="small" @click="openEditDocument(record)">
              编辑
            </a-button>
            <a-button v-if="allowed('ai:knowledge:api:delete')" type="link" size="small" danger @click="confirmDeleteDocument(record)">
              删除
            </a-button>
          </a-space>
        </template>
      </template>
    </a-table>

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
.document-tab-toolbar { justify-content: space-between; }
.document-tab-toolbar p { margin: 0; font-size: 13px; color: var(--aic-text-muted); }

.main-cell {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.main-cell span {
  color: var(--aic-text-muted);
  font-size: 13px;
}

.two-col {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  column-gap: 16px;
}
@media (max-width: 760px) { .two-col { grid-template-columns: 1fr; } }
</style>
