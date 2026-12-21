<script>
import { request, jsonRequest } from '../api'

/** 凭据默认不具备技能权限，由租户管理人员单独授权。 */
export default {
  props: { keys: { type: Array, required: true }, editable: { type: Boolean, default: false } },
  data() { return { keyId: '', rows: [], error: '', notice: '' } },
  computed: { activeKeys() { return this.keys.filter(function (item) { return item.enabled }) } },
  methods: {
    async load() {
      this.rows = []; this.notice = ''; if (!this.keyId) return
      try { this.rows = await request('/access-keys/' + this.keyId + '/skills'); this.error = '' }
      catch (error) { this.error = error.message }
    },
    async save() {
      try {
        const ids = this.rows.filter(function (item) { return item.granted }).map(function (item) { return item.skillId })
        await request('/access-keys/' + this.keyId + '/skills', jsonRequest('PUT', { skillIds: ids })); this.notice = '技能授权已保存。'
      } catch (error) { this.error = error.message }
    }
  }
}
</script>

<template>
  <div class="access-skills"><h3>第三方技能授权</h3><p>凭据默认不能调用技能。先在对应智能体中挂载技能，再选择允许此凭据使用的技能。</p><p v-if="error" class="error">{{ error }}</p><p v-if="notice" class="hint">{{ notice }}</p>
    <label>接入凭据 <select v-model="keyId" @change="load"><option value="">请选择</option><option v-for="key in activeKeys" :key="key.id" :value="key.id">{{ key.name }} · 智能体 {{ key.agentId }}</option></select></label>
    <div v-for="row in rows" :key="row.skillId" class="grant-row"><label><input v-model="row.granted" type="checkbox" :disabled="!editable"> {{ row.skillName }} · {{ row.versionNo }}</label></div><p v-if="keyId && !rows.length">该智能体尚未挂载技能。</p><button v-if="editable && keyId" class="primary" @click="save">保存技能授权</button>
  </div>
</template>

<style scoped>
.access-skills{margin:24px 0;padding:18px;background:#f6f9ff;border:1px solid #dce7f8;border-radius:8px}.access-skills p{color:#71839a;font-size:13px}.access-skills select{width:auto;min-width:240px;margin-left:8px}.grant-row{padding:8px 0}.access-skills button{margin-top:8px}
</style>
