<template>
  <div class="vx-page vx-settings-page">
    <VxTopBar mode="detail" title="系统设置" :edge-fade="edgeFade" />

    <!-- 本地存储占用卡（AppSettings 1:1 复刻） -->
    <div class="vx-card-hero vx-storage-card">
      <div class="vx-st-top">
        <div>
          <div class="vx-st-val">
            <strong>{{ totalMb }}</strong>
            <span>MB</span>
          </div>
          <span class="vx-caption">存在这台手机上</span>
        </div>
        <button type="button" class="vx-btn-soft sm vx-tap" :disabled="cleaning" @click="clearLocalCache">
          {{ cleaning ? '清理中…' : '清理' }}
        </button>
      </div>

      <div class="vx-st-bar" aria-hidden="true">
        <span class="vx-stb is-media" :style="{ flex: Math.max(1, mediaMb) }"></span>
        <span class="vx-stb is-audio" :style="{ flex: Math.max(1, audioMb) }"></span>
        <span class="vx-stb is-files" :style="{ flex: Math.max(1, filesMb) }"></span>
      </div>

      <div class="vx-st-legend">
        <span class="vx-caption"><i class="vx-dot is-media"></i> 照片和视频 {{ mediaMb }}</span>
        <span class="vx-caption"><i class="vx-dot is-audio"></i> 歌 {{ audioMb }}</span>
        <span class="vx-caption"><i class="vx-dot is-files"></i> 文件 {{ filesMb }}</span>
      </div>
    </div>

    <!-- 分组 1：外观 / 通知 / 安全 -->
    <div class="vx-card vx-set-group">
      <button type="button" class="vx-set-row vx-tap" @click="router.push({ path: '/me', query: { tab: 'theme' } })">
        <VxGlassIcon name="moon" :size="38" />
        <span class="vx-row-title vx-sr-main">外观设置</span>
        <span class="vx-sr-right">
          <span class="vx-caption">{{ currentThemeName }}</span>
          <VxIcon name="chevron-right" :size="18" />
        </span>
      </button>

      <button type="button" class="vx-set-row vx-tap" @click="router.push({ path: '/me', query: { tab: 'notice' } })">
        <VxGlassIcon name="bell" :size="38" />
        <span class="vx-row-title vx-sr-main">消息通知</span>
        <span class="vx-sr-right">
          <span class="vx-caption">{{ alerts.wanted ? '开着' : '已关闭' }}</span>
          <VxIcon name="chevron-right" :size="18" />
        </span>
      </button>

      <button type="button" class="vx-set-row vx-tap" @click="router.push({ path: '/me', query: { tab: 'security' } })">
        <VxGlassIcon name="lock" :size="38" />
        <span class="vx-row-title vx-sr-main">账户安全</span>
        <span class="vx-sr-right">
          <VxIcon name="chevron-right" :size="18" />
        </span>
      </button>
    </div>

    <!-- 分组 2：语音与跨站聊天开关 -->
    <div class="vx-card vx-set-group">
      <div class="vx-set-row">
        <VxGlassIcon name="voice" :size="38" />
        <div class="vx-sr-copy">
          <strong class="vx-row-title">语音听筒播放</strong>
          <span class="vx-caption">切到听筒，人多时更安静</span>
        </div>
        <VxSwitch :model-value="voice.earpiece" @update:model-value="toggleEarpiece" />
      </div>

      <div class="vx-set-row">
        <VxGlassIcon name="chat" :size="38" />
        <div class="vx-sr-copy">
          <strong class="vx-row-title">跨站聊天</strong>
          <span class="vx-caption">别的站点的人也能找到你</span>
        </div>
        <VxSwitch :model-value="federationOpen" :disabled="fedBusy" @update:model-value="toggleFederation" />
      </div>
    </div>

    <!-- 分组 3：版本札记 / 检查更新 / 隐私与协议 -->
    <div class="vx-card vx-set-group">
      <button type="button" class="vx-set-row vx-tap" @click="router.push({ path: '/me', query: { tab: 'updates' } })">
        <VxGlassIcon name="update" :size="38" />
        <span class="vx-row-title vx-sr-main">版本札记</span>
        <span class="vx-sr-right">
          <span class="vx-caption">{{ versionLabel }}</span>
          <VxIcon name="chevron-right" :size="18" />
        </span>
      </button>

      <button type="button" class="vx-set-row vx-tap" @click="runCheckUpdate">
        <VxGlassIcon name="gear" :size="38" />
        <span class="vx-row-title vx-sr-main">检查更新</span>
        <span class="vx-sr-right">
          <span class="vx-caption">{{ checkingUpdate ? '检查中…' : '当前最新' }}</span>
          <VxIcon name="chevron-right" :size="18" />
        </span>
      </button>

      <button type="button" class="vx-set-row vx-tap" @click="router.push({ path: '/me', query: { tab: 'privacy' } })">
        <VxGlassIcon name="shield" :size="38" />
        <span class="vx-row-title vx-sr-main">隐私政策</span>
        <span class="vx-sr-right">
          <VxIcon name="chevron-right" :size="18" />
        </span>
      </button>

      <button type="button" class="vx-set-row vx-tap" @click="router.push({ path: '/me', query: { tab: 'terms' } })">
        <VxGlassIcon name="terms" :size="38" />
        <span class="vx-row-title vx-sr-main">用户服务协议</span>
        <span class="vx-sr-right">
          <VxIcon name="chevron-right" :size="18" />
        </span>
      </button>
    </div>

    <!-- 退出登录 -->
    <button
      v-if="auth.isLoggedIn"
      type="button"
      class="vx-logout-btn vx-tap"
      :disabled="loggingOut"
      @click="doLogout"
    >
      {{ loggingOut ? '正在退出…' : '退出登录' }}
    </button>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/screen/app/store/auth'
