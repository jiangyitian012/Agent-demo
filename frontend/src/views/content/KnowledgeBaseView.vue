<script setup lang="ts">
import { useProductAccess } from '@/composables/useProductAccess';
const allowed = useProductAccess();
import { computed, onMounted, reactive, ref } from 'vue';
import { message, Modal } from 'ant-design-vue';
import type { TableColumnsType } from 'ant-design-vue';
import { ArrowLeftOutlined, DeleteOutlined, EditOutlined, PlusOutlined, SearchOutlined, } from '@ant-design/icons-vue';
import { createKnowledgeBase, deleteKnowledgeBase, updateKnowledgeBase, updateKnowledgeStatus, } from '@/services/knowledge';
import { queryStoreInstances } from '@/services/storage';
import { http } from '@/services/request';
import { useDict } from '@/composables/useDict';
import { KNOWLEDGE_DICT, knowledgeStatusColor, knowledgeStatusLabel, useKnowledgeDetail, type KnowledgeTabKey, } from '@/composables/useKnowledgeDetail';
import { formatDateTime } from '@/utils/date';
import { getRequestErrorMessage } from '@/utils/requestError';
import type { KnowledgeBase } from '@/types/knowledge';
import DocumentTab from '@/components/knowledge/DocumentTab.vue';
import ChunkTab from '@/components/knowledge/ChunkTab.vue';
import SearchTab from '@/components/knowledge/SearchTab.vue';
import QaTab from '@/components/knowledge/QaTab.vue';
import VersionTab from '@/components/knowledge/VersionTab.vue';
import { useUserStore } from '@/store/user';
import IndexTaskTab from '@/components/knowledge/IndexTaskTab.vue';
import EvaluationTab from '@/components/knowledge/EvaluationTab.vue';
import RecallTab from '@/components/knowledge/RecallTab.vue';
const { selectedKnowledge, activeTab, knowledgeList, loading, query, loadKnowledgeBases, selectKnowledge, backToKnowledgeList, } = useKnowledgeDetail();
const { loadDicts, getDictOptions } = useDict();
const saving = ref(false);
const knowledgeModalVisible = ref(false);
const editingKnowledge = ref<KnowledgeBase | null>(null);
const knowledgeUser = useUserStore();
const documentTabRef = ref<InstanceType<typeof DocumentTab> | null>(null);
const knowledgeForm = reactive({
    knowledgeCode: '',
    knowledgeName: '',
    description: '',
    businessScope: '',
    chunkStrategy: '',
    status: '',
    remark: '',
    vectorInstanceId: undefined as number | undefined,
    embeddingModelConfigId: undefined as number | undefined,
    rerankModelConfigId: undefined as number | undefined,
});
const vectorInstanceOptions = ref<{
    label: string;
    value: number;
}[]>([]);
const embeddingOptions = ref<{
    label: string;
    value: number;
}[]>([]);
const rerankOptions = ref<{
    label: string;
    value: number;
}[]>([]);
async function loadVectorInstances() {
    if (!allowed('ai:store-instance:api:list'))
        return;
    try {
        const res = await queryStoreInstances('VECTOR');
        vectorInstanceOptions.value = (res.data || [])
            .filter(function (item) {
            return item.instanceId !== undefined;
        })
            .map(function (item) {
            return ({
                label: `${item.instanceName || '未命名实例'} (${item.backendType || '—'})`,
                value: item.instanceId as number,
            });
        });
        const modelResponse = await http.get<any[]>('/retrieval-models');
        embeddingOptions.value = modelResponse.data.filter(function (item) { return item.modelType === 'EMBEDDING'; }).map(function (item) { return { label: item.name + ' · ' + item.dimension + ' 维', value: item.id }; });
        rerankOptions.value = modelResponse.data.filter(function (item) { return item.modelType === 'RERANK'; }).map(function (item) { return { label: item.name, value: item.id }; });
        if (!editingKnowledge.value) {
            knowledgeForm.embeddingModelConfigId = embeddingOptions.value[0]?.value;
            knowledgeForm.rerankModelConfigId = rerankOptions.value[0]?.value;
            knowledgeForm.vectorInstanceId = vectorInstanceOptions.value[0]?.value;
        }
    }
    catch {
        vectorInstanceOptions.value = [];
    }
}
const knowledgeStatusOptions = computed(function () {
    return getDictOptions(KNOWLEDGE_DICT.knowledgeStatus);
});
const knowledgeStatusFilterOptions = computed(function () {
    return getDictOptions(KNOWLEDGE_DICT.knowledgeStatus, true).map(function (item) {
        return (item.value === '' ? { ...item, label: '全部状态' } : item);
    });
});
const businessScopeOptions = computed(function () {
    return getDictOptions(KNOWLEDGE_DICT.businessScope);
});
const chunkStrategyOptions = computed(function () {
    return getDictOptions(KNOWLEDGE_DICT.chunkStrategy);
});
const knowledgeColumns: TableColumnsType = [
    { title: '知识库', dataIndex: 'knowledgeName', width: 260, fixed: 'left' },
    { title: '编码', dataIndex: 'knowledgeCode', width: 180 },
    { title: '使用范围', dataIndex: 'businessScope', width: 120 },
    { title: '文档数', dataIndex: 'documentCount', width: 100 },
    { title: '引用数', dataIndex: 'activeAgentCount', width: 120 },
    { title: '状态', dataIndex: 'status', width: 100 },
    { title: '更新时间', dataIndex: 'updatedAt', width: 180 },
    { title: '操作', key: 'operation', width: 280, fixed: 'right', align: 'right' },
];
const activeTabProxy = computed({
    get: function () {
        return activeTab.value;
    },
    set: function (value: string | number) {
        activeTab.value = value as KnowledgeTabKey;
    },
});
function resetKnowledgeForm() {
    Object.assign(knowledgeForm, {
        knowledgeCode: '',
        knowledgeName: '',
        description: '',
        businessScope: businessScopeOptions.value[0]?.value || '',
        chunkStrategy: chunkStrategyOptions.value[0]?.value || '',
        status: knowledgeStatusOptions.value[0]?.value || '',
        remark: '',
        vectorInstanceId: undefined,
        embeddingModelConfigId: undefined,
        rerankModelConfigId: undefined,
    });
}
function knowledgeRowClassName(record: KnowledgeBase) {
    return selectedKnowledge.value?.knowledgeId === record.knowledgeId ? 'selected-row' : '';
}
function knowledgeRow(record: KnowledgeBase) {
    return {
        onClick: function () {
            return selectKnowledge(record);
        },
    };
}
function openCreateKnowledge() {
    editingKnowledge.value = null;
    resetKnowledgeForm();
    knowledgeModalVisible.value = true;
    loadVectorInstances();
}
function openEditKnowledge(record: KnowledgeBase) {
    editingKnowledge.value = record;
    Object.assign(knowledgeForm, {
        knowledgeCode: record.knowledgeCode || '',
        knowledgeName: record.knowledgeName || '',
        description: record.description || '',
        businessScope: record.businessScope || '',
        chunkStrategy: record.chunkStrategy || '',
        status: record.status || '',
        remark: record.remark || '',
        vectorInstanceId: record.vectorInstanceId ?? undefined,
        embeddingModelConfigId: record.embeddingModelConfigId ?? undefined,
        rerankModelConfigId: record.rerankModelConfigId ?? undefined,
    });
    knowledgeModalVisible.value = true;
    loadVectorInstances();
}
async function saveKnowledge() {
    if (!knowledgeForm.knowledgeName.trim()) {
        message.warning('请输入知识库名称');
        return;
    }
    if (!editingKnowledge.value && !knowledgeForm.knowledgeCode.trim()) {
        message.warning('请输入知识库编码');
        return;
    }
    saving.value = true;
    try {
        const payload = {
            knowledgeCode: knowledgeForm.knowledgeCode.trim(),
            knowledgeName: knowledgeForm.knowledgeName.trim(),
            description: knowledgeForm.description.trim() || undefined,
            businessScope: knowledgeForm.businessScope || undefined,
            chunkStrategy: knowledgeForm.chunkStrategy || undefined,
            status: knowledgeForm.status || undefined,
            remark: knowledgeForm.remark.trim() || undefined,
            vectorInstanceId: knowledgeForm.vectorInstanceId ?? undefined,
            embeddingModelConfigId: knowledgeForm.embeddingModelConfigId ?? undefined,
            rerankModelConfigId: knowledgeForm.rerankModelConfigId ?? undefined,
        };
        const res = editingKnowledge.value?.knowledgeId
            ? await updateKnowledgeBase(editingKnowledge.value.knowledgeId, payload)
            : await createKnowledgeBase(payload);
        if (res.code === 200) {
            knowledgeModalVisible.value = false;
            message.success(editingKnowledge.value ? '知识库已更新' : '知识库已创建');
            await loadKnowledgeBases();
            if (!editingKnowledge.value && res.data) {
                await selectKnowledge(res.data);
            }
        }
    }
    catch (error) {
        message.warning({
            content: getRequestErrorMessage(error, '知识库保存失败'),
            key: 'request-error',
        });
    }
    finally {
        saving.value = false;
    }
}
function confirmDeleteKnowledge(record: KnowledgeBase) {
    if (!record.knowledgeId)
        return;
    Modal.confirm({
        title: '删除知识库',
        content: `确定删除“${record.knowledgeName}”吗？如果已被智能体绑定，后端会拒绝删除。`,
        okText: '删除',
        okType: 'danger',
        cancelText: '取消',
        async onOk() {
            try {
                const res = await deleteKnowledgeBase(record.knowledgeId!);
                if (res.code === 200) {
                    message.success('知识库已删除');
                    if (selectedKnowledge.value?.knowledgeId === record.knowledgeId) {
                        selectedKnowledge.value = null;
                    }
                    await loadKnowledgeBases();
                }
            }
            catch (error) {
                message.warning({
                    content: getRequestErrorMessage(error, '知识库删除失败'),
                    key: 'request-error',
                });
            }
        },
    });
}
async function toggleKnowledgeStatus(record: KnowledgeBase) {
    if (!record.knowledgeId)
        return;
    const nextStatus = record.status === 'ACTIVE' ? 'INACTIVE' : 'ACTIVE';
    try {
        const res = await updateKnowledgeStatus(record.knowledgeId, { status: nextStatus });
        if (res.code === 200) {
            message.success(nextStatus === 'ACTIVE' ? '知识库已启用' : '知识库已停用');
            await loadKnowledgeBases();
        }
    }
    catch (error) {
        message.warning({
            content: getRequestErrorMessage(error, '知识库状态更新失败'),
            key: 'request-error',
        });
    }
}
function resetQuery() {
    query.keyword = '';
    query.status = '';
    loadKnowledgeBases();
}
onMounted(async function () {
    try {
        await loadDicts(Object.values(KNOWLEDGE_DICT));
    }
    catch {
        message.warning('系统字典加载失败，已先加载知识库列表');
    }
    resetKnowledgeForm();
    await loadKnowledgeBases();
});
</script>

