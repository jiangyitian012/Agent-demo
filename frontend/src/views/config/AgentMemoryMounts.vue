<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import { message } from 'ant-design-vue';
import { getRequestErrorMessage } from '@/utils/requestError';
import { bindMemoryLibrary, listMemoryLibraries, listMemoryMounts, listMemoryRules, unbindMemoryLibrary, type MemoryLibrary, type MemoryMount, type MemoryRule } from '@/services/memoryLibrary';
const props = defineProps<{
    agentId: number;
    editable: boolean;
}>();
const mounts = ref<MemoryMount[]>([]);
const libraries = ref<MemoryLibrary[]>([]);
const rules = ref<MemoryRule[]>([]);
const open = ref(false);
const editing = ref(false);
const busy = ref(false);
const loadingRules = ref(false);
const error = ref('');
const selected = ref<string>();
const access = ref<MemoryMount['accessMode']>('READ_WRITE');
const hint = ref('');
const entityIdField = ref('userId');
const defaultEntityId = ref('');
const ids = ref<string[]>([]);
let version = 0;
const choices = computed(function () {
    return libraries.value.filter(function (lib) {
        return editing.value || !mounts.value.some(function (m) {
            return m.libraryId === lib.libraryId;
        });
    });
});
const choiceOptions = computed(function () { return choices.value.map(function (lib) { return { label: lib.name, value: lib.libraryId }; }); });
const available = computed(function () {
    return rules.value.filter(function (r) {
        return r.type === 'FACT' || r.type === 'SKILL' || (r.type === 'PROFILE' && r.fields.length > 0);
    });
});
async function refresh() {
    error.value = '';
    busy.value = true;
    try {
        mounts.value = (await listMemoryMounts(props.agentId)).data;
    }
    catch (e) {
        error.value = getRequestErrorMessage(e, '挂载列表加载失败');
    }
    finally {
        busy.value = false;
    }
}
async function loadRules(id: string, preset: string[] = []) {
    const current = ++version;
    selected.value = id;
    ids.value = [];
    rules.value = [];
    loadingRules.value = true;
    error.value = '';
    try {
        const response = await listMemoryRules(id);
        if (version !== current)
            return;
        rules.value = response.data;
        ids.value = preset.filter(function (code) {
            return available.value.some(function (rule) {
                return rule.ruleId === code;
            });
        });
    }
    catch (e) {
        if (version === current)
            error.value = getRequestErrorMessage(e, '规则读取失败');
    }
    finally {
        if (version === current)
            loadingRules.value = false;
    }
}
function onLibraryChange(id: string) {
    // 下拉框 change 还会传入 option，避免把 option 当作预选规则数组。
    void loadRules(id);
}
async function configure(mount?: MemoryMount) {
    editing.value = !!mount;
    selected.value = mount?.libraryId;
    hint.value = mount?.usageHint ?? '';
    entityIdField.value = mount ? (mount.entityIdField || 'external_user_id') : 'userId';
    defaultEntityId.value = mount?.defaultEntityId ?? '';
    access.value = mount?.accessMode ?? 'READ_WRITE';
    rules.value = [];
    ids.value = [];
    libraries.value = [];
    error.value = '';
    open.value = true;
    busy.value = true;
    try {
        let page = 1;
        do {
            const { data } = await listMemoryLibraries(page++, 100);
            libraries.value.push(...data.items);
            if (!data.items.length || libraries.value.length >= data.total)
                break;
        } while (open.value);
        if (mount)
            await loadRules(mount.libraryId, mount.ruleIds);
    }
    catch (e) {
        error.value = getRequestErrorMessage(e, '读取记忆库失败');
    }
    finally {
        busy.value = false;
    }
}
async function save() {
    if (!props.editable || !selected.value || busy.value || loadingRules.value || !ids.value.length)
        return;
    if (!/^[A-Za-z][A-Za-z0-9_]{0,63}$/.test(entityIdField.value.trim())) {
        error.value = '字段名须以字母开头，只能包含字母、数字或下划线';
        return;
    }
    if (defaultEntityId.value && (Array.from(defaultEntityId.value).length < 4 || Array.from(defaultEntityId.value).length > 64)) {
        error.value = '默认实体 ID 须为 4 至 64 个字符';
        return;
    }
    busy.value = true;
    try {
        await bindMemoryLibrary(props.agentId, selected.value, { accessMode: access.value, usageHint: hint.value, ruleIds: [...ids.value], entityIdField: entityIdField.value.trim(), defaultEntityId: defaultEntityId.value });
        open.value = false;
        message.success('挂载已保存');
        await refresh();
    }
    catch (e) {
        error.value = getRequestErrorMessage(e, '保存挂载失败');
    }
    finally {
        busy.value = false;
    }
}
async function detach(id: string) {
    busy.value = true;
    try {
        await unbindMemoryLibrary(props.agentId, id);
        await refresh();
    }
    catch (e) {
        error.value = getRequestErrorMessage(e, '解除挂载失败');
    }
    finally {
        busy.value = false;
    }
}
onMounted(refresh);
</script>

