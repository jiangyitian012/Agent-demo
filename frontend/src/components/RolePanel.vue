<script>
import { request, jsonRequest } from '../api'

/** 角色和菜单、接口授权均以当前身份平面为范围。 */
export default {
  props: { identity: { type: Object, required: true } },
  data() { return { rows: [], catalog: [], form: { name: '', description: '' }, selected: null, codes: [], error: '', notice: '' } },
  computed: {
    canWrite() { return this.identity.permissions.includes(this.identity.subjectTenantId === 0 ? 'platform.roles.write' : 'tenant.roles.write') },
    groups() {
      const result = []
      for (const item of this.catalog) {
        let group = result.find(function (value) { return value.name === item.group })
        if (!group) { group = { name: item.group, items: [] }; result.push(group) }
        group.items.push(item)
      }
      return result
    }
  },
  mounted() { this.refresh() },
  methods: {
    async refresh() { try { const result = await Promise.all([request('/roles'), request('/roles/catalog')]); this.rows = result[0]; this.catalog = result[1] } catch (error) { this.error = error.message } },
    async create() { try { await request('/roles', jsonRequest('POST', this.form)); this.form = { name: '', description: '' }; this.notice = '角色已创建，请配置权限。'; await this.refresh() } catch (error) { this.error = error.message } },
    async edit(row) { const name = window.prompt('角色名称', row.name); if (!name) return; try { await request('/roles/' + row.id, jsonRequest('PUT', { name: name, description: row.description || '' })); await this.refresh() } catch (error) { this.error = error.message } },
    async remove(row) { if (!window.confirm('确认删除该角色？已分配成员的角色不能删除。')) return; try { await request('/roles/' + row.id, { method: 'DELETE' }); await this.refresh() } catch (error) { this.error = error.message } },
    async open(row) { try { const result = await request('/roles/' + row.id + '/permissions'); this.codes = result.codes; this.selected = row; this.error = '' } catch (error) { this.error = error.message } },
    async save() { try { await request('/roles/' + this.selected.id + '/permissions', jsonRequest('PUT', { codes: this.codes })); this.selected = null; this.notice = '权限已保存，现有会话立即生效。' } catch (error) { this.error = error.message } }
  }
}
</script>

<template>
  <div><div class="page-heading"><div><div class="eyebrow">账号与权限</div><h1>角色管理</h1><p>角色只能授予当前账号和租户已拥有的权限；菜单展示与接口授权分别设置。</p></div></div>
    <section v-if="canWrite" class="card box"><h2>创建角色</h2><form class="fields" @submit.prevent="create"><input v-model="form.name" required placeholder="角色名称"><input v-model="form.description" placeholder="角色说明"><button class="primary">创建</button></form></section>
    <section class="card box"><div v-if="error" class="error">{{ error }}</div><div v-if="notice" class="success">{{ notice }}</div><table><thead><tr><th>角色</th><th>说明</th><th>操作</th></tr></thead><tbody><tr v-for="row in rows" :key="row.id"><td>{{ row.name }} <small v-if="row.builtin">（内置）</small></td><td>{{ row.description || '—' }}</td><td><button class="subtle" @click="open(row)">权限</button> <template v-if="canWrite && !row.builtin"><button class="subtle" @click="edit(row)">改名</button> <button class="subtle" @click="remove(row)">删除</button></template></td></tr></tbody></table></section>
    <div v-if="selected" class="overlay" @click.self="selected = null"><div class="modal grant-modal"><h2>{{ selected.name }} · 权限</h2><p>图流程调试同时需要智能体、知识库和记忆库查看权限。维护权限需要对应查看权限。</p><div class="grant-list"><section v-for="group in groups" :key="group.name"><h3>{{ group.name }}</h3><label v-for="item in group.items" :key="item.code"><input v-model="codes" type="checkbox" :value="item.code" :disabled="!canWrite || selected.builtin"> {{ item.label }} <small>{{ item.kind === 'MENU' ? '菜单' : '接口' }}</small></label></section></div><div v-if="error" class="error">{{ error }}</div><div class="modal-actions"><button class="subtle" @click="selected = null">关闭</button><button v-if="canWrite && !selected.builtin" class="primary" @click="save">保存授权</button></div></div></div>
  </div>
</template>

<style scoped>
.box { padding:24px; margin-bottom:18px; }.box h2 { font-size:16px; }.fields { display:flex; gap:10px; }.fields input { max-width:260px; }.grant-modal { max-width:800px; width:90vw; }.grant-list { max-height:55vh; overflow:auto; }.grant-list h3 { font-size:14px; margin:16px 0 8px; }.grant-list label { display:inline-flex; align-items:center; gap:4px; min-width:220px; padding:5px; }.grant-list input { width:auto; }.grant-list small { color:#8291a7; }
</style>
