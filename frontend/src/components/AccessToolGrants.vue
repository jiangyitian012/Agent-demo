<script>
import { request, jsonRequest } from '../api'

/** 授权针对单个凭据和挂载主键。切换凭据时丢弃上次选中项，防止跨身份误授权。 */
export default {
  props: { keys: { type: Array, required: true }, editable: Boolean },
  data() { return { keyId: '', snapshot: null, ids: [], busy: false, error: '', notice: '' } },
  computed: {
    active() { return this.keys.filter(function (row) { return row.enabled }) },
    key() { return this.active.find(function (row) { return row.id === this.keyId }, this) }
  },
  watch: {
    keys() { if (this.keyId && !this.key) this.reset() }
  },
  methods: {
    reset() {
      this.keyId = ''
      this.snapshot = null
      this.ids = []
      this.error = ''
      this.notice = ''
    },
    accept(row) {
      this.snapshot = row
      this.ids = row.items.filter(function (item) { return item.granted && item.enabled }).map(function (item) { return item.id })
    },
    async load() {
      this.snapshot = null
      this.ids = []
      this.notice = ''
      this.error = ''
      const id = this.keyId
      if (!this.key) return
      this.busy = true
      try {
        const result = await request('/access-keys/' + id + '/tools')
        if (id === this.keyId) this.accept(result)
      } catch (error) { this.error = error.message }
      finally { this.busy = false }
    },
    async save() {
      const id = this.keyId
      if (!this.key || !this.snapshot || this.busy) return
      if (!window.confirm('将“' + this.key.name + '”的工具授权替换为当前选择的 ' + this.ids.length + ' 项，确认继续？')) return
      this.busy = true
      this.error = ''
      this.notice = ''
      try {
        const payload = { version: this.snapshot.version, pluginIds: this.ids }
        const data = await request('/access-keys/' + id + '/tools', jsonRequest('PUT', payload))
        if (id === this.keyId) {
          this.accept(data)
          this.notice = '授权已保存。请使用新会话验证权限。'
        }
      } catch (error) { this.error = error.message }
      finally { this.busy = false }
    }
  }
}
</script>

<template>
  <div class="access-tools">
    <h3>第三方工具授权</h3>
    <p>新凭据默认没有外部工具权限。共享记忆空间的凭据也要分别选择工具。保存空列表可撤销全部授权。</p>
    <label>接入凭据 <select aria-label="选择工具授权凭据" v-model="keyId" :disabled="busy" @change="load">
      <option value="">请选择</option><option v-for="item in active" :key="item.id" :value="item.id">{{ item.name }} · 智能体 {{ item.agentId }}</option>
    </select></label>
    <button v-if="key" :disabled="busy" class="subtle" @click="load">刷新授权</button>
    <p v-if="error" role="alert" class="error">{{ error }}</p><p v-if="notice" role="status" class="success">{{ notice }}</p>
    <template v-if="snapshot && key">
      <p v-if="!snapshot.items.length">该智能体尚未挂载工具。</p>
      <label class="grant-row" v-for="item in snapshot.items" :key="item.id">
        <input v-model="ids" :value="item.id" type="checkbox" :disabled="!editable || !item.enabled || busy">
        <span>{{ item.name }} · {{ item.toolId }} · {{ item.serverName || '独立工具' }}
          <small>{{ item.description }}</small>
          <small v-if="!item.enabled">{{ item.reason }}{{ item.granted ? '，保存后将移除本项旧授权' : '' }}</small>
        </span>
      </label>
      <button v-if="editable && snapshot.items.length" :disabled="busy" class="primary" @click="save">保存工具授权（{{ ids.length }}）</button>
    </template>
  </div>
</template>

<style scoped>
.access-tools{margin:24px 0;padding:18px;background:#f6f9ff;border:1px solid #dce7f8;border-radius:8px}.access-tools p{font-size:13px}.access-tools select{width:min(300px,100%);margin:8px}.grant-row{display:flex;gap:9px;align-items:flex-start;padding:10px 0;color:#214166;overflow-wrap:anywhere}.grant-row small{display:block;color:#657c96;line-height:1.6}.grant-row input{width:16px;height:16px;flex:none;accent-color:#1d4ed8}.access-tools button{margin-top:8px}
</style>
