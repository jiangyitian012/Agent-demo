<script setup>
import { ref, onMounted, onBeforeUnmount, nextTick } from 'vue'
import { BarsOutlined, ArrowUpOutlined } from '@ant-design/icons-vue'

const props = defineProps({ chapters: { type: Array, required: true } })
defineEmits(['open'])
const current = ref(props.chapters[0][0])
const list = ref(null)
let frame = 0

// 阅读进度以正文的实际位置为准，切换图示或展开示例后仍可重新定位。
function measure() {
  frame = 0
  let id = props.chapters[0][0]
  const bottom = window.scrollY + window.innerHeight >= document.documentElement.scrollHeight - 2
  for (const [anchor] of props.chapters) {
    const heading = document.getElementById(anchor)
    if (heading && (bottom || heading.getBoundingClientRect().top <= 80)) id = anchor
  }
  if (current.value === id) return
  current.value = id
  // 只滚动目录自身，不能让目录抢走正文的滚动位置。
  nextTick(function () {
    const menu = list.value
    const row = menu?.querySelector('[aria-current]')
    if (!row || !menu.clientHeight) return
    if (row.offsetTop < menu.scrollTop) menu.scrollTop = row.offsetTop
    else if (row.offsetTop + row.offsetHeight > menu.scrollTop + menu.clientHeight)
      menu.scrollTop = row.offsetTop + row.offsetHeight - menu.clientHeight
  })
}
function schedule() {
  if (!frame) frame = requestAnimationFrame(measure)
}
onMounted(function () {
  schedule()
  window.addEventListener('scroll', schedule, { passive: true })
  window.addEventListener('resize', schedule)
})
onBeforeUnmount(function () {
  window.removeEventListener('scroll', schedule)
  window.removeEventListener('resize', schedule)
  cancelAnimationFrame(frame)
})
</script>

<template>
  <nav class="directory" aria-label="本页目录">
    <div class="directory-title"><BarsOutlined aria-hidden="true" />本页目录</div>
    <select aria-label="跳转到章节" :value="current" @change="$emit('open', $event.target.value)">
      <option v-for="[id, label] in chapters" :key="id" :value="id">{{ label }}</option>
    </select>
    <!-- 复制链接或在新标签页打开时，保留控制台路由与文档章节。 -->
    <div ref="list" class="links">
      <a v-for="[id, label] in chapters" :key="id" :href="'#/docs#' + id"
        :aria-current="id === current ? 'location' : undefined" @click.exact.prevent="$emit('open', id)">{{ label }}</a>
    </div>
    <button type="button" @click="$emit('open', 'top')"><ArrowUpOutlined aria-hidden="true" />回到顶部</button>
  </nav>
</template>

<style scoped>
.directory { position: sticky; top: 16px; align-self: start; display: flex; flex-direction: column; max-height: calc(100vh - 32px); padding: 16px 10px 8px; background: #fff; border-radius: 10px; border: 1px solid #e4ebf5; }
.directory-title, .directory button { display: flex; align-items: center; gap: 9px; padding: 5px 12px; }
.directory-title { color: #1a3250; font-size: 16px; font-weight: 600; margin: 0 0 13px; }
.directory-title .anticon { color: #2769f3; font-size: 18px; }
.directory select { display: none; }
.links { position: relative; overflow-y: auto; scrollbar-width: thin; }
.links a { display: block; position: relative; margin: 2px 0; padding: 10px 12px 10px 20px; font-size: 14px; line-height: 1.45; color: #425775; text-decoration: none; border-radius: 5px; }
.links a:hover { color: #1759d5; background: #f5f8fe; }
.links a[aria-current] { color: #1556d9; font-weight: 600; background: #eaf2ff; }
.links a[aria-current]::before { content: ''; position: absolute; inset: 10px auto 10px 6px; background: #337bfa; width: 3px; border-radius: 3px; }
.directory button { margin: 12px 4px 0; padding: 13px 8px 6px; background: none; border: 0; border-top: 1px solid #e8edf6; color: #516a89; font-size: 13px; }
.directory button:hover { color: #1556d9; }
@media (max-width: 1099px) {
  .directory { position: static; flex-direction: row; align-items: center; padding: 10px; gap: 10px; }
  .directory-title { font-size: 14px; margin: 0; padding: 3px; }
  .directory button, .links { display: none; }
  .directory select { display: block; flex: 1; min-width: 0; width: 100%; height: 36px; color: #1a458b; padding-block: 0; padding-inline-start: 10px; background-color: #f5f9ff; border: 1px solid #d9e7fa; border-radius: 6px; }
}
</style>
