<script>
import PageIntro from '../shell/PageIntro.vue'
import {
  ApiOutlined, AppstoreOutlined, CheckCircleOutlined, DeploymentUnitOutlined,
  ReloadOutlined, RobotOutlined, SearchOutlined, ToolOutlined
} from '@ant-design/icons-vue'
import { defineAsyncComponent } from 'vue'
import { request, jsonRequest } from '../api'
import { hasPermission } from '../permissions'
import { toolProtocols } from './toolPresets'
import ToolServerForm from './ToolServerForm.vue'

/** 租户工具目录。每次发现、启停和挂载都以服务端返回的修订号为准。 */
export default {
  components: { PageIntro,
    ApiOutlined, AppstoreOutlined, CheckCircleOutlined, DeploymentUnitOutlined,
    ReloadOutlined, RobotOutlined, SearchOutlined, ToolOutlined, ToolServerForm,
    // 浏览模板时才加载示例数据，减少普通工作台的初始资源。
    ToolTemplateLibrary: defineAsyncComponent(function () { return import('./ToolTemplateLibrary.vue') })
  },
  emits: ['agents'],
  data() {
    return { rows: [], protocols: toolProtocols, selectedId: null, editor: false, library: false, suggestion: null, source: null, busy: false,
      loading: true, filter: '', keyword: '', names: [], notice: '', error: '', expanded: '' }
  },
  computed: {
    editable() { return hasPermission('tenant.tools.write') },
    agentsAllowed() { return hasPermission('menu.tenant.agents') && hasPermission('tenant.tools.bind') },
    available() {
      const term = this.filter.trim().toLowerCase()
      return this.rows.filter(function (row) {
        return !term || [row.name, row.description, row.protocol, row.endpointUrl].join(' ').toLowerCase().includes(term)
      })
    },
    current() { return this.available.find(function (row) { return row.id === this.selectedId }, this) },
    results() {
      const term = this.keyword.trim().toLowerCase()
      return (this.current?.tools || []).filter(function (tool) { return [tool.name, tool.description].join(' ').toLowerCase().includes(term) })
    },
    dirty() {
      return this.current && this.current.tools.some(function (tool) { return this.names.includes(tool.name) !== tool.enabled }, this)
    },
    mcp() { return this.current?.protocol.startsWith('MCP_') },
    summary() {
      let tools = 0
      let active = 0
      let bound = 0
      for (const row of this.rows) {
        bound += row.bindingCount
        tools += row.tools.length
        if (row.ready) active += this.count(row)
      }
      return { tools, active, bound }
    }
  },
  async mounted() { await this.refresh() },
  methods: {
    count(row) { return row.tools.filter(function (item) { return item.enabled }).length },
    label(row) {
      if (!row.enabled) return '已停用'
      if (!row.credentialReady) return '待补凭据'
      return { UNTESTED: '待发现', FAILED: '发现失败', PASSED: '发现成功', MANUAL: row.protocol === 'LOCAL' ? '内置' : '人工登记' }[row.verifyStatus]
    },
    choose(row) {
      if (this.dirty && !window.confirm('工具开关尚未保存，放弃本次修改？')) return
      this.reset(row)
    },
    reset(row) {
      this.selectedId = row?.id || null
      this.names = (row?.tools || []).filter(function (item) { return item.enabled }).map(function (item) { return item.name })
      this.expanded = ''
      this.keyword = ''
      this.error = ''
      this.notice = ''
    },
    async refresh() {
      this.loading = true
      try {
        this.rows = await request('/tool-servers')
        this.reset(this.current || this.available[0])
      } catch (error) { this.error = error.message }
      finally { this.loading = false }
    },
    configure(suggestion) {
      this.library = false
      this.open(null, suggestion)
    },
    open(row, suggestion = null) {
      this.suggestion = suggestion
      this.source = row
      this.editor = true
      this.error = ''
      this.notice = ''
    },
    saved(row) {
      this.editor = false
      this.filter = ''
      this.replace(row)
      this.notice = !row.enabled ? '服务已停用。' : !row.credentialReady ? '服务已保存，补充凭据后可继续。'
        : row.verifyStatus === 'UNTESTED' ? '配置已保存，请点击“连接并发现”读取工具。' : '已保存配置，请审核下方工具。'
    },
    replace(row) {
      const at = this.rows.findIndex(function (item) { return item.id === row.id })
      if (at < 0) this.rows.unshift(row)
      else this.rows.splice(at, 1, row)
      this.reset(row)
    },
    async change(action) {
      if (this.busy || !this.current) return
      const row = this.current
      const probing = action === 'probe'
      this.busy = true
      this.notice = ''
      this.error = ''
      try {
        const body = { revision: row.revision }
        if (!probing) body.names = this.names
        const next = await request('/tool-servers/' + row.id + '/' + action, jsonRequest(probing ? 'POST' : 'PUT', body))
        this.replace(next)
        if (next.verifyStatus === 'FAILED') this.error = next.message
        else this.notice = probing ? next.message : '已启用 ' + this.count(next) + ' 个工具。可在智能体开发中挂载。'
      } catch (error) { this.error = error.message }
      finally { this.busy = false }
    },
    async remove() {
      const row = this.current
      if (!row || !window.confirm('确认删除工具服务“' + row.name + '”？')) return
      this.busy = true
      try {
        await request('/tool-servers/' + row.id + '?revision=' + row.revision, { method: 'DELETE' })
        await this.refresh()
        this.notice = '服务已删除。'
      } catch (error) { this.error = error.message }
      finally { this.busy = false }
    }
  }
}
</script>

