<template>
  <VxWashBg v-if="inApp" class="share-wash" />
  <div class="share-page" :class="{ 'screen-scope vx-legacy-vars': inApp }">
    <header class="share-page__bar">
      <router-link to="/" class="share-page__brand">
        <img v-if="theme.isCloud" src="/images/cloud/mark.svg" width="33" height="33" alt="" />
        <AppLogo v-else-if="!inApp" :size="28" alt="" />
        <span>{{ inApp ? 'veqnix 简历分享' : '云门户简历分享' }}</span>
      </router-link>
      <div class="share-page__tools">
        <button v-if="resume && hasAttachment" type="button" class="share-page__att-btn" :disabled="openingFile" @click="openAttachment">
          <AppIcon name="download" :size="15" />
          <span class="share-page__btn-full">{{ openingFile ? '读取中…' : '查看 / 下载原附件' }}</span>
          <span class="share-page__btn-short">{{ openingFile ? '读取中' : '原附件' }}</span>
        </button>
        <button v-if="resume" type="button" class="share-page__print-btn" aria-label="打印简历" @click="printResume">
          <AppIcon name="printer" :size="15" />
          <span class="share-page__btn-full">打印简历</span>
        </button>
        <button type="button" class="share-page__theme-btn" :disabled="theme.isTech"
                :aria-label="colorModeLabel" :title="colorModeLabel" @click="toggleColorMode">
          <AppIcon :name="isDark ? 'sun' : 'moon'" :size="15" />
        </button>
      </div>
    </header>

    <main class="share-page__main">
      <div v-if="loading" class="share-page__skeleton" aria-busy="true">
        <SkeletonBlock height="120px" />
        <SkeletonBlock height="280px" />
      </div>

      <EmptyState v-else-if="loadError" title="无法访问这份简历" :description="loadError">
        <template #action>
          <AppButton type="plain" @click="load">重试</AppButton>
        </template>
      </EmptyState>

      <!-- 密码保护门禁 -->
      <section v-else-if="requiresPassword" class="share-gate" aria-label="简历访问密码校验">
        <div class="share-gate__icon" :class="{ 'is-cooling': isCoolingDown }">
          <AppIcon :name="isCoolingDown ? 'clock' : 'lock'" :size="26" />
        </div>
        <h1>{{ isCoolingDown ? '密码尝试次数过多，冷却中' : '该简历已启用密码保护' }}</h1>
        <p class="share-gate__hint">
          来自 <strong>{{ ownerHint }}</strong>
          <template v-if="targetPositionHint"> · {{ targetPositionHint }}</template>
        </p>

        <div v-if="isCoolingDown" class="share-gate__cooldown" role="status" aria-live="polite">
          <strong>剩余冷却时间 {{ cooldownDisplay }}</strong>
          <p>该分享链接已连续输错密码进入第 {{ cooldownLevel || 1 }} 档冷却，冷却结束后可再次尝试，或联系简历分享者提前解除冷却限制。</p>
        </div>

        <form class="share-gate__form" autocomplete="off" @submit.prevent="submitUnlock">
          <div class="share-gate__input-wrap" :class="{ 'is-disabled': isCoolingDown }">
            <input
              v-model.trim="passwordInput"
              :type="showPassword ? 'text' : 'password'"
              name="resume-share-passcode"
              maxlength="32"
              placeholder="请输入访问密码"
              autocomplete="one-time-code"
              data-lpignore="true"
              data-1p-ignore="true"
              data-form-type="other"
              :readonly="!inputUnlocked || isCoolingDown"
              :disabled="isCoolingDown"
              aria-label="简历访问密码"
              @focus="inputUnlocked = true"
              @pointerdown="inputUnlocked = true"
            />
            <button type="button" :disabled="isCoolingDown" :aria-label="showPassword ? '隐藏密码' : '显示密码'" @click="showPassword = !showPassword">
              <AppIcon :name="showPassword ? 'eye-off' : 'eye'" :size="16" />
            </button>
          </div>
          <p v-if="!isCoolingDown && failedAttempts > 0 && remainingAttempts < maxAttempts" class="share-gate__attempts">
            当前链接还可尝试 <strong>{{ remainingAttempts }}</strong> / {{ maxAttempts }} 次（每连续输错 {{ maxAttempts }} 次将触发阶梯冷却）
          </p>
          <p v-if="unlockError" class="share-gate__error" role="alert">{{ unlockError }}</p>
          <AppButton native-type="submit" :loading="unlocking" :disabled="isCoolingDown" block>
            {{ isCoolingDown ? `冷却中（${cooldownDisplay}）` : '解锁查看简历' }}
          </AppButton>
        </form>
      </section>

      <!-- 简历正文 -->
      <article v-else-if="resume" class="share-sheet">
        <header class="share-sheet__head">
      <YunduArt v-if="yundu" class="yd-page-art" scene="plum" />
          <AppAvatar :name="resume.name" :src="yundu ? resume.avatarUrl || resume.avatar || '' : ''" :size="64" />
          <div class="share-sheet__title">
            <h1>{{ resume.name || '个人简历' }}</h1>
            <p class="share-sheet__role">{{ resume.targetPosition || '求职简历' }}</p>
            <div class="share-sheet__tags">
              <span v-if="resume.gender">{{ resume.gender }}</span>
              <span v-if="resume.age">{{ resume.age }} 岁</span>
              <span v-if="resume.workYears != null">{{ resume.workYears }} 年工作经验</span>
              <span v-if="resume.education">{{ resume.education }}</span>
              <span v-if="resume.school">{{ resume.school }}</span>
              <span v-if="resume.fullTime === true">全日制</span>
              <span v-else-if="resume.fullTime === false">非全日制</span>
              <span v-if="resume.doubleFirstClass" class="is-accent">双一流院校</span>
            </div>
          </div>
        </header>

        <div v-if="resume.phone || resume.email" class="share-sheet__contact">
          <a v-if="resume.phone" :href="`tel:${resume.phone}`"><AppIcon name="phone" :size="14" /> {{ resume.phone }}</a>
          <a v-if="resume.email" :href="`mailto:${resume.email}`"><AppIcon name="mail" :size="14" /> {{ resume.email }}</a>
        </div>

        <section v-if="skillChips.length" class="share-sheet__section">
          <h2>专业技能</h2>
          <ul class="share-sheet__skills">
            <li v-for="skill in skillChips" :key="skill">{{ skill }}</li>
          </ul>
        </section>

        <section v-if="resume.workExperience" class="share-sheet__section">
          <h2>工作经历</h2>
          <div class="share-sheet__prose">{{ resume.workExperience }}</div>
        </section>

        <section v-if="resume.projectExperience" class="share-sheet__section">
          <h2>项目经历</h2>
          <div class="share-sheet__prose">{{ resume.projectExperience }}</div>
        </section>

        <section v-if="!resume.workExperience && !resume.projectExperience && resume.rawText" class="share-sheet__section">
          <h2>简历内容</h2>
          <div class="share-sheet__prose">{{ resume.rawText }}</div>
        </section>

        <details v-else-if="resume.rawText" class="share-sheet__raw">
          <summary>展开原始附件完整文本</summary>
          <div class="share-sheet__prose">{{ resume.rawText }}</div>
        </details>

        <p v-if="fileError" class="share-gate__error" role="alert">{{ fileError }}</p>

        <footer class="share-sheet__footer">
          <span>更新于 {{ formatDate(resume.updatedAt) }}</span>
          <span v-if="viewCount">累计浏览 {{ viewCount }} 次</span>
        </footer>
      </article>
    </main>

    <!-- 手机端底部快捷操作栏：在微信/手机浏览器中打开分享链接时触手可及 -->
    <div v-if="resume && hasAttachment" class="share-page__mobile-bar">
      <button type="button" class="share-page__mobile-cta" :disabled="openingFile" @click="openAttachment">
        <AppIcon name="download" :size="16" />
        {{ openingFile ? '正在读取原附件…' : '查看 / 下载原始简历附件' }}
      </button>
    </div>
  </div>
