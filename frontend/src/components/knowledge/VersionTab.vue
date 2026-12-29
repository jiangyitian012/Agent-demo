<script setup lang="ts">
import { useProductAccess } from '@/composables/useProductAccess';
import RagTableQuery from './RagTableQuery.vue';
const allowed = useProductAccess();
import { http } from '@/services/request';
import { h, reactive } from 'vue';
import { Input, message, Modal } from 'ant-design-vue';
import type { TableColumnsType } from 'ant-design-vue';
import { offlineKnowledgeVersion, publishKnowledgeVersion } from '@/services/knowledge';
import { KNOWLEDGE_DICT, knowledgeStatusColor, knowledgeStatusLabel, useKnowledgeDetail, } from '@/composables/useKnowledgeDetail';
import { formatDateTime } from '@/utils/date';
import { getRequestErrorMessage } from '@/utils/requestError';
import type { KnowledgeVersion, KnowledgeVersionActionPayload } from '@/types/knowledge';
const { selectedDocument, versions, versionLoading, loadVersions, loadDocuments, loadKnowledgeBases, selectVersion, } = useKnowledgeDetail();
const versionColumns: TableColumnsType = [
    { title: '版本', dataIndex: 'versionNo', width: 140, fixed: 'left' },
    { title: '发布目标', dataIndex: 'desiredStatus', width: 120 },
    { title: '向量状态', dataIndex: 'effectiveVectorStatus', width: 120 },
    { title: '审核状态', dataIndex: 'auditStatus', width: 120 },
    { title: '分片数', dataIndex: 'chunkCount', width: 90 },
    { title: '更新时间', dataIndex: 'updatedAt', width: 180 },
    { title: '操作', key: 'operation', width: 300, fixed: 'right', align: 'right' },
];
function versionRow(record: KnowledgeVersion) {
    return {
        onClick: function () {
            return selectVersion(record);
        },
    };
}
/** 从原件重建历史版本，不直接切换线上数据。 */
function restoreVersion(record: KnowledgeVersion) {
    const key = crypto.randomUUID().replaceAll('-', '');
    Modal.confirm({
        title: '从历史原件重建草稿',
        content: '系统将重新解析原文件并建立索引。当前发布版本保持不变，新草稿需要另行发布。',
        okText: '重建草稿', cancelText: '取消',
        async onOk() {
            const form = new FormData();
            form.append('requestKey', key);
            try {
                await http.postMultipart('/knowledge/rag/imports/restore/' + record.versionId, form);
                message.success('已提交重建任务，可在文档的“导入新版本”中查看进度');
                await loadVersions();
            } catch (error) {
                message.error(getRequestErrorMessage(error, '重建失败'));
            }
        },
    });
}
async function publishVersion(record: KnowledgeVersion) {
    if (!record.versionId)
        return;
    const action = await requestVersionAction('发布知识版本', '发布后可被智能体绑定和召回，请填写操作原因。');
    if (!action)
        return;
    try {
        const res = await publishKnowledgeVersion(record.versionId, action);
        if (res.code === 200) {
            message.success(record.effectiveVectorStatus === 'INDEXED' ? '版本已发布' : '发布已提交，请到处理任务查看索引进度');
            await Promise.all([loadVersions(), loadDocuments(), loadKnowledgeBases()]);
        }
    }
    catch (error) {
        message.warning({
            content: getRequestErrorMessage(error, '版本发布失败'),
            key: 'request-error',
        });
    }
}
async function offlineVersion(record: KnowledgeVersion) {
    if (!record.versionId)
        return;
    const action = await requestVersionAction('下线知识版本', '下线后关联智能体可能无法继续召回该版本内容，请填写操作原因。');
    if (!action)
        return;
    try {
        const res = await offlineKnowledgeVersion(record.versionId, action);
        if (res.code === 200) {
            message.success('下线已提交，请到处理任务查看处理进度');
            await Promise.all([loadVersions(), loadDocuments(), loadKnowledgeBases()]);
        }
    }
    catch (error) {
        message.warning({
            content: getRequestErrorMessage(error, '版本下线失败'),
            key: 'request-error',
        });
    }
}
function requestVersionAction(title: string, description: string): Promise<KnowledgeVersionActionPayload | null> {
    const form = reactive({
        reason: '',
        reviewComment: '',
    });
    return new Promise(function (resolve) {
        Modal.confirm({
            title,
            width: 520,
            content: function () {
                return h('div', { class: 'version-action-form' }, [
                    h('p', { class: 'version-action-desc' }, description),
                    h('label', { class: 'version-action-label' }, '操作原因'),
                    h(Input.TextArea, {
                        value: form.reason,
                        placeholder: '请输入操作原因',
                        rows: 3,
                        maxlength: 512,
                        onChange: function (event: Event) {
                            form.reason = (event.target as HTMLTextAreaElement).value;
                        },
                    }),
                    h('label', { class: 'version-action-label' }, '审批备注'),
                    h(Input.TextArea, {
                        value: form.reviewComment,
                        placeholder: '请输入审批备注',
                        rows: 2,
                        maxlength: 512,
                        onChange: function (event: Event) {
                            form.reviewComment = (event.target as HTMLTextAreaElement).value;
                        },
                    }),
                ]);
            },
            okText: '确定',
            cancelText: '取消',
            onOk: function () {
                if (!form.reason.trim()) {
                    message.warning('请输入操作原因');
                    return Promise.reject(new Error('操作原因不能为空'));
                }
                resolve({
                    reason: form.reason.trim(),
                    reviewComment: form.reviewComment.trim() || undefined,
                });
                return undefined;
            },
            onCancel: function () {
                return resolve(null);
            },
        });
    });
}
</script>

