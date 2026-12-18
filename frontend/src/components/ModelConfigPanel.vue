<script>
import { request, jsonRequest } from '../api'
import RetrievalModelPanel from './RetrievalModelPanel.vue'
import ToolModelPanel from './ToolModelPanel.vue'

export default {
  components: { RetrievalModelPanel, ToolModelPanel },
  data() {
    return { rows: [], editing: false, form: {}, error: '', notice: '', testing: null }
  },
  async mounted() { await this.refresh() },
  methods: {
    async refresh() {
      try { this.rows = await request('/model-configs') }
      catch (error) { this.error = error.message }
    },
    open(row) {
      this.error = ''; this.notice = ''
      this.form = row ? { id: row.id, name: row.name, provider: row.provider, model: row.model, apiKey: '' }
        : { name: '', provider: 'DEEPSEEK', model: 'deepseek-flash', apiKey: '' }
      this.editing = true
    },
    providerChanged() {
      const models = { DEEPSEEK: 'deepseek-flash', GLM: 'glm-4-flash', BAILIAN: 'qwen-plus' }
      this.form.model = models[this.form.provider] || ''
    },
    async save() {
      this.error = ''; this.notice = ''
      try {
        const id = this.form.id
        await request('/model-configs' + (id ? '/' + id : ''), jsonRequest(id ? 'PUT' : 'POST', this.form))
        this.form.apiKey = ''
        this.editing = false
        await this.refresh()
        this.notice = '配置已保存，可以测试连接。'
      } catch (error) { this.error = error.message }
    },
    async test(row) {
      this.testing = row.id; this.error = ''; this.notice = ''
      try {
        const result = await request('/model-configs/' + row.id + '/test', { method: 'POST' })
        this.notice = row.name + ' 连接成功，模型回复：' + result.reply
      } catch (error) { this.error = row.name + ' 连接失败。' + error.message }
      finally { this.testing = null }
    },
    async remove(row) {
      if (!window.confirm('确定删除该模型配置吗？')) return
      try {
        await request('/model-configs/' + row.id, { method: 'DELETE' })
        this.notice = '模型配置已删除'; this.error = ''; await this.refresh()
      } catch (error) { this.error = error.message }
    }
  }
}
</script>

<template>
  <div class="page-heading"><div><div class="eyebrow">AI 资源管理</div><h1>模型配置</h1><p>配置模型服务商和 API Key，在智能体中选择并调用。</p></div><button class="primary" @click="open(null)">＋ 添加模型</button></div>
  <div v-if="error && !editing" class="error">{{ error }}</div>
  <div v-if="notice" class="success">{{ notice }}</div>
  <section class="card">
    <div class="card-head"><div><h2>模型列表</h2><p>密钥加密保存在数据库中，保存后不会再次显示。</p></div><button class="subtle" @click="refresh">刷新</button></div>
    <div class="table-wrap"><table class="model-table"><thead><tr><th>配置名称</th><th>服务商</th><th>模型名称</th><th>API Key</th><th>操作</th></tr></thead>
      <tbody><tr v-for="row in rows" :key="row.id"><td data-label="配置名称">{{ row.name }}</td><td data-label="服务商">{{ row.provider }}</td><td data-label="模型名称">{{ row.model }}</td><td data-label="API Key"><span class="pill">已配置</span></td>
        <td class="actions"><button :disabled="testing !== null" @click="test(row)">{{ testing === row.id ? '测试中…' : '测试连接' }}</button><button @click="open(row)">编辑</button><button class="danger-text" @click="remove(row)">删除</button></td></tr></tbody>
    </table><div v-if="!rows.length" class="empty">暂无模型配置，添加后即可测试连接</div></div>
  </section>
  <RetrievalModelPanel />
  <ToolModelPanel />
  <div v-if="editing" class="overlay" @click.self="editing = false">
    <form class="modal" @submit.prevent="save">
      <div class="modal-head"><div><h2>{{ form.id ? '编辑模型' : '添加模型' }}</h2><p>支持 DeepSeek、智谱 GLM 和阿里云百炼</p></div><button type="button" class="close" @click="editing = false">×</button></div>
      <div class="form-field"><label for="model-name">配置名称</label><input id="model-name" v-model="form.name" placeholder="例如：DeepSeek 默认模型" required></div>
      <div class="form-field"><label for="model-provider">服务商</label><select id="model-provider" v-model="form.provider" @change="providerChanged"><option value="DEEPSEEK">DeepSeek</option><option value="GLM">智谱 GLM</option><option value="BAILIAN">阿里云百炼</option></select></div>
      <div class="form-field"><label for="model-id">模型名称</label><input id="model-id" v-model="form.model" placeholder="例如：deepseek-flash" required></div>
      <div class="form-field"><label for="model-key">API Key</label><input id="model-key" v-model="form.apiKey" type="password" autocomplete="new-password" :required="!form.id" :placeholder="form.id ? '留空表示保留原密钥' : '请输入 API Key'"><p>密钥不会在列表中显示。编辑时留空可保留原密钥。</p></div>
      <div v-if="error" class="error">{{ error }}</div>
      <div class="modal-actions"><button type="button" class="subtle" @click="editing = false">取消</button><button type="submit" class="primary">保存</button></div>
    </form>
  </div>
</template>
