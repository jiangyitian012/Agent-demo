<script setup>
import { computed, onBeforeUnmount, ref } from 'vue'
import { CloseOutlined } from '@ant-design/icons-vue'
import { icons } from './icons'

const props = defineProps({ pages: { type: Array, required: true }, current: String })
const emit = defineEmits(['select'])

// 只对已经按账号权限过滤的入口分组，保留原菜单顺序，避免出现空分组。
const groups = computed(function () {
  const result = new Map()
  for (const page of props.pages) {
    if (!result.has(page.group)) result.set(page.group, [])
    result.get(page.group).push(page)
  }
  return Array.from(result)
})

// 桌面和抽屉使用同一份菜单。窄屏交给原生对话框处理焦点和 Esc。
const panel = ref(null)
const media = window.matchMedia('(max-width: 760px)')
const compact = ref(media.matches)
function close() {
  if (panel.value?.open) panel.value.close()
}
function open() {
  if (compact.value) panel.value.showModal()
}
function resize() {
  close()
  compact.value = media.matches
}
function select(id) {
  close()
  emit('select', id)
}
media.addEventListener('change', resize)
onBeforeUnmount(function () { media.removeEventListener('change', resize) })
defineExpose({ open })
</script>

<template>
  <component :is="compact ? 'dialog' : 'aside'" id="workspace-navigation" ref="panel"
    class="sidebar" aria-label="工作空间导航" @click.self="close">
    <div class="navigation-inner">
      <div class="brand">
        <div class="brand-icon">AI</div>
        <div><strong>AI 中台</strong><small>能力管理平台</small></div>
        <button v-if="compact" type="button" aria-label="关闭导航" @click="close"><CloseOutlined aria-hidden="true" /></button>
      </div>
      <nav aria-label="工作空间">
        <section v-for="[title, items] in groups" :key="title" :aria-label="title">
          <h2 class="side-label">{{ title }}</h2>
          <button v-for="item in items" :key="item.id" type="button" class="side-link"
            :class="{ active: current === item.id }" :aria-current="current === item.id ? 'page' : undefined"
            @click="select(item.id)">
            <component :is="icons[item.id]" class="side-icon" aria-hidden="true" />
            <span>{{ item.name }}</span>
          </button>
        </section>
      </nav>
      <div class="side-note">独立 AI 服务 <small>NLU · DST · DPL · NLG</small></div>
    </div>
  </component>
</template>

<style scoped>
.sidebar {
  flex: 0 0 220px; align-self: flex-start; position: sticky; top: 0;
  height: 100vh; height: 100dvh; margin: 0; padding: 0;
  border: none; border-right: 1px solid var(--aic-border-soft);
  background: var(--aic-sidebar-gradient); color: var(--aic-text);
}
.navigation-inner { display: flex; flex-direction: column; height: 100%; }
.brand {
  display: flex; flex: none; align-items: center; gap: 12px; height: 64px;
  padding: 0 21px; border-bottom: 1px solid var(--aic-border-soft);
}
.brand-icon { width: 36px; height: 36px; box-shadow: 0 4px 10px #2368d52b; }
.brand strong { display: block; font-size: 16px; }
.brand small { display: block; margin-top: 2px; font-size: 11px; color: var(--aic-text-muted); }
.brand button {
  margin-left: auto; width: 36px; height: 36px; border: none; border-radius: 8px;
  background: var(--aic-surface-muted); color: var(--aic-text-secondary);
}
nav { padding: 22px 12px; flex: 1; overflow-y: auto; overscroll-behavior: contain; scrollbar-width: thin; }
section + section { margin-top: 22px; }
.side-label {
  display: flex; align-items: center; gap: 13px; margin: 0 12px 9px;
  color: var(--aic-text-muted); font-size: 12px; line-height: 20px; font-weight: 500; letter-spacing: .05em;
}
.side-label::after { content: ''; height: 1px; flex: 1; background: var(--aic-border-soft); }
.side-link {
  position: relative; display: flex; align-items: center; gap: 13px; width: 100%; min-height: 43px;
  padding: 9px 14px; margin: 3px 0; text-align: left; font-size: 14px; line-height: 1.5;
  background: transparent; border: none; border-radius: 8px; color: var(--aic-text-secondary);
  transition: background-color .15s ease, color .15s ease;
}
.side-icon { font-size: 18px; color: var(--aic-text-muted); }
.side-link:hover { background: var(--aic-surface); color: var(--aic-primary); }
.side-link.active { background: var(--aic-primary-soft); color: var(--aic-primary); font-weight: 600; }
.side-link.active::before {
  content: ''; position: absolute; left: 0; width: 3px; height: 19px;
  border-radius: 3px; background: currentColor;
}
.side-link:is(.active, :hover) .side-icon { color: inherit; }
button:focus-visible { outline: 2px solid var(--aic-primary); outline-offset: 2px; }
.side-note { margin: 0 22px; padding: 18px 2px; color: var(--aic-text-secondary); border-top: 1px solid var(--aic-border-soft); font-size: 12px; }
.side-note small { display: block; font-size: 11px; color: var(--aic-text-muted); margin-top: 5px; }
@media (max-width: 900px) {
  .sidebar { flex-basis: 178px; }
  .side-link { padding-left: 11px; gap: 10px; }
}
dialog.sidebar {
  position: fixed; inset: 0 auto 0 0; width: min(286px, 86vw);
  max-height: 100dvh; box-shadow: 10px 0 28px #0b255521;
}
dialog.sidebar::backdrop { background: #10274155; }
:global(body:has(dialog#workspace-navigation[open])) { overflow: hidden; }
@media (max-height: 750px) { .side-note { display: none; } }
</style>
