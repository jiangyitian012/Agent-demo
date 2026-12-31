<script setup>
import { computed, onBeforeUnmount, ref } from 'vue'
import {
  ApartmentOutlined, DownOutlined, LockOutlined, LogoutOutlined, MenuOutlined,
  ReadOutlined, RightOutlined
} from '@ant-design/icons-vue'

const props = defineProps({
  identity: { type: Object, required: true }, title: String,
  hasMenu: Boolean, showDocs: Boolean, docsActive: Boolean
})
const emit = defineEmits(['menu', 'docs', 'password', 'logout'])
const roleNames = {
  TENANT_ADMIN: '租户管理员', TENANT_MEMBER: '租户成员',
  PLATFORM_ADMIN: '平台管理员', PLATFORM_MEMBER: '平台成员'
}
const role = computed(function () { return roleNames[props.identity.role] || '当前账号' })
const initial = computed(function () { return Array.from(props.identity.username || 'U')[0].toUpperCase() })
// 同名时顶栏只展示一次工作区名称。这个比较仅用于显示，授权始终依据原始身份。
const accountLabel = computed(function () {
  const { username, workspaceName } = props.identity
  return username && username.toLowerCase() !== workspaceName?.toLowerCase() ? username : role.value
})

const account = ref(null)
const trigger = ref(null)
const expanded = ref(false)
function close() {
  expanded.value = false
  document.removeEventListener('pointerdown', outside)
}
function outside(event) {
  if (!account.value?.contains(event.target)) close()
}
// 只在焦点离开整个账号区域时收起，Tab 可以继续进入修改密码和退出按钮。
function outsideFocus(event) {
  if (event.relatedTarget && !account.value?.contains(event.relatedTarget)) close()
}
function toggle() {
  if (expanded.value) return close()
  expanded.value = true
  document.addEventListener('pointerdown', outside)
}
function escape() {
  if (!expanded.value) return
  close()
  trigger.value.focus()
}
function action(name) {
  close()
  emit(name)
}
onBeforeUnmount(close)
</script>

<template>
  <header class="topbar">
    <div class="location">
      <button v-if="hasMenu" class="menu-toggle" type="button" aria-label="打开导航"
        aria-haspopup="dialog" aria-controls="workspace-navigation" @click="action('menu')">
        <MenuOutlined aria-hidden="true" />
      </button>
      <span class="crumb">AI 工作空间 <RightOutlined aria-hidden="true" /></span>
      <strong class="location-title" :title="title">{{ title }}</strong>
      <strong class="location-workspace" :title="identity.workspaceName">{{ identity.workspaceName }}</strong>
    </div>
    <div class="identity-bar">
      <button v-if="showDocs" type="button" class="docs-link" :class="{ active: docsActive }"
        :aria-current="docsActive ? 'page' : undefined" @click="action('docs')">
        <ReadOutlined aria-hidden="true" />使用文档
      </button>
      <div class="workspace-name" :title="identity.workspaceName">
        <ApartmentOutlined aria-hidden="true" /><span>{{ identity.workspaceName }}</span>
      </div>
      <div ref="account" class="account" @keydown.esc="escape" @focusout="outsideFocus">
        <button ref="trigger" type="button" class="account-toggle" :aria-expanded="expanded"
          :aria-label="'账号菜单，' + identity.username" aria-controls="account-actions" @click="toggle">
          <span class="avatar-letter" aria-hidden="true">{{ initial }}</span>
          <span class="account-name">{{ accountLabel }}</span>
          <DownOutlined class="chevron" aria-hidden="true" />
        </button>
        <div v-show="expanded" id="account-actions" class="account-actions" role="group" aria-label="账号操作">
          <div class="profile">
            <strong>{{ identity.username }}</strong>
            <small>{{ role }}</small>
            <span>工作区　{{ identity.workspaceName }}</span>
          </div>
          <button type="button" @click="action('password')"><LockOutlined aria-hidden="true" />修改密码</button>
          <button type="button" class="sign-out" @click="action('logout')"><LogoutOutlined aria-hidden="true" />退出登录</button>
        </div>
      </div>
    </div>
  </header>
</template>

