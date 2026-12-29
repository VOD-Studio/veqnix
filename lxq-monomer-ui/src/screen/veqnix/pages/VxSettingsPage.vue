<template>
  <div class="vx-page vx-settings-page">
    <VxTopBar mode="detail" title="系统设置" back-label="返回我的" :edge-fade="edgeFade" />

    <!-- AI 设置入口（仅 AI 管理员与超级管理员可见，普通成员自动隐藏） -->
    <section v-if="auth.isLoggedIn && auth.canManageGlobalBot" class="vx-ai-admin-wrap" aria-label="AI 设置">
      <div class="vx-ai-sec-head">
        <span>AI 设置</span>
        <span class="vx-ai-role-pill">{{ auth.isSuperAdmin ? '超级管理员' : 'AI 管理员' }}</span>
      </div>
      <div class="vx-card vx-set-group vx-ai-card">
        <button
          type="button"
          class="vx-set-row vx-tap"
          @click="router.push({ path: '/me', query: { tab: 'global-bot' } })"
        >
          <span class="vx-ai-bot-icon" aria-hidden="true">
            <svg width="38" height="38" viewBox="0 0 64 64" fill="none">
              <rect x="14" y="18" width="40" height="36" rx="14" fill="var(--solid, #1E6FE8)" />
              <rect x="8" y="10" width="38" height="34" rx="13" fill="var(--f1, #D7ECFF)" fill-opacity="0.92" />
              <rect x="8.8" y="10.8" width="36.4" height="32.4" rx="12.2" stroke="#FFFFFF" stroke-opacity="0.82" stroke-width="1.6" />
              <circle cx="21" cy="27" r="3" fill="var(--solid, #1E6FE8)" />
              <circle cx="33" cy="27" r="3" fill="var(--solid, #1E6FE8)" />
            </svg>
          </span>
          <div class="vx-sr-copy">
            <div class="vx-ai-title-row">
              <strong class="vx-row-title">全局机器人</strong>
              <span class="vx-ai-dot" :class="botEntryEnabled ? 'is-on' : 'is-off'" />
            </div>
            <span class="vx-caption">{{ botEntryDesc }}</span>
          </div>
          <VxIcon name="chevron-right" :size="18" />
        </button>
        <div class="vx-ai-perm-note">仅 AI 管理员与超级管理员可见 · 可管理全部群策略与启停</div>
      </div>
    </section>

    <h2 class="vx-settings-title">偏好与安全</h2>
    <!-- 分组 1：外观 / 通知（仅支持时显示）/ 安全 -->
    <div class="vx-card vx-set-group">
      <button type="button" class="vx-set-row vx-tap" @click="router.push({ path: '/me', query: { tab: 'theme' } })">
        <VxGlassIcon name="moon" :size="38" />
        <span class="vx-row-title vx-sr-main">外观设置</span>
        <span class="vx-sr-right">
          <span class="vx-caption">{{ currentThemeName }}</span>
          <VxIcon name="chevron-right" :size="18" />
        </span>
      </button>

      <button
        v-if="alerts.supported"
        type="button"
        class="vx-set-row vx-tap"
        @click="router.push({ path: '/me', query: { tab: 'notice' } })"
      >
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

    <!-- 分组 2：语音听筒与麦克风应用权限 -->
    <div class="vx-card vx-set-group">
      <div class="vx-set-row">
        <VxGlassIcon name="voice" :size="38" />
        <div class="vx-sr-copy">
          <strong class="vx-row-title">语音听筒播放</strong>
          <span class="vx-caption">切到听筒，人多时更安静</span>
        </div>
        <VxSwitch label="语音听筒播放" :model-value="voice.earpiece" @update:model-value="toggleEarpiece" />
      </div>

      <div class="vx-mic-wrap">
        <VxLegacy>
          <MicrophoneSettings />
        </VxLegacy>
      </div>
    </div>

    <!-- 分组 3：跨站通信与多项隐私开关（复用 FederationProfile） -->
    <div v-if="auth.isLoggedIn" class="vx-fed-wrap">
      <VxLegacy>
        <FederationProfile settings />
      </VxLegacy>
    </div>

    <h2 class="vx-settings-title">关于 veqnix</h2>
    <!-- 分组 4：版本札记 / 检查更新 / 隐私与协议 -->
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
        <VxGlassIcon name="update" :size="38" />
        <span class="vx-row-title vx-sr-main">检查更新</span>
        <span class="vx-sr-right">
          <span v-if="appVersion" class="vx-caption">v{{ appVersion }}</span>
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

    <!-- 本地存储占用卡（仅展示真实估算总量，不做虚假分类比例） -->
    <div class="vx-card-hero vx-storage-card">
      <div class="vx-st-top">
        <div>
          <div class="vx-st-val">
            <template v-if="totalMb !== null">
              <strong>{{ totalMb }}</strong>
              <span>MB</span>
            </template>
            <strong v-else class="vx-st-na">暂不支持估算</strong>
          </div>
          <span class="vx-caption">浏览器与本地缓存占用</span>
        </div>
        <button type="button" class="vx-btn-soft sm vx-tap" :disabled="cleaning" @click="clearLocalCache">
          {{ cleaning ? '清理中…' : '清理缓存' }}
        </button>
      </div>
      <progress v-if="cleaning" :value="cleanProgress" max="100" aria-label="缓存清理进度" style="width:100%;accent-color:var(--on)" />
    </div>

    <!-- 退出登录（带二次确认） -->
    <button
      v-if="auth.isLoggedIn"
      type="button"
      class="vx-logout-btn vx-tap"
      :disabled="loggingOut"
      @click="requestLogout"
    >
      {{ loggingOut ? '正在退出…' : '退出登录' }}
    </button>

    <AppConfirm placement="sheet" :state="confirmState" @settle="settle" />
  </div>
