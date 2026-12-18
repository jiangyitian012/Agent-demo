<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue';
import { message } from 'ant-design-vue';
import { recallKnowledge } from '@/services/knowledge';
import { KNOWLEDGE_DICT, knowledgeStatusColor, knowledgeStatusLabel, useKnowledgeDetail, } from '@/composables/useKnowledgeDetail';
import { toChineseDisplayMessage } from '@/utils/displayMessage';
import { getRequestErrorMessage } from '@/utils/requestError';
import type { KnowledgeRecallResult } from '@/types/knowledge';
const { selectedKnowledge, lastSearchText, searchRerunCounter, loadRecallAudits, } = useKnowledgeDetail();
const recallLoading = ref(false);
const recallResult = ref<KnowledgeRecallResult | null>(null);
const recallForm = reactive({
    queryText: '',
    topK: 5,
    candidateK: 20,
    allowSqlFallback: false,
});
const stageMetricItems = computed(function () {
    const metrics = recallResult.value?.stageMetrics;
    if (!metrics || typeof metrics !== 'object') {
        return [];
    }
    return Object.entries(metrics)
        .filter(function ([, costMs]) {
        return typeof costMs === 'number' && Number.isFinite(costMs);
    })
        .map(function ([stage, costMs]) {
        return ({
            stage,
            costMs: costMs as number,
        });
    });
});
function heading(metadata?: string) {
    if (!metadata)
        return '';
    try {
        const path = JSON.parse(metadata)?.headingPath;
        return Array.isArray(path) ? path.join(' / ') : '';
    }
    catch {
        return '';
    }
}
function notifyRecallResult(result?: KnowledgeRecallResult | null) {
    const status = String(result?.resultStatus || '').toUpperCase();
    const mode = String(result?.recallMode || '').toUpperCase();
    const hitCount = Number(result?.hitCount || 0);
    const reason = toChineseDisplayMessage(result?.degradeReason) || '';
    if (status === 'FAILED') {
        message.error(reason ? `召回失败：${reason}` : '召回失败');
        return;
    }
    if (status.includes('DEGRADED') || mode.includes('FALLBACK') || reason) {
        message.warning(reason ? `召回已降级：${reason}` : '召回已降级，请查看结果详情');
        return;
    }
    if (hitCount <= 0) {
        message.warning('召回完成，未命中文档分片');
        return;
    }
    message.success(`召回成功，命中 ${hitCount} 条`);
}
async function runSearch() {
    if (!selectedKnowledge.value?.knowledgeId) {
        message.warning('请先选择知识库');
        return;
    }
    if (!recallForm.queryText.trim()) {
        message.warning('请输入召回测试内容');
        return;
    }
    recallLoading.value = true;
    try {
        const res = await recallKnowledge({
            knowledgeId: selectedKnowledge.value.knowledgeId,
            queryText: recallForm.queryText.trim(),
            topK: recallForm.topK,
            candidateK: recallForm.candidateK,
            caller: 'web-console',
            allowSqlFallback: recallForm.allowSqlFallback,
            recallMode: 'MILVUS',
        });
        if (res.code !== 200) {
            message.error(toChineseDisplayMessage(res.message) || '召回测试失败');
            return;
        }
        recallResult.value = res.data;
        lastSearchText.value = recallForm.queryText.trim();
        notifyRecallResult(res.data);
        await loadRecallAudits();
    }
    catch (error) {
        message.warning({
            content: getRequestErrorMessage(error, '召回测试失败'),
            key: 'request-error',
        });
    }
    finally {
        recallLoading.value = false;
    }
}
watch(searchRerunCounter, function () {
    if (!recallForm.queryText.trim()) {
        message.warning('请先在知识检索页执行一次检索');
        return;
    }
    runSearch();
});
</script>

