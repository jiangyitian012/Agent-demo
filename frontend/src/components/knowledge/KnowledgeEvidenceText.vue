<script setup lang="ts">
import { computed } from 'vue'
import type { KnowledgeRecallHit } from '@/types/knowledge'

/** 检索和问答共用的证据视图。命中片段、完整条目和实际发给模型的内容分别展示。 */
const props = defineProps<{ hit: KnowledgeRecallHit }>()
const matched = computed(function () {
  return props.hit.matchedQuoteText || props.hit.quoteText || ''
})

/** 按连续区间显示条目来源，保留跳页信息，避免把未引用的中间页列为来源。 */
const pageRanges = computed(function () {
  const pages = props.hit.sourcePages || []
  const ranges: string[] = []
  for (let start = 0; start < pages.length; start++) {
    let end = start
    while (end + 1 < pages.length && pages[end + 1] === pages[end] + 1) end++
    ranges.push(start === end ? String(pages[start]) : pages[start] + '–' + pages[end])
    start = end
  }
  return ranges.join('、')
})
</script>

<template>
  <div class="evidence">
    <div class="metadata">
      <b v-if="hit.unitTitle">{{ hit.unitTitle }}</b>
      <span v-if="pageRanges">条目来源 · 第 {{ pageRanges }} 页</span>
      <span>命中 {{ matched.length }} 字符</span>
    </div>
    <p>{{ matched }}</p>
    <div v-if="hit.modelQuoteText === ''" class="skipped">受上下文长度限制，这条资料未发送给问答模型。</div>
    <div v-else-if="hit.modelQuoteText === matched" class="included">问答模型已收到上述片段</div>
    <details v-else-if="hit.modelQuoteText">
      <summary>查看模型收到的原文 · {{ hit.modelQuoteText.length }} 字符</summary>
      <p>{{ hit.modelQuoteText }}</p>
    </details>
    <details v-if="hit.quoteText && hit.quoteText !== matched && hit.quoteText !== hit.modelQuoteText">
      <summary>展开所属条目 · {{ hit.quoteText.length }} 字符</summary>
      <p>{{ hit.quoteText }}</p>
    </details>
  </div>
</template>

<style scoped>
.evidence { margin-top: 10px; overflow-wrap: anywhere; font-size: 13px; line-height: 1.75; }
.metadata { display: flex; align-items: baseline; gap: 4px 12px; flex-wrap: wrap; }
.metadata span, .included { font-size: 12px; color: var(--aic-text-secondary); }
.evidence p { white-space: pre-wrap; margin: 6px 0; max-height: 22rem; overflow: auto; }
.evidence details { margin-top: 8px; border-top: 1px solid var(--aic-border); padding-top: 6px; }
.evidence summary { color: #2456c6; cursor: pointer; }
.skipped { color: var(--aic-warning); }
</style>
