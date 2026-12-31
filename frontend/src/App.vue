<script>
import LoginPanel from './components/LoginPanel.vue'
import WorkspaceNav from './shell/WorkspaceNav.vue'
import WorkspaceHeader from './shell/WorkspaceHeader.vue'
import PasswordPanel from './components/PasswordPanel.vue'
import { request } from './api'
import { canOpen, landingPage, pageFromPath, pageTitle, sidebar } from './shell/navigation'
import { clearIdentity, notifyIdentityChange, saveIdentity } from './shell/session'
import zhCN from 'ant-design-vue/es/locale/zh_CN'

/** 管理登录、改密和页面切换。页面入口共用同一份权限清单。 */
export default {
  components: { LoginPanel, PasswordPanel, WorkspaceNav, WorkspaceHeader },
  data() {
    return {
      page: null,
      locale: zhCN,
      // 组件库与原生表单共享字号、间距和交互主色，接口与权限不受主题影响。
      theme: {
        token: {
          colorPrimary: '#235de4', colorText: '#243852', colorTextSecondary: '#586c85',
          colorBorder: '#dce5f1', colorBorderSecondary: '#e8edf5', borderRadius: 8,
          colorBgLayout: '#f4f7fb', controlHeight: 36, fontFamily: 'Inter, "Microsoft YaHei", sans-serif'
        },
        components: {
          Table: { headerBg: '#f5f8fd', headerColor: '#405676', rowHoverBg: '#f7faff' },
          Card: { borderRadiusLG: 12 },
          Button: { primaryShadow: '0 2px 4px #235de41c' }
        }
      },
      identity: null,
      loading: true,
      changePassword: false,
      error: ''
    }
  },
  computed: {
    visiblePages() { return sidebar(this.identity) },
    currentTitle() { return pageTitle(this.page) },
    docsAllowed() { return canOpen(this.identity, 'docs') },
    graphAllowed() { return canOpen(this.identity, 'graph') }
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
      // 仅有图菜单的原有账号从同一顶栏进入受限调试台。
      const path = this.docsAllowed ? '/docs' : '/docs/debug'
      if (this.$route.fullPath === path) this.syncLocation()
      else this.$router.replace(path)
    },
    selectPage(id) {
      if (!canOpen(this.identity, id)) return
      const directPage = pageFromPath(this.$route.path)
      if (directPage && directPage !== id) this.$router.replace('/')
      this.page = id
      window.scrollTo(0, 0)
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
  <a-config-provider :locale="locale" :theme="theme">
    <div v-if="loading" class="auth-loading">正在恢复登录状态…</div>
    <LoginPanel v-else-if="!identity" @login="loggedIn" />
    <PasswordPanel
      v-else-if="identity.mustChangePassword || changePassword"
      :required="identity.mustChangePassword"
      @changed="passwordChanged"
      @cancel="changePassword = false"
    />
    <div v-else class="shell">
      <WorkspaceNav v-if="visiblePages.length" ref="navigation" :pages="visiblePages" :current="page" @select="selectPage" />
      <div class="content">
        <WorkspaceHeader :identity="identity" :title="currentTitle" :has-menu="visiblePages.length > 0"
          :show-docs="docsAllowed || graphAllowed" :docs-active="page === 'docs' || page === 'graph'"
          @menu="$refs.navigation?.open()" @docs="openDocs" @password="changePassword = true" @logout="logout" />
        <main class="main">
          <div v-if="error" class="error">{{ error }}</div>
          <ModelConfigPanel v-if="page === 'models'" />
          <ToolServerPanel v-else-if="page === 'tools'" @agents="selectPage('agents')" />
          <SkillPanel v-else-if="page === 'skills'" :identity="identity" />
          <KnowledgeBaseView v-else-if="page === 'knowledge'" />
          <MemoryLibraryView v-else-if="page === 'memory-libraries'" />
          <DocsPanel v-else-if="page === 'docs' || page === 'graph'" ref="docsPanel"
            :key="identity.workspaceTenantId + ':' + identity.userId" :identity="identity" :console-active="page === 'graph'" />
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
</style>
