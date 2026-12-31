<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { message } from 'ant-design-vue'
import { http } from '@/services/request'

interface FieldInfo {
  columnId: number
  header: string
  reliable: boolean
}
interface TableInfo {
  tableId: number
  sheetName: string
  complete: boolean
  complexHeader: boolean
  columns: FieldInfo[]
}
interface RowCell {
  columnId: number
  type: string
  rawValue: string
}
interface TableRow {
  sourceRow: number
  cells: RowCell[]
}
interface QueryResult {
  count: number
  scannedRows: number
  page: number
  pageSize: number
  columns: FieldInfo[]
  rows: TableRow[]
}
interface AggregateResult {
  operation: string
  value: string
  exact: boolean
  rounding: string
  valueCount: number
  count: number
  groups: {group:string,groupType:string,value:string | null,count:number,exact:boolean}[]
  emptyRows: number
  scannedRows: number
  header: string
}

const props = defineProps<{ versionId: number }>()
const visible = ref(false)
const loading = ref(false)
const tables = ref<TableInfo[]>([])
const tableId = ref<number | undefined>()
const columnId = ref<number | undefined>()
interface FilterForm {
  columnId?: number
  op: 'EQ' | 'IN' | 'NUMBER_RANGE' | 'DATE_RANGE'
  value: string
  min: string
  max: string
}
const filters = ref<FilterForm[]>([])
const order = ref('ASC')
const groupBy = ref<number>()
const operations: Record<string, string> = {
  COUNT_ROWS: '行数', COUNT_VALUES: '非空值数', COUNT_DISTINCT: '去重值数',
  SUM: '求和', MIN: '最小值', MAX: '最大值', AVG: '平均值'
}

/** 同一行需满足全部筛选条件，未添加条件时查询全部授权行。 */
function addFilter() {
  if (filters.value.length < 8) filters.value.push({ columnId: columnId.value, op: 'EQ', value: '', min: '', max: '' })
}
const result = ref<QueryResult | null>(null)
const aggregateResult = ref<AggregateResult | null>(null)
const mode = ref<'rows' | 'aggregate'>('rows')
const operation = ref('SUM')
const pageSize = 10
let queryGeneration = 0

/** 筛选条件一旦改变，旧响应和旧结果不再代表当前查询。 */
watch([tableId, columnId, filters, mode, operation, order, groupBy], function () {
  queryGeneration++
  result.value = null
  aggregateResult.value = null
}, { deep: true })

/** 当前所选表格；不可可靠计算的表格不能发起查询。 */
const currentTable = computed(function () {
  return tables.value.find(function (table) { return table.tableId === tableId.value })
})

/** 表头列表只供选择，服务端仍会再次验证表格、字段、版本和权限。 */
const fieldOptions = computed(function () {
  const options: { label: string, value: number, disabled: boolean }[] = []
  for (const field of currentTable.value?.columns || []) {
    options.push({ label: field.header || '空表头', value: field.columnId, disabled: !field.reliable })
  }
  return options
})

/** 动态生成行表头，并显示源文件的原始行号。 */
const columns = computed(function () {
  const items: { title: string, dataIndex: string, key: string, width?: number }[] = [
    { title: '原始行号', dataIndex: 'sourceRow', key: 'sourceRow', width: 100 }
  ]
  for (const field of result.value?.columns || []) {
    items.push({ title: field.header || '空表头', dataIndex: 'field' + field.columnId, key: 'field' + field.columnId })
  }
  return items
})

/** 将按列保存的原值转换为表格行；空值与缺失值使用不同提示。 */
const rows = computed(function () {
  const items: Record<string, string | number>[] = []
  for (const source of result.value?.rows || []) {
    const row: Record<string, string | number> = { sourceRow: source.sourceRow }
    for (const cell of source.cells) {
      row['field' + cell.columnId] = cell.type === 'MISSING' ? '（缺失）' : cell.rawValue === '' ? '（空值）' : cell.rawValue
    }
    items.push(row)
  }
  return items
})

