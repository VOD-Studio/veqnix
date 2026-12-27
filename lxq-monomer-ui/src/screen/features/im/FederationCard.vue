<!-- 外站机器人的权限申请或执行确认。界面由各网站共用的组件提供，这里只接上身份、资料和请求。 -->
<template>
  <kizuna-card
    class="federation-card" :theme="theme.isDark ? 'dark' : 'light'"
    :card.prop="card.content" :bot.prop="card.bot" :fallback.prop="card.fallback"
    :viewer.prop="viewer" :resolveUser.prop="resolveUser"
    @kizuna-answer="answer" @kizuna-withdraw="change($event, 'withdraw')" @kizuna-revoke="change($event, 'revoke')"
  />
</template>

<script setup>
import '@violetjs/kizuna'
import { computed } from 'vue'
import { useAuthStore } from '@/screen/app/store/auth'
import { useImStore } from '@/screen/app/store/im'
import { useThemeStore } from '@/screen/app/store/theme'
import { answerImFederationCard, changeImFederationCard } from '@/screen/entities/im/api'

const props = defineProps({
  message: { type: Object, required: true },
  /** 群已归档，只能看不能操作。 */
  readOnly: Boolean
})

const auth = useAuthStore()
const im = useImStore()
const theme = useThemeStore()
const card = computed(() => props.message.federationCard)
const viewer = computed(() => {
  const id = String(props.message.groupId)
  const group = [...im.conversations, ...im.groupContacts].find((item) => String(item.groupId) === id)
  const user = props.readOnly ? '' : group?.federation?.myAddress
  return user ? { user, siteAdmin: auth.isSuperAdmin } : null
})
// 人名资料更新时换一个函数，组件才会重新显示。
const resolveUser = computed(() => {
  const people = card.value.people || {}
  return (address) => people[address]
})

/** 组件等请求结束：期间禁用按钮，失败时显示错误文字。结果由服务端推送更新。 */
function answer({ detail: { action, values, waitUntil } }) {
  waitUntil(answerImFederationCard(props.message.groupId, props.message.msgId, action, values))
}

function change({ detail }, operation) {
  detail.waitUntil(changeImFederationCard(props.message.groupId, props.message.msgId, operation))
}
</script>

<style scoped>
.federation-card {
  --kizuna-accent: var(--portal-accent);
  --kizuna-paper: var(--portal-surface);
  --kizuna-ink: var(--portal-text);
  --kizuna-muted: var(--portal-muted);
  max-width: 100%;
}
</style>
