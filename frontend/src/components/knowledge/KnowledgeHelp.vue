<script setup lang="ts">
import { InfoCircleOutlined, ArrowRightOutlined } from '@ant-design/icons-vue'
import { hasPermission } from '@/permissions'

// 三个调试页共用说明布局，各页直接提供与当前表单或表格对应的字段释义。
defineProps<{ purpose: string }>()
</script>

<template>
  <aside class="knowledge-help" aria-label="功能与参数说明">
    <div class="help-intro">
      <InfoCircleOutlined aria-hidden="true" />
      <span>{{ purpose }}</span>
      <router-link v-if="hasPermission('menu.tenant.docs')" to="/docs#guide-knowledge">
        查看检索原理 <ArrowRightOutlined aria-hidden="true" />
      </router-link>
    </div>
    <dl><slot /></dl>
  </aside>
</template>

<style scoped>
.knowledge-help {
  margin: 0 0 18px;
  padding: 14px 16px;
  background: #f5f9ff;
  border: 1px solid #dce9fc;
  border-radius: 8px;
  font-size: 13px;
  line-height: 1.65;
  color: #48617c;
}
.help-intro {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr) auto;
  align-items: baseline;
  gap: 4px 8px;
  color: #1b385c;
  font-size: 14px;
}
.help-intro > .anticon, .help-intro a { color: #1554c9; }
.help-intro a { font-size: 13px; white-space: nowrap; }
.knowledge-help dl {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 225px), 1fr));
  gap: 10px 24px;
  margin: 10px 0 0;
}
.knowledge-help :deep(dt) { color: #23456f; font-weight: 600; }
.knowledge-help :deep(dd) { margin: 2px 0 0; }
@media (max-width: 720px) {
  .help-intro { grid-template-columns: auto minmax(0, 1fr); }
  .help-intro a { grid-column: 2; }
}
</style>
