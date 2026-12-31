import { defineAsyncComponent, h } from 'vue'

/**
 * 登录和改密是首屏。其余页面只注册加载方法，待菜单通过身份校验且实际显示时才下载。
 * 知识库、记忆库和挂载弹窗共用组件集，控制台的纯文本页面无需预取表格与表单。
 */
export function installPages(app) {
  /** 一组组件只初始化一次。首个下载失败时释放缓存，重新进入可以再次加载。 */
  function controlGroup(load) {
    let pending
    return function install() {
      if (!pending) {
        pending = load().then(function (module) {
          module.install(app)
        }).catch(function (error) {
          pending = null
          throw error
        })
      }
      return pending
    }
  }

  const forms = controlGroup(function () { return import('./libraryControls') })
  const tables = controlGroup(function () { return import('./libraryTables') })
  function libraries() { return Promise.all([forms(), tables()]) }

  /** 组件和依赖同时下载，依赖安装完成后才允许渲染，避免首次进入时出现未知标签。 */
  function page(name, load, controls) {
    app.component(name, defineAsyncComponent({
      async loader() {
        const [view] = await Promise.all([load(), controls ? controls() : null])
        return view.default
      },
      loadingComponent: { render() { return h('p', { class: 'hint', role: 'status' }, '正在加载页面…') } },
      errorComponent: { render() { return h('p', { class: 'error', role: 'alert' }, '页面加载失败，请检查网络后刷新。') } }
    }))
  }

  page('ResourcePanel', function () { return import('./components/ResourcePanel.vue') })
  page('GraphConsole', function () { return import('./components/GraphConsole.vue') })
  page('ModelConfigPanel', function () { return import('./components/ModelConfigPanel.vue') })
  page('KnowledgeBaseView', function () { return import('./views/content/KnowledgeBaseView.vue') }, libraries)
  page('MemoryLibraryView', function () { return import('./views/development/MemoryLibraryView.vue') }, libraries)
  page('DocsPanel', function () { return import('./components/DocsPanel.vue') })
  page('TenantPanel', function () { return import('./components/TenantPanel.vue') })
  page('MemberPanel', function () { return import('./components/MemberPanel.vue') })
  page('MemoryMigrationPanel', function () { return import('./components/MemoryMigrationPanel.vue') })
  page('RolePanel', function () { return import('./components/RolePanel.vue') })
  page('PermissionPanel', function () { return import('./components/PermissionPanel.vue') })
  page('SkillPanel', function () { return import('./components/SkillPanel.vue') })
  page('ToolServerPanel', function () { return import('./components/ToolServerPanel.vue') })
  page('AgentMemoryMounts', function () { return import('./views/config/AgentMemoryMounts.vue') }, forms)
}