/** 打开当前版本的表格快照，不读取或保存原文到浏览器持久存储。 */
async function open() {
  visible.value = true
  loading.value = true
  result.value = null
  aggregateResult.value = null
  mode.value = 'rows'
  filters.value = []
  tables.value = []
  groupBy.value = undefined
  order.value = 'ASC'
  tableId.value = undefined
  columnId.value = undefined
  try {
    const response = await http.get<TableInfo[]>('/knowledge/rag/tables', { versionId: props.versionId })
    tables.value = response.data || []
    for (const table of tables.value) {
      if (table.complete && !table.complexHeader) {
        tableId.value = table.tableId
        break
      }
    }
  } catch (error) {
    message.error(error instanceof Error ? error.message : '读取表格失败')
  } finally {
    loading.value = false
  }
}

/** 切换来源后清除旧结果，避免把不同表格的内容混在一起。 */
function changeTable() {
  columnId.value = undefined
  groupBy.value = undefined
  filters.value = []
  result.value = null
  aggregateResult.value = null
}

/**
 * 把条件转为服务端定义的白名单计划。传递原值时保留前导零和空格。
 * 页面只展示本次请求的结果，避免用户切换字段时旧结果覆盖新条件。
 *
 * @param page 请求页码，统计模式始终计算整个授权快照
 */
