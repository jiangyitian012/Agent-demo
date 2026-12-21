<script>
import { request, jsonRequest } from '../api'

/** 平台维护已注册的权限，不允许前端创建任意接口映射。 */
export default {
  props: { identity: { type: Object, required: true } },
  data() { return { rows: [], error: '', notice: '' } },
  computed: { canWrite() { return this.identity.permissions.includes('platform.permissions.write') } },
  mounted() { this.refresh() },
  methods: {
    async refresh() { try { this.rows = await request('/platform/permissions') } catch (error) { this.error = error.message } },
    async edit(row) { const label = window.prompt('权限名称', row.label); if (!label) return; await this.update(row, label, row.enabled) },
    async toggle(row) { if (!window.confirm('修改后所有相关账号立即生效，确认继续？')) return; await this.update(row, row.label, !row.enabled) },
    async update(row, label, enabled) { try { await request('/platform/permissions/' + encodeURIComponent(row.code), jsonRequest('PUT', { label: label, enabled: enabled })); this.notice = '权限目录已更新。'; await this.refresh() } catch (error) { this.error = error.message } }
  }
}
</script>

<template><div><div class="page-heading"><div><div class="eyebrow">平台管理</div><h1>权限目录</h1><p>目录登记系统支持的菜单与接口；租户授权上限在租户管理中设置。</p></div></div><section class="card box"><div v-if="error" class="error">{{ error }}</div><div v-if="notice" class="success">{{ notice }}</div><div class="table-wrap"><table><thead><tr><th>范围</th><th>分组</th><th>名称</th><th>编码</th><th>类型</th><th>状态</th><th>操作</th></tr></thead><tbody><tr v-for="row in rows" :key="row.code"><td>{{ row.plane === 'PLATFORM' ? '平台' : '租户' }}</td><td>{{ row.group }}</td><td>{{ row.label }}</td><td>{{ row.code }}</td><td>{{ row.kind === 'MENU' ? '菜单' : '接口' }}</td><td>{{ row.enabled ? '启用' : '停用' }}</td><td v-if="canWrite"><button class="subtle" @click="edit(row)">改名</button> <button class="subtle" @click="toggle(row)">{{ row.enabled ? '停用' : '启用' }}</button></td><td v-else>—</td></tr></tbody></table></div></section></div></template>
<style scoped>.box { padding:24px; }</style>