</template>

<script setup>
import { useYundu } from '@/screen/shared/theme/yundu'
import YunduArt from '@/screen/widgets/ink/YunduArt.vue'

const yundu = useYundu()

import AppLogo from '@/screen/shared/ui/AppLogo.vue'
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { saveResume } from '@/screen/shared/nativeFiles'
import { inApp, nativeRequest } from '@/screen/shared/native'
import { useThemeStore } from '@/screen/app/store/theme'
import { useVeqnixThemeStore } from '@/screen/veqnix/store/veqnixTheme'
import '@/screen/veqnix/design/legacyBridge.css'
import '@/screen/veqnix/design/liquid.css'
import VxWashBg from '@/screen/veqnix/components/VxWashBg.vue'
import { fetchSharedResume, fetchSharedResumeAttachment, unlockSharedResume } from '@/screen/entities/candidate/api'
import AppAvatar from '@/screen/shared/ui/AppAvatar.vue'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import EmptyState from '@/screen/shared/ui/EmptyState.vue'
import SkeletonBlock from '@/screen/shared/ui/SkeletonBlock.vue'

const route = useRoute()
const theme = useThemeStore()
const vxTheme = inApp ? useVeqnixThemeStore() : null
const loading = ref(true)
const loadError = ref('')
const requiresPassword = ref(false)
const ownerHint = ref('')
const targetPositionHint = ref('')
const resume = ref(null)
const hasAttachment = ref(false)
const viewCount = ref(0)
const unlockToken = ref('')

