<template>
  <div class="vx-shell" :class="{ 'is-dark': vxTheme.isDark, 'is-keyboard': keyboard }">
    <!-- 流动晕染背景：五款牌桌页关闭 -->
    <VxWashBg :disabled="isGameTable" />

    <!-- 主内容滚动视图（聊天室/游戏牌桌/播放器自带全屏容器，其他页走统一滚动画布） -->
    <div
      v-if="usesOwnScroller"
      class="vx-fullscreen-host"
    >
      <component :is="activePageComponent" :key="pageInstanceKey" />
    </div>
    <div
      v-else
      ref="scrollerRef"
      class="vx-scroller"
      @scroll.passive="onScroll"
    >
      <component
        :is="activePageComponent"
        :key="pageInstanceKey"
        :scroll-top="scrollTop"
        :edge-fade="edgeFade"
        :online="online"
        @scroll-to-top="scrollToTop"
      />
    </div>

    <!-- 全局悬浮小岛标签栏（仅 5 个根标签页且无键盘遮挡时显示） -->
    <VxTabBar
      v-if="showTabBar"
      :items="tabItems"
      :active-index="activeTabIndex"
      :collapsed="tabCollapsed"
      @select="onSelectTab"
      @reselect="scrollToTop"
      @expand="onExpandTabBar"
    />

    <!-- 通知冲突提醒（沿用原生通道状态） -->
    <VxSheet :open="alerts.showConflict" title="消息通知被系统拦截" @close="alerts.showConflict = false">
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
import { computed, defineAsyncComponent, onBeforeUnmount, onMounted, provide, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useEventListener, useOnline } from '@vueuse/core'
import './design/veqnix.css'
import { useVeqnixThemeStore } from './store/veqnixTheme'
import { useVeqnixPlayerStore } from './store/veqnixPlayer'
import { useAuthStore } from '@/screen/app/store/auth'
import { useImStore } from '@/screen/app/store/im'
import { useRemarkStore } from '@/screen/app/store/remark'
import { mobileNotifications as alerts, useMobileNotifications, messageSettings, notificationSettings } from '@/screen/features/im/mobileNotifications'
import { loadPublicSiteConfig } from '@/screen/shared/siteConfig'
import { nativeRequest } from '@/screen/shared/native'
import VxWashBg from './components/VxWashBg.vue'
import VxTabBar from './components/VxTabBar.vue'
import VxSheet from './components/VxSheet.vue'

