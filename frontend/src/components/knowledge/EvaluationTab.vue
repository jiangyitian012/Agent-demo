<script setup lang="ts">
import { computed, onBeforeUnmount, ref } from 'vue';
import { message } from 'ant-design-vue';
import { recallKnowledge } from '@/services/knowledge';
import { getRequestErrorMessage } from '@/utils/requestError';
const props = defineProps<{
    knowledgeId: number;
}>();
const input = ref('');
const busy = ref(false);
let stopped = false;
onBeforeUnmount(function () { stopped = true; });
function failed(row: Row) { return row.status === 'FAILED'; }
function rowKey(_row: Row, index?: number) { return String(index); }
type Row = {
    question: string;
    rank: number;
    status: string;
    ms?: number;
    ids: string;
    reason?: string;
};
const before = ref<Row[]>([]);
const after = ref<Row[]>([]);
const cases = computed(function () {
    return input.value.trim().split(/\r?\n/).map(function (line) {
        return line.split('|').map(function (x) {
            return x.trim();
        });
    });
});
async function run(baseline: boolean) {
    const items = cases.value;
    if (busy.value)
        return;
    if (items.length > 100 || items.some(function (x) {
        return x.length !== 2 || !x[0] || !x[1];
    })) {
        message.warning('每行填写 问题|预期原文短语，最多 100 行');
        return;
    }
    busy.value = true;
    const output: Row[] = [];
    try {
        for (const [question, expected] of items) {
            if (stopped)
                return;
            let failed = false;
            try {
                const { data } = await recallKnowledge({ knowledgeId: props.knowledgeId, queryText: question!,
                    topK: 5, caller: 'knowledge-evaluation', allowSqlFallback: false });
                const hits = data.hits ?? [];
                const rank = hits.findIndex(function (hit) {
                    return hit.quoteText?.includes(expected!);
                }) + 1;
                const status = data.resultStatus ?? 'FAILED';
                failed = status === 'FAILED';
                output.push({ question: question!, rank: failed ? 0 : rank, ms: data.latencyMs, status,
                    ids: hits.map(function (hit) {
                        return hit.chunkId;
                    }).join(', '),
                    reason: data.degradeReason || (failed ? '召回失败，请检查知识库是否启用及索引任务状态' : '') });
            }
            catch (error) {
                failed = true;
                output.push({ question: question!, rank: 0, status: 'FAILED', ids: '',
                    reason: getRequestErrorMessage(error, '检索请求失败，请检查知识库状态和索引任务') });
            }
            if (failed) {
                message.warning('评测已停止，后续题目未执行。' + output[output.length - 1]?.reason);
                break;
            }
        }
        if (baseline) {
            before.value = output;
            after.value = [];
        }
        else
            after.value = output;
    }
    finally {
        busy.value = false;
    }
}
function summary(rows: Row[]) {
    const valid = rows.filter(function (r) {
        return r.status !== 'FAILED';
    });
    const times = valid.flatMap(function (r) {
        return r.ms == null ? [] : [r.ms];
    }).sort(function (a, b) {
        return a - b;
    });
    const percent = valid.length ? (100 * valid.filter(function (r) {
        return r.rank;
    }).length / valid.length).toFixed(1) + '%' : '—';
    const mrr = valid.length ? (valid.reduce(function (s, r) {
        return s + (r.rank ? 1 / r.rank : 0);
    }, 0) / valid.length).toFixed(3) : '—';
    return '已执行 ' + rows.length + '/' + cases.value.length + ' · 有效 ' + valid.length
        + ' · 短语命中@5 ' + percent + ' · MRR ' + mrr + ' · P95 ' + (times[Math.ceil(times.length * .95) - 1] ?? '—')
        + ' ms · 失败 ' + rows.filter(function (r) {
        return r.status === 'FAILED';
    }).length;
}
</script>

<template>
  <a-space direction="vertical" style="width:100%" :size="14">
    <strong>固定问题集对比 · Top 5</strong>
    <span>仅比较召回片段是否包含短语。知识库须已启用，文档须已发布且索引完成。失败请求不计入质量和延迟指标。先运行基线，再在测试环境切换检索配置，保持页面打开并运行对照。刷新会清空结果，运行会产生检索费用。</span>
    <a-textarea v-model:value="input" :rows="5" :disabled="busy || !!before.length" placeholder="每行一个问题|预期原文短语" />
    <a-space>
      <a-button :disabled="busy || !!before.length" @click="run(true)">运行基线</a-button>
      <a-button type="primary" :disabled="!before.length || before.some(failed) || busy" @click="run(false)">运行对照</a-button>
      <a-button :disabled="busy" @click="before = []; after = []">清空结果</a-button>
      <span v-if="busy">正在逐题检索…</span>
    </a-space>
    <template v-for="(rows,label) in { 基线: before, 对照: after }" :key="label">
      <div v-if="rows.length">
        <strong>{{ label }} · {{ summary(rows) }}</strong>
        <p v-if="rows.some(failed)" role="alert" style="color:#cf1322">
          评测已停止，后续题目未执行。{{ rows.find(failed)?.reason }}。修复后请清空结果重跑。
        </p>
        <a-table size="small" :data-source="rows" :row-key="rowKey" style="margin-top:10px">
          <a-table-column title="问题" data-index="question" />
          <a-table-column title="结果" data-index="status" />
          <a-table-column title="首个匹配排名（0 未命中）" data-index="rank" />
          <a-table-column title="耗时 ms" data-index="ms" />
          <a-table-column title="分片 ID" data-index="ids" />
          <a-table-column title="失败或降级原因" data-index="reason" />
        </a-table>
      </div>
    </template>
  </a-space>
</template>
