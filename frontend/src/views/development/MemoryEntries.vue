<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue';
import { message } from 'ant-design-vue';
import { searchMemoryEntries, confirmMemoryEntry, removeMemoryEntry, updateMemoryEntry, forgetMemorySubject, listMemoryEntryHistory, getMemoryEventCandidates, resolveMemoryEvent, type MemoryEntry, type MemoryEntryHistory, type MemoryRule } from '@/services/memoryLibrary';
import { getRequestErrorMessage } from '@/utils/requestError';
import { formatDateTime } from '@/utils/date';
const props = defineProps<{
    libraryId: string;
    rules: MemoryRule[];
    initialUserId?: string;
}>();
function ruleName(id: string) {
    const rule = props.rules.find(function (item) { return item.ruleId === id; });
    return rule?.name || '';
}
/** 查询画像字段的取值方式，用于标出单值画像当前值和被替代的旧值。 */
function isSingleProfileEntry(entry: MemoryEntry) {
    if (entry.type !== 'PROFILE' || !entry.fieldCode) return false;
    const rule = props.rules.find(function (item) { return item.ruleId === entry.ruleId; });
    const field = rule?.fields.find(function (item) { return item.code === entry.fieldCode; });
    return !!field && field.cardinality !== 'MULTI';
}
const filter = reactive({ externalUserId: props.initialUserId || '', keyword: '', type: '', page: 1 });
const rows = ref<MemoryEntry[]>([]);
const total = ref(0);
const loading = ref(false);
const error = ref('');
const editing = ref<MemoryEntry | null>(null);
const editSaving = ref(false);
const forgetting = ref(false);
const editError = ref('');
const historyOpen = ref(false);
const historyLoading = ref(false);
const historyError = ref('');
const historyRows = ref<MemoryEntryHistory[]>([]);
const historyEntry = ref<MemoryEntry | null>(null);
const resolveOpen = ref(false);
const resolveLoading = ref(false);
const resolveSaving = ref(false);
const resolveError = ref('');
const resolveEntry = ref<MemoryEntry | null>(null);
const resolveCandidates = ref<MemoryEntry[]>([]);
const resolveTarget = ref('');
const historyNames: Record<string, string> = { UPDATE: '修改', CANCEL: '取消', COMPLETE: '完成', RETRACT: '撤销', REPLACE: '替换', MANUAL_UPDATE: '手动修改' };
const editForm = reactive({ content: '', eventTime: '', eventState: 'UNKNOWN' });
const statusNames: Record<string, string> = { ACTIVE: '有效', PENDING: '待确认', DEFERRED: '待自动关联', EXPIRED: '已过期', SUPERSEDED: '已替代' };
const statusTagColors: Record<string, string> = { ACTIVE: 'green', PENDING: 'gold', DEFERRED: 'orange', EXPIRED: 'default', SUPERSEDED: 'volcano' };
const historyColors: Record<string, string> = { UPDATE: 'blue', CANCEL: 'red', COMPLETE: 'green', RETRACT: 'orange', REPLACE: 'purple', MANUAL_UPDATE: 'cyan' };
const eventNames: Record<string, string> = { DONE: '已发生', PLANNED: '计划', CANCELLED: '已取消', UNKNOWN: '时间或状态待核实' };
const typeNames = { FACT: '事实', EVENT: '事件', PROFILE: '画像', SKILL: '技能' };
const operationNames: Record<string, string> = { UPDATE: '改期', CANCEL: '取消', COMPLETE: '完成' };
const columns = [
    { title: '实体与来源', key: 'source', width: 190 }, { title: '规则与类型', key: 'rule', width: 220 },
    { title: '内容', key: 'content' }, { title: '状态与有效期', key: 'status', width: 160 },
    { title: '操作', key: 'action', width: 180 },
];
/** 使用浅色标签区分记忆类型，同时保持文字对比清晰。 */
const typeTagColors: Record<string, string> = { FACT: 'blue', EVENT: 'purple', PROFILE: 'cyan', SKILL: 'green' };
let version = 0;
async function load(page = 1) {
    const request = ++version;
    loading.value = true;
    filter.page = page;
    error.value = '';
    try {
        const result = await searchMemoryEntries(props.libraryId, { ...filter });
        if (request === version) {
            rows.value = result.data.items;
            total.value = result.data.total;
        }
    }
    catch (e) {
        if (request === version)
            error.value = getRequestErrorMessage(e, '查询失败');
    }
    finally {
        if (request === version)
            loading.value = false;
    }
}
async function change(row: MemoryEntry, confirm: boolean) {
    try {
        await (confirm ? confirmMemoryEntry : removeMemoryEntry)(props.libraryId, row.entryId);
        await load(!confirm && rows.value.length === 1 ? Math.max(1, filter.page - 1) : filter.page);
    }
    catch (e) {
        error.value = getRequestErrorMessage(e, '操作失败，请重试');
    }
}
async function forgetSubject() {
    const entityId = filter.externalUserId;
    if (!entityId.trim() || forgetting.value)
        return;
    forgetting.value = true;
    error.value = '';
    try {
        const result = await forgetMemorySubject(props.libraryId, entityId);
        message.success(`已清除 ${result.data.deletedCount} 条长期记忆`);
        await load();
    }
    catch (e) {
        error.value = getRequestErrorMessage(e, '清除失败，请重试');
    }
    finally {
        forgetting.value = false;
    }
}
async function showHistory(row: MemoryEntry) {
    historyEntry.value = row;
    historyRows.value = [];
    historyError.value = '';
    historyOpen.value = true;
    historyLoading.value = true;
    try {
        const result = await listMemoryEntryHistory(props.libraryId, row.entryId);
        historyRows.value = result.data;
    }
    catch (e) {
        historyError.value = getRequestErrorMessage(e, '查询变更历史失败');
    }
    finally {
        historyLoading.value = false;
    }
}
/** 管理员核实事件归属后再执行变更。 */
async function beginResolve(row: MemoryEntry) {
    resolveEntry.value = row; resolveOpen.value = true; resolveLoading.value = true;
    resolveCandidates.value = []; resolveTarget.value = ''; resolveError.value = '';
    try { resolveCandidates.value = (await getMemoryEventCandidates(props.libraryId, row.entryId)).data; }
    catch (e) { resolveError.value = getRequestErrorMessage(e, '读取候选事件失败'); }
    finally { resolveLoading.value = false; }
}
async function confirmResolve() {
    if (!resolveEntry.value || !resolveTarget.value || resolveSaving.value) return;
    resolveSaving.value = true; resolveError.value = '';
    try {
        await resolveMemoryEvent(props.libraryId, resolveEntry.value.entryId, resolveTarget.value);
        resolveOpen.value = false; message.success('事件变更已关联'); await load(filter.page);
    } catch (e) { resolveError.value = getRequestErrorMessage(e, '关联失败，请刷新候选后重试'); }
    finally { resolveSaving.value = false; }
}
function beginEdit(row: MemoryEntry) {
    editing.value = row;
    editError.value = '';
    Object.assign(editForm, { content: row.content, eventTime: row.eventTime || '', eventState: row.eventState || 'UNKNOWN' });
}
async function saveEdit() {
    if (!editing.value || editSaving.value)
        return;
    if (!editForm.content.trim()) {
        editError.value = '请输入记忆内容';
        return;
    }
    editSaving.value = true;
    editError.value = '';
    try {
        await updateMemoryEntry(props.libraryId, editing.value.entryId, { ...editForm, content: editForm.content.trim() });
        editing.value = null;
        await load(filter.page);
    }
    catch (e) {
        editError.value = getRequestErrorMessage(e, '修改失败，请重试');
    }
    finally {
        editSaving.value = false;
    }
}
onMounted(function () {
    return load();
});
</script>
<template>
  <a-space wrap style="margin-bottom: 16px">
    <a-input v-model:value="filter.externalUserId" allow-clear placeholder="实体 ID / userId（第三方提供）" :maxlength="120" @press-enter="load()" />
    <a-select v-model:value="filter.type" style="width:125px">
      <a-select-option value="">全部类型</a-select-option>
      <a-select-option v-for="(name, code) in typeNames" :key="code" :value="code">{{ name }}</a-select-option>
    </a-select>
    <a-input v-model:value="filter.keyword" allow-clear placeholder="内容或画像字段名称" @press-enter="load()" />
    <a-button type="primary" :loading="loading" @click="load()">检索</a-button>
    <a-popconfirm title="将清除本记忆库中该实体的全部长期条目并取消旧抽取任务；短期会话和备份需另行清理。确认继续？" @confirm="forgetSubject">
      <a-button danger :loading="forgetting" :disabled="!filter.externalUserId.trim()">清除该实体长期记忆</a-button>
    </a-popconfirm>
  </a-space>
  <a-alert v-if="error" type="error" :message="error" />
  <a-table v-else class="memory-entry-table" :data-source="rows" :columns="columns" :loading="loading" row-key="entryId" size="small"
    :scroll="{ x: 960 }" :pagination="{ current: filter.page, pageSize: 20, total, showSizeChanger: false, onChange: load }">
    <template #bodyCell="{ column, record }">
      <template v-if="column.key === 'source'">
        <a-tooltip :title="record.subjectRef"><span class="entry-subject">{{ record.subjectRef.slice(0, 12) }}…</span></a-tooltip>
        <div class="entry-source-meta">{{ String(record.agentId) === '0' ? '本地模拟测试' : '智能体 ' + record.agentId }}</div>
        <a-tooltip :title="record.sourceId"><span class="entry-source-time">{{ formatDateTime(record.capturedAt) }}</span></a-tooltip>
      </template>
      <template v-if="column.key === 'rule'">
        <div class="entry-rule">
          <a-tag :color="typeTagColors[record.type] || 'default'">{{ typeNames[record.type as keyof typeof typeNames] || record.type }}</a-tag>
          <span class="entry-rule-name">{{ ruleName(record.ruleId) || '未关联规则' }}</span>
        </div>
      </template>
      <template v-if="column.key === 'content'">
        <div v-if="record.fieldName" class="entry-field">
          {{ record.fieldName }}<span v-if="record.fieldCode" class="entry-field-code">· {{ record.fieldCode }}</span>
        </div>
        <div v-if="record.type === 'EVENT'" class="entry-event-time">
          {{ eventNames[record.eventState] }} {{ record.eventTime }}
          <span v-if="record.eventStartDate">（解析为 {{ record.eventStartDate }}<template v-if="record.eventTimePrecision !== 'DAY'"> 至 {{ record.eventEndDate }}之前</template> · {{ record.eventTimezone }}）</span>
        </div>
        <div class="entry-content">{{ record.content }}</div>
      </template>
      <template v-if="column.key === 'status'">
        <div class="entry-status">
          <a-tag :color="statusTagColors[record.status] || 'default'">{{ statusNames[record.status] || record.status }}</a-tag>
          <a-tag v-if="record.type === 'PROFILE' && isSingleProfileEntry(record) && record.status === 'ACTIVE'" color="green">当前单值</a-tag>
          <a-tag v-if="record.type === 'PROFILE' && isSingleProfileEntry(record) && record.status === 'SUPERSEDED'" color="volcano">单值旧值</a-tag>
        </div>
        <div v-if="record.type === 'PROFILE' && isSingleProfileEntry(record) && record.status === 'SUPERSEDED'" class="entry-replacement-note">已被后续画像值替代，历史仍保留</div>
        <div class="entry-expiry">{{ record.expiresAt ? formatDateTime(record.expiresAt) : '永不过期' }}</div>
      </template>
      <template v-if="column.key === 'action'">
        <a-space class="entry-actions" :size="8" wrap>
          <a v-if="record.status === 'ACTIVE' || record.status === 'PENDING'" @click="beginEdit(record)">编辑</a>
          <a v-if="record.status === 'DEFERRED' && record.type === 'EVENT' && operationNames[record.deferredOperation]" @click="beginResolve(record)">关联事件</a>
          <a @click="showHistory(record)">历史</a>
          <a-popconfirm v-if="record.status === 'PENDING'" title="确认后会用于召回，同字段的原值将被替代。" @confirm="change(record, true)"><a>确认</a></a-popconfirm>
          <a-popconfirm title="永久删除此条记忆？" @confirm="change(record, false)"><a>删除</a></a-popconfirm>
        </a-space>
      </template>
    </template>
  </a-table>
  <a-modal v-model:open="historyOpen" title="记忆变更历史" :footer="null">
    <a-alert v-if="historyError" type="error" :message="historyError" show-icon />
    <a-spin :spinning="historyLoading">
      <div v-if="historyEntry" class="history-current">
        <span class="history-label">当前内容</span>
        <div>{{ historyEntry.content }}</div>
      </div>
      <a-empty v-if="!historyLoading && !historyRows.length" description="暂无变更历史" />
      <a-list v-else class="history-list" :data-source="historyRows" size="small">
        <template #renderItem="{ item }">
          <a-list-item>
            <div class="history-item">
              <div class="history-heading">
                <a-tag :color="historyColors[item.operation] || 'default'">{{ historyNames[item.operation] || item.operation }}</a-tag>
                <span>{{ formatDateTime(item.sourceTime) }}</span>
              </div>
              <div class="history-previous">
                <span class="history-label">变更前</span>
                <div class="history-content">{{ item.previousContent || '（无历史正文）' }}</div>
              </div>
              <div v-if="item.previousEventTime" class="history-event-meta">原时间：{{ item.previousEventTime }}<template v-if="item.previousStartDate">（{{ item.previousStartDate }}）</template></div>
              <a-tooltip v-if="item.sourceId" :title="item.sourceId"><span class="history-source">来源 {{ item.sourceId.slice(0, 12) }}…</span></a-tooltip>
            </div>
          </a-list-item>
        </template>
      </a-list>
    </a-spin>
  </a-modal>
  <a-modal v-model:open="resolveOpen" title="关联待处理事件变更" ok-text="确认关联" cancel-text="取消"
    :confirm-loading="resolveSaving" :ok-button-props="{ disabled: resolveLoading || !resolveTarget }" @ok="confirmResolve">
    <a-alert v-if="resolveError" type="error" :message="resolveError" show-icon style="margin-bottom: 12px" />
    <a-alert type="info" show-icon message="请先核对用户原话与目标事件。确认后会按原话中的操作更新事件并保存历史。" style="margin-bottom: 12px" />
    <p v-if="resolveEntry">变更：{{ operationNames[resolveEntry.deferredOperation || ''] }} · {{ resolveEntry.content }}</p>
    <a-spin :spinning="resolveLoading">
      <a-empty v-if="!resolveLoading && !resolveCandidates.length" description="同一实体和规则下没有可关联的有效事件" />
      <a-radio-group v-else v-model:value="resolveTarget" style="width: 100%">
        <a-radio v-for="item in resolveCandidates" :key="item.entryId" :value="item.entryId" style="display: block; height: auto; white-space: normal; margin: 12px 0">
          {{ item.content }} <span v-if="item.eventStartDate">（{{ item.eventStartDate }}）</span>
        </a-radio>
      </a-radio-group>
    </a-spin>
  </a-modal>
  <a-modal :open="!!editing" title="编辑记忆" :confirm-loading="editSaving" @ok="saveEdit" @cancel="editing = null">
    <a-alert v-if="editError" type="error" :message="editError" show-icon style="margin-bottom: 12px" />
    <a-alert type="info" show-icon message="修改后保留原状态和有效期；旧的异步抽取不会覆盖此次修改。" style="margin-bottom: 16px" />
    <a-form layout="vertical">
      <a-form-item label="记忆内容" required>
        <a-textarea v-model:value="editForm.content" :maxlength="1000" :rows="4" show-count />
      </a-form-item>
      <template v-if="editing?.type === 'EVENT'">
        <a-form-item label="事件时间（原始表达）">
          <a-input v-model:value="editForm.eventTime" :maxlength="80" placeholder="例如：下周一" />
        </a-form-item>
        <a-form-item label="事件状态">
          <a-select v-model:value="editForm.eventState">
            <a-select-option value="PLANNED">计划</a-select-option>
            <a-select-option value="DONE">已发生</a-select-option>
            <a-select-option value="CANCELLED">已取消</a-select-option>
            <a-select-option value="UNKNOWN">待核实</a-select-option>
          </a-select>
        </a-form-item>
      </template>
    </a-form>
  </a-modal>
