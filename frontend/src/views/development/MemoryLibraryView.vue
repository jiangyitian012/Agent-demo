<script setup lang="ts">
import { HistoryOutlined, PlusOutlined, ProfileOutlined, SearchOutlined, SettingOutlined, TeamOutlined } from '@ant-design/icons-vue';
import LibraryHeader from '../content/LibraryHeader.vue';
import MemoryEntries from './MemoryEntries.vue';
import MemoryAudit from './MemoryAudit.vue';
import MemoryTasks from './MemoryTasks.vue';
import MemorySubjects from './MemorySubjects.vue';
import { parseProfileFieldImport } from './profileFieldImport';
import { computed, onMounted, reactive, ref } from 'vue';
import { message, Modal } from 'ant-design-vue';
import { shouldIgnoreRequestError } from '@/services/request';
import { http } from '@/services/request';
import { getRequestErrorMessage } from '@/utils/requestError';
import { formatDateTime } from '@/utils/date';
import { useUserStore } from '@/store/user';
import { createMemoryLibrary, createMemoryRule, deleteMemoryLibrary, deleteMemoryRule, listMemoryLibraries, listMemoryRules, updateMemoryLibrary, updateMemoryRule, getMemorySemantic, saveMemorySemantic, type MemoryLibrary, type MemoryRule, type MemoryRuleInput, type MemoryRuleType, type ProfileField, } from '@/services/memoryLibrary';
const userStore = useUserStore();
const canManage = computed(function () {
    return userStore.hasPermission('ai:memory-library:api:manage');
});
const loading = ref(false);
const saving = ref(false);
const libraries = ref<MemoryLibrary[]>([]);
const total = ref(0);
const page = ref(1);
const pageSize = ref(20);
const selected = ref<MemoryLibrary | null>(null);
const rules = ref<MemoryRule[]>([]);
let loadVersion = 0;
const loadError = ref('');
const saveError = ref('');
const ruleType = ref<MemoryRuleType>('FACT');
const visibleRules = computed(function () {
    return rules.value.filter(function (rule) {
        return rule.type === ruleType.value;
    });
});
const typeNames: Record<MemoryRuleType, string> = { FACT: '事实与事件记忆', PROFILE: '用户画像', SKILL: '技能记忆' };
/** 统一规则类别标签的色彩，便于在配置表中快速辨认。 */
const typeTagColors: Record<MemoryRuleType, string> = { FACT: 'blue', PROFILE: 'cyan', SKILL: 'green' };
const entriesOpen = ref(false);
const auditOpen = ref(false);
const tasksOpen = ref(false);
const subjectsOpen = ref(false);
const semanticOpen = ref(false);
const semanticLoading = ref(false);
const semanticSaving = ref(false);
const semanticError = ref('');
const semanticForm = reactive<{ enabled: boolean; embeddingModelId: number | null; rerankModelId: number | null; effectiveRerankModelId: number | null; eligibleCount: number; indexedCount: number }>({ enabled: false, embeddingModelId: null, rerankModelId: null, effectiveRerankModelId: null, eligibleCount: 0, indexedCount: 0 });
const semanticModels = ref<{ label: string; value: number }[]>([]);
const rerankModels = ref<{ label: string; value: number }[]>([]);
const libraryModal = ref(false);
const editingLibrary = ref<MemoryLibrary | null>(null);
const libraryForm = reactive({ name: '', description: '' });
const ruleDrawer = ref(false);
const importOpen = ref(false);
const importText = ref('');
const importError = ref('');
const editingRule = ref<MemoryRule | null>(null);
type EditableField = ProfileField & {
    key: number;
};
let fieldKey = 0;
const ruleForm = reactive<Omit<MemoryRuleInput, 'fields'> & {
    fields: EditableField[];
}>({
    type: 'FACT', name: '', description: '', instruction: '', autoUpdate: true,
    ttlDays: null, extractionMode: 'INSTRUCTION', fields: [],
});
const libraryColumns = [
    { title: '记忆库名称', dataIndex: 'name', key: 'name' },
    { title: '描述', dataIndex: 'description', key: 'description' },
    { title: '创建时间', dataIndex: 'createdAt', key: 'createdAt', width: 190, customRender: function (cell: { text: string }) { return formatDateTime(cell.text); } },
    { title: '操作', key: 'action', width: 205, align: 'right' as const },
];
const ruleColumns = [
    { title: '规则名称', dataIndex: 'name', key: 'name' },
    { title: '描述', dataIndex: 'description', key: 'description' },
    { title: '配置', key: 'config', width: 190 },
    { title: '操作', key: 'action', width: 140, align: 'right' as const },
];
const fieldColumns = [
    { title: '字段编码', key: 'code', width: 160 },
    { title: '字段名称', key: 'name', width: 150 },
    { title: '描述', key: 'description', width: 215 },
    { title: '初始值', key: 'initialValue', width: 180 },
    { title: '取值方式', key: 'cardinality', width: 130 },
    { title: '操作', key: 'action', width: 64 },
];
async function loadPage() {
    const version = ++loadVersion;
    const library = selected.value;
    loading.value = true;
    loadError.value = '';
    try {
        if (library) {
            const response = await listMemoryRules(library.libraryId);
            if (version === loadVersion)
                rules.value = response.data;
        }
        else {
            const response = await listMemoryLibraries(page.value, pageSize.value);
            if (version !== loadVersion)
                return;
            libraries.value = response.data.items;
            total.value = response.data.total;
        }
    }
    catch (error) {
        if (version !== loadVersion || shouldIgnoreRequestError(error))
            return;
        const reason = getRequestErrorMessage(error, '请稍后重试');
        loadError.value = (library ? '规则加载失败，' : '记忆库加载失败，') +
            (reason === '静态资源不存在' ? '请检查后端是否已部署记忆库接口' : reason);
    }
    finally {
        if (version === loadVersion)
            loading.value = false;
    }
}
function selectLibrary(library: MemoryLibrary) {
    selected.value = library;
    ruleType.value = 'FACT';
    rules.value = [];
    void loadPage();
}
async function openSemantic() {
    if (!selected.value) return;
    semanticOpen.value = true; semanticLoading.value = true; semanticError.value = '';
    try {
        const [config, models] = await Promise.all([getMemorySemantic(selected.value.libraryId), http.get<any[]>('/retrieval-models')]);
        Object.assign(semanticForm, config.data);
        semanticModels.value = models.data.filter(function (item) { return item.ready !== false && item.modelType === 'EMBEDDING'; }).map(function (item) { return { label: item.name + ' · ' + item.provider + ' · ' + item.dimension + ' 维', value: item.id }; });
        rerankModels.value = models.data.filter(function (item) { return item.ready !== false && item.modelType === 'RERANK'; }).map(function (item) { return { label: item.name, value: item.id }; });
    } catch (error) { semanticError.value = getRequestErrorMessage(error, '语义配置读取失败'); }
    finally { semanticLoading.value = false; }
}
async function persistSemantic() {
    if (!selected.value) return;
    if (semanticForm.enabled && !semanticForm.embeddingModelId) { semanticError.value = '请选择向量模型'; return; }
    semanticSaving.value = true; semanticError.value = '';
    try {
        await saveMemorySemantic(selected.value.libraryId, semanticForm.enabled, semanticForm.embeddingModelId, semanticForm.rerankModelId);
        semanticOpen.value = false; message.success('语义检索配置已保存');
    } catch (error) { semanticError.value = getRequestErrorMessage(error, '语义配置保存失败'); }
    finally { semanticSaving.value = false; }
}
function backToLibraries() {
    ++loadVersion;
    selected.value = null;
    loadError.value = '';
    loading.value = false;
}
function changeLibraryPage(nextPage: number, nextSize: number) {
    page.value = nextPage;
    pageSize.value = nextSize;
    void loadPage();
}
function openLibrary(library?: MemoryLibrary) {
    saveError.value = '';
    editingLibrary.value = library ?? null;
    Object.assign(libraryForm, { name: library?.name ?? '', description: library?.description ?? '' });
    libraryModal.value = true;
}
async function saveLibrary() {
    if (!libraryForm.name.trim()) {
        message.warning('请填写记忆库名称');
        return;
    }
    saveError.value = '';
    saving.value = true;
    try {
        if (editingLibrary.value)
            await updateMemoryLibrary(editingLibrary.value.libraryId, { ...libraryForm });
        else
            await createMemoryLibrary({ ...libraryForm });
        libraryModal.value = false;
        message.success('记忆库已保存');
        await loadPage();
    }
    catch (error) {
        if (!shouldIgnoreRequestError(error))
            saveError.value = getRequestErrorMessage(error, '保存失败，请重试');
    }
    finally {
        saving.value = false;
    }
}
function removeLibrary(library: MemoryLibrary) {
    Modal.confirm({ title: `删除记忆库“${library.name}”？`, content: '删除前须先删除库内规则。', okText: '删除', cancelText: '取消',
        async onOk() { await deleteMemoryLibrary(library.libraryId); message.success('记忆库已删除'); await loadPage(); },
    });
}
function openRule(rule?: MemoryRule) {
    saveError.value = '';
    editingRule.value = rule ?? null;
    Object.assign(ruleForm, {
        type: rule?.type ?? ruleType.value, name: rule?.name ?? '', description: rule?.description ?? '',
        instruction: rule?.instruction ?? '', autoUpdate: rule?.autoUpdate ?? true, ttlDays: rule?.ttlDays ?? null,
        extractionMode: rule?.extractionMode ?? 'INSTRUCTION',
        fields: (rule?.fields ?? []).map(function (field) {
            return ({ ...field, key: ++fieldKey });
        }),
    });
    ruleDrawer.value = true;
}
function addField() {
    if (ruleForm.fields.length >= 500) {
        message.warning('每条画像规则最多配置 500 个字段');
        return;
    }
    ruleForm.fields.push({ key: ++fieldKey, code: '', name: '', description: '', initialValue: '', cardinality: 'SINGLE' });
}
function removeField(key: number) { ruleForm.fields = ruleForm.fields.filter(function (field) {
    return field.key !== key;
}); }
function openImport() {
    importText.value = '';
    importError.value = '';
    importOpen.value = true;
}
function importFields() {
    try {
        const fields = parseProfileFieldImport(importText.value, ruleForm.fields);
        ruleForm.fields.push(...fields.map(function (field) {
            return ({ ...field, key: ++fieldKey });
        }));
        importOpen.value = false;
        message.success(`已添加 ${fields.length} 个字段，保存规则后生效`);
    }
    catch (error) {
        importError.value = error instanceof Error ? error.message : '导入失败，请检查内容';
    }
}
async function saveRule() {
    if (!selected.value)
        return;
    if (!ruleForm.name.trim()) {
        message.warning('请填写规则名称');
        return;
    }
    const codes = new Set<string>();
    for (const field of ruleForm.fields) {
        if (!/^[A-Za-z][A-Za-z0-9_]{0,63}$/.test(field.code.trim()) || !field.name.trim()) {
            message.warning('请填写字段名称；字段编码须以字母开头，只能包含字母、数字或下划线');
            return;
        }
        if (codes.has(field.code.trim().toLowerCase())) {
            message.warning('画像字段编码不能重复');
            return;
        }
        codes.add(field.code.trim().toLowerCase());
    }
    const input: MemoryRuleInput = { ...ruleForm, fields: ruleForm.fields.map(function ({ code, name, description, initialValue, cardinality }) {
            return ({ code, name, description, initialValue, cardinality: cardinality || 'SINGLE' });
        }) };
    saveError.value = '';
    saving.value = true;
    try {
        if (editingRule.value)
            await updateMemoryRule(selected.value.libraryId, editingRule.value.ruleId, input);
        else
            await createMemoryRule(selected.value.libraryId, input);
        ruleDrawer.value = false;
        message.success('规则配置已保存');
        await loadPage();
    }
    catch (error) {
        if (!shouldIgnoreRequestError(error))
            saveError.value = getRequestErrorMessage(error, '保存失败，请重试');
    }
    finally {
        saving.value = false;
    }
}
function removeRule(rule: MemoryRule) {
    if (!selected.value)
        return;
    const libraryId = selected.value.libraryId;
    Modal.confirm({ title: `删除规则“${rule.name}”？`, okText: '删除', cancelText: '取消',
        async onOk() { await deleteMemoryRule(libraryId, rule.ruleId); message.success('规则已删除'); await loadPage(); },
    });
}
onMounted(function () { void loadPage(); });
</script>

