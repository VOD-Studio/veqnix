<template>
  <div v-if="initialRouteState" class="initial-route">
    <div>
      <b><AppLogo v-if="!inApp" :size="52" alt="" />{{ inApp ? 'veqnix' : '云门户' }}</b>
      <p role="status">{{ initialRouteMessages[initialRouteState] }}</p>
      <button v-if="initialRouteState !== 'loading'" type="button" @click="reloadInitialRoute">重新加载</button>
    </div>
  </div>
  <router-view v-else />
  <ChatWorkspace v-if="chatRequested && auth.token" :key="'chat-' + sessionRevision" :outlet="chatOutlet" />
  <YunduCanvas v-if="yundu" />
  <SiteMotionScene v-else-if="!inApp" />
  <FeedbackHost />
  <ImNotifyHost v-if="desktopAlerts" />
  <ReleaseNotesHost />
  <!-- 全站悬浮 2D 卡通 AI 助手：所有登录页面常驻靠边悬浮，可自由拖动，与智能问数共用持久化会话 -->
  <FloatingAiAssistant v-if="(!inApp || isLegacyAppRoute) && auth.token" :key="'ai-' + sessionRevision" />
</template>

<script setup>
import AppLogo from '@/screen/shared/ui/AppLogo.vue'
import { localeContextKey } from 'element-plus'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import { computed, defineAsyncComponent, onBeforeUnmount, onMounted, provide, ref, shallowRef, watch } from 'vue'
import { useEventListener } from '@vueuse/core'
import { useRouter } from 'vue-router'
import { isLegacyAppRouteName } from '@/screen/veqnix/legacyRoutes'
import { useAuthStore } from '@/screen/app/store/auth'
import { useImStore } from '@/screen/app/store/im'
import { useImAppearanceStore } from '@/screen/app/store/imAppearance'
import { useGameStore } from '@/screen/app/store/game'
import { useNotifyStore } from '@/screen/app/store/notify'
import { desktopAlerts, resetIncomingNotifications } from '@/screen/features/im/notify'
import FeedbackHost from '@/components/FeedbackHost.vue'
import feedback from '@/utils/feedback'
import { getToken, ensureDeviceAccess, sameDevice } from '@/screen/shared/api/token'
import { inApp } from '@/screen/shared/native'
import { setupViewportAnimationPause } from '@/screen/shared/utils/viewportAnimationPause'

const ImNotifyHost = defineAsyncComponent(() => import('@/screen/features/im/ImNotifyHost.vue'))
const ReleaseNotesHost = defineAsyncComponent(() => import('@/screen/features/release/ReleaseNotesHost.vue'))
import { useYundu } from '@/screen/shared/theme/yundu'
const yundu = useYundu()
const YunduCanvas = defineAsyncComponent(() => import('@/screen/widgets/ink/YunduCanvas.vue'))
const SiteMotionScene = defineAsyncComponent(() => import('@/screen/widgets/SiteMotionScene.vue'))

// 门户和招聘工作台可在管理后台组件库加载之前独立打开。
provide(localeContextKey, shallowRef(zhCn))

// WebView 在输入后把 :focus-visible 传给返回时恢复焦点的按钮。保留焦点，只在键盘导航时显示焦点框。
if (inApp) {
  const root = document.documentElement
  root.dataset.appInput = 'touch'
  useEventListener(window, 'pointerdown', () => {
    if (root.dataset.appInput !== 'touch') root.dataset.appInput = 'touch'
  }, { capture: true, passive: true })
  useEventListener(window, 'keydown', event => {
    // 原生返回会派发合成 Escape，输入法和编辑光标也不代表正在导航。
    if (!event.isTrusted || event.isComposing || root.dataset.appInput === 'keyboard') return
    const target = event.composedPath()[0]
    if (event.key !== 'Tab' && (target.isContentEditable || target.matches?.('input, textarea'))) return
    if (['Tab', 'Enter', ' ', 'Escape', 'Home', 'End'].includes(event.key) || event.key.startsWith('Arrow')) {
      root.dataset.appInput = 'keyboard'
    }
  }, { capture: true })
  onBeforeUnmount(() => { delete root.dataset.appInput })
} else {
  const root = document.documentElement
  useEventListener(window, 'pointerdown', event => {
    root.toggleAttribute('data-portal-touch', event.pointerType === 'touch')
    root.removeAttribute('data-portal-keyboard')
  }, { capture: true, passive: true })
  useEventListener(window, 'keydown', event => {
    if (event.key !== 'Tab') return
    root.removeAttribute('data-portal-touch')
    root.setAttribute('data-portal-keyboard', '')
  }, { capture: true })
}

// 全站动效治理器：以 body 为根，涵盖门户、HR、独立登录页及其 Teleport 弹层，
// 离屏暂停与科技态装饰；各布局内部的嵌套挂载会自动退化为 noop，不会重复装饰。
let cleanupViewportPause = null
let initialRouteTimer
let stopWatchingInitialRoute
const router = useRouter()
const initialRouteState = ref('loading')
const initialRouteMessages = {
  loading: inApp ? '正在连接 veqnix…' : '正在连接云门户…',
  slow: '连接耗时较长，仍在等待页面响应。',
  failed: '页面暂时无法打开。'
}

function completeInitialRoute() {
  window.clearTimeout(initialRouteTimer)
  stopWatchingInitialRoute?.()
  initialRouteState.value = ''
}

function reloadInitialRoute() {
  window.location.reload()
}

