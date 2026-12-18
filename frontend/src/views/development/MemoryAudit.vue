<script setup lang="ts">
import { onMounted, ref } from 'vue';
import { listMemoryAudit, type MemoryAuditRecord } from '@/services/memoryLibrary';
import { getRequestErrorMessage } from '@/utils/requestError';
import { formatDateTime } from '@/utils/date';
const props = defineProps<{ libraryId: string }>();
const records = ref<MemoryAuditRecord[]>([]);
const total = ref(0);
const page = ref(1);
const loading = ref(false);
const error = ref('');
const names: Record<string, string> = { ADD: '新增', UPDATE: '修改', AUTO_UPDATE: '自动改期', AUTO_CANCEL: '自动取消', AUTO_COMPLETE: '自动完成', DEFER: '待自动关联', RESOLVE: '自动关联', SUPERSEDE: '替代', CONFIRM: '人工确认', DELETE: '删除' };
const actionColors: Record<string, string> = { ADD: 'green', UPDATE: 'blue', AUTO_UPDATE: 'blue', AUTO_CANCEL: 'volcano', AUTO_COMPLETE: 'green', DEFER: 'gold', RESOLVE: 'purple', SUPERSEDE: 'orange', CONFIRM: 'cyan', DELETE: 'red' };
const state: Record<string, string> = { ACTIVE: '有效', PENDING: '待确认', DEFERRED: '待自动关联', SUPERSEDED: '已替代', DELETED: '已删除' };
const stateColors: Record<string, string> = { ACTIVE: 'green', PENDING: 'gold', DEFERRED: 'orange', SUPERSEDED: 'volcano', DELETED: 'red' };
const types: Record<string, string> = { FACT: '事实', EVENT: '事件', PROFILE: '画像', SKILL: '技能' };
const typeColors: Record<string, string> = { FACT: 'blue', EVENT: 'purple', PROFILE: 'cyan', SKILL: 'green' };
const columns = [
    { title: '时间', key: 'createdAt', dataIndex: 'createdAt', width: 165 },
    { title: '操作', key: 'action', width: 165 },
    { title: '记忆与实体', key: 'subject', width: 210 },
    { title: '状态变化', key: 'change', width: 195 },
    { title: '操作者', key: 'actor', width: 145 },
    { title: '来源', key: 'source', width: 180 },
];
let version = 0;
async function load(nextPage = 1) {
    const request = ++version;
    page.value = nextPage;
    loading.value = true;
    error.value = '';
    try {
        const response = await listMemoryAudit(props.libraryId, page.value);
        if (request === version) {
            records.value = response.data.items;
            total.value = response.data.total;
        }
    }
    catch (e) {
        if (request === version) error.value = getRequestErrorMessage(e, '变更记录加载失败');
    }
    finally {
        if (request === version) loading.value = false;
    }
}
onMounted(function () { return load(); });
</script>

<template>
  <a-alert type="info" show-icon class="audit-notice" message="记录新增、自动改期或取消、待关联、修改和删除。审计记录仅保存状态及来源引用；变更前正文可在记忆详情的历史中查看。" />
  <a-alert v-if="error" type="error" :message="error" show-icon class="audit-notice">
    <template #action><a @click="load(page)">重试</a></template>
  </a-alert>
  <a-table v-else class="audit-table" :columns="columns" :data-source="records" row-key="auditId" size="small" :loading="loading"
    :scroll="{ x: 1060 }" :pagination="{ current: page, total, pageSize: 20, showSizeChanger: false, onChange: load }">
    <template #bodyCell="{ column, record }">
      <template v-if="column.key === 'createdAt'"><span class="audit-time">{{ formatDateTime(record.createdAt) }}</span></template>
      <template v-else-if="column.key === 'action'">
        <div class="audit-operation">
          <a-tag :color="typeColors[record.type] || 'default'">{{ types[record.type] || record.type }}</a-tag>
          <a-tag :color="actionColors[record.action] || 'default'">{{ names[record.action] || record.action }}</a-tag>
        </div>
      </template>
      <template v-else-if="column.key === 'subject'">
        <div class="audit-ref"><span>记忆</span><a-tooltip :title="record.entryId">{{ record.entryId.slice(0, 8) }}…</a-tooltip></div>
        <div class="audit-ref"><span>实体</span><a-tooltip :title="record.subjectRef">{{ record.subjectRef.slice(0, 12) }}…</a-tooltip></div>
      </template>
      <template v-else-if="column.key === 'change'">
        <div class="state-change">
          <a-tag :color="stateColors[record.beforeStatus] || 'default'">{{ state[record.beforeStatus] || record.beforeStatus || '新建' }}</a-tag>
          <span class="state-arrow" aria-label="变更为">→</span>
          <a-tag :color="stateColors[record.afterStatus] || 'default'">{{ state[record.afterStatus] || record.afterStatus || '未知' }}</a-tag>
        </div>
      </template>
      <template v-else-if="column.key === 'actor'">
        <a-tag :color="record.actorKind === 'AUTOMATIC' ? 'blue' : record.actorKind === 'OPEN_API' ? 'purple' : 'default'">
          {{ record.actorKind === 'AUTOMATIC' ? '自动抽取' : record.actorKind === 'OPEN_API' ? '第三方接口' : '后台成员 ' + (record.actorUserId ?? '—') }}
        </a-tag>
      </template>
      <template v-else-if="column.key === 'source'">
        <div class="audit-source"><a-tooltip :title="record.sourceId">来源 {{ record.sourceId.slice(0, 8) }}…</a-tooltip></div>
        <div class="audit-muted">智能体 {{ record.agentId }}</div>
      </template>
    </template>
  </a-table>
</template>

<style scoped>
.audit-notice { margin-bottom: 14px; }
.audit-table :deep(.ant-table-cell) { vertical-align: top; padding-top: 12px; padding-bottom: 12px; }
.audit-operation { display: flex; flex-wrap: wrap; align-items: flex-start; gap: 4px; }
.audit-operation :deep(.ant-tag), .state-change :deep(.ant-tag) { margin-inline-end: 0; white-space: nowrap; }
.audit-time, .audit-source { color: #334155; line-height: 1.7; }
.audit-ref { display: flex; align-items: baseline; gap: 6px; line-height: 1.7; }
.audit-ref > span:first-child { flex: 0 0 auto; color: #64748b; font-size: 12px; }
.audit-muted { color: #64748b; font-size: 12px; line-height: 1.7; }
.state-change { display: flex; flex-wrap: wrap; align-items: center; gap: 6px; }
.state-arrow { color: #7c8ba1; font-size: 16px; font-weight: 600; line-height: 1; }
</style>