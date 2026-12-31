<script>
import { FileSearchOutlined, DatabaseOutlined } from '@ant-design/icons-vue'
import { request, jsonRequest } from '../api'

/** 向量、重排序模型以及 Milvus 的独立配置。 */
export default {
  components: { FileSearchOutlined, DatabaseOutlined },
  props: { providers: { type: Array, required: true }, editable: Boolean },
  computed: {
    field() { return this.form.modelType === 'EMBEDDING' ? 'embeddingUrl' : 'rerankUrl' },
    vendors() {
      const field = this.field
      return this.providers.filter(function (row) { return typeof row[field] === 'string' })
    }
  },
  data() {
    return { rows: [], store: { name: '本地 Milvus', baseUrl: 'http://127.0.0.1:19530', token: '' }, form: {}, editing: false, error: '', notice: '', testing: null }
  },
  async mounted() { await this.refresh() },
  methods: {
    async refresh() {
      try {
        const values = await Promise.all([request('/retrieval-models'), request('/retrieval-models/vector-store')])
        this.rows = values[0]; this.store = { ...values[1], token: '' }
      } catch (error) { this.error = error.message }
    },
    open(row, type) {
      this.error = ''; this.notice = ''
      this.form = row ? { ...row, apiKey: '' } : {
        name: type === 'EMBEDDING' ? '百炼向量模型' : '百炼重排序模型', modelType: type, provider: 'BAILIAN',
        model: type === 'EMBEDDING' ? 'text-embedding-v4' : 'qwen3-rerank',
        baseUrl: 'https://dashscope.aliyuncs.com/api/v1', dimension: 1024, apiKey: ''
      }
      this.editing = true
    },
    changeVendor() {
      const code = this.form.provider
      const vendor = this.vendors.find(function (row) { return row.code === code })
      this.form.apiKey = ''
      this.form.clearKey = false
      this.form.baseUrl = vendor?.[this.field] || ''
      this.form.name = (vendor?.name || '') + (this.field === 'embeddingUrl' ? '向量模型' : '重排序模型')
      this.form.model = code === 'BAILIAN' ? this.field === 'embeddingUrl' ? 'text-embedding-v4' : 'qwen3-rerank' : ''
    },
    close() {
      this.form = {}
      this.editing = false
      this.error = ''
    },
    async save() {
      try {
        const id = this.form.id
        const result = await request('/retrieval-models' + (id ? '/' + id : ''), jsonRequest(id ? 'PUT' : 'POST', this.form))
        this.close()
        await this.refresh()
        this.notice = result.ready ? '模型已保存，请测试连接。' : '已保存为待配置，补充密钥后即可使用。'
      } catch (error) { this.error = error.message }
    },
    async test(row) {
      this.testing = row.id; this.error = ''; this.notice = ''
      try { const result = await request('/retrieval-models/' + row.id + '/test', { method: 'POST' }); this.notice = result.message }
      catch (error) { this.error = error.message } finally { this.testing = null }
    },
    async remove(row) {
      if (!window.confirm('确定删除该检索模型配置吗？')) return
      try { await request('/retrieval-models/' + row.id, { method: 'DELETE' }); await this.refresh(); this.notice = '模型配置已删除' }
      catch (error) { this.error = error.message }
    },
    async saveStore() {
      try { await request('/retrieval-models/vector-store', jsonRequest('PUT', this.store)); this.store.token = ''; await this.refresh(); this.notice = '向量数据库配置已保存。' }
      catch (error) { this.error = error.message }
    },
    async testStore() {
      try { const result = await request('/retrieval-models/vector-store/test', { method: 'POST' }); this.notice = result.message; this.error = '' }
      catch (error) { this.error = error.message }
    }
  }
}
</script>

