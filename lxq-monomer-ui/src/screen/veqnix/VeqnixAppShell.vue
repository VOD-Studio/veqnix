<template>
  <div class="vx-shell" :data-view="pageView.id" :class="{ 'is-dark': vxTheme.isDark, 'is-keyboard': keyboard, 'is-managed': appManaged }">
    <!-- 供旧原生启动兜底探测 #app[data-v-app] .site-layout 命中，零视觉副作用 -->
    <span class="site-layout vx-native-sentinel" hidden aria-hidden="true"></span>

    <!-- 流动晕染背景：托管模式下由 AppSiteLayout 统一常驻提供，独立挂载时自行渲染 -->
    <VxWashBg v-if="!appManaged" :disabled="isGameTable" />

    <!-- 主内容滚动视图：每个页面独立滚动画布，切换时新旧页同时灵动滑页，保留各自滚动位置 -->
    <div class="vx-stage">
      <Transition :name="transitionName" @enter="onPaneEnter">
        <main
          v-if="usesOwnScroller"
          :key="pageInstanceKey"
          class="vx-fullscreen-host vx-pane"
        >
          <component :is="activePageComponent" @vue:mounted="pageReady" />
        </main>
        <main
          v-else
          :key="pageInstanceKey"
          :ref="(el) => setActiveScroller(el, pageInstanceKey)"
          class="vx-scroller vx-pane"
          @scroll.passive="onScroll"
        >
          <component
            :is="activePageComponent" @vue:mounted="pageReady"
            :edge-fade="edgeFade"
          />
        </main>
      </Transition>
    </div>

    <AppModal :model-value="!!policy" :title="policy === 'privacy' ? '隐私政策' : '用户服务协议'"
              placement="sheet" @update:model-value="policy = ''">
      <iframe v-if="policy" :src="'/' + policy" title="协议正文" style="border:0;width:100%;height:70dvh"></iframe>
    </AppModal>

    <!-- 全局搜索覆盖层（浮于当前页面之上，不卸载原页面，关闭后保留滚动与表单状态） -->
    <div v-if="isSearchOpen" class="vx-search-overlay">
      <VxSearchPage @close="closeSearch" />
    </div>

    <!-- 跨页悬浮迷你播放条与全局悬浮底栏：托管模式下由 AppSiteLayout 跨壳层持久化承载 -->
    <VxMiniPlayer
      v-if="!appManaged"
      :suppressed="suppressMiniPlayer"
      :above-tab-bar="showTabBar"
      :tab-collapsed="tabCollapsed"
    />

    <VxTabBar
      v-if="!appManaged && activeTabIndex >= 0"
      v-show="showTabBar"
      :items="tabItems"
      :active-index="activeTabIndex"
      :collapsed="tabCollapsed"
      @select="onSelectTab"
      @reselect="scrollToTop"
      @expand="onExpandTabBar"
    />

    <!-- 离开未保存确认弹层（供 useLeaveGuard 统一调用） -->
    <VxSheet
      :open="leaveConfirm.state.open"
      :title="leaveConfirm.state.title"
      @close="leaveConfirm.resolve(false)"
    >
      <p class="vx-body" style="margin: 0 0 18px; color: var(--sub);">
        {{ leaveConfirm.state.desc }}
      </p>
      <div style="display: flex; flex-direction: column; gap: 10px;">
        <button type="button" class="vx-btn-danger" style="width: 100%;" @click="leaveConfirm.resolve(true)">
          {{ leaveConfirm.state.confirmLabel }}
        </button>
        <button type="button" class="vx-btn-soft lg" style="width: 100%;" @click="leaveConfirm.resolve(false)">
          {{ leaveConfirm.state.cancelLabel }}
        </button>
      </div>
    </VxSheet>

    <!-- 资料卡宿主（论坛/动态/游戏点击头像弹出完整资料卡，按需加载） -->
    <VxLegacy v-if="profileRequested">
      <ProfileCardHost />
    </VxLegacy>

    <!-- 站内通知抽屉（顶栏铃铛唤起，复用 notify store） -->
    <VxNotifySheet :open="notifyOpen" @close="notifyOpen = false" />

    <!-- 全部服务抽屉（游客与登录态共用，支持别名搜索与分类筛选） -->
    <VxAllServicesSheet :open="servicesOpen" @close="servicesOpen = false" />

    <!-- 通知冲突提醒（沿用原生通道状态，标题与验收文案一致） -->
    <VxSheet :open="alerts.showConflict" :title="alerts.channelBlocked ? '聊天消息提醒已关闭' : '系统通知已关闭'" @close="alerts.showConflict = false">
      <p class="vx-body" style="margin: 0 0 18px; color: var(--sub);">
        {{ alerts.channelBlocked ? '「聊天消息」分类已被关闭，新消息不会响铃或显示在锁屏上。' : '系统关闭了 veqnix 的通知权限，新消息将无法提醒你。' }}
      </p>
      <div style="display: flex; flex-direction: column; gap: 10px;">
        <button type="button" class="vx-btn-solid" style="width: 100%;" @click="openConflictSettings">去系统设置</button>
        <button type="button" class="vx-btn-soft lg" style="width: 100%;" @click="alerts.showConflict = false">稍后再说</button>
      </div>
    </VxSheet>
  </div>
