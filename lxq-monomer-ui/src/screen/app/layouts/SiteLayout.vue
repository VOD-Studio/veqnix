<template>
  <div class="screen-scope site-layout" :class="{ 'site-layout--dock': showDock, 'site-layout--own-bar': ownBar, 'site-layout--cloud': cloudNav, 'is-keyboard': keyboard }" data-quiet-motion>
    <a href="#portal-main" class="site-layout__skip" @click.prevent="skipToContent">跳到主要内容</a>
    <SiteHeader v-if="!activeRoute.meta.immersiveGame && !(theme.isCloud && authPage)" :auth-page="authPage" :workspace-page="!showDock" :own-bar="ownBar" :hide-dock="appManaged" />
    <main id="portal-main" ref="main" class="site-layout__main" tabindex="-1"
          :data-app-tab-direction="activeRoute.meta.appTabDirection" :data-app-tab-fallback="activeRoute.meta.appTabFallback">
      <router-view :route="activeRoute" />
    </main>
    <SiteFooter v-if="!hideFooter" />
    <SiteMusicPlayer v-if="!appManaged && (musicConfig || sharedPlaybackRequested || musicShortcut)" :config="musicConfig"
                     :shortcut="musicShortcut" :suppressed="authPage || (workspacePage && !musicShortcut) || keyboard" @expanded="playerExpanded = $event" />
    <ProfileCardHost v-if="profileRequested" />
    <NotificationConflict v-if="!appManaged && alerts.showConflict" />
  </div>
</template>

<script setup>
import { computed, defineAsyncComponent, onBeforeMount, onBeforeUnmount, onMounted, ref, shallowRef, watch } from 'vue'
import '../styles/ark-tokens.css'
import '../styles/android.css'
import '../styles/game-shell.css'
import '../styles/android-pages.css'
import { useMediaQuery } from '@vueuse/core'
import { phoneTabs } from '@/screen/shared/data/mobileNav'
import { inApp, mountPortalShell } from '@/screen/shared/native'
import { usePortalViewport } from '@/screen/shared/composables/usePortalViewport'
import { useImStore } from '@/screen/app/store/im'
import { mobileNotifications as alerts, useMobileNotifications } from '@/screen/features/im/mobileNotifications'
import NotificationConflict from '@/screen/features/im/NotificationConflict.vue'
import { useRoute } from 'vue-router'
import { useLegacyLayout } from '@/screen/veqnix/legacyRoutes'
import { useAuthStore } from '@/screen/app/store/auth'
import { useRemarkStore } from '@/screen/app/store/remark'
import { fetchMusicConfig } from '@/screen/entities/music/api'
import { usePortalProfileCard } from '@/screen/features/im/profileCard'
import { pauseSharedPlayback, sharedPlaybackRequested } from '@/screen/features/music-player/musicSource'
import { loadPublicSiteConfig } from '@/screen/shared/siteConfig'
import SiteHeader from '@/screen/widgets/SiteHeader.vue'
import { useThemeStore } from '@/screen/app/store/theme'
import SiteFooter from '@/screen/widgets/SiteFooter.vue'

const props = defineProps({
  appManaged: { type: Boolean, default: false }
})

const SiteMusicPlayer = defineAsyncComponent(() => import('@/screen/features/music-player/SiteMusicPlayer.vue'))
const ProfileCardHost = defineAsyncComponent(() => import('@/screen/features/im/ProfileCardHost.vue'))

const route = useRoute()
// 托管模式下跨壳层滑出期间冻结旧布局内的路由对象，避免离开时 <router-view> 误加载新壳层对应的旧页面分包或提前卸载聊天出口
const frozenLegacyRoute = shallowRef({ ...route })
watch(() => route.fullPath, () => {
  if (!props.appManaged || useLegacyLayout(route)) {
    frozenLegacyRoute.value = { ...route }
  }
}, { flush: 'sync' })
const activeRoute = computed(() => (props.appManaged ? frozenLegacyRoute.value : route))
const auth = useAuthStore()
const theme = useThemeStore()
const im = useImStore()
if (!props.appManaged) useMobileNotifications(auth, im)
const { keyboard } = usePortalViewport()
const playerExpanded = ref(false)
const remarks = useRemarkStore()
const main = ref(null)
const musicConfig = shallowRef(null)
const profile = usePortalProfileCard()
const profileRequested = ref(profile.visible)
let disposed = false
let cleanupShell

watch(() => profile.visible, (visible) => {
  if (visible) profileRequested.value = true
})
// 只切换游戏区域的色域，保留用户的门户主题和明暗偏好。
const appPhone = useMediaQuery('(max-width: 767px)')
watch([() => activeRoute.value.path, appPhone], ([path, phone]) => {
  if (props.appManaged && !useLegacyLayout(route)) return
  const [, domain, game] = path.split('/')
  const root = document.documentElement
  if (domain === 'game' && (game || !inApp || !phone)) root.dataset.gameShell = game || 'hub'
  else delete root.dataset.gameShell
}, { immediate: true })

watch(() => route.path, () => {
  profile.visible = false
  profile.trigger = null
})

if (!props.appManaged) {
  watch(() => auth.userInfo?.userId, (userId) => {
    if (userId) remarks.load(userId).catch(() => {})
    else remarks.reset()
  }, { immediate: true })
}

