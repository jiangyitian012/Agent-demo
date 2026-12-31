<script setup lang="ts">
import { onMounted, ref } from 'vue';
import { getRequestErrorMessage } from '@/utils/requestError';
import { listMemorySubjects, type MemoryRule } from '@/services/memoryLibrary';
import MemoryEntries from './MemoryEntries.vue';

/** 以实体 ID 为入口查看跨会话的长期记忆。 */
const props = defineProps<{ libraryId: string; rules: MemoryRule[] }>();
const keyword = ref('');
const page = ref(1);
const total = ref(0);
const rows = ref<Array<{ userId: string; displayUserId?: string; sourceName?: string; entryCount: number }>>([]);
const loading = ref(false);
const error = ref('');
const selectedUser = ref('');
const selectedLabel = ref('');
const detailOpen = ref(false);
const columns = [
    { title: '实体 ID / userId', dataIndex: 'userId', key: 'userId' },
    { title: '长期记忆条数', dataIndex: 'entryCount', key: 'entryCount', width: 180 },
    { title: '操作', key: 'action', width: 130 },
];
async function load(nextPage = 1) {
    page.value = nextPage;
    loading.value = true;
    error.value = '';
    try {
        const response = await listMemorySubjects(props.libraryId, keyword.value, page.value, 20);
        rows.value = response.data.items;
        total.value = response.data.total;
    }
    catch (cause) { error.value = getRequestErrorMessage(cause, '实体列表加载失败'); }
    finally { loading.value = false; }
}
function openUser(record: { userId: string; displayUserId?: string; sourceName?: string }) { selectedUser.value = record.userId; selectedLabel.value = (record.displayUserId || record.userId) + ' · ' + (record.sourceName || '本地'); detailOpen.value = true; }
function closeDetails() { detailOpen.value = false; void load(page.value); }
onMounted(function () { void load(); });
</script>

<template>
  <a-alert type="info" show-icon class="subject-notice" message="同一记忆库中，相同实体 ID 跨会话共享长期记忆；实体 ID 区分大小写和首尾空格。实体 ID 由接入方提供，可对应 userId 或其他稳定标识。" />
  <a-space wrap class="subject-toolbar">
    <a-input v-model:value="keyword" allow-clear class="subject-search" placeholder="搜索实体 ID / userId" @press-enter="load()" />
    <a-button type="primary" :loading="loading" @click="load()">搜索</a-button>
    <a-button :loading="loading" @click="load(page)">刷新</a-button>
  </a-space>
  <a-alert v-if="error" type="error" :message="error" show-icon class="subject-notice" />
  <a-table v-else class="subject-table" :columns="columns" :data-source="rows" :loading="loading" row-key="userId"
    :scroll="{ x: 720 }" :pagination="{ current: page, pageSize: 20, total, showSizeChanger: false, onChange: load }">
    <template #emptyText>
      <a-empty :description="keyword ? '没有匹配的实体，请核对 ID 的大小写和空格。' : '暂无实体长期记忆，记忆写入后会按实体显示。'" />
    </template>
    <template #bodyCell="{ column, record }">
      <template v-if="column.key === 'userId'">
        <a-tooltip :title="record.displayUserId || record.userId"><a class="subject-id" @click="openUser(record)">{{ record.displayUserId || record.userId }}</a></a-tooltip><div>{{ record.sourceName || '本地' }}</div>
      </template>
      <template v-else-if="column.key === 'entryCount'"><a-tag color="blue">{{ record.entryCount }} 条记忆</a-tag></template>
      <template v-else-if="column.key === 'action'"><a-button type="link" size="small" @click="openUser(record)">查看长期记忆</a-button></template>
    </template>
  </a-table>
  <a-drawer :open="detailOpen" width="min(1080px, 100vw)" :title="`实体 ${selectedLabel} 的长期记忆`" destroy-on-close @close="closeDetails">
    <MemoryEntries v-if="detailOpen" :library-id="libraryId" :rules="rules" :initial-user-id="selectedUser" />
  </a-drawer>
</template>

<style scoped>
.subject-notice { margin-bottom: 14px; }
.subject-toolbar { display: flex; margin-bottom: 12px; }
.subject-search { width: min(420px, 70vw); }
.subject-table :deep(.ant-table-cell) { vertical-align: middle; padding-top: 13px; padding-bottom: 13px; }
.subject-id { display: inline-block; max-width: 100%; overflow-wrap: anywhere; font-variant-numeric: tabular-nums; }
.subject-table :deep(.ant-tag) { margin-inline-end: 0; }
</style>
