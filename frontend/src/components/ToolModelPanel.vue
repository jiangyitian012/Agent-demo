<script>
import { request, jsonRequest } from '../api'

/** 维护 DeepSeek 的 OCR、ASR、TTS 独立能力。 */
export default {
  data() { return { rows: [], chatModels: [], editing: false, form: {}, error: '', notice: '', testing: null } },
  async mounted() { await this.refresh() },
  methods: {
    async refresh() {
      try { const values = await Promise.all([request('/tool-models'), request('/model-configs')]); this.rows = values[0]; this.chatModels = values[1].filter(function (item) { return item.provider === 'DEEPSEEK' }) }
      catch (error) { this.error = error.message }
    },
    open(row) {
      this.error = ''; this.notice = ''
      this.form = row ? { id: row.id, name: row.name, provider: row.provider, capability: row.capability, apiKey: '', chatConfigId: null }
        : { name: '', provider: 'DEEPSEEK', capability: 'OCR', apiKey: '', chatConfigId: null }
      this.editing = true
    },
    async save() {
      try {
        const id = this.form.id; await request('/tool-models' + (id ? '/' + id : ''), jsonRequest(id ? 'PUT' : 'POST', this.form))
        this.editing = false; this.error = ''; this.notice = '模型配置已保存。'; await this.refresh()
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
    <div class="card-head"><div><h2>文档与语音模型</h2><p>DeepSeek OCR、语音识别和语音合成可分别配置与测试。测试会调用厂商接口。</p></div><button class="subtle" @click="open(null)">＋ 添加能力</button></div>
    <div v-if="error && !editing" class="error">{{ error }}</div><div v-if="notice" class="success">{{ notice }}</div>
    <div class="table-wrap"><table><thead><tr><th>配置名称</th><th>服务商</th><th>能力</th><th>API Key</th><th>操作</th></tr></thead><tbody>
      <tr v-for="row in rows" :key="row.id"><td>{{ row.name }}</td><td>{{ row.provider }}</td><td>{{ name(row.capability) }}</td><td><span class="pill">已配置</span></td><td class="actions"><button :disabled="testing !== null" @click="test(row)">{{ testing === row.id ? '测试中…' : '测试连接' }}</button><button @click="open(row)">编辑</button><button class="danger-text" @click="remove(row)">删除</button></td></tr>
    </tbody></table><div v-if="!rows.length" class="empty">暂无文档与语音模型配置</div></div>
    <div v-if="editing" class="overlay" @click.self="editing = false"><form class="modal" @submit.prevent="save">
      <div class="modal-head"><h2>{{ form.id ? '编辑' : '添加' }}能力配置</h2><button type="button" class="close" @click="editing = false">×</button></div>
      <div class="form-field"><label>配置名称</label><input v-model="form.name" required placeholder="例如 DeepSeek 语音识别"></div>
      <div class="form-field"><label>服务商</label><select v-model="form.provider"><option value="DEEPSEEK">DeepSeek</option></select></div>
      <div class="form-field"><label>能力类型</label><select v-model="form.capability"><option value="OCR">OCR 文档识别</option><option value="ASR">ASR 语音识别</option><option value="TTS">TTS 语音合成</option></select></div>
      <div class="form-field"><label>复用已保存的 DeepSeek 密钥</label><select v-model="form.chatConfigId"><option :value="null">{{ form.id ? '保留原密钥或输入新密钥' : '选择已有配置或输入新密钥' }}</option><option v-for="item in chatModels" :key="item.id" :value="item.id">{{ item.name }} · {{ item.model }}</option></select></div>
      <div class="form-field"><label>API Key</label><input v-model="form.apiKey" type="password" autocomplete="new-password" placeholder="留空时使用已选择或原有的密钥"><p>密钥保存在本项目数据库中并加密，接口不会回显。</p></div>
      <div v-if="error" class="error">{{ error }}</div><div class="modal-actions"><button type="button" class="subtle" @click="editing = false">取消</button><button class="primary">保存</button></div>
    </form></div>
  </section>
</template>

<style scoped>.tool-models { margin-top: 20px; }</style>
