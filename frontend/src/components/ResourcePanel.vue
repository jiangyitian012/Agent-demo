<script>
import { request, jsonRequest } from '../api'
import AgentWorkbench from './AgentWorkbench.vue'
import { hasPermission } from '../permissions'

const definitions = {
  agents: { title: '智能体', description: '选择模型、提示词以及要使用的知识库和记忆库。', fields: ['name', 'description', 'provider', 'model', 'promptId', 'knowledgeId', 'memoryLibraryId'] },
  prompts: { title: '提示词模板', description: '提示词将作为智能体生成回答时的系统指令。', fields: ['name', 'description', 'content'] },
  knowledge: { title: '知识库', description: '创建知识库后添加文本，图运行时按输入进行文本匹配。', fields: ['name', 'description'] },
  documents: { title: '知识文档', description: '文档用于智能体的本地文本检索。', fields: ['knowledgeId', 'name', 'content'] },
  'memory-libraries': { title: '记忆库', description: '创建记忆库，再按用户标识添加记忆条目。', fields: ['name', 'description'] },
  'memory-entries': { title: '记忆条目', description: '只有用户标识一致的记忆会被加载。', fields: ['libraryId', 'userKey', 'content'] }
}
const labels = {
  name: '名称', description: '描述', provider: '模型服务商', model: '模型名称', promptId: '提示词',
  knowledgeId: '知识库', memoryLibraryId: '记忆库', libraryId: '记忆库', content: '内容', userKey: '用户标识'
}

export default {
  components: { AgentWorkbench },
  props: { type: { type: String, required: true }, readOnly: { type: Boolean, default: false } },
  data() {
    return { active: this.type, rows: [], prompts: [], knowledge: [], libraries: [], modelConfigs: [], editing: false, mounting: null, workbench: null, form: {}, error: '', busy: false }
  },
  computed: {
    def() { return definitions[this.active] },
    // 列表仍分别展示厂商和模型，表单只允许选择完整的租户配置，避免两个字段错配。
    editableFields() {
      return this.def.fields.filter(function (field) { return field !== 'model' && field !== 'provider' })
    },
    selectedModel() {
      if (this.form.provider === 'DEMO') return 'demo'
      for (const item of this.modelConfigs) {
        if (item.provider === this.form.provider && item.model === this.form.model) return String(item.id)
      }
      return 'legacy'
    },
    canDrill() { return this.type === 'knowledge' || this.type === 'memory-libraries' }
  },
  async mounted() { await this.refresh() },
  methods: {
    closeWorkbench() { this.workbench = null; this.refresh() },
    hasPermission,
    label(field) { return labels[field] || field },
    async refresh() {
      this.busy = true
      this.error = ''
      try {
        const values = await Promise.all([
          request('/catalog/' + this.active), hasPermission('tenant.prompts.read') ? request('/catalog/prompts') : Promise.resolve([]), hasPermission('tenant.knowledge.read') ? request('/catalog/knowledge') : Promise.resolve([]),
          hasPermission('tenant.memory.read') ? request('/catalog/memory-libraries') : Promise.resolve([]), hasPermission('tenant.models.read') ? request('/model-configs') : Promise.resolve([])
        ])
        this.rows = values[0]; this.prompts = values[1]; this.knowledge = values[2]; this.libraries = values[3]; this.modelConfigs = values[4].filter(function (item) { return item.ready !== false })
      } catch (error) { this.error = error.message } finally { this.busy = false }
    },
    open(row) {
      this.form = row ? { ...row } : { provider: 'DEEPSEEK', model: 'deepseek-flash', userKey: 'demo-user' }
      if (!row && this.active === 'agents') {
        const first = this.modelConfigs.find(function (item) { return item.provider === 'DEEPSEEK' }) || this.modelConfigs[0]
        this.form.provider = first ? first.provider : 'DEMO'
        this.form.model = first ? first.model : 'local-demo'
      }
      this.editing = true
    },
    async save() {
      this.error = ''
      try {
        const id = this.form.id
        const path = '/catalog/' + this.active + (id ? '/' + id : '')
        const payload = { ...this.form }
        for (const key of ['promptId', 'knowledgeId', 'memoryLibraryId', 'libraryId']) {
          if (payload[key] === '') payload[key] = null
        }
        await request(path, jsonRequest(id ? 'PUT' : 'POST', payload))
        this.editing = false
        await this.refresh()
      } catch (error) { this.error = error.message }
    },
    async remove(row) {
      if (!window.confirm('确定删除这条记录吗？')) return
      try { await request('/catalog/' + this.active + '/' + row.id, { method: 'DELETE' }); await this.refresh() }
      catch (error) { this.error = error.message }
    },
    change(section) { this.active = section; this.editing = false; this.refresh() },
    selectConfiguredModel(event) {
      if (event.target.value === 'demo') {
        this.form.provider = 'DEMO'
        this.form.model = 'local-demo'
        return
      }
      const selected = this.modelConfigs.find(function (item) { return String(item.id) === event.target.value })
      if (selected) { this.form.provider = selected.provider; this.form.model = selected.model }
    },
    async loadTextFile(event) {
      const file = event.target.files[0]
      if (!file) return
      if (file.size > 2 * 1024 * 1024) { this.error = '文本文件不能超过 2 MB'; return }
      this.form.content = await file.text()
      if (!this.form.name) this.form.name = file.name
    },
    display(row, field) {
      const value = row[field]
      const options = field === 'promptId' ? this.prompts : field === 'knowledgeId' ? this.knowledge : (field === 'memoryLibraryId' || field === 'libraryId') ? this.libraries : []
      const found = options.find(function (option) { return option.id === value })
      if (found) return found.name
      return value === null || value === undefined || value === '' ? '—' : value
    }
  }
}
</script>

