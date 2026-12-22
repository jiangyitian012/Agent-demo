<script>
import guideMarkdown from '../docs/function-reference.md?raw'

/** 将本地 Markdown 详解解析成页面词条，页面只用文本插值展示内容。 */
function parseGuide(markdown) {
  const groups = []
  let currentGroup = null
  let currentItem = null
  const lines = markdown.split(/\r?\n/)
  for (const line of lines) {
    if (line.startsWith('## ')) {
      currentGroup = { id: 'section-' + groups.length, title: line.substring(3).trim(), items: [] }
      groups.push(currentGroup)
      currentItem = null
    } else if (line.startsWith('### ') && currentGroup) {
      currentItem = { title: line.substring(4).trim(), details: [] }
      currentGroup.items.push(currentItem)
    } else if (line.startsWith('- ') && currentItem) {
      const content = line.substring(2)
      const separator = content.indexOf('：')
      if (separator > 0) {
        currentItem.details.push({ label: content.substring(0, separator), text: content.substring(separator + 1) })
      }
    }
  }
  return groups
}

const guideGroups = parseGuide(guideMarkdown)

export default {
  name: 'FeatureReference',
  data() {
    return { query: '', groupId: 'all', groups: guideGroups }
  },
  computed: {
    totalCount() {
      let total = 0
      for (const group of this.groups) total += group.items.length
      return total
    },
    filteredGroups() {
      const needle = this.query.trim().toLowerCase()
      const result = []
      for (const group of this.groups) {
        if (this.groupId !== 'all' && this.groupId !== group.id) continue
        const groupMatches = needle && group.title.toLowerCase().includes(needle)
        const items = []
        for (const item of group.items) {
          let searchable = item.title
          for (const detail of item.details) searchable += ' ' + detail.label + ' ' + detail.text
          if (!needle || groupMatches || searchable.toLowerCase().includes(needle)) items.push(item)
        }
        if (items.length) result.push({ id: group.id, title: group.title, items: items })
      }
      return result
    },
    matchedCount() {
      let total = 0
      for (const group of this.filteredGroups) total += group.items.length
      return total
    }
  },
  methods: {
    clearFilters() {
      this.query = ''
      this.groupId = 'all'
    }
  }
}
</script>

<template>
  <div class="feature-reference">
    <h2>功能与原理详解</h2>
    <p class="feature-intro">按功能说明它是什么、解决什么问题、怎样工作，以及使用时需要留意什么。共 {{ totalCount }} 项，可搜索术语或选择章节。</p>
    <div class="feature-filters">
      <label class="feature-search-label" for="feature-reference-search">搜索功能</label>
      <input id="feature-reference-search" v-model.trim="query" type="search" placeholder="例如：语义检索、召回、复杂事件" autocomplete="off">
      <label class="feature-section-label" for="feature-reference-section">章节</label>
      <select id="feature-reference-section" v-model="groupId">
        <option value="all">全部章节</option>
        <option v-for="group in groups" :key="group.id" :value="group.id">{{ group.title }}</option>
      </select>
      <button type="button" @click="clearFilters">清除</button>
    </div>
    <p class="feature-count" role="status">显示 {{ matchedCount }} / {{ totalCount }} 项</p>
    <p v-if="!filteredGroups.length" class="feature-empty">没有找到匹配内容。可换个关键词或清除筛选条件。</p>
    <section v-for="group in filteredGroups" :key="group.id" class="feature-group">
      <h2>{{ group.title }} <span>{{ group.items.length }} 项</span></h2>
      <article v-for="item in group.items" :key="item.title" class="feature-item">
        <h3>{{ item.title }}</h3>
        <dl>
          <div v-for="detail in item.details" :key="detail.label">
            <dt>{{ detail.label }}</dt>
            <dd>{{ detail.text }}</dd>
          </div>
        </dl>
      </article>
    </section>
  </div>
</template>

<style scoped>
.feature-reference { color: #19304d; }
.feature-reference > h2 { margin: 0 0 8px; font-size: 20px; }
.feature-intro { margin: 0 0 18px; color: #536980; line-height: 1.75; }
.feature-filters { display: grid; grid-template-columns: auto minmax(220px, 1fr) auto minmax(180px, .75fr) auto; gap: 10px; align-items: center; margin: 18px 0 8px; }
.feature-filters label { color: #536980; font-size: 13px; }
.feature-filters input, .feature-filters select { width: 100%; min-height: 38px; padding: 7px 10px; border: 1px solid #d6e0ef; border-radius: 6px; color: #19304d; background: #fff; }
.feature-filters button { min-height: 38px; padding: 0 14px; border: 1px solid #cbd8eb; border-radius: 6px; color: #2553c7; background: #fff; cursor: pointer; }
.feature-count { color: #6b7f98; font-size: 12px; }
.feature-group { margin-top: 24px; }
.feature-group > h2 { display: flex; align-items: baseline; gap: 10px; padding: 0 0 9px; border-bottom: 1px solid #e4eaf2; font-size: 17px; }
.feature-group > h2 span { color: #8292a7; font-size: 12px; font-weight: 400; }
.feature-item { margin: 12px 0; padding: 16px 18px; border: 1px solid #e3eaf3; border-radius: 8px; background: #fff; }
.feature-item h3 { margin: 0 0 12px; color: #1d4ed8; font-size: 15px; }
.feature-item dl { margin: 0; }
.feature-item dl > div { display: grid; grid-template-columns: 100px minmax(0, 1fr); gap: 10px; padding: 7px 0; }
.feature-item dt { color: #536980; font-weight: 600; }
.feature-item dd { margin: 0; color: #344b66; line-height: 1.7; overflow-wrap: anywhere; }
.feature-empty { padding: 28px; text-align: center; color: #71839a; background: #f6f9fd; border-radius: 8px; }
@media (max-width: 720px) {
  .feature-filters { grid-template-columns: 1fr; }
  .feature-filters label { margin-bottom: -6px; }
  .feature-item dl > div { grid-template-columns: 1fr; gap: 3px; }
}
</style>
