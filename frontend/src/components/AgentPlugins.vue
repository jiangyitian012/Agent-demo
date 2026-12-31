<script>
import { request, jsonRequest } from '../api'
import { hasPermission } from '../permissions'

/** 智能体可调用工具的挂载配置；凭据只提交，不回显。 */
export default {
  props: { agentId: { type: Number, required: true }, editable: { type: Boolean, default: false } },
  data() {
    return {
      servers: [], binding: false, serverId: '', remote: '', alias: '',
      rows: [], loading: false, error: '', editing: null, open: false,
      form: { toolId: '', name: '', description: '', protocol: 'HTTP_JSON', endpointUrl: '', remoteName: '',
        schemaText: '{\n  "type": "object",\n  "properties": {}\n}', authToken: '', clearAuth: false, enabled: true }
    }
  },
  computed: {
    canManage() { return this.editable && hasPermission('tenant.tools.write') },
    selectedServer() { return this.servers.find(function (row) { return row.id === this.serverId }, this) },
    availableTools() {
      if (!this.selectedServer) return []
      return this.selectedServer.tools.filter(function (item) {
        return item.enabled && !this.rows.some(function (row) {
          return row.serverId === this.serverId && row.remoteName === item.name
        }, this)
      }, this)
    },
    currentTool() { return this.availableTools.find(function (row) { return row.name === this.remote }, this) }
  },
  async mounted() { await this.refresh() },
  methods: {
    async refresh() {
      try { this.rows = await request('/agents/' + this.agentId + '/plugins'); this.error = '' }
      catch (error) { this.error = error.message }
    },
    async startBinding() {
      this.open = false
      this.form.authToken = ''
      this.error = ''
      this.loading = true
      try {
        const data = await request('/tool-servers')
        this.servers = data.filter(function (row) { return row.ready && row.tools.some(function (item) { return item.enabled }) })
        this.serverId = this.servers[0]?.id || ''
        this.changeServer()
        this.binding = true
      } catch (error) { this.error = error.message }
      finally { this.loading = false }
    },
    changeServer() {
      this.remote = this.availableTools[0]?.name || ''
      this.suggestAlias()
    },
    suggestAlias() { this.alias = this.remote.replace(/[^a-zA-Z0-9_-]/g, '_').slice(0, 64) },
    async bind() {
      if (!this.selectedServer || !this.currentTool || this.loading) return
      this.loading = true
      this.error = ''
      try {
        const data = { serverId: this.serverId, revision: this.selectedServer.revision, name: this.remote, toolId: this.alias }
        await request('/agents/' + this.agentId + '/tool-bindings', jsonRequest('POST', data))
        this.binding = false
        await this.refresh()
      } catch (error) { this.error = error.message }
      finally { this.loading = false }
    },
    edit(row) {
      this.binding = false
      this.editing = row || null
      this.form = row ? { toolId: row.toolId, name: row.name, description: row.description, protocol: row.protocol,
        endpointUrl: row.endpointUrl, remoteName: row.remoteName || '', schemaText: JSON.stringify(row.schema, null, 2),
        authToken: '', clearAuth: false, enabled: row.enabled }
        : { toolId: '', name: '', description: '', protocol: 'HTTP_JSON', endpointUrl: '', remoteName: '',
          schemaText: '{\n  "type": "object",\n  "properties": {}\n}', authToken: '', clearAuth: false, enabled: true }
      this.open = true; this.error = ''
    },
    async save() {
      this.loading = true; this.error = ''
      try {
        const schema = JSON.parse(this.form.schemaText)
        const payload = { toolId: this.form.toolId, name: this.form.name, description: this.form.description,
          protocol: this.form.protocol, endpointUrl: this.form.endpointUrl, remoteName: this.form.remoteName,
          schema: schema, enabled: this.form.enabled, clearAuth: this.form.clearAuth }
        if (this.form.authToken) payload.authToken = this.form.authToken
        const path = '/agents/' + this.agentId + '/plugins' + (this.editing ? '/' + this.editing.id : '')
        await request(path, jsonRequest(this.editing ? 'PUT' : 'POST', payload))
        this.open = false; this.form.authToken = ''; await this.refresh()
      } catch (error) { this.error = error.message } finally { this.loading = false }
    },
    async remove(row) {
      if (!window.confirm('确认移除工具“' + row.name + '”并撤销对应的第三方工具授权？')) return
      try { await request('/agents/' + this.agentId + '/plugins/' + row.id, { method: 'DELETE' }); await this.refresh() }
      catch (error) { this.error = error.message }
    }
  }
}
</script>