</template>

<script setup>
import AppModal from '@/screen/shared/ui/AppModal.vue'
import { computed, defineAsyncComponent, h, inject, onBeforeUnmount, onMounted, provide, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useEventListener } from '@vueuse/core'
import './design/veqnix.css'
import { useVeqnixThemeStore } from './store/veqnixTheme'
import { useVeqnixPlayerStore } from './store/veqnixPlayer'
import { useAuthStore } from '@/screen/app/store/auth'
import { useImStore } from '@/screen/app/store/im'
import { useRemarkStore } from '@/screen/app/store/remark'
import { useReleaseStore } from '@/screen/app/store/release'
import { mobileNotifications as alerts, useMobileNotifications, messageSettings } from '@/screen/features/im/mobileNotifications'
import { usePortalProfileCard } from '@/screen/features/im/profileCard'
import { loadPublicSiteConfig } from '@/screen/shared/siteConfig'
import { nativeRequest } from '@/screen/shared/native'
import { isPortalNavigationPending } from '@/screen/shared/utils/portalRouteProgress'
import { isLegacyAppRouteName } from './legacyRoutes'
import {
  BACK_STACK_KEY,
  LEAVE_GUARD_KEY,
  createBackStack,
  createLeaveConfirmController,
  useBackLayer
} from './composables/useBackLayer'
import VxWashBg from './components/VxWashBg.vue'
import VxTabBar from './components/VxTabBar.vue'
import VxSheet from './components/VxSheet.vue'
import VxStateView from './components/VxStateView.vue'
import VxLegacy from './components/VxLegacy.vue'
import VxNotifySheet from './components/VxNotifySheet.vue'
import VxAllServicesSheet from './components/VxAllServicesSheet.vue'
import VxMiniPlayer from './components/VxMiniPlayer.vue'

const ProfileCardHost = defineAsyncComponent(() => import('@/screen/features/im/ProfileCardHost.vue'))

const props = defineProps({
  appManaged: { type: Boolean, default: false }
})

// 业务页面按需分块加载
const loadNowPage = () => import('./pages/VxNowPage.vue')
const policy = ref('')
provide('open-policy', key => { policy.value = key })
const loadInboxPage = () => import('./pages/VxInboxPage.vue')
const loadForumPage = () => import('./pages/VxForumPage.vue')
const loadGamesPage = () => import('./pages/VxGamesPage.vue')
const loadMePage = () => import('./pages/VxMePage.vue')

