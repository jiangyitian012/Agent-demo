<script>
import PageIntro from '../shell/PageIntro.vue'
import { CommentOutlined, ReloadOutlined, SearchOutlined } from '@ant-design/icons-vue'
import { request, jsonRequest } from '../api'
import { hasPermission } from '../permissions'
import RetrievalModelPanel from './RetrievalModelPanel.vue'
import ToolModelPanel from './ToolModelPanel.vue'

/** 对话、向量及重排序共用服务端厂商目录。编辑时绝不回填密钥。 */
export default {
  components: { PageIntro, CommentOutlined, ReloadOutlined, SearchOutlined, RetrievalModelPanel, ToolModelPanel },
  data() {
    return {
      rows: [], providers: [], form: {}, original: null, editing: false, query: '', status: '',
      error: '', notice: '', testing: null, saving: false, loading: false, revision: 0
    }
  },
  computed: {
    editable() { return hasPermission('tenant.models.write') },
    vendor() { return this.provider(this.form.provider) },
    changedTarget() {
      return Boolean(this.original && (this.original.legacyCustomEndpoint || this.form.provider !== this.original.provider || this.form.baseUrl !== this.original.baseUrl))
    },
    filtered() {
      const term = this.query.trim().toLowerCase()
      const filter = this.status
      return this.rows.filter(function (row) {
        return (!filter || filter === (!row.enabled ? 'off' : row.ready ? 'ready' : 'draft')) &&
          [row.name, row.model, row.provider, this.provider(row.provider).name].join(' ').toLowerCase().includes(term)
      }, this)
    }
  },
  async mounted() { await this.refresh() },
  methods: {
    provider(code) {
      return this.providers.find(function (item) { return item.code === code }) || { name: code, engines: [] }
    },
    engine(value) { return value === 'SPRING_AI' ? 'Spring AI' : '直连' },
    /** 统计只反映此后端实例与当前配置版本，刷新页面时重新读取，零样本不报正常。 */
    health(row) {
      const item = row.health
      if (!item || !item.total) return '暂无记录'
      if (item.state === 'OPEN') return '暂停 · ' + item.retryAfter + ' 秒'
      if (item.state === 'PROBING') return '正在探测'
      if (item.state === 'WAITING') return '等待恢复探测'
      return '成功 ' + (item.total - item.failures) + ' / ' + item.total
    },
    async refresh() {
      this.loading = true
      this.error = ''
      try {
        const data = await Promise.all([request('/models/providers'), request('/model-configs')])
        this.providers = data[0].filter(function (item) { return item.code !== 'DEMO' })
        this.rows = data[1]
      } catch (error) { this.error = error.message }
      finally { this.loading = false }
    },
    open(row) {
      this.error = ''
      this.notice = ''
      this.original = row
      this.form = row ? {
        id: row.id, name: row.name, provider: row.provider, model: row.model, engine: row.engine,
        baseUrl: row.baseUrl, enabled: row.enabled, timeoutSeconds: row.timeoutSeconds, toolsEnabled: row.toolsEnabled,
        apiKey: '', clearKey: false
      } : { name: '', provider: 'DEEPSEEK', enabled: true, timeoutSeconds: 90, clearKey: false }
      if (!row) this.providerChanged()
      this.editing = true
      this.$nextTick(function () { this.$refs.modelName?.focus() })
    },
    close() {
      this.form = {}
      this.original = null
      this.editing = false
      this.error = ''
    },
    providerChanged() {
      const vendor = this.vendor
      this.form.model = vendor.example || ''
      this.form.baseUrl = vendor.baseUrl || ''
      this.form.engine = vendor.engine
      this.form.apiKey = ''
      this.form.clearKey = false
      this.form.toolsEnabled = !['EXTERNAL_GATEWAY', 'PERPLEXITY'].includes(vendor.code)
    },
    async save() {
      if (this.saving) return
      this.error = ''
      if (this.changedTarget && this.original.keyConfigured && !this.form.apiKey && !this.form.clearKey) {
        this.error = '更换服务商或地址后，请重新填写密钥或勾选清空原密钥。'
        return
      }
      this.saving = true
      try {
        const id = this.form.id
        const row = await request('/model-configs' + (id ? '/' + id : ''), jsonRequest(id ? 'PUT' : 'POST', this.form))
        this.close()
        this.revision++
        await this.refresh()
        this.notice = !row.enabled ? '模型已停用。' : row.ready ? '配置已保存，可测试连接。' : '已保存为待配置，请补充密钥后再测试。'
      } catch (error) { this.error = error.message }
      finally { this.saving = false }
    },
    async test(row) {
      this.testing = row.id
      this.error = ''
      this.notice = ''
      try {
        const result = await request('/model-configs/' + row.id + '/test', { method: 'POST' })
        this.notice = row.name + ' · ' + this.engine(row.engine) + ' 连接成功，耗时 ' + result.latencyMs + ' ms。'
      } catch (error) { this.error = row.name + ' 连接失败。' + error.message }
      finally {
        // 只更新对话配置计数，保留本次连通性结果及当前筛选条件。
        try { this.rows = await request('/model-configs') }
        catch (error) { if (!this.error) this.error = error.message }
        this.testing = null
      }
    },
    async remove(row) {
      if (!window.confirm('确定删除模型配置“' + row.name + '”？')) return
      try {
        await request('/model-configs/' + row.id, { method: 'DELETE' })
        this.revision++
        this.notice = '模型配置已删除。'
        await this.refresh()
      } catch (error) { this.error = error.message }
    }
  }
}
</script>

