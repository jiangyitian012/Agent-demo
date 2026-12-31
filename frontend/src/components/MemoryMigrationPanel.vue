<script>
import PageIntro from '../shell/PageIntro.vue'
import { request, jsonRequest } from '../api'

/** 平台管理员逐项核对原始记忆和目标实体；源记录不删除。 */
export default {
  components: { PageIntro },
  data() {
    return { rows: [], total: 0, page: 1, size: 20, tenants: [], libraries: [], keys: [], selected: null,
      form: { sourceEntryId: null, targetTenantId: '', targetLibraryId: '', targetRuleId: '', accessKeyId: '', externalId: '', fingerprint: '' },
      previewResult: null, error: '', notice: '', busy: false }
  },
  computed: {
    library() { return this.libraries.find(function (item) { return item.id === Number(this.form.targetLibraryId) }, this) },
    availableRules() {
      if (!this.library || !this.selected) return []
      const source = this.selected
      return this.library.rules.filter(function (rule) {
        if (rule.type !== source.ruleType) return false
        if (source.type !== 'PROFILE') return true
        return rule.fields.some(function (field) { return field.code === source.fieldCode })
      })
    }
  },
  async mounted() {
    try { this.tenants = (await request('/platform/tenants')).filter(function (item) { return item.enabled }); await this.load() }
    catch (error) { this.error = error.message }
  },
  methods: {
    async load() {
      try { const result = await request('/platform/memory-migrations/legacy?page=' + this.page + '&pageSize=' + this.size); this.rows = result.list; this.total = result.total }
      catch (error) { this.error = error.message }
    },
    choose(row) {
      this.selected = row; this.form = { sourceEntryId: row.entryId, targetTenantId: '', targetLibraryId: '', targetRuleId: '', accessKeyId: '', externalId: '', fingerprint: '' }
      this.libraries = []; this.keys = []; this.previewResult = null; this.error = ''; this.notice = ''
    },
    async loadTargets() {
      this.previewResult = null; this.form.targetLibraryId = ''; this.form.targetRuleId = ''; this.form.accessKeyId = ''
      this.libraries = []; this.keys = []
      if (!this.form.targetTenantId) return
      try { const result = await request('/platform/memory-migrations/targets?tenantId=' + this.form.targetTenantId); this.libraries = result.libraries; this.keys = result.keys }
      catch (error) { this.error = error.message }
    },
    changed() { this.previewResult = null; this.form.fingerprint = '' },
    async preview() {
      this.error = ''; this.notice = ''; this.busy = true
      try { this.previewResult = await request('/platform/memory-migrations/preview', jsonRequest('POST', this.form)); this.form.fingerprint = this.previewResult.fingerprint }
      catch (error) { this.error = error.message } finally { this.busy = false }
    },
    async migrate() {
      if (!this.previewResult || this.previewResult.alreadyMigrated) return
      const p = this.previewResult
      if (!window.confirm('确认将该记忆复制到“' + p.targetTenant + ' / ' + p.targetLibrary + '”的实体“' + p.targetEntity + '”？原记录会保留。')) return
      this.error = ''; this.busy = true
      try { await request('/platform/memory-migrations', jsonRequest('POST', this.form)); this.notice = '迁移完成；原记录和变更历史已保留。'; this.previewResult = null; await this.load() }
      catch (error) { this.error = error.message } finally { this.busy = false }
    },
    async turn(delta) { this.page += delta; await this.load() }
  }
}
</script>

