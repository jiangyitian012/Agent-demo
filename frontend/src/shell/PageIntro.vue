<script setup>
import { icons } from './icons'

// 只负责模块图标、标题和辅助说明，操作按钮与权限判断仍在各自页面。
defineProps({ page: { type: String, required: true }, title: { type: String, required: true } })
</script>

<template>
  <div class="page-intro">
    <span v-if="icons[page]" class="page-symbol" aria-hidden="true"><component :is="icons[page]" /></span>
    <div>
      <h1>{{ title }}</h1>
      <p v-if="$slots.default"><slot /></p>
    </div>
  </div>
</template>

<style scoped>
.page-intro { display: flex; align-items: center; gap: 14px; }
.page-intro > div { min-width: 0; overflow-wrap: anywhere; }
.page-symbol {
  flex: none; display: grid; place-items: center; width: 48px; height: 48px; border-radius: 13px;
  color: var(--aic-primary); background: var(--aic-primary-soft); font-size: 24px;
}
.page-intro h1 { margin: 0; }
.page-intro p { display: flex; flex-wrap: wrap; align-items: center; gap: 4px 12px; margin: 5px 0 0; font-size: 14px; line-height: 1.65; }
.page-intro :deep(a) { display: inline-flex; align-items: center; gap: 5px; color: var(--aic-primary); }
.page-intro :deep(a:hover) { text-decoration: underline; }
@media (max-width: 760px) {
  .page-intro { align-items: flex-start; gap: 10px; }
  .page-symbol { width: 36px; height: 36px; border-radius: 10px; font-size: 19px; }
  .page-intro p { font-size: 13px; }
}
</style>
