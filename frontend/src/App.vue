<script>
import { sessionNamespace } from './components/graph/flow'
import ResourcePanel from './components/ResourcePanel.vue'
import GraphConsole from './components/GraphConsole.vue'
import ModelConfigPanel from './components/ModelConfigPanel.vue'
import KnowledgeBaseView from './views/content/KnowledgeBaseView.vue'
import MemoryLibraryView from './views/development/MemoryLibraryView.vue'
import DocsPanel from './components/DocsPanel.vue'
import LoginPanel from './components/LoginPanel.vue'
import PasswordPanel from './components/PasswordPanel.vue'
import TenantPanel from './components/TenantPanel.vue'
import MemberPanel from './components/MemberPanel.vue'
import MemoryMigrationPanel from './components/MemoryMigrationPanel.vue'
import RolePanel from './components/RolePanel.vue'
import PermissionPanel from './components/PermissionPanel.vue'
import SkillPanel from './components/SkillPanel.vue'
import { request, jsonRequest } from './api'
import zhCN from 'ant-design-vue/es/locale/zh_CN'

/** 展示服务端确认的身份和工作区；前端菜单不代替服务端授权。 */
export default {
  components: { ResourcePanel, GraphConsole, ModelConfigPanel, KnowledgeBaseView, MemoryLibraryView, DocsPanel, LoginPanel, PasswordPanel, TenantPanel, MemberPanel, MemoryMigrationPanel, RolePanel, PermissionPanel, SkillPanel },
  data() {
    return {
      page: 'graph', locale: zhCN, identity: null, loading: true, changePassword: false, workspaces: [], workspaceId: 0, error: '',
      pages: [
        { id: 'graph', icon: '◈', name: '图流程调试', tenant: 'graph' },
        { id: 'models', icon: '◉', name: '模型配置', tenant: 'models' },
        { id: 'agents', icon: '▦', name: '智能体开发', tenant: 'agents' },
        { id: 'skills', icon: '✧', name: '技能库', tenant: 'skills' },
        { id: 'prompts', icon: '✎', name: '提示词模板', tenant: 'prompts' },
        { id: 'knowledge', icon: '▤', name: '知识库', tenant: 'knowledge' },
        { id: 'memory-libraries', icon: '▧', name: '记忆库', tenant: 'memory' },
        { id: 'tenants', icon: '▣', name: '租户管理', platform: 'tenants' },
        { id: 'members', icon: '♙', name: '成员管理', tenant: 'members', platform: 'members' },
        { id: 'roles', icon: '♧', name: '角色管理', tenant: 'roles', platform: 'roles' },
        { id: 'permissions', icon: '☷', name: '权限目录', platform: 'permissions' },
        { id: 'migration', icon: '⇄', name: '历史记忆归属', platform: 'migration' },
        { id: 'docs', icon: '▣', name: '使用文档', tenant: 'docs', platform: 'docs', hidden: true }
      ]
    }
  },
  computed: {
    visiblePages() {
      const owner = this
      return this.pages.filter(function (item) {
        return !item.hidden && owner.canOpen(item)
      })
    },
    current() { return this.pages.find(function (item) { return item.id === this.page }, this) || { name: '工作空间' } },
    docsAllowed() { const item = this.pages.find(function (value) { return value.id === 'docs' }); return this.canOpen(item) }
  },
  watch: {
    // router-link 使用浏览器历史记录更新地址，和直接打开章节链接共用同一套菜单校验。
    '$route.fullPath': 'syncLocation'
  },
  async mounted() {
    this.unauthorizedHandler = this.sessionExpired.bind(this)
    this.storageHandler = this.storageChanged.bind(this)
    window.addEventListener('aic4j:unauthorized', this.unauthorizedHandler)
    window.addEventListener('storage', this.storageHandler)
    this.syncLocation()
    try { await this.acceptIdentity(await request('/auth/session')) } catch (error) { this.sessionExpired() }
    finally { this.loading = false }
  },
  beforeUnmount() {
    window.removeEventListener('aic4j:unauthorized', this.unauthorizedHandler)
    window.removeEventListener('storage', this.storageHandler)
  },
  methods: {
    syncLocation() {
      const path = this.$route.path
      // 登录前由 acceptIdentity 统一校验，登录后的哈希导航也必须符合菜单授权。
      const target = path === '/docs' ? 'docs' : path === '/development/memory' ? 'memory-libraries' : ''
      const page = this.pages.find(function (item) { return item.id === target })
      if (!page || (this.identity && !this.canOpen(page))) return
      this.page = target
      // 新页面由 mounted 定位，已打开的文档则原地切换，保留接入凭据表单。
      if (target === 'docs') this.$refs.docsPanel?.showSection(this.$route.hash)
    },
    openDocs() {
      if (!this.docsAllowed) return
      // 重复点击同一地址不会触发路由变化，也要回到文档开头。
      if (this.$route.fullPath === '/docs') this.syncLocation()
      else this.$router.replace('/docs')
    },
    selectPage(id) {
      // 离开文档时去掉章节地址，避免下次进入或刷新时误跳到旧章节。
      if (this.$route.path === '/docs') this.$router.replace('/')
      this.page = id
    },
    canOpen(item) {
      if (!this.identity || !item) return false
      const plane = this.identity.subjectTenantId === 0 ? 'platform' : 'tenant'
      return Boolean(item[plane]) && this.identity.permissions.includes('menu.' + plane + '.' + item[plane])
    },
    canWrite(group) { return this.identity.permissions.includes('tenant.' + group + '.write') },
    async acceptIdentity(value) {
      // 刷新时按登录人和工作区匹配断点与待确认操作，切换身份时不复用上个账号的会话。
      sessionStorage.setItem('aic4j:graph-owner', sessionNamespace(value))
      this.identity = value; this.workspaceId = value.workspaceTenantId; sessionStorage.setItem('aic4j:csrf', value.csrfToken); sessionStorage.setItem('aic4j:role', value.role); sessionStorage.setItem('aic4j:permissions', JSON.stringify(value.permissions || []))
      const selected = this.pages.find(function (item) { return item.id === this.page }, this)
      if (!this.canOpen(selected)) this.page = this.visiblePages.length ? this.visiblePages[0].id : (this.docsAllowed ? 'docs' : 'none')
    },
    async loggedIn(value) {
      await this.acceptIdentity(value); localStorage.setItem('aic4j:identity-change', String(Date.now()))
    },
    sessionExpired() { this.identity = null; sessionStorage.removeItem('aic4j:graph-owner'); this.changePassword = false; sessionStorage.removeItem('aic4j:csrf'); sessionStorage.removeItem('aic4j:role'); sessionStorage.removeItem('aic4j:permissions') },
    storageChanged(event) { if (event.key === 'aic4j:identity-change') window.location.reload() },
    async switchWorkspace() {
      try {
        await request('/auth/workspace', jsonRequest('POST', { tenantId: Number(this.workspaceId) }))
        localStorage.setItem('aic4j:identity-change', String(Date.now())); window.location.hash = ''; window.location.reload()
      } catch (error) { this.error = error.message; this.workspaceId = this.identity.workspaceTenantId }
    },
    async logout() {
      try {
        await request('/auth/logout', { method: 'POST' })
        this.sessionExpired(); localStorage.setItem('aic4j:identity-change', String(Date.now()))
      } catch (error) { this.error = error.message }
    },
    passwordChanged() { this.sessionExpired(); localStorage.setItem('aic4j:identity-change', String(Date.now())) }
  }
}
</script>

