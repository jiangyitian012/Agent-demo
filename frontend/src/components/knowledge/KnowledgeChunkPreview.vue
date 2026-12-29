<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { message } from 'ant-design-vue'
import { previewKnowledgeChunks } from '@/services/knowledge'
import { getRequestErrorMessage } from '@/utils/requestError'
import type { KnowledgeChunk, KnowledgeDocumentChunkPreviewResult } from '@/types/knowledge'

const props = defineProps<{ preview: KnowledgeDocumentChunkPreviewResult; busy: boolean }>()
const pageSize = 20
const page = ref(1)
const loading = ref(false)
const chunks = ref<KnowledgeChunk[]>([])
let previewGeneration = 0

/** 策略或文件变化后，从新的预览结果重新显示第一页。 */
watch(function () { return props.preview }, function (value) {
  previewGeneration++
  page.value = 1
  chunks.value = (value.chunkSamples || value.chunks || []).slice(0, pageSize)
}, { immediate: true })

const total = computed(function () { return props.preview.chunkCount || 0 })

/** 页码和标题来自所属条目的元数据，并非该子分片的精确位置。 */
function sourceDescription(chunk: KnowledgeChunk) {
  if (!chunk.metadataJson) return ''
  try {
    const data = JSON.parse(chunk.metadataJson)
    const parts: string[] = []
    if (data.unitTitle) parts.push('所属条目：' + String(data.unitTitle))
    if (Array.isArray(data.sourcePages) && data.sourcePages.length) {
      parts.push('条目来源 PDF 页：' + data.sourcePages.join('、'))
    }
    return parts.join(' · ')
  } catch (error) { return '' }
}

/** 翻页只读取已有预览，不重新解析文件或修改分片。 */
async function changePage(value: number) {
  if (!props.preview.previewToken || loading.value || props.busy) return
  const generation = previewGeneration
  loading.value = true
  try {
    const response = await previewKnowledgeChunks(props.preview.previewToken, (value - 1) * pageSize + 1)
    if (generation !== previewGeneration) return
    chunks.value = response.data.items
    page.value = value
  } catch (error) { message.warning(getRequestErrorMessage(error, '加载预览分片失败')) }
  finally { loading.value = false }
}
</script>

<template>
  <div class="chunk-preview">
    <p class="preview-summary">共 {{ preview.unitCount || 0 }} 个完整条目，{{ total }} 个检索分片。</p>
    <p class="preview-hint">以下为实际参与检索的分片。命中后系统会尝试回取同一条目的完整内容。</p>
    <p v-if="preview.recommendation" class="preview-hint">{{ preview.recommendation }}</p>
    <article v-for="chunk in chunks" :key="chunk.chunkNo" class="chunk-card">
      <div class="chunk-title">分片 {{ chunk.chunkNo }}</div>
      <div v-if="sourceDescription(chunk)" class="preview-hint">{{ sourceDescription(chunk) }}</div>
      <pre>{{ chunk.chunkText }}</pre>
    </article>
    <a-pagination v-if="total > pageSize && preview.previewToken" class="chunk-pagination"
      :current="page" :page-size="pageSize" :total="total" :disabled="busy || loading"
      :show-size-changer="false" size="small" show-less-items @change="changePage" />
  </div>
</template>

<style scoped>
.preview-summary { margin: 0 0 6px; color: #273d5b; font-weight: 600; }
.preview-hint { color: #6d8098; font-size: 12px; line-height: 1.6; }
.chunk-card { margin: 12px 0; padding: 14px; border: 1px solid #dce7f5; border-radius: 8px; background: white; }
.chunk-title { margin-bottom: 4px; color: #1d4ed8; font-weight: 600; }
.chunk-card pre { margin: 10px 0 0; white-space: pre-wrap; overflow-wrap: anywhere; font: inherit; color: #344b66; }
.chunk-pagination { margin: 16px 0 4px; text-align: right; }
</style>
