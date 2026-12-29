<script>
import ToolApproval from './graph/ToolApproval.vue'
import { pretty, needsConfirmation, submitTurn, rememberScope } from './graph/flow'
import { request, jsonRequest, secureOptions } from '../api'

/** 管理技能版本、资源文件、测试用例和运行记录。 */
export default {
  components: { ToolApproval },
  props: { identity: { type: Object, required: true } },
  data() {
    return {
      rows: [], agents: [], selected: null, versions: [], cases: [], runs: [], evaluations: { items: [], passed: 0, judged: 0 }, version: null,
      skillForm: null, versionForm: null, caseForm: null, assets: [], reviews: [], scanResult: null, compareId: '', assetFile: null, assetPath: '',
      query: '', error: '', notice: '', busy: false, testAgent: '', testUser: 'demo-user', testText: '', testInput: '{}', testScope: null, owner: sessionStorage.getItem('aic4j:graph-owner'), testResult: null
    }
  },
  computed: {
    pending() { return this.testScope && needsConfirmation(this.testResult) },
    canWrite() { return this.identity.permissions.includes('tenant.skills.write') },
    canPublish() { return this.identity.permissions.includes('tenant.skills.publish') },
    canRun() { const codes = this.identity.permissions; return ['tenant.skills.run', 'tenant.graph.run', 'tenant.agents.read', 'tenant.knowledge.read', 'tenant.memory.read'].every(function (code) { return codes.includes(code) }) },
    filtered() {
      const value = this.query.trim().toLowerCase()
      return this.rows.filter(function (item) { return !value || (item.name + ' ' + item.code + ' ' + item.description).toLowerCase().includes(value) })
    },
    comparisonVersion() {
      const selectedId = String(this.compareId)
      return this.versions.find(function (item) { return String(item.id) === selectedId }) || null
    },
    comparisonRows() {
      if (!this.version || !this.comparisonVersion) return []
      const fields = [
        ['技能说明', 'markdown'], ['触发词', 'triggers'], ['允许调用的工具', 'toolIds'],
        ['知识库策略', 'knowledgeMode'], ['记忆库策略', 'memoryMode'], ['允许脚本', 'scriptsEnabled'],
        ['输入 Schema', 'inputSchema'], ['输出 Schema', 'outputSchema']
      ]
      const current = this.version; const other = this.comparisonVersion
      return fields.map(function (field) {
        const first = typeof current[field[1]] === 'string' ? current[field[1]] : JSON.stringify(current[field[1]], null, 2)
        const second = typeof other[field[1]] === 'string' ? other[field[1]] : JSON.stringify(other[field[1]], null, 2)
        return { label: field[0], current: first, other: second, changed: first !== second }
      })
    }
  },
  async mounted() { await this.refresh() },
  methods: {
    pretty,
    async refresh() {
      try {
        this.rows = await request('/skills')
        if (this.identity.permissions.includes('tenant.agents.read')) this.agents = await request('/catalog/agents')
        this.error = ''
      } catch (error) { this.error = error.message }
    },
    createSkill() { this.skillForm = { code: '', name: '', description: '', category: '', enabled: true } },
    editSkill(item) { this.skillForm = Object.assign({}, item) },
    async saveSkill() {
      this.busy = true
      try {
        const item = this.skillForm
        const result = await request('/skills' + (item.id ? '/' + item.id : ''), jsonRequest(item.id ? 'PUT' : 'POST', item))
        this.skillForm = null; this.notice = '技能已保存。'; await this.refresh(); await this.openSkill(result)
      } catch (error) { this.error = error.message } finally { this.busy = false }
    },
    async disableSkill(item) {
      try { await request('/skills/' + item.id, { method: 'DELETE' }); this.notice = '技能已停用，相关授权立即失效。'; await this.refresh(); if (this.selected && this.selected.id === item.id) this.selected = null }
      catch (error) { this.error = error.message }
    },
    async openSkill(item) {
      this.testScope = null
      this.selected = item; this.version = null; this.versionForm = null; this.testResult = null
      try {
        const data = await Promise.all([request('/skills/' + item.id + '/versions'), request('/skills/' + item.id + '/cases'), request('/skills/runs?skillId=' + item.id), request('/skills/' + item.id + '/evaluations')])
        this.versions = data[0]; this.cases = data[1]; this.runs = data[2]; this.evaluations = data[3]; this.error = ''
        if (this.versions.length) await this.openVersion(this.versions[0])
      } catch (error) { this.error = error.message }
    },
    async openVersion(item) {
      this.version = item; this.scanResult = null; this.compareId = ''
      try { const result = await Promise.all([request('/skills/' + this.selected.id + '/versions/' + item.id + '/assets'), request('/skills/' + this.selected.id + '/versions/' + item.id + '/reviews')]); this.assets = result[0]; this.reviews = result[1] }
      catch (error) { this.error = error.message }
    },
    async scanVersion() {
      try { this.scanResult = await request('/skills/' + this.selected.id + '/versions/' + this.version.id + '/scan') }
      catch (error) { this.error = error.message }
    },
    newVersion(source) {
      const item = source || {}
      this.versionForm = {
        id: null, cloneFromVersionId: item.id || null, versionNo: '', markdown: item.markdown || ('---\nname: ' + this.selected.code + '\ndescription: ' + JSON.stringify(this.selected.description) + '\n---\n\n# 目标\n说明任务目标与适用范围。\n\n# 步骤\n1. 确认输入和资源。\n2. 执行任务并检查结果。'),
        triggersText: (item.triggers || []).join('\n'), toolIdsText: (item.toolIds || []).join('\n'),
        knowledgeMode: item.knowledgeMode || 'INHERIT', memoryMode: item.memoryMode || 'INHERIT',
        scriptsEnabled: Boolean(item.scriptsEnabled),
        inputSchemaText: JSON.stringify(item.inputSchema || {}, null, 2), outputSchemaText: JSON.stringify(item.outputSchema || {}, null, 2)
      }
    },
    editVersion(item) { this.newVersion(item); this.versionForm.id = item.id; this.versionForm.versionNo = item.versionNo },
    lines(value) { return value.split(/[\n,，]/).map(function (item) { return item.trim() }).filter(function (item) { return Boolean(item) }) },
    async saveVersion() {
      this.busy = true
      try {
        const item = this.versionForm
        const body = { versionNo: item.versionNo, markdown: item.markdown, triggers: this.lines(item.triggersText), toolIds: this.lines(item.toolIdsText), scriptsEnabled: item.scriptsEnabled, knowledgeMode: item.knowledgeMode, memoryMode: item.memoryMode, inputSchema: JSON.parse(item.inputSchemaText || '{}'), outputSchema: JSON.parse(item.outputSchemaText || '{}') }
        if (!item.id && item.cloneFromVersionId) body.cloneFromVersionId = item.cloneFromVersionId
        const path = '/skills/' + this.selected.id + '/versions' + (item.id ? '/' + item.id : '')
        const saved = await request(path, jsonRequest(item.id ? 'PUT' : 'POST', body))
        this.versionForm = null; this.notice = '技能草稿已保存。'; await this.openSkill(this.selected); await this.openVersion(saved)
      } catch (error) { this.error = error.message } finally { this.busy = false }
    },
    async changeVersion(action) {
      let options = { method: 'POST' }
      if (action === 'reject') { const note = window.prompt('请输入驳回原因'); if (!note || !note.trim()) return; options = jsonRequest('POST', { note: note.trim() }) }
      try { await request('/skills/' + this.selected.id + '/versions/' + this.version.id + '/' + action, options); this.notice = action === 'submit' ? '版本已提交审核。' : action === 'publish' ? '审核通过，版本已发布。' : action === 'reject' ? '版本已驳回草稿。' : '版本已下线。'; await this.openSkill(this.selected) }
      catch (error) { this.error = error.message }
    },
    async importPackage(event) {
      const file = event.target.files[0]; event.target.value = ''
      if (!file) return
      // 文件选择器的过滤可以被手动绕过，上传前再次检查扩展名和大小。
      this.error = ''; this.notice = ''
      const name = file.name.toLowerCase(); const markdown = name.endsWith('.md'); const archive = name.endsWith('.zip')
      if (!markdown && !archive) { this.error = '请选择 Markdown（.md）或 ZIP（.zip）格式的技能文件。'; return }
      const limit = (markdown ? 2 : 10) * 1024 * 1024
      if (file.size === 0 || file.size > limit) { this.error = markdown ? 'Markdown 文件不能为空，大小不能超过 2 MB。' : 'ZIP 技能包不能为空，大小不能超过 10 MB。'; return }
      const data = new FormData(); data.append('file', file); this.busy = true
      try { const result = await request('/skills/import', { method: 'POST', body: data }); this.notice = '技能包已导入草稿，请检查后发布。'; await this.refresh(); await this.openSkill(result.skill) }
      catch (error) { this.error = error.message } finally { this.busy = false }
    },
    async exportPackage() {
      try {
        const response = await fetch('/api/skills/' + this.selected.id + '/versions/' + this.version.id + '/export', secureOptions({ method: 'GET' }))
        if (!response.ok) throw new Error('技能包导出失败')
        const blob = await response.blob(); const url = URL.createObjectURL(blob); const link = document.createElement('a')
        link.href = url; link.download = this.selected.code + '-' + this.version.versionNo + '.zip'; link.click(); URL.revokeObjectURL(url)
      } catch (error) { this.error = error.message }
    },
    chooseAsset(event) { this.assetFile = event.target.files[0] || null },
    async uploadAsset() {
      if (!this.assetFile || !this.assetPath.trim()) { this.error = '请填写资源路径并选择文件。'; return }
      const data = new FormData(); data.append('file', this.assetFile); data.append('path', this.assetPath.trim())
      try { await request('/skills/' + this.selected.id + '/versions/' + this.version.id + '/assets', { method: 'POST', body: data }); this.assetFile = null; this.assetPath = ''; await this.openVersion(this.version); this.notice = '资源已上传。' }
      catch (error) { this.error = error.message }
    },
    async removeAsset(item) {
      try { await request('/skills/' + this.selected.id + '/versions/' + this.version.id + '/assets/' + item.id, { method: 'DELETE' }); await this.openVersion(this.version) }
      catch (error) { this.error = error.message }
    },
    async saveCase() {
      try {
        const item = this.caseForm; const path = '/skills/' + this.selected.id + '/cases' + (item.id ? '/' + item.id : '')
        await request(path, jsonRequest(item.id ? 'PUT' : 'POST', item)); this.caseForm = null; this.cases = await request('/skills/' + this.selected.id + '/cases'); this.notice = '测试用例已保存。'
      } catch (error) { this.error = error.message }
    },
    async deleteCase(item) {
      try { await request('/skills/' + this.selected.id + '/cases/' + item.id, { method: 'DELETE' }); this.cases = await request('/skills/' + this.selected.id + '/cases') }
      catch (error) { this.error = error.message }
    },
    async evaluateCase(item) {
      if (!this.testAgent || !this.testUser.trim()) { this.error = '请选择智能体并填写实体 ID。'; return }
      this.busy = true
      try {
        this.testScope = null; this.testText = item.inputText
        const data = await request('/skills/' + this.selected.id + '/cases/' + item.id + '/run', jsonRequest('POST', { agentId: Number(this.testAgent), userId: this.testUser, skillInput: JSON.parse(this.testInput || '{}') }))
        this.testResult = data.result; this.notice = '评估结果：' + data.status
        this.evaluations = await request('/skills/' + this.selected.id + '/evaluations'); this.runs = await request('/skills/runs?skillId=' + this.selected.id)
      } catch (error) { this.error = error.message } finally { this.busy = false }
    },
    async testSkill() {
      if (!this.testAgent || !this.testUser.trim() || !this.testText.trim()) { this.error = '请选择智能体并填写实体 ID 和测试内容。'; return }
      this.busy = true
      try {
        this.testScope = { agentId: Number(this.testAgent), userId: this.testUser, sessionId: crypto.randomUUID(), memoryEntities: {} }
        const result = await submitTurn(this, this.testScope, {
          message: this.testText, skillCode: this.selected.code, skillInput: JSON.parse(this.testInput || '{}')
        })
        await this.acceptSkill(result)
      } catch (error) { this.error = error.message } finally { this.busy = false }
    },
    async acceptSkill(result) {
      this.testResult = result
      rememberScope(this.testScope, result, this.owner)
      this.notice = this.pending ? '请确认本轮技能需要的工具操作。' : '本次测试已结束，请查看结果和运行记录。'
      try {
        this.runs = await request('/skills/runs?skillId=' + this.selected.id)
      } catch (error) { this.error = error.message } finally { this.busy = false }
    }
  }
}
</script>