function asyncScreen(loader) {
  return defineAsyncComponent({
    loader, timeout: 16000,
    errorComponent: {
      setup() {
        onMounted(() => nativeRequest('ready').catch(() => {}))
        return () => h('section', { class: 'vx-page', role: 'alert', style: 'padding:25vh 24px;text-align:center' }, [
          h('h2', '页面暂时无法加载'), h('p', '请检查网络连接后重新尝试。'),
          h('button', { type: 'button', class: 'vx-btn-solid', onClick: () => window.location.reload() }, '重新加载')
        ])
      }
    }
  })
}
function pageReady() { nativeRequest('ready').catch(() => {}) }
const VxLoginPage = asyncScreen(() => import('./pages/VxLoginPage.vue'))
const VxSignupPage = asyncScreen(() => import('./pages/VxSignupPage.vue'))
const VxResetPage = asyncScreen(() => import('./pages/VxResetPage.vue'))
const VxNowPage = asyncScreen(loadNowPage)
const VxInboxPage = asyncScreen(loadInboxPage)
const VxForumPage = asyncScreen(loadForumPage)
const VxGamesPage = asyncScreen(loadGamesPage)
const VxMePage = asyncScreen(loadMePage)
const VxThemePage = asyncScreen(() => import('./pages/VxThemePage.vue'))
const VxSearchPage = asyncScreen(() => import('./pages/VxSearchPage.vue'))
const VxChatRoomPage = asyncScreen(() => import('./pages/VxChatRoomPage.vue'))
const VxNewChatPage = asyncScreen(() => import('./pages/VxNewChatPage.vue'))
const VxGroupInfoPage = asyncScreen(() => import('./pages/VxGroupInfoPage.vue'))
const VxChatLogPage = asyncScreen(() => import('./pages/VxChatLogPage.vue'))
const VxMomentsPage = asyncScreen(() => import('./pages/VxMomentsPage.vue'))
const VxPostDetailPage = asyncScreen(() => import('./pages/VxPostDetailPage.vue'))
const VxComposePage = asyncScreen(() => import('./pages/VxComposePage.vue'))
const VxMusicPage = asyncScreen(() => import('./pages/VxMusicPage.vue'))
const VxPlayerPage = asyncScreen(() => import('./pages/VxPlayerPage.vue'))
const VxHelperPage = asyncScreen(() => import('./pages/VxHelperPage.vue'))
const VxSubscribePage = asyncScreen(() => import('./pages/VxSubscribePage.vue'))
const VxJobsPage = asyncScreen(() => import('./pages/VxJobsPage.vue'))
const VxJobDetailPage = asyncScreen(() => import('./pages/VxJobDetailPage.vue'))
const VxApplyPage = asyncScreen(() => import('./pages/VxApplyPage.vue'))
const VxResumePage = asyncScreen(() => import('./pages/VxResumePage.vue'))
const PelicanPage = defineAsyncComponent(() => import('@/screen/pages/game/PelicanPage.vue'))
const VxGameLobbyPage = asyncScreen(() => import('./pages/VxGameLobbyPage.vue'))
const VxGameTablePage = asyncScreen(() => import('./pages/VxGameTablePage.vue'))
const VxGameRecordPage = asyncScreen(() => import('./pages/VxGameRecordPage.vue'))
const VxProfilePage = asyncScreen(() => import('./pages/VxProfilePage.vue'))
const VxNoticePage = asyncScreen(() => import('./pages/VxNoticePage.vue'))
const VxSettingsPage = asyncScreen(() => import('./pages/VxSettingsPage.vue'))
const VxGlobalBotPage = asyncScreen(() => import('./pages/VxGlobalBotPage.vue'))
const VxSecurityPage = asyncScreen(() => import('./pages/VxSecurityPage.vue'))
const VxLegalUpdatesPage = asyncScreen(() => import('./pages/VxLegalUpdatesPage.vue'))

const route = useRoute()
const router = useRouter()
const vxTheme = useVeqnixThemeStore()
const vxPlayer = useVeqnixPlayerStore()
const auth = useAuthStore()
const im = useImStore()
const remarks = useRemarkStore()
const release = useReleaseStore()
const profileCard = usePortalProfileCard()
const profileRequested = ref(profileCard.visible)
const notifyOpen = ref(false)
const servicesOpen = ref(false)

watch(() => profileCard.visible, (visible) => {
  if (visible) profileRequested.value = true
})
watch(() => route.path, () => {
  profileCard.visible = false
  profileCard.trigger = null
})

