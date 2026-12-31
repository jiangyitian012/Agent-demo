<script setup lang="ts">
import KnowledgeHelp from './KnowledgeHelp.vue'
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
  lastSearch,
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
    <KnowledgeHelp purpose="查看当前知识库最近 20 条检索记录，定位查不到、响应慢或服务降级的原因。刷新只更新列表。">
      <div><dt>结果与命中数</dt><dd>命中数是最终返回的条目数。未命中表示查完没有合适资料，失败表示检索没有正常完成。</dd></div>
      <div><dt>召回模式与降级原因</dt><dd>查看实际使用了向量、文本还是混合检索。若某一步不可用，请结合原因检查对应服务。</dd></div>
      <div><dt>耗时与请求时间</dt><dd>耗时按毫秒统计检索过程，不含生成回答的时间。请求时间用于定位是哪次查询。</dd></div>
    </KnowledgeHelp>
    <div class="tab-actions">
      <span v-if="allowed('ai:knowledge:api:recall')" class="muted-text">重跑沿用本次打开知识库后，最后一次在「检索调试」提交的问题和参数。</span>
      <strong v-else>检索记录</strong>
      <a-space>
        <a-tooltip :title="lastSearch ? `重跑：${lastSearch.queryText}` : '请先在「检索调试」执行一次检索'">
          <a-button v-if="allowed('ai:knowledge:api:recall')" size="small" :disabled="!lastSearch" @click="requestSearchRerun">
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
        <a-empty description="暂无检索记录" />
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
  flex-wrap: wrap;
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