<template>
  <div class="plugins">
    <p class="hint">从已审核的目录中挂载工具。执行前需用户确认，第三方调用还需在“使用文档”中按接入凭据授权。</p>
    <p v-if="error" class="error">{{ error }}</p>
    <div v-for="row in rows" :key="row.id" class="plugin-row">
      <div><strong>{{ row.name }}</strong><small>{{ row.toolId }} · {{ row.serverName || row.protocol }} · {{ row.reason || (row.enabled ? '启用' : '停用') }}</small></div>
      <div v-if="editable" class="row-ops"><button v-if="!row.managed && canManage" type="button" class="subtle" @click="edit(row)">编辑</button><button class="subtle danger-text" @click="remove(row)">移除</button></div>
    </div>
    <p v-if="!rows.length" class="hint">尚未挂载工具。</p>
    <div v-if="editable" class="mount-buttons">
      <button type="button" class="subtle" :disabled="loading" @click="startBinding">从目录挂载</button>
      <button v-if="canManage" type="button" class="subtle" :disabled="loading" @click="edit(null)">添加独立工具</button>
    </div>
    <div v-if="binding && editable" class="plugin-editor">
      <h3>挂载工具</h3>
      <p v-if="!servers.length" class="hint">请先在“MCP 与工具”中添加服务并启用具体工具。</p>
      <template v-else>
        <label>工具服务<select v-model="serverId" @change="changeServer"><option v-for="item in servers" :key="item.id" :value="item.id">{{ item.name }}</option></select></label>
        <label>已启用工具<select v-model="remote" @change="suggestAlias"><option v-for="item in availableTools" :key="item.name" :value="item.name">{{ item.name }}</option></select></label>
        <template v-if="currentTool">
          <p class="hint">{{ currentTool.description }}</p>
          <label>工具 ID<input v-model.trim="alias" maxlength="64" placeholder="填写智能体内唯一的调用标识"></label>
          <details><summary>查看参数定义</summary><pre>{{ JSON.stringify(currentTool.inputSchema, null, 2) }}</pre></details>
        </template>
        <p v-else class="hint">该服务没有可新增的工具。请核对已有挂载和启用状态。</p>
      </template>
      <div class="buttons"><button type="button" class="subtle" @click="binding = false">取消</button>
        <button type="button" class="primary" :disabled="!currentTool || loading || !alias" @click="bind">确认挂载</button></div>
    </div>
    <div v-if="open && canManage" class="plugin-editor">
      <p v-if="editing" class="hint">编辑独立工具将撤销对应的第三方工具授权，请重新审阅。</p>
      <h3>{{ editing ? '编辑工具' : '添加工具' }}</h3>
      <label>工具 ID<input v-model="form.toolId" maxlength="64" placeholder="例如 article_search"></label>
      <label>工具名称<input v-model="form.name" maxlength="120"></label>
      <label>工具用途<textarea v-model="form.description" rows="2" maxlength="1000" placeholder="说明何时使用这个工具"></textarea></label>
      <label>协议<select v-model="form.protocol"><option value="HTTP_JSON">HTTP JSON</option><option value="MCP_HTTP">MCP Streamable HTTP</option></select></label>
      <label>服务地址<input v-model="form.endpointUrl" placeholder="https://example.com/tool"></label>
      <label v-if="form.protocol === 'MCP_HTTP'">MCP 工具名称<input v-model="form.remoteName"></label>
      <label>输入 JSON Schema<textarea v-model="form.schemaText" rows="6" spellcheck="false"></textarea></label>
      <label>Bearer 凭据<input v-model="form.authToken" type="password" autocomplete="new-password" :placeholder="editing && editing.authConfigured ? '已配置；留空保留原凭据' : '可选'"></label>
      <label v-if="editing && editing.authConfigured" class="inline"><input v-model="form.clearAuth" type="checkbox">清除已有凭据</label>
      <label class="inline"><input v-model="form.enabled" type="checkbox">启用工具</label>
      <div class="buttons"><button class="subtle" @click="open = false; form.authToken = ''">取消</button><button class="primary" :disabled="loading" @click="save">{{ loading ? '保存中…' : '保存工具' }}</button></div>
    </div>
  </div>
</template>

<style scoped>
.mount-buttons,.row-ops{display:flex;gap:8px;flex-wrap:wrap;margin:8px 0}.row-ops{flex:none}.plugin-row{flex-wrap:wrap;overflow-wrap:anywhere}.plugin-editor summary{cursor:pointer;color:#1d4ed8;font-size:13px}.plugin-editor pre{max-height:190px;overflow:auto;white-space:pre-wrap;overflow-wrap:anywhere;font-size:12px}
.plugin-row{display:flex;justify-content:space-between;align-items:center;gap:12px;border-bottom:1px solid #edf1f7;padding:10px 0}.plugin-row small{display:block;color:#71839a;margin-top:4px}.plugin-editor{margin-top:14px;padding:16px;border:1px solid #dce7f5;border-radius:8px;background:#f8faff}.plugin-editor h3{margin-top:0}.plugin-editor label{display:block;margin:10px 0;color:#435a76;font-size:13px}.plugin-editor input,.plugin-editor textarea,.plugin-editor select{display:block;width:100%;margin-top:5px}.plugin-editor .inline{display:flex;align-items:center;gap:8px}.plugin-editor .inline input{width:auto;margin:0}.buttons{display:flex;justify-content:flex-end;gap:8px}.hint{font-size:12px;color:#71839a;line-height:1.6}
</style>
