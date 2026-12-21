<script>
import { request, jsonRequest } from '../api'

/** 智能体可调用工具的挂载配置；凭据只提交，不回显。 */
export default {
  props: { agentId: { type: Number, required: true }, editable: { type: Boolean, default: false } },
  data() {
    return {
      rows: [], loading: false, error: '', editing: null, open: false,
      form: { toolId: '', name: '', description: '', protocol: 'HTTP_JSON', endpointUrl: '', remoteName: '',
        schemaText: '{\n  "type": "object",\n  "properties": {}\n}', authToken: '', clearAuth: false, enabled: true }
    }
  },
  async mounted() { await this.refresh() },
  methods: {
    async refresh() {
      try { this.rows = await request('/agents/' + this.agentId + '/plugins'); this.error = '' }
      catch (error) { this.error = error.message }
    },
    edit(row) {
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
      if (!window.confirm('确认移除工具“' + row.name + '”？')) return
      try { await request('/agents/' + this.agentId + '/plugins/' + row.id, { method: 'DELETE' }); await this.refresh() }
      catch (error) { this.error = error.message }
    }
  }
}
</script>

<template>
  <div class="plugins">
    <p class="hint">模型可根据问题调用已启用工具。内网服务需由平台管理员配置可信主机；请求参数不能更改工具地址。</p>
    <p v-if="error" class="error">{{ error }}</p>
    <div v-for="row in rows" :key="row.id" class="plugin-row">
      <div><strong>{{ row.name }}</strong><small>{{ row.toolId }} · {{ row.protocol }} · {{ row.enabled ? '启用' : '停用' }}</small></div>
      <div v-if="editable"><button class="subtle" @click="edit(row)">编辑</button><button class="subtle danger-text" @click="remove(row)">移除</button></div>
    </div>
    <p v-if="!rows.length" class="hint">尚未挂载工具。</p>
    <button v-if="editable" class="subtle" @click="edit(null)">添加工具</button>
    <div v-if="open && editable" class="plugin-editor">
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
      <div class="buttons"><button class="subtle" @click="open = false">取消</button><button class="primary" :disabled="loading" @click="save">{{ loading ? '保存中…' : '保存工具' }}</button></div>
    </div>
  </div>
</template>

<style scoped>
.plugin-row{display:flex;justify-content:space-between;align-items:center;gap:12px;border-bottom:1px solid #edf1f7;padding:10px 0}.plugin-row small{display:block;color:#71839a;margin-top:4px}.plugin-editor{margin-top:14px;padding:16px;border:1px solid #dce7f5;border-radius:8px;background:#f8faff}.plugin-editor h3{margin-top:0}.plugin-editor label{display:block;margin:10px 0;color:#435a76;font-size:13px}.plugin-editor input,.plugin-editor textarea,.plugin-editor select{display:block;width:100%;margin-top:5px}.plugin-editor .inline{display:flex;align-items:center;gap:8px}.plugin-editor .inline input{width:auto;margin:0}.buttons{display:flex;justify-content:flex-end;gap:8px}.hint{font-size:12px;color:#71839a;line-height:1.6}
</style>