// 未映射路由的 404 状态页，不再静默回落成「此刻」
const VxNotFoundPage = {
  name: 'VxNotFoundPage',
  setup() {
    return () => h('div', { class: 'vx-page is-inner vx-not-found-page' }, [
      h(VxStateView, {
        icon: 'home',
        iconSize: 140,
        title: '找不到这个页面',
        desc: '链接可能已经变更，回首页看看吧',
        primaryLabel: '回到此刻',
        onPrimary: () => router.replace('/')
      })
    ])
  }
}

// 统一返回键浮层栈 & 离开确认控制器（须在 useBackLayer 之前 provide）
const backStack = createBackStack()
const leaveConfirm = createLeaveConfirmController()
provide(BACK_STACK_KEY, backStack)
provide(LEAVE_GUARD_KEY, leaveConfirm)

// 仅独立挂载时自行注册通知、好友备注与版本重置；由 AppSiteLayout 托管时避免重复注册
if (!props.appManaged) {
  useMobileNotifications(auth, im)
  watch(() => auth.userInfo?.userId, (uid) => {
    if (uid) remarks.load(uid).catch(() => {})
    else remarks.reset()
  }, { immediate: true })
  watch(() => auth.token, (token, prev) => {
    if (token !== prev) release.reset()
  })
}

// 键盘显隐监听（来自原生 MainActivity）
const keyboard = ref(false)
useEventListener(window, 'yunmenhu:keyboard', (e) => {
  keyboard.value = Boolean(e.detail?.visible)
})

// 搜索作为覆盖层，不替换底层页面实例
const isSearchOpen = computed(() => route.query.view === 'search')

function closeSearch() {
  if (!isSearchOpen.value) return
  if (window.history.length > 1 && window.history.state?.back && !String(window.history.state.back).includes('view=search')) {
    router.back()
    return
  }
  const nextQuery = { ...route.query }
  delete nextQuery.view
  router.replace({ path: route.path, query: nextQuery, hash: route.hash })
}

useBackLayer(isSearchOpen, closeSearch, backStack)