<template>
  <section class="skill-page">
    <div class="page-title"><div><span class="eyebrow">AI 资源管理</span><h1>技能库</h1><p>管理可复用的任务流程、资源、版本和智能体授权。</p></div><div class="actions"><label v-if="canWrite" class="button secondary">导入技能<input type="file" accept=".md,.zip,text/markdown,application/zip,application/x-zip-compressed" :disabled="busy" aria-describedby="skill-package-help" hidden @change="importPackage"></label><button v-if="canWrite" class="primary" @click="createSkill">＋ 创建技能</button></div></div>
    <div v-if="canWrite" id="skill-package-help" class="package-help">
      <p>可直接导入技能说明 Markdown（.md，不超过 2 MB），也可导入包含说明与资源的 ZIP 技能包（.zip，不超过 10 MB）；导入后生成 1.0.0 草稿。</p>
      <details><summary>查看技能文件和技能包要求</summary>
        <p>Markdown 说明须按下方格式填写元数据及操作步骤，文本总长度不超过 60000 字符。Word、PDF 等文档可上传到知识库，供技能关联的智能体检索。</p>
        <p>SKILL.md 可位于压缩包根目录，或位于与技能 name 同名的一级目录下。其他文件需放在 references、assets 或 scripts 目录；单个文件不超过 2 MB。</p>
        <pre>my-skill.zip
