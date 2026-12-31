<script>
import LoginPanel from './components/LoginPanel.vue'
import PasswordPanel from './components/PasswordPanel.vue'
import { request } from './api'
import { canOpen, landingPage, pageFromPath, pageTitle, sidebar } from './shell/navigation'
import { clearIdentity, notifyIdentityChange, saveIdentity } from './shell/session'
import zhCN from 'ant-design-vue/es/locale/zh_CN'

/** 管理登录、改密和页面切换。页面入口共用同一份权限清单。 */
export default {
  components: { LoginPanel, PasswordPanel },
  data() {
    return {
      page: 'graph',
      locale: zhCN,
      identity: null,
      loading: true,
      changePassword: false,
      error: ''
    }
  },
  computed: {
    visiblePages() { return sidebar(this.identity) },
    currentTitle() { return pageTitle(this.page) },
    docsAllowed() { return canOpen(this.identity, 'docs') }
  },
  watch: {
    '$route.fullPath': 'syncLocation'
  },
  async mounted() {
    this.unauthorizedHandler = this.sessionExpired.bind(this)
    this.storageHandler = this.storageChanged.bind(this)
    window.addEventListener('aic4j:unauthorized', this.unauthorizedHandler)
    window.addEventListener('storage', this.storageHandler)
    try {
      const session = await request('/auth/session')
      this.acceptIdentity(session)
    } catch (error) {
      this.sessionExpired()
    } finally {
      this.loading = false
    }
  },
  beforeUnmount() {
    window.removeEventListener('aic4j:unauthorized', this.unauthorizedHandler)
    window.removeEventListener('storage', this.storageHandler)
  },
  methods: {
    /** 直接输入地址和页面内跳转都需要当前主体拥有目标菜单。 */
    syncLocation() {
      const target = pageFromPath(this.$route.path)
      if (!canOpen(this.identity, target)) return
      this.page = target
      // 已打开文档时原地定位，保留表单状态。
      if (target === 'docs') this.$refs.docsPanel?.showSection(this.$route.hash)
    },
    openDocs() {
      if (!this.docsAllowed) return
      if (this.$route.fullPath === '/docs') this.syncLocation()
      else this.$router.replace('/docs')
    },
    selectPage(id) {
      if (!canOpen(this.identity, id)) return
      const directPage = pageFromPath(this.$route.path)
      if (directPage && directPage !== id) this.$router.replace('/')
      this.page = id
    },
    canWrite(group) {
      return this.identity.permissions.includes('tenant.' + group + '.write')
    },
    /** 服务端确认会话后才挂载目标页面，避免鉴权完成前加载业务组件。 */
    acceptIdentity(value) {
      saveIdentity(value)
      this.identity = value
      this.error = ''
      this.page = landingPage(value, pageFromPath(this.$route.path) || this.page)
    },
    loggedIn(value) {
      this.acceptIdentity(value)
      notifyIdentityChange()
    },
    sessionExpired() {
      this.identity = null
      this.changePassword = false
      this.error = ''
      clearIdentity()
    },
    storageChanged(event) {
      if (event.key === 'aic4j:identity-change') window.location.reload()
    },
    async logout() {
      try {
        await request('/auth/logout', { method: 'POST' })
        this.sessionExpired()
        notifyIdentityChange()
      } catch (error) {
        this.error = error.message
      }
    },
    passwordChanged() {
      this.sessionExpired()
      notifyIdentityChange()
    }
  }
}
</script>

<template>
  <a-config-provider :locale="locale">
    <div v-if="loading" class="auth-loading">正在恢复登录状态…</div>
    <LoginPanel v-else-if="!identity" @login="loggedIn" />
    <PasswordPanel
      v-else-if="identity.mustChangePassword || changePassword"
      :required="identity.mustChangePassword"
      @changed="passwordChanged"
      @cancel="changePassword = false"
    />
    <div v-else class="shell">
      <aside class="sidebar">
        <div class="brand">
          <div class="brand-icon">AI</div>
          <div><strong>AI 中台</strong><small>能力管理平台</small></div>
        </div>
        <div class="side-label">工作空间</div>
        <button
          v-for="item in visiblePages"
          :key="item.id"
          class="side-link"
          :class="{ active: page === item.id }"
          @click="selectPage(item.id)"
        >
          <span class="side-icon">{{ item.icon }}</span>
          <span>{{ item.name }}</span>
        </button>
        <div class="side-note">
          <span>●</span> 独立 AI 服务<br>
          <small>NLU · DST · DPL · NLG</small>
        </div>
      </aside>
      <div class="content">
        <header class="topbar">
          <span>AI 工作空间 <span class="crumb">/</span> <strong>{{ currentTitle }}</strong></span>
          <div class="top-right identity-bar">
            <button v-if="docsAllowed" class="docs-link" @click="openDocs">使用文档</button>
            <span>{{ identity.workspaceName }}</span>
            <span>{{ identity.username }}</span>
            <button class="docs-link" @click="changePassword = true">改密</button>
            <button class="docs-link" @click="logout">退出</button>
          </div>
        </header>
        <main class="main">
          <div v-if="error" class="error">{{ error }}</div>
          <GraphConsole v-if="page === 'graph'" :identity="identity" :key="identity.workspaceTenantId + ':' + identity.userId" />
          <ModelConfigPanel v-else-if="page === 'models'" />
          <ToolServerPanel v-else-if="page === 'tools'" @agents="selectPage('agents')" />
          <SkillPanel v-else-if="page === 'skills'" :identity="identity" />
          <KnowledgeBaseView v-else-if="page === 'knowledge'" />
          <MemoryLibraryView v-else-if="page === 'memory-libraries'" />
          <DocsPanel v-else-if="page === 'docs'" ref="docsPanel" :identity="identity" />
          <TenantPanel v-else-if="page === 'tenants'" :identity="identity" />
          <MemberPanel v-else-if="page === 'members'" :identity="identity" />
          <RolePanel v-else-if="page === 'roles'" :identity="identity" />
          <PermissionPanel v-else-if="page === 'permissions'" :identity="identity" />
          <MemoryMigrationPanel v-else-if="page === 'migration'" />
          <p v-else-if="page === 'none'">当前账号尚未分配可用菜单，请联系管理员。</p>
          <ResourcePanel v-else :key="page" :type="page" :read-only="!canWrite(page)" />
        </main>
      </div>
    </div>
  </a-config-provider>
</template>

<style scoped>
.auth-loading {
  display: grid;
  min-height: 100vh;
  place-items: center;
  color: #71839a;
}

.identity-bar {
  display: flex;
  gap: 13px;
  align-items: center;
}

.identity-bar .docs-link {
  padding: 0;
}
</style>