// 全部 47 个原型页面（按需分块加载）
const VxLoginPage = defineAsyncComponent(() => import('./pages/VxLoginPage.vue'))
const VxSignupPage = defineAsyncComponent(() => import('./pages/VxSignupPage.vue'))
const VxResetPage = defineAsyncComponent(() => import('./pages/VxResetPage.vue'))
const VxNowPage = defineAsyncComponent(() => import('./pages/VxNowPage.vue'))
const VxInboxPage = defineAsyncComponent(() => import('./pages/VxInboxPage.vue'))
const VxForumPage = defineAsyncComponent(() => import('./pages/VxForumPage.vue'))
const VxGamesPage = defineAsyncComponent(() => import('./pages/VxGamesPage.vue'))
const VxMePage = defineAsyncComponent(() => import('./pages/VxMePage.vue'))
const VxThemePage = defineAsyncComponent(() => import('./pages/VxThemePage.vue'))
const VxSearchPage = defineAsyncComponent(() => import('./pages/VxSearchPage.vue'))
const VxChatRoomPage = defineAsyncComponent(() => import('./pages/VxChatRoomPage.vue'))
const VxNewChatPage = defineAsyncComponent(() => import('./pages/VxNewChatPage.vue'))
const VxGroupInfoPage = defineAsyncComponent(() => import('./pages/VxGroupInfoPage.vue'))
const VxChatLogPage = defineAsyncComponent(() => import('./pages/VxChatLogPage.vue'))
const VxMomentsPage = defineAsyncComponent(() => import('./pages/VxMomentsPage.vue'))
const VxPostDetailPage = defineAsyncComponent(() => import('./pages/VxPostDetailPage.vue'))
const VxComposePage = defineAsyncComponent(() => import('./pages/VxComposePage.vue'))
const VxMusicPage = defineAsyncComponent(() => import('./pages/VxMusicPage.vue'))
const VxPlayerPage = defineAsyncComponent(() => import('./pages/VxPlayerPage.vue'))
const VxHelperPage = defineAsyncComponent(() => import('./pages/VxHelperPage.vue'))
const VxSubscribePage = defineAsyncComponent(() => import('./pages/VxSubscribePage.vue'))
const VxJobsPage = defineAsyncComponent(() => import('./pages/VxJobsPage.vue'))
const VxJobDetailPage = defineAsyncComponent(() => import('./pages/VxJobDetailPage.vue'))
const VxApplyPage = defineAsyncComponent(() => import('./pages/VxApplyPage.vue'))
const VxResumePage = defineAsyncComponent(() => import('./pages/VxResumePage.vue'))
const VxGameLobbyPage = defineAsyncComponent(() => import('./pages/VxGameLobbyPage.vue'))
const VxGameTablePage = defineAsyncComponent(() => import('./pages/VxGameTablePage.vue'))
const VxGameRecordPage = defineAsyncComponent(() => import('./pages/VxGameRecordPage.vue'))
const VxProfilePage = defineAsyncComponent(() => import('./pages/VxProfilePage.vue'))
const VxNoticePage = defineAsyncComponent(() => import('./pages/VxNoticePage.vue'))
const VxSettingsPage = defineAsyncComponent(() => import('./pages/VxSettingsPage.vue'))
const VxSecurityPage = defineAsyncComponent(() => import('./pages/VxSecurityPage.vue'))
const VxLegalUpdatesPage = defineAsyncComponent(() => import('./pages/VxLegalUpdatesPage.vue'))

const route = useRoute()
const router = useRouter()
const vxTheme = useVeqnixThemeStore()
const vxPlayer = useVeqnixPlayerStore()
const auth = useAuthStore()
const im = useImStore()
const remarks = useRemarkStore()
const online = useOnline()

useMobileNotifications(auth, im)

// 键盘显隐监听（来自原生 MainActivity）
const keyboard = ref(false)
useEventListener(window, 'yunmenhu:keyboard', (e) => {
  keyboard.value = Boolean(e.detail?.visible)
})

// 同步好友备注
watch(() => auth.userInfo?.userId, (uid) => {
  if (uid) remarks.load(uid).catch(() => {})
  else remarks.reset()
}, { immediate: true })