// 路由解析 → 具体原型页面（不含 view=search，避免打开搜索销毁当前页面）
const pageView = computed(() => {
  const name = route.name
  const q = route.query
  if (name === 'UserLogin' || name === 'SocialCallback') return { id: 'login', comp: VxLoginPage, tab: -1, backFallback: '/' }
  if (name === 'UserRegister') return { id: 'signup', comp: VxSignupPage, tab: -1, backFallback: '/login' }
  if (name === 'ForgotPassword') return { id: 'reset', comp: VxResetPage, tab: -1, backFallback: '/login' }

  if (name === 'Home') return { id: 'now', comp: VxNowPage, tab: 0 }

  if (name === 'PortalChat') {
    if (q.panel === 'new-chat') return { id: 'new-chat', comp: VxNewChatPage, tab: -1, backFallback: '/chat' }
    if (q.panel === 'info' && q.groupId) return { id: 'group-info', comp: VxGroupInfoPage, tab: -1, fadeStart: 200, backFallback: '/chat' }
    if (q.panel === 'log' && (q.groupId || q.conversationId)) return { id: 'chat-log', comp: VxChatLogPage, tab: -1, backFallback: '/chat' }
    if (q.groupId || q.conversationId || q.userId || q.user) {
      return { id: 'chat-room', comp: VxChatRoomPage, tab: -1, ownScroller: true, backFallback: '/chat' }
    }
    return { id: 'inbox', comp: VxInboxPage, tab: 1 }
  }

  if (name === 'PortalForum') {
    if (q.compose || q.edit) return { id: 'compose', comp: VxComposePage, tab: -1, backFallback: '/forum' }
    return { id: 'forum', comp: VxForumPage, tab: 2 }
  }
  if (name === 'PortalForumDetail') return { id: 'post', comp: VxPostDetailPage, tab: -1, fadeStart: 330, backFallback: '/forum' }

  if (name === 'PortalPelican') return { id: 'pelican', comp: PelicanPage, tab: -1, ownScroller: true, gameTable: true, backFallback: '/game' }
  if (name === 'PortalGame') return { id: 'games', comp: VxGamesPage, tab: 3 }
  if (/^Portal.*Hall$/.test(String(name || ''))) return { id: 'lobby', comp: VxGameLobbyPage, tab: -1, backFallback: '/game' }
  if (/^Portal.*History$/.test(String(name || ''))) return { id: 'record', comp: VxGameRecordPage, tab: -1, backFallback: '/game' }
  if (/^Portal.*Room$/.test(String(name || ''))) {
    const isWerewolf = name === 'PortalWerewolfRoom'
    return { id: 'game-room', comp: VxGameTablePage, tab: -1, ownScroller: true, gameTable: true, fixedDark: isWerewolf, backFallback: '/game' }
  }

  if (name === 'UserCenter') {
    const tab = String(q.tab || '')
    if (tab === 'theme') return { id: 'theme', comp: VxThemePage, tab: -1, backFallback: '/me' }
    if (tab === 'profile') return { id: 'profile', comp: VxProfilePage, tab: -1, backFallback: '/me' }
    if ((tab === 'notice' || tab === 'notifications') && alerts.supported) return { id: 'notice', comp: VxNoticePage, tab: -1, backFallback: '/me' }
    if (tab === 'settings') return { id: 'settings', comp: VxSettingsPage, tab: -1, backFallback: '/me' }
    if (tab === 'global-bot') return { id: 'global-bot', comp: VxGlobalBotPage, tab: -1, backFallback: '/me?tab=settings' }
    if (tab === 'security') return { id: 'security', comp: VxSecurityPage, tab: -1, backFallback: '/me' }
    if (['updates', 'privacy', 'terms'].includes(tab)) return { id: `legal-${tab}`, comp: VxLegalUpdatesPage, tab: -1, backFallback: '/me' }
    return { id: 'me', comp: VxMePage, tab: 4 }
  }

  if (name === 'PortalUserMoments') {
    const isSelf = String(route.params.userId) === String(auth.userInfo?.userId || '')
    return { id: isSelf ? 'feed' : 'friend', comp: VxMomentsPage, tab: -1, fadeStart: isSelf ? 170 : 150, backFallback: '/me' }
  }
  if (name === 'PortalMusic') {
    if (q.player) return { id: 'player', comp: VxPlayerPage, tab: -1, ownScroller: true, fixedDark: true, backFallback: '/music' }
    return { id: 'music', comp: VxMusicPage, tab: -1, backFallback: '/' }
  }
  if (name === 'AiAssistant') return { id: 'helper', comp: VxHelperPage, tab: -1, ownScroller: true, backFallback: '/' }
  if (name === 'Subscribe') return { id: 'subscribe', comp: VxSubscribePage, tab: -1, backFallback: '/' }
  if (name === 'PositionList') return { id: 'jobs', comp: VxJobsPage, tab: -1, backFallback: '/' }
  if (name === 'JobDetail') return { id: 'job', comp: VxJobDetailPage, tab: -1, backFallback: '/jobs' }
  if (name === 'ProgressQuery' || name === 'ScreeningFlow' || name === 'ApplySuccess') {
    return { id: 'apply', comp: VxApplyPage, tab: -1, backFallback: '/' }
  }
  if (name === 'MyResumes') return { id: 'resume', comp: VxResumePage, tab: -1, backFallback: '/me' }

  return { id: 'not-found', comp: VxNotFoundPage, tab: -1, backFallback: '/' }
})

const activePageComponent = computed(() => pageView.value.comp)
const pageInstanceKey = computed(() => {
  const extra = pageView.value.id === 'global-bot' ? String(route.query.section || 'home') : ''
  return `${pageView.value.id}:${route.params.id || route.params.userId || route.params.roomId || route.params.flowId || extra}`
})
const usesOwnScroller = computed(() => Boolean(pageView.value.ownScroller))
const isGameTable = computed(() => Boolean(pageView.value.gameTable))
const isAuthPage = computed(() => ['login', 'signup', 'reset'].includes(pageView.value.id))
const activeTabIndex = computed(() => pageView.value.tab)
const showTabBar = computed(() => activeTabIndex.value >= 0 && !keyboard.value && !isSearchOpen.value)
const suppressMiniPlayer = computed(() => (
  isAuthPage.value
  || isGameTable.value
  || pageView.value.id === 'music'
  || pageView.value.id === 'player'
  || keyboard.value
  || isSearchOpen.value
))