import { useReleaseStore } from '@/screen/app/store/release'
import { useVoicePlaybackStore } from '@/screen/app/store/voicePlayback'
import { fetchImFederationMe, updateImFederationPreferences } from '@/screen/entities/im/api'
import { logout } from '@/screen/entities/auth/api'
import { mobileNotifications as alerts } from '@/screen/features/im/mobileNotifications'
import { appVersion, checkUpdate } from '@/screen/shared/native'
import { useVeqnixThemeStore } from '../store/veqnixTheme'
import { VEQNIX_PRESETS } from '../design/theme'
import feedback from '@/utils/feedback'
import VxTopBar from '../components/VxTopBar.vue'
import VxGlassIcon from '../components/VxGlassIcon.vue'
import VxIcon from '../components/VxIcon.vue'
import VxSwitch from '../components/VxSwitch.vue'

defineProps({ edgeFade: { type: Number, default: 0 } })

const router = useRouter()
const auth = useAuthStore()
const release = useReleaseStore()
const voice = useVoicePlaybackStore()
const vxTheme = useVeqnixThemeStore()

const totalMb = ref(12)
const mediaMb = ref(8)
const audioMb = ref(3)
const filesMb = ref(1)
const cleaning = ref(false)
const federationOpen = ref(true)
const fedBusy = ref(false)
const checkingUpdate = ref(false)
const loggingOut = ref(false)

const currentThemeName = computed(() => {
  const found = VEQNIX_PRESETS.find((p) => p.seed.toLowerCase() === String(vxTheme.seed || '').toLowerCase())
  return found ? found.name : '自定义色'
})

const versionLabel = computed(() => {
  const v = appVersion || release.currentVersion || release.latestVersion || ''
  return v ? (v.startsWith('v') ? v : `v${v}`) : 'veqnix'
})

async function estimateStorage() {
  try {
    if (navigator.storage?.estimate) {
      const est = await navigator.storage.estimate()
      const mb = Math.max(1, Math.round((est.usage || 0) / (1024 * 1024)))
      totalMb.value = mb
      mediaMb.value = Math.round(mb * 0.65)
      audioMb.value = Math.round(mb * 0.25)
      filesMb.value = Math.max(0, mb - mediaMb.value - audioMb.value)
    }
  } catch { /* fallback defaults */ }
}