</template>

<style scoped>
/* 让表格单元格的内容有呼吸空间，窄屏时由表格横向滚动承载。 */
.memory-entry-table :deep(.ant-table-cell) { vertical-align: top; padding-top: 12px; padding-bottom: 12px; }
.entry-subject { font-variant-numeric: tabular-nums; color: #2456a6; }
.entry-source-meta, .entry-source-time, .entry-expiry { display: block; color: #64748b; font-size: 12px; line-height: 1.65; overflow-wrap: anywhere; }
.entry-rule { display: flex; align-items: flex-start; gap: 7px; min-width: 0; }
.entry-rule :deep(.ant-tag) { flex: 0 0 auto; margin-inline-end: 0; white-space: nowrap; }
.entry-rule-name { min-width: 0; line-height: 1.65; overflow-wrap: anywhere; }
.entry-field { margin-bottom: 3px; color: #26364b; font-weight: 600; line-height: 1.6; overflow-wrap: anywhere; }
.entry-field-code { margin-left: 4px; color: #64748b; font-weight: 400; }
.entry-event-time { margin-bottom: 3px; color: #53657d; line-height: 1.6; overflow-wrap: anywhere; }
.entry-content { line-height: 1.75; white-space: pre-wrap; overflow-wrap: anywhere; }
.entry-status { display: flex; flex-wrap: wrap; align-items: center; gap: 4px; }
.entry-status :deep(.ant-tag) { margin-inline-end: 0; white-space: nowrap; }
.entry-expiry { margin-top: 4px; }
.entry-replacement-note { margin-top: 4px; color: #9a3412; font-size: 12px; line-height: 1.6; }
.entry-actions { display: flex; flex-wrap: wrap; row-gap: 4px; }
.history-current { margin: 12px 0 18px; padding: 12px 14px; border: 1px solid #bfdbfe; border-radius: 8px; background: #eff6ff; line-height: 1.75; overflow-wrap: anywhere; }
.history-label { display: block; margin-bottom: 4px; color: #64748b; font-size: 12px; font-weight: 600; }
.history-list :deep(.ant-list-item) { padding: 12px 0; }
.history-item { width: 100%; padding: 12px 14px; border: 1px solid #e2e8f0; border-radius: 8px; background: #fff; }
.history-heading { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; margin-bottom: 10px; color: #64748b; font-size: 12px; }
.history-heading :deep(.ant-tag) { margin-inline-end: 0; }
.history-previous { padding: 10px 12px; border-radius: 6px; background: #f8fafc; line-height: 1.7; overflow-wrap: anywhere; }
.history-content { color: #334155; white-space: pre-wrap; }
.history-event-meta, .history-source { display: block; margin-top: 8px; color: #64748b; font-size: 12px; line-height: 1.6; overflow-wrap: anywhere; }
</style>
