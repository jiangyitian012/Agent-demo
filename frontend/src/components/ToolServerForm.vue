<script>
import { request, jsonRequest } from '../api'
import { presets, toolProtocols } from './toolPresets'

/** 连接资料与目录审核分开。预设没有凭据，不会因打开表单或保存而发送外部请求。 */
export default {
  props: { source: Object, suggestion: Object },
  emits: ['saved', 'close'],
  data() {
    // 从操作库进入时使用分离的示例对象。切换预设会清空尚未保存的凭据。
    const existing = presets.findIndex(function (row) {
      return row.name === this.suggestion?.name && row.protocol === this.suggestion?.protocol
    }, this)
    const choices = this.suggestion && existing < 0 ? presets.concat([this.suggestion]) : presets
    const index = existing >= 0 ? existing : this.suggestion ? choices.length - 1 : 0
    return { presets: choices, protocols: toolProtocols, presetIndex: index, form: {}, tool: {}, schema: '', saving: false, error: '' }
  },
  computed: {
    local() { return this.form.protocol === 'LOCAL' },
    manual() { return this.form.protocol === 'HTTP_JSON' },
    changed() {
      const row = this.source
      if (!row) return false
      return row.endpointUrl !== this.form.endpointUrl || row.protocol !== this.form.protocol ||
        row.authType !== this.form.authType || (this.form.authType === 'API_KEY' && row.authHeader !== this.form.authHeader)
    }
  },
  created() { this.reset() },
  mounted() { this.$refs.name?.focus() },
  methods: {
    reset() {
      const item = this.source || this.presets[this.presetIndex]
      this.form = {
        name: !this.source && this.presetIndex === 0 ? '' : item.name, description: item.description,
        protocol: item.protocol, endpointUrl: item.endpointUrl, authType: item.authType,
        authHeader: item.authHeader || 'X-API-Key', authToken: '', clearAuth: false,
        revision: item.revision, enabled: item.enabled !== false
      }
      const tool = item.protocol === 'HTTP_JSON' ? item.tools?.[0] : null
      this.tool = { name: tool?.name || item.action || '', description: tool?.description || item.description }
      this.schema = JSON.stringify(tool?.inputSchema || item.schema || { type: 'object', properties: {}, additionalProperties: false }, null, 2)
      this.error = ''
    },
    changeTarget() {
      this.form.authToken = ''
      if (this.local) {
        this.form.endpointUrl = ''
        this.form.authType = 'NONE'
      }
    },
    async save() {
      if (this.saving) return
      this.error = ''
      const payload = { ...this.form }
      if (this.changed && this.source?.authConfigured && payload.authType !== 'NONE' && !payload.authToken && !payload.clearAuth) {
        this.error = '连接目标已变化，请重新填写凭据或勾选清空原凭据。'
        return
      }
      if (this.manual) {
        try { payload.tool = { ...this.tool, inputSchema: JSON.parse(this.schema) } }
        catch (error) { this.error = '输入 Schema 必须是合法的 JSON 对象。'; return }
      }
      if (this.source?.bindingCount && (this.changed || payload.authToken || payload.clearAuth ||
        this.manual && (this.tool.name !== this.source.tools[0].name || this.tool.description !== this.source.tools[0].description ||
          JSON.stringify(payload.tool.inputSchema) !== JSON.stringify(this.source.tools[0].inputSchema)))) {
        if (!window.confirm('连接或定义变更后，已有挂载将失效，需要重新挂载并授权。确认继续？')) return
      }
      this.saving = true
      try {
        const id = this.source?.id
        const result = await request('/tool-servers' + (id ? '/' + id : ''), jsonRequest(id ? 'PUT' : 'POST', payload))
        this.form.authToken = ''
        this.$emit('saved', result)
      } catch (error) { this.error = error.message }
      finally { this.saving = false }
    }
  }
}
</script>