const passwordInput = ref('')
const showPassword = ref(false)
const inputUnlocked = ref(false)
const unlocking = ref(false)
const unlockError = ref('')
const cooldownSeconds = ref(0)
const cooldownLevel = ref(0)
const failedAttempts = ref(0)
const maxAttempts = ref(5)
const remainingAttempts = ref(5)
const openingFile = ref(false)
const fileError = ref('')
const localDark = ref(document.documentElement.getAttribute('data-resolved-appearance') === 'dark')
const isDark = computed(() => {
  if (inApp && vxTheme) return vxTheme.isDark
  return theme.isPorcelain || theme.isCloud ? theme.isDark : localDark.value
})
const colorModeLabel = computed(() => {
  if (theme.isTech) return '科技终端固定为深色视图'
  return isDark.value ? '切换浅色模式' : '切换深色模式'
})

let cooldownTimer = null

const isCoolingDown = computed(() => cooldownSeconds.value > 0)
const cooldownDisplay = computed(() => {
  const secs = Math.max(0, Math.floor(cooldownSeconds.value))
  const m = String(Math.floor(secs / 60)).padStart(2, '0')
  const s = String(secs % 60).padStart(2, '0')
  return `${m}:${s}`
})

function stopCooldownTimer() {
  if (cooldownTimer != null) {
    window.clearInterval(cooldownTimer)
    cooldownTimer = null
  }
}

function applyCooldownFromResponse(res) {
  failedAttempts.value = Number(res?.failedAttempts || 0)
  cooldownLevel.value = Number(res?.cooldownLevel || 0)
  maxAttempts.value = Number(res?.maxAttempts || 5)
  remainingAttempts.value = res?.remainingAttempts != null ? Number(res.remainingAttempts) : maxAttempts.value
  const secs = Math.max(0, Number(res?.cooldownSeconds || 0))
  cooldownSeconds.value = secs
  stopCooldownTimer()
  if (secs > 0) {
    cooldownTimer = window.setInterval(() => {
      if (cooldownSeconds.value <= 1) {
        cooldownSeconds.value = 0
        stopCooldownTimer()
        refreshCooldownStatus()
      } else {
        cooldownSeconds.value -= 1
      }
    }, 1000)
  }
}

async function refreshCooldownStatus() {
  const token = String(route.params.token || '').trim()
  if (!token) return
  try {
    const res = await fetchSharedResume(token)
    applyCooldownFromResponse(res)
    if (!res.cooldownActive && unlockError.value.includes('冷却')) {
      unlockError.value = ''
    }
  } catch {
    // 忽略状态刷新失败，保留现有错误提示
  }
}