<template>
  <div class="version-tab">
    <div class="tab-actions">
      <span>{{ selectedDocument ? `当前文档：${selectedDocument.title}` : '请先在原始文档列表选择文档' }}</span>
      <span>可在文档列表选择“导入新版本”；新版本准备和发布前，已生效的旧版本继续用于检索。</span>
    </div>
    <a-table
      row-key="versionId"
      :columns="versionColumns"
      :data-source="versions"
      :loading="versionLoading"
      :pagination="{ pageSize: 6, showSizeChanger: false }"
      :scroll="{ x: 1100 }"
      @row="versionRow"
    >
      <template #emptyText>
        <a-empty description="暂无版本，请通过“新增知识”上传文件生成草稿版本" />
      </template>
      <template #bodyCell="{ column, record }">
        <template v-if="column.dataIndex === 'desiredStatus'">
          <a-tag :color="knowledgeStatusColor(KNOWLEDGE_DICT.documentStatus, (record.desiredStatus || record.publishStatus))">
            {{ knowledgeStatusLabel(KNOWLEDGE_DICT.documentStatus, (record.desiredStatus || record.publishStatus)) }}
          </a-tag>
        </template>
        <template v-else-if="column.dataIndex === 'effectiveVectorStatus'">
          <a-tag :color="record.effectiveVectorStatus === 'INDEXED' ? 'green' : 'default'">
            {{ ({ INDEXED: '已索引', ABSENT: '未索引', FAILED: '失败', PENDING: '待处理', INDEXING: '索引中' } as Record<string, string>)[record.effectiveVectorStatus] || record.effectiveVectorStatus || '—' }}
          </a-tag>
        </template>
        <template v-else-if="column.dataIndex === 'updatedAt'">
          {{ formatDateTime(record.updatedAt) }}
        </template>
        <template v-else-if="column.key === 'operation'">
          <a-space @click.stop>
            <a-button size="small" @click="selectVersion(record)">
              分片
            </a-button>
            <RagTableQuery v-if="(record.desiredStatus || record.publishStatus) === 'PUBLISHED' && allowed('ai:knowledge:api:recall') && allowed('ai:knowledge:api:audit')" :version-id="record.versionId" />
            <a-button v-if="record.restoreFromSource && allowed('ai:knowledge:api:create')" size="small" @click="restoreVersion(record)">恢复为草稿</a-button>
            <a-button v-else-if="!record.restoreFromSource && (record.desiredStatus || record.publishStatus) !== 'PUBLISHED' && allowed('ai:knowledge:api:publish')" size="small" type="primary" ghost @click="publishVersion(record)">
              发布
            </a-button>
            <a-button v-else-if="(record.desiredStatus || record.publishStatus) === 'PUBLISHED' && allowed('ai:knowledge:api:publish')" size="small" @click="offlineVersion(record)">
              下线
            </a-button>
          </a-space>
        </template>
      </template>
    </a-table>
  </div>
</template>

<style scoped>
.tab-actions {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  margin-bottom: 12px;
  color: var(--aic-text-secondary);
}
</style>

<style>
.version-action-form {
  display: grid;
  gap: 8px;
}

.version-action-desc {
  margin: 0 0 4px;
  color: var(--aic-text-secondary);
}

.version-action-label {
  margin-top: 8px;
  color: var(--aic-text);
  font-size: 13px;
  font-weight: 500;
}
</style>
