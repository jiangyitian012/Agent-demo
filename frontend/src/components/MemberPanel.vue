<script>
import PageIntro from '../shell/PageIntro.vue'
import { request, jsonRequest } from '../api'

/** 租户管理员只可维护本租户普通成员。 */
export default {
  components: { PageIntro },
  props: { identity: { type: Object, required: true } },
  data() { return { rows: [], form: { username: '', password: '', role: 'TENANT_MEMBER' }, resetUser: null, resetValue: '', error: '', notice: '', roleUser: null, roleRows: [], roleIds: [] } },
  computed: {
    isPlatformWorkspace() { return this.identity.subjectTenantId === 0 },
    canWrite() { return this.identity.permissions.includes(this.isPlatformWorkspace ? 'platform.members.write' : 'tenant.members.write') },
    canReadRoles() { return this.identity.permissions.includes(this.isPlatformWorkspace ? 'platform.roles.read' : 'tenant.roles.read') }
  },
  mounted() { if (this.isPlatformWorkspace) this.form.role = 'PLATFORM_MEMBER'; this.refresh() },
  methods: {
    async refresh() { try { this.rows = await request('/members') } catch (error) { this.error = error.message } },
    async create() {
      this.error = ''; this.notice = ''
      try { await request('/members', jsonRequest('POST', this.form)); this.form.username = ''; this.form.password = ''; this.notice = '成员已创建，首次登录需修改密码。'; await this.refresh() }
      catch (error) { this.error = error.message }
    },
    async toggle(row) {
      if (row.enabled && !window.confirm('停用后该账号的现有会话立即失效。确认停用？')) return
      try { await request('/members/' + row.id + '/status', jsonRequest('PUT', { enabled: !row.enabled })); await this.refresh() }
      catch (error) { this.error = error.message }
    },
    openReset(row) { this.resetUser = row; this.resetValue = ''; this.error = '' },
    async reset() {
      try { await request('/members/' + this.resetUser.id + '/password', jsonRequest('POST', { password: this.resetValue })); this.resetUser = null; this.resetValue = ''; this.notice = '密码已重置，原会话已失效。'; await this.refresh() }
      catch (error) { this.error = error.message }
    },
    async openRoles(row) { try { const data = await Promise.all([request('/roles'), request('/members/' + row.id + '/roles')]); this.roleRows = data[0]; this.roleIds = data[1]; this.roleUser = row; this.error = '' } catch (error) { this.error = error.message } },
    async saveRoles() { try { await request('/members/' + this.roleUser.id + '/roles', jsonRequest('PUT', { roleIds: this.roleIds })); this.roleUser = null; this.notice = '成员角色已更新，现有会话立即生效。' } catch (error) { this.error = error.message } },
    canManage(row) { return this.canWrite && row.id !== this.identity.userId && row.role === (this.isPlatformWorkspace ? 'PLATFORM_MEMBER' : 'TENANT_MEMBER') },
    roleName(role) { return { PLATFORM_ADMIN: '平台管理员', PLATFORM_MEMBER: '平台成员', TENANT_ADMIN: '租户管理员', TENANT_MEMBER: '租户成员' }[role] || role }
  }
}
</script>

<template>
  <div class="management"><div class="page-heading"><PageIntro page="members" title="成员管理">管理“{{ identity.workspaceName }}”的成员账号、登录状态和角色。</PageIntro></div>
    <section v-if="canWrite" class="card member-card"><h2>新增成员</h2><p>新成员默认没有授权，请创建后为其分配角色。</p>
      <form class="fields" @submit.prevent="create">
        <label>账号<input v-model="form.username" required placeholder="输入成员账号"></label>
        <label>初始密码<input v-model="form.password" required minlength="12" type="password" autocomplete="new-password" placeholder="至少 12 个字符"></label>
        <button class="primary">创建成员</button>
      </form></section>
    <section class="card member-card"><div v-if="error && !roleUser && !resetUser" class="error">{{ error }}</div><div v-if="notice" class="success">{{ notice }}</div><h2>账号列表 <span class="badge">{{ rows.length }}</span></h2><div class="table-wrap"><table><thead><tr><th>账号</th><th>类型</th><th>状态</th><th>操作</th></tr></thead><tbody><tr v-for="row in rows" :key="row.id"><td>{{ row.username }}</td><td>{{ roleName(row.role) }}</td><td><span class="record-state" :class="{ enabled: row.enabled }">{{ row.enabled ? '启用' : '停用' }}</span></td><td><template v-if="canManage(row)"><button v-if="canReadRoles" class="subtle" @click="openRoles(row)">分配角色</button> <button class="subtle" @click="toggle(row)">{{ row.enabled ? '停用' : '启用' }}</button> <button class="subtle" @click="openReset(row)">重置密码</button></template><span v-else class="muted">{{ row.id === identity.userId ? '当前账号' : '—' }}</span></td></tr></tbody></table><div v-if="!rows.length && !error" class="empty compact">当前工作区暂无成员</div></div></section>
    <div v-if="roleUser" class="overlay" @click.self="roleUser = null"><div class="modal"><h2>为 {{ roleUser.username }} 分配角色</h2><p>只能分配当前账号拥有全部权限的角色。</p><div v-if="!roleRows.length" class="empty compact">暂无可分配的角色</div><label v-for="row in roleRows" :key="row.id" class="role-option"><input v-model="roleIds" type="checkbox" :value="row.id"> {{ row.name }}</label><div v-if="error" class="error">{{ error }}</div><div class="modal-actions"><button class="subtle" @click="roleUser = null">取消</button><button class="primary" @click="saveRoles">保存</button></div></div></div>
    <div v-if="resetUser" class="overlay" @click.self="resetUser = null"><form class="modal" @submit.prevent="reset"><h2>重置 {{ resetUser.username }} 的密码</h2><p>成员下次登录时必须修改密码，原会话会立即失效。</p><input v-model="resetValue" type="password" minlength="12" required autocomplete="new-password" placeholder="新初始密码，至少 12 个字符"><div v-if="error" class="error">{{ error }}</div><div class="modal-actions"><button type="button" class="subtle" @click="resetUser = null">取消</button><button class="primary">确认重置</button></div></form></div>
  </div>
</template>

<style scoped>
.role-option { display: flex; align-items: center; gap: 10px; padding: 11px 12px; margin-top: 8px; border-radius: 7px; background: var(--aic-surface-muted); cursor: pointer; }
</style>