// 路由解析 → 具体原型页面
const pageView = computed(() => {
  const name = route.name
  const q = route.query
  if (q.view === 'search') return { id: 'search', comp: VxSearchPage, tab: -1 }
  if (name === 'UserLogin' || name === 'SocialCallback') return { id: 'login', comp: VxLoginPage, tab: -1 }
  if (name === 'UserRegister') return { id: 'signup', comp: VxSignupPage, tab: -1 }
  if (name === 'ForgotPassword') return { id: 'reset', comp: VxResetPage, tab: -1 }

  if (name === 'Home') return { id: 'now', comp: VxNowPage, tab: 0 }

  if (name === 'PortalChat') {
    if (q.panel === 'new-chat') return { id: 'new-chat', comp: VxNewChatPage, tab: -1 }
    if (q.panel === 'info' && q.groupId) return { id: 'group-info', comp: VxGroupInfoPage, tab: -1, fadeStart: 200 }
    if (q.panel === 'log' && (q.groupId || q.conversationId)) return { id: 'chat-log', comp: VxChatLogPage, tab: -1 }
    if (q.groupId || q.conversationId || q.userId || q.user) {
      return { id: 'chat-room', comp: VxChatRoomPage, tab: -1, ownScroller: true }
    }
    return { id: 'inbox', comp: VxInboxPage, tab: 1 }
  }

  if (name === 'PortalForum') {
    if (q.compose || q.edit) return { id: 'compose', comp: VxComposePage, tab: -1 }
    return { id: 'forum', comp: VxForumPage, tab: 2 }
  }
  if (name === 'PortalForumDetail') return { id: 'post', comp: VxPostDetailPage, tab: -1, fadeStart: 330 }

  if (name === 'PortalGame') return { id: 'games', comp: VxGamesPage, tab: 3 }
  if (/^Portal.*Hall$/.test(String(name || ''))) return { id: 'lobby', comp: VxGameLobbyPage, tab: -1 }
  if (/^Portal.*History$/.test(String(name || ''))) return { id: 'record', comp: VxGameRecordPage, tab: -1 }
  if (/^Portal.*Room$/.test(String(name || ''))) {
    const isWerewolf = name === 'PortalWerewolfRoom'
    return { id: 'game-room', comp: VxGameTablePage, tab: -1, ownScroller: true, gameTable: true, fixedDark: isWerewolf }
  }

  if (name === 'UserCenter') {
    const tab = String(q.tab || '')
    if (tab === 'theme') return { id: 'theme', comp: VxThemePage, tab: -1 }
    if (tab === 'profile') return { id: 'profile', comp: VxProfilePage, tab: -1 }
    if (tab === 'notice' || tab === 'notifications') return { id: 'notice', comp: VxNoticePage, tab: -1 }
    if (tab === 'settings') return { id: 'settings', comp: VxSettingsPage, tab: -1 }
    if (tab === 'security') return { id: 'security', comp: VxSecurityPage, tab: -1 }
    if (['updates', 'privacy', 'terms'].includes(tab)) return { id: `legal-${tab}`, comp: VxLegalUpdatesPage, tab: -1 }
    return { id: 'me', comp: VxMePage, tab: 4 }
  }

  if (name === 'PortalUserMoments') {
    const isSelf = String(route.params.userId) === String(auth.userInfo?.userId || '')
    return { id: isSelf ? 'feed' : 'friend', comp: VxMomentsPage, tab: -1, fadeStart: isSelf ? 170 : 150 }
  }
  if (name === 'PortalMusic') {
    if (q.player) return { id: 'player', comp: VxPlayerPage, tab: -1, ownScroller: true }
    return { id: 'music', comp: VxMusicPage, tab: -1 }
  }
  if (name === 'AiAssistant') return { id: 'helper', comp: VxHelperPage, tab: -1, ownScroller: true }
  if (name === 'Subscribe') return { id: 'subscribe', comp: VxSubscribePage, tab: -1 }
  if (name === 'PositionList') return { id: 'jobs', comp: VxJobsPage, tab: -1 }
  if (name === 'JobDetail') return { id: 'job', comp: VxJobDetailPage, tab: -1 }
  if (name === 'ProgressQuery' || name === 'ScreeningFlow' || name === 'ApplySuccess') {
    return { id: 'apply', comp: VxApplyPage, tab: -1 }
  }
  if (name === 'MyResumes') return { id: 'resume', comp: VxResumePage, tab: -1 }

  return { id: 'now', comp: VxNowPage, tab: 0 }
})

const activePageComponent = computed(() => pageView.value.comp)
const pageInstanceKey = computed(() => `${pageView.value.id}:${route.params.id || route.params.userId || route.params.roomId || route.params.flowId || ''}`)
const usesOwnScroller = computed(() => Boolean(pageView.value.ownScroller))
const isGameTable = computed(() => Boolean(pageView.value.gameTable))
const activeTabIndex = computed(() => pageView.value.tab)
const showTabBar = computed(() => activeTabIndex.value >= 0 && !keyboard.value)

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