<template>
  <div class="knowledge-page">
    <section class="knowledge-header">
      <div class="page-title">
        <a-button v-if="selectedKnowledge" class="page-back" type="text" @click="backToKnowledgeList">
          <template #icon>
            <ArrowLeftOutlined />
          </template>
        </a-button>
        <div>
          <h1>{{ selectedKnowledge ? selectedKnowledge.knowledgeName : '知识库' }}</h1>
          <p v-if="selectedKnowledge">
            {{ selectedKnowledge.knowledgeCode }} · {{ knowledgeStatusLabel(KNOWLEDGE_DICT.knowledgeStatus, selectedKnowledge.status) }}
          </p>
          <p v-else>维护可召回的内容资产，智能体工作台只绑定已启用知识库。 <router-link to="/docs#rag-start">查看使用文档</router-link></p>
        </div>
      </div>
      <a-button v-if="(!selectedKnowledge) && allowed('ai:knowledge:api:create')" type="primary" @click="openCreateKnowledge">
        <template #icon>
          <PlusOutlined />
        </template>
        新增知识库
      </a-button>
      <a-button v-else-if="selectedKnowledge && allowed('ai:knowledge:api:create')" type="primary" @click="documentTabRef?.openUploadWizard()">
        <template #icon>
          <PlusOutlined />
        </template>
        新增知识
      </a-button>
    </section>

    <section v-if="!selectedKnowledge" class="knowledge-toolbar">
      <a-input v-model:value="query.keyword" class="toolbar-search" placeholder="搜索知识库名称 / 编码 / 描述" allow-clear @pressEnter="loadKnowledgeBases">
        <template #prefix>
          <SearchOutlined />
        </template>
      </a-input>
      <a-select v-model:value="query.status" class="toolbar-select" :options="knowledgeStatusFilterOptions" />
      <a-button type="primary" @click="loadKnowledgeBases">搜索</a-button>
      <a-button @click="resetQuery">重置</a-button>
    </section>

    <section class="knowledge-layout">
      <div v-if="!selectedKnowledge" class="knowledge-list-panel">
        <a-table
          row-key="knowledgeId"
          :columns="knowledgeColumns"
          :data-source="knowledgeList"
          :loading="loading"
          :pagination="{ pageSize: 8, showSizeChanger: false }"
          :scroll="{ x: 1280 }"
          :row-class-name="knowledgeRowClassName"
          @row="knowledgeRow"
        >
          <template #emptyText>
            <a-empty description="暂无知识库，请新增真实知识库后再绑定到智能体" />
          </template>
            <template #bodyCell="{ column, record }">
              <template v-if="column.dataIndex === 'knowledgeName'">
                <div class="main-cell">
                <button class="knowledge-name-button" type="button" @click.stop="selectKnowledge(record)">
                  {{ record.knowledgeName }}
                </button>
                <span>{{ record.description || '暂无描述' }}</span>
              </div>
            </template>
            <template v-else-if="column.dataIndex === 'businessScope'">
              {{ knowledgeStatusLabel(KNOWLEDGE_DICT.businessScope, record.businessScope) }}
            </template>
            <template v-else-if="column.dataIndex === 'activeAgentCount'">
              {{ record.activeAgentCount || 0 }} 个智能体
            </template>
            <template v-else-if="column.dataIndex === 'status'">
              <a-tag :color="knowledgeStatusColor(KNOWLEDGE_DICT.knowledgeStatus, record.status)">
                {{ knowledgeStatusLabel(KNOWLEDGE_DICT.knowledgeStatus, record.status) }}
              </a-tag>
            </template>
            <template v-else-if="column.dataIndex === 'updatedAt'">
              {{ formatDateTime(record.updatedAt) }}
            </template>
            <template v-else-if="column.key === 'operation'">
              <a-space @click.stop>
                <a-button type="primary" size="small" @click="selectKnowledge(record)">
                  进入
                </a-button>
                <a-button v-if="allowed('ai:knowledge:api:update')" size="small" @click="openEditKnowledge(record)">
                  <template #icon>
                    <EditOutlined />
                  </template>
                  编辑
                </a-button>
                <a-popconfirm v-if="allowed('ai:knowledge:api:update')"
                  :title="record.status === 'ACTIVE' ? '确认停用该知识库？' : '确认启用该知识库？'"
                  ok-text="确定"
                  cancel-text="取消"
                  @confirm="toggleKnowledgeStatus(record)"
                >
                  <a-button size="small">
                    {{ record.status === 'ACTIVE' ? '停用' : '启用' }}
                  </a-button>
                </a-popconfirm>
                <a-button v-if="allowed('ai:knowledge:api:delete')" size="small" danger @click="confirmDeleteKnowledge(record)">
                  <template #icon>
                    <DeleteOutlined />
                  </template>
                  删除
                </a-button>
              </a-space>
            </template>
          </template>
        </a-table>
      </div>

      <div v-else class="knowledge-detail-panel">
        <template v-if="selectedKnowledge">
          <a-tabs v-model:activeKey="activeTabProxy">
            <a-tab-pane key="documents" tab="原始文档">
              <DocumentTab ref="documentTabRef" />
            </a-tab-pane>
            <a-tab-pane key="chunks" tab="切片详情">
              <ChunkTab />
            </a-tab-pane>
            <a-tab-pane v-if="allowed('ai:knowledge:api:recall')" key="search" tab="知识检索">
              <SearchTab />
            </a-tab-pane>
            <a-tab-pane v-if="allowed('ai:knowledge:api:qa')" key="qa" tab="知识问答">
              <QaTab />
            </a-tab-pane>
            <a-tab-pane key="versions" tab="版本信息">
              <VersionTab />
            </a-tab-pane>
            <a-tab-pane v-if="allowed('ai:knowledge:api:audit')" key="recall" tab="召回测试">
              <RecallTab />
            </a-tab-pane>
            <a-tab-pane v-if="knowledgeUser.hasPermission('ai:knowledge:api:audit')" key="tasks" tab="处理任务">
              <IndexTaskTab v-if="activeTab === 'tasks' && selectedKnowledge.knowledgeId" :key="selectedKnowledge.knowledgeId" :knowledge-id="selectedKnowledge.knowledgeId" />
            </a-tab-pane>
            <a-tab-pane v-if="knowledgeUser.hasPermission('ai:knowledge:api:recall')" key="evaluation" tab="效果对比">
              <EvaluationTab v-if="selectedKnowledge.knowledgeId" :key="selectedKnowledge.knowledgeId" :knowledge-id="selectedKnowledge.knowledgeId" />
            </a-tab-pane>
          </a-tabs>
        </template>
      </div>
    </section>

    <a-modal
      :title="editingKnowledge ? '编辑知识库' : '新增知识库'"
      :open="knowledgeModalVisible"
      :confirm-loading="saving"
      :width="720"
      ok-text="确定"
      cancel-text="取消"
      @ok="saveKnowledge"
      @cancel="knowledgeModalVisible = false"
    >
      <a-form layout="vertical">
        <div class="two-col">
          <a-form-item label="知识库编码" required>
            <a-input v-model:value="knowledgeForm.knowledgeCode" :disabled="Boolean(editingKnowledge)" placeholder="例如 PRODUCT_FAQ" />
          </a-form-item>
          <a-form-item label="知识库名称" required>
            <a-input v-model:value="knowledgeForm.knowledgeName" placeholder="请输入知识库名称" />
          </a-form-item>
        </div>
        <a-form-item label="描述">
          <a-textarea v-model:value="knowledgeForm.description" :rows="3" placeholder="请输入知识库用途和边界" />
        </a-form-item>
        <div class="two-col">
          <a-form-item label="使用范围">
            <a-select v-model:value="knowledgeForm.businessScope" :disabled="businessScopeOptions.length === 0" :placeholder="businessScopeOptions.length ? '请选择使用范围' : '未配置使用范围字典'">
              <a-select-option v-for="item in businessScopeOptions" :key="item.value" :value="item.value">{{ item.label }}</a-select-option>
            </a-select>
          </a-form-item>
        </div>
        <div class="two-col">
          <a-form-item label="分片策略">
            <a-select v-model:value="knowledgeForm.chunkStrategy" :disabled="chunkStrategyOptions.length === 0" :placeholder="chunkStrategyOptions.length ? '请选择分片策略' : '未配置分片策略字典'">
              <a-select-option v-for="item in chunkStrategyOptions" :key="item.value" :value="item.value">{{ item.label }}</a-select-option>
            </a-select>
          </a-form-item>
          <a-form-item label="向量实例">
            <a-select
              v-model:value="knowledgeForm.vectorInstanceId"
              allow-clear
              :options="vectorInstanceOptions"
              placeholder="默认实例（留空使用系统配置）"
            />
          </a-form-item>
        </div>
        <div class="two-col">
          <a-form-item label="向量模型" extra="发布文档后使用该模型建立向量索引。">
            <a-select v-model:value="knowledgeForm.embeddingModelConfigId" allow-clear :options="embeddingOptions" placeholder="请先在模型配置中添加" />
          </a-form-item>
          <a-form-item label="重排序模型" extra="对召回的候选分片进行精排。">
            <a-select v-model:value="knowledgeForm.rerankModelConfigId" allow-clear :options="rerankOptions" placeholder="请先在模型配置中添加" />
          </a-form-item>
        </div>
        <div class="two-col">
          <a-form-item label="状态">
            <a-select v-model:value="knowledgeForm.status" :disabled="knowledgeStatusOptions.length === 0" :placeholder="knowledgeStatusOptions.length ? '请选择状态' : '未配置状态字典'">
              <a-select-option v-for="item in knowledgeStatusOptions" :key="item.value" :value="item.value">{{ item.label }}</a-select-option>
            </a-select>
          </a-form-item>
          <a-form-item v-if="editingKnowledge?.vectorCollection" label="向量集合">
            <a-input :value="editingKnowledge.vectorCollection" disabled addon-after="系统自动生成" />
          </a-form-item>
        </div>
        <a-form-item label="备注">
          <a-input v-model:value="knowledgeForm.remark" placeholder="请输入备注" />
        </a-form-item>
      </a-form>
    </a-modal>
  </div>