<template>
  <div v-if="error && !editing" class="error retrieval-message">{{ error }}</div>
  <div v-if="notice" class="success retrieval-message">{{ notice }}</div>
  <section class="card retrieval-section">
    <div class="card-head"><div class="model-heading">
        <FileSearchOutlined aria-hidden="true" />
        <div><h2>向量与重排序模型 <span>{{ rows.length }}</span></h2><p>知识检索默认召回 20 条候选，重排序后最多保留 5 条。</p></div>
      </div>
      <div v-if="editable" class="retrieve-actions"><button class="subtle" @click="open(null, 'EMBEDDING')">添加向量模型</button> <button class="subtle" @click="open(null, 'RERANK')">添加重排序模型</button></div></div>
    <div class="table-wrap"><table class="model-table"><thead><tr><th>配置名称</th><th>类型</th><th>模型</th><th>向量维度</th><th>状态</th><th v-if="editable">操作</th></tr></thead><tbody>
      <tr v-for="row in rows" :key="row.id"><td data-label="配置名称"><strong>{{ row.name }}</strong></td><td data-label="类型">{{ row.modelType === 'EMBEDDING' ? '向量模型' : '重排序模型' }}</td><td data-label="模型">{{ row.provider }}<small>{{ row.model }}</small></td><td data-label="向量维度">{{ row.modelType === 'EMBEDDING' ? row.dimension : '—' }}</td><td data-label="状态"><span class="model-status" :class="{pending: !row.ready}">{{ row.ready ? '已配置' : '待补密钥' }}</span></td><td data-label="操作" v-if="editable" class="actions"><button :disabled="testing !== null || !row.ready" @click="test(row)">{{ testing === row.id ? '测试中…' : '测试连接' }}</button><button @click="open(row)">编辑</button><button class="danger-text" @click="remove(row)">删除</button></td></tr>
    </tbody></table><div v-if="!rows.length" class="empty compact">暂无检索模型配置</div></div>
  </section>
  <section class="card retrieval-section">
    <div class="card-head"><div class="model-heading">
        <DatabaseOutlined aria-hidden="true" />
        <div><h2>向量数据库</h2><p>连接 Milvus，索引使用本项目独立集合。</p></div>
      </div></div>
    <p v-if="!editable" class="store-address">{{ store.configured ? store.name + " · " + store.baseUrl : "尚未配置向量数据库" }}</p>
    <form v-else class="vector-form" @submit.prevent="saveStore">
      <label>名称<input v-model="store.name" required></label><label>服务地址<input v-model="store.baseUrl" required></label>
      <label>用户名:密码<input v-model="store.token" type="password" autocomplete="new-password" :required="!store.configured" :placeholder="store.configured ? '留空保留原凭据' : '请输入凭据'"></label>
      <div class="retrieve-actions"><button type="submit" class="primary">保存</button> <button type="button" class="subtle" @click="testStore">测试连接</button></div>
    </form>
  </section>
  <div v-if="editing" class="overlay" @click.self="close">
    <form class="modal" @submit.prevent="save">
      <div class="modal-head"><div><h2>{{ form.id ? '编辑' : '添加' }}{{ form.modelType === 'EMBEDDING' ? '向量模型' : '重排序模型' }}</h2><p>请核对模型支持的维度和服务地域。保存后可测试实际响应。</p></div><button type="button" class="close" aria-label="关闭" @click="close">×</button></div>
      <div class="form-field"><label>配置名称</label><input v-model="form.name" required></div>
      <div class="form-field"><label for="retrieval-vendor">服务商</label><select id="retrieval-vendor" v-model="form.provider" @change="changeVendor" required><option v-for="vendor in vendors" :key="vendor.code" :value="vendor.code">{{ vendor.name }}</option></select></div>
      <div class="form-field"><label>模型名称</label><input v-model="form.model" required></div>
      <div class="form-field"><label>服务地址</label><input v-model.trim="form.baseUrl" type="url" required @change="form.apiKey = ''"><p>{{ form.provider === 'BAILIAN' ? '百炼使用 DashScope SDK，填写业务空间所在地域的服务地址。' : '填写含版本路径的根地址。自建地址须由平台管理员批准。' }}</p></div>
      <div v-if="form.modelType === 'EMBEDDING'" class="form-field"><label>向量维度</label><input v-model.number="form.dimension" type="number" min="64" max="4096" required></div>
      <div class="form-field"><label>API Key</label><input v-model="form.apiKey" type="password" autocomplete="new-password" :disabled="form.clearKey" :placeholder="form.keyConfigured ? '地址未变时，留空保留原密钥' : '可以稍后填写'">
        <label v-if="form.keyConfigured" class="clear"><input v-model="form.clearKey" type="checkbox" @change="form.apiKey = ''"> 清空原密钥</label></div>
      <div v-if="error" class="error">{{ error }}</div>
      <div class="modal-actions"><button type="button" class="subtle" @click="close">取消</button><button type="submit" class="primary">保存</button></div>
    </form>
  </div>
</template>

<style scoped>
.clear input{width:auto;margin:10px 5px 0 0}
.retrieval-section { margin-top: 20px; }.retrieval-message { margin-top: 16px; }
.vector-form { display: grid; grid-template-columns: 1fr 1.5fr 1fr auto; gap: 14px; align-items: end; padding: 0 22px 22px; }
.retrieve-actions { display: flex; flex-wrap: wrap; gap: 8px; }
.store-address { padding: 0 22px 22px; overflow-wrap: anywhere; }
.vector-form label { min-width: 0; color: #475569; font-size: 13px; }.vector-form input { margin-top: 6px; }
@media(max-width: 1000px) { .vector-form { grid-template-columns: 1fr 1fr; } }
@media(max-width: 600px) { .vector-form { grid-template-columns: 1fr; padding: 0 16px 16px; } }
</style>
