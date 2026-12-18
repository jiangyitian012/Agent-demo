<script setup lang="ts">
import { onMounted, ref } from 'vue';
import { listMemoryTasks, retryMemoryTask, type MemoryExtractTask, type MemoryRule } from '@/services/memoryLibrary';
import { getRequestErrorMessage } from '@/utils/requestError';
import { formatDateTime } from '@/utils/date';
const props = defineProps<{ libraryId: string; rules: MemoryRule[] }>();
function ruleName(id: string) {
    const rule = props.rules.find(function (item) { return item.ruleId === id; });
    return rule?.name || id;
}
const rows = ref<MemoryExtractTask[]>([]);
const total = ref(0);
const page = ref(1);
const loading = ref(false);
const retrying = ref('');
const error = ref('');
const statuses: Record<string, string> = {
    PENDING: '待处理', RUNNING: '处理中', RETRY: '等待重试', COMPLETED: '已完成',
    COMPLETED_EMPTY: '完成（无新记忆）', FAILED: '处理失败', CANCELLED: '已取消', EXPIRED: '输入已过期',
};
const statusColors: Record<string, string> = { PENDING: 'blue', RUNNING: 'processing', RETRY: 'orange', COMPLETED: 'green', COMPLETED_EMPTY: 'default', FAILED: 'red', CANCELLED: 'default', EXPIRED: 'volcano' };
const reasons: Record<string, string> = {
    EXTRACTION_FAILED: '模型调用或结果处理失败', LEASE_EXPIRED: '处理超时', PAYLOAD_UNAVAILABLE: '任务输入不可用',
    BINDING_CHANGED: '挂载或记忆开关已变更', SUBJECT_CHANGED: '该实体的记忆已修改或删除',
    AGENT_DELETED: '智能体已删除', INPUT_EXPIRED: '任务输入已过期',
};
const columns = [
    { title: '创建时间', key: 'createdAt', dataIndex: 'createdAt', width: 175 },
    { title: '智能体与规则', key: 'source', width: 230 },
    { title: '状态', key: 'status', width: 175 },
    { title: '次数与结果', key: 'counts', width: 145 },
    { title: '处理说明', key: 'reason' },
    { title: '操作', key: 'action', width: 90 },
];
let version = 0;
async function load(nextPage = 1) {
    const request = ++version;
    page.value = nextPage;
    loading.value = true;
    error.value = '';
    try {
        const response = await listMemoryTasks(props.libraryId, nextPage);
        if (request === version) {
            rows.value = response.data.items;
            total.value = response.data.total;
        }
    }
    catch (e) {
        if (request === version) error.value = getRequestErrorMessage(e, '抽取任务加载失败');
    }
    finally {
        if (request === version) loading.value = false;
    }
}
async function retry(row: MemoryExtractTask) {
    if (retrying.value) return;
    retrying.value = row.taskId;
    error.value = '';
    try {
        await retryMemoryTask(props.libraryId, row.taskId);
        await load(page.value);
    }
    catch (e) {
        error.value = getRequestErrorMessage(e, '任务重试失败');
    }
    finally {
        retrying.value = '';
    }
}
onMounted(function () { return load(); });
</script>

<template>
  <a-alert type="info" show-icon class="task-notice"
    message="每条已挂载规则生成独立任务；失败自动重试，最终失败且输入仍在有效期内时可手动重试；手动重试使用当前智能体模型。任务输入加密保存，处理期限为 24 小时；完成、取消或到期后由后台清理。" />
  <a-space class="task-toolbar"><a-button :loading="loading" @click="load(page)">刷新状态</a-button></a-space>
  <a-alert v-if="error" type="error" :message="error" show-icon class="task-notice">
    <template #action><a @click="load(page)">重新加载</a></template>
  </a-alert>
  <a-table class="task-table" :columns="columns" :data-source="rows" row-key="taskId" size="small" :loading="loading"
    :scroll="{ x: 960 }" :pagination="{ current: page, total, pageSize: 20, showSizeChanger: false, onChange: load }">
    <template #bodyCell="{ column, record }">
      <template v-if="column.key === 'createdAt'"><span class="task-time">{{ formatDateTime(record.createdAt) }}</span></template>
      <template v-else-if="column.key === 'source'">
        <div class="task-agent">智能体 {{ record.agentId }}</div>
        <div class="task-rule">{{ ruleName(record.ruleId) }}</div>
        <a-tooltip :title="record.taskId"><span class="task-id">任务 {{ record.taskId.slice(0, 8) }}…</span></a-tooltip>
      </template>
      <template v-else-if="column.key === 'status'">
        <a-tag :color="statusColors[record.status] || 'default'">{{ statuses[record.status] || record.status }}</a-tag>
        <div v-if="record.errorCode" class="task-error-code">{{ record.errorCode }}</div>
      </template>
      <template v-else-if="column.key === 'counts'">
        <div class="task-count"><span>尝试</span><b>{{ record.attemptCount }}</b><span>次</span></div>
        <div class="task-count"><span>新增</span><b>{{ record.resultCount }}</b><span>条</span></div>
      </template>
      <template v-else-if="column.key === 'reason'"><span :class="record.errorCode ? 'task-reason task-reason-error' : 'task-reason'">{{ reasons[record.errorCode] || (record.errorCode ? '任务处理失败' : '—') }}</span></template>
      <template v-else-if="column.key === 'action'">
        <a-button v-if="record.retryable" type="link" size="small" :loading="retrying === record.taskId" :disabled="!!retrying" @click="retry(record)">重试</a-button>
        <span v-else class="task-muted">—</span>
      </template>
    </template>
  </a-table>
</template>

<style scoped>
.task-notice { margin-bottom: 14px; }
.task-toolbar { margin-bottom: 10px; }
.task-table :deep(.ant-table-cell) { vertical-align: top; padding-top: 12px; padding-bottom: 12px; }
.task-agent { color: #334155; font-weight: 600; line-height: 1.6; }
.task-rule { line-height: 1.65; overflow-wrap: anywhere; }
.task-id, .task-error-code, .task-muted { color: #64748b; font-size: 12px; line-height: 1.65; }
.task-table :deep(.ant-tag) { margin-inline-end: 0; white-space: normal; }
.task-count { display: flex; gap: 5px; line-height: 1.7; }
.task-count > span, .task-reason { color: #64748b; }
.task-count b { color: #1e293b; font-weight: 600; }
.task-reason { display: block; line-height: 1.7; overflow-wrap: anywhere; }
.task-reason-error { color: #b42318; }
</style>