</template>

<style scoped>
.knowledge-page {
  min-height: calc(100vh - 96px);
  padding: 24px 24px 44px;
  background: var(--aic-surface-muted);
  color: var(--aic-text);
}

.knowledge-header,
.knowledge-toolbar,
.knowledge-list-panel,
.knowledge-detail-panel {
  background: var(--aic-surface);
}

.knowledge-header {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  padding: 28px 32px;
  border-bottom: 1px solid var(--aic-border);
}

.page-title {
  display: flex;
  gap: 10px;
  align-items: flex-start;
}

.page-back {
  margin-top: 2px;
  color: var(--aic-primary);
}

.page-title h1 {
  margin: 0 0 8px;
  font-size: 24px;
  font-weight: 600;
}

.page-title p,
.main-cell span {
  margin: 0;
  color: var(--aic-text-secondary);
}

.knowledge-toolbar {
  display: flex;
  gap: 10px;
  align-items: center;
  padding: 16px 32px;
  border-bottom: 1px solid var(--aic-border);
}

.toolbar-search {
  width: 360px;
}

.toolbar-select {
  width: 160px;
}

.knowledge-layout {
  display: grid;
  grid-template-columns: 1fr;
  gap: 16px;
  margin-top: 16px;
}

.knowledge-list-panel,
.knowledge-detail-panel {
  min-width: 0;
  padding: 18px 24px 24px;
}

.knowledge-detail-panel {
  min-height: 320px;
}

.main-cell {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.knowledge-name-button {
  width: fit-content;
  max-width: 100%;
  padding: 0;
  color: var(--aic-text);
  font: inherit;
  font-weight: 600;
  text-align: left;
  background: transparent;
  border: 0;
  cursor: pointer;
}

.knowledge-name-button:hover {
  color: var(--aic-primary);
}

.two-col {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;
}

:deep(.selected-row > td) {
  background: #f0f6ff !important;
}

@media (max-width: 768px) {
  .knowledge-page {
    padding: 20px 16px 36px;
  }

  .knowledge-header,
  .knowledge-toolbar {
    padding-right: 18px;
    padding-left: 18px;
  }

  .knowledge-header,
  .knowledge-toolbar {
    flex-wrap: wrap;
  }

  .toolbar-search,
  .toolbar-select {
    width: 100%;
  }
}
</style>
