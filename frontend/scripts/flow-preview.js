import { createApp, h, KeepAlive } from 'vue'
import '../src/assets/select.css'
import PathComparison, { pathCounts } from '../src/components/graph/PathComparison.vue'
import IntegrationGuide from '../src/components/IntegrationGuide.vue'
import ArchitectureDiagram from '../src/components/graph/ArchitectureDiagram.vue'

/** 在线总图位于平台架构首页。离线共用该组件，把它放在已有的架构页签中。 */
const OfflineGuide = {
  render() {
    return h(IntegrationGuide, { showComparison: false }, { default() { return h(ArchitectureDiagram) } })
  }
}

/**
 * 离线审阅只引入文档组件，不挂载工作区，不读取管理员的登录和凭据配置。
 * 使用同一组件的不同缓存键，切换新旧对照时分别保留用户选择的场景。
 */
const views = [
  { label: '接入优化', count: pathCounts.integrations, component: PathComparison, props: { compareIntegrations: true } },
  { label: '对话流程', count: pathCounts.original, component: PathComparison, props: {} },
  { label: '架构与验收', component: OfflineGuide, props: {} }
]
const shell = createApp({
  data() { return { selected: 0 } },
  render() {
    const owner = this
    const active = views[this.selected]
    return [
      h('header', { class: 'site' }, [
        h('div', { class: 'frame bar' }, [
          h('strong', { class: 'brand' }, [h('span', { class: 'mark', 'aria-hidden': 'true' }, 'AI'), 'AI 中台']),
          h('span', { class: 'badge' }, '离线使用文档')
        ])
      ]),
      h('main', { class: 'frame' }, [
        h('nav', { 'aria-label': '文档章节' }, views.map(function (item, index) {
          return h('button', {
            type: 'button',
            'aria-pressed': owner.selected === index ? 'true' : 'false',
            onClick() {
              owner.selected = index
              window.scrollTo(0, 0)
            }
          }, [item.label, item.count ? h('small', String(item.count)) : null])
        })),
        h(KeepAlive, null, { default() { return h(active.component, { key: active.label, ...active.props }) } })
      ])
    ]
  }
})
shell.mount('#app')