<template>
  <div class="page-heading"><PageIntro page="tools" title="MCP 与工具">先连接服务并审核工具，再到智能体开发中挂载。第三方凭据需要单独授权。</PageIntro>
    <div class="ops">
      <button class="subtle" :disabled="busy || dirty" @click="library = true"><AppstoreOutlined aria-hidden="true" /> 工具模板</button>
      <button v-if="editable" class="primary" :disabled="busy || dirty" @click="open(null)">＋ 添加服务</button>
    </div>
  </div>
  <div v-if="error" role="alert" class="error">{{ error }}</div><div v-if="notice" role="status" class="success">{{ notice }}</div>
  <!-- 数字只采用当前工作区返回的服务与工具统计。 -->
  <dl class="card tool-summary">
    <div><dt><ApiOutlined aria-hidden="true" />工具服务</dt><dd>{{ rows.length }}</dd></div>
    <div><dt><ToolOutlined aria-hidden="true" />工具总数</dt><dd>{{ summary.tools }}</dd></div>
    <div><dt><CheckCircleOutlined aria-hidden="true" />当前可用</dt><dd>{{ summary.active }}</dd></div>
    <div><dt><RobotOutlined aria-hidden="true" />智能体挂载</dt><dd>{{ summary.bound }}</dd></div>
  </dl>
  <div class="tool-layout">
    <section class="card services"><div class="card-head"><h2>服务列表</h2><button class="subtle" :disabled="busy || loading || dirty" @click="refresh"><ReloadOutlined aria-hidden="true" :spin="loading" /> 刷新</button></div>
      <label class="service-search">
        <SearchOutlined aria-hidden="true" />
        <input v-model="filter" type="search" :disabled="dirty || busy" placeholder="搜索服务或协议" aria-label="筛选工具服务" @input="reset(available[0])">
      </label>
      <p v-if="loading" class="empty">正在加载服务…</p>
      <p v-else-if="!available.length" class="empty">{{ filter ? '没有匹配的服务' : '暂无工具服务' }}</p>
      <button v-for="row in available" :key="row.id" class="service" :class="{ selected: row.id === selectedId }"
        :aria-pressed="row.id === selectedId" :disabled="busy" @click="choose(row)">
        <strong>{{ row.name }}</strong><small>{{ protocols[row.protocol] }}</small>
        <span class="service-line"><span><i :class="{ good: row.ready, failed: row.verifyStatus === 'FAILED' }"></i>{{ label(row) }}</span><span>已选 {{ count(row) }} / {{ row.tools.length }}</span></span>
      </button>
    </section>
    <section v-if="current" class="card directory">
      <div class="card-head"><div><h2>{{ current.name }}</h2><p>{{ current.description || protocols[current.protocol] }}</p></div>
        <div v-if="editable" class="ops">
          <button v-if="mcp" class="primary" :disabled="busy || dirty || !current.enabled || !current.credentialReady" @click="change('probe')">{{ busy ? '处理中…' : current.verifiedAt ? '重新发现' : '连接并发现' }}</button>
          <button class="subtle" :disabled="busy || dirty" @click="open(current)">编辑</button>
          <button class="subtle danger-text" :disabled="busy || dirty || current.bindingCount > 0" :title="current.bindingCount ? '请先移除智能体挂载' : ''" @click="remove">删除</button>
        </div>
      </div>
      <dl class="overview">
        <dt>连接状态</dt><dd><i :class="{ good: current.ready, failed: current.verifyStatus === 'FAILED' }"></i>{{ label(current) }} <span v-if="current.verifiedAt">· {{ current.verifiedAt.replace('T',' ').slice(0,19) }}</span></dd>
        <dt>服务地址</dt><dd>{{ current.endpointUrl || '本地执行' }}</dd>
        <dt>认证方式</dt><dd>{{ current.authType === 'NONE' ? '无认证' : current.authType === 'BEARER' ? 'Bearer Token' : current.authHeader }}{{ current.authConfigured ? ' · 已加密' : '' }}</dd>
        <dt>当前版本</dt><dd>第 {{ current.revision }} 版 · {{ current.bindingCount }} 项智能体挂载</dd>
      </dl>
      <div class="card-head list-head"><div><h2>工具目录</h2><p>已选择 {{ names.length }} / {{ current.tools.length }} 个。{{ mcp ? '发现时仅获取定义，新工具默认关闭。' : '工具定义已登记，实际调用前需要用户确认。' }}</p></div>
        <input v-if="current.tools.length" v-model="keyword" type="search" placeholder="查找工具或描述" aria-label="筛选远端工具">
      </div>
      <p v-if="!current.ready" class="hint instruction">
        {{ !current.enabled ? '服务已停用，已有挂载暂停使用。' : !current.credentialReady ? '请先编辑并补充访问凭据。' : '连接并发现成功后，才可以审核、启用和挂载工具。' }}
      </p>
      <div class="tool-rows">
        <article v-for="tool in results" :key="tool.name" class="tool-item" :class="{ chosen: names.includes(tool.name) }">
          <div class="tool-row"><label><input v-model="names" type="checkbox" :value="tool.name" :disabled="busy || !editable || !current.ready">
            <span><b>{{ tool.name }}</b><small>{{ tool.description }}</small></span></label>
            <button class="text-link" :aria-expanded="expanded === tool.name" @click="expanded = expanded === tool.name ? '' : tool.name">{{ expanded === tool.name ? '收起' : '参数定义' }}</button>
          </div>
          <pre v-if="expanded === tool.name">{{ JSON.stringify(tool.inputSchema, null, 2) }}</pre>
        </article>
        <p v-if="!results.length && current.ready" class="empty">{{ keyword ? '未找到该工具' : '该服务没有返回可选工具' }}</p>
      </div>
      <div class="footer">
        <button v-if="agentsAllowed && count(current) && current.ready" class="text-link" :disabled="busy || dirty" @click="$emit('agents')">前往智能体开发 →</button>
        <div v-if="editable && current.ready" class="ops">
          <button class="subtle" :disabled="busy || !dirty" @click="reset(current)">撤销修改</button>
          <button class="primary" :disabled="busy || !dirty" @click="change('selection')">保存工具选择</button>
        </div>
      </div>
    </section>
    <section v-else class="card intro">
      <div class="intro-symbol"><DeploymentUnitOutlined aria-hidden="true" /></div>
      <h2>{{ filter ? '未找到匹配的服务' : editable ? '接入第一个工具服务' : '暂无工具服务' }}</h2>
      <p v-if="filter">请尝试其他服务名称或协议。</p>
      <template v-else>
      <p>可使用百炼联网搜索、GitHub、技术文档等预设，也可以接入已有的 MCP 服务或 HTTP 接口。</p>
      <p>没有外部密钥时，可选择「当前时间」来验证审核、挂载和执行确认。</p>
      </template>
      <button v-if="editable && !filter" class="subtle" @click="open(null)">选择服务预设</button>
    </section>
  </div>
  <ToolTemplateLibrary v-if="library" :editable="editable" @close="library = false" @configure="configure" />
  <ToolServerForm v-if="editor" :source="source" :suggestion="suggestion" @close="editor = false" @saved="saved" />
