<script setup lang="ts">
import { onBeforeUnmount, ref, watch } from 'vue'
import { message } from 'ant-design-vue'
import { queryResourcePage } from '@/services/storage'
import { http } from '@/services/request'

interface ImportJob {
  jobId: number
  knowledgeId: number
  versionId: number | null
  title: string
  status: string
  stage: string
  parserVersion: string
  retryCount: number
  errorCode: string
  updatedAt: string
  publishStatus?: string
  processed?: number
  total?: number
  lastError: string
  warningText: string
}

const props = defineProps<{ knowledgeId?: number, documentId?: number, documentTitle?: string }>()
const emit = defineEmits<{ (event: 'completed'): void }>()
const visible = ref(false)
const selectedFile = ref<File | null>(null)
const busy = ref(false)
const resourceId = ref<number>()
const resources = ref<{ label: string, value: number }[]>([])
const fromLibrary = ref(false)
let requestKey = ''
let generation = 0
const supported = /\.(csv|xls|xlsx|pdf|doc|docx|txt|md|png|jpe?g)$/i

/** 租户原件和本地文件互斥，切换来源时重新生成请求标识。 */
async function selectSource() {
  requestKey = ''
  resourceId.value = undefined
  selectedFile.value = null
  if (!fromLibrary.value) return
  try {
    const response = await queryResourcePage({ pageNo: 1, pageSize: 200 })
    resources.value = []
    for (const item of response.data?.list || []) {
      if (item.resourceId && supported.test(item.originalName || '')) {
        resources.value.push({ label: item.originalName + ' · #' + item.resourceId, value: item.resourceId })
      }
    }
  } catch (error) {
    message.error(error instanceof Error ? error.message : '读取资源失败')
  }
}

const retrying = ref<number | null>(null)
const jobs = ref<ImportJob[]>([])
let timer: ReturnType<typeof setTimeout> | undefined
const announced = new Set<number>()

/** 打开导入窗口并恢复最近的后台任务状态。 */
async function openImport() {
  if (!props.knowledgeId) {
    message.warning('请先选择知识库')
    return
  }
  visible.value = true
  await refresh()
}

/**
 * 只暂存所选文件，避免上传组件绕过项目的登录和请求校验。
 *
 * @param file 用户选择的文档文件
 * @returns false 表示由本组件显式提交文件
 */
function selectFile(file: File) {
  requestKey = ''
  selectedFile.value = null
  if (!supported.test(file.name)) {
    message.warning('请选择 PDF、Word、Excel、CSV、TXT、Markdown、PNG 或 JPEG 文件')
    return false
  }
  if (file.size === 0 || file.size > 32 * 1024 * 1024) {
    message.warning('文件不能为空或超过 32 MB')
    return false
  }
  selectedFile.value = file
  return false
}

/**
 * 恢复失败任务；后台会根据失败阶段重试解析或恢复草稿索引。
 *
 * @param job 需要重试的失败任务
 */
async function retryJob(job: ImportJob) {
  if (retrying.value !== null) return
  retrying.value = job.jobId
  try {
    await http.post('/knowledge/rag/imports/' + job.jobId + '/retry', {})
    message.success('已重新开始处理')
    await refresh()
  } catch (error) {
    message.error(error instanceof Error ? error.message : '重试失败')
  } finally {
    retrying.value = null
  }
}

/** 发送文件后由服务端自动解析、生成草稿和建立索引。 */
async function submit() {
  if (!props.knowledgeId || (!selectedFile.value && !resourceId.value) || busy.value) return
  busy.value = true
  try {
    if (!requestKey) requestKey = typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function'
      ? crypto.randomUUID().replaceAll('-', '')
      : Date.now().toString(36) + Math.random().toString(36).slice(2)
    const body = new FormData()
    body.append('knowledgeId', String(props.knowledgeId))
    if (props.documentId) body.append('documentId', String(props.documentId))
    body.append('requestKey', requestKey)
    if (resourceId.value) body.append('resourceId', String(resourceId.value))
    else if (selectedFile.value) body.append('file', selectedFile.value)
    await http.postMultipart<ImportJob>('/knowledge/rag/imports', body)
    selectedFile.value = null
    resourceId.value = undefined
    requestKey = ''
    message.success('已开始处理文件')
    await refresh()
  } catch (error) {
    message.error(error instanceof Error ? error.message : '提交文件失败')
  } finally {
    busy.value = false
  }
}

/** 查询任务状态；只在窗口打开且存在处理中任务时继续轮询。 */
async function refresh() {
  if (!props.knowledgeId) return
  if (timer) clearTimeout(timer)
  const current = ++generation
  try {
    const response = await http.get<ImportJob[]>('/knowledge/rag/imports', {
      knowledgeId: props.knowledgeId, documentId: props.documentId
    })
    if (current !== generation || !visible.value) return
    jobs.value = response.data || []
    let processing = false
    for (const job of jobs.value) {
      if (['QUEUED', 'PROCESSING', 'INDEXING'].includes(job.status)) processing = true
      if (['READY', 'READY_WITH_WARNING'].includes(job.status) && !announced.has(job.jobId)) {
        announced.add(job.jobId)
        emit('completed')
      }
    }
    if (processing && visible.value) {
      timer = setTimeout(function () { void refresh() }, 2500)
    }
  } catch (error) {
    message.error(error instanceof Error ? error.message : '读取导入状态失败')
  }
}

