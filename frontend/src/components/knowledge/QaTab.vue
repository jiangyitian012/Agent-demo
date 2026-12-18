<script setup lang="ts">
import { reactive, ref } from 'vue'
import { knowledgeQa } from '@/services/knowledge'
import { useKnowledgeDetail } from '@/composables/useKnowledgeDetail'
import { toChineseDisplayMessage } from '@/utils/displayMessage'
import { getRequestErrorMessage } from '@/utils/requestError'
import type { KnowledgeQaResponse } from '@/types/knowledge'

const { selectedKnowledge } = useKnowledgeDetail()

const qaLoading = ref(false)
const qaResult = ref<KnowledgeQaResponse | null>(null)
const qaError = ref('')

const qaForm = reactive({
  question: '',
  topK: 5,
})

async function askQuestion() {
  if (!selectedKnowledge.value?.knowledgeId) {
    qaError.value = '请先选择知识库'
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
      question: qaForm.question.trim(),
      topK: qaForm.topK,
    })
    if (res.code === 200) {
      qaResult.value = res.data
      return
    }
    qaError.value = toChineseDisplayMessage(res.message) || '知识问答失败'
  } catch (error) {
    qaError.value = getRequestErrorMessage(error, '知识问答服务暂不可用，请稍后重试')
  } finally {
    qaLoading.value = false
  }
}
</script>

<template>
  <section class="qa-tab">
    <a-form class="qa-form" layout="vertical">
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
        <div class="qa-citations-title">引用分片（{{ qaResult.hits.length }}）</div>
        <div class="hit-list">
          <div v-for="hit in qaResult.hits || []" :key="hit.chunkId" class="hit-card">
            <header>
              <b>{{ hit.title || '未命名文档' }}</b>
              <span>分片 {{ hit.chunkCode || '-' }}</span>
            </header>
            <small>得分：{{ hit.score === undefined || hit.score === null ? '-' : Number(hit.score).toFixed(4) }}</small>
            <p>{{ hit.quoteText }}</p>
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
  grid-template-columns: repeat(auto-fill, minmax(420px, 1fr));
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