<template>
  <div class="page-heading"><PageIntro page="models" title="模型配置">选择服务商和调用引擎，配置对话、检索与多模态能力。</PageIntro>
    <button v-if="editable" class="primary" :disabled="!providers.length" @click="open(null)">＋ 添加模型</button>
  </div>
  <div v-if="error && !editing" role="alert" class="error">{{ error }}</div>
  <div v-if="notice" role="status" class="success">{{ notice }}</div>
  <!-- 对话模型在标题旁筛选，其他能力保留各自独立的配置与测试入口。 -->
  <div class="model-catalog">
  <section class="card">
    <div class="card-head">
      <div class="model-heading">
        <CommentOutlined aria-hidden="true" />
        <div><h2>对话模型 <span>{{ rows.length }}</span></h2><p>支持 {{ providers.length }} 个服务商。测试连接会发起一次简短对话。</p></div>
      </div>
      <div class="filters">
        <label class="model-search">
          <SearchOutlined aria-hidden="true" />
          <input v-model="query" type="search" placeholder="搜索名称、服务商或模型" aria-label="搜索模型">
        </label>
        <select v-model="status" aria-label="筛选状态">
          <option value="">全部状态</option><option value="ready">已配置</option>
          <option value="draft">待补密钥</option><option value="off">已停用</option>
        </select>
        <button class="subtle" :disabled="loading || testing !== null" @click="refresh"><ReloadOutlined aria-hidden="true" :spin="loading" /> 刷新</button>
      </div>
    </div>
    <div class="table-wrap"><table class="model-table"><thead><tr><th>配置名称</th><th>服务商 / 模型</th><th>调用引擎</th><th>函数调用</th><th>状态</th><th title="当前后端实例、当前模型配置版本。点击刷新重新读取。">本实例调用</th><th v-if="editable">操作</th></tr></thead>
      <tbody><tr v-for="row in filtered" :key="row.id">
        <td data-label="配置名称"><strong>{{ row.name }}</strong></td>
        <td data-label="服务商 / 模型">{{ provider(row.provider).name }}<small>{{ row.model }}</small></td>
        <td data-label="调用引擎">{{ engine(row.engine) }}<small>超时 {{ row.timeoutSeconds }} 秒</small></td>
        <td data-label="函数调用">{{ row.toolsEnabled ? '允许' : '关闭' }}</td>
        <td data-label="状态"><span class="model-status" :class="{ pending: !row.ready, off: !row.enabled }">{{ !row.enabled ? '已停用' : !row.ready ? '待补密钥' : row.keyConfigured ? '已配置' : '免密配置' }}</span></td>
        <td data-label="本实例调用" class="model-health">
          <span :class="{ paused: row.health?.state && row.health.state !== 'CLOSED' }">{{ health(row) }}</span>
          <small v-if="row.health?.total">平均 {{ row.health.averageMs }} ms · 拦截 {{ row.health.rejected }}</small>
        </td>
        <td v-if="editable" class="actions">
          <button :disabled="testing !== null || !row.ready" @click="test(row)">{{ testing === row.id ? '测试中…' : '测试连接' }}</button>
          <button :disabled="testing !== null" @click="open(row)">编辑</button>
          <button class="danger-text" :disabled="testing !== null" @click="remove(row)">删除</button>
        </td>
      </tr></tbody>
    </table><div v-if="!filtered.length" class="empty">{{ loading ? '正在读取模型…' : rows.length ? '没有匹配的模型' : '暂无对话模型配置' }}</div></div>
  </section>
  <RetrievalModelPanel :providers="providers" :editable="editable" />
  <ToolModelPanel :revision="revision" :editable="editable" />
  </div>
  <!-- 下拉选项取得焦点时，Esc 只收起选项，保留弹窗内未保存的内容。 -->
  <div v-if="editing" class="overlay" @click.self="!saving && close()"
       @keydown.esc="!$event.target.closest('option') && !saving && close()">
    <form class="modal model-form" role="dialog" aria-modal="true" aria-labelledby="model-dialog-title" @submit.prevent="save">
      <div class="modal-head"><div><h2 id="model-dialog-title">{{ form.id ? '编辑模型' : '添加模型' }}</h2><p>密钥由服务端加密保存，留空可先登记配置。</p></div>
        <button type="button" aria-label="关闭" class="close" :disabled="saving" @click="close">×</button></div>
      <div class="pair">
        <div class="form-field"><label for="model-name">配置名称</label><input id="model-name" ref="modelName" v-model.trim="form.name" maxlength="120" placeholder="如 客服助手主模型" required></div>
        <div class="form-field"><label for="model-provider">服务商</label><select id="model-provider" v-model="form.provider" @change="providerChanged" required>
          <option v-for="item in providers" :key="item.code" :value="item.code">{{ item.name }}</option></select></div>
      </div>
      <div class="form-field"><label for="model-id">模型 ID</label><input id="model-id" v-model.trim="form.model" maxlength="120" placeholder="填写已开通的模型或部署名称" required>
        <p>示例值仅供填写参考，请按供应商控制台核对模型和权限。</p></div>
      <div class="pair">
        <div class="form-field"><label for="model-engine">调用引擎</label><select id="model-engine" v-model="form.engine" required>
          <option v-for="item in vendor.engines" :key="item" :value="item">{{ engine(item) }}</option></select></div>
        <div class="form-field"><label for="model-timeout">请求超时（秒）</label><input id="model-timeout" v-model.number="form.timeoutSeconds" type="number" min="5" max="180" required></div>
      </div>
      <p class="engine-note">{{ form.engine === 'SPRING_AI' ? 'Spring AI 负责模型通信。' : '由厂商适配器直接发送请求。' }}检索、授权、确认与恢复由同一张图处理。</p>
      <p v-if="original?.legacyCustomEndpoint" class="engine-note">此配置正在使用部署时指定的自定义地址。保存前请填写目标地址，并重新提供对应密钥或清空原密钥。取消编辑将保留原有直连配置。</p>
      <div class="form-field"><label for="model-url">服务地址</label><input id="model-url" v-model.trim="form.baseUrl" type="url" maxlength="500" placeholder="https://gateway.example.com/v1" required @change="form.apiKey = ''">
        <p>{{ form.provider === 'EXTERNAL_GATEWAY' ? '自动拼接 /ai/capabilities/invoke。' : '填写包含版本路径的根地址。' }}自建地址须由平台放行主机及端口。地址中请勿填写密钥。</p></div>
      <div class="form-field"><label for="model-key">API Key{{ !vendor.keyRequired ? '（可选）' : '' }}</label>
        <input id="model-key" v-model.trim="form.apiKey" type="password" autocomplete="new-password" maxlength="4096" :disabled="form.clearKey"
          :placeholder="original?.keyConfigured && !changedTarget ? '留空保留原密钥' : '可稍后填写'">
        <label v-if="original?.keyConfigured" class="check"><input v-model="form.clearKey" type="checkbox" @change="form.apiKey = ''">清空原密钥</label>
      </div>
      <div class="checks"><label class="check"><input v-model="form.enabled" type="checkbox">启用模型</label>
        <label class="check"><input v-model="form.toolsEnabled" type="checkbox">允许原生函数调用</label></div>
      <p class="hint">关闭函数调用后使用文本规划，不再向模型提供外部工具。</p>
      <div v-if="error" class="error" role="alert">{{ error }}</div>
      <div class="modal-actions"><button type="button" class="subtle" :disabled="saving" @click="close">取消</button><button type="submit" class="primary" :disabled="saving">{{ saving ? '保存中…' : '保存' }}</button></div>
    </form>
  </div>
