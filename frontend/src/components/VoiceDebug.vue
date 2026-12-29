<script>
import { secureOptions } from '../api'
import ToolApproval from './graph/ToolApproval.vue'
import { entities, needsConfirmation, submitTurn, rememberScope } from './graph/flow'
/** 浏览器录制单声道 PCM WAV，通过识别、对话、合成完成语音调试。 */
export default {
  components: { ToolApproval },
  emits: ['locked'],
  computed: { locked() { return Boolean(this.pending) || this.state !== 'idle' } },
  watch: { locked(value) { this.$emit('locked', value) } },
  props: { agentId: { type: Number, required: true }, userId: { type: String, required: true }, sessionId: { type: String, required: true }, settings: { type: Object, required: true }, entitiesText: { type: String, default: '{}' } },
  data() { return { state: 'idle', scope: null, pending: null, owner: sessionStorage.getItem('aic4j:graph-owner'), message: '', error: '', notice: '', items: [], stream: null, context: null, source: null, processor: null, chunks: [], samples: 0, timer: null, aborter: null, audioUrl: '', player: null, runId: 0 } },
  beforeUnmount() { this.stopEverything() },
  methods: {
    async start() {
      if (this.locked) return
      if (this.settings.voiceMode !== 'CASCADE' || !this.settings.asrConfigId || !this.settings.ttsConfigId) { this.error = '请先保存三段式语音配置'; return }
      if (!this.userId.trim()) { this.error = '请先填写实体 ID / userId'; return }
      if (!navigator.mediaDevices || !navigator.mediaDevices.getUserMedia) { this.error = '当前浏览器不支持麦克风，或页面不是安全上下文'; return }
      this.error = ''; this.notice = ''; this.message = '等待麦克风授权…'; this.chunks = []; this.samples = 0; this.state = 'requesting'
      const run = ++this.runId
      try {
        const stream = await navigator.mediaDevices.getUserMedia({ audio: { channelCount: 1, echoCancellation: true, noiseSuppression: true } })
        if (run !== this.runId) { for (const track of stream.getTracks()) track.stop(); return }
        this.stream = stream
        const Context = window.AudioContext || window.webkitAudioContext
        const context = new Context(); this.context = context; await context.resume()
        if (run !== this.runId) { for (const track of stream.getTracks()) track.stop(); if (context.state !== 'closed') context.close(); return }
        this.source = this.context.createMediaStreamSource(this.stream)
        this.processor = this.context.createScriptProcessor(4096, 1, 1)
        const owner = this
        this.processor.onaudioprocess = function (event) {
          if (owner.state !== 'recording') return
          const input = event.inputBuffer.getChannelData(0); owner.chunks.push(new Float32Array(input)); owner.samples += input.length
        }
        this.source.connect(this.processor); this.processor.connect(this.context.destination)
        this.state = 'recording'; this.message = '正在录音，点击“结束录音”发送；最长 60 秒。'
        this.timer = window.setTimeout(function () { if (owner.state === 'recording') owner.finish() }, 60000)
      } catch (error) { if (run === this.runId) { this.closeMicrophone(); this.state = 'idle'; this.error = '无法打开麦克风：' + (error.message || '请检查浏览器权限') } }
    },
    async finish() {
      if (this.state !== 'recording') return
      const run = this.runId
      const rate = this.context.sampleRate; this.state = 'processing'; this.message = '正在识别语音…'
      this.closeMicrophone()
      try {
        const blob = this.wav(rate); this.chunks = []; this.samples = 0
        const form = new FormData(); form.append('configId', String(this.settings.asrConfigId)); form.append('file', blob, 'speech.wav')
        this.aborter = new AbortController()
        const asr = await this.jsonFetch('/api/voice/asr', { method: 'POST', body: form, signal: this.aborter.signal })
        if (run !== this.runId) return
        if (!asr.text || !asr.text.trim()) throw new Error('没有识别到文字，请重新录音')
        this.items.push({ role: '用户', text: asr.text }); this.message = '正在生成回答…'
        this.scope = { agentId: this.agentId, userId: this.userId, sessionId: this.sessionId, memoryEntities: entities(this.entitiesText) }
        const result = await submitTurn(this, this.scope, { message: asr.text }, this.aborter.signal)
        if (run !== this.runId) return
        await this.playAnswer(result, run)
      } catch (error) { if (run === this.runId) { if (error.name !== 'AbortError') this.error = error.message || '语音调试失败'; this.message = '' } }
      finally { if (run === this.runId) { this.aborter = null; this.state = 'idle' } }
    },
    async resumeTool(result, approved) {
      this.pending = null
      if (!approved) {
        rememberScope(this.scope, result, this.owner)
        this.message = result.response || '已取消操作。'
        return
      }
      const run = this.runId
      this.aborter = new AbortController(); this.state = 'processing'
      try { await this.playAnswer(result, run) }
      catch (error) { if (run === this.runId) this.error = error.message }
      finally { if (run === this.runId) { this.aborter = null; this.state = 'idle' } }
    },
    // 只朗读已完成的最终回复，等待确认时不播报待办参数或凭据。
    async playAnswer(result, run) {
        rememberScope(this.scope, result, this.owner)
        if (needsConfirmation(result)) {
          this.pending = result.confirmation; this.message = '请核对工具参数后决定是否继续。'; return
        }
        if (!result.response) { this.message = '本轮未返回可播放的文字。'; return }
        if (result.retrieval && result.retrieval.knowledgeReason) this.notice = result.retrieval.knowledgeReason
        if (result.memoryWrite && result.memoryWrite.status === 'FAILED') this.notice += ' 长期记忆任务创建失败。'
        if (result.memoryWrite && result.memoryWrite.status === 'QUEUED') this.notice += ' 长期记忆正在异步抽取。'
        this.items.push({ role: '智能体', text: result.response }); this.message = '正在合成语音…'
        const response = await fetch('/api/voice/tts', secureOptions({ method: 'POST', headers: { 'Content-Type': 'application/json' }, signal: this.aborter.signal,
          body: JSON.stringify({ configId: this.settings.ttsConfigId, voiceId: this.settings.voiceId, text: result.response }) }))
        if (!response.ok) { let detail = ''; try { detail = (await response.json()).message } catch (ignored) {} throw new Error(detail || '语音合成失败') }
        if (this.audioUrl) URL.revokeObjectURL(this.audioUrl)
        const audio = await response.blob(); if (run !== this.runId) return
        this.audioUrl = URL.createObjectURL(audio); this.player = new Audio(this.audioUrl)
        try { await this.player.play(); if (run === this.runId) this.message = '回答已播放，可使用下方播放器重听。' }
        catch (error) { if (run === this.runId) this.message = '回答已生成，请使用下方播放器播放。' }
    },
    async jsonFetch(url, options) {
      const response = await fetch(url, secureOptions(options)); let result = {}
      try { result = await response.json() } catch (ignored) {}
      if (!response.ok) throw new Error(result.message || '请求失败（' + response.status + '）')
      return result
    },
    wav(sourceRate) {
      const input = new Float32Array(this.samples); let offset = 0
      for (const chunk of this.chunks) { input.set(chunk, offset); offset += chunk.length }
      const rate = 16000; const count = Math.floor(input.length * rate / sourceRate)
      if (count < rate / 4) throw new Error('录音太短，请至少说一小句话')
      const buffer = new ArrayBuffer(44 + count * 2); const view = new DataView(buffer)
      function word(pos, text) { for (let i = 0; i < text.length; i++) view.setUint8(pos + i, text.charCodeAt(i)) }
      word(0, 'RIFF'); view.setUint32(4, 36 + count * 2, true); word(8, 'WAVE'); word(12, 'fmt '); view.setUint32(16, 16, true)
      view.setUint16(20, 1, true); view.setUint16(22, 1, true); view.setUint32(24, rate, true); view.setUint32(28, rate * 2, true)
      view.setUint16(32, 2, true); view.setUint16(34, 16, true); word(36, 'data'); view.setUint32(40, count * 2, true)
      for (let i = 0; i < count; i++) {
        const position = i * sourceRate / rate; const left = Math.floor(position); const fraction = position - left
        const sample = Math.max(-1, Math.min(1, (input[left] || 0) * (1 - fraction) + (input[left + 1] || 0) * fraction))
        view.setInt16(44 + i * 2, sample < 0 ? sample * 32768 : sample * 32767, true)
      }
      return new Blob([buffer], { type: 'audio/wav' })
    },
    closeMicrophone() {
      if (this.timer) window.clearTimeout(this.timer); this.timer = null
      if (this.processor) { this.processor.onaudioprocess = null; this.processor.disconnect(); this.processor = null }
      if (this.source) { this.source.disconnect(); this.source = null }
      if (this.stream) { for (const track of this.stream.getTracks()) track.stop(); this.stream = null }
      if (this.context) { this.context.close(); this.context = null }
    },
    stopEverything() {
      this.runId++
      this.closeMicrophone(); if (this.aborter) this.aborter.abort(); this.aborter = null
      if (this.player) { this.player.pause(); this.player = null }
      if (this.audioUrl) { URL.revokeObjectURL(this.audioUrl); this.audioUrl = '' }
      this.chunks = []; this.samples = 0; this.state = 'idle'; this.message = ''
    },
    clear() { this.stopEverything(); this.items = []; this.error = '' }
  }
}
</script>