├── SKILL.md
└── references/
    └── guide.txt</pre>
        <p>技能说明必须以 YAML 元数据开头，填写 name（小写字母、数字和分隔用的单连字符，不能以连字符开头或结尾）和 description，并在正文中编写操作步骤；name 在当前租户内不能重复：</p>
        <pre>---
name: my-skill
description: 根据知识和记忆回答问题
---
# 操作步骤
结合授权知识和当前用户记忆回答。</pre>
        <p>导入后请编辑草稿，重新设置触发词、工具、知识和记忆策略等，再提交审核并发布。</p>
      </details>
    </div>
    <div v-if="error" class="error" role="alert">{{ error }} <button @click="error = ''">×</button></div><div v-if="notice" class="notice">{{ notice }} <button @click="notice = ''">×</button></div>
    <div class="panel"><div class="panel-head"><div><h2>技能列表</h2><p>共 {{ filtered.length }} 项</p></div><input v-model="query" placeholder="搜索名称、编码或描述" class="search"></div>
      <div class="table-wrap"><table><thead><tr><th>技能</th><th>编码</th><th>分类</th><th>状态</th><th>操作</th></tr></thead><tbody>
        <tr v-for="item in filtered" :key="item.id"><td><strong>{{ item.name }}</strong><small>{{ item.description }}</small></td><td>{{ item.code }}</td><td>{{ item.category || '—' }}</td><td>{{ item.enabled ? '启用' : '停用' }}</td><td class="actions"><button :disabled="!!pending || busy" @click="openSkill(item)">详情</button><button v-if="canWrite" @click="editSkill(item)">编辑</button><button v-if="canWrite && item.enabled" class="danger-text" @click="disableSkill(item)">停用</button></td></tr>
        <tr v-if="!filtered.length"><td colspan="5" class="empty">暂无技能，可创建或导入技能包。</td></tr></tbody></table></div>
    </div>
    <div v-if="selected" class="panel detail"><div class="panel-head"><div><h2>{{ selected.name }} · 版本与调试</h2><p>{{ selected.description }}</p></div><button class="secondary" :disabled="!!pending || busy" @click="selected = null">关闭详情</button></div>
      <div class="detail-grid"><div><div class="section-title"><h3>技能版本</h3><button v-if="canWrite" @click="newVersion(version)">＋ 新建版本</button></div>
        <div v-for="item in versions" :key="item.id" class="version-row" :class="{ active: version && version.id === item.id }" @click="openVersion(item)"><strong>{{ item.versionNo }}</strong><span>{{ item.status === 'DRAFT' ? '草稿' : item.status === 'PENDING' ? '待审核' : item.status === 'PUBLISHED' ? '已发布' : '已下线' }}</span></div><p v-if="!versions.length" class="hint">创建版本并发布后才能绑定到智能体。</p>
        <template v-if="version"><div class="actions version-actions"><button v-if="canWrite && version.status === 'DRAFT'" @click="editVersion(version)">编辑草稿</button><button v-if="canWrite && version.status === 'DRAFT'" @click="changeVersion('submit')">提交审核</button><button v-if="canPublish && version.status === 'PENDING'" @click="changeVersion('publish')">通过并发布</button><button v-if="canPublish && version.status === 'PENDING'" @click="changeVersion('reject')">驳回</button><button v-if="canPublish && version.status === 'PUBLISHED'" @click="changeVersion('offline')">下线</button><button @click="scanVersion">内容检查</button><button @click="exportPackage">导出</button></div>
          <div v-if="scanResult" class="notice"><p>{{ scanResult.message }}</p><p v-if="!scanResult.findings.length">未发现已知可疑模式。</p><p v-for="(finding, index) in scanResult.findings" :key="index">{{ finding.path }}：{{ finding.message }}</p></div>
          <pre class="markdown">{{ version.markdown }}</pre><p class="hint">知识：{{ version.knowledgeMode }}　记忆：{{ version.memoryMode }}　工具：{{ version.toolIds.join('、') || '无' }}</p>
          <details v-if="versions.length > 1" class="version-comparison"><summary>对比技能版本</summary>
            <label>选择对比版本<select v-model="compareId"><option value="">请选择版本</option><option v-for="item in versions.filter(function (value) { return value.id !== version.id })" :key="item.id" :value="item.id">{{ item.versionNo }}</option></select></label>
            <template v-if="comparisonVersion"><p class="hint">左侧：{{ version.versionNo }}；右侧：{{ comparisonVersion.versionNo }}。高亮项目表示内容不同；资源文件需分别查看。</p>
              <div v-for="row in comparisonRows" :key="row.label" class="comparison-field" :class="{ changed: row.changed }"><strong>{{ row.label }}{{ row.changed ? '（有变化）' : '（相同）' }}</strong><div class="comparison-columns"><pre>{{ row.current }}</pre><pre>{{ row.other }}</pre></div></div>
            </template>
          </details>
          <h3>技能资源</h3><p class="hint">支持 references、assets、scripts 目录；资源按需读取。脚本执行需要安全隔离运行环境。</p>
          <div v-for="asset in assets" :key="asset.id" class="resource-row"><span>{{ asset.path }}（{{ asset.size }} 字节）</span><button v-if="canWrite && version.status === 'DRAFT'" @click="removeAsset(asset)">删除</button></div>
          <details v-if="reviews.length"><summary>审核记录</summary><p v-for="review in reviews" :key="review.id">{{ review.action }} · 操作人 {{ review.operatorId }} · {{ review.createdAt }} {{ review.note }}</p></details>
          <div v-if="canWrite && version.status === 'DRAFT'" class="asset-form"><input v-model="assetPath" placeholder="例如 references/guide.md"><input type="file" @change="chooseAsset"><button @click="uploadAsset">上传资源</button></div>
        </template>
      </div><div><h3>技能调试</h3><p class="hint">先在智能体配置中绑定此技能的已发布版本。直接运行技能时使用真实模型与已授权资源。外部动作须逐项确认。自动评估不会真实执行外部工具或脚本。</p>
        <label>智能体<select v-model="testAgent" :disabled="!!pending || busy"><option value="">请选择智能体</option><option v-for="agent in agents" :key="agent.id" :value="agent.id">{{ agent.name }}</option></select></label>
        <label>实体 ID / userId<input v-model="testUser" :disabled="!!pending || busy"></label><label>测试内容<textarea v-model="testText" :disabled="!!pending || busy" rows="3"></textarea></label><label>技能输入参数（JSON 对象）<textarea v-model="testInput" :disabled="!!pending || busy" rows="3"></textarea></label>
        <ToolApproval v-if="canRun && pending" :action="testResult.confirmation" :scope="testScope" @working="busy = $event" @resolved="acceptSkill" />
        <button v-else-if="canRun" class="primary" :disabled="busy" @click="testSkill">运行技能</button>
        <pre v-if="testResult" class="result">{{ pretty(testResult) }}</pre>
        <div class="section-title"><h3>测试用例</h3><button v-if="canWrite" @click="caseForm = { name: '', inputText: '', expectedText: '' }">＋ 添加用例</button></div>
        <div v-for="item in cases" :key="item.id" class="case-row"><button :disabled="!!pending || busy" @click="testText = item.inputText">{{ item.name }}</button><span>{{ item.expectedText }}</span><button v-if="canRun" :disabled="!!pending || busy" @click="evaluateCase(item)">执行评估</button><button v-if="canWrite" @click="caseForm = Object.assign({}, item)">编辑</button><button v-if="canWrite" @click="deleteCase(item)">删除</button></div>
        <h3>评估结果</h3><p class="hint">最近 200 次：已自动判断 {{ evaluations.judged }} 次，通过 {{ evaluations.passed }} 次；未填写预期文本时为人工评估。Token 未返回时显示为“—”。</p><div v-for="item in evaluations.items" :key="item.id" class="run-row">#{{ item.id }} · {{ item.status }} · {{ item.elapsedMs == null ? '—' : item.elapsedMs + ' ms' }} · 输入/输出 Token：{{ item.inputTokens == null ? '—' : item.inputTokens }}/{{ item.outputTokens == null ? '—' : item.outputTokens }}</div>
        <h3>运行记录</h3><div v-for="item in runs" :key="item.id" class="run-row"><strong>#{{ item.id }} · {{ item.status }}</strong><span>{{ item.triggerSource }} · {{ item.createdAt }}</span><pre>{{ pretty(item.detail) }}</pre></div><p v-if="!runs.length" class="hint">暂无运行记录。</p>
      </div></div>
    </div>
    <div v-if="skillForm" class="overlay" @click.self="skillForm = null"><form class="modal" @submit.prevent="saveSkill"><div class="modal-head"><h2>{{ skillForm.id ? '编辑技能' : '创建技能' }}</h2><button type="button" @click="skillForm = null">×</button></div><label>编码<input v-model="skillForm.code" :disabled="Boolean(skillForm.id)" placeholder="例如 document-summary" required></label><label>名称<input v-model="skillForm.name" required></label><label>适用场景描述<textarea v-model="skillForm.description" rows="3" required></textarea></label><label>分类<input v-model="skillForm.category"></label><label v-if="skillForm.id"><input v-model="skillForm.enabled" type="checkbox"> 启用</label><div class="modal-footer"><button type="button" @click="skillForm = null">取消</button><button class="primary" :disabled="busy">保存</button></div></form></div>
    <div v-if="versionForm" class="overlay" @click.self="versionForm = null"><form class="modal wide" @submit.prevent="saveVersion"><div class="modal-head"><h2>{{ versionForm.id ? '编辑草稿' : '新建技能版本' }}</h2><button type="button" @click="versionForm = null">×</button></div><label>版本号<input v-model="versionForm.versionNo" :disabled="Boolean(versionForm.id)" placeholder="例如 1.0.0" required></label><label>SKILL.md<textarea v-model="versionForm.markdown" class="editor" rows="12" required></textarea></label><div class="two"><label>触发提示（作为语义参考，每行一个）<textarea v-model="versionForm.triggersText" rows="3"></textarea></label><label>允许调用的工具编码（每行一个）<textarea v-model="versionForm.toolIdsText" rows="3"></textarea></label></div><div class="two"><label>知识库策略<select v-model="versionForm.knowledgeMode"><option value="INHERIT">继承图流程</option><option value="REQUIRE">必须检索</option><option value="OFF">不检索</option></select></label><label>记忆库策略<select v-model="versionForm.memoryMode"><option value="INHERIT">继承图流程</option><option value="REQUIRE">必须检索</option><option value="OFF">不检索</option></select></label></div><label><input v-model="versionForm.scriptsEnabled" type="checkbox"> 允许执行技能包中的 Python 脚本（必须配置独立隔离沙箱）</label><details><summary>输入输出 Schema</summary><div class="two"><label>输入 JSON Schema<textarea v-model="versionForm.inputSchemaText" rows="4"></textarea></label><label>输出 JSON Schema<textarea v-model="versionForm.outputSchemaText" rows="4"></textarea></label></div></details><div class="modal-footer"><button type="button" @click="versionForm = null">取消</button><button class="primary" :disabled="busy">保存草稿</button></div></form></div>
    <div v-if="caseForm" class="overlay" @click.self="caseForm = null"><form class="modal" @submit.prevent="saveCase"><div class="modal-head"><h2>测试用例</h2><button type="button" @click="caseForm = null">×</button></div><label>名称<input v-model="caseForm.name" required></label><label>输入<textarea v-model="caseForm.inputText" rows="4" required></textarea></label><label>预期结果<textarea v-model="caseForm.expectedText" rows="3"></textarea></label><div class="modal-footer"><button type="button" @click="caseForm = null">取消</button><button class="primary">保存</button></div></form></div>
  </section>