</template>

<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/screen/app/store/auth'
import { useReleaseStore } from '@/screen/app/store/release'
import { useVoicePlaybackStore } from '@/screen/app/store/voicePlayback'
import { logout } from '@/screen/entities/auth/api'
import { mobileNotifications as alerts } from '@/screen/features/im/mobileNotifications'
import FederationProfile from '@/screen/features/im/FederationProfile.vue'
import MicrophoneSettings from '@/screen/features/im/MicrophoneSettings.vue'
import { appVersion, checkUpdate } from '@/screen/shared/native'
import { fetchAppGlobalBotConfig } from '@/screen/entities/im/globalBotApi'
import AppConfirm from '@/screen/shared/ui/AppConfirm.vue'
import { useConfirm } from '@/screen/shared/ui/useConfirm'
import { useVeqnixThemeStore } from '../store/veqnixTheme'
import { VEQNIX_PRESETS } from '../design/theme'
import feedback from '@/utils/feedback'
import VxTopBar from '../components/VxTopBar.vue'
import VxGlassIcon from '../components/VxGlassIcon.vue'
import VxIcon from '../components/VxIcon.vue'
import VxSwitch from '../components/VxSwitch.vue'
import VxLegacy from '../components/VxLegacy.vue'

defineProps({ edgeFade: { type: Number, default: 0 } })

const router = useRouter()
const auth = useAuthStore()
const release = useReleaseStore()
const voice = useVoicePlaybackStore()
const vxTheme = useVeqnixThemeStore()
const { confirmState, confirm, settle } = useConfirm()

const totalMb = ref(null)
const cleaning = ref(false)
const cleanProgress = ref(0)
const loggingOut = ref(false)
const botSummary = ref(null)

const botEntryEnabled = computed(() => botSummary.value?.features?.['feature.global_bot.enabled'] !== false)
const botEntryDesc = computed(() => {
  if (!botSummary.value) return '群聊接话规则、回复监听、关键词与频控管理'
  if (!botEntryEnabled.value) return '已暂停 · 全部群聊暂不响应'
  if (botSummary.value.features?.['feature.global_bot.group_chat.enabled'] === false) {
    return '运行中 · 仅私聊（群聊响应已关闭）'
  }
  const total = Number(botSummary.value.stats?.totalGroups || 0)
  const disabled = Number(botSummary.value.stats?.disabledGroups || 0)
  const whitelisted = Number(botSummary.value.stats?.whitelistedGroups || 0)
  const coverAll = botSummary.value.coverAllGroups !== false
  const covered = coverAll ? Math.max(0, total - disabled) : Math.min(total, whitelisted)
  const modeLabel = {
    explicit: '仅明确调用',
    ai_proactive: 'AI 话题主动判断',
    active: '高活跃讨论'
  }[botSummary.value.triggerMode] || 'AI 话题主动判断'
  if (!coverAll) return `运行中 · 白名单 ${covered} 群 · ${modeLabel}`
  return total > 0 ? `运行中 · 覆盖 ${covered}/${total} 群 · ${modeLabel}` : `运行中 · 默认覆盖全部群 · ${modeLabel}`
})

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
      const bytes = Number(est?.usage || 0)
      totalMb.value = Math.max(0, Math.round((bytes / (1024 * 1024)) * 10) / 10)
      return
    }
  } catch { /* ignore */ }
  totalMb.value = null
}

