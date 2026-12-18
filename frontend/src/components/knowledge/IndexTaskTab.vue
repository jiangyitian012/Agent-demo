<script setup lang="ts">
import { onMounted, ref } from 'vue';
import { message } from 'ant-design-vue';
import { useUserStore } from '@/store/user';
import { queryIndexTasks, replayIndexTask, type IndexTask } from '@/services/knowledge';
import { formatDateTime } from '@/utils/date';
const props = defineProps<{
    knowledgeId: number;
}>();
const user = useUserStore();
const tasks = ref<IndexTask[]>([]);
const busy = ref(false);
const states: Record<string, string> = {
    PENDING: '待处理', CLAIMED: '处理中', SUCCEEDED: '已完成', FAILED_RETRYING: '等待重试',
    SUPERSEDED: '已失效', QUARANTINED: '已隔离',
};
async function load(taskId?: number) {
    if (busy.value)
        return;
    busy.value = true;
    try {
        if (taskId) {
            await replayIndexTask(props.knowledgeId, taskId);
            message.success('已重新入队');
        }
        tasks.value = (await queryIndexTasks(props.knowledgeId)).data ?? [];
    }
    catch {
        message.error('操作失败，请刷新并核对权限和任务状态');
    }
    finally {
        busy.value = false;
    }
}
onMounted(function () {
    return load();
});
</script>

<template>
  <a-space style="margin-bottom:16px">
    <strong>最近 50 个索引任务</strong>
    <a-button size="small" :loading="busy" @click="load()">刷新</a-button>
  </a-space>
  <a-table :data-source="tasks" :loading="busy" row-key="taskId" size="small" :scroll="{ x: 960 }">
    <a-table-column title="任务" data-index="taskId" />
    <a-table-column title="文档 / 版本"><template #default="{ record }">{{ record.documentId }} / {{ record.versionId }}</template></a-table-column>
    <a-table-column title="操作"><template #default="{ record }">{{ record.taskType === 'UPSERT_VECTOR' ? '写入' : '删除' }}</template></a-table-column>
    <a-table-column title="状态"><template #default="{ record }"><a-tag :color="record.status === 'QUARANTINED' ? 'red' : record.status === 'SUCCEEDED' ? 'green' : 'blue'">{{ states[record.status] ?? record.status }}</a-tag></template></a-table-column>
    <a-table-column title="已写入 / 总分片"><template #default="{ record }">{{ record.total ? record.done + ' / ' + record.total : '—' }}</template></a-table-column>
    <a-table-column title="失败次数" data-index="retryCount" />
    <a-table-column title="错误码" data-index="lastErrorCode" />
    <a-table-column title="下次执行"><template #default="{ record }">{{ record.status === 'FAILED_RETRYING' ? formatDateTime(record.availableAt) : '—' }}</template></a-table-column>
    <a-table-column title="操作"><template #default="{ record }">
      <a-popconfirm v-if="record.status === 'QUARANTINED' && user.hasPermission('ai:knowledge:api:publish')" title="确认已排除故障并重新执行？" @confirm="load(record.taskId)">
        <a-button type="link" size="small" :disabled="busy">重新执行</a-button>
      </a-popconfirm>
    </template></a-table-column>
  </a-table>
</template>