</template>

<style scoped>
.package-help{margin:-8px 0 20px;padding:12px 16px;background:#f0f6ff;border:1px solid #d9e8ff;border-radius:8px;color:#405a80;font-size:13px;line-height:1.6}.package-help p{margin:4px 0 8px}.package-help summary{color:#2454da;cursor:pointer}.package-help pre{margin:8px 0;padding:10px 12px;background:#fff;border-radius:6px;white-space:pre-wrap;overflow-wrap:anywhere}
.version-comparison{margin:14px 0;padding:12px;border:1px solid #dce7f8;border-radius:8px}.version-comparison summary{color:#2454da;cursor:pointer}.comparison-field{margin:10px 0;padding:10px;border-radius:6px;background:#f7f9fc}.comparison-field.changed{background:#eef4ff;border:1px solid #b8cdf8}.comparison-columns{display:grid;grid-template-columns:1fr 1fr;gap:8px}.comparison-columns pre{margin:8px 0 0;padding:8px;background:white;white-space:pre-wrap;overflow-wrap:anywhere;max-height:240px;overflow:auto}@media(max-width:900px){.comparison-columns{grid-template-columns:1fr}}
.page-title,.panel-head,.section-title,.actions,.resource-row,.case-row,.version-row{display:flex;justify-content:space-between;align-items:center;gap:12px}.page-title{margin-bottom:22px}.page-title h1{margin:6px 0}.page-title p,.panel-head p,.hint{color:#71839a;font-size:13px}.eyebrow{color:#2454da;font-size:12px;font-weight:600}.panel{background:#fff;border:1px solid #e3eafa;border-radius:10px;padding:22px;margin-bottom:20px}.panel h2{margin:0;font-size:17px}.panel h3{font-size:15px;margin:20px 0 10px}.panel-head{margin-bottom:18px}.search{max-width:260px}.table-wrap{overflow:auto}table{width:100%;border-collapse:collapse;text-align:left}th,td{padding:13px;border-bottom:1px solid #edf1f7}th{background:#f5f7fb;color:#71839a;font-weight:500}td small{display:block;color:#71839a;margin-top:4px}.empty{text-align:center;color:#8a9ab2}.detail-grid{display:grid;grid-template-columns:1fr 1fr;gap:30px}.version-row,.resource-row,.case-row,.run-row{padding:10px;border-bottom:1px solid #edf1f7}.version-row{cursor:pointer}.version-row.active{background:#edf3ff;color:#2454da}.version-actions{justify-content:flex-start;margin:12px 0}.markdown,.result,.run-row pre{background:#f5f7fb;padding:12px;border-radius:6px;white-space:pre-wrap;word-break:break-word;max-height:300px;overflow:auto}.run-row span{margin-left:10px;color:#71839a;font-size:12px}.run-row pre{font-size:12px}.asset-form{display:grid;gap:8px;margin:12px 0}.case-row span{flex:1;color:#71839a}.notice{padding:10px 14px;background:#eef8f2;color:#16804b;border-radius:6px;margin-bottom:14px}.notice button,.error button{float:right}.overlay{position:fixed;inset:0;background:#17223b88;display:grid;place-items:center;z-index:50;padding:20px}.modal{background:white;padding:24px;border-radius:10px;width:min(530px,100%);max-height:92vh;overflow:auto}.modal.wide{width:min(850px,100%)}.modal-head,.modal-footer{display:flex;justify-content:space-between;align-items:center;gap:12px}.modal-footer{justify-content:flex-end;margin-top:20px}.modal label,.detail label{display:block;margin:12px 0;color:#536882}.modal label input:not([type=checkbox]),.modal textarea,.modal select,.detail label input,.detail label select,.detail label textarea{display:block;width:100%;margin-top:5px}.editor{font-family:monospace}.two{display:grid;grid-template-columns:1fr 1fr;gap:16px}.secondary,.button{border:1px solid #d6e2f4;border-radius:6px;padding:7px 12px;cursor:pointer;background:white} @media(max-width:900px){.detail-grid,.two{grid-template-columns:1fr}}
</style>
