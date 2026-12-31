<template>
  <!-- 流动晕染背景：游戏牌桌由新壳层接管，普通页面保留统一背景过渡 -->
  <VxWashBg :disabled="isGameTable && !isVxTable" />

  <div class="vx-shell-stage">
    <Transition :name="shellTransitionName">
      <div v-if="isLegacy" key="legacy" class="vx-shell-pane">
        <LegacySiteLayout :app-managed="true" class="vx-shell-pane vx-legacy-host" />
      </div>
      <VeqnixAppShell v-else key="veqnix" :app-managed="true" class="vx-shell-pane" />
    </Transition>
  </div>

  <!-- 跨页悬浮迷你播放条：在论坛/消息等标签页切换时保持常驻不中断，支持收起与隐藏 -->
  <VxMiniPlayer
    :suppressed="suppressMiniPlayer"
    :above-tab-bar="showTabBar"
    :tab-collapsed="tabCollapsed"
  />

  <!-- 全局持久化液态玻璃小岛底栏：覆盖全部 5 个根标签页（含消息），切换不重建、顺序恒定、滑块顺滑弹性移动 -->
  <VxTabBar
    v-if="activeTabIndex >= 0"
    v-show="showTabBar"
    :items="tabItems"
    :active-index="activeTabIndex"
    :collapsed="tabCollapsed"
    @select="onSelectTab"
    @reselect="onReselectTab"
    @expand="onExpandTabBar"
  />

  <div v-if="isLegacy" class="vx-legacy-sheets">
    <VxShellSheets />
  </div>
  <AppConfirm placement="sheet" :state="confirmState" @settle="settle" />
</template>

<script setup>
import { computed, defineAsyncComponent, onBeforeUnmount, onMounted, provide, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useEventListener } from '@vueuse/core'
import '@/screen/veqnix/design/veqnix.css'
import '@/screen/veqnix/design/legacyBridge.css'
import '@/screen/veqnix/design/liquid.css'
import '@/screen/veqnix/design/appSurfaces.css'
import { useAuthStore } from '@/screen/app/store/auth'
import { useImStore } from '@/screen/app/store/im'
import { useRemarkStore } from '@/screen/app/store/remark'
import { useReleaseStore } from '@/screen/app/store/release'
import { mobileNotifications, useMobileNotifications } from '@/screen/features/im/mobileNotifications'
import { loadPublicSiteConfig } from '@/screen/shared/siteConfig'
import { mountImmersiveStatusBar, nativeRequest } from '@/screen/shared/native'
import AppConfirm from '@/screen/shared/ui/AppConfirm.vue'
import { useConfirm } from '@/screen/shared/ui/useConfirm'
import { usePageMotion } from '@/screen/veqnix/usePageMotion'
import { useLegacyLayout } from '@/screen/veqnix/legacyRoutes'
import { useVeqnixThemeStore } from '@/screen/veqnix/store/veqnixTheme'
import { useVeqnixPlayerStore } from '@/screen/veqnix/store/veqnixPlayer'
import VeqnixAppShell from '@/screen/veqnix/VeqnixAppShell.vue'
import VxShellSheets from '@/screen/veqnix/components/VxShellSheets.vue'
import { BACK_STACK_KEY, createBackStack } from '@/screen/veqnix/composables/useBackLayer'
import VxWashBg from '@/screen/veqnix/components/VxWashBg.vue'
import VxTabBar from '@/screen/veqnix/components/VxTabBar.vue'
import VxMiniPlayer from '@/screen/veqnix/components/VxMiniPlayer.vue'

// 仅当路由命中交还给旧实现的分流表时才按需加载旧门户布局及其样式/顶栏依赖
const loadLegacy = () => import('./SiteLayout.vue')
const LegacySiteLayout = defineAsyncComponent(loadLegacy)
onBeforeUnmount(mountImmersiveStatusBar())
onMounted(() => {
  if (!isLegacy.value) window.requestIdleCallback?.(() => loadLegacy().catch(() => {}))
})

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const im = useImStore()
const remarks = useRemarkStore()
const release = useReleaseStore()
const vxTheme = useVeqnixThemeStore()
const vxPlayer = useVeqnixPlayerStore()
const { confirmState, confirm, settle } = useConfirm()