// 滚动状态：标签栏收起/展开规则（SPEC §6.1）+ 顶部渐隐（SPEC §4）
const scrollerRef = ref(null)
const scrollTop = ref(0)
const tabCollapsed = ref(false)
const tabOffsets = [0, 0, 0, 0, 0]
let turningPoint = 0
let lockedUntil = 0

function lockScrollMorph() {
  lockedUntil = performance.now() + 400
}

function onScroll() {
  const el = scrollerRef.value
  if (!el) return
  const y = Math.max(0, el.scrollTop)
  scrollTop.value = y
  if (activeTabIndex.value >= 0) tabOffsets[activeTabIndex.value] = y
  if (performance.now() < lockedUntil) {
    turningPoint = y
    return
  }
  if (y < 24) {
    turningPoint = y
    tabCollapsed.value = false
    return
  }
  const delta = y - turningPoint
  if (Math.abs(delta) < 8) return
  turningPoint = y
  tabCollapsed.value = delta > 0
}

const edgeFade = computed(() => {
  const y = scrollTop.value
  if (pageView.value.fadeStart != null) {
    return Math.max(0, Math.min(1, (y - pageView.value.fadeStart) / 60))
  }
  if (activeTabIndex.value >= 0) {
    return Math.max(0, Math.min(1, y / 40))
  }
  return Math.max(0, Math.min(1, y / 30))
})

function onSelectTab(idx, item) {
  lockScrollMorph()
  tabCollapsed.value = false
  router.push(item.path)
}

function onExpandTabBar() {
  lockScrollMorph()
  tabCollapsed.value = false
}

function scrollToTop() {
  lockScrollMorph()
  tabCollapsed.value = false
  const reduce = window.matchMedia?.('(prefers-reduced-motion: reduce)')?.matches
  scrollerRef.value?.scrollTo({ top: 0, behavior: reduce ? 'instant' : 'smooth' })
}

watch(pageInstanceKey, () => {
  lockScrollMorph()
  tabCollapsed.value = false
  const nextY = activeTabIndex.value >= 0 ? (tabOffsets[activeTabIndex.value] || 0) : 0
  scrollTop.value = nextY
  turningPoint = nextY
  requestAnimationFrame(() => {
    if (scrollerRef.value) scrollerRef.value.scrollTop = nextY
  })
})

// 向上提供安全返回工具（所有二级页统一复用）
function goBack(fallback = '/') {
  if (window.history.length > 1 && window.history.state?.back) {
    router.back()
  } else {
    router.replace(fallback)
  }
}
provide('vx-go-back', goBack)
provide('vx-open-search', () => {
  router.push({ path: route.path, query: { ...route.query, view: 'search' } })
})

// 原生返回键（MainActivity 发送 yunmenhu:back）
useEventListener(window, 'yunmenhu:back', (event) => {
  if (event.defaultPrevented) return
  if (alerts.showConflict) {
    alerts.showConflict = false
    event.preventDefault()
    return
  }
  // 二级页直接返回上一页
  if (activeTabIndex.value < 0 && route.name !== 'UserLogin') {
    event.preventDefault()
    goBack('/')
    return
  }
  // 非首页根标签返回此刻
  if (activeTabIndex.value > 0) {
    event.preventDefault()
    router.push('/')
  }
})

function openConflictSettings() {
  if (alerts.channelBlocked) messageSettings()
  else notificationSettings()
}

onMounted(() => {
  vxTheme.applyToDocument()
  loadPublicSiteConfig()
  nativeRequest('ready').catch(() => {})
})

onBeforeUnmount(() => {
  vxTheme.setForceDark(false)
  vxPlayer.pause()
  delete document.documentElement.dataset.veqnixApp
})
</script>

<style scoped>
.vx-fullscreen-host {
  position: relative;
  z-index: 1;
  width: 100%;
  height: 100%;
}
</style>