</template>

<style scoped>
.tool-summary { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); margin: 0 0 20px; padding: 19px 0; }
.tool-summary > div { display: flex; align-items: center; gap: 14px; padding: 0 clamp(16px, 2vw, 32px); }
.tool-summary > div + div { border-left: 1px solid #e4ebf5; }
.tool-summary dt { display: flex; align-items: center; gap: 10px; font-size: 13px; font-weight: 500; color: #526786; }
.tool-summary .anticon, .intro-symbol { display: grid; place-items: center; color: #2563eb; background: #eef5ff; }
.tool-summary .anticon { width: 36px; height: 36px; border-radius: 10px; font-size: 19px; }
.tool-summary > div:nth-child(3) .anticon { color: #08805e; background: #e9f9f4; }
.tool-summary dd { margin: 0; font-size: 22px; font-weight: 600; line-height: 1.4; font-variant-numeric: tabular-nums; color: #183355; }

.tool-layout { display: grid; grid-template-columns: minmax(246px,26%) minmax(0,1fr); gap: 20px; align-items: start; }
.tool-layout .card { margin: 0; min-width: 0; padding: 22px; }
.tool-layout h2 { overflow-wrap: anywhere; }
.services .card-head, .directory .card-head { margin: 0 0 16px; padding: 0; flex-wrap: wrap; gap: 12px; }
.service-search { position: relative; display: block; margin-bottom: 12px; }
.service-search .anticon { position: absolute; top: 50%; transform: translateY(-50%); left: 12px; font-size: 16px; color: #8090a8; }
.service-search input { padding-left: 36px; }
.service {
  text-align: left; width: 100%; color: #233e61; border: 1px solid transparent; border-radius: 9px;
  background: transparent; padding: 14px; margin-top: 5px; overflow-wrap: anywhere;
}
.service:hover { background: #f6f9ff; }
.service.selected { background: #f1f6ff; border-color: #c3d9ff; color: #215ac7; }
.service strong { font-size: 14px; }
.service small, .tool-row small { display: block; color: #657b98; line-height: 1.65; margin-top: 5px; font-size: 13px; }
.service-line { display: flex; flex-wrap: wrap; justify-content: space-between; gap: 5px; color: #516687; font-size: 12px; margin-top: 10px; }
.service-line i, .overview i { display: inline-block; background: #a2acc2; width: 7px; height: 7px; border-radius: 50%; margin-right: 6px; }
i.good { background: #16a877; }
i.failed { background: #df594b; }
.overview {
  display: grid; grid-template-columns: auto minmax(0,1fr); gap: 10px 18px; font-size: 13px;
  color: #637994; line-height: 1.65; background: #f6f9fd; padding: 16px 18px; border-radius: 10px; margin: 10px 0 26px;
}
.overview dd { margin: 0; color: #213d66; overflow-wrap: anywhere; }
.overview dd span { color: #637994; }
.ops, .footer, .tool-row, .tool-row label { display: flex; gap: 9px; align-items: center; }
.ops, .footer { flex-wrap: wrap; }
.footer { justify-content: space-between; }
.footer:not(:empty) { margin-top: 18px; }
.footer .ops { margin-left: auto; }
.list-head input { max-width: 214px; }
.instruction { background: #fff7e8; padding: 12px; border-radius: 8px; color: #845514; }
.tool-rows { max-height: 54vh; overflow: auto; scrollbar-width: thin; }
.tool-item { border: 1px solid #e4ebf5; border-radius: 9px; padding: 14px; }
.tool-item + .tool-item { margin-top: 10px; }
.tool-item.chosen { border-color: #c1d8ff; background: #f7faff; }
.tool-row { justify-content: space-between; }
.tool-row label { flex: 1; align-items: flex-start; gap: 12px; min-width: 0; overflow-wrap: anywhere; color: #173966; font-size: 14px; }
.tool-row input { width: 16px; height: 16px; flex: none; margin-top: 2px; accent-color: #2563eb; }
.tool-row label:has(input:enabled) { cursor: pointer; }
.text-link { color: #1d4ed8; background: none; border: 0; padding: 5px 0; font-size: 13px; flex: none; }
.text-link:hover:enabled { color: #2563eb; text-decoration: underline; text-underline-offset: 4px; }
.tool-item pre { padding: 12px; border-radius: 8px; margin: 12px 0 0 24px; max-height: 290px; overflow: auto; background: #eff4fc; font-size: 12px; white-space: pre-wrap; overflow-wrap: anywhere; }
.tool-layout .intro { text-align: center; padding: 56px 26px; }
.intro p { max-width: 480px; margin: 12px auto; line-height: 1.8; color: #637a98; font-size: 13px; }
.intro-symbol { width: 56px; height: 56px; margin: 0 auto 18px; border-radius: 15px; font-size: 28px; }
.intro button { margin-top: 10px; }
@media (max-width: 1140px) {
  .tool-summary { grid-template-columns: repeat(2,minmax(0,1fr)); gap: 16px 0; }
  .tool-summary > div:nth-child(3) { border: 0; }
}
@media (max-width: 960px) {
  .tool-layout { grid-template-columns: minmax(0,1fr); }
  .tool-layout .card { padding: 16px; }
  .services { max-height: 330px; overflow: auto; }
}
@media (max-width: 540px) {
  .tool-summary > div { padding: 0 12px; gap: 8px; }
  .tool-summary dt { gap: 6px; font-size: 12px; }
  .tool-summary .anticon { width: auto; height: auto; background: none; font-size: 16px; }
  .tool-summary dd { font-size: 18px; }
  .list-head input { max-width: none; }
  .tool-row { flex-wrap: wrap; }
  .tool-item pre { margin-left: 0; }
}
</style>