<template>
  <a-config-provider :locale="locale">
    <div v-if="loading" class="auth-loading">正在恢复登录状态…</div>
    <LoginPanel v-else-if="!identity" @login="loggedIn" />
    <PasswordPanel v-else-if="identity.mustChangePassword || changePassword" :required="identity.mustChangePassword" @changed="passwordChanged" @cancel="changePassword = false" />
    <div v-else class="shell">
      <aside class="sidebar">
        <div class="brand"><div class="brand-icon">AI</div><div><strong>AI 中台</strong><small>能力管理平台</small></div></div>
        <div class="side-label">工作空间</div>
        <button v-for="item in visiblePages" :key="item.id" class="side-link" :class="{ active: page === item.id }" @click="selectPage(item.id)"><span class="side-icon">{{ item.icon }}</span><span>{{ item.name }}</span></button>
        <div class="side-note"><span>●</span> 独立 AI 服务<br><small>NLU · DST · DPL · NLG</small></div>
      </aside>
      <div class="content">
        <header class="topbar"><span>AI 工作空间 <span class="crumb">/</span> <strong>{{ current.name }}</strong></span>
          <div class="top-right identity-bar"><button v-if="docsAllowed" class="docs-link" @click="openDocs">使用文档</button>
            <span>{{ identity.workspaceName }}</span><span>{{ identity.username }}</span><button class="docs-link" @click="changePassword = true">改密</button><button class="docs-link" @click="logout">退出</button></div>
        </header>
        <main class="main"><div v-if="error" class="error">{{ error }}</div>
          <GraphConsole v-if="page === 'graph'" :identity="identity" :key="identity.workspaceTenantId + ':' + identity.userId" /><ModelConfigPanel v-else-if="page === 'models'" />
          <SkillPanel v-else-if="page === 'skills'" :identity="identity" />
          <KnowledgeBaseView v-else-if="page === 'knowledge'" /><MemoryLibraryView v-else-if="page === 'memory-libraries'" />
          <DocsPanel v-else-if="page === 'docs'" ref="docsPanel" :identity="identity" /><TenantPanel v-else-if="page === 'tenants'" :identity="identity" />
          <MemberPanel v-else-if="page === 'members'" :identity="identity" /><RolePanel v-else-if="page === 'roles'" :identity="identity" /><PermissionPanel v-else-if="page === 'permissions'" :identity="identity" /><MemoryMigrationPanel v-else-if="page === 'migration'" /><p v-else-if="page === 'none'">当前账号尚未分配可用菜单，请联系管理员。</p><ResourcePanel v-else :key="page" :type="page" :read-only="!canWrite(page)" />
        </main>
      </div>
    </div>
  </a-config-provider>
</template>

<style scoped>
.auth-loading { min-height:100vh; display:grid; place-items:center; color:#71839a; }.identity-bar { display:flex; gap:13px; align-items:center; }.identity-bar select { width:auto; max-width:180px; padding:5px 8px; }.identity-bar .docs-link { padding:0; }
</style>