// 进入登录/注册/找回页时强制暂停音乐播放（J8）
watch(isAuthPage, (authNow) => {
  if (authNow) vxPlayer.pause()
}, { immediate: true })

// 壳层灵动滑页转场方向（只用 transform/opacity，不触发 document.startViewTransition，同步求值确保 Transition 首帧命中）
const transitionName = ref('')
let prevTab = activeTabIndex.value

watch([pageInstanceKey, activeTabIndex], ([nextKey, nextTab], [oldKey]) => {
  if (!oldKey || nextKey === oldKey) {
    transitionName.value = ''
    prevTab = nextTab
    return
  }
  const reduced = window.matchMedia?.('(prefers-reduced-motion: reduce)')?.matches
  if (reduced) {
    transitionName.value = ''
  } else if (prevTab >= 0 && nextTab >= 0) {
    transitionName.value = nextTab > prevTab ? 'vx-route-forward' : 'vx-route-back'
  } else if (prevTab >= 0 && nextTab < 0) {
    transitionName.value = 'vx-route-push'
  } else if (prevTab < 0 && nextTab >= 0) {
    transitionName.value = 'vx-route-pop'
  } else {
    transitionName.value = 'vx-route-push'
  }
  prevTab = nextTab
}, { flush: 'sync' })

// 同步 Toast 底部偏移（有底栏避让底栏，无底栏贴近底边；牌桌避让手牌）
watch([showTabBar, isGameTable], ([dock, table]) => {
  if (typeof document === 'undefined') return
  const root = document.documentElement
  if (table) root.style.setProperty('--vx-toast-bottom', 'calc(76vh - 30px)')
  else if (dock) root.style.setProperty('--vx-toast-bottom', 'calc(98px + var(--vx-safe-bottom))')
  else root.style.setProperty('--vx-toast-bottom', 'calc(24px + var(--vx-safe-bottom))')
}, { immediate: true })

// 狼人杀牌桌固定深色
watch(() => Boolean(pageView.value.fixedDark), (dark) => {
  vxTheme.setForceDark(dark)
}, { immediate: true })

// 5 个底栏标签（顺序严格按原型：此刻、消息、论坛、游戏、我的）
const tabItems = computed(() => [
  { key: 'home', label: '此刻', path: '/', unread: 0 },
  { key: 'chat', label: '消息', path: '/chat', unread: im.unreadTotal || 0 },
  { key: 'forum', label: '论坛', path: '/forum', unread: 0 },
  { key: 'game', label: '游戏', path: '/game', unread: 0 },
  { key: 'me', label: '我的', path: '/me', unread: 0 }
])

// 滚动状态：使用 rAF 合并，不将 scrollTop 透传到页面组件，滚动过渐隐区后零响应式写入
const tabBarControl = inject('vx-tabbar-control', null)
const scrollerRef = ref(null)
const edgeFade = ref(0)
const tabCollapsed = tabBarControl?.collapsed || ref(false)
const tabOffsets = [0, 0, 0, 0, 0]
let currentScrollY = 0
let turningPoint = 0
let lockedUntil = 0
let scrollRaf = 0

function computeFade(y) {
  const raw = pageView.value.fadeStart != null
    ? (y - pageView.value.fadeStart) / 60
    : activeTabIndex.value >= 0
      ? y / 40
      : y / 30
  return Math.round(Math.max(0, Math.min(1, raw)) * 100) / 100
}

function lockScrollMorph(ms = 240) {
  lockedUntil = performance.now() + ms
  tabBarControl?.lockMorph?.(ms)
}