<template>
  <section class="search-tab">
    <a-form class="search-form" layout="vertical">
      <a-form-item class="search-query-item" label="测试问题" required>
        <a-textarea v-model:value="recallForm.queryText" :rows="3" placeholder="请输入要召回的内容，例如：知识库删除保护" />
      </a-form-item>
      <div class="search-toolbar">
        <a-input-number v-model:value="recallForm.candidateK" class="toolbar-topk" :min="1" :max="100" addon-before="候选数" />
        <a-input-number
          v-model:value="recallForm.topK"
          class="toolbar-topk"
          :min="1"
          :max="20"
          addon-before="Top K"
        />
        <a-checkbox v-model:checked="recallForm.allowSqlFallback">向量召回失败时允许降级为数据库文本召回</a-checkbox>
        <a-button class="toolbar-run" type="primary" :loading="recallLoading" @click="runSearch">执行检索</a-button>
      </div>
    </a-form>
    <div v-if="recallResult" class="search-result">
      <div class="search-summary">
        <a-tag :color="knowledgeStatusColor(KNOWLEDGE_DICT.recallStatus, recallResult.resultStatus)">
          {{ knowledgeStatusLabel(KNOWLEDGE_DICT.recallStatus, recallResult.resultStatus) }}
        </a-tag>
        <a-tag :color="knowledgeStatusColor(KNOWLEDGE_DICT.recallMode, recallResult.recallMode)">
          {{ knowledgeStatusLabel(KNOWLEDGE_DICT.recallMode, recallResult.recallMode) }}
        </a-tag>
        <i class="summary-divider" aria-hidden="true"></i>
        <span>命中 {{ recallResult.hitCount || 0 }} 条</span>
        <i class="summary-divider" aria-hidden="true"></i>
        <span>{{ recallResult.latencyMs || 0 }}ms</span>
      </div>
      <p v-if="recallResult.degradeReason" class="degrade-reason">
        {{ toChineseDisplayMessage(recallResult.degradeReason) }}
      </p>
      <a-collapse v-if="stageMetricItems.length" class="stage-metrics" :bordered="false">
        <a-collapse-panel key="stageMetrics" header="检索阶段耗时">
          <a-descriptions :column="1" size="small">
            <a-descriptions-item v-for="item in stageMetricItems" :key="item.stage" :label="item.stage">
              {{ item.costMs }}ms
            </a-descriptions-item>
          </a-descriptions>
        </a-collapse-panel>
      </a-collapse>
      <a-empty v-if="!recallResult.hits?.length" description="未命中" />
      <div v-else class="hit-list">
        <div v-for="hit in recallResult.hits || []" :key="hit.chunkId" class="hit-card">
          <header>
            <b>{{ hit.title || '未命名文档' }}</b>
            <span>版本 {{ hit.versionNo || '-' }} · 分片 {{ hit.chunkCode || '-' }}</span>
          </header>
          <div v-if="heading(hit.metadataJson)">{{ heading(hit.metadataJson) }}</div>
          <small>得分：{{ hit.score === undefined || hit.score === null ? '-' : Number(hit.score).toFixed(4) }}</small>
          <p>{{ hit.quoteText }}</p>
        </div>
      </div>
    </div>
  </section>
</template>

<style scoped>
.search-form {
  display: grid;
  gap: 12px;
}

.search-query-item {
  margin-bottom: 0;
}

.search-toolbar {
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

.search-result {
  display: grid;
  gap: 10px;
  margin-top: 12px;
}

.search-summary {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  align-items: center;
  color: var(--aic-text-secondary);
}

.summary-divider {
  width: 1px;
  height: 12px;
  background: #d0d5dd;
}

.degrade-reason {
  padding: 8px 10px;
  margin: 0;
  color: var(--aic-warning);
  background: #fff7ed;
  border: 1px solid #fed7aa;
  border-radius: 8px;
}

.stage-metrics {
  background: var(--aic-surface-muted);
  border: 1px solid var(--aic-border);
  border-radius: 8px;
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
