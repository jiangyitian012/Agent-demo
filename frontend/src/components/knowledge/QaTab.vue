<script setup lang="ts">
import KnowledgeHelp from './KnowledgeHelp.vue'
import KnowledgeEvidenceText from './KnowledgeEvidenceText.vue'
import { computed, onMounted, reactive, ref } from 'vue'
import { request } from '@/api'
import { knowledgeQa } from '@/services/knowledge'
import { useKnowledgeDetail } from '@/composables/useKnowledgeDetail'
import { toChineseDisplayMessage } from '@/utils/displayMessage'
import { getRequestErrorMessage } from '@/utils/requestError'
import type { KnowledgeQaResponse } from '@/types/knowledge'

const { selectedKnowledge } = useKnowledgeDetail()

const qaLoading = ref(false)
const qaResult = ref<KnowledgeQaResponse | null>(null)
const qaError = ref('')

interface ChatTarget {
  id: number
  provider: string
  model: string
  name: string
  engine: string
  baseUrl: string
  target: string
  ready: boolean
}

// 用户必须明确选择目的地，避免新增模型后把知识片段送给意外的供应商。
const chatTargets = ref<ChatTarget[]>([])
const modelConfigId = ref<number>()
const model = computed(function () {
  return chatTargets.value.find(function (item) { return item.id === modelConfigId.value })
})
const modelLoading = ref(false)
async function loadTargets() {
  modelLoading.value = true
  modelConfigId.value = undefined
  qaError.value = ''
  try {
    const rows: ChatTarget[] = await request('/model-configs')
    chatTargets.value = rows.filter(function (row) { return row.ready && row.target }).concat([
      { id: 0, provider: 'DEMO', model: 'demo', name: '本地演示', engine: '本地', baseUrl: '', target: 'DEMO', ready: true }
    ])
  } catch (error) {
    chatTargets.value = []
    qaError.value = getRequestErrorMessage(error, '无法读取模型配置')
  } finally {
    modelLoading.value = false
  }
}
onMounted(loadTargets)

const qaForm = reactive({
  question: '',
  topK: 5,
})

async function askQuestion() {
  if (!selectedKnowledge.value?.knowledgeId) {
    qaError.value = '请先选择知识库'
    return
  }
  if (!model.value) {
    qaError.value = '请先选择本次接收知识片段的模型'
    return
  }
  if (!qaForm.question.trim()) {
    qaError.value = '请输入问题'
    return
  }
  qaLoading.value = true
  qaError.value = ''
  qaResult.value = null
  try {
    const res = await knowledgeQa({
      knowledgeId: selectedKnowledge.value.knowledgeId,
      modelConfigId: model.value.id,
      target: model.value.target,
      question: qaForm.question.trim(),
      topK: qaForm.topK,
    })
    if (res.code === 200) {
      qaResult.value = res.data
      return
    }
    qaError.value = toChineseDisplayMessage(res.message) || 'RAG 问答失败'
  } catch (error) {
    qaError.value = getRequestErrorMessage(error, 'RAG 问答服务暂不可用，请稍后重试')
  } finally {
    qaLoading.value = false
  }
}
</script>