<template>
  <div class="memory-page library-page">
    <LibraryHeader kind="memory" :title="selected ? selected.name : '记忆库'"
      :back-label="selected ? '返回记忆库' : undefined" docs-label="使用文档" @back="backToLibraries">
      <span v-if="selected">{{ selected.description || '配置记忆规则，决定智能体为每个实体保留哪些信息。' }}</span>
      <span v-else>智能体挂载后，可按实体记录事实、事件、用户画像和可复用的方法。</span>
      <template #action>
        <a-button v-if="canManage && !selected" type="primary" @click="openLibrary()">
          <template #icon><PlusOutlined aria-hidden="true" /></template>新建记忆库
        </a-button>
        <a-button v-else-if="canManage" type="primary" @click="subjectsOpen = true">
          <template #icon><TeamOutlined aria-hidden="true" /></template>实体长期记忆
        </a-button>
      </template>
    </LibraryHeader>
    <a-alert v-if="loadError" type="error" class="notice" show-icon :message="loadError">
      <template #action><a-button size="small" @click="loadPage">重试</a-button></template>
    </a-alert>
    <a-card v-if="!selected" class="library-panel" :bordered="false">
      <div class="library-bar"><h2>记忆库列表</h2><small v-if="!loading && !loadError">共 {{ total }} 个</small></div>
      <a-table v-if="!loadError" class="library-table" :columns="libraryColumns" :data-source="libraries"
        row-key="libraryId" :loading="loading" :scroll="{ x: 850 }"
        :pagination="{ current: page, pageSize, total, showSizeChanger: true, onChange: changeLibraryPage }">
        <template #emptyText>
          <a-empty :description="canManage ? '还没有记忆库。点击“新建记忆库”，为智能体配置记忆规则。' : '暂无可查看的记忆库'" />
        </template>
        <template #bodyCell="{ column, record }">
          <template v-if="column.key === 'name'">
            <button class="library-name" type="button" @click="selectLibrary(record)">{{ record.name }}</button>
            <div class="resource-id">ID <a-typography-text copyable>{{ record.libraryId }}</a-typography-text></div>
          </template>
          <template v-else-if="column.key === 'description'">{{ record.description || '—' }}</template>
          <template v-else-if="column.key === 'action'">
            <a-space class="row-actions" :size="6">
              <a-button type="link" size="small" @click="selectLibrary(record)">规则配置</a-button>
              <a-button v-if="canManage" type="link" size="small" @click="openLibrary(record)">编辑</a-button>
              <a-button v-if="canManage" type="link" size="small" danger @click="removeLibrary(record)">删除</a-button>
            </a-space>
          </template>
        </template>
      </a-table>
    </a-card>
    <a-card v-else class="library-panel" :bordered="false">
      <div class="library-bar rule-header">
        <h2>记忆规则</h2>
        <a-space v-if="canManage" wrap>
          <a-button @click="entriesOpen = true"><template #icon><SearchOutlined aria-hidden="true" /></template>记忆详情与检索</a-button>
          <a-button @click="tasksOpen = true"><template #icon><ProfileOutlined aria-hidden="true" /></template>抽取任务</a-button>
          <a-button @click="openSemantic"><template #icon><SettingOutlined aria-hidden="true" /></template>语义检索配置</a-button>
          <a-button @click="auditOpen = true"><template #icon><HistoryOutlined aria-hidden="true" /></template>记忆变更记录</a-button>
        </a-space>
      </div>
      <a-modal v-model:open="semanticOpen" title="记忆语义检索" :confirm-loading="semanticSaving" :ok-button-props="{ disabled: semanticLoading }" @ok="persistSemantic">
        <a-spin :spinning="semanticLoading">
          <a-alert v-if="semanticError" type="error" :message="semanticError" show-icon style="margin-bottom: 12px" />
          <a-alert type="info" show-icon message="启用后，记忆文本会发送给所选向量模型建立索引，并可能产生模型费用；召回仍限定当前记忆库和实体。" style="margin-bottom: 16px" />
          <a-form layout="vertical">
            <a-form-item label="启用语义检索"><a-switch v-model:checked="semanticForm.enabled" /></a-form-item>
            <a-form-item v-if="semanticForm.enabled" label="向量模型" required><a-select v-model:value="semanticForm.embeddingModelId" :options="semanticModels" placeholder="请先在模型配置中添加" /></a-form-item>
            <a-form-item v-if="semanticForm.enabled" label="记忆重排序模型"><a-select v-model:value="semanticForm.rerankModelId" :options="rerankModels" allow-clear placeholder="自动选择唯一可用的重排序模型" /><p>未指定时，如果当前租户恰有一个重排序模型则自动使用；模型不可用时降级为向量或文本排序。</p></a-form-item>
          </a-form>
          <p v-if="semanticForm.enabled">已索引 {{ semanticForm.indexedCount }} / {{ semanticForm.eligibleCount }} 条有效记忆；索引尚未就绪时使用文本匹配。</p>
        </a-spin>
      </a-modal>
      <a-drawer v-if="canManage" v-model:open="entriesOpen" width="min(1080px, 100vw)" title="记忆详情与检索" destroy-on-close>
        <MemoryEntries v-if="entriesOpen" :library-id="selected.libraryId" :rules="rules" />
      </a-drawer>
      <a-drawer v-if="canManage" v-model:open="subjectsOpen" width="min(1000px, 100vw)" title="实体长期记忆" destroy-on-close>
        <MemorySubjects v-if="subjectsOpen" :library-id="selected.libraryId" :rules="rules" />
      </a-drawer>
      <a-drawer v-if="canManage" v-model:open="tasksOpen" width="min(1080px, 100vw)" title="记忆抽取任务" destroy-on-close>
        <MemoryTasks v-if="tasksOpen" :library-id="selected.libraryId" :rules="rules" />
      </a-drawer>
      <a-drawer v-if="canManage" v-model:open="auditOpen" width="min(1080px, 100vw)" title="记忆变更记录" destroy-on-close>
        <MemoryAudit v-if="auditOpen" :library-id="selected.libraryId" />
      </a-drawer>
      <a-tabs v-model:active-key="ruleType">
        <a-tab-pane key="FACT" tab="事实与事件" />
        <a-tab-pane key="PROFILE" tab="用户画像" />
        <a-tab-pane key="SKILL" tab="技能记忆" />
      </a-tabs>
      <div class="library-bar rule-summary">
        <p v-if="ruleType === 'FACT'">提取用户明确表达的事实，关联同一事件的后续变化。</p>
        <p v-else-if="ruleType === 'PROFILE'">用自定义字段记录用户的偏好与属性，可为字段指定单值或多值。</p>
        <p v-else>记录用户明确提供的操作步骤和可复用的方法。</p>
        <a-button v-if="canManage" type="primary" @click="openRule()">
          <template #icon><PlusOutlined aria-hidden="true" /></template>添加规则
        </a-button>
      </div>
      <a-table v-if="!loadError" class="rule-table library-table" :columns="ruleColumns" :data-source="visibleRules" row-key="ruleId" :loading="loading" :scroll="{ x: 760 }">
        <template #emptyText>
          <a-empty :description="'暂无' + typeNames[ruleType] + '规则' + (canManage ? '，可点击“添加规则”进行配置。' : '')" />
        </template>
        <template #bodyCell="{ column, record }">
          <template v-if="column.key === 'name'">
            <div class="rule-name-cell"><a-tag :color="typeTagColors[record.type]">{{ typeNames[record.type] }}</a-tag><span>{{ record.name }}</span></div>
            <div class="resource-id">ID <a-typography-text copyable>{{ record.ruleId }}</a-typography-text></div>
          </template>
          <template v-else-if="column.key === 'config'">
            <a-tag v-if="record.type === 'PROFILE'" color="cyan">{{ record.fields.length }} 个画像字段</a-tag>
            <a-tag v-else color="default">{{ record.ttlDays ? `${record.ttlDays} 天` : '永不过期' }}</a-tag>
          </template>
          <template v-else-if="column.key === 'action'">
            <a-space v-if="canManage" class="row-actions" :size="6">
              <a-button type="link" size="small" @click="openRule(record)">编辑</a-button>
              <a-button type="link" size="small" danger @click="removeRule(record)">删除</a-button>
            </a-space>
            <a-button v-else type="link" size="small" @click="openRule(record)">查看</a-button>
          </template>
        </template>
      </a-table>
    </a-card>
    <a-modal v-model:open="libraryModal" :title="editingLibrary ? '编辑记忆库' : '新建记忆库'" :confirm-loading="saving" @ok="saveLibrary">
      <a-alert v-if="saveError" type="error" class="notice" show-icon :message="saveError" />
      <a-form layout="vertical"><a-form-item label="名称" required><a-input v-model:value="libraryForm.name" :maxlength="64" show-count /></a-form-item><a-form-item label="描述"><a-textarea v-model:value="libraryForm.description" :maxlength="512" :rows="3" show-count /></a-form-item></a-form>
    </a-modal>
    <a-drawer v-model:open="ruleDrawer" :title="`${editingRule ? (canManage ? '编辑' : '查看') : '添加'}${typeNames[ruleForm.type]}规则`" :width="ruleForm.type === 'PROFILE' ? 'min(980px, 100vw)' : 'min(620px, 100vw)'">
      <a-alert v-if="saveError" type="error" class="notice" show-icon :message="saveError" />
      <a-form layout="vertical" :disabled="!canManage">
        <a-form-item label="规则名称" required><a-input v-model:value="ruleForm.name" :maxlength="32" show-count /></a-form-item>
        <a-form-item label="规则描述"><a-textarea v-model:value="ruleForm.description" :maxlength="128" :rows="2" show-count /></a-form-item>
        <a-form-item label="规则指令" extra="留空使用默认规则。关闭自动更新后，候选记忆须人工确认方可召回。"><a-textarea v-model:value="ruleForm.instruction" :maxlength="4000" :rows="3" show-count /></a-form-item>
        <a-form-item label="抽取模式"><a-radio-group v-model:value="ruleForm.extractionMode"><a-radio-button value="INSTRUCTION">按指令抽取</a-radio-button><a-radio-button value="INTELLIGENT">智能抽取</a-radio-button></a-radio-group></a-form-item>
        <a-form-item label="自动更新"><a-switch v-model:checked="ruleForm.autoUpdate" /></a-form-item>
        <a-form-item label="记忆过期时间"><a-select v-model:value="ruleForm.ttlDays"><a-select-option :value="null">永不过期</a-select-option><a-select-option :value="7">7 天</a-select-option><a-select-option :value="30">30 天</a-select-option><a-select-option :value="180">180 天</a-select-option></a-select></a-form-item>
        <template v-if="ruleForm.type === 'PROFILE'">
          <div class="toolbar">
            <span>画像字段（{{ ruleForm.fields.length }}/500）</span>
            <a-space v-if="canManage"><a-button @click="openImport">批量导入</a-button><a-button @click="addField">添加画像字段</a-button></a-space>
          </div>
          <div class="field-hint">
            <span>字段由第三方定义；初始值仅作模板默认值。</span>
            <a-tag color="blue">单值：新值替代旧值</a-tag>
            <a-tag color="purple">多值：不同值并存</a-tag>
          </div>
          <a-table class="profile-fields-table" :columns="fieldColumns" :data-source="ruleForm.fields" row-key="key" size="small" :scroll="{ x: 900 }" :pagination="{ pageSize: 10, hideOnSinglePage: true }">
            <template #bodyCell="{ column, record }">
              <a-input v-if="column.key === 'code'" v-model:value="record.code" :maxlength="64" :disabled="!canManage" />
              <a-input v-else-if="column.key === 'name'" v-model:value="record.name" :maxlength="64" :disabled="!canManage" />
              <a-input v-else-if="column.key === 'description'" v-model:value="record.description" :maxlength="256" :disabled="!canManage" />
              <a-input v-else-if="column.key === 'initialValue'" v-model:value="record.initialValue" :maxlength="512" :disabled="!canManage" />
              <a-select v-else-if="column.key === 'cardinality'" v-model:value="record.cardinality" :disabled="!canManage" style="width: 100%" placeholder="单值">
                <a-select-option value="SINGLE">单值</a-select-option><a-select-option value="MULTI">多值</a-select-option>
              </a-select>
              <a v-else-if="column.key === 'action' && canManage" class="field-delete" @click="removeField(record.key)">删除</a>
            </template>
          </a-table>
        </template>
      </a-form>
      <a-modal v-model:open="importOpen" title="批量导入画像字段" ok-text="添加字段" cancel-text="取消" @ok="importFields">
        <p>支持粘贴 JSON 数组，或从表格复制“字段编码、字段名称、描述、初始值、取值方式”五列（后三列可留空；取值方式填写 SINGLE 或 MULTI）。导入会追加到当前规则；如有重复编码，整批不会添加。</p>
        <a-alert v-if="importError" type="error" :message="importError" show-icon style="margin-bottom: 12px" />
        <a-textarea v-model:value="importText" :rows="10" :maxlength="300000"
          placeholder='[{"code":"drink","name":"偏好饮品","description":"用户明确表达的饮品偏好"}]' />
        <p class="field-hint">字段由第三方自行定义。添加后仍需保存规则。</p>
      </a-modal>
      <template #extra><a-space><a-button @click="ruleDrawer = false">关闭</a-button><a-button v-if="canManage" type="primary" :loading="saving" @click="saveRule">保存配置</a-button></a-space></template>
    </a-drawer>
  </div>