<template>
  <div class="mounts">
    <div class="row"><strong>挂载记忆库</strong><a-button v-if="editable" size="small" :disabled="busy" @click="configure()">添加记忆库</a-button></div>
    <a-alert v-if="error && !open" type="error" :message="error"><template #action><a @click="refresh">重试</a></template></a-alert>
    <p v-else-if="!mounts.length && !busy">未挂载时沿用智能体原有记忆。挂载后只使用所选库和规则。</p>
    <div v-for="m in mounts" :key="m.libraryId" class="row">
      <span>{{ m.name }} · {{ m.accessMode === 'READ_ONLY' ? '只读' : '读写' }} · {{ m.ruleIds.length }} 条规则 · 实体字段 {{ m.entityIdField || 'external_user_id' }}</span>
      <a-space v-if="editable">
        <a-button type="link" size="small" :disabled="busy" @click="configure(m)">配置</a-button>
        <a-popconfirm title="解除挂载将保留库中数据。解除最后一个挂载后恢复原有记忆模式。" @confirm="detach(m.libraryId)">
          <a-button type="link" danger size="small" :disabled="busy">解除</a-button>
        </a-popconfirm>
      </a-space>
    </div>
    <a-modal v-model:open="open" title="配置记忆库" ok-text="保存挂载" cancel-text="取消" :width="620"
      :confirm-loading="busy" :ok-button-props="{ disabled: busy || loadingRules || !ids.length || ids.length > 10 }" @ok="save">
      <a-alert v-if="error" type="error" :message="error" />
      <a-form layout="vertical">
        <a-form-item required label="记忆库">
          <a-select v-model:value="selected" :disabled="editing || busy" placeholder="选择记忆库" @change="onLibraryChange"
            :options="choiceOptions" />
          <router-link to="/development/memory" target="_blank">管理记忆库 ↗</router-link>
        </a-form-item>
        <a-form-item label="权限">
          <a-radio-group v-model:value="access"><a-radio value="READ_ONLY">只读</a-radio><a-radio value="READ_WRITE">读写</a-radio></a-radio-group>
        </a-form-item>
        <a-form-item label="实体 ID 来源字段" required
          extra="这里填写字段名，不是具体的用户 ID。使用 userId 时直接读取请求中的 userId；自定义字段须在 memoryEntities 中传入。相同库和实体 ID 跨会话共享记忆。">
          <a-input v-model:value="entityIdField" :maxlength="64" placeholder="例如 userId、bzCustomId" />
          <router-link to="/docs#entity" target="_blank">查看字段填写与调用示例</router-link>
        </a-form-item>
        <a-form-item label="默认实体 ID（百炼兼容接口）" extra="仅当请求未指定该记忆库的实体 ID 时使用；多人应用建议按请求传入各自实体 ID。">
          <a-input v-model:value="defaultEntityId" :maxlength="120" placeholder="可留空；留空时不读取或写入该库" />
        </a-form-item>
        <a-form-item label="使用说明"><a-textarea v-model:value="hint" :maxlength="512" :rows="2" placeholder="说明该库的抽取用途" /></a-form-item>
        <a-form-item label="启用规则（1–10 条）" required>
          <a-spin :spinning="loadingRules">
            <p v-if="!available.length">{{ selected ? '请先创建事实、技能规则或配置画像字段' : '请先选择记忆库' }}</p>
            <a-checkbox-group v-else v-model:value="ids">
              <a-checkbox v-for="rule in available" :key="rule.ruleId" :value="rule.ruleId">
                {{ rule.type === 'FACT' ? '事实与事件' : rule.type === 'SKILL' ? '技能记忆' : '用户画像' }} · {{ rule.name }}
              </a-checkbox>
            </a-checkbox-group>
          </a-spin>
        </a-form-item>
      </a-form>
    <a-alert type="info" show-icon message="挂载单独保存并即时生效，规则更新后使用最新规则。读写挂载会调用智能体模型抽取记忆，可能产生模型费用。" />
    </a-modal>
  </div>
</template>
<style scoped>
.mounts { padding: 14px 0; border-bottom: 1px solid #e4eaf2; }
.row { display: flex; align-items: center; justify-content: space-between; gap: 8px; margin: 6px 0; }
.mounts p { color: #66758c; font-size: 12px; line-height: 1.7; margin: 6px 0; }
</style>