const isLegacy = computed(() => useLegacyLayout(route))
const isVxTable = computed(() => /^\/game\/(mahjong|ddz|nms|gomoku)\/room\//.test(route.path))
const isGameTable = computed(() => route.meta.immersiveGame || /^Portal.*Room$/.test(String(route.name || '')))
const isAuthPage = computed(() => ['UserLogin', 'UserRegister', 'ForgotPassword', 'SocialCallback'].includes(String(route.name || '')))
const isSearchOpen = computed(() => route.query.view === 'search')

// 旧布局也使用同一服务面板、通知与协议阅读器。先消费浮层返回，再交给页面。
const menu = ref('')
const layers = createBackStack()
provide(BACK_STACK_KEY, layers)
provide('vx-menu', menu)
provide('vx-appearance', vxTheme)
provide('vx-legacy-menu', isLegacy)
provide('open-policy', key => { menu.value = key })
watch(() => route.fullPath, () => { menu.value = '' })
useEventListener(window, 'yunmenhu:back', event => {
  if (!event.defaultPrevented && isLegacy.value && layers.handleTop()) event.preventDefault()
}, { capture: true })

// 键盘显隐监听（来自原生 MainActivity）
const keyboard = ref(false)
useEventListener(window, 'yunmenhu:keyboard', (e) => {
  keyboard.value = Boolean(e.detail?.visible)
})

// 5 个底栏标签（顺序严格按 UED 原型：此刻、消息、论坛、游戏、我的，跨壳层完全一致）
const tabItems = computed(() => [
  { key: 'home', label: '此刻', path: '/', unread: 0 },
  { key: 'chat', label: '消息', path: '/chat', unread: im.unreadTotal || 0 },
  { key: 'forum', label: '论坛', path: '/forum', unread: 0 },
  { key: 'game', label: '游戏', path: '/game', unread: 0 },
  { key: 'me', label: '我的', path: '/me', unread: 0 }
])

const isChatConversationOpen = computed(() => (
  route.name === 'PortalChat'
  && Boolean(
    im.currentConversation
    || route.query.groupId
    || route.query.conversationId
    || route.query.userId
    || route.query.user
    || route.query.panel
  )
))

const activeTabIndex = computed(() => {
  const name = route.name
  const q = route.query
  if (name === 'Home') return 0
  if (name === 'PortalChat') return isChatConversationOpen.value ? -1 : 1
  if (name === 'PortalForum') return (q.compose || q.edit) ? -1 : 2
  if (name === 'PortalGame') return 3
  if (name === 'UserCenter') return q.tab ? -1 : 4
  return -1
})

const showTabBar = computed(() => activeTabIndex.value >= 0 && !menu.value && !mobileNotifications.showConflict && !keyboard.value && !isSearchOpen.value)
const suppressMiniPlayer = computed(() => (
  menu.value || mobileNotifications.showConflict
  || isAuthPage.value
  || isGameTable.value
  || route.name === 'PortalMusic'
  || isChatConversationOpen.value
  || keyboard.value
  || isSearchOpen.value
))

// 跨新旧壳层（如 此刻/论坛 <-> 消息）同步按页签方向滑动，与 VeqnixAppShell 内部转场无缝衔接
const shellTransitionName = usePageMotion(isLegacy, activeTabIndex)

// 进入登录/注册/找回页时强制暂停音乐播放
watch(isAuthPage, (authNow) => {
  if (authNow) vxPlayer.pause()
}, { immediate: true })

// 共享底栏收起态与滚动回顶信号（供 VeqnixAppShell 协作）
const tabCollapsed = ref(false)
const scrollTopSeq = ref(0)
let morphLockUntil = 0

function lockTabMorph(ms = 260) {
  morphLockUntil = performance.now() + ms
}

function isTabMorphLocked() {
  return performance.now() < morphLockUntil
}

provide('vx-tabbar-control', {
  collapsed: tabCollapsed,
  scrollTopSeq,
  lockMorph: lockTabMorph,
  isMorphLocked: isTabMorphLocked
})

function onSelectTab(_idx, item) {
  lockTabMorph(280)
  tabCollapsed.value = false
  router.push(item.path)
}

function onExpandTabBar() {
  lockTabMorph(260)
  tabCollapsed.value = false
}

function onReselectTab(idx) {
  lockTabMorph(300)
  tabCollapsed.value = false
  const reduce = window.matchMedia?.('(prefers-reduced-motion: reduce)')?.matches
  if (idx === 1) {
    document.querySelector('.chat-sidebar__content')?.scrollTo({ top: 0, behavior: reduce ? 'instant' : 'smooth' })
  } else {
    scrollTopSeq.value += 1
  }
}

watch(activeTabIndex, () => {
  tabCollapsed.value = false
  lockTabMorph(180)
})

let gameLeavePrompting = false
async function onGameBackConfirm(event) {
  if (gameLeavePrompting) return
  gameLeavePrompting = true
  try {
    const ok = await confirm({
      title: '离开当前牌桌',
      message: '对局仍在进行中，暂时离开后可从游戏大厅重连回到牌桌。确定离开吗？',
      confirmText: '离开牌桌',
      cancelText: '继续对局'
    })
    if (!ok) return
    const game = event?.detail?.game
    // 离开牌桌后把牌桌从当前返回链路中移除，避免回到大厅再侧滑时又回到已退出的牌桌。
    if (game) router.replace(`/game/${game}`)
    else if (window.history.length > 1) router.back()
    else router.push('/game')
  } finally {
    gameLeavePrompting = false
  }
}

// 通知注册、好友备注与版本札记重置在 App 根布局只挂载一次，切换新旧布局不重复注册
useMobileNotifications(auth, im)

watch(() => auth.userInfo?.userId, (uid) => {
  if (uid) remarks.load(uid).catch(() => {})
  else remarks.reset()
}, { immediate: true })

watch(() => auth.sessionIdentity, (token, prev) => {
  if (token !== prev) release.reset()
})

// 同步 Toast 底部偏移（有底栏避让底栏，无底栏贴近底边；牌桌避让手牌）
watch([showTabBar, isGameTable], ([dock, table]) => {
  if (typeof document === 'undefined') return
  const root = document.documentElement
  if (table) root.style.setProperty('--vx-toast-bottom', 'calc(76vh - 30px)')
  else if (dock) root.style.setProperty('--vx-toast-bottom', 'calc(98px + var(--vx-safe-bottom))')
  else root.style.setProperty('--vx-toast-bottom', 'calc(24px + var(--vx-safe-bottom))')
}, { immediate: true })

// 同步新旧布局边界的主题属性：
// - 旧布局路由：设 data-portal-theme="porcelain" + data-veqnix-legacy="1" + veqnix 色板变量（由外层发送完整主题）
// - 新壳层路由：清掉旧布局属性与 data-game-shell，由 VeqnixAppShell 唯一设 data-veqnix-app 并发送 theme
watch(isLegacy, legacy => {
  if (typeof document === 'undefined') return
  const root = document.documentElement
  if (legacy) {
    delete root.dataset.veqnixApp
    root.dataset.veqnixLegacy = '1'
    root.dataset.portalTheme = 'porcelain'
    root.dataset.appearance = vxTheme.mode
    vxTheme.applyToDocument({ markShell: false, notifyNative: true })
  } else {
    delete root.dataset.veqnixLegacy
    delete root.dataset.portalTheme
    delete root.dataset.gameShell
    vxTheme.applyToDocument({ markShell: true, notifyNative: true })
  }
}, { immediate: true, flush: 'sync' })

// 新壳的 ready 由实际页面挂载或可重试提示触发
onMounted(() => {
  window.addEventListener('veqnix:game-back-confirm', onGameBackConfirm)
  vxPlayer.initPublicConfig()
  loadPublicSiteConfig()
  if (isLegacy.value) nativeRequest('ready').catch(() => {})
})

onBeforeUnmount(() => {
  window.removeEventListener('veqnix:game-back-confirm', onGameBackConfirm)
  vxPlayer.pause()
  if (typeof document === 'undefined') return
  const root = document.documentElement
  root.style.removeProperty('--vx-toast-bottom')
  delete root.dataset.veqnixLegacy
  delete root.dataset.portalTheme
  delete root.dataset.appearance
  delete root.dataset.gameShell
  vxTheme.clearFromDocument()
})
</script>