async function runQuery(page: number) {
  if (loading.value) return
  if (!tableId.value || !columnId.value) {
    message.warning('请选择表格和目标字段')
    return
  }
  const conditions: Record<string, unknown>[] = []
  for (const item of filters.value) {
    if (!item.columnId) return message.warning('请选择筛选字段')
    const condition: Record<string, unknown> = { columnId: item.columnId, op: item.op }
    if (item.op === 'EQ') condition.value = item.value
    else if (item.op === 'IN') condition.values = item.value.split('\n')
    else {
      if (!item.min && !item.max) return message.warning('请至少填写一个区间端点')
      if (item.min) condition.min = item.min
      if (item.max) condition.max = item.max
    }
    conditions.push(condition)
  }
  const generation = queryGeneration
  const detail = mode.value === 'rows'
  loading.value = true
  try {
    const response = await http.post<QueryResult & AggregateResult>('/knowledge/rag/tables/' + tableId.value + '/query', {
      operation: detail ? 'ROWS' : operation.value, columnId: columnId.value,
      groupBy: detail ? undefined : groupBy.value, filters: conditions, page, pageSize, order: order.value
    })
    if (generation !== queryGeneration) return
    if (detail) result.value = response.data
    else aggregateResult.value = response.data
  } catch (error) {
    if (generation === queryGeneration) {
      result.value = null
      aggregateResult.value = null
      message.error(error instanceof Error ? error.message : '查询失败')
    }
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <span>
    <a-button size="small" @click="open">表格查询</a-button>
    <a-modal v-model:open="visible" title="表格精确查询" :footer="null" :width="980">
      <p class="tip">原值匹配区分大小写和前后空格。Word 嵌套表请按父行、列号选择独立子表。只有结构可靠的数值列可以求和或计算平均值。</p>
      <a-radio-group v-model:value="mode" style="margin-bottom: 12px">
        <a-radio-button value="rows">精确筛选</a-radio-button>
        <a-radio-button value="aggregate">全表与分组统计</a-radio-button>
      </a-radio-group>
      <br>
      <a-space wrap>
        <a-select v-model:value="tableId" placeholder="选择表格" style="width: 220px" @change="changeTable">
          <a-select-option v-for="table in tables" :key="table.tableId" :value="table.tableId" :disabled="!table.complete || table.complexHeader">
            {{ table.sheetName }}{{ !table.complete || table.complexHeader ? '（不可精确查询）' : '' }}
          </a-select-option>
        </a-select>
        <a-select v-model:value="columnId" :options="fieldOptions" placeholder="选择字段" style="width: 200px" />
        <a-select v-if="mode === 'rows'" v-model:value="order" style="width: 150px">
          <a-select-option value="ASC">原始行号升序</a-select-option>
          <a-select-option value="DESC">原始行号降序</a-select-option>
        </a-select>
        <template v-else>
          <a-select v-model:value="operation" style="width: 130px">
            <a-select-option v-for="(label, code) in operations" :key="code" :value="code">{{ label }}</a-select-option>
          </a-select>
          <a-select v-model:value="groupBy" allow-clear :options="fieldOptions" placeholder="按字段分组（可选）" style="width: 190px" />
        </template>
        <a-button type="primary" :loading="loading" @click="runQuery(1)">{{ mode === 'rows' ? '查询' : '统计' }}</a-button>
      </a-space>
      <p class="tip">所有条件同时满足才计入，区间包含两端。未设置条件时覆盖整张表，包含隐藏行。</p>
      <div v-for="(item, index) in filters" :key="index" class="filter">
        <a-select v-model:value="item.columnId" :options="fieldOptions" placeholder="筛选字段" />
        <a-select v-model:value="item.op">
          <a-select-option value="EQ">原值等于</a-select-option>
          <a-select-option value="IN">属于集合</a-select-option>
          <a-select-option value="NUMBER_RANGE">数值区间</a-select-option>
          <a-select-option value="DATE_RANGE">时间区间</a-select-option>
        </a-select>
        <a-input v-if="item.op === 'EQ'" v-model:value="item.value" placeholder="完整原值，保留空格" />
        <a-textarea v-else-if="item.op === 'IN'" v-model:value="item.value" placeholder="每行一个原值" :rows="2" />
        <a-input-group v-else compact>
          <a-input v-model:value="item.min" style="width: 50%" :placeholder="item.op === 'DATE_RANGE' ? '起始 2026-09-08 00:00:00' : '最小值'" />
          <a-input v-model:value="item.max" style="width: 50%" :placeholder="item.op === 'DATE_RANGE' ? '截止 2026-09-08 23:59:59' : '最大值'" />
        </a-input-group>
        <a-button type="link" danger @click="filters.splice(index, 1)">移除</a-button>
      </div>
      <a-button :disabled="!tableId || filters.length >= 8" @click="addFilter">添加条件</a-button>
      <a-empty v-if="!loading && !tables.length" description="当前版本没有可查询的结构化表格" />
      <template v-if="result">
        <p class="tip">扫描 {{ result.scannedRows }} 行，匹配 {{ result.count }} 行。结果仅代表已解析并授权的文件版本。</p>
        <a-table :columns="columns" :data-source="rows" row-key="sourceRow" :pagination="false" :scroll="{ x: 'max-content' }" size="small" />
        <a-pagination :current="result.page" :page-size="result.pageSize" :total="result.count" :show-size-changer="false" @change="runQuery" />
      </template>
      <div v-if="aggregateResult" class="tip">
        <p>字段「{{ aggregateResult.header }}」的{{ operations[operation] }}：<strong>{{ aggregateResult.value ?? "没有可计算的值" }}</strong></p>
        <p>扫描 {{ aggregateResult.scannedRows }} 行，匹配 {{ aggregateResult.count }} 行，非空 {{ aggregateResult.valueCount }} 行，空值或缺失 {{ aggregateResult.emptyRows }} 行。</p>
        <div v-if="aggregateResult.groups.length" class="groups">
          <p v-for="(item, index) in aggregateResult.groups" :key="index">
            {{ item.group || ({ EMPTY: '（空单元格）', MISSING: '（缺失）' } as Record<string, string>)[item.groupType] || '（空文本）' }}
            · {{ item.count }} 行 · {{ operations[operation] }} {{ item.value ?? '无可计算值' }}{{ item.exact ? '' : '（四舍五入至 12 位小数）' }}
          </p>
        </div>
        <p v-if="!aggregateResult.exact">平均值保留 12 位小数，按四舍五入处理。</p>
      </div>
    </a-modal>
  </span>
</template>

<style scoped>
.filter { display: grid; grid-template-columns: 1fr 145px 2.5fr auto; gap: 8px; margin-bottom: 10px; }
.groups { max-height: 250px; overflow: auto; overflow-wrap: anywhere; }
@media (max-width: 720px) { .filter { grid-template-columns: 1fr 1fr; } }
.tip { margin: 14px 0; color: #61738f; line-height: 1.7; }
</style>
