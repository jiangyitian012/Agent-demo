<script>
import ResourcePanel from './components/ResourcePanel.vue'
import GraphConsole from './components/GraphConsole.vue'
import ModelConfigPanel from './components/ModelConfigPanel.vue'
import KnowledgeBaseView from './views/content/KnowledgeBaseView.vue'
import MemoryLibraryView from './views/development/MemoryLibraryView.vue'
import DocsPanel from './components/DocsPanel.vue'
import zhCN from 'ant-design-vue/es/locale/zh_CN'

export default {
  components: { ResourcePanel, GraphConsole, ModelConfigPanel, KnowledgeBaseView, MemoryLibraryView, DocsPanel },
  data() {
    return {
      page: 'graph',
      locale: zhCN,
      pages: [
        { id: 'graph', icon: '◈', name: '图流程调试', caption: '查看节点与检查点' },
        { id: 'models', icon: '◉', name: '模型配置', caption: '配置模型与密钥' },
        { id: 'agents', icon: '▦', name: '智能体开发', caption: '配置模型与能力' },
        { id: 'prompts', icon: '✎', name: '提示词模板', caption: '管理系统提示词' },
        { id: 'knowledge', icon: '▤', name: '知识库', caption: '维护文档与知识' },
        { id: 'memory-libraries', icon: '▧', name: '记忆库', caption: '维护用户记忆' },
        { id: 'docs', icon: '▣', name: '使用文档', caption: '架构与接入说明', hidden: true }
      ]
    }
  },
  computed: {
    current() {
      return this.pages.find(function (item) { return item.id === this.page }, this) || this.pages[0]
    }
  },
  mounted() {
    this.locationHandler = this.syncLocation.bind(this)
    window.addEventListener('hashchange', this.locationHandler)
    this.syncLocation()
  },
  beforeUnmount() { window.removeEventListener('hashchange', this.locationHandler) },
  methods: {
    syncLocation() {
      const hash = window.location.hash
      if (hash.startsWith('#/docs')) this.page = 'docs'
      else if (hash.startsWith('#/development/memory')) this.page = 'memory-libraries'
    }
  }
}
</script>

<template>
  <a-config-provider :locale="locale">
  <div class="shell">
    <aside class="sidebar">
      <div class="brand"><div class="brand-icon">AI</div><div><strong>AI 中台</strong><small>能力管理平台</small></div></div>
      <div class="side-label">工作空间</div>
      <button v-for="item in pages.filter(function (entry) { return !entry.hidden })" :key="item.id" class="side-link" :class="{ active: page === item.id }" @click="page = item.id">
        <span class="side-icon">{{ item.icon }}</span><span>{{ item.name }}</span>
      </button>
      <div class="side-note"><span>●</span> 独立 AI 服务<br><small>NLU · DST · DPL · NLG</small></div>
    </aside>
    <div class="content">
      <header class="topbar"><span>AI 工作空间 <span class="crumb">/</span> <strong>{{ current.name }}</strong></span><span class="top-right"><button class="docs-link" @click="page = 'docs'">使用文档</button>管理控制台</span></header>
      <main class="main">
        <GraphConsole v-if="page === 'graph'" />
        <ModelConfigPanel v-else-if="page === 'models'" />
        <KnowledgeBaseView v-else-if="page === 'knowledge'" />
        <MemoryLibraryView v-else-if="page === 'memory-libraries'" />
        <DocsPanel v-else-if="page === 'docs'" />
        <ResourcePanel v-else :key="page" :type="page" />
      </main>
    </div>
  </div>
  </a-config-provider>
</template>