const skillChips = computed(() =>
  [...new Set(String(resume.value?.techStack || '').split(/[,，、;；|/]/).map((s) => s.trim()).filter(Boolean))]
)

function formatDate(value) {
  if (!value) return '最近更新'
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? '' : new Intl.DateTimeFormat('zh-CN', { year: 'numeric', month: 'short', day: 'numeric' }).format(date)
}

function toggleColorMode() {
  const next = isDark.value ? 'light' : 'dark'
  if (inApp && vxTheme) {
    vxTheme.setMode(next)
    return
  }
  if (theme.isPorcelain || theme.isCloud) {
    theme.setAppearance(next)
    return
  }
  localDark.value = next === 'dark'
  document.documentElement.setAttribute('data-resolved-appearance', next)
}

async function load() {
  const token = String(route.params.token || '').trim()
  if (!token) {
    loadError.value = '分享链接参数无效'
    loading.value = false
    return
  }
  loading.value = true
  loadError.value = ''
  unlockError.value = ''
  fileError.value = ''
  resume.value = null
  requiresPassword.value = false
  unlockToken.value = ''
  try {
    const res = await fetchSharedResume(token)
    requiresPassword.value = Boolean(res.requiresPassword)
    ownerHint.value = res.ownerHint || '候选人'
    targetPositionHint.value = res.targetPosition || ''
    hasAttachment.value = Boolean(res.hasAttachment)
    viewCount.value = Number(res.viewCount || 0)
    applyCooldownFromResponse(res)
    if (!requiresPassword.value && res.resume) {
      resume.value = res.resume
      document.title = `${res.resume.name || '个人简历'} · 简历分享`
    }
  } catch (err) {
    loadError.value = err?.message || '该分享链接不存在、已过期或已被撤销。'
  } finally {
    loading.value = false
  }
}

async function submitUnlock() {
  if (unlocking.value || isCoolingDown.value) return
  if (!passwordInput.value) {
    unlockError.value = '请输入访问密码'
    return
  }
  unlocking.value = true
  unlockError.value = ''
  try {
    const res = await unlockSharedResume(String(route.params.token || ''), passwordInput.value)
    stopCooldownTimer()
    cooldownSeconds.value = 0
    failedAttempts.value = 0
    requiresPassword.value = false
    unlockToken.value = res.unlockToken || ''
    hasAttachment.value = Boolean(res.hasAttachment)
    viewCount.value = Number(res.viewCount || 0)
    resume.value = res.resume || null
    if (resume.value?.name) {
      document.title = `${resume.value.name} · 简历分享`
    }
  } catch (err) {
    unlockError.value = err?.message || '访问密码不正确，请重新输入'
    await refreshCooldownStatus()
  } finally {
    unlocking.value = false
  }
}

async function openAttachment() {
  if (openingFile.value) return
  openingFile.value = true
  fileError.value = ''
  try {
    const blob = await fetchSharedResumeAttachment(String(route.params.token || ''), unlockToken.value)
    if (inApp) {
      await saveResume(blob)
      return
    }
    const url = URL.createObjectURL(blob)
    window.open(url, '_blank', 'noopener,noreferrer')
    window.setTimeout(() => URL.revokeObjectURL(url), 60000)
  } catch (err) {
    fileError.value = err?.message || '附件加载失败，请刷新后重试'
  } finally {
    openingFile.value = false
  }
}

function printResume() {
  window.print()
}

watch(() => route.params.token, load)
onMounted(() => {
  if (inApp) {
    vxTheme?.applyToDocument({ markShell: false, notifyNative: true })
    nativeRequest('ready').catch(() => {})
  }
  load()
})
onBeforeUnmount(() => {
  if (inApp) vxTheme?.clearFromDocument()
  stopCooldownTimer()
})
</script>

<style scoped>
@media print { .share-wash {display:none} }
.share-page {
  min-height: 100vh;
  background: var(--portal-bg);
  color: var(--portal-text);
  font-family: var(--portal-sans);
}

.sr-only {
  position: absolute;
  width: 1px;
  height: 1px;
  overflow: hidden;
  clip: rect(0, 0, 0, 0);
}

