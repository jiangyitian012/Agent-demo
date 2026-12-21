<script>
import { request, jsonRequest } from '../api'

/** 通过平台账号或租户账号登录；口令不会写入浏览器存储。 */
export default {
  emits: ['login'],
  data() { return { loginType: 'TENANT_ADMIN', tenantCode: '', username: '', password: '', error: '', busy: false } },
  methods: {
    async submit() {
      this.busy = true; this.error = ''
      try {
        const options = jsonRequest('POST', { loginType: this.loginType, tenantCode: this.loginType === 'PLATFORM' ? '' : this.tenantCode.trim(), username: this.username.trim(), password: this.password })
        options.headers['X-AIC4J-Request'] = '1'
        const result = await request('/auth/login', options)
        this.password = ''; this.$emit('login', result)
      } catch (error) { this.error = error.message }
      finally { this.busy = false }
    }
  }
}
</script>

<template>
  <div class="login-screen">
    <header class="site-header"><div class="login-brand"><span>AI</span><div><strong>AI 中台</strong><small>能力管理平台</small></div></div><span class="header-caption">统一管理 · 安全接入</span></header>
    <main class="login-layout">
      <section class="hero" aria-label="平台介绍">
        <div class="hero-copy"><div class="hero-kicker"><i></i> AI 能力服务平台</div><h1>连接智能能力<br><span>构建你的 AI 服务</span></h1><p>集中管理模型、智能体、知识与记忆，<br class="desktop-break">为应用提供统一的 AI 能力入口。</p><div class="hero-features"><span><b>◇</b> 多租户管理</span><span><b>◇</b> 灵活权限控制</span><span><b>◇</b> 统一服务接入</span></div></div>
        <div class="hero-art" aria-hidden="true"><svg viewBox="0 0 860 560" fill="none" xmlns="http://www.w3.org/2000/svg">
          <defs><linearGradient id="plane" x1="170" y1="120" x2="650" y2="490" gradientUnits="userSpaceOnUse"><stop stop-color="#75C5FF" stop-opacity=".42"/><stop offset="1" stop-color="#3176E6" stop-opacity=".02"/></linearGradient><linearGradient id="cube" x1="315" y1="150" x2="510" y2="385" gradientUnits="userSpaceOnUse"><stop stop-color="#A6E4FF" stop-opacity=".82"/><stop offset="1" stop-color="#3686F5" stop-opacity=".22"/></linearGradient><radialGradient id="glow"><stop stop-color="#A9E8FF" stop-opacity=".75"/><stop offset="1" stop-color="#6BB5FF" stop-opacity="0"/></radialGradient></defs>
          <ellipse cx="445" cy="390" rx="305" ry="142" fill="url(#glow)" opacity=".55"/><path d="M77 363 410 173l369 198-329 191L77 363Z" fill="url(#plane)" stroke="#B8E7FF" stroke-opacity=".48"/><path d="m145 363 267-151 298 160-265 153-300-162Z" stroke="#DAF4FF" stroke-opacity=".45"/><path d="M214 363 413 251l226 120-195 114-230-122Z" stroke="#DAF4FF" stroke-opacity=".4"/>
          <path d="m418 119 110 60v128l-110 65-110-64V181l110-62Z" fill="url(#cube)" stroke="#E6FAFF" stroke-width="2"/><path d="m308 181 110 64 110-66M418 245v127" stroke="#E6FAFF" stroke-width="2" opacity=".85"/><path d="m418 119 110 60-110 66-110-64 110-62Z" fill="#C7F0FF" fill-opacity=".45"/><path d="m418 245 110-66v128l-110 65V245Z" fill="#236FE5" fill-opacity=".22"/>
          <path d="M176 306 292 241M540 239l135 72M418 380v82M214 412l84-47M565 365l87 48" stroke="#D8F5FF" stroke-width="2" stroke-dasharray="5 7" opacity=".8"/><g fill="#DDF8FF"><circle cx="176" cy="306" r="5"/><circle cx="675" cy="311" r="5"/><circle cx="418" cy="462" r="5"/><circle cx="214" cy="412" r="4"/><circle cx="652" cy="413" r="4"/></g>
          <g stroke="#D8F6FF" stroke-opacity=".75"><path d="m164 196 39-22 40 22-40 23-39-23Z" fill="#A4E3FF" fill-opacity=".2"/><path d="m203 219v46l40-23v-46m-40 23-39-23v46l39 23"/><path d="m608 141 31-18 32 18-32 19-31-19Z" fill="#A4E3FF" fill-opacity=".2"/><path d="m639 160v37l32-18v-38m-32 19-31-19v38l31 18"/></g>
          <circle cx="131" cy="252" r="3" fill="#FFF" opacity=".8"/><circle cx="695" cy="233" r="3" fill="#FFF" opacity=".7"/><circle cx="570" cy="86" r="4" fill="#D4F5FF" opacity=".8"/><circle cx="273" cy="103" r="3" fill="#D4F5FF" opacity=".65"/>
        </svg></div>
      </section>
      <section class="login-box card" aria-labelledby="login-title"><div class="card-eyebrow">欢迎使用 AI 中台</div><h2 id="login-title">登录管理控制台</h2><p class="card-description">选择账号类型，进入您的工作空间</p>
        <div class="login-tabs" aria-label="登录类型"><button type="button" :class="{ selected: loginType === 'PLATFORM' }" @click="loginType = 'PLATFORM'; error = ''">平台管理</button><button type="button" :class="{ selected: loginType === 'TENANT_ADMIN' }" @click="loginType = 'TENANT_ADMIN'; error = ''">租户管理员</button><button type="button" :class="{ selected: loginType === 'TENANT_MEMBER' }" @click="loginType = 'TENANT_MEMBER'; error = ''">租户成员</button></div>
        <form @submit.prevent="submit"><label v-if="loginType !== 'PLATFORM'">租户编码<input v-model="tenantCode" required placeholder="例如：ailanggraph" autocomplete="organization"></label><label>账号<input v-model="username" required autocomplete="username" placeholder="请输入账号"></label><label>密码<input v-model="password" required type="password" autocomplete="current-password" placeholder="请输入密码"></label><p v-if="error" class="error">{{ error }}</p><button class="primary login-submit" :disabled="busy">{{ busy ? '正在登录…' : '登 录' }}</button></form>
        <div class="card-footer"><span class="security-dot"></span> {{ loginType === 'PLATFORM' ? '平台管理账号' : '租户专属工作空间' }} · 账号权限由管理员分配</div>
      </section>
    </main>
    <div class="login-bottom">AI 中台 · 能力管理平台</div>
  </div>