<template>
  <section class="qa-tab">
    <KnowledgeHelp purpose="验证模型能否依据原文回答问题。系统先检索当前知识库，找不到资料时会直接提示。">
      <div><dt>问答模型</dt><dd>选择接收问题和资料的对话模型。只用于本次调试，不改变智能体配置。</dd></div>
      <div><dt>问题</dt><dd>用同一问题对照检索原文和回答，核对数字与条件。这里不调用工具，也不写入长期记忆。</dd></div>
      <div><dt>Top K</dt><dd>可选 1–20，默认最多 5 条资料。资料合计限 3,500 字符，模型可能只读到部分原文。</dd></div>
    </KnowledgeHelp>
    <a-form class="qa-form" layout="vertical">
      <a-form-item class="qa-question-item" label="问答模型" required>
        <div class="qa-toolbar">
          <a-select v-model:value="modelConfigId" class="qa-model" :loading="modelLoading" :disabled="qaLoading"
            placeholder="选择接收本次问题和知识片段的模型" aria-label="问答模型">
            <a-select-option v-for="row in chatTargets" :key="row.id" :value="row.id">
              {{ row.name }} · {{ row.provider }} / {{ row.model }} · {{ row.engine }}
            </a-select-option>
          </a-select>
          <a-button :disabled="qaLoading || modelLoading" @click="loadTargets">刷新模型</a-button>
        </div>
        <div class="qa-hint">
          <template v-if="model">回答由 {{ model.id ? (model.baseUrl || '部署时指定的服务地址') : '本地演示程序' }} 生成。</template>
          检索沿用知识库的向量与重排配置，默认候选数为 20，允许文本降级。调用外部模型可能计费。
        </div>
      </a-form-item>
      <a-form-item class="qa-question-item" label="问题" required>
        <a-textarea
          v-model:value="qaForm.question"
          :rows="3"
          placeholder="输入问题测试基于本知识库的问答效果"
        />
      </a-form-item>
      <div class="qa-toolbar">
        <a-input-number
          v-model:value="qaForm.topK"
          class="toolbar-topk"
          :min="1"
          :max="20"
          addon-before="Top K"
        />
        <a-button class="toolbar-run" type="primary" :loading="qaLoading" @click="askQuestion">开始问答</a-button>
      </div>
    </a-form>

    <a-alert
      v-if="qaError"
      class="qa-error"
      type="error"
      show-icon
      :message="qaError"
    />

    <a-empty
      v-else-if="!qaResult"
      class="qa-empty"
      description="输入问题测试基于本知识库的问答效果"
    />

    <div v-else class="qa-result">
      <div class="qa-answer-card">
        <header class="qa-answer-header">
          <b>回答</b>
          <span>
            耗时 {{ qaResult.latencyMs || 0 }}ms
            <template v-if="qaResult.tokenUsage">
              · Tokens {{ qaResult.tokenUsage.promptTokens || 0 }} / {{ qaResult.tokenUsage.completionTokens || 0 }}（共 {{ qaResult.tokenUsage.totalTokens || 0 }}）
            </template>
          </span>
        </header>
        <p class="qa-answer-text">{{ qaResult.answer || '（模型未返回回答内容）' }}</p>
      </div>

      <template v-if="qaResult.hits?.length">
        <div class="qa-citations-title">检索证据（{{ qaResult.hits.length }}）</div>
        <div class="hit-list">
          <div v-for="hit in qaResult.hits || []" :key="hit.chunkId" class="hit-card">
            <header>
              <b>{{ hit.title || '未命名文档' }}</b>
              <span>分片 {{ hit.chunkCode || '-' }}</span>
            </header>
            <small>得分：{{ hit.score === undefined || hit.score === null ? '-' : Number(hit.score).toFixed(4) }}</small>
            <KnowledgeEvidenceText :hit="hit" />
          </div>
        </div>
      </template>
      <a-empty v-else description="本次回答未引用知识分片" />
    </div>
  </section>
</template>

<style scoped>
.qa-form {
  display: grid;
  gap: 12px;
}

.qa-question-item {
  margin-bottom: 0;
}

.qa-toolbar {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  align-items: center;
}

.qa-model { flex: 1; min-width: min(220px, 100%); }
.qa-hint { color: #536980; font-size: 12px; margin-top: 6px; overflow-wrap: anywhere; }
.toolbar-topk {
  width: 140px;
}

.toolbar-run {
  margin-left: auto;
}

.qa-error {
  margin-top: 12px;
}

.qa-empty {
  margin-top: 16px;
}

.qa-result {
  display: grid;
  gap: 10px;
  margin-top: 12px;
}

.qa-answer-card {
  padding: 16px;
  background: var(--aic-surface-muted);
  border: 1px solid var(--aic-border);
  border-radius: 8px;
}

.qa-answer-header {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
  justify-content: space-between;
}

.qa-answer-header span {
  color: var(--aic-text-secondary);
}

.qa-answer-text {
  margin: 8px 0 0;
  color: var(--aic-text);
  white-space: pre-wrap;
}

.qa-citations-title {
  margin-top: 6px;
  color: var(--aic-text);
  font-weight: 600;
}

.hit-list {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(min(100%, 420px), 1fr));
  gap: 10px;
}

.hit-card {
  padding: 12px;
  background: var(--aic-surface-muted);
  border: 1px solid var(--aic-border);
  border-radius: 8px;
  transition: border-color 0.2s ease;
}

.hit-card:hover {
  border-color: #94a3b8;
}

.hit-card header {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
  justify-content: space-between;
}

.hit-card header span,
.hit-card small {
  color: var(--aic-text-secondary);
}

.hit-card p {
  margin: 6px 0 0;
  color: var(--aic-text-secondary);
  white-space: pre-wrap;
}
</style>
