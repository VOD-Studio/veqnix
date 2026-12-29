<template>
  <AppConfirm :state="confirmState" @settle="settle" />
</template>

<script setup>
import { watch } from 'vue'
import { useImStore } from '@/screen/app/store/im'
import { useAuthStore } from '@/screen/app/store/auth'
import { useConfirm } from '@/screen/shared/ui/useConfirm'
import AppConfirm from '@/screen/shared/ui/AppConfirm.vue'
import feedback from '@/utils/feedback'

const im = useImStore()
const auth = useAuthStore()
const { confirmState, confirm, settle } = useConfirm()
const shown = new Set()
watch(() => im.currentConversationId, () => settle(false))
watch(() => im.currentMessages?.at(-1), async msg => {
  if (Number(msg?.msgType) !== 13 || !msg.senderBot || msg.revoked || confirmState.value.open) return
  let data
  try { data = JSON.parse(msg.content) } catch { return }
  const valid = () => data && String(auth.userInfo?.userId) === data.initiatorId &&
    String(im.currentConversation?.groupId) === data.groupId && data.expiresAtMs > Date.now() &&
    !msg.revoked && im.currentMessages.includes(msg)
  if (!valid() || !['mute', 'unmute', 'remove'].includes(data.action) ||
      !/^[a-f0-9]{8}$/.test(data.token) || shown.has(data.token)) return
  shown.add(data.token)
  const agreed = await confirm({ title: data.title, message: data.preview + '。确认后立即执行。', danger: data.action !== 'unmute', confirmText: '确认执行' })
  if (!agreed) return
  if (!valid()) return feedback.error('请求已失效，请重新发起')
  try { await im.sendText('确认 ' + data.token) }
  catch (err) { feedback.error(err?.message || '发送确认指令失败') }
}, { immediate: true })
</script>