<template>
  <!-- 下拉选项取得焦点时，Esc 只收起选项，保留弹窗内未保存的内容。 -->
  <div class="overlay" @click.self="!saving && $emit('close')"
       @keydown.esc="!$event.target.closest('option') && !saving && $emit('close')">
    <form class="modal tool-form" role="dialog" aria-modal="true" aria-labelledby="tool-title" @submit.prevent="save">
      <div class="modal-head"><div><h2 id="tool-title">{{ source ? '编辑工具服务' : '添加工具服务' }}</h2>
        <p>保存后请审核并启用需要的工具。</p></div>
        <button type="button" class="close" :disabled="saving" aria-label="关闭" @click="$emit('close')">×</button></div>
      <div v-if="!source" class="form-field preset-group"><label for="preset">快速配置</label>
        <select id="preset" v-model.number="presetIndex" @change="reset">
          <option v-for="(preset,index) in presets" :key="preset.name" :value="index">{{ preset.name }}</option>
        </select>
        <p v-if="local">平台内置工具无需配置网络和凭据。</p>
        <p v-else-if="manual">请核对实际 POST 接口、参数、计费与权限，只有通过审核并挂载的操作才可以执行。</p>
        <p v-else>{{ presets[presetIndex].endpointUrl ? '已预填服务地址，请核对地域、权限和凭据。' : '需要提供已开通的服务地址。' }} 工具名称与参数以连接发现的结果为准。</p>
      </div>
      <div class="pair">
        <div class="form-field"><label for="tool-name">服务名称</label><input id="tool-name" v-model.trim="form.name" ref="name" maxlength="120" required placeholder="给服务取一个名称"></div>
        <div class="form-field"><label for="protocol">连接协议</label>
          <select id="protocol" v-model="form.protocol" required @change="changeTarget"><option v-for="(label,value) in protocols" :key="value" :value="value">{{ label }}</option></select>
        </div>
      </div>
      <div class="form-field"><label for="description">服务说明</label><textarea id="description" v-model.trim="form.description" rows="2" maxlength="500" placeholder="说明服务用途和使用范围"></textarea></div>
      <template v-if="!local">
        <div class="form-field"><label for="endpoint">服务地址</label>
          <input id="endpoint" v-model.trim="form.endpointUrl" maxlength="2000" type="url" required @change="changeTarget"
            :placeholder="form.protocol === 'MCP_WS' ? 'wss://example.com/mcp' : 'https://example.com/mcp'">
          <p>地址不可包含密钥或查询参数。内网服务需要平台放行主机和端口。{{ form.protocol === 'MCP_WS' ? '仅适用于支持 WebSocket 文本 JSON-RPC 的服务。' : '' }}</p>
        </div>
        <div class="pair">
          <div class="form-field"><label for="auth-type">认证方式</label>
            <select id="auth-type" v-model="form.authType" @change="changeTarget">
              <option value="NONE">无认证</option><option value="BEARER">Bearer Token</option><option value="API_KEY">API Key 请求头</option>
            </select>
          </div>
          <div v-if="form.authType === 'API_KEY'" class="form-field"><label for="auth-header">请求头名称</label>
            <input id="auth-header" v-model.trim="form.authHeader" maxlength="64" required @change="changeTarget" placeholder="X-API-Key"></div>
        </div>
        <div v-if="form.authType !== 'NONE'" class="form-field"><label for="auth-token">访问凭据</label>
          <input id="auth-token" v-model.trim="form.authToken" type="password" maxlength="2000" :disabled="form.clearAuth" autocomplete="new-password"
            :placeholder="source?.authConfigured && !changed ? '留空保留原凭据' : '可稍后补充，请只填写令牌本身'">
          <p>仅使用 HTTPS 或 WSS 传输。保存后不回显，切换地址会清除本次输入。</p>
          <label v-if="source?.authConfigured" class="check"><input type="checkbox" v-model="form.clearAuth" @change="form.authToken = ''">清空原凭据</label>
        </div>
      </template>
      <div v-if="manual" class="contract">
        <h3>HTTP 工具定义</h3><p>正式调用按 POST 发送 JSON。保存只校验定义，不会调用下游接口。</p>
        <div class="form-field"><label for="operation">远端工具名</label><input id="operation" v-model.trim="tool.name" required maxlength="120" pattern="[A-Za-z0-9_.\-]+" placeholder="如 document_search"></div>
        <div class="form-field"><label for="operation-desc">供模型选择的工具说明</label><textarea id="operation-desc" v-model.trim="tool.description" rows="2" maxlength="1000" required></textarea></div>
        <div class="form-field"><label for="tool-schema">输入 JSON Schema</label><textarea id="tool-schema" v-model="schema" rows="7" maxlength="20000" required spellcheck="false"></textarea></div>
      </div>
      <p v-if="local" class="contract">当前内置工具为 current_time，支持指定时区，无需外部凭据。</p>
      <label class="check"><input type="checkbox" v-model="form.enabled">启用服务</label>
      <div v-if="error" role="alert" class="error">{{ error }}</div>
      <div class="modal-actions"><button type="button" class="subtle" :disabled="saving" @click="$emit('close')">取消</button>
        <button type="submit" class="primary" :disabled="saving">{{ saving ? '保存中…' : '保存服务' }}</button></div>
    </form>
  </div>
</template>

<style scoped>
.preset-group { padding: 16px; border-radius: 9px; background: #f4f8ff; }
.preset-group p { line-height: 1.65; }

.tool-form{width:min(660px,100%)}.pair{display:flex;align-items:center;gap:14px}.pair>*{flex:1;min-width:0;margin:5px 0}.check,.form-field label.check{display:flex;align-items:center;gap:7px;margin:14px 0;font-size:13px}.check input{width:15px;height:15px;accent-color:#1e4ad8}.contract{padding:14px 16px;border-radius:8px;background:#f4f7fe;font-size:13px;color:#44648d}.contract h3{font-size:15px;margin:0 0 6px}#tool-schema{font:12px/1.6 Consolas,monospace}
@media(max-width:640px){.pair{display:block}.tool-form{padding:16px}.form-field{margin:10px 0}}
</style>