<style scoped>
.topbar {
  display: flex; align-items: center; justify-content: space-between; height: 64px; padding: 0 34px; gap: 16px;
  background: var(--aic-surface); border-bottom: 1px solid var(--aic-border-soft);
  color: var(--aic-text-secondary); font-size: 14px;
}
.location, .crumb, .identity-bar, .workspace-name, .account-toggle, .docs-link, .account-actions button {
  display: flex; align-items: center; gap: 9px;
}
.location { min-width: 0; gap: 12px; }
.location strong { color: var(--aic-text); font-weight: 600; }
.crumb { flex: none; gap: 12px; color: var(--aic-text-muted); font-size: 13px; }
.crumb .anticon { color: var(--aic-text-muted); opacity: .7; font-size: 10px; }
button { padding: 0; border: none; background: transparent; color: inherit; border-radius: 7px; }
button:focus-visible { outline: 2px solid var(--aic-primary); outline-offset: 2px; }
.menu-toggle, .location-workspace { display: none; }
.identity-bar { gap: 18px; flex: none; }
.docs-link { padding: 0 13px; height: 36px; font-size: 14px; gap: 7px; font-weight: 500; }
.docs-link .anticon { font-size: 18px; }
.docs-link:hover, .docs-link.active { color: var(--aic-primary); background: var(--aic-primary-soft); }
.workspace-name { font-size: 13px; }
.docs-link + .workspace-name { border-left: 1px solid var(--aic-border); padding-left: 20px; min-height: 21px; }
.workspace-name .anticon { color: var(--aic-text-muted); font-size: 17px; }
.workspace-name span, .account-name, .location strong { white-space: nowrap; text-overflow: ellipsis; overflow: hidden; }
.workspace-name span { max-width: min(16vw, 220px); }
.account { position: relative; }
.account-toggle { height: 44px; padding: 0 9px 0 6px; margin-right: -9px; }
.account-toggle:hover, .account-toggle[aria-expanded=true] { background: var(--aic-surface-muted); }
.account-name { max-width: min(12vw, 168px); font-size: 14px; color: var(--aic-text); font-weight: 500; }
.avatar-letter {
  display: grid; place-items: center; flex: none; width: 32px; height: 32px; border-radius: 50%;
  color: #fff; background: linear-gradient(145deg, #439eff, #2350dd); font-weight: 600; font-size: 15px;
}
.chevron { font-size: 11px; color: var(--aic-text-muted); transition: transform .15s ease; }
.account-toggle[aria-expanded=true] .chevron { transform: rotate(180deg); }
.account-actions {
  position: absolute; z-index: 50; right: 0; top: calc(100% + 7px);
  width: min(260px, calc(100vw - 28px)); max-height: calc(100dvh - 72px); overflow-y: auto;
  border: 1px solid var(--aic-border-soft); background: var(--aic-surface); padding: 6px;
  border-radius: 12px; box-shadow: 0 10px 36px #1a39671c, 0 2px 6px #1a39670b;
}
.profile { display: flex; flex-wrap: wrap; align-items: center; gap: 7px; margin: 0 6px 6px; padding: 10px 6px 14px; border-bottom: 1px solid var(--aic-border-soft); overflow-wrap: anywhere; }
.profile strong { color: var(--aic-text); font-size: 15px; }
.profile small { color: var(--aic-primary); background: var(--aic-primary-soft); font-size: 11px; padding: 3px 6px; border-radius: 5px; }
.profile span { width: 100%; font-size: 13px; line-height: 1.6; color: var(--aic-text-muted); }
.account-actions button { width: 100%; padding: 11px 12px; gap: 11px; }
.account-actions button:hover { background: var(--aic-surface-muted); }
.account-actions .anticon { font-size: 16px; }
.account-actions .sign-out { color: var(--aic-danger); }
.account-actions .sign-out:hover { background: var(--aic-color-error-bg); }
@media (max-width: 1040px) {
  .identity-bar { gap: 10px; }
  .docs-link + .workspace-name { padding-left: 14px; }
  .topbar { padding: 0 20px; }
  .account-name { display: none; }
}
@media (max-width: 960px) {
  .crumb { display: none; }
}
@media (max-width: 760px) {
  .topbar { padding: 0 14px; height: 58px; gap: 8px; }
  .menu-toggle { display: grid; place-items: center; flex: none; width: 38px; height: 38px; margin-left: -6px; font-size: 19px; }
  .location { gap: 5px; }
  .docs-link { padding: 0 10px; font-size: 13px; }
  .identity-bar { gap: 6px; }
  .account-toggle { gap: 6px; }
  .avatar-letter { width: 30px; height: 30px; }
}
@media (max-width: 540px) {
  .workspace-name, .location-title { display: none; }
  .location-workspace { display: block; }
}
</style>