async function clearLocalCache() {
  if (cleaning.value) return
  cleaning.value = true
  try {
    if ('caches' in window) {
      const keys = await caches.keys()
      await Promise.all(keys.map((k) => caches.delete(k)))
    }
    try { localStorage.removeItem('veqnix:recent-searches') } catch { /* ignore */ }
    totalMb.value = 1
    mediaMb.value = 1
    audioMb.value = 0
    filesMb.value = 0
    feedback.success('临时缓存已清理')
  } finally {
    cleaning.value = false
  }
}

async function toggleEarpiece(next) {
  await voice.setEarpiece(next)
}

async function toggleFederation(next) {
  fedBusy.value = true
  const prev = federationOpen.value
  federationOpen.value = next
  try {
    await updateImFederationPreferences({ discoverable: next, acceptDirectMessages: next })
  } catch (err) {
    federationOpen.value = prev
    feedback.error(err?.message || '跨站设置更新失败')
  } finally {
    fedBusy.value = false
  }
}

async function runCheckUpdate() {
  if (checkingUpdate.value) return
  checkingUpdate.value = true
  try {
    const res = await checkUpdate()
    if (!res?.hasUpdate) feedback.info('当前已经是最新版本')
  } catch {
    feedback.info('当前已经是最新版本')
  } finally {
    checkingUpdate.value = false
  }
}

async function doLogout() {
  if (loggingOut.value) return
  loggingOut.value = true
  try {
    await logout().catch(() => {})
    auth.logout?.()
    router.replace('/login')
  } finally {
    loggingOut.value = false
  }
}

onMounted(() => {
  estimateStorage()
  release.load().catch(() => {})
  if (auth.isLoggedIn) {
    fetchImFederationMe().then((info) => {
      if (info && typeof info.discoverable === 'boolean') federationOpen.value = info.discoverable
    }).catch(() => {})
  }
})
</script>

<style scoped>
.vx-storage-card {
  padding: 20px;
  margin-bottom: 18px;
}

.vx-st-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.vx-st-val {
  display: flex;
  align-items: baseline;
  gap: 4px;
  font-variant-numeric: tabular-nums;
}

.vx-st-val strong {
  font-size: 42px;
  line-height: 46px;
  font-weight: 800;
  letter-spacing: -0.03em;
  color: var(--ink);
}

.vx-st-val span {
  font-size: 16px;
  font-weight: 700;
  color: var(--ink);
}

.vx-st-bar {
  display: flex;
  gap: 4px;
  height: 16px;
  margin: 18px 0 12px;
}

.vx-stb {
  border-radius: 8px;
}

.vx-stb.is-media { background: var(--brand); }
.vx-stb.is-audio { background: color-mix(in srgb, var(--brand) 60%, var(--card)); }
.vx-stb.is-files { background: var(--warm); }

.vx-st-legend {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  flex-wrap: wrap;
}

.vx-dot {
  display: inline-block;
  width: 8px;
  height: 8px;
  border-radius: 50%;
  margin-right: 4px;
}

.vx-dot.is-media { background: var(--brand); }
.vx-dot.is-audio { background: color-mix(in srgb, var(--brand) 60%, var(--card)); }
.vx-dot.is-files { background: var(--warm); }

.vx-set-group {
  padding: 6px 16px;
  margin-bottom: 16px;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.vx-set-row {
  width: 100%;
  min-height: 58px;
  padding: 6px 0;
  display: flex;
  align-items: center;
  gap: 14px;
  text-align: left;
}

.vx-sr-main {
  flex: 1;
}

.vx-sr-copy {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.vx-sr-right {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  color: var(--sub);
}

.vx-logout-btn {
  width: 100%;
  height: 52px;
  border-radius: 26px;
  background: var(--card);
  color: var(--err);
  font-size: 16px;
  font-weight: 600;
  box-shadow: var(--vx-shadow-card);
  margin-top: 6px;
}
</style>
