<template>
  <section ref="root" class="mic-settings" aria-label="语音录制">
    <div class="mic-settings__row">
      <strong>语音录制（麦克风）</strong>
      <small :data-tone="micStatus.tone">{{ micStatus.label }}</small>
      <button type="button" role="switch" :aria-checked="prefs.microphoneEnabled" :disabled="requestingMic"
              aria-label="允许录音（麦克风）" @click="toggleMicrophone"><span /></button>
    </div>
    <div class="mic-settings__detail">
      <p>{{ prefs.microphoneEnabled ? micActionHint || '可以在聊天中发送语音消息。' : '已关闭语音录制，聊天时不会调用麦克风。' }}</p>
      <template v-if="prefs.microphoneEnabled">
        <button v-if="micPermission === 'prompt'" class="mic-settings__action" type="button"
                :disabled="requestingMic" @click="requestMicNow">{{ requestingMic ? '请求中…' : '立即授权' }}</button>
        <button v-else-if="inApp && micPermission === 'denied'" class="mic-settings__action" type="button"
                @click="openMicSettings">打开系统权限设置</button>
        <button v-else-if="micPermission === 'denied'" class="mic-settings__action" type="button"
                @click="refresh">刷新状态</button>
      </template>
    </div>
    <p v-if="micError" role="alert">{{ micError }}</p>
  </section>
</template>

<script setup>
import { computed, ref } from 'vue'
import { useSitePreferencesStore } from '@/screen/app/store/sitePreferences'
import { inApp, nativeRequest } from '@/screen/shared/native'
import { useMicrophonePermission } from './useMicrophonePermission'

const prefs = useSitePreferencesStore()
const root = ref(null)
const micError = ref('')
const { microphonePermission: micPermission, microphoneBusy: requestingMic, acquireMicrophone, refresh } =
  useMicrophonePermission(root)

const micStatus = computed(() => {
  if (!prefs.microphoneEnabled) return { label: '已关闭', tone: 'muted' }
  if (micPermission.value === 'granted') return { label: '已授权', tone: 'ok' }
  if (micPermission.value === 'denied') return { label: inApp ? '未授权' : '浏览器已拦截', tone: 'warn' }
  if (micPermission.value === 'insecure') return { label: '需 HTTPS', tone: 'muted' }
  if (micPermission.value === 'unsupported') return { label: '不支持', tone: 'muted' }
  return { label: '待授权', tone: 'accent' }
})

const micActionHint = computed(() => {
  if (micPermission.value === 'checking') return '正在检查麦克风权限…'
  if (micPermission.value === 'unsupported') return '当前设备或浏览器不支持录音。'
  if (micPermission.value === 'prompt') return '发送语音前需要允许使用麦克风。'
  if (inApp && micPermission.value === 'denied') return '请在云门户的应用权限中允许使用麦克风。'
  if (micPermission.value === 'denied') return '请在浏览器地址栏站点设置中允许「麦克风」后刷新状态。'
  if (micPermission.value === 'insecure') return '当前非 HTTPS 安全环境，浏览器禁止调用麦克风。'
  return ''
})

async function openMicSettings() {
  micError.value = ''
  try { await nativeRequest('micSettings') } catch {
    micError.value = '请在系统设置中找到云门户，在应用权限中允许使用麦克风。'
  }
}

async function requestMicNow() {
  if (requestingMic.value) return
  micError.value = ''
  try {
    const stream = await acquireMicrophone(root.value.ownerDocument.defaultView, { permissionOnly: true })
    stream?.getTracks().forEach(track => track.stop())
  } catch (error) {
    micError.value = error.message
  }
}

function toggleMicrophone() {
  micError.value = ''
  prefs.setMicrophoneEnabled(!prefs.microphoneEnabled)
  if (prefs.microphoneEnabled && micPermission.value === 'prompt') requestMicNow()
}
</script>

<style scoped>
.mic-settings { font-size:14px; color:var(--screen-text-primary); }
.mic-settings__row { display:flex; align-items:center; gap:8px; flex-wrap:wrap; }
.mic-settings small { color:var(--screen-text-secondary); font-size:12px; }
.mic-settings small[data-tone=ok] { color:var(--portal-success); }
.mic-settings p { margin:0; color:var(--screen-text-secondary); font-size:13px; line-height:1.6; }
.mic-settings [role=alert] { color:var(--screen-color-danger); }
.mic-settings [role=switch] { display:grid; place-items:center; margin-left:auto; width:44px; height:44px; }
.mic-settings [role=switch] span { display:flex; width:44px; padding:3px; border-radius:99px; background:var(--portal-control-border); }
.mic-settings [role=switch] span::before { content:''; width:20px; height:20px; border-radius:50%; background:white; }
.mic-settings [aria-checked=true] span { justify-content:flex-end; background:var(--screen-color-primary); }
.mic-settings [aria-checked=true] span::before { background:var(--screen-text-on-primary); }
.mic-settings__detail { display:flex; align-items:center; justify-content:space-between; gap:12px; }
.mic-settings__action { min-height:40px; color:var(--portal-accent); font-weight:600; flex:none; }
@media (max-width:400px) {
  .mic-settings__detail { flex-wrap:wrap; gap:0; }
}
</style>
