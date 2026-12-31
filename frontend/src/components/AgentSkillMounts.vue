<script>
import { request, jsonRequest } from '../api'

/** 智能体只使用明确挂载、已发布的技能版本。 */
export default {
  props: { agentId: { type: Number, required: true }, editable: { type: Boolean, default: false } },
  data() { return { rows: [], skills: [], versions: [], editing: null, error: '' } },
  async mounted() { await this.refresh() },
  methods: {
    async refresh() {
      try { const data = await Promise.all([request('/agents/' + this.agentId + '/skills'), request('/skills')]); this.rows = data[0]; this.skills = data[1]; this.error = '' }
      catch (error) { this.error = error.message }
    },
    async edit(row) {
      this.editing = row ? Object.assign({}, row) : { skillId: '', versionId: '', triggerMode: 'AUTO', priority: 100, enabled: true }
      if (this.editing.skillId) await this.loadVersions()
      else this.versions = []
    },
    async loadVersions() {
      if (!this.editing.skillId) { this.versions = []; return }
      try {
        const list = await request('/skills/' + this.editing.skillId + '/versions')
        this.versions = list.filter(function (item) { return item.status === 'PUBLISHED' })
        if (!this.versions.some(function (item) { return item.id === Number(this.editing.versionId) }, this)) this.editing.versionId = ''
      } catch (error) { this.error = error.message }
    },
    async save() {
      try {
        const item = this.editing; const path = '/agents/' + this.agentId + '/skills' + (item.id ? '/' + item.id : '')
        await request(path, jsonRequest(item.id ? 'PUT' : 'POST', { skillId: Number(item.skillId), versionId: Number(item.versionId), triggerMode: item.triggerMode, priority: Number(item.priority), enabled: item.enabled }))
        this.editing = null; await this.refresh()
      } catch (error) { this.error = error.message }
    },
    async remove(row) {
      try { await request('/agents/' + this.agentId + '/skills/' + row.id, { method: 'DELETE' }); await this.refresh() }
      catch (error) { this.error = error.message }
    }
  }
}
</script>

<template>
  <div class="skill-mounts"><p class="hint">选择已发布版本；第三方还需要在接入凭据中单独授权技能。</p><p v-if="error" class="error">{{ error }}</p>
    <div v-for="row in rows" :key="row.id" class="mount-row"><div><strong>{{ row.skillName }}</strong><small>{{ row.skillCode }} · {{ row.versionNo }} · {{ row.triggerMode === 'AUTO' ? '自动发现' : '仅显式指定' }} · {{ row.enabled ? '启用' : '停用' }} <span v-if="row.versionStatus !== 'PUBLISHED'">· 版本已下线</span></small></div><div v-if="editable"><button class="subtle" type="button" @click="edit(row)">编辑</button><button class="subtle danger-text" type="button" @click="remove(row)">移除</button></div></div>
    <p v-if="!rows.length" class="hint">尚未挂载技能。</p><button v-if="editable && !editing" class="subtle" type="button" @click="edit(null)">＋ 挂载技能</button>
    <div v-if="editing && editable" class="mount-editor"><label>技能<select v-model="editing.skillId" :disabled="Boolean(editing.id)" @change="loadVersions"><option value="">请选择</option><option v-for="item in skills" :key="item.id" :value="item.id">{{ item.name }} · {{ item.code }}</option></select></label>
      <label>已发布版本<select v-model="editing.versionId"><option value="">请选择</option><option v-for="item in versions" :key="item.id" :value="item.id">{{ item.versionNo }}</option></select></label>
      <label>触发方式<select v-model="editing.triggerMode"><option value="AUTO">自动发现</option><option value="EXPLICIT">仅显式指定</option></select></label><label>优先级<input v-model.number="editing.priority" type="number" min="0" max="10000"></label><label><input v-model="editing.enabled" type="checkbox"> 启用</label>
      <div><button class="subtle" type="button" @click="editing = null">取消</button><button type="button" class="primary" @click="save">保存挂载</button></div></div>
  </div>
</template>

<style scoped>
.skill-mounts > button { margin-top: 12px; }
.skill-mounts .hint { font-size: 13px; line-height: 1.7; }
.skill-mounts input[type=checkbox] { width: auto; }
.mount-row { flex-wrap: wrap; align-items: center; }
.mount-row > div + div { display: flex; gap: 8px; }
.mount-row .danger-text { color: var(--aic-danger); }
.mount-row{display:flex;justify-content:space-between;gap:12px;padding:10px 0;border-bottom:1px solid #edf1f7}.mount-row small{display:block;color:#71839a;margin-top:4px}.mount-editor{padding:14px;margin-top:12px;border:1px solid #dce7f5;border-radius:8px;background:#f8faff}.mount-editor label{display:block;margin:10px 0;color:#536882}.mount-editor select,.mount-editor input:not([type=checkbox]){display:block;width:100%;margin-top:5px}.mount-editor button{margin-right:8px}
</style>
