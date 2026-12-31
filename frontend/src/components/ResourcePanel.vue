<script>
import PageIntro from '../shell/PageIntro.vue'
import { request, jsonRequest } from '../api'
import { FileTextOutlined, PlusOutlined, ReloadOutlined, RobotOutlined } from '@ant-design/icons-vue'
import AgentWorkbench from './AgentWorkbench.vue'
import { hasPermission } from '../permissions'

const definitions = {
  agents: { title: '智能体', description: '配置模型、提示词、知识与记忆，进入智能体后可进行对话调试。', fields: ['name', 'description', 'provider', 'model', 'promptId', 'knowledgeId', 'memoryLibraryId'] },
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
  components: { PageIntro, AgentWorkbench, FileTextOutlined, PlusOutlined, ReloadOutlined, RobotOutlined },
  props: { type: { type: String, required: true }, readOnly: { type: Boolean, default: false } },
  data() {
    return { active: this.type, rows: [], prompts: [], knowledge: [], libraries: [], modelConfigs: [], editing: false, mounting: null, workbench: null, listOffset: 0, form: {}, error: '', busy: false }
  },
  computed: {
    def() { return definitions[this.active] },
    // 名称下展示描述，型号下展示厂商。列表分组不改变编辑表单或接口字段。
    columns() {
      return this.def.fields.filter(function (field) { return field !== 'description' && field !== 'provider' })
    },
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
    // 进入配置从标题处开始，返回时尽量保留用户在长列表中的位置。
    configure(row) {
      this.listOffset = window.scrollY
      this.workbench = row
      window.scrollTo(0, 0)
    },
    async closeWorkbench() {
      this.workbench = null
      await this.$nextTick()
      window.scrollTo(0, this.listOffset)
      this.refresh()
    },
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
  <div class="page-heading">
    <PageIntro :page="active" :title="def.title">{{ def.description }}</PageIntro>
    <button v-if="!readOnly" type="button" class="primary" @click="open(null)">
      <PlusOutlined aria-hidden="true" />创建{{ def.title }}
    </button>
  </div>
  <div v-if="canDrill" class="tabs">
    <button :class="{ selected: active === type }" @click="change(type)">{{ type === 'knowledge' ? '知识库' : '记忆库' }}</button>
    <button :class="{ selected: active !== type }" @click="change(type === 'knowledge' ? 'documents' : 'memory-entries')">{{ type === 'knowledge' ? '文档' : '记忆条目' }}</button>
  </div>
  <div v-if="error" class="error">{{ error }}</div>
  <section class="card catalog" :aria-busy="busy">
    <div class="card-head">
      <h2>{{ def.title }}列表 <span class="badge">{{ rows.length }}</span></h2>
      <button class="subtle" :disabled="busy" @click="refresh"><ReloadOutlined :spin="busy" aria-hidden="true" />刷新</button>
    </div>
    <div v-if="rows.length" class="table-wrap">
      <table>
        <thead><tr>
          <th v-for="field in columns" :key="field">{{ label(field) }}</th>
          <th v-if="active === 'agents' || !readOnly">操作</th>
        </tr></thead>
        <tbody>
          <tr v-for="row in rows" :key="row.id">
            <td v-for="field in columns" :key="field" :data-label="label(field)" :class="'field-' + field">
              <div v-if="field === 'name'" class="catalog-name">
                <span class="catalog-icon" aria-hidden="true"><RobotOutlined v-if="active === 'agents'" /><FileTextOutlined v-else /></span>
                <div>
                  <strong>{{ row.name }}</strong>
                  <small v-if="row.description" :title="row.description">{{ row.description }}</small>
                </div>
              </div>
              <template v-else-if="field === 'model'">
                {{ display(row, field) }}<small>{{ row.provider }}</small>
              </template>
              <span v-else-if="field === 'content'" class="excerpt" :title="row.content">{{ display(row, field) }}</span>
              <template v-else>{{ display(row, field) }}</template>
            </td>
            <td v-if="active === 'agents' || !readOnly" class="actions">
              <button v-if="active === 'agents'" class="configure" @click="configure(row)">{{ readOnly ? '查看 / 调试' : '配置' }}</button>
              <button v-if="active === 'agents' && !readOnly && hasPermission('tenant.memory.write')" @click="mounting = row">记忆挂载</button>
              <button v-if="!readOnly" @click="open(row)">编辑</button>
              <button v-if="!readOnly" class="danger-text" @click="remove(row)">删除</button>
            </td>
          </tr>
        </tbody>
      </table>
    </div>
    <div v-else class="empty" role="status">
      <template v-if="busy">正在加载…</template>
      <template v-else-if="error">暂时无法显示{{ def.title }}，请刷新重试。</template>
      <template v-else>暂无{{ def.title }}<p v-if="!readOnly">点击右上方的“创建{{ def.title }}”添加第一条记录。</p></template>
    </div>
  </section>
  <div v-if="editing" class="overlay" @click.self="editing = false">
    <form class="modal" @submit.prevent="save">
      <div class="modal-head"><div><h2>{{ form.id ? '编辑' : '创建' }}{{ def.title }}</h2><p>{{ def.description }}</p></div><button type="button" class="close" aria-label="关闭" @click="editing = false">×</button></div>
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
      <div v-for="field in editableFields" :key="field" class="form-field"><label :for="'catalog-' + field">{{ label(field) }}</label>
        <select v-if="field === 'promptId'" :disabled="!hasPermission('tenant.prompts.read')" :id="'catalog-' + field" v-model="form[field]"><option :value="null">不使用</option><option v-for="option in prompts" :key="option.id" :value="option.id">{{ option.name }}</option></select>
        <select v-else-if="field === 'knowledgeId'" :disabled="!hasPermission('tenant.knowledge.read')" :id="'catalog-' + field" v-model="form[field]"><option :value="null">请选择</option><option v-for="option in knowledge" :key="option.id" :value="option.id">{{ option.name }}</option></select>
        <select v-else-if="field === 'memoryLibraryId' || field === 'libraryId'" :disabled="!hasPermission('tenant.memory.read')" :id="'catalog-' + field" v-model="form[field]"><option :value="null">请选择</option><option v-for="option in libraries" :key="option.id" :value="option.id">{{ option.name }}</option></select>
        <template v-else-if="field === 'content' || field === 'description'"><textarea :id="'catalog-' + field" v-model="form[field]" :rows="field === 'content' ? 7 : 2" :placeholder="'请输入' + label(field)"></textarea><input v-if="field === 'content' && active === 'documents'" type="file" accept=".txt,.md,text/plain,text/markdown" @change="loadTextFile"><p v-if="field === 'content' && active === 'documents'">支持 TXT、Markdown 文件，最大 2 MB。</p></template>
        <input v-else :id="'catalog-' + field" v-model="form[field]" :placeholder="'请输入' + label(field)">
      </div>
      <div v-if="error" class="error">{{ error }}</div>
      <div class="modal-actions"><button type="button" class="subtle" @click="editing = false">取消</button><button type="submit" class="primary">保存</button></div>
    </form>
  </div>
  <div v-if="mounting" class="overlay" @click.self="mounting = null"><div class="modal"><div class="modal-head"><h2>{{ mounting.name }} · 记忆配置</h2><button type="button" class="close" aria-label="关闭" @click="mounting = null">×</button></div><AgentMemoryMounts :agent-id="mounting.id" :editable="true" /></div></div>
  </template>
</template>

<style scoped>
.catalog h2 { display: flex; align-items: center; }
.catalog td { max-width: 240px; overflow-wrap: anywhere; }
.catalog small { display: block; margin-top: 3px; color: var(--aic-text-muted); font-size: 12px; }
.catalog-name { display: flex; gap: 12px; min-width: 130px; align-items: center; }
.catalog-name strong { font-weight: 600; color: var(--aic-text); }
.catalog-icon { display: grid; place-items: center; width: 38px; height: 38px; flex: none; border-radius: 10px; background: var(--aic-primary-soft); color: var(--aic-primary); font-size: 19px; }
.catalog .actions { max-width: none; }
.catalog .actions .configure { background: var(--aic-primary-soft); padding: 4px 12px; margin-right: 6px; }
.catalog .actions .configure:hover { background: #dbe8ff; }
.catalog .field-content { width: 55%; }
.catalog .catalog-name small, .catalog .excerpt { display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; }
@media (max-width: 1230px) {
  .catalog table, .catalog tbody { display: block; }
  .catalog thead { display: none; }
  .catalog tr { display: grid; gap: 12px; padding: 18px 0; grid-template-columns: repeat(2,minmax(0,1fr)); border-top: 1px solid var(--aic-border-soft); }
  .catalog td { display: block; width: auto; max-width: none; padding: 0; border: none; }
  .catalog td[data-label]:not(.field-name)::before { content: attr(data-label); display: block; color: var(--aic-text-muted); font-size: 12px; margin-bottom: 5px; }
  .catalog .field-name, .catalog .field-content, .catalog .actions { grid-column: 1 / -1; width: 100%; white-space: normal; }
}
</style>
