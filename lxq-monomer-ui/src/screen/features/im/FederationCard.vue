<!-- 外站机器人的权限申请或执行确认。界面由各网站共用的组件提供，这里只接上身份、资料和请求。 -->
<template>
  <div ref="hostEl" class="federation-card-host">
    <div v-if="inForeignDoc" class="federation-card-pip-fallback">
      <strong>{{ normalizedContent?.title || '跨站机器人卡片' }}</strong>
      <p>{{ card.fallback || '请在主聊天窗口中查看并操作此卡片。' }}</p>
    </div>
    <kizuna-card
      v-else
      class="federation-card" :theme="isDark ? 'dark' : 'light'"
      :card.prop="normalizedContent" :bot.prop="card.bot" :fallback.prop="card.fallback"
      :viewer.prop="viewer" :resolveUser.prop="resolveUser"
      @kizuna-answer="answer" @kizuna-withdraw="change($event, 'withdraw')" @kizuna-revoke="change($event, 'revoke')"
    />
  </div>
</template>

<script setup>
import '@violetjs/kizuna'
import { computed, onMounted, ref } from 'vue'
import { useAuthStore } from '@/screen/app/store/auth'
import { useImStore } from '@/screen/app/store/im'
import { useThemeStore } from '@/screen/app/store/theme'
import { useVeqnixThemeStore } from '@/screen/veqnix/store/veqnixTheme'
import { resolveMediaUrl } from '@/screen/entities/im/media'
import { answerImFederationCard, changeImFederationCard } from '@/screen/entities/im/api'

const props = defineProps({
  message: { type: Object, required: true },
  /** 群已归档，只能看不能操作。 */
  readOnly: Boolean
})

const auth = useAuthStore()
const im = useImStore()
const theme = useThemeStore()
const vxTheme = useVeqnixThemeStore()
const hostEl = ref(null)
const inForeignDoc = ref(false)

onMounted(() => {
  inForeignDoc.value = Boolean(hostEl.value && hostEl.value.ownerDocument !== document)
})

const isDark = computed(() => Boolean(theme.isDark || vxTheme.isDark))
const card = computed(() => props.message.federationCard)

// 服务端下发相对媒体路径（如 /file/statics/...），统一补齐网关前缀避免卡片主图裂图。
const normalizedContent = computed(() => {
  const raw = card.value?.content
  if (!raw || typeof raw !== 'object') return raw
  const imgUrl = raw.image?.url
  if (!imgUrl) return raw
  const resolved = resolveMediaUrl(imgUrl)
  if (resolved === imgUrl) return raw
  return {
    ...raw,
    image: { ...raw.image, url: resolved }
  }
})

const viewer = computed(() => {
  const id = String(props.message.groupId)
  const group = [...im.conversations, ...im.groupContacts].find((item) => String(item.groupId) === id)
  const user = props.readOnly ? '' : group?.federation?.myAddress
  return user ? { user, siteAdmin: auth.isSuperAdmin } : null
})

// 人名资料更新时换一个函数，组件才会重新显示；头像相对路径同样补齐媒体前缀。
const resolveUser = computed(() => {
  const people = card.value?.people || {}
  return (address) => {
    const person = people[address]
    if (!person) return undefined
    const avatar = person.avatar ? resolveMediaUrl(person.avatar) : ''
    return avatar === person.avatar ? person : { ...person, avatar }
  }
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
.federation-card-host {
  max-width: min(320px, 100%);
  -webkit-user-select: text;
  user-select: text;
}

.federation-card {
  --kizuna-accent: var(--portal-accent, var(--on, #1e6fe8));
  --kizuna-paper: var(--portal-surface, var(--card, #ffffff));
  --kizuna-ink: var(--portal-text, var(--ink, #151a22));
  --kizuna-muted: var(--portal-muted, var(--sub, #525b69));
  display: block;
  max-width: min(320px, 100%);
  -webkit-user-select: text;
  user-select: text;
}

.federation-card-pip-fallback {
  padding: 12px 14px;
  border-radius: 12px;
  background: var(--portal-surface, var(--card, #ffffff));
  border: 1px solid var(--portal-hairline, rgba(0, 0, 0, 0.08));
  color: var(--portal-text, var(--ink, #151a22));
  font-size: 13px;
  line-height: 1.5;
}

.federation-card-pip-fallback p {
  margin: 4px 0 0;
  color: var(--portal-muted, var(--sub, #525b69));
  font-size: 12px;
}
</style>
