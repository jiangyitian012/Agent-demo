<script setup lang="ts">
import KnowledgeHelp from './KnowledgeHelp.vue'
import KnowledgeEvidenceText from './KnowledgeEvidenceText.vue'
import { computed, reactive, ref, watch } from 'vue';
import { message } from 'ant-design-vue';
import { recallKnowledge } from '@/services/knowledge';
import { KNOWLEDGE_DICT, knowledgeStatusColor, knowledgeStatusLabel, useKnowledgeDetail, } from '@/composables/useKnowledgeDetail';
import { toChineseDisplayMessage } from '@/utils/displayMessage';
import { getRequestErrorMessage } from '@/utils/requestError';
import type { KnowledgeRecallResult } from '@/types/knowledge';
const { selectedKnowledge, lastSearch, searchRerunCounter, loadRecallAudits, } = useKnowledgeDetail();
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
        message.warning('请输入要检索的问题或关键词');
        return;
    }
    recallLoading.value = true;
    try {
        // 在请求发出前复制表单，避免响应返回时用户已修改问题或检索参数。
        const submitted = {
            knowledgeId: selectedKnowledge.value.knowledgeId,
            queryText: recallForm.queryText.trim(),
            topK: recallForm.topK,
            candidateK: recallForm.candidateK,
            caller: 'web-console',
            allowSqlFallback: recallForm.allowSqlFallback,
            recallMode: 'MILVUS',
        };
        const res = await recallKnowledge(submitted);
        if (selectedKnowledge.value?.knowledgeId !== submitted.knowledgeId) return;
        if (res.code !== 200) {
            message.error(toChineseDisplayMessage(res.message) || '检索失败');
            return;
        }
        recallResult.value = res.data;
        lastSearch.value = submitted;
        notifyRecallResult(res.data);
        await loadRecallAudits();
    }
    catch (error) {
        message.warning({
            content: getRequestErrorMessage(error, '检索失败'),
            key: 'request-error',
        });
    }
    finally {
        recallLoading.value = false;
    }
}
watch(searchRerunCounter, function () {
    const previous = lastSearch.value;
    if (!previous || previous.knowledgeId !== selectedKnowledge.value?.knowledgeId || recallLoading.value) return;
    // 重跑以最近一次提交成功的参数为准，不使用尚未执行的草稿。
    recallForm.queryText = previous.queryText;
    recallForm.topK = previous.topK ?? 5;
    recallForm.candidateK = previous.candidateK ?? 20;
    recallForm.allowSqlFallback = previous.allowSqlFallback ?? false;
    runSearch();
});
</script>

<template>
  <section class="search-tab">
    <KnowledgeHelp purpose="输入问题或关键词，查看知识库找到了哪些原文。先核对来源和版本，这里不会生成回答。">
      <div><dt>候选数</dt><dd>向量、文本各自和合并后的条数上限。范围 1–100，默认 20。低于 Top K 时按 Top K 计算。</dd></div>
      <div><dt>Top K</dt><dd>最终展示的条数上限，范围 1–20，默认 5。过滤低分和合并重复条目后可能更少。</dd></div>
      <div><dt>允许降级</dt><dd>通常同时按语义和关键词查找。勾选后，向量服务失败时仍可单独用 BM25 文本检索。</dd></div>
    </KnowledgeHelp>
    <p class="search-note">展开条目可查看命中片段的上下文。需要生成答案时，请使用「RAG 问答调试」。</p>
    <a-form class="search-form" layout="vertical">
      <a-form-item class="search-query-item" label="测试问题" required>
        <a-textarea v-model:value="recallForm.queryText" :rows="3" placeholder="例如，换了手机，怎么恢复以前的聊天记录？" />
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
        <a-checkbox v-model:checked="recallForm.allowSqlFallback">向量召回失败时允许降级为文本检索</a-checkbox>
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
      <small v-if="recallResult.hits?.length" class="score-tip">得分反映本次排序中的相关程度。不同检索模式的分数不能直接比较，也不能用作答案准确率。</small>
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
          <div v-if="!hit.unitTitle && heading(hit.metadataJson)">{{ heading(hit.metadataJson) }}</div>
          <small>相关性得分：{{ hit.score === undefined || hit.score === null ? '-' : Number(hit.score).toFixed(4) }}</small>
          <KnowledgeEvidenceText :hit="hit" />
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

.score-tip { color: var(--aic-text-secondary); }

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