<template>
  <div class="management"><div class="page-heading"><PageIntro page="migration" title="历史记忆归属">原始记忆位于 aiLanggraph。请逐项核对目标租户、接入凭据和实体后再迁移。</PageIntro></div>
    <div v-if="error" class="error">{{ error }}</div><div v-if="notice" class="success">{{ notice }}</div>
    <section class="card migration-card"><h2>待核对的原始记忆</h2><p>迁移会复制记忆和历史，原记录保留。目标智能体需先挂载目标记忆库和对应规则。</p>
      <div class="table-wrap"><table><thead><tr><th>记忆库</th><th>原实体 ID</th><th>类型 / 状态</th><th>内容</th><th>操作</th></tr></thead><tbody>
        <tr v-for="row in rows" :key="row.entryId"><td>{{ row.libraryName }}</td><td>{{ row.sourceEntity }}</td><td>{{ row.type }} / {{ row.status }}</td><td>{{ row.content }}</td><td><button class="subtle" @click="choose(row)">核对迁移</button></td></tr>
      </tbody></table><div v-if="!rows.length && !error" class="empty compact">暂无待核对的历史记忆</div></div><div class="paging"><span>共 {{ total }} 条</span><button class="subtle" :disabled="page <= 1" @click="turn(-1)">上一页</button><span>{{ page }}</span><button class="subtle" :disabled="page * size >= total" @click="turn(1)">下一页</button></div>
    </section>
    <section v-if="selected" class="card migration-card"><h2>核对目标</h2><p>来源：{{ selected.libraryName }} / {{ selected.sourceEntity }} · {{ selected.ruleName }} · {{ selected.content }}</p>
      <form class="migration-form" @submit.prevent="preview">
        <label>目标租户<select v-model.number="form.targetTenantId" required @change="loadTargets"><option value="">请选择</option><option v-for="item in tenants" :key="item.id" :value="item.id">{{ item.name }}</option></select></label>
        <label>目标记忆库<select v-model.number="form.targetLibraryId" required @change="form.targetRuleId = ''; changed()"><option value="">请选择</option><option v-for="item in libraries" :key="item.id" :value="item.id">{{ item.name }}</option></select></label>
        <label>目标规则<select v-model.number="form.targetRuleId" required @change="changed"><option value="">请选择与原规则匹配的规则</option><option v-for="item in availableRules" :key="item.id" :value="item.id">{{ item.name }} · {{ item.type }}</option></select></label>
        <label>目标接入凭据<select v-model.number="form.accessKeyId" required @change="changed"><option value="">请选择</option><option v-for="item in keys" :key="item.id" :value="item.id">{{ item.name }} · {{ item.agentName }}</option></select></label>
        <label>目标实体 ID<input v-model="form.externalId" required maxlength="120" placeholder="第三方实际使用的 userId 或实体 ID" @input="changed"></label>
        <button class="primary" :disabled="busy">预览迁移</button>
      </form>
      <div v-if="previewResult" class="preview"><strong>请再次确认</strong><p>{{ previewResult.sourceLibrary }} / {{ previewResult.sourceEntity }} → {{ previewResult.targetTenant }} / {{ previewResult.targetLibrary }} / {{ previewResult.targetAccess }} / <code>{{ JSON.stringify(previewResult.targetEntity) }}</code></p><p>内容：{{ previewResult.content }}；历史变更 {{ previewResult.historyCount }} 条。</p><p v-if="previewResult.alreadyMigrated">该记忆已迁移到此目标。</p><button v-else class="primary" :disabled="busy" @click="migrate">确认迁移</button></div>
    </section>
  </div>
</template>

<style scoped>
.migration-card p { color:#60738b; line-height:1.7; }.paging { display:flex; flex-wrap:wrap; justify-content:flex-end; align-items:center; gap:12px; margin-top:16px; }.migration-form { display:grid; grid-template-columns:repeat(2,minmax(180px,1fr)); gap:14px; max-width:900px; }.migration-form label { font-size:13px; }.migration-form input,.migration-form select { margin-top:6px; }.migration-form button { align-self:end; }.preview { margin-top:22px; padding:18px; border:1px solid #b7d2ff; border-radius:8px; background:#f4f8ff; }@media(max-width:800px){.migration-form { grid-template-columns:1fr; }}
</style>
