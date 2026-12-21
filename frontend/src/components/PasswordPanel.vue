<script>
import { request, jsonRequest } from '../api'

/** 初始密码必须修改；修改后使旧会话全部失效。 */
export default {
  emits: ['changed', 'cancel'],
  props: { required: { type: Boolean, default: false } },
  data() { return { oldPassword: '', newPassword: '', confirmPassword: '', error: '', busy: false } },
  methods: {
    async submit() {
      if (this.newPassword !== this.confirmPassword) { this.error = '两次输入的新密码不一致'; return }
      this.busy = true; this.error = ''
      try {
        await request('/auth/password', jsonRequest('POST', { oldPassword: this.oldPassword, newPassword: this.newPassword }))
        this.oldPassword = ''; this.newPassword = ''; this.confirmPassword = ''; this.$emit('changed')
      } catch (error) { this.error = error.message }
      finally { this.busy = false }
    }
  }
}
</script>

<template>
  <div class="password-screen"><section class="card password-card">
    <h1>修改登录密码</h1><p>{{ required ? '首次登录必须设置新密码。' : '修改后需要重新登录。' }}密码至少 12 个字符。</p>
    <form @submit.prevent="submit"><label>当前密码<input v-model="oldPassword" type="password" required autocomplete="current-password"></label>
      <label>新密码<input v-model="newPassword" type="password" required minlength="12" autocomplete="new-password"></label>
      <label>确认新密码<input v-model="confirmPassword" type="password" required minlength="12" autocomplete="new-password"></label>
      <div v-if="error" class="error">{{ error }}</div><div class="buttons"><button class="primary" :disabled="busy">保存并重新登录</button><button v-if="!required" type="button" class="subtle" @click="$emit('cancel')">取消</button></div>
    </form>
  </section></div>
</template>

<style scoped>
.password-screen { min-height:100vh; display:grid; place-items:center; background:#f3f6fb; padding:20px; }.password-card { width:min(440px,100%); padding:32px; }.password-card h1 { font-size:21px; }.password-card p { color:#71839a; line-height:1.7; }.password-card label { display:block; margin:18px 0; font-size:13px; }.password-card input { margin-top:6px; }.buttons { display:flex; gap:10px; }
</style>