<template>
  <AgentWorkbench v-if="workbench" :agent="workbench" :read-only="readOnly" @back="closeWorkbench" />
  <template v-else>
  <div class="page-heading"><div><div class="eyebrow">AI 资源管理</div><h1>{{ def.title }}</h1><p>{{ def.description }}</p></div><button v-if="!readOnly" class="primary" @click="open(null)">＋ 创建{{ def.title }}</button></div>
  <div v-if="canDrill" class="tabs">
    <button :class="{ selected: active === type }" @click="change(type)">{{ type === 'knowledge' ? '知识库' : '记忆库' }}</button>
    <button :class="{ selected: active !== type }" @click="change(type === 'knowledge' ? 'documents' : 'memory-entries')">{{ type === 'knowledge' ? '文档' : '记忆条目' }}</button>
  </div>
  <div v-if="error" class="error">{{ error }}</div>
  <section class="card">
    <div class="card-head"><div><h2>{{ def.title }}列表</h2><p>共 {{ rows.length }} 条记录</p></div><button class="subtle" @click="refresh">刷新</button></div>
    <div class="table-wrap"><table><thead><tr><th v-for="field in def.fields" :key="field">{{ label(field) }}</th><th>操作</th></tr></thead>
      <tbody><tr v-for="row in rows" :key="row.id"><td v-for="field in def.fields" :key="field" class="cell">{{ display(row, field) }}</td><td class="actions"><button v-if="active === 'agents'" @click="workbench = row">{{ readOnly ? '查看 / 调试' : '配置' }}</button><button v-if="active === 'agents' && !readOnly && hasPermission('tenant.memory.write')" @click="mounting = row">记忆挂载</button><button v-if="!readOnly" @click="open(row)">编辑</button><button v-if="!readOnly" class="danger-text" @click="remove(row)">删除</button></td></tr></tbody>
    </table><div v-if="!rows.length" class="empty">{{ busy ? '加载中…' : '暂无数据，创建一条记录开始使用' }}</div></div>
  </section>
  <div v-if="editing" class="overlay" @click.self="editing = false">
    <form class="modal" @submit.prevent="save">
      <div class="modal-head"><div><h2>{{ form.id ? '编辑' : '创建' }}{{ def.title }}</h2><p>配置会保存在新项目的独立数据库中</p></div><button type="button" class="close" @click="editing = false">×</button></div>
      <div v-if="active === 'agents'" class="form-field">
        <label for="agent-model">选择已配置模型</label>
        <select id="agent-model" :value="selectedModel" @change="selectConfiguredModel" :disabled="!hasPermission('tenant.models.read')">
          <option v-if="selectedModel === 'legacy'" disabled value="legacy">{{ form.provider }} / {{ form.model }} · 原有绑定</option>
          <option v-for="item in modelConfigs" :key="item.id" :value="String(item.id)">{{ item.name }} · {{ item.provider }} / {{ item.model }} · {{ item.engine === 'SPRING_AI' ? 'Spring AI' : '直连' }}</option>
          <option value="demo">本地演示 · 不调用外部模型</option>
        </select>
        <p v-if="selectedModel === 'legacy'">当前配置暂不可选。可以保留原有绑定，或选择已启用且凭据完整的模型。</p>
        <p v-else-if="selectedModel === 'demo'">仅用于检查对话流程。需要真实生成和工具规划时，请先在模型配置中完善凭据。</p>
      </div>
      <div v-for="field in editableFields" :key="field" class="form-field"><label>{{ label(field) }}</label>
        <select v-if="field === 'promptId'" :disabled="!hasPermission('tenant.prompts.read')" v-model="form[field]"><option :value="null">不使用</option><option v-for="option in prompts" :key="option.id" :value="option.id">{{ option.name }}</option></select>
        <select v-else-if="field === 'knowledgeId'" :disabled="!hasPermission('tenant.knowledge.read')" v-model="form[field]"><option :value="null">请选择</option><option v-for="option in knowledge" :key="option.id" :value="option.id">{{ option.name }}</option></select>
        <select v-else-if="field === 'memoryLibraryId' || field === 'libraryId'" :disabled="!hasPermission('tenant.memory.read')" v-model="form[field]"><option :value="null">请选择</option><option v-for="option in libraries" :key="option.id" :value="option.id">{{ option.name }}</option></select>
        <template v-else-if="field === 'content' || field === 'description'"><textarea v-model="form[field]" :rows="field === 'content' ? 7 : 2" :placeholder="'请输入' + label(field)"></textarea><input v-if="field === 'content' && active === 'documents'" type="file" accept=".txt,.md,text/plain,text/markdown" @change="loadTextFile"><p v-if="field === 'content' && active === 'documents'">支持 TXT、Markdown 文件，最大 2 MB。</p></template>
        <input v-else v-model="form[field]" :placeholder="'请输入' + label(field)">
      </div>
      <div v-if="error" class="error">{{ error }}</div>
      <div class="modal-actions"><button type="button" class="subtle" @click="editing = false">取消</button><button type="submit" class="primary">保存</button></div>
    </form>
  </div>
  <div v-if="mounting" class="overlay" @click.self="mounting = null"><div class="modal"><div class="modal-head"><h2>{{ mounting.name }} · 记忆配置</h2><button type="button" class="close" @click="mounting = null">×</button></div><AgentMemoryMounts :agent-id="mounting.id" :editable="true" /></div></div>
  </template>
</template>
