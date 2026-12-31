<script>
import PageIntro from '../shell/PageIntro.vue'
import { request, jsonRequest } from '../api'

/** 平台管理租户状态，停用不删除原有业务数据。 */
export default {
  components: { PageIntro },
  props: { identity: { type: Object, required: true } },
  data() { return { rows: [], form: { code: '', name: '', adminUsername: '', adminPassword: '' }, error: '', notice: '', busy: false, selected: null, mode: '', admins: [], admin: { username: '', password: '' }, reset: null, password: '', catalog: [], codes: [] } },
  mounted() { this.refresh() },
  methods: {
    allowed(code) { return this.identity.permissions.includes(code) },
    async refresh() { try { this.rows = await request('/platform/tenants') } catch (error) { this.error = error.message } },
    async create() {
      this.error = ''; this.notice = ''; this.busy = true
      try { await request('/platform/tenants', jsonRequest('POST', this.form)); this.form = { code: '', name: '', adminUsername: '', adminPassword: '' }; this.notice = '租户已创建，初始管理员首次登录需修改密码。'; await this.refresh() }
      catch (error) { this.error = error.message } finally { this.busy = false }
    },
    async openAdmins(row) { this.selected = row; this.mode = 'admins'; this.reset = null; this.error = ''; await this.refreshAdmins() },
    async refreshAdmins() { try { this.admins = await request('/platform/tenants/' + this.selected.id + '/admins') } catch (error) { this.error = error.message } },
    async createAdmin() { try { await request('/platform/tenants/' + this.selected.id + '/admins', jsonRequest('POST', this.admin)); this.admin = { username: '', password: '' }; this.notice = '管理员已创建，首次登录需修改密码。'; await this.refreshAdmins() } catch (error) { this.error = error.message } },
    async toggleAdmin(row) { if (row.enabled && !window.confirm('停用后管理员会话立即失效，确认？')) return; try { await request('/platform/tenants/' + this.selected.id + '/admins/' + row.id + '/status', jsonRequest('PUT', { enabled: !row.enabled })); await this.refreshAdmins() } catch (error) { this.error = error.message } },
    async resetPassword() { try { await request('/platform/tenants/' + this.selected.id + '/admins/' + this.reset.id + '/password', jsonRequest('POST', { password: this.password })); this.reset = null; this.password = ''; this.notice = '密码已重置，首次登录需修改密码。' } catch (error) { this.error = error.message } },
    async openGrants(row) { try { const value = await request('/platform/tenants/' + row.id + '/permissions'); this.catalog = value.catalog; this.codes = value.codes.filter(function (code) { return value.catalog.some(function (item) { return item.code === code }) }); this.selected = row; this.mode = 'grants'; this.error = '' } catch (error) { this.error = error.message } },
    async saveGrants() { try { await request('/platform/tenants/' + this.selected.id + '/permissions', jsonRequest('PUT', { codes: this.codes })); this.selected = null; this.notice = '租户授权已更新。' } catch (error) { this.error = error.message } },
    async toggle(row) {
      if (row.enabled && !window.confirm('停用后该租户账号与第三方凭据均无法使用，数据保留。确认停用？')) return
      try { await request('/platform/tenants/' + row.id + '/status', jsonRequest('PUT', { enabled: !row.enabled })); await this.refresh() }
      catch (error) { this.error = error.message }
    }
  }
}
</script>

<template>
  <div class="management"><div class="page-heading"><PageIntro page="tenants" title="租户管理">独立管理租户及其初始管理员，停用租户不会删除数据。</PageIntro></div>
    <section v-if="allowed('platform.tenants.write')" class="card tenant-card"><h2>创建租户</h2>
      <form class="fields tenant-create" @submit.prevent="create">
        <label>租户名称<input v-model="form.name" required placeholder="输入租户名称"></label>
        <label>租户编码<input v-model="form.code" required placeholder="例如 acme"></label>
        <label>初始管理员账号<input v-model="form.adminUsername" required placeholder="输入管理员账号"></label>
        <label>初始密码<input v-model="form.adminPassword" required minlength="12" type="password" autocomplete="new-password" placeholder="至少 12 个字符"></label>
        <button class="primary" :disabled="busy">创建租户</button>
      </form></section>
    <section class="card tenant-card"><div v-if="error && !selected" class="error">{{ error }}</div><div v-if="notice" class="success">{{ notice }}</div><h2>租户列表 <span class="badge">{{ rows.length }}</span></h2><div class="table-wrap"><table><thead><tr><th>租户名称</th><th>编码</th><th>状态</th><th>操作</th></tr></thead><tbody><tr v-for="row in rows" :key="row.id"><td>{{ row.name }}</td><td>{{ row.code }}</td><td><span class="record-state" :class="{ enabled: row.enabled }">{{ row.enabled ? '启用' : '停用' }}</span></td><td><button v-if="allowed('platform.tenants.admin')" class="subtle" @click="openAdmins(row)">管理员</button> <button v-if="allowed('platform.tenants.grant')" class="subtle" @click="openGrants(row)">权限上限</button> <button v-if="allowed('platform.tenants.write')" class="subtle" @click="toggle(row)">{{ row.enabled ? '停用' : '启用' }}</button></td></tr></tbody></table><div v-if="!rows.length && !error" class="empty compact">尚未创建租户</div></div></section>
    <div v-if="selected" class="overlay" @click.self="selected = null"><div class="modal dialog"><h2>{{ selected.name }} · {{ mode === 'admins' ? '管理员' : '权限上限' }}</h2><div v-if="error" class="error">{{ error }}</div><template v-if="mode === 'admins'"><form class="fields" @submit.prevent="createAdmin"><input v-model="admin.username" required placeholder="管理员账号"><input v-model="admin.password" required minlength="12" type="password" autocomplete="new-password" placeholder="初始密码，至少 12 个字符"><button class="primary">添加管理员</button></form><div class="table-wrap"><table><thead><tr><th>账号</th><th>状态</th><th>操作</th></tr></thead><tbody><tr v-for="row in admins" :key="row.id"><td>{{ row.username }}</td><td><span class="record-state" :class="{ enabled: row.enabled }">{{ row.enabled ? '启用' : '停用' }}</span></td><td><button class="subtle" @click="toggleAdmin(row)">{{ row.enabled ? '停用' : '启用' }}</button> <button class="subtle" @click="reset = row; password = ''">重置密码</button></td></tr></tbody></table></div><form v-if="reset" class="fields" @submit.prevent="resetPassword"><span>重置 {{ reset.username }}</span><input v-model="password" type="password" minlength="12" required placeholder="新的初始密码"><button class="primary">确认</button><button type="button" class="subtle" @click="reset = null">取消</button></form></template><template v-else><p>该租户可用权限的上限；图调试需要智能体、知识和记忆查看权限。</p><div class="grant-list grant-options"><label v-for="item in catalog" :key="item.code"><input v-model="codes" type="checkbox" :value="item.code"> {{ item.group }} / {{ item.label }} <small>{{ item.kind === 'MENU' ? '菜单' : '接口' }}</small></label></div></template><div class="modal-actions"><button class="subtle" @click="selected = null">关闭</button><button v-if="mode === 'grants'" class="primary" @click="saveGrants">保存授权</button></div></div></div>
  </div>
</template>

<style scoped>
.dialog { width: min(900px, 100%); }
.dialog .fields input { flex: 1 1 176px; }
</style>