</template>

<style scoped>
/* 四类模型沿用同一标题、状态和筛选间距，避免窄屏操作挤到表格外。 */
.model-catalog :deep(.card-head) { flex-wrap: wrap; gap: 16px; }
.model-catalog :deep(.model-heading) { display: flex; align-items: center; gap: 12px; }
.model-catalog :deep(.model-heading > .anticon) {
  flex: none; display: grid; place-items: center; width: 38px; height: 38px;
  color: #2563eb; background: #eef5ff; border-radius: 10px; font-size: 21px;
}
.model-catalog :deep(.model-heading h2 span) { margin-left: 4px; font-size: 13px; font-weight: 500; color: #64748b; }
.model-catalog :deep(.model-status) {
  display: inline-flex; align-items: center; gap: 6px; white-space: nowrap;
  padding: 4px 9px; border-radius: 6px; font-size: 12px; line-height: 1.45;
  color: #087958; background: #eaf9f4;
}
.model-catalog :deep(.model-status::before) { content: ''; width: 6px; height: 6px; background: currentColor; border-radius: 50%; }
.model-catalog :deep(.model-status.pending) { background: #fff6e7; color: #995e11; }
.model-catalog :deep(.model-status.off) { background: #f0f2f7; color: #65758a; }
.model-catalog :deep(.model-table td) { overflow-wrap: anywhere; }
.model-catalog :deep(.model-table .actions) { white-space: nowrap; }
.model-catalog :deep(.model-table small) { display: block; color: #6a7e99; margin-top: 4px; font-size: 12px; }
.model-health { min-width: 118px; font-variant-numeric: tabular-nums; }
.model-health .paused { color: #aa5010; font-weight: 600; }
.filters { display: flex; flex-wrap: wrap; gap: 10px; max-width: 100%; align-items: center; }
.model-search { position: relative; width: 246px; max-width: 100%; }
.model-search .anticon { position: absolute; top: 50%; left: 12px; transform: translateY(-50%); color: #8090a8; font-size: 16px; }
.model-search input { padding-left: 36px; }
.filters select { width: 120px; }
.pair, .checks, .check { display: flex; align-items: center; gap: 12px; }
.pair > * { flex: 1; min-width: 0; }
.model-form { width: min(650px,100%); }
.pair .form-field { margin: 6px 0; }
.engine-note { padding: 10px 12px; background: #f3f7ff; border-radius: 8px; line-height: 1.6; font-size: 13px; color: #46648c; }
.check, .form-field label.check { display: flex; align-items: center; gap: 6px; font-size: 13px; margin: 8px 0; }
.check input { width: 15px; height: 15px; accent-color: #2563eb; }
@media (max-width: 600px) {
  .pair { display: block; }
  .filters, .model-search { width: 100%; }
  .filters select { flex: 1; }
  .checks { flex-wrap: wrap; }
}
</style>
