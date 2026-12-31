<template>
  <section class="bot-card" role="group" aria-label="机器人操作确认" @click.stop>
    <header>
      <AppIcon name="shield" :size="18" />
      <strong>{{ card.title || '操作确认' }}</strong>
      <span aria-live="polite">{{ status }}</span>
    </header>
    <div v-if="targetId || card.targetName" class="target">
      <AppAvatar :name="name" :src="member?.avatar || card.targetAvatar" :size="40" />
      <div><small>操作对象</small><strong>{{ name }}</strong></div>
    </div>
    <p v-else>{{ card.preview || '无法读取操作信息' }}</p>
    <p v-if="card.action === 'mute'">禁言时长 · {{ muteDuration }}</p>
    <p v-if="card.reason">原因 · {{ card.reason }}</p>
    <footer v-if="status === '待确认'">
      <small>{{ owner ? countdown + ' 后失效' : '仅发起人可确认' }}</small>
      <template v-if="owner && !archived">
        <button type="button" @click="submit('取消')">取消</button>
        <button class="primary" type="button" @click="submit('确认')">确认执行</button>
      </template>
    </footer>
  </section>
</template>

<script setup>
import { computed, ref, watchEffect } from 'vue'
import { useImStore } from '@/screen/app/store/im'
import { useAuthStore } from '@/screen/app/store/auth'
import AppAvatar from '@/screen/shared/ui/AppAvatar.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import feedback from '@/utils/feedback'

const props = defineProps({ message: { type: Object, required: true }, archived: Boolean })
const im = useImStore()
const auth = useAuthStore()
const card = computed(() => {
  try { return JSON.parse(props.message.content) || {} } catch { return {} }
})
const muteDuration = computed(() => {
  const { minutes, duration } = card.value
  if (minutes === 0) return '直到解除禁言'
  if (Number.isInteger(minutes) && minutes > 0) {
    if (minutes === 60) return '1 小时'
    if (minutes === 1440) return '1 天'
    return minutes + ' 分钟'
  }
  return duration || '未提供时长'
})
const group = computed(() => props.message.groupId)
const targetId = computed(() => card.value.targetId || card.value.preview?.match?.(/（ID (\d+)）$/)?.[1])
const member = computed(() => (im.groupMembers[group.value] || []).find(m => card.value.targetFederationId
  ? m.federationId === card.value.targetFederationId : String(m.userId) === String(targetId.value)))
const name = computed(() => im.groupDisplayName(group.value, targetId.value,
  card.value.targetName || card.value.preview?.replace?.(/^(解除禁言|禁言|移出) |（ID \d+）$/g, '') || '群成员', card.value.targetFederationId))
const owner = computed(() => Boolean(auth.userInfo?.userId) && String(auth.userInfo.userId) === card.value.initiatorId)
const now = ref(Date.now())
const remaining = computed(() => Math.max(0, Math.ceil((Number(card.value.expiresAtMs) - now.value) / 1000)))
const countdown = computed(() => [Math.floor(remaining.value / 60), remaining.value % 60].map(v => String(v).padStart(2, '0')).join(':'))
const busy = ref(false)
// Match the server's reply to this initiator's command. Sending a command alone never proves success.
const status = computed(() => {
  const data = card.value
  const actor = String(data.initiatorId || '')
  if (!actor || !props.message.senderBot || props.message.revoked || !/^[0-9a-f]{8}$/.test(data.token)
      || !group.value || String(group.value) !== data.groupId || !Number.isFinite(data.expiresAtMs)) return '已失效'
  const messages = im.messagesByConversation['g' + group.value] || []
  const command = messages.find(m => {
    if (String(m.senderId) !== actor || m.failed) return false
    const text = String(m.content || '').trim()
    const prefix = '@' + data.botName + ' '
    const action = data.botName && text.startsWith(prefix) ? text.slice(prefix.length).trimStart() : text
    return action === '确认 ' + data.token || action === '取消 ' + data.token
  })
  if (command?.msgId) {
    const reply = messages.find(m => m.senderBot && m.clientMsgId === 'bot-reply-' + command.msgId)
    if (reply) {
      if (reply.content.includes('已取消本次操作')) return '已取消'
      if (reply.content.includes('已完成本次群管理操作')
          || (data.action === 'mute' && reply.content.endsWith('已完成禁言，时长为' + muteDuration.value + '。'))) return '已执行'
      return '已回复'
    }
  }
  if (!remaining.value) return '已过期'
  return busy.value || command ? '已提交' : '待确认'
})
watchEffect(cleanup => {
  if (!remaining.value) return
  const timer = setTimeout(() => { now.value = Date.now() }, 1000)
  cleanup(() => clearTimeout(timer))
})
async function submit(action) {
  now.value = Date.now()
  if (props.archived || !owner.value || status.value !== '待确认'
    || String(im.currentConversation?.groupId) !== card.value.groupId) return
  busy.value = true
  try { await im.sendText(action + ' ' + card.value.token) }
  catch (error) { feedback.error(error?.message || '操作发送失败') }
  finally { busy.value = false }
}
</script>

<style scoped>
.bot-card { box-sizing:border-box; width:min(300px,100%); min-width:min(248px,100%); padding:14px; border:1px solid var(--screen-border-hairline); border-radius:16px; background:var(--portal-surface,Canvas); color:var(--portal-text,CanvasText); display:grid; gap:12px; font-size:14px; overflow-wrap:anywhere; }
header, footer, .target { display:flex; align-items:center; gap:8px; flex-wrap:wrap; }
header span { margin-left:auto; border-radius:10px; padding:3px 8px; color:var(--portal-accent); background:color-mix(in srgb,currentColor 10%,transparent); font-size:12px; }
header svg { color:var(--portal-accent); }
.target { background:color-mix(in srgb,currentColor 5%,transparent); border-radius:12px; padding:10px; gap:12px; }
.target div { flex:1; min-width:0; display:grid; gap:2px; }
.target strong { font-size:16px; }
small, p { margin:0; color:var(--portal-muted); font-size:12px; font-variant-numeric:tabular-nums; }
footer small { margin-right:auto; }
button { border:none; border-radius:10px; padding:10px; font:inherit; font-size:13px; cursor:pointer; background:transparent; color:inherit; }
.primary { background:var(--portal-accent,#5346c7); color:white; font-weight:600; }
</style>