/** 把后端任务状态转换为用户可理解的文字。 */
function statusLabel(job: ImportJob) {
  if (job.publishStatus === 'PUBLISHED') return '已发布'
  if (job.publishStatus === 'OFFLINE') return '已下线'
  const status = job.status
  if (status === 'PROCESSING' && job.stage === 'OCR') return '正在识别图片文字'
  if (status === 'PROCESSING' && job.stage === 'VERIFY') return '正在校验并保存草稿'
  const labels: Record<string, string> = {
    QUEUED: '等待处理',
    PROCESSING: '正在解析文档',
    INDEXING: '正在建立索引',
    READY: '处理完成，可在文档版本中发布',
    READY_WITH_WARNING: '处理完成，存在识别提示',
    FAILED: '处理失败',
  }
  return labels[status] || status
}

/** 关闭窗口时停止当前页面轮询，服务端任务会继续执行。 */
function close() {
  generation++
  visible.value = false
  if (timer) clearTimeout(timer)
}

watch([function () { return props.knowledgeId }, function () { return props.documentId }], function () {
  generation++
  requestKey = ''
  resourceId.value = undefined
  fromLibrary.value = false
  jobs.value = []
  selectedFile.value = null
  announced.clear()
  if (visible.value) void refresh()
})
watch(resourceId, function () { requestKey = '' })
defineExpose({ openImport })
onBeforeUnmount(close)
</script>

<template>
  <span>
    <a-button :type="documentId ? 'link' : 'default'" :size="documentId ? 'small' : 'middle'" @click="openImport">{{ documentId ? '导入新版本' : '导入记录' }}</a-button>
    <a-modal :open="visible" :title="documentId ? '导入新版本' : '文档自动导入'" :footer="null" @cancel="close">
      <p class="description">上传后自动解析文档并建立草稿索引，无需逐片检查。支持 PDF、Word、Excel、CSV、文本和 PNG/JPEG 图片，单个文件最大 32 MB。</p>
      <p v-if="documentId" class="description">目标文档：{{ documentTitle }}。当前发布版本会保持可用，直到新版本准备完成并由授权成员发布。</p>
      <a-radio-group v-model:value="fromLibrary" :disabled="busy" @change="selectSource">
        <a-radio-button :value="false">本地文件</a-radio-button>
        <a-radio-button :value="true">已有资源</a-radio-button>
      </a-radio-group>
      <div class="upload-actions">
        <a-select v-if="fromLibrary" v-model:value="resourceId" :options="resources" show-search option-filter-prop="label" placeholder="选择已有文件" style="flex: 1; min-width: 200px" :disabled="busy" />
        <a-upload v-else :disabled="busy" accept=".csv,.xls,.xlsx,.pdf,.doc,.docx,.txt,.md,.png,.jpg,.jpeg" :before-upload="selectFile" :show-upload-list="false">
          <a-button>选择文件</a-button>
        </a-upload>
        <span v-if="!fromLibrary">{{ selectedFile?.name || '未选择文件' }}</span>
        <a-button type="primary" :disabled="!selectedFile && !resourceId" :loading="busy" @click="submit">开始导入</a-button>
      </div>
      <div v-if="jobs.length" class="job-list">
        <h4>最近导入</h4>
        <div v-for="job in jobs" :key="job.jobId" class="job-item">
          <strong>{{ job.title }}</strong>
          <span>{{ statusLabel(job) }}</span>
          <a-progress v-if="job.status === 'INDEXING' && job.total" :percent="Math.floor((job.processed || 0) * 100 / job.total)" :show-info="false" size="small" />
          <span v-if="job.total">索引进度 {{ job.processed }} / {{ job.total }} 个分片</span>
          <small v-if="job.warningText">{{ job.warningText }}</small>
          <small v-if="job.lastError">{{ job.lastError }}</small>
          <details>
            <summary>任务详情</summary>
            <span>任务 #{{ job.jobId }} · 版本 {{ job.versionId || '尚未生成' }} · 自动重试 {{ job.retryCount || 0 }} 次</span>
            <p>{{ job.parserVersion }} · {{ job.updatedAt?.replace('T', ' ') }} {{ job.errorCode || '' }}</p>
          </details>
          <a-button v-if="job.status === 'FAILED'" size="small" :loading="retrying === job.jobId" @click="retryJob(job)">重试</a-button>
        </div>
      </div>
    </a-modal>
  </span>
</template>

<style scoped>
.description { color: #61738f; line-height: 1.7; }
.upload-actions { margin-top: 16px; display: flex; align-items: center; gap: 12px; flex-wrap: wrap; }
.job-list { margin-top: 24px; max-height: 42vh; overflow: auto; overflow-wrap: anywhere; }
.job-item { display: flex; flex-direction: column; gap: 4px; padding: 12px 0; border-top: 1px solid #edf1f7; }
.job-item span { color: #61738f; }
.job-item details { font-size: 12px; color: #64748b; }
.job-item summary { cursor: pointer; }
.job-item small { color: #cf1322; }
</style>