const auth = useAuthStore()
useEventListener(window, 'yunmenhu:renewed', () => {
  const next = getToken()
  if (sameDevice(auth.token, next)) auth.token = next
})
const renewalCheck = inApp && window.setInterval(() => {
  if (!document.hidden && navigator.onLine) ensureDeviceAccess().catch(() => {})
}, 10 * 60000)
onBeforeUnmount(() => window.clearInterval(renewalCheck))
const im = useImStore()
const imAppearance = useImAppearanceStore()
const game = useGameStore()
const notify = useNotifyStore()
const ChatWorkspace = defineAsyncComponent(() => import('@/screen/features/im/ChatWorkspace.vue'))
const FloatingAiAssistant = defineAsyncComponent(() => import('@/screen/widgets/FloatingAiAssistant.vue'))
const sessionRevision = ref(0)
const chatRequested = ref(false)
const chatOutlet = shallowRef(null)
const isLegacyAppRoute = computed(() => inApp && isLegacyAppRouteName(router.currentRoute.value.name))
provide('portal-chat-outlet', chatOutlet)

watch([() => auth.token, () => router.currentRoute.value.name], ([token, name], [previousToken] = []) => {
  if (token !== previousToken && !sameDevice(token, previousToken)) {
    sessionRevision.value++
    chatRequested.value = false
  }
  if (token && name === 'PortalChat') chatRequested.value = true
}, { immediate: true })

onMounted(() => {
  // index.html 的无依赖 Boot 层只在 Vue 已完成首轮挂载后退场。
  window.__lxqBoot?.complete?.()
  initialRouteTimer = window.setTimeout(() => { initialRouteState.value = 'slow' }, 4000)
  stopWatchingInitialRoute = router.afterEach((_to, _from, failure) => {
    if (!failure) completeInitialRoute()
  })
  router.isReady().then(completeInitialRoute, () => {
    window.clearTimeout(initialRouteTimer)
    if (initialRouteState.value) initialRouteState.value = 'failed'
  })
  cleanupViewportPause = setupViewportAnimationPause(document.body)
})

// 平台账号登录后全局建立聊天连接，因此不进入聊天页也能及时看到未读提醒。
// token 已统一为 Cookie Admin-Token（门户/HR/后台同一会话），此处 watch 门户侧 store。
watch(() => auth.token, (token, previousToken) => {
  if (sameDevice(token, previousToken)) {
    im.updateAccess(token)
    game.updateAccess(token)
    return
  }
  if (!token || (previousToken && previousToken !== token)) {
    feedback.closeAll()
    im.resetState()
    imAppearance.reset()
    game.resetState()
    notify.resetState()
    resetIncomingNotifications()
  }
  if (token) {
    im.connect(token)
    im.loadUnread().catch(() => {
      // 响应拦截器已清除失效 token 时，同步 Pinia 状态并关闭聊天连接。
      if (!getToken()) auth.logout()
    })
    // 站内通知未读数（离线期间的提醒靠这里的 REST 兜底，不依赖 WS 补推）
    notify.loadUnread().catch(() => {})
    // 游戏对战连接（/ws/game）：全局在线才能实时收到对战邀请与开局/落子帧
    game.connect(token)
  }
}, { immediate: true })

// 原生恢复、浏览器转到前台和网络恢复可能连续到达，合并同一轮刷新。
let resumeTimer
function resumePortal() {
  if (document.hidden || !navigator.onLine || !auth.token || (!inApp && !document.documentElement.classList.contains('portal-shell'))) return
  const account = auth.token
  clearTimeout(resumeTimer)
  resumeTimer = setTimeout(async () => {
    if (document.hidden || auth.token !== account) return
    if (!getToken()) return auth.logout()
    if (getToken() !== account) return
    try { await ensureDeviceAccess(account) } catch { return }
    if (account !== auth.token && !sameDevice(account, auth.token)) return
    im.resume()
    game.resume()
    notify.loadUnread().catch(() => {})
  }, 180)
}
useEventListener(window, ['online', 'offline'], () => { im.networkAvailable = navigator.onLine })
useEventListener(window, ['online', 'yunmenhu:resume'], resumePortal)
useEventListener(document, 'visibilitychange', resumePortal)

onBeforeUnmount(() => {
  clearTimeout(resumeTimer)
  window.clearTimeout(initialRouteTimer)
  stopWatchingInitialRoute?.()
  cleanupViewportPause?.()
  cleanupViewportPause = null
  im.disconnect()
  game.disconnect()
  resetIncomingNotifications()
})
</script>

<style scoped>
.initial-route {
  display: grid;
  box-sizing: border-box;
  min-height: 100dvh;
  padding: 24px;
  place-items: center;
  color: var(--lxq-boot-fg, #16151d);
  background: var(--lxq-boot-bg, #f7f7fa);
  text-align: center;
  font: 14px/1.65 system-ui, sans-serif;
}

.initial-route .app-logo { display: block; margin: 0 auto 12px; }

.initial-route b {
  display: block;
  margin-bottom: 14px;
  font: 600 14px/1 monospace;
  letter-spacing: .24em;
}

.initial-route p { margin: 0; }

:global(html[data-veqnix-mode] .initial-route button) { color: white; background: var(--lxq-boot-action); border: none; }

.initial-route button {
  min-height: 44px;
  margin-top: 14px;
  padding: 6px 14px;
  color: inherit;
  background: transparent;
  border: 1px solid currentColor;
  border-radius: 999px;
  cursor: pointer;
}
</style>
