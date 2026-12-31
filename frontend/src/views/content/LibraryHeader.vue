<script setup lang="ts">
import { ArrowLeftOutlined, ReadOutlined } from '@ant-design/icons-vue'
import PageIntro from '../../shell/PageIntro.vue'
import { hasPermission } from '@/permissions'

// 两个库共享导航和标题布局，操作按钮仍由各自页面按原有权限提供。
defineProps<{ kind: 'knowledge' | 'memory'; title: string; backLabel?: string; docsLabel: string }>()
defineEmits(['back'])
</script>

<template>
  <header class="library-header">
    <button v-if="backLabel" type="button" class="page-back" @click="$emit('back')">
      <ArrowLeftOutlined aria-hidden="true" />{{ backLabel }}
    </button>
    <div class="page-heading library-heading">
      <PageIntro :page="kind === 'memory' ? 'memory-libraries' : 'knowledge'" :title="title">
        <slot />
        <router-link v-if="hasPermission('menu.tenant.docs')" to="/docs">
          <ReadOutlined aria-hidden="true" />{{ docsLabel }}
        </router-link>
      </PageIntro>
      <slot name="action" />
    </div>
  </header>
</template>

<style>
/* 公共布局只作用于知识库和记忆库，不改变控制台其他表格和抽屉。 */
.library-page .library-panel {
  min-width: 0; padding: 22px 24px; background: var(--aic-surface);
  border: 1px solid var(--aic-border-soft); border-radius: 12px;
  box-shadow: 0 4px 18px #173b7006;
}
.library-page .library-panel.ant-card { padding: 0; }
.library-page .library-panel .ant-card-body { padding: 22px 24px; }
.library-page .library-bar { display: flex; align-items: center; flex-wrap: wrap; gap: 10px; margin-bottom: 18px; }
.library-page .library-bar h2 { color: var(--aic-text); margin: 0; font-size: 16px; font-weight: 600; }
.library-page .library-bar small { color: var(--aic-text-muted); font-size: 13px; }
.library-page .library-table .ant-table-cell { vertical-align: middle; overflow-wrap: anywhere; }
.library-page .library-table .ant-table-thead th { background: var(--aic-surface-muted); font-size: 13px; color: var(--aic-text-secondary); }
.library-page .ant-table-pagination.ant-pagination { margin-bottom: 0; }
.library-page .ant-empty { margin: 30px auto; }
.library-page .ant-empty-description { color: var(--aic-text-muted); font-size: 14px; }
.library-page .library-name {
  width: fit-content; max-width: 100%; padding: 0; border: none; background: transparent;
  color: var(--aic-primary); font-weight: 600; text-align: left; overflow-wrap: anywhere;
}
.library-page .library-name:hover { text-decoration: underline; }
.library-page .row-actions .ant-btn-link { padding-inline: 4px; font-size: 13px; }
@media (max-width: 900px) {
  .library-page .library-panel:not(.ant-card), .library-page .library-panel .ant-card-body { padding: 15px; }
  .library-page .library-table:has(.ant-table-ping-right)::before {
    content: '向左滑动表格，查看更多字段和操作';
    display: block; margin-bottom: 9px; color: var(--aic-text-muted); font-size: 12px;
  }
  /* 窄屏固定列会相互遮住，允许表格整体横滑查看。 */
  .library-page .ant-table-cell-fix-left, .library-page .ant-table-cell-fix-right { position: static !important; }
  .library-page .ant-table-cell-fix-left-last::after, .library-page .ant-table-cell-fix-right-first::after { display: none; }
}
</style>
