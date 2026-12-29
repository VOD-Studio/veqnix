<template>
  <Teleport to="body">
    <dialog v-if="person" ref="dialog" class="bot-profile" aria-label="AI 资料"
            @click.self="close" @close="person = null">
      <article>
        <button type="button" class="close" aria-label="关闭 AI 资料" @click="close">×</button>
        <BotPortrait :name="name" :src="info?.botAvatar || person.avatar || person.peerAvatar" :size="80" />
        <h2>{{ name }}</h2>
        <small>{{ remote ? '跨站 AI · ' + source : '本站 AI' }}</small>
        <p v-if="loading" role="status">正在读取资料…</p>
        <p v-if="failed" role="status">暂时无法读取完整资料</p>
        <p v-if="signature">{{ signature }}</p>
        <p v-if="info?.personality && info.personality !== signature">{{ info.personality }}</p>
        <div v-if="info?.welcomeMessage || person.welcomeMessage" class="welcome">{{ info?.welcomeMessage || person.welcomeMessage }}</div>
        <footer>
          <button v-if="canMention" type="button" @click="mention">@ 提问</button>
          <button v-if="info?.enabled && info.privateChatEnabled && info.botUserId" class="primary"
                  type="button" @click="chat">发消息</button>
        </footer>
      </article>
    </dialog>
  </Teleport>
</template>

<script setup>
import { ref, computed, nextTick, shallowRef } from 'vue'
import { useRouter } from 'vue-router'
import { fetchGlobalBotInfo } from '@/screen/entities/im/api'
import BotPortrait from './BotPortrait.vue'

const emit = defineEmits(['mention'])
const router = useRouter()
const dialog = ref(null)
const person = shallowRef(null)
const info = shallowRef(null)
const failed = ref(false)
const loading = ref(false)
const canMention = ref(false)
const address = computed(() => person.value?.federationId || person.value?.senderFederationId || person.value?.peerFederationId)
const remote = computed(() => {
  const id = person.value?.userId ?? person.value?.senderId ?? person.value?.peerUserId
  if (String(id) === '-2') return false
  return Boolean(address.value || person.value?.remote || person.value?.peerDomain || person.value?.federatedDirect)
})
const source = computed(() => address.value?.split('@').pop() || person.value?.peerDomain || '其他站点')
const name = computed(() => info.value?.botName || person.value?.nickName || person.value?.peerNickName || person.value?.senderDisplayName || 'AI 机器人')
const signature = computed(() => info.value?.signature || person.value?.signature)
function close() { dialog.value?.close() }
function chat() {
  close()
  router.push({ path: '/chat', query: { userId: String(info.value.botUserId) } })
}
function mention() {
  close()
  emit('mention', person.value)
}
async function show(member, mentionable = false) {
  const current = { ...member }
  person.value = current
  canMention.value = mentionable
  info.value = null
  failed.value = false
  loading.value = !remote.value
  await nextTick()
  if (person.value !== current || !dialog.value) return
  dialog.value.showModal()
  if (remote.value) return
  try {
    const data = await fetchGlobalBotInfo()
    if (person.value === current) info.value = data
  } catch {
    if (person.value === current) failed.value = true
  } finally {
    if (person.value === current) loading.value = false
  }
}
defineExpose({ show })
</script>

<style scoped>
.bot-profile { box-sizing:border-box; width:min(352px,92vw); max-height:85dvh; padding:0; margin:auto; border:1px solid var(--screen-border-hairline); border-radius:24px; color:var(--portal-text,CanvasText); background:var(--screen-bg-surface,Canvas); box-shadow:0 22px 64px #10153730; }
.bot-profile::backdrop { background:#10132460; }
article { padding:32px 22px 24px; text-align:center; overflow-wrap:anywhere; background:linear-gradient(color-mix(in srgb,var(--portal-accent) 13%,transparent),transparent 150px); }
h2 { font-size:21px; margin:12px 0 6px; }
small { color:var(--portal-accent); }
p,.welcome { font-size:14px; line-height:1.6; white-space:pre-line; margin:16px 0 0; }
.welcome { padding:14px; border-radius:14px; background:color-mix(in srgb,currentColor 5%,transparent); text-align:left; }
footer { display:flex; gap:12px; }
button { cursor:pointer; flex:1; border:0; border-radius:14px; padding:12px; margin-top:22px; background:color-mix(in srgb,var(--portal-accent) 12%,transparent); color:var(--portal-accent); font-weight:600; }
.primary { background:var(--portal-accent,#5844da); color:white; }
.close { position:absolute; inset:10px 10px auto auto; color:inherit; font-size:22px; margin:0; width:38px; height:38px; padding:0; background:transparent; }
</style>
