<template>
  <LegacySiteLayout v-if="isLegacy" :app-managed="true" />
  <VeqnixAppShell v-else :app-managed="true" />
</template>

<script setup>
import { computed, defineAsyncComponent, onMounted, watch } from 'vue'
import { useRoute } from 'vue-router'
import { useAuthStore } from '@/screen/app/store/auth'
import { useImStore } from '@/screen/app/store/im'
import { useRemarkStore } from '@/screen/app/store/remark'
import { useReleaseStore } from '@/screen/app/store/release'
import { useMobileNotifications } from '@/screen/features/im/mobileNotifications'
import { loadPublicSiteConfig } from '@/screen/shared/siteConfig'
import { nativeRequest } from '@/screen/shared/native'
import { useLegacyLayout } from '@/screen/veqnix/legacyRoutes'
import VeqnixAppShell from '@/screen/veqnix/VeqnixAppShell.vue'

// 仅当路由命中交还给旧实现的分流表时才按需加载旧门户布局及其样式/顶栏依赖
const LegacySiteLayout = defineAsyncComponent(() => import('./SiteLayout.vue'))

const route = useRoute()
const auth = useAuthStore()
const im = useImStore()
const remarks = useRemarkStore()
const release = useReleaseStore()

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

// 冷启动挂载后即发 ready，不等页面级异步分包加载完成
onMounted(() => {
  loadPublicSiteConfig()
  nativeRequest('ready').catch(() => {})
})
</script>
