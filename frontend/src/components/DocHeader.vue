<script setup>
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { ApiTwoTone, AppstoreTwoTone, BookTwoTone, BugTwoTone, CodeTwoTone, DeploymentUnitOutlined,
  SearchOutlined, ArrowRightOutlined, CloseCircleFilled } from '@ant-design/icons-vue'
import { books, findEntries } from '../docs/chapters'

defineProps({ tab: { type: String, required: true } })
const emit = defineEmits(['open'])
const icons = { guide: DeploymentUnitOutlined, debug: BugTwoTone, features: BookTwoTone, skills: AppstoreTwoTone,
  integration: ApiTwoTone, access: CodeTwoTone }
const input = ref(null)
const query = ref('')
const active = ref(0)
const focused = ref(false)
const matches = computed(function () { return findEntries(query.value) })
const expanded = computed(function () { return focused.value && !!query.value.trim() })

// Ctrl / ⌘ + K 仅在阅读使用文档时可用，不干预其他表单的编辑操作。
function shortcut(event) {
  if (!(event.ctrlKey || event.metaKey) || event.key.toLowerCase() !== 'k') return
  if (event.target !== input.value && event.target.closest('input, textarea, select, [contenteditable]')) return
  event.preventDefault()
  input.value.focus()
  input.value.select()
}
onMounted(function () { window.addEventListener('keydown', shortcut) })
onBeforeUnmount(function () { window.removeEventListener('keydown', shortcut) })

function reset() {
  query.value = ''
  active.value = 0
}
function visit(id) {
  reset()
  input.value.blur()
  emit('open', id)
}
function handleKey(event) {
  if (event.isComposing) return
  if (event.key === 'Escape') {
    reset()
    input.value.blur()
    return
  }
  const count = matches.value.length
  if (!count) return
  if (event.key === 'Enter') {
    visit(matches.value[active.value].id)
    return
  }
  if (event.key !== 'ArrowDown' && event.key !== 'ArrowUp') return
  event.preventDefault()
  active.value = (active.value + (event.key === 'ArrowDown' ? 1 : -1) + count) % count
  document.getElementById('doc-match-' + active.value)?.scrollIntoView({ block: 'nearest' })
}
</script>

<template>
  <header class="doc-head">
    <div class="banner">
      <h1>使用文档</h1>
      <div class="lookup">
        <SearchOutlined aria-hidden="true" />
        <input ref="input" v-model="query" role="combobox" aria-label="搜索使用文档" aria-autocomplete="list"
          autocomplete="off" placeholder="搜索章节或功能，例如知识检索、断点恢复"
          :aria-expanded="expanded" aria-controls="doc-matches"
          :aria-activedescendant="expanded && matches.length ? 'doc-match-' + active : undefined"
          @focus="focused = true" @blur="focused = false" @input="active = 0" @keydown="handleKey">
        <button v-if="query" type="button" aria-label="清空搜索" @mousedown.prevent @click="reset(); input.focus()">
          <CloseCircleFilled aria-hidden="true" />
        </button>
        <kbd v-else>Ctrl K</kbd>
        <div v-show="expanded" id="doc-matches" class="matches" role="listbox" aria-label="文档搜索结果">
          <div v-for="(item, i) in matches" :id="'doc-match-' + i" :key="item.id" role="option"
            :aria-selected="active === i" @mousemove="active = i" @mousedown.prevent @click="visit(item.id)">
            <span>{{ item.title }}</span><small>{{ books[item.book].title }}</small>
          </div>
          <p v-if="!matches.length" role="status">没有匹配的内容，试试“召回”或“模型”。</p>
        </div>
      </div>
    </div>
    <nav class="tabs" aria-label="文档分类">
      <button v-for="(book, id) in books" :key="id" type="button" :class="{ selected: tab === id }"
        :aria-pressed="tab === id" @click="visit(id)">
        <span class="book-icon" aria-hidden="true"><component :is="icons[id]" two-tone-color="#2866f1" /></span>
        {{ book.title }}
        <ArrowRightOutlined class="go" aria-hidden="true" />
      </button>
    </nav>
  </header>
</template>