<template>
  <div class="voice-debug">
    <p class="hint">点击开始后浏览器会请求麦克风权限；结束录音后依次识别、对话并朗读。录音最长 60 秒。</p>
    <div v-if="error" class="error">{{ error }}</div><p v-if="message" class="hint">{{ message }}</p><p v-if="notice" class="hint">{{ notice }}</p>
    <div class="voice-messages"><div v-if="!items.length" class="hint">开始说话后显示识别文字和智能体回答。</div><div v-for="(item, index) in items" :key="index"><strong>{{ item.role }}</strong><p>{{ item.text }}</p></div></div>
    <audio v-if="audioUrl" :src="audioUrl" controls></audio>
    <ToolApproval v-if="pending" :action="pending" :scope="scope" @resolved="resumeTool" />
    <div v-else class="voice-actions"><button v-if="state === 'idle'" class="primary" type="button" @click="start">🎙 开始录音</button><button v-else-if="state === 'recording'" class="primary" type="button" @click="finish">结束录音并发送</button><span v-else>正在处理…</span><button class="subtle" type="button" @click="stopEverything">打断</button><button class="subtle" type="button" @click="clear">清空</button></div>
  </div>
</template>

<style scoped>.voice-debug{margin-top:14px}.hint{font-size:12px;color:#71839a;line-height:1.6}.voice-messages{min-height:180px;max-height:360px;overflow:auto;background:#f7f9fc;border-radius:8px;padding:16px;margin:12px 0}.voice-messages p{white-space:pre-wrap;margin:6px 0 14px}.voice-actions{display:flex;gap:10px;align-items:center;margin-top:12px}audio{max-width:100%}</style>
