<script setup>
import { ref, watch, nextTick } from 'vue'
import { AudioOutlined, RobotOutlined } from '@ant-design/icons-vue'

const props = defineProps({ messages: { type: Array, required: true }, voice: Boolean })
const log = ref(null)

// 新回复到达后只移动当前对话区域，避免拉动页面或干扰正在填写的配置。
watch(function () { return props.messages.length }, async function () {
  await nextTick()
  if (log.value) log.value.scrollTop = log.value.scrollHeight
})
</script>

<template>
  <div ref="log" class="dialog-log" role="log" aria-label="调试对话记录">
    <div v-if="!messages.length" class="empty-chat">
      <span class="empty-icon"><AudioOutlined v-if="voice" aria-hidden="true" /><RobotOutlined v-else aria-hidden="true" /></span>
      <strong>{{ voice ? '开始语音调试' : '发送第一条消息' }}</strong>
      <span>{{ voice ? '录音后可查看识别文字并听取回答。' : '在这里查看智能体的回答和本轮检索结果。' }}</span>
    </div>
    <div v-for="(item, index) in messages" :key="index" class="chat-message" :class="{ mine: item.role === '用户' }">
      <strong>{{ item.role }}</strong>
      <p>{{ item.text }}</p>
    </div>
  </div>
</template>

<style scoped>
.dialog-log {
  --log-size: clamp(196px, 24vh, 295px);
  min-height: var(--log-size); max-height: 380px; overflow: auto; scrollbar-width: thin;
  margin: 16px 0 12px; padding: 16px; border-radius: 12px;
  background: linear-gradient(145deg, #f4f8ff, #f8fafd); color: var(--aic-text-secondary);
}
.empty-chat {
  min-height: calc(var(--log-size) - 32px); display: flex; flex-direction: column; align-items: center;
  justify-content: center; font-size: 13px; text-align: center; line-height: 1.7; color: var(--aic-text-muted);
}
.empty-icon {
  display: grid; place-items: center; width: 46px; height: 46px; color: #2d67df; font-size: 23px;
  border: 1px solid #d9e8ff; border-radius: 15px; background: linear-gradient(#fff, #eaf3ff); box-shadow: 0 4px 10px #336bcc0d;
}
.empty-chat strong { margin: 10px 0 2px; font-size: 15px; color: var(--aic-text); }
.chat-message { display: flex; flex-direction: column; align-items: flex-start; gap: 5px; }
.chat-message + .chat-message { margin-top: 16px; }
.chat-message strong { font-size: 12px; font-weight: 500; color: var(--aic-text-muted); }
.chat-message p {
  max-width: 93%; margin: 0; padding: 10px 13px; white-space: pre-wrap; overflow-wrap: anywhere;
  font-size: 14px; line-height: 1.75; color: var(--aic-text); background: var(--aic-surface); border-radius: 3px 12px 12px;
}
.mine { align-items: flex-end; }
.mine p { background: #e3edff; color: #174085; border-radius: 12px 3px 12px 12px; }
</style>
