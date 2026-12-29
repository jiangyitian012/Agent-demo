<script setup>
import { computed, ref, watch } from 'vue'
import { request, jsonRequest } from '../api'

const props = defineProps({ keys: { type: Array, required: true }, editable: Boolean })
const activeKeys = computed(function () { return props.keys.filter(function (item) { return item.enabled }) })
const keyId = ref('')
const rows = ref([])
const error = ref('')
const notice = ref('')
const busy = ref(false)
let serial = 0

/** 切换凭据后丢弃旧请求，防止把上一个接入方的授权错误显示在当前列表。 */
async function load() {
  const current = ++serial
  error.value = ''
  notice.value = ''
  rows.value = []
  if (!keyId.value) return
  try {
    const data = await request('/access-keys/' + keyId.value + '/rag')
    if (current === serial) rows.value = data
  } catch (cause) {
    if (current === serial) error.value = cause.message
  }
}

/** 切换权限模式时清空可能冲突的旧范围，不能让全文召回绕过字段限制。 */
function chooseMode(row, enabled) {
  row.allowText = false
  row.allowStats = false
  row.window = enabled ? {
    tableId: 0, firstRow: null, lastRow: null, columnIds: [], allowStats: false, allowRows: false, allowGroup: false
  } : null
}

/** 切换工作表后，仅保留刚选中的表格编号。 */
function changeTable(row, value) {
  chooseMode(row, true)
  row.window.tableId = Number(value)
}

function columnsFor(row) {
  const sheet = row.tables.find(function (table) { return table.tableId === row.window.tableId })
  return sheet?.columns ?? []
}

/** 服务端会再次校验智能体和知识库绑定。失败时恢复已保存状态。 */
async function save(row) {
  if (busy.value || !props.editable) return
  busy.value = true
  notice.value = ''
  error.value = ''
  try {
    const body = row.window ? { window: row.window } : { allowText: row.allowText, allowStats: row.allowStats }
    await request('/access-keys/' + keyId.value + '/rag/' + row.versionId, jsonRequest('PUT', body))
    notice.value = row.title + ' · ' + row.versionNo + ' 的授权已更新'
  } catch (cause) {
    await load()
    error.value = cause.message
  } finally {
    busy.value = false
  }
}

watch(activeKeys, function (available) {
  if (!available.some(function (key) { return key.id === keyId.value })) {
    keyId.value = ''
    void load()
  }
})
</script>

<template>
  <section class="rag-grants">
    <h3>第三方知识授权</h3>
    <p>自动导入的版本默认关闭对外访问。全文召回可能包含原始表格行和个人信息。只需汇总时，请仅允许统计。发布新版本后需重新授权。</p>
    <label>接入凭据
      <select v-model="keyId" :disabled="busy" @change="load">
        <option value="">请选择</option>
        <option v-for="key in activeKeys" :key="key.id" :value="key.id">{{ key.name }} · 智能体 {{ key.agentId }}</option>
      </select>
    </label>
    <p v-if="error" class="error">{{ error }}</p>
    <p v-else-if="notice" role="status">{{ notice }}</p>
    <p v-if="keyId && !rows.length && !error">暂无已发布的自动导入版本。</p>
    <div v-for="row in rows" :key="row.versionId" class="grant">
      <strong>{{ row.title }} · {{ row.versionNo }} · #{{ row.versionId }}</strong>
      <label v-if="row.tables?.length"><input type="checkbox" :checked="!!row.window"
        :disabled="busy || !editable" @change="chooseMode(row, $event.target.checked)">限制行列</label>
      <template v-if="!row.window">
        <label><input type="checkbox" v-model="row.allowText" :disabled="busy || !editable">全文召回</label>
        <label><input type="checkbox" v-model="row.allowStats" :disabled="busy || !editable">全表统计</label>
      </template>
      <fieldset v-else :disabled="busy || !editable" class="rag-window">
        <legend>按原始行号与字段授权</legend>
        <p>保存后停止该版本的全文召回。授权只对当前凭据生效，分组可能暴露字段的原值。</p>
        <label>工作表<select aria-label="授权工作表" :value="row.window.tableId"
            @change="changeTable(row, $event.target.value)">
          <option :value="0">请选择</option>
          <option v-for="table in row.tables" :key="table.tableId" :value="table.tableId"
            :disabled="!table.complete || table.complexHeader">{{ table.sheetName }} #{{ table.tableId }} · 表头第 {{ table.headerRow }} 行 · {{ table.rowCount }} 条数据{{ table.complexHeader ? '（结构不确定）' : '' }}</option>
        </select></label>
        <label>起始行<input type="number" min="2" max="1048576" v-model.number="row.window.firstRow"></label>
        <label>结束行<input type="number" min="2" max="1048576" v-model.number="row.window.lastRow"></label>
        <div class="scope-cols">
          <label v-for="column in columnsFor(row)" :key="column.columnId">
            <input type="checkbox" :disabled="!column.reliable" :value="column.columnId" v-model="row.window.columnIds">
            {{ column.header }} #{{ column.columnId }}
          </label>
        </div>
        <label><input type="checkbox" v-model="row.window.allowRows">允许明细</label>
        <label><input type="checkbox" v-model="row.window.allowStats"
          @change="row.window.allowGroup = false">范围内统计</label>
        <label><input type="checkbox" :disabled="!row.window.allowStats" v-model="row.window.allowGroup">允许分组</label>
      </fieldset>
      <button v-if="editable" class="primary" :disabled="busy" @click="save(row)">保存授权</button>
    </div>
  </section>
</template>

<style scoped>
.rag-grants { margin: 22px 0; padding: 18px; border-radius: 10px; background: #f6f9ff; border: 1px solid #dce7f8; }
.rag-grants p { color: #526781; font-size: 13px; line-height: 1.7; }
.rag-grants .error { color: #b91c1c; }
.rag-grants select { min-width: 230px; width: auto; max-width: 100%; margin-left: 8px; }
.grant { display: flex; align-items: center; gap: 16px; flex-wrap: wrap; padding: 14px 0; }
.grant strong { flex: 1; min-width: 140px; overflow-wrap: anywhere; }
.grant label { display: flex; align-items: center; gap: 6px; }
.grant input { width: auto; }
.rag-window { width: 100%; min-width: 0; border: 1px solid #d2dfef; background: white; border-radius: 8px; padding: 14px; }
.rag-window legend { font-weight: 600; font-size: 14px; }
.rag-window label { display: inline-flex; align-items: center; margin: 4px 12px 4px 0; gap: 6px; }
.rag-window input[type="number"] { width: 105px; }
.scope-cols { padding: 8px 0; margin: 10px 0; border-block: 1px solid #e3eaf5; }
</style>