const authPage = computed(() => [
  'UserLogin', 'UserRegister', 'ForgotPassword', 'SocialCallback'
].includes(activeRoute.value.name))
const cloudNav = computed(() => !inApp && theme.isCloud && !authPage.value && !activeRoute.value.meta.immersiveGame)
const musicShortcut = computed(() => ['PortalForum', 'PortalForumDetail', 'PortalChat'].includes(activeRoute.value.name))
const workspacePage = computed(() => activeRoute.value.meta.immersiveGame || [
  'PortalChat', 'AiAssistant', 'PortalGameRoom', 'PortalDdzRoom', 'PortalNmsRoom', 'PortalMahjongRoom', 'PortalWerewolfRoom'
].includes(activeRoute.value.name))
const ownBar = computed(() => ['PortalChat', 'AiAssistant', 'PortalForumDetail'].includes(activeRoute.value.name) ||
  (inApp && (['PortalUserMoments', 'JobDetail'].includes(activeRoute.value.name) || /^Portal.*Hall$/.test(String(activeRoute.value.name || '')))))
const hideFooter = computed(() => inApp || authPage.value || workspacePage.value)

const primaryPage = computed(() => phoneTabs.some(tab => tab.path === activeRoute.value.path) &&
  !(activeRoute.value.name === 'UserCenter' && activeRoute.value.query.tab))
const showDock = computed(() => (!inApp || primaryPage.value) && !authPage.value && !keyboard.value && !playerExpanded.value &&
  (!workspacePage.value || (activeRoute.value.name === 'PortalChat' && !im.currentConversation &&
    !activeRoute.value.query.conversationId && !activeRoute.value.query.groupId && !activeRoute.value.query.userId)))

function skipToContent() {
  main.value?.focus({ preventScroll: true })
  main.value?.scrollIntoView({ block: 'start', behavior: 'instant' })
}

// 子页面首次量尺寸前就使用门户配色，避免先套用旧版主题再过渡到门户样式。
onBeforeMount(() => {
  document.documentElement.classList.add('portal-shell')
})
onMounted(async () => {
  cleanupShell = mountPortalShell({ skipReady: props.appManaged, preserveMeta: props.appManaged })
  if (!props.appManaged) {
    loadPublicSiteConfig()
    try {
      const config = await fetchMusicConfig()
      if (!disposed && config?.enabled) musicConfig.value = config
    } catch (error) {
      console.error('[Music] 播放器配置加载失败', error)
    }
  }
})
onBeforeUnmount(() => {
  disposed = true
  cleanupShell?.()
  // 播放核心是单例，仅在独立旧布局离开门户时停止；App 托管态由 AppSiteLayout 统一管理音乐生命周期。
  if (!props.appManaged && (musicConfig.value || sharedPlaybackRequested.value)) pauseSharedPlayback()
  profile.visible = false
  profile.trigger = null
  document.documentElement.classList.remove('portal-shell')
})
</script>

<style scoped>
.site-layout {
  --portal-dock-space: 0px;
  padding-top: var(--app-safe-top, 0px);
  display: flex;
  flex-direction: column;
  min-height: 100vh;
  min-height: 100dvh;
  font-family: var(--portal-sans, var(--screen-font-sans));
}

.site-layout__main {
  flex: 1;
  min-width: 0;
  scroll-margin-top: var(--screen-nav-height);
}

.site-layout--dock .site-layout__main {
  min-block-size: calc(100vh - var(--screen-nav-height));
  min-block-size: calc(100dvh - var(--screen-nav-height));
}

.site-layout__main:focus {
  outline: 0;
}

.site-layout__skip {
  position: fixed;
  z-index: 150;
  left: 12px;
  top: 8px;
  padding: 9px 12px;
  color: var(--screen-text-primary);
  background: var(--screen-bg-card);
  border: 1px solid var(--screen-border-color);
  border-radius: 6px;
  transform: translateY(-160%);
}

.site-layout__skip:focus {
  transform: none;
}

:global(html.portal-shell) {
  scrollbar-gutter: stable;
}

@media (max-width: 767px) {
  html.portal-shell .site-layout.screen-scope {
    --screen-nav-height: 52px;
    padding-inline: env(safe-area-inset-left, 0px) env(safe-area-inset-right, 0px);
    padding-top: var(--vx-safe-top, env(safe-area-inset-top, 0px));
    overflow-wrap: anywhere;
  }
  html.portal-shell .site-layout.screen-scope.site-layout--own-bar { --screen-nav-height: 0px; }
  :global(html.portal-shell .site-layout:has(.profile-page.is-detail) .site-header__bar) { display: none; }
  /* 聊天工作区由 Teleport 挂载，本身也是一个独立的主题作用域。 */
  .site-layout--own-bar :deep(.screen-scope.im-workspace[data-mode="full"]) { --screen-nav-height: inherit; }
  .site-layout--dock {
    --portal-dock-space: 58px;
    padding-bottom: calc(var(--portal-dock-space) + env(safe-area-inset-bottom, 0px));
  }
  .site-layout--dock .site-layout__main {
    min-block-size: calc(100dvh - var(--screen-nav-height) - var(--portal-dock-space) - env(safe-area-inset-bottom, 0px) - var(--vx-safe-top, env(safe-area-inset-top, 0px)));
  }
  :global(html.portal-shell :is(.site-layout, .screen-scope[open]) :is(input, textarea, select, [contenteditable=true])) {
    font-size: 16px !important;
    scroll-margin-block: 72px;
  }
  :global(html.portal-shell:has(.image-lightbox[open],.app-modal__dialog[open][data-fullscreen]) .site-header__dock) {
    display: none;
  }
  .site-layout.is-keyboard :deep(.assistant-page__welcome),
  .site-layout.is-keyboard :deep(.assistant-page__suggestions) { display: none; }
}
</style>
