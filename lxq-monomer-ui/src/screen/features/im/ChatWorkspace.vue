<template>
  <FeedbackHost v-if="mode === 'pip'" :owner-document="pipDocument" />
  <Teleport :to="target">
    <section ref="frame" class="screen-scope im-workspace" :data-mode="mode"
             :inert="mode === 'hidden'" :aria-hidden="mode === 'hidden' || undefined"
             aria-label="即时协作聊天窗口">
      <ChatPage ref="chatPage" :window-mode="mode" @minimize="minimize" />
    </section>
  </Teleport>

  <Teleport v-if="outlet && mode !== 'full' && !restricted" :to="outlet">
    <section class="im-workspace-empty" aria-labelledby="im-workspace-empty-title">
      <AppIcon name="message" :size="26" :stroke-width="1.5" />
      <h1 id="im-workspace-empty-title">即时协作</h1>
      <p>{{ mode === 'pip' ? '聊天已切换为置顶小窗，浏览器最小化或切换网站都能继续使用。' : '聊天小窗已关闭，当前会话和草稿已保留。' }}</p>
      <div class="im-workspace-empty__actions">
        <AppButton ref="restoreButton" @click="maximize">返回聊天</AppButton>
        <AppButton v-if="canPip && mode === 'hidden'" type="plain" @click="minimize">重新打开置顶小窗</AppButton>
      </div>
    </section>
  </Teleport>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, ref, shallowRef, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/screen/app/store/auth'
import { useImStore } from '@/screen/app/store/im'
import useLockStore from '@/store/modules/lock'
import ChatPage from '@/screen/pages/ChatPage.vue'
import FeedbackHost from '@/components/FeedbackHost.vue'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import { chatPipSupported, closeChatPip, isChatPipActive, onChatPipChange, openChatPip } from './chatPip.js'

// 聊天呈现方式：full（/chat 整页）| pip（系统级置顶小窗，内容整体搬入）| hidden（收起，空态可重开）。
// 页内悬浮小窗已随桌面版一并下线：小窗入口只保留置顶小窗（需 Edge/Chrome 116+，
// 不支持的浏览器不显示入口），关闭/收起统一回到 hidden。
const props = defineProps({ outlet: { type: Object, default: null } })
const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const im = useImStore()
const lock = useLockStore()
const presentation = ref('full')
const restricted = computed(() => lock.isLock || route.path === '/lock')
const canPip = chatPipSupported()
const pipDocument = shallowRef(null)
const mode = computed(() => {
  if (restricted.value) return 'hidden'
  // 置顶小窗开着时内容整体搬进 PiP 窗口；关闭后落回 hidden（空态可重新打开或返回聊天）
  if (pipDocument.value) return 'pip'
  return presentation.value === 'full' && props.outlet ? 'full' : 'hidden'
})
const target = computed(() => {
  if (mode.value === 'pip') return pipDocument.value.body
  return mode.value === 'full' ? props.outlet : 'body'
})
const frame = ref(null)
const chatPage = ref(null)
const restoreButton = ref(null)
let navigation = 0

// 原生关闭小窗（右上角 ❌/返回标签页/关闭标签页）时收回状态，内容回到页面隐藏态
const stopPipChange = onChatPipChange(() => {
  if (!isChatPipActive()) pipDocument.value = null
})
// 锁屏时关闭置顶小窗，避免聊天内容留在锁屏页外。
watch(restricted, (value) => { if (value) closeChatPip() }, { immediate: true })

/** "小窗"：直接弹出系统级置顶小窗，页面退到空态（窗口生命周期由原生 ❌ 控制）。 */
async function minimize() {
  navigation += 1
  chatPage.value?.preserveLayout()
  presentation.value = 'hidden'
  if (!canPip) return
  try {
    const win = await openChatPip()
    pipDocument.value = win.document
  } catch (error) {
    // 浏览器策略拒绝（如手势失效）等罕见路径：保持隐藏态，仅记日志
    console.warn('[im] 置顶小窗打开失败', error)
  }
}

async function maximize() {
  const request = ++navigation
  closeChatPip()
  chatPage.value?.preserveLayout()
  if (route.name !== 'PortalChat') {
    const id = String(im.currentConversationId ?? '')
    const query = id.startsWith('g') ? { groupId: id.slice(1) } : id ? { conversationId: id } : {}
    await router.push({ name: 'PortalChat', query })
    if (request !== navigation || route.name !== 'PortalChat') return
  }
  presentation.value = 'full'
  await nextTick()
  frame.value?.querySelector('[data-im-minimize]')?.focus({ preventScroll: true })
}

watch(() => route.name, (name) => {
  if (name === 'PortalChat') presentation.value = 'full'
})
watch(() => [route.query.conversationId, route.query.groupId, route.query.userId], (query, previous) => {
  if (route.name === 'PortalChat' && presentation.value === 'hidden'
    && query.some((value, index) => value && value !== previous[index])) presentation.value = 'full'
})

onBeforeUnmount(() => {
  navigation += 1
  stopPipChange()
  // 登录态切换时本组件按 token 重建，旧实例负责关掉自己开出的小窗
  closeChatPip()
})
</script>

<style scoped>
.im-workspace {
  min-height: 0;
}

.im-workspace[data-mode='pip'] {
  display: flex;
  height: 100dvh;
  flex-direction: column;
  background: var(--portal-surface);
}

.im-workspace[data-mode='hidden'] {
  /* 保留会话、滚动容器和草稿，离开时停止布局和循环动效。 */
  display: none;
}

.im-workspace-empty {
  display: grid;
  justify-items: start;
  gap: 14px;
  width: min(1320px, 100%);
  min-height: calc(100dvh - var(--screen-nav-height));
  margin-inline: auto;
  padding: clamp(28px, 6vw, 68px) clamp(20px, 6vw, 68px);
  align-content: start;
  background: var(--portal-bg);
  color: var(--portal-text);
}

.im-workspace-empty > .app-icon { color: var(--portal-accent); }
.im-workspace-empty h1 { margin: 0; font: 700 clamp(23px, 3.5vw, 32px) var(--portal-serif); }
.im-workspace-empty p { margin: 0 0 6px; color: var(--portal-muted); font-size: 14px; }
.im-workspace-empty__actions { display: flex; flex-wrap: wrap; gap: 8px; }
</style>