<style scoped>
.doc-head { margin-bottom: 22px; }
.banner {
  padding: 28px 4% 62px;
  border-radius: 14px;
  background: url("../docs/library.svg") no-repeat 94% 44% / auto 100%,
    radial-gradient(ellipse 65% 230% at 106% 18%, #ccddff 0 45%, transparent 45.3%),
    linear-gradient(111deg,#e8f5ff,#dfecff 55%,#d7e6ff);
}
.banner h1 { margin: 0 0 16px; font-size: 30px; font-weight: 650; color: #102645; line-height: 1.35; letter-spacing: .02em; }
.lookup {
  position: relative; display: flex; align-items: center; gap: 10px;
  width: min(55%, 560px); height: 46px; padding: 0 14px; color: #6681a6;
  background: white; box-shadow: 0 4px 14px #3c76bc0e; border-radius: 8px; border: 1px solid #dce8fb;
}
.lookup:focus-within { border-color: #538bf6; box-shadow: 0 0 0 3px #367df315; }
.lookup > .anticon { font-size: 18px; }
.lookup input { padding: 0; flex: 1; min-width: 0; height: 100%; border: none; outline: none; color: #142b4c; background: transparent; }
.lookup input::placeholder { color: #778aa4; }
.lookup button { background: none; padding: 5px; border: 0; color: #6c82a0; }
.lookup kbd { border-radius: 4px; padding: 2px 6px; background: #f4f7fb; color: #617798; border: 1px solid #e2eaf4; font-family: inherit; font-size: 12px; line-height: 1.4; white-space: nowrap; }
.matches {
  position: absolute; left: 0; right: 0; top: calc(100% + 7px); z-index: 30;
  border: 1px solid #dce6f7; border-radius: 9px; padding: 5px;
  background: #fff; box-shadow: 0 14px 34px #143c7626; max-height: min(390px, 45vh); overflow: auto;
}
.matches [role=option], .matches p { margin: 0; padding: 10px 12px; color: #314562; line-height: 1.5; }
.matches [role=option] { display: flex; align-items: center; justify-content: space-between; gap: 12px; cursor: pointer; border-radius: 5px; overflow-wrap: anywhere; }
.matches small { color: #627895; flex-shrink: 0; }
.matches [aria-selected=true] { color: #174fd4; background: #edf4ff; }
.doc-head .tabs { display: grid; grid-template-columns: repeat(6,minmax(0,1fr)); gap: 14px; margin: -33px 2.4% 0; overflow: visible; }
.tabs button {
  display: flex; align-items: center; gap: 10px; min-height: 78px; padding: 10px clamp(10px, 1vw, 20px);
  color: #223956; font-size: 16px; font-weight: 550; border: 1px solid #e3ebf5; border-radius: 10px;
  background: #fff; box-shadow: 0 5px 14px #152f5908; transition: border-color .15s, box-shadow .15s;
}
.tabs button:is(.selected,:hover,:focus-visible) { color: #1657dd; border-color: #76a7ff; background: #fff; box-shadow: 0 5px 16px #236df318; }
.tabs button.selected { background: linear-gradient(120deg,#fff,#f0f6ff); }
.book-icon { display: grid; place-items: center; width: 40px; height: 40px; color: #2664ee; font-size: 23px; border-radius: 11px; background: #eef5ff; }
.selected .book-icon { background: #dfebff; }
.go { margin-left: auto; font-size: 14px; opacity: 0; }
button:is(.selected,:hover,:focus-visible) .go { opacity: 1; }
@media (max-width: 1560px) {
  .tabs button { justify-content: center; font-size: 15px; padding: 9px; gap: 9px; }
  .book-icon { width: 36px; height: 36px; font-size: 21px; }
  .go { display: none; }
  .doc-head .tabs { gap: 10px; }
}
@media (max-width: 1330px) {
  .tabs button { padding: 8px; font-size: 14px; justify-content: center; gap: 8px; }
  .doc-head .tabs { gap: 8px; }
  .banner { background-size: 43% auto, auto, auto; }
}
@media (max-width: 1190px) {
  .tabs button { flex-direction: column; min-height: 72px; gap: 5px; font-size: 13px; }
  .book-icon { height: 30px; width: 30px; font-size: 19px; border-radius: 8px; }
  .lookup { width: 65%; }
  .banner { background-position: 110% 12%, center, center; }
}
@media (max-width: 760px) {
  .doc-head { margin-bottom: 14px; }
  .banner { padding: 19px 14px 44px; background-position: 98% -14px,center,center; background-size: 154px auto, auto, auto; }
  .banner h1 { font-size: 23px; }
  .lookup { width: 100%; height: 40px; font-size: 13px; }
  .lookup kbd { display: none; }
  .book-icon { width: 24px; height: 24px; font-size: 16px; border-radius: 6px; }
  .doc-head .tabs { grid-template-columns: repeat(3, minmax(0,1fr)); margin: -22px 0 0; gap: 6px; }
  .tabs button { flex-direction: row; padding: 6px 0; font-size: 12px; gap: 5px; min-height: 46px; border-radius: 7px; }
}
@media(max-width: 360px) { .doc-head .tabs button { font-size: 11px; white-space: normal; } }
</style>