</template>

<style scoped>
.rule-header, .rule-summary { justify-content: space-between; }
.rule-summary p { font-size: 13px; margin: 0; line-height: 1.65; color: var(--aic-text-secondary); }
.rule-header :deep(.ant-space) { min-width: 0; }
.resource-id :deep(.ant-typography) { color: inherit; font-variant-numeric: tabular-nums; }
@media (max-width: 540px) {
  .rule-header :deep(.ant-space) { display: grid; grid-template-columns: 1fr 1fr; width: 100%; }
  .rule-header :deep(.ant-btn) { width: 100%; padding-inline: 4px; font-size: 13px; }
  .rule-header :deep(.anticon) { display: none; }
}
.notice { margin-bottom: 16px; }
.toolbar { display: flex; align-items: center; justify-content: space-between; gap: 16px; margin-bottom: 16px; font-weight: 600; }
.toolbar :deep(.ant-space) { flex-wrap: wrap; }
.field-hint { display: flex; flex-wrap: wrap; align-items: center; gap: 6px; margin: 8px 0 12px; color: #64748b; font-size: 13px; line-height: 1.7; }
.field-hint :deep(.ant-tag) { margin-inline-end: 0; white-space: nowrap; }
.profile-fields-table :deep(.ant-table-cell) { padding-top: 8px; padding-bottom: 8px; vertical-align: middle; }
.profile-fields-table :deep(.ant-input), .profile-fields-table :deep(.ant-select) { min-width: 0; }
.field-delete { color: #cf1322; }
.resource-id { color: #75849a; font-size: 12px; font-weight: 400; margin-top: 5px; }
.rule-table :deep(.ant-table-cell) { vertical-align: top; padding-top: 13px; padding-bottom: 13px; overflow-wrap: anywhere; }
.rule-table :deep(.ant-tag) { margin-inline-end: 0; white-space: nowrap; }
.rule-name-cell { display: flex; flex-wrap: wrap; align-items: center; gap: 7px; line-height: 1.7; }
.rule-name-cell > span:last-child { min-width: 100px; }
</style>
