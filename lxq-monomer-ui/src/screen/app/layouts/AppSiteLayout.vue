<template>
  <LegacySiteLayout v-if="isLegacy" :app-managed="true" />
  <VeqnixAppShell v-else :app-managed="true" />
</template>

<script setup>
import { computed, defineAsyncComponent, onBeforeUnmount, onMounted, watch } from 'vue'
import { useRoute } from 'vue-router'
import '@/screen/veqnix/design/legacyBridge.css'
import { useAuthStore } from '@/screen/app/store/auth'
import { useImStore } from '@/screen/app/store/im'
import { useRemarkStore } from '@/screen/app/store/remark'
import { useReleaseStore } from '@/screen/app/store/release'
import { useMobileNotifications } from '@/screen/features/im/mobileNotifications'
import { loadPublicSiteConfig } from '@/screen/shared/siteConfig'
import { nativeRequest } from '@/screen/shared/native'
import { useLegacyLayout } from '@/screen/veqnix/legacyRoutes'
import { useVeqnixThemeStore } from '@/screen/veqnix/store/veqnixTheme'
import VeqnixAppShell from '@/screen/veqnix/VeqnixAppShell.vue'

// 仅当路由命中交还给旧实现的分流表时才按需加载旧门户布局及其样式/顶栏依赖
const LegacySiteLayout = defineAsyncComponent(() => import('./SiteLayout.vue'))

const route = useRoute()
const auth = useAuthStore()
const im = useImStore()
const remarks = useRemarkStore()
const release = useReleaseStore()
const vxTheme = useVeqnixThemeStore()

const isLegacy = computed(() => useLegacyLayout(route))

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
  loadPublicSiteConfig()
  nativeRequest('ready').catch(() => {})
})

onBeforeUnmount(() => {
  if (typeof document === 'undefined') return
  const root = document.documentElement
  delete root.dataset.veqnixLegacy
  delete root.dataset.portalTheme
  delete root.dataset.appearance
  delete root.dataset.gameShell
  vxTheme.clearFromDocument()
})
</script>