</template>

<style scoped>
.login-screen { position:relative; min-height:100vh; overflow:hidden; background:linear-gradient(125deg,#061c4a 0%,#123d86 39%,#3b81d1 70%,#eaf5ff 100%); color:#102849; }
.login-screen::before { content:''; position:absolute; inset:0; pointer-events:none; background:radial-gradient(ellipse at 29% 74%,rgba(77,175,255,.45),transparent 42%),radial-gradient(ellipse at 73% 2%,rgba(140,206,255,.23),transparent 38%),linear-gradient(115deg,transparent 48%,rgba(226,244,255,.12) 48.1%,transparent 48.4%); }
.login-screen::after { content:''; position:absolute; inset:0; pointer-events:none; opacity:.15; background-image:linear-gradient(rgba(255,255,255,.18) 1px,transparent 1px),linear-gradient(90deg,rgba(255,255,255,.18) 1px,transparent 1px); background-size:72px 72px; mask-image:linear-gradient(90deg,#000,transparent 78%); }
.site-header { position:relative; z-index:1; display:flex; align-items:center; justify-content:space-between; max-width:1600px; margin:auto; padding:30px 6%; color:white; }.login-brand { display:flex; gap:12px; align-items:center; }.login-brand span { display:grid; place-items:center; width:40px; height:40px; color:white; font-weight:750; border:1px solid rgba(255,255,255,.55); border-radius:10px; background:linear-gradient(145deg,#4ab7ff,#2461e8); box-shadow:0 8px 22px rgba(0,38,114,.22); }.login-brand strong,.login-brand small { display:block; }.login-brand strong { font-size:16px; letter-spacing:.5px; }.login-brand small { margin-top:3px; font-size:11px; color:rgba(235,247,255,.72); }.header-caption { color:rgba(239,248,255,.78); font-size:13px; letter-spacing:1px; }
.login-layout { position:relative; z-index:1; display:grid; grid-template-columns:minmax(0,1fr) 430px; align-items:center; gap:clamp(32px,7vw,120px); width:min(1280px,88%); min-height:calc(100vh - 155px); margin:0 auto; }.hero { position:relative; min-height:650px; display:flex; align-items:flex-start; }.hero-copy { position:relative; z-index:2; padding-top:64px; color:white; }.hero-kicker { display:flex; align-items:center; gap:9px; color:#bee3ff; font-size:13px; letter-spacing:2px; }.hero-kicker i { width:22px; height:2px; background:#7dd4ff; }.hero h1 { margin:20px 0; font-size:clamp(32px,3.5vw,50px); font-weight:700; line-height:1.27; letter-spacing:2px; }.hero h1 span { color:#cbeeff; }.hero p { margin:0; color:#c4dbf5; font-size:15px; line-height:1.9; }.hero-features { display:flex; flex-wrap:wrap; gap:11px; margin-top:27px; }.hero-features span { padding:8px 12px; border:1px solid rgba(202,232,255,.22); border-radius:5px; color:#e5f3ff; background:rgba(255,255,255,.07); font-size:12px; }.hero-features b { margin-right:5px; color:#8bd6ff; }.hero-art { position:absolute; z-index:0; width:min(800px,115%); left:-5%; bottom:-3%; pointer-events:none; }.hero-art svg { display:block; width:100%; height:auto; }
.login-box { width:100%; padding:38px 38px 30px; border:1px solid rgba(255,255,255,.8); border-radius:10px; background:rgba(255,255,255,.97); box-shadow:0 28px 80px rgba(4,28,75,.25),0 3px 12px rgba(9,42,89,.08); }.card-eyebrow { color:#52749b; font-size:12px; letter-spacing:.7px; }.login-box h2 { margin:9px 0 7px; color:#142a48; font-size:23px; font-weight:700; }.card-description { margin:0 0 23px; color:#8a9bb1; font-size:13px; }.login-tabs { display:flex; gap:4px; padding:4px; background:#f1f5fa; border-radius:7px; }.login-tabs button { flex:1; border:0; background:transparent; padding:10px 3px; color:#6a7f99; font-size:13px; cursor:pointer; }.login-tabs button.selected { background:white; color:#1d58e7; font-weight:600; border-radius:5px; box-shadow:0 2px 8px rgba(37,73,129,.13); }.login-tabs button:focus-visible { outline:2px solid #75aaff; outline-offset:1px; }
label { display:block; margin-top:18px; color:#3a526f; font-size:13px; font-weight:500; }label input { height:43px; margin-top:8px; border-color:#d9e4f1; background:#fbfdff; transition:border-color .2s,box-shadow .2s; }label input:focus { outline:none; border-color:#4d86f7; box-shadow:0 0 0 3px rgba(54,120,240,.12); }.login-submit { width:100%; height:44px; margin-top:24px; font-size:14px; letter-spacing:3px; background:#235ce8; box-shadow:0 8px 18px rgba(35,92,232,.2); }.card-footer { display:flex; align-items:center; gap:7px; margin-top:22px; color:#97a5b8; font-size:11px; }.security-dot { width:6px; height:6px; border-radius:50%; background:#54bb99; }.login-bottom { position:relative; z-index:1; padding:12px 20px 22px; text-align:center; color:rgba(226,242,255,.6); font-size:11px; }
@media(max-width:980px) { .login-layout { grid-template-columns:minmax(0,1fr) 390px; gap:24px; width:90%; }.hero { min-height:550px; }.hero-copy { padding-top:55px; }.hero-features span { padding:6px 8px; }.hero-art { width:115%; bottom:0; } }
@media(max-height:760px) and (min-width:721px) { .site-header { padding-top:18px; padding-bottom:18px; }.login-layout { min-height:calc(100vh - 115px); }.hero { min-height:min(560px,calc(100vh - 120px)); }.hero-copy { padding-top:28px; }.login-box { padding:26px 34px 22px; }.card-description { margin-bottom:16px; }label { margin-top:12px; }label input { height:40px; }.login-submit { margin-top:16px; }.card-footer { margin-top:16px; } }
@media(max-width:720px) { .site-header { padding:22px 6%; }.header-caption { display:none; }.login-layout { display:flex; flex-direction:column; justify-content:center; align-items:center; gap:24px; min-height:auto; padding:25px 0 40px; }.hero { width:100%; min-height:0; }.hero-copy { padding:0; }.hero h1 { margin:12px 0; font-size:30px; }.hero p { font-size:13px; }.hero-features { margin-top:16px; }.hero-art { right:-15%; left:auto; bottom:-130px; width:55%; opacity:.38; }.login-box { position:relative; max-width:440px; padding:30px 26px 24px; }.login-bottom { padding-bottom:18px; }.desktop-break { display:none; } }
@media(max-width:420px) { .hero-features { gap:6px; }.hero-features span { font-size:11px; }.login-tabs button { font-size:12px; }.hero-art { display:none; } }
</style>
