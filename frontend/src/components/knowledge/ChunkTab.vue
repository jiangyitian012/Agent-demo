<script setup lang="ts">
import type { TableColumnsType } from 'ant-design-vue'
import { describeChunkMetadata } from '@/utils/knowledgeChunk'
import {
  KNOWLEDGE_DICT,
  knowledgeStatusColor,
  knowledgeStatusLabel,
  useKnowledgeDetail,
} from '@/composables/useKnowledgeDetail'

const { chunks, chunkLoading, selectedVersion } = useKnowledgeDetail()

const chunkColumns: TableColumnsType = [
  { title: '序号', dataIndex: 'chunkNo', width: 80 },
  { title: '分片编码', dataIndex: 'chunkCode', width: 220 },
  { title: '内容', dataIndex: 'chunkText', width: 520 },
  { title: '向量状态', dataIndex: 'vectorStatus', width: 120 },
]
</script>

<template>
  <div class="chunk-tab">
    <div class="tab-actions">
      <span>{{ selectedVersion ? `当前版本：${selectedVersion.versionNo}` : '请先选择文档版本' }}</span>
    </div>
    <a-table
      row-key="chunkId"
      :columns="chunkColumns"
      :data-source="chunks"
      :loading="chunkLoading"
      :pagination="{ pageSize: 6, showSizeChanger: false }"
      :scroll="{ x: 980 }"
    >
      <template #emptyText>
        <a-empty description="暂无分片，请创建文档版本" />
      </template>
      <template #bodyCell="{ column, record }">
        <template v-if="column.dataIndex === 'chunkText'">
          <div v-if="describeChunkMetadata(record.metadataJson)" class="chunk-meta">{{ describeChunkMetadata(record.metadataJson) }}</div>
          <p class="chunk-text">{{ record.chunkText }}</p>
        </template>
        <template v-else-if="column.dataIndex === 'vectorStatus'">
          <a-tag :color="knowledgeStatusColor(KNOWLEDGE_DICT.vectorStatus, record.vectorStatus)">
            {{ knowledgeStatusLabel(KNOWLEDGE_DICT.vectorStatus, record.vectorStatus) }}
          </a-tag>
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

.chunk-text {
  max-width: 520px;
  margin: 0;
  white-space: pre-wrap;
}
.chunk-meta { color: #607ca0; font-size: 12px; margin-bottom: 4px; }
</style>