async function clearLocalCache() {
  if (cleaning.value) return
  if (!await confirm({
    title:'清理临时缓存？',
    message:'将清理本站的 Cache Storage 和当前账号的最近搜索。登录状态、收藏、最近播放和外观设置会保留。',
    confirmText:'清理'
  })) return
  cleanProgress.value = 0
  cleaning.value = true
  try {
    if ('caches' in window) {
      const keys = await caches.keys()
      for (const [index, key] of keys.entries()) {
        await caches.delete(key)
        cleanProgress.value = Math.round(90 * (index + 1) / keys.length)
      }
    }
    try {
      const uid = String(auth.userInfo?.userId || 'guest')
      localStorage.removeItem(`veqnix-recent-search:v1:${uid}`)
      localStorage.removeItem('veqnix:recent-searches')
    } catch { /* ignore */ }
    await estimateStorage()
    cleanProgress.value = 100
    feedback.success('临时缓存已清理')
  } catch {
    feedback.error('清理缓存失败，请稍后重试')
  } finally {
    cleaning.value = false
  }
}

async function toggleEarpiece(next) {
  try {
    await voice.setEarpiece(next)
  } catch (err) {
    feedback.error(err?.message || '切换语音播放通道失败')
  }
}

function runCheckUpdate() {
  // 原生侧自行展示“正在检查/已是最新/发现新版本”弹窗，网页只调用不附加兜底 toast
  checkUpdate()
}

async function requestLogout() {
  if (loggingOut.value) return
  const confirmed = await confirm({
    title: '退出登录',
    message: '确定退出当前账号吗？',
    danger: true,
    confirmText: '退出'
  })
  if (!confirmed) return
  loggingOut.value = true
  try {
    await logout().catch(() => {})
    auth.logout?.()
    await router.replace({ name: 'UserLogin' })
  } finally {
    loggingOut.value = false
  }
}

watch(
  () => auth.isLoggedIn && auth.canManageGlobalBot,
  (allowed) => {
    if (!allowed) {
      botSummary.value = null
      return
    }
    fetchAppGlobalBotConfig().then((data) => {
      botSummary.value = data || null
    }).catch(() => {})
  },
  { immediate: true }
)

onMounted(() => {
  estimateStorage()
  release.load().catch(() => {})
})
</script>

<style scoped>
.vx-settings-title {
  margin: 18px 2px 10px;
  font-size: 17px;
  font-weight: 700;
}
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
  font-size: 40px;
  line-height: 44px;
  font-weight: 800;
  letter-spacing: -0.03em;
  color: var(--ink);
}

.vx-st-val strong.vx-st-na {
  font-size: 20px;
  line-height: 28px;
  font-weight: 700;
}

.vx-st-val span {
  font-size: 16px;
  font-weight: 700;
  color: var(--ink);
}

.vx-set-group {
  padding: 6px 16px;
  margin-bottom: 16px;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.vx-set-row {
  width: 100%;
  min-height: 52px;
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
  display: flex;
  align-items: center;
  gap: 4px;
  color: var(--sub);
  flex: none;
}

.vx-mic-wrap {
  padding: 10px 0 8px;
  border-top: 1px solid color-mix(in srgb, var(--ink) 8%, transparent);
}

.vx-fed-wrap {
  margin-bottom: 16px;
}

.vx-fed-wrap :deep(.federation-profile.is-settings) {
  margin-top: 0;
  border-radius: 24px;
  border: 0;
  box-shadow: var(--vx-sh-card);
}

.vx-logout-btn {
  width: 100%;
  min-height: 54px;
  border-radius: 27px;
  background: color-mix(in srgb, var(--err) 11%, var(--card));
  color: var(--err);
  font-size: 16px;
  font-weight: 700;
  margin-top: 6px;
}

.vx-ai-admin-wrap {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin-bottom: 16px;
}

.vx-ai-sec-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 6px;
  font-size: 13px;
  font-weight: 600;
  color: var(--sub);
}

.vx-ai-role-pill {
  font-size: 12px;
  font-weight: 600;
  color: var(--btnT);
  background: var(--btn);
  padding: 2px 10px;
  border-radius: 999px;
}

.vx-ai-card {
  margin-bottom: 0;
  padding-bottom: 12px;
}

.vx-ai-bot-icon {
  width: 38px;
  height: 38px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex: none;
}

.vx-ai-title-row {
  display: flex;
  align-items: center;
  gap: 7px;
}

.vx-ai-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
}

.vx-ai-dot.is-on { background: var(--ok, #18a957); }
.vx-ai-dot.is-off { background: var(--err, #c2282b); }

.vx-ai-perm-note {
  background: var(--fill);
  border-radius: 14px;
  padding: 8px 12px;
  font-size: 12px;
  line-height: 1.5;
  color: var(--sub);
}
</style>