function flushScroll() {
  scrollRaf = 0
  const el = scrollerRef.value
  if (!el) return
  const y = Math.max(0, el.scrollTop)
  currentScrollY = y

  const nextFade = computeFade(y)
  if (nextFade !== edgeFade.value) {
    edgeFade.value = nextFade
  }

  if (activeTabIndex.value >= 0) tabOffsets[activeTabIndex.value] = y
  if (performance.now() < lockedUntil || tabBarControl?.isMorphLocked?.()) {
    turningPoint = y
    return
  }
  if (y < 24) {
    turningPoint = y
    if (tabCollapsed.value) tabCollapsed.value = false
    return
  }
  const delta = y - turningPoint
  if (Math.abs(delta) < 8) return
  turningPoint = y
  const nextCollapsed = delta > 0
  if (tabCollapsed.value !== nextCollapsed) {
    tabCollapsed.value = nextCollapsed
  }
}

if (tabBarControl?.scrollTopSeq) {
  watch(tabBarControl.scrollTopSeq, () => scrollToTop())
}

function setActiveScroller(el, key) {
  if (el && key === pageInstanceKey.value) {
    scrollerRef.value = el
  } else if (!el && scrollerRef.value && !scrollerRef.value.isConnected) {
    scrollerRef.value = null
  }
}

function onPaneEnter(el) {
  if (!el || !el.classList?.contains('vx-scroller')) return
  const nextY = activeTabIndex.value >= 0 ? (tabOffsets[activeTabIndex.value] || 0) : 0
  el.scrollTop = nextY
}

function onScroll(event) {
  if (event?.currentTarget && scrollerRef.value && event.currentTarget !== scrollerRef.value) return
  if (scrollRaf) return
  scrollRaf = window.requestAnimationFrame(flushScroll)
}

function onSelectTab(idx, item) {
  lockScrollMorph(260)
  tabCollapsed.value = false
  router.push(item.path)
}

function onExpandTabBar() {
  lockScrollMorph(260)
  tabCollapsed.value = false
}

function scrollToTop() {
  lockScrollMorph(300)
  tabCollapsed.value = false
  const reduce = window.matchMedia?.('(prefers-reduced-motion: reduce)')?.matches
  scrollerRef.value?.scrollTo({ top: 0, behavior: reduce ? 'instant' : 'smooth' })
}

watch(pageInstanceKey, () => {
  const nextY = activeTabIndex.value >= 0 ? (tabOffsets[activeTabIndex.value] || 0) : 0
  currentScrollY = nextY
  turningPoint = nextY
  tabCollapsed.value = false
  edgeFade.value = computeFade(nextY)
  lockScrollMorph(160)
  requestAnimationFrame(() => {
    if (scrollerRef.value) scrollerRef.value.scrollTop = nextY
  })
})

// 向上提供安全返回与滚动控制工具（先经 leaveConfirm 确认，避免取消离开时污染历史栈；无守卫时同步更新节流时间戳防连按穿透）
let lastBackNavAt = 0
let backConfirmPending = false

async function goBack(fallback) {
  if (backConfirmPending) return
  const targetFallback = typeof fallback === 'string' && fallback ? fallback : (pageView.value.backFallback || '/')
  if (leaveConfirm.needsConfirm()) {
    backConfirmPending = true
    try {
      const ok = await leaveConfirm.confirmBeforeBack()
      if (!ok) return
    } finally {
      backConfirmPending = false
    }
  }
  lastBackNavAt = performance.now()
  if (window.history.length > 1 && window.history.state?.back) {
    router.back()
  } else {
    router.replace(targetFallback)
  }
}
provide('vx-go-back', goBack)
provide('vx-scroll-to-top', scrollToTop)
provide('vx-scroller-ref', scrollerRef)
provide('vx-open-search', () => {
  if (isSearchOpen.value) return
  router.push({ path: route.path, query: { ...route.query, view: 'search' } })
})
provide('vx-close-search', closeSearch)
provide('vx-open-notify', () => {
  if (!auth.isLoggedIn) { router.push('/login'); return }
  notifyOpen.value = true
})
provide('vx-open-services', () => {
  servicesOpen.value = true
})