.share-page__bar {
  position: sticky;
  top: 0;
  z-index: 20;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 12px clamp(16px, 4vw, 32px);
  background: color-mix(in srgb, var(--portal-surface) 90%, transparent);
  backdrop-filter: blur(10px);
  border-bottom: 1px solid var(--portal-border);
}

.share-page__brand {
  display: inline-flex;
  align-items: center;
  gap: 10px;
  color: var(--portal-text);
  font-weight: 600;
  font-size: 15px;
}

.share-page__tools {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.share-page__tools button {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  min-height: 36px;
  padding: 0 12px;
  border-radius: 999px;
  border: 1px solid var(--portal-border);
  background: var(--portal-surface);
  color: var(--portal-text);
  font-size: 13px;
  cursor: pointer;
}

.share-page__tools button:hover {
  background: var(--portal-soft);
  color: var(--portal-accent);
}

.share-page__theme-btn {
  padding-inline: 10px !important;
}
.share-page__btn-short { display: none; }
.share-page__mobile-bar { display: none; }

.share-page__main {
  max-width: 860px;
  margin: 0 auto;
  padding: clamp(24px, 5vw, 48px) 16px 72px;
}

.share-page__skeleton { display: grid; gap: 18px; }

/* 密码门禁 */
.share-gate {
  max-width: 440px;
  margin: clamp(30px, 8vh, 80px) auto 0;
  padding: 32px 26px;
  text-align: center;
  border-radius: 16px;
  background: var(--portal-surface);
  border: 1px solid var(--portal-border);
  box-shadow: var(--portal-shadow);
}

.share-gate__icon {
  display: grid;
  place-items: center;
  width: 56px;
  height: 56px;
  margin: 0 auto 14px;
  border-radius: 14px;
  background: var(--portal-accent-soft);
  color: var(--portal-accent);
}

.share-gate h1 {
  margin: 0;
  font-family: var(--portal-serif);
  font-size: 24px;
}

.share-gate__hint {
  margin: 8px 0 20px;
  color: var(--portal-muted);
  font-size: 14px;
}

.share-gate__form { display: grid; gap: 12px; }
.share-gate__input-wrap {
  display: flex;
  align-items: center;
  border-radius: 10px;
  border: 1px solid var(--portal-border);
  background: var(--portal-soft);
  padding-right: 6px;
}
.share-gate__input-wrap:focus-within { border-color: var(--portal-accent); }
.share-gate__input-wrap input {
  flex: 1 1 auto;
  min-width: 0;
  min-height: 44px;
  padding: 0 12px;
  border: 0;
  background: transparent;
  color: var(--portal-text);
  font-size: 15px;
  outline: 0;
}
.share-gate__input-wrap button {
  display: grid;
  place-items: center;
  width: 36px;
  height: 36px;
  border: 0;
  background: transparent;
  color: var(--portal-muted);
  cursor: pointer;
}

.share-gate__icon.is-cooling {
  color: var(--screen-color-warning, #b45309);
  background: color-mix(in srgb, var(--screen-color-warning, #b45309) 14%, transparent);
}

.share-gate__cooldown {
  margin: 0 0 14px;
  padding: 12px 14px;
  border-radius: 10px;
  border: 1px solid color-mix(in srgb, var(--screen-color-warning, #b45309) 38%, transparent);
  background: color-mix(in srgb, var(--screen-color-warning, #b45309) 10%, transparent);
  text-align: left;
}
.share-gate__cooldown strong {
  display: block;
  color: var(--screen-color-warning, #b45309);
  font-size: 14px;
  font-variant-numeric: tabular-nums;
}
.share-gate__cooldown p {
  margin: 4px 0 0;
  color: var(--portal-muted);
  font-size: 12px;
  line-height: 1.55;
}

.share-gate__input-wrap.is-disabled {
  opacity: .58;
  cursor: not-allowed;
}

.share-gate__attempts {
  margin: 0;
  color: var(--portal-muted);
  font-size: 12px;
  text-align: left;
}
.share-gate__attempts strong {
  color: var(--portal-accent);
  font-variant-numeric: tabular-nums;
}

.share-gate__error {
  margin: 0;
  padding: 9px 12px;
  border-radius: 8px;
  color: var(--screen-color-danger);
  background: var(--screen-color-danger-soft);
  font-size: 13px;
  text-align: left;
}

/* 简历正文纸张 */
.share-sheet {
  padding: clamp(22px, 4vw, 42px);
  border-radius: 16px;
  background: var(--portal-surface);
  border: 1px solid var(--portal-border);
  box-shadow: var(--portal-shadow);
}

.share-sheet__head {
  display: flex;
  align-items: center;
  gap: 18px;
  flex-wrap: wrap;
  padding-bottom: 22px;
  border-bottom: 1px solid var(--portal-border);
}

html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'], [data-portal-theme='cloud'])) .share-sheet__head {
  border-bottom: 3px double var(--portal-border);
}

.share-sheet__title { flex: 1 1 240px; min-width: 0; }
.share-sheet__title h1 {
  margin: 0;
  font-family: var(--portal-serif);
  font-size: clamp(28px, 4vw, 38px);
  line-height: 1.2;
}
.share-sheet__role {
  margin: 6px 0 0;
  font-size: 16px;
  color: var(--portal-accent);
  font-weight: 600;
}

.share-sheet__tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 12px;
}
.share-sheet__tags span {
  padding: 3px 10px;
  border-radius: 999px;
  font-size: 12px;
  color: var(--portal-muted);
  background: var(--portal-soft);
  border: 1px solid var(--portal-border);
}
.share-sheet__tags span.is-accent {
  color: var(--portal-accent);
  background: var(--portal-accent-soft);
  border-color: transparent;
}

.share-sheet__contact {
  display: flex;
  flex-wrap: wrap;
  gap: 10px 20px;
  padding: 14px 0;
  border-bottom: 1px solid var(--portal-border);
  font-size: 14px;
}
.share-sheet__contact a {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  color: var(--portal-text);
}
.share-sheet__contact a:hover { color: var(--portal-accent); }

.share-sheet__section {
  margin-top: 26px;
}
.share-sheet__section h2 {
  margin: 0 0 12px;
  padding-bottom: 6px;
  border-bottom: 1px solid var(--portal-border);
  font-family: var(--portal-serif);
  font-size: 18px;
  font-weight: 650;
}

.share-sheet__skills {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
.share-sheet__skills li {
  padding: 4px 12px;
  border-radius: 999px;
  background: var(--portal-soft);
  border: 1px solid var(--portal-border);
  font-size: 13px;
}

.share-sheet__prose {
  font-size: 15px;
  line-height: 1.85;
  white-space: pre-line;
  overflow-wrap: anywhere;
  color: var(--portal-text);
}

.share-sheet__raw {
  margin-top: 24px;
  padding: 12px 14px;
  border-radius: 10px;
  background: var(--portal-soft);
  border: 1px solid var(--portal-border);
}
.share-sheet__raw summary {
  cursor: pointer;
  color: var(--portal-accent);
  font-size: 13px;
  font-weight: 550;
}
.share-sheet__raw .share-sheet__prose {
  margin-top: 12px;
  font-size: 13.5px;
}

.share-sheet__footer {
  display: flex;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 32px;
  padding-top: 14px;
  border-top: 1px solid var(--portal-border);
  color: var(--portal-muted);
  font-size: 12px;
}

@media screen {
  html[data-portal-theme='cloud'] .share-page { background: var(--cloud-sky), var(--cloud-bg); }
  html[data-portal-theme='cloud'] .share-page :is(.share-gate, .share-sheet) {
    border: 1.5px solid var(--cloud-line);
    border-radius: var(--cloud-radius);
    background: var(--cloud-surface);
    box-shadow: var(--cloud-card-shadow);
  }
  html[data-portal-theme='cloud'] .share-sheet__head {
    border-bottom: 1px dashed var(--cloud-line);
    padding-right: clamp(36px,6vw,70px);
    background: url('/images/cloud/glyphs/book.svg') right top / clamp(32px,5vw,60px) auto no-repeat;
  }
  html[data-portal-theme='cloud'] .share-sheet__head :deep(.app-avatar) {
    box-shadow: 0 0 0 4px var(--cloud-surface), 0 0 0 6px var(--cloud-line);
  }
  html[data-portal-theme='cloud'] .share-sheet__section h2 {
    width: fit-content;
    border: 0;
    padding: 0;
    background: linear-gradient(-2deg, transparent 3%, #ffcf565e 4% 26%, transparent 27%);
  }
  html[data-portal-theme='cloud'] .share-page__tools button,
  html[data-portal-theme='cloud'] .share-gate input {
    border-color: var(--cloud-line);
    border-radius: 13px;
    box-shadow: 0 2px 0 var(--cloud-edge);
  }
}
html[data-portal-theme='tech'] .share-gate,
html[data-portal-theme='tech'] .share-sheet {
  border-radius: 10px;
  border-top: 2px solid var(--portal-accent);
}
html[data-portal-theme='tech'] .share-gate h1,
html[data-portal-theme='tech'] .share-sheet__title h1,
html[data-portal-theme='tech'] .share-sheet__section h2 {
  font-family: var(--portal-sans);
}
html[data-portal-theme='tech'] .share-page__tools button { border-radius: 6px; }

@media (max-width: 600px) {
  .share-page__bar {
    padding: 10px 14px;
    gap: 8px;
  }
  .share-page__brand { font-size: 14px; gap: 8px; white-space: nowrap; }
  .share-page__tools { flex-wrap: nowrap; gap: 6px; }
  .share-page__tools button { min-height: 36px; padding: 0 10px; font-size: 12.5px; }
  .share-page__btn-full { display: none; }
  .share-page__btn-short { display: inline; }
  .share-page__print-btn { padding-inline: 9px !important; }
  .share-page__main {
    padding: 16px 12px calc(88px + env(safe-area-inset-bottom, 0px));
  }
  .share-gate {
    margin-top: 24px;
    padding: 26px 18px;
    border-radius: 14px;
  }
  .share-gate h1 { font-size: 21px; }
  .share-gate__input-wrap input { min-height: 48px; font-size: 16px; }
  .share-sheet {
    padding: 20px 16px 24px;
    border-radius: 14px;
  }
  .share-sheet__head {
    gap: 14px;
    padding-bottom: 16px;
  }
  .share-sheet__title h1 { font-size: 25px; }
  .share-sheet__role { font-size: 15px; }
  .share-sheet__contact {
    display: grid;
    grid-template-columns: 1fr;
    gap: 8px;
  }
  .share-sheet__contact a {
    min-height: 44px;
    padding: 0 12px;
    border-radius: 10px;
    background: var(--portal-soft);
    border: 1px solid var(--portal-border);
    overflow-wrap: anywhere;
  }
  .share-sheet__prose {
    font-size: 14.5px;
    line-height: 1.8;
  }
  .share-page__mobile-bar {
    position: fixed;
    inset: auto 0 0;
    z-index: 30;
    display: block;
    padding: 10px 14px calc(10px + env(safe-area-inset-bottom, 0px));
    background: color-mix(in srgb, var(--portal-surface) 92%, transparent);
    backdrop-filter: blur(12px);
    border-top: 1px solid var(--portal-border);
  }
  .share-page__mobile-cta {
    display: flex;
    width: 100%;
    min-height: 46px;
    align-items: center;
    justify-content: center;
    gap: 8px;
    border: 0;
    border-radius: 12px;
    background: var(--portal-primary, var(--portal-accent));
    color: var(--portal-on-primary, #fff);
    font-size: 15px;
    font-weight: 600;
    cursor: pointer;
  }
  html[data-portal-theme='tech'] .share-page__mobile-cta {
    border-radius: 8px;
    background: var(--portal-accent);
    color: var(--portal-bg);
  }
}

@media print {
  .share-page__bar,
  .share-page__mobile-bar,
  .share-sheet__raw { display: none !important; }
  .share-page__main { padding: 0; max-width: 100%; }
  .share-sheet { box-shadow: none; border: 0; padding: 0; }
}
</style>
