<template>
  <LegacySiteLayout v-if="isLegacy" :app-managed="true" />
  <VeqnixAppShell v-else :app-managed="true" />
  <AppConfirm placement="sheet" :state="confirmState" @settle="settle" />
</template>

<script setup>
import { computed, defineAsyncComponent, onBeforeUnmount, onMounted, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import '@/screen/veqnix/design/legacyBridge.css'
import { useAuthStore } from '@/screen/app/store/auth'
import { useImStore } from '@/screen/app/store/im'
import { useRemarkStore } from '@/screen/app/store/remark'
import { useReleaseStore } from '@/screen/app/store/release'
import { useMobileNotifications } from '@/screen/features/im/mobileNotifications'
import { loadPublicSiteConfig } from '@/screen/shared/siteConfig'
import { nativeRequest } from '@/screen/shared/native'
import AppConfirm from '@/screen/shared/ui/AppConfirm.vue'
import { useConfirm } from '@/screen/shared/ui/useConfirm'
import { useLegacyLayout } from '@/screen/veqnix/legacyRoutes'
import { useVeqnixThemeStore } from '@/screen/veqnix/store/veqnixTheme'
import VeqnixAppShell from '@/screen/veqnix/VeqnixAppShell.vue'

// 仅当路由命中交还给旧实现的分流表时才按需加载旧门户布局及其样式/顶栏依赖
const LegacySiteLayout = defineAsyncComponent(() => import('./SiteLayout.vue'))

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const im = useImStore()
const remarks = useRemarkStore()
const release = useReleaseStore()
const vxTheme = useVeqnixThemeStore()
const { confirmState, confirm, settle } = useConfirm()

const isLegacy = computed(() => useLegacyLayout(route))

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
    if (game) router.push(`/game/${game}`)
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

watch(() => auth.token, (token, prev) => {
  if (token !== prev) release.reset()
})

// 同步新旧布局边界的主题属性：
// - 旧布局路由：设 data-portal-theme="porcelain" + data-veqnix-legacy="1" + veqnix 色板变量（由 mountPortalShell 唯一发 theme）
// - 新壳层路由：清掉旧布局属性与 data-game-shell，由 VeqnixAppShell 唯一设 data-veqnix-app 并发送 theme
watch([isLegacy, () => vxTheme.isDark, () => vxTheme.seed, () => vxTheme.mode], ([legacy]) => {
  if (typeof document === 'undefined') return
  const root = document.documentElement
  if (legacy) {
    delete root.dataset.veqnixApp
    root.dataset.veqnixLegacy = '1'
    root.dataset.portalTheme = 'porcelain'
    root.dataset.appearance = vxTheme.mode
    vxTheme.applyToDocument({ markShell: false, notifyNative: false })
  } else {
    delete root.dataset.veqnixLegacy
    delete root.dataset.portalTheme
    delete root.dataset.appearance
    delete root.dataset.gameShell
    vxTheme.applyToDocument({ markShell: true, notifyNative: true })
  }
}, { immediate: true, flush: 'sync' })

// 冷启动挂载后即发 ready，不等页面级异步分包加载完成
onMounted(() => {
  window.addEventListener('veqnix:game-back-confirm', onGameBackConfirm)
  loadPublicSiteConfig()
  nativeRequest('ready').catch(() => {})
})

onBeforeUnmount(() => {
  window.removeEventListener('veqnix:game-back-confirm', onGameBackConfirm)
  if (typeof document === 'undefined') return
  const root = document.documentElement
  delete root.dataset.veqnixLegacy
  delete root.dataset.portalTheme
  delete root.dataset.appearance
  delete root.dataset.gameShell
  vxTheme.clearFromDocument()
})
</script>