// 统一返回键分发（同步决策以配合 native.js 的 backResult，严格按浮层栈 → 旧 dialog → 冲突提示 → 导航回退）
useEventListener(window, 'yunmenhu:back', (event) => {
  if (event.defaultPrevented) return

  // 1. 最上层浮层（所有 VxSheet、搜索覆盖层、灯箱、面板、步骤回退等，严格 LIFO 只关顶层）
  if (backStack.handleTop()) {
    event.preventDefault()
    return
  }

  // 2. 嵌入在 VxLegacy 中的旧 <dialog open>（如 ImageLightbox / AppModal）
  const openDialog = document.querySelector('.vx-shell dialog[open], dialog[open].image-lightbox, dialog[open].app-modal__dialog')
  if (openDialog) {
    event.preventDefault()
    openDialog.dispatchEvent(new Event('cancel', { cancelable: true }))
    return
  }

  // 3. 通知冲突提示（如未通过 backStack 时兜底）
  if (alerts.showConflict) {
    alerts.showConflict = false
    event.preventDefault()
    return
  }

  // 4. 连按返回节流，避免第一次 router.back() 尚未提交时连退两级
  const now = performance.now()
  if (isPortalNavigationPending() || now - lastBackNavAt < 120) {
    event.preventDefault()
    return
  }

  // 5. 登录页（含 SocialCallback）：无上一页时用 replace('/')，避免原生 fallbackBack 整页重载
  if (pageView.value.id === 'login') {
    event.preventDefault()
    goBack('/')
    return
  }

  // 6. 其他二级页返回上一页（无历史时落回对应父页如 /me）
  if (activeTabIndex.value < 0) {
    event.preventDefault()
    goBack(pageView.value.backFallback || '/')
    return
  }

  // 7. 根标签也按真实访问顺序返回。比如「论坛 → 游戏 → 返回」回到论坛，
  // 冷启动时没有上一页才回到「此刻」。
  if (activeTabIndex.value > 0) {
    event.preventDefault()
    goBack('/')
  }
})

function openConflictSettings() {
  messageSettings()
}

// 首屏空闲后预取其余根标签分包（仅代码分包，不提前发接口请求）
let idlePrefetchHandle = 0
function scheduleTabPrefetch() {
  const runPrefetch = () => {
    idlePrefetchHandle = 0
    if (document.hidden) return
    const loaders = [loadForumPage, loadGamesPage, loadMePage]
    if (isLegacyAppRouteName('PortalChat')) {
      loaders.push(
        () => import('@/screen/app/layouts/SiteLayout.vue'),
        () => import('@/screen/features/im/ChatWorkspace.vue')
      )
    } else {
      loaders.push(loadInboxPage)
    }
    for (const fn of loaders) {
      fn().catch(() => {})
    }
  }
  if (typeof window.requestIdleCallback === 'function') {
    idlePrefetchHandle = window.requestIdleCallback(runPrefetch, { timeout: 2000 })
  } else {
    idlePrefetchHandle = window.setTimeout(runPrefetch, 600)
  }
}

onMounted(() => {
  vxTheme.applyToDocument()
  if (!props.appManaged) {
    vxPlayer.initPublicConfig()
    loadPublicSiteConfig()

  }
  scheduleTabPrefetch()
})

onBeforeUnmount(() => {
  if (scrollRaf) window.cancelAnimationFrame(scrollRaf)
  if (idlePrefetchHandle) {
    if (typeof window.cancelIdleCallback === 'function') window.cancelIdleCallback(idlePrefetchHandle)
    else window.clearTimeout(idlePrefetchHandle)
  }
  vxTheme.setForceDark(false)
  if (!props.appManaged) {
    vxPlayer.pause()
    document.documentElement.style.removeProperty('--vx-toast-bottom')
  }
  vxTheme.clearFromDocument({ keepMode: props.appManaged })
})
</script>

<style scoped>
.vx-fullscreen-host {
  position: relative;
  width: 100%;
  height: 100%;
}
</style>
