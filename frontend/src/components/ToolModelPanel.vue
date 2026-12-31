<script>
import { AudioOutlined } from '@ant-design/icons-vue'
import { request, jsonRequest } from '../api'

/** 维护 DeepSeek 的 OCR、ASR、TTS 独立能力。 */
export default {
  components: { AudioOutlined },
  props: { revision: Number, editable: Boolean },
  watch: { revision: 'refresh' },
  data() { return { rows: [], chatModels: [], editing: false, form: {}, error: '', notice: '', testing: null } },
  async mounted() { await this.refresh() },
  methods: {
    async refresh() {
      try { const values = await Promise.all([request('/tool-models'), request('/model-configs')]); this.rows = values[0]; this.chatModels = values[1].filter(function (item) { return item.provider === 'DEEPSEEK' && item.ready && !item.legacyCustomEndpoint && item.keyConfigured && item.baseUrl === 'https://api.deepseek.com' }) }
      catch (error) { this.error = error.message }
    },
    open(row) {
      this.error = ''; this.notice = ''
      this.form = row ? { id: row.id, name: row.name, provider: row.provider, capability: row.capability, keyConfigured: row.keyConfigured, apiKey: '', chatConfigId: null }
        : { name: '', provider: 'DEEPSEEK', capability: 'OCR', apiKey: '', chatConfigId: null }
      this.editing = true
    },
    close() {
      this.editing = false
      this.form = {}
      this.error = ''
    },
    async save() {
      try {
        const id = this.form.id; await request('/tool-models' + (id ? '/' + id : ''), jsonRequest(id ? 'PUT' : 'POST', this.form))
        this.close()
        this.notice = '模型配置已保存。'
        await this.refresh()
      } catch (error) { this.error = error.message }
    },
    async test(row) {
      this.testing = row.id; this.error = ''; this.notice = ''
      try { const result = await request('/tool-models/' + row.id + '/test', jsonRequest('POST', {})); this.notice = row.name + '：' + result.message }
      catch (error) { this.error = row.name + '：' + error.message }
      finally { this.testing = null }
    },
    async remove(row) {
      if (!window.confirm('确定删除该能力配置吗？')) return
      try { await request('/tool-models/' + row.id, { method: 'DELETE' }); this.notice = '配置已删除。'; await this.refresh() }
      catch (error) { this.error = error.message }
    },
    name(type) { return { OCR: 'OCR 文档识别', ASR: 'ASR 语音识别', TTS: 'TTS 语音合成' }[type] || type }
  }
}
</script>

<template>
  <section class="card tool-models">
    <div class="card-head"><div class="model-heading">
        <AudioOutlined aria-hidden="true" />
        <div><h2>文档与语音模型 <span>{{ rows.length }}</span></h2><p>可单独配置 DeepSeek OCR、语音识别和语音合成。测试会调用厂商接口。</p></div>
      </div><button v-if="editable" class="subtle" @click="open(null)">＋ 添加能力</button></div>
    <div v-if="error && !editing" class="error">{{ error }}</div><div v-if="notice" class="success">{{ notice }}</div>
    <div class="table-wrap"><table class="model-table"><thead><tr><th>配置名称</th><th>服务商</th><th>能力</th><th>API Key</th><th v-if="editable">操作</th></tr></thead><tbody>
      <tr v-for="row in rows" :key="row.id"><td data-label="配置名称"><strong>{{ row.name }}</strong></td><td data-label="服务商">{{ row.provider }}</td><td data-label="能力">{{ name(row.capability) }}</td><td data-label="API Key"><span class="model-status" :class="{pending: !row.ready}">{{ row.ready ? '已配置' : '待补密钥' }}</span></td><td data-label="操作" v-if="editable" class="actions"><button :disabled="testing !== null || !row.ready" @click="test(row)">{{ testing === row.id ? '测试中…' : '测试连接' }}</button><button @click="open(row)">编辑</button><button class="danger-text" @click="remove(row)">删除</button></td></tr>
    </tbody></table><div v-if="!rows.length" class="empty">暂无文档与语音模型配置</div></div>
    <div v-if="editing" class="overlay" @click.self="close"><form class="modal" @submit.prevent="save">
      <div class="modal-head"><h2>{{ form.id ? '编辑' : '添加' }}能力配置</h2><button type="button" class="close" aria-label="关闭" @click="close">×</button></div>
      <div class="form-field"><label>配置名称</label><input v-model="form.name" required placeholder="例如 DeepSeek 语音识别"></div>
      <div class="form-field"><label>服务商</label><select v-model="form.provider"><option value="DEEPSEEK">DeepSeek</option></select></div>
      <div class="form-field"><label>能力类型</label><select v-model="form.capability"><option value="OCR">OCR 文档识别</option><option value="ASR">ASR 语音识别</option><option value="TTS">TTS 语音合成</option></select></div>
      <div class="form-field"><label>复用已保存的 DeepSeek 密钥</label><select v-model="form.chatConfigId" :disabled="form.clearKey" @change="form.apiKey = ''"><option :value="null">{{ form.id ? '保留原密钥或输入新密钥' : '选择已有配置或输入新密钥' }}</option><option v-for="item in chatModels" :key="item.id" :value="item.id">{{ item.name }} · {{ item.model }}</option></select></div>
      <div class="form-field"><label>API Key</label><input v-model="form.apiKey" :disabled="form.clearKey || Boolean(form.chatConfigId)" type="password" autocomplete="new-password" placeholder="留空时使用已选择或原有的密钥"><p>可先留空，或复制官方对话模型密钥。复制后两处配置独立维护。</p>
        <label v-if="form.keyConfigured"><input v-model="form.clearKey" type="checkbox" style="width:auto" @change="form.apiKey = ''; form.chatConfigId = null"> 清空原密钥</label></div>
      <div v-if="error" class="error">{{ error }}</div><div class="modal-actions"><button type="button" class="subtle" @click="close">取消</button><button class="primary">保存</button></div>
    </form></div>
  </section>
</template>

<style scoped>.tool-models { margin-top: 20px; }</style>
