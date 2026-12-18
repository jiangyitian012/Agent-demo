<script setup lang="ts">
import { useProductAccess } from '@/composables/useProductAccess'
const allowed = useProductAccess()
import { RedoOutlined } from '@ant-design/icons-vue'
import type { TableColumnsType } from 'ant-design-vue'
import {
  KNOWLEDGE_DICT,
  knowledgeStatusColor,
  knowledgeStatusLabel,
  useKnowledgeDetail,
} from '@/composables/useKnowledgeDetail'
import { formatDateTime } from '@/utils/date'
import { toChineseDisplayMessage } from '@/utils/displayMessage'

const {
  recallAudits,
  auditLoading,
  lastSearchText,
  loadRecallAudits,
  requestSearchRerun,
} = useKnowledgeDetail()

const auditColumns: TableColumnsType = [
  { title: '查询内容', dataIndex: 'queryText', width: 280 },
  { title: '结果', dataIndex: 'resultStatus', width: 110 },
  { title: '召回模式', dataIndex: 'recallMode', width: 130 },
  { title: '降级原因', dataIndex: 'degradeReason', width: 260 },
  { title: '命中数', dataIndex: 'hitCount', width: 90 },
  { title: '耗时', dataIndex: 'latencyMs', width: 100 },
  { title: '请求时间', dataIndex: 'createdAt', width: 180 },
]
</script>

<template>
  <div class="recall-tab">
    <div class="tab-actions">
      <strong>召回审计</strong>
      <a-space>
        <a-tooltip :title="lastSearchText ? `重跑：${lastSearchText}` : '请先在知识检索页执行一次检索'">
          <a-button v-if="allowed('ai:knowledge:api:recall')" size="small" :disabled="!lastSearchText" @click="requestSearchRerun">
            <template #icon>
              <RedoOutlined />
            </template>
            重新执行上次检索
          </a-button>
        </a-tooltip>
        <a-button size="small" @click="loadRecallAudits">刷新</a-button>
      </a-space>
    </div>
    <a-table
      row-key="id"
      :columns="auditColumns"
      :data-source="recallAudits"
      :loading="auditLoading"
      :pagination="{ pageSize: 6, showSizeChanger: false }"
      :scroll="{ x: 760 }"
    >
      <template #emptyText>
        <a-empty description="暂无召回记录" />
      </template>
      <template #bodyCell="{ column, record }">
        <template v-if="column.dataIndex === 'resultStatus'">
          <a-tag :color="knowledgeStatusColor(KNOWLEDGE_DICT.recallStatus, record.resultStatus)">
            {{ knowledgeStatusLabel(KNOWLEDGE_DICT.recallStatus, record.resultStatus) }}
          </a-tag>
        </template>
        <template v-else-if="column.dataIndex === 'latencyMs'">
          {{ record.latencyMs || 0 }}ms
        </template>
        <template v-else-if="column.dataIndex === 'recallMode'">
          <a-tag :color="knowledgeStatusColor(KNOWLEDGE_DICT.recallMode, record.recallMode)">
            {{ knowledgeStatusLabel(KNOWLEDGE_DICT.recallMode, record.recallMode) }}
          </a-tag>
        </template>
        <template v-else-if="column.dataIndex === 'degradeReason'">
          <span class="muted-text">{{ toChineseDisplayMessage(record.degradeReason) || '-' }}</span>
        </template>
        <template v-else-if="column.dataIndex === 'createdAt'">
          {{ formatDateTime(record.createdAt) }}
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

.muted-text {
  color: var(--aic-text-secondary);
}
</style>
