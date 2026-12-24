<template>
  <button type="button" class="email-code-button" :disabled="disabled || sending || seconds > 0" @click="send">
    <AppIcon v-if="appPhone" :name="sending ? 'clock' : 'send'" :size="16" />
    <i v-else :class="sending ? 'fa-solid fa-spinner fa-spin' : 'fa-regular fa-paper-plane'" aria-hidden="true"></i>
    {{ seconds > 0 ? `${seconds} 秒后重发` : sending ? '正在发送' : '发送验证码' }}
  </button>
</template>

<script setup>
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import { useAppPhone } from '@/screen/shared/composables/useAppPhone'
import feedback from '@/utils/feedback'
import { onBeforeUnmount, ref } from 'vue'
import { sendEmailCode } from '@/screen/entities/auth/api'

const appPhone = useAppPhone()
const props = defineProps({
  email: { type: String, default: '' },
  scene: { type: String, required: true },
  disabled: { type: Boolean, default: false }
})
const emit = defineEmits(['sent', 'error'])
const sending = ref(false)
const seconds = ref(0)
let timer

async function send() {
  const email = props.email.trim()
  if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) {
    emit('error', '请先填写有效的邮箱地址')
    return
  }
  sending.value = true
  try {
    const result = await sendEmailCode(email, props.scene)
    seconds.value = Number(result?.resendIn) || 60
    window.clearInterval(timer)
    timer = window.setInterval(() => {
      seconds.value -= 1
      if (seconds.value <= 0) window.clearInterval(timer)
    }, 1000)
    feedback.success('验证码已发送，请在 5 分钟内使用。')
    emit('sent', result)
  } catch (error) {
    emit('error', error.message || '验证码发送失败')
  } finally {
    sending.value = false
  }
}

onBeforeUnmount(() => window.clearInterval(timer))
</script>

<style scoped>
.email-code-button {
  display: inline-flex;
  min-width: 124px;
  min-height: 44px;
  padding: 0 12px;
  align-items: center;
  justify-content: center;
  gap: 7px;
  color: var(--screen-text-primary);
  background-color: var(--screen-bg-card);
  background-image: var(--screen-paper-noise);
  border: 1px solid var(--screen-border-color);
  border-radius: 8px;
  font-size: 12px;
  white-space: nowrap;
  transition: color var(--screen-transition-fast), border-color var(--screen-transition-fast), background var(--screen-transition-fast);
}

.email-code-button:hover:not(:disabled) { color:var(--screen-color-cinnabar);border-color:var(--screen-color-cinnabar);background-color:var(--screen-color-cinnabar-soft); }
.email-code-button:disabled { opacity: .6; cursor: not-allowed; }
</style>
