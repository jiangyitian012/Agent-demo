<script>
import templates from '../data/tool-templates.json'
import { presets } from './toolPresets'

/**
 * 本地只读模板，用来帮助租户整理操作与参数。展示时不向第三方发送请求。
 * 选择 MCP 时必须读取实际清单。只有管理员主动使用 HTTP 模板时才生成可编辑的示例定义。
 */
export default {
  props: { editable: Boolean },
  emits: ['close', 'configure'],
  data() {
    return { templates, keyword: '', group: '', selectedCode: '', groups: Array.from(new Set(templates.map(function (item) { return item.group }))) }
  },
  computed: {
    filtered() {
      const query = this.keyword.trim().toLowerCase()
      const group = this.group
      return this.templates.filter(function (row) {
        if (group && group !== row.group) return false
        return [row.title, row.provider, row.code, row.description, Object.keys(row.fields).join(' ')].join(' ').toLowerCase().includes(query)
      })
    },
    active() {
      const name = this.selectedCode
      return this.filtered.find(function (row) { return row.code === name }) || this.filtered[0]
    },
    preset() {
      const provider = this.active?.provider
      return presets.find(function (row) { return row.provider === provider && row.protocol.startsWith('MCP_') })
    }
  },
  mounted() { this.$refs.search.focus() },
  methods: {
    /** 预设只作为连接向导，名称和参数都必须以实际 MCP 服务返回的内容为准。 */
    mcp() {
      this.$emit('configure', this.preset || {
        name: this.active.provider + ' · MCP 服务', description: '填写已授权的服务地址，连接后根据真实工具清单进行审核。',
        protocol: 'MCP_HTTP', authType: 'BEARER', endpointUrl: ''
      })
    },
    /** 只允许明确列出的示例字段，不默认放行任意参数，不为用户猜测调用地址。 */
    http() {
      const item = this.active
      const properties = {}
      for (const [key, description] of Object.entries(item.fields)) {
        properties[key] = { type: 'string', description, minLength: 1, maxLength: 2048 }
      }
      this.$emit('configure', {
        name: item.title, description: item.description, action: item.code,
        protocol: 'HTTP_JSON', authType: 'BEARER', endpointUrl: '',
        schema: { type: 'object', properties, required: item.required, additionalProperties: false }
      })
    }
  }
}
</script>

<template>
  <!-- 下拉选项取得焦点时，Esc 只收起选项，保留弹窗内未保存的内容。 -->
  <div class="overlay" @click.self="$emit('close')"
       @keydown.esc="!$event.target.closest('option') && $emit('close')">
    <section class="modal library" role="dialog" aria-modal="true" aria-labelledby="library-heading">
      <div class="modal-head">
        <div><h2 id="library-heading">工具模板</h2><p>共 {{ templates.length }} 项操作示例。选择服务后仍需完成授权、审核与挂载。</p></div>
        <button type="button" class="close" aria-label="关闭模板" @click="$emit('close')">×</button>
      </div>
      <div class="search-row">
        <input ref="search" v-model="keyword" type="search" aria-label="搜索工具模板" placeholder="搜索服务商、功能或参数，例如 腾讯地图、GitHub、city">
        <select v-model="group" aria-label="选择模板场景">
          <option value="">全部场景</option>
          <option v-for="item in groups" :key="item" :value="item">{{ item }}</option>
        </select>
        <span>{{ filtered.length }} 项</span>
      </div>
      <div v-if="active" class="template-body">
        <div class="catalog" aria-label="匹配的工具模板">
          <button v-for="item in filtered" :key="item.code" type="button" :aria-pressed="active.code === item.code" @click="selectedCode = item.code">
            <strong>{{ item.title }}</strong><small>{{ item.provider }} · {{ item.group }}</small>
          </button>
        </div>
        <div class="preview">
          <span class="badge">{{ active.group }}</span>
          <h3>{{ active.title }}</h3>
          <code>{{ active.code }}</code>
          <p>{{ active.description }}</p>
          <h4>输入参数示例</h4>
          <div v-for="(label, field) in active.fields" :key="field" class="field">
            <code>{{ field }}</code><span :class="{ needed: active.required.includes(field) }">{{ active.required.includes(field) ? '必填' : '可选' }}</span><span>{{ label }}</span>
          </div>
          <div class="guide">
            <b>{{ preset?.endpointUrl ? '已提供 MCP 地址，需配置凭据' : '需要自行填写已授权的服务地址' }}</b>
            <p>接入 MCP 时只使用远端发现的真实工具。HTTP 模板需要提供接收这些参数的 POST 接口，请先核对类型、必填项和权限。模板不会自动创建、授权或执行操作。</p>
          </div>
          <div v-if="editable" class="template-actions">
            <button class="subtle" type="button" @click="http">使用 HTTP 模板</button>
            <button class="primary" type="button" @click="mcp">配置 MCP 服务</button>
          </div>
        </div>
      </div>
      <div v-else class="no-results">没有匹配的操作，请更换关键词或场景。</div>
    </section>
  </div>
</template>

<style scoped>
.library { width: min(900px,100%); color: #193154; overflow-wrap: anywhere; }
.library p { line-height: 1.65; color: #637693; font-size: 13px; margin: 5px 0 0; }
.search-row { display: grid; grid-template-columns: minmax(0, 1fr) 145px auto; gap: 10px; align-items: center; margin: 17px 0; font-size: 13px; color: #607390; }
.template-body { display: grid; grid-template-columns: minmax(220px, 31%) minmax(0,1fr); border: 1px solid #dfe8f7; border-radius: 9px; }
.catalog { padding: 8px; background: #f6f9ff; max-height: min(58vh, 570px); overflow-y: auto; border-radius: 9px 0 0 9px; }
.catalog button { text-align: left; width: 100%; font-size: 13px; color: #284264; padding: 12px; border-radius: 6px; border: 1px solid transparent; background: none; }
.catalog button:hover { background: #fff; }
.catalog button[aria-pressed=true] { color: #1e4fd4; border-color: #c8dafe; background: #eaf1ff; }
.catalog small { color: #647d9f; display: block; margin-top: 5px; }
.preview { padding: 22px; max-height: min(58vh, 570px); overflow: auto; }
.badge { background: #ecf3ff; padding: 4px 8px; border-radius: 4px; color: #2155b6; font-size: 12px; }
.preview h3 { margin: 15px 0 6px; font-size: 18px; }
.preview h4 { margin: 24px 0 10px; font-size: 14px; }
code { color: #245997; font-size: 12px; }
.field { display: grid; grid-template-columns: minmax(80px, 28%) 36px 1fr; gap: 10px; border-top: 1px solid #edf1f7; padding: 11px 0; font-size: 12px; color: #576e8b; line-height: 1.6; }
.needed { color: #bb5622; }
.guide { padding: 13px; border-radius: 7px; background: #f4f8ff; color: #244f97; font-size: 13px; margin: 16px 0; }
.template-actions { display: flex; gap: 10px; justify-content: flex-end; flex-wrap: wrap; }
.no-results { padding: 38px 0; text-align: center; color: #647d9f; }
@media (max-width: 650px) {
  .search-row { grid-template-columns: 1fr auto; }
  .search-row input { grid-column: 1 / -1; }
  .template-body { grid-template-columns: minmax(0, 1fr); }
  .catalog { max-height: 150px; }
  .preview { max-height: none; padding: 15px; }
}
</style>
