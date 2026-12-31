<template>
  <div class="page-container job-detail">
    <button type="button" class="job-detail__back" @click="backToJobs">
      <AppIcon name="arrow-left" :size="16" /> {{ fromHome ? '返回首页' : '返回职位列表' }}
    </button>

    <SkeletonBlock v-if="loading" height="250px" aria-label="职位详情加载中" />
    <EmptyState v-else-if="error" title="职位详情暂时无法加载" :description="error">
      <template #action><AppButton type="plain" @click="loadPosition">重新加载</AppButton></template>
    </EmptyState>

    <EmptyState
      v-else-if="!position"
      title="职位不存在或已下线"
      description="该职位可能已停止招聘，去看看其他职位吧"
    >
      <template #action>
        <AppButton @click="router.push('/jobs')">查看全部职位</AppButton>
      </template>
    </EmptyState>

    <template v-else>
      <!-- 职位头部卡 -->
      <div class="job-detail__head">
      <YunduArt v-if="yundu" class="yd-page-art" scene="pine" />
        <div class="job-detail__head-main">
          <div class="job-detail__title">
            <JobMark :job-id="route.params.id" detail />
            <h1 class="job-detail__name">{{ position.name }}</h1>
          </div>
          <p v-if="position.salaryRange" class="job-detail__salary">{{ position.salaryRange }}</p>
          <ul class="job-detail__meta">
            <li v-if="companyLine"><AppIcon name="home" :size="14" /> {{ companyLine }}</li>
            <li v-if="placeLine"><AppIcon name="location" :size="14" /> {{ placeLine }}</li>
            <li v-if="position.category"><AppIcon name="briefcase" :size="14" /> {{ position.category }}</li>
            <li v-if="position.minWorkYears != null"><AppIcon name="clock" :size="14" /> {{ Number(position.minWorkYears) > 0 ? `${position.minWorkYears} 年以上经验` : '经验不限' }}</li>
            <li v-if="position.headcount"><AppIcon name="users" :size="14" /> 招 {{ position.headcount }} 人</li>
          </ul>
        </div>
        <AppButton class="job-detail__head-cta" @click="scrollToForm">立即投递</AppButton>
      </div>

      <div class="job-detail__layout">
        <!-- 职位详情 -->
        <article class="job-detail__info">
          <section v-if="skillList.length" class="job-detail__section">
            <h2 class="job-detail__section-title">技能要求</h2>
            <div class="job-detail__skills">
              <span v-for="skill in skillList" :key="skill" class="job-detail__skill">{{ skill }}</span>
            </div>
          </section>

          <section v-if="position.requirements" class="job-detail__section">
            <h2 class="job-detail__section-title">职位描述</h2>
            <p class="job-detail__requirements">{{ position.requirements }}</p>
          </section>

          <section class="job-detail__section">
            <h2 class="job-detail__section-title">筛选流程</h2>
            <p class="job-detail__flow-tip">
              投递后可通过进度链接查看简历评估与后续安排。
            </p>
          </section>
        </article>

        <!-- 投递表单 -->
        <aside ref="formRef" class="job-detail__apply" tabindex="-1" aria-labelledby="job-apply-title">
          <span v-if="applyPulse" :key="applyPulse" class="job-detail__apply-pulse" aria-hidden="true"></span>
          <h2 id="job-apply-title"><AppAvatar v-if="yundu && auth.isLoggedIn" :name="auth.displayName" :src="auth.userInfo?.avatar || ''" :size="32" />投递该职位</h2>
          <ApplyForm
            :position-name="position.name"
            :submitting="submitting"
            @submit="onApply"
          />
        </aside>
      </div>
    </template>
    <AppConfirm :state="confirmState" @settle="settle" />
  </div>
</template>

<script setup>
import { useYundu } from '@/screen/shared/theme/yundu'
import YunduArt from '@/screen/widgets/ink/YunduArt.vue'
import AppAvatar from '@/screen/shared/ui/AppAvatar.vue'
import { useAuthStore } from '@/screen/app/store/auth'

const yundu = useYundu()
const auth = useAuthStore()

import { inApp } from '@/screen/shared/native'
import feedback from '@/utils/feedback'
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { fetchEnabledPosition } from '@/screen/entities/position/api'
import { WORK_MODE_TEXT } from '@/screen/entities/position/workMode'
import { submitCandidate } from '@/screen/entities/candidate/api'
import ApplyForm from '@/screen/features/apply/ApplyForm.vue'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import AppConfirm from '@/screen/shared/ui/AppConfirm.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import EmptyState from '@/screen/shared/ui/EmptyState.vue'
import SkeletonBlock from '@/screen/shared/ui/SkeletonBlock.vue'
import { useConfirm } from '@/screen/shared/ui/useConfirm'
import JobMark from '@/screen/widgets/JobMark.vue'

const route = useRoute()
const router = useRouter()
const { confirmState, confirm, settle } = useConfirm()

const position = ref(null)
const loading = ref(true)
const error = ref('')
const submitting = ref(false)
const confirming = ref(false)
const formRef = ref(null)
const applyPulse = ref(0)
let positionRequest
let applicationRevision = 0

const companyLine = computed(() => [position.value?.company, position.value?.companySize].filter(Boolean).join(' · '))
const placeLine = computed(() => [position.value?.city, WORK_MODE_TEXT[position.value?.workMode]].filter(Boolean).join(' · '))

const skillList = computed(() =>
  (position.value?.requiredSkills || '').split(/[,，、]/).map((s) => s.trim()).filter(Boolean)
)

function scrollToForm() {
  applyPulse.value++
  formRef.value?.focus({ preventScroll: true })
  formRef.value?.scrollIntoView({
    behavior: window.matchMedia('(prefers-reduced-motion: reduce)').matches ? 'instant' : 'smooth',
    block: 'start'
  })
}

const fromHome = inApp && history.state?.back === '/'
function backToJobs() {
  if (fromHome) return router.back()
  const back = history.state?.back
  if (typeof back === 'string' && router.resolve(back).name === 'PositionList') router.back()
  else router.push({ name: 'PositionList' })
}

async function onApply(formData) {
  if (confirming.value || submitting.value || !position.value) return
  const revision = ++applicationRevision
  confirming.value = true
  try {
    const accepted = await confirm({
      title: '确认投递',
      message: `将使用当前填写的资料与简历投递「${position.value.name}」。`,
      confirmText: '确认投递'
    })
    if (!accepted || revision !== applicationRevision) return
    submitting.value = true
    formData.set('positionId', String(position.value.id))
    const result = await submitCandidate(formData)
    if (revision !== applicationRevision) return
    if (!result?.flowId) {
      throw new Error('投递成功但未返回流程编号，请联系招聘方')
    }
    await router.push(`/apply/success/${result.flowId}`)
  } catch (e) {
    if (revision === applicationRevision) feedback.error(e.message || '投递失败，请稍后重试')
  } finally {
    if (revision === applicationRevision) {
      confirming.value = false
      submitting.value = false
    }
  }
}

async function loadPosition() {
  const id = route.params.id
  positionRequest?.abort()
  const request = new AbortController()
  positionRequest = request
  applicationRevision++
  settle(false)
  confirming.value = false
  submitting.value = false
  applyPulse.value = 0
  loading.value = true
  position.value = null
  error.value = ''
  try {
    if (!/^\d+$/.test(id)) return
    const item = await fetchEnabledPosition(id, request.signal)
    if (!request.signal.aborted) position.value = item
  } catch (exception) {
    if (request.signal.aborted || exception.response?.status === 404 || exception.code === 404) return
    error.value = navigator.onLine ? '请稍后重试。' : '当前离线。联网后可重新加载。'
  } finally {
    if (!request.signal.aborted) loading.value = false
  }
}

watch(() => route.params.id, (id) => { if (id) loadPosition() }, { immediate: true })
onBeforeUnmount(() => {
  applicationRevision++
  positionRequest?.abort()
})
</script>

<style scoped>
.job-detail.page-container {
  --job-text: var(--portal-text, var(--screen-text-primary));
  --job-muted: var(--portal-muted, var(--screen-text-secondary));
  --job-soft: var(--portal-soft, var(--screen-bg-soft));
  --job-border: var(--portal-border, var(--screen-border-color));
  --job-accent: var(--portal-accent, var(--screen-color-accent));
  max-width: 1120px;
  padding-block: clamp(26px, 5vw, 60px) 70px;
}

.job-detail__back {
  display: inline-flex;
  align-items: center;
  gap: 9px;
  min-height: 44px;
  margin-bottom: 16px;
  color: var(--job-muted);
  font-size: 14px;
}

.job-detail__back:hover { color: var(--job-text); }

.job-detail__head {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-end;
  justify-content: space-between;
  gap: 18px 28px;
  margin-bottom: clamp(28px, 4.4vw, 53px);
  padding: 12px 0 25px;
  border-bottom: 1px solid var(--job-border);
}

.job-detail__head-main { min-width: 0; }
.job-detail__title {
  display: flex;
  align-items: center;
  gap: clamp(12px, 2vw, 20px);
}
.job-detail__name {
  color: var(--job-text);
  font-family: var(--portal-serif, var(--screen-font-serif));
  font-size: clamp(30px, 4.7vw, 54px);
  font-weight: 600;
  line-height: 1.25;
  overflow-wrap: anywhere;
}

.job-detail__salary {
  margin-top: 10px;
  color: var(--job-accent);
  font-size: 17px;
  font-weight: 650;
}

.job-detail__meta {
  display: flex;
  flex-wrap: wrap;
  gap: 7px 18px;
  margin-top: 12px;
  color: var(--job-muted);
  font-size: 14px;
}

.job-detail__meta li {
  display: inline-flex;
  align-items: center;
  gap: 7px;
}

.job-detail__head .job-detail__head-cta {
  min-height: 44px;
  padding-inline: 24px;
  color: var(--portal-bg, var(--screen-bg-page));
  background: var(--job-text);
  border-radius: 999px;
  box-shadow: none;
}

.job-detail__layout {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: clamp(34px, 6vw, 70px);
}

.job-detail__info,
.job-detail__apply { min-width: 0; }

.job-detail__apply {
  position: relative;
  align-self: start;
  padding: clamp(18px, 3vw, 25px);
  scroll-margin-top: calc(var(--screen-nav-height) + 12px);
  background: var(--portal-surface, var(--screen-bg-card));
  border: 1px solid var(--job-border);
  border-radius: 12px;
}
.job-detail__apply-pulse { display: none; }

.job-detail__section + .job-detail__section {
  margin-top: 27px;
  padding-top: 24px;
  border-top: 1px solid var(--job-border);
}

.job-detail__section-title,
.job-detail__apply h2 {
  margin-bottom: 15px;
  font-family: var(--portal-serif, var(--screen-font-serif));
  color: var(--job-text);
  font-size: 20px;
  font-weight: 600;
}

.job-detail__skills {
  display: flex;
  flex-wrap: wrap;
  gap: 7px;
}

.job-detail__skill {
  padding: 4px 12px;
  color: var(--job-muted);
  background: var(--job-soft);
  border-radius: 999px;
  font-size: 13px;
  overflow-wrap: anywhere;
}

.job-detail__requirements,
.job-detail__flow-tip {
  color: var(--job-muted);
  font-size: 15px;
  line-height: 1.8;
  overflow-wrap: anywhere;
}
.job-detail__requirements { color: var(--job-text); white-space: pre-line; }

html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .job-detail__head {
  background-image: var(--portal-ink-wash, none);
  border-bottom: 3px double var(--job-border);
}
html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .job-detail__apply {
  background-image: var(--portal-paper-texture, none);
  border-top: 2px solid var(--job-accent);
  border-radius: 3px;
}

html[data-portal-theme='tech'] .job-detail__name,
html[data-portal-theme='tech'] .job-detail__section-title,
html[data-portal-theme='tech'] .job-detail__apply h2 {
  font-family: var(--portal-sans);
}
html[data-portal-theme='tech'] .job-detail__salary { font-family: var(--portal-mono); }
html[data-portal-theme='tech'] .job-detail__head .job-detail__head-cta {
  background: var(--job-accent);
  border-radius: 7px;
  font-weight: 650;
}
html[data-portal-theme='tech'] .job-detail__head .job-detail__head-cta:hover:not(:disabled) {
  background: color-mix(in srgb, var(--job-accent) 88%, white);
}
html[data-portal-theme='tech'] .job-detail__apply {
  border-top-color: var(--job-accent);
  border-radius: 8px;
}

@media (prefers-reduced-motion: no-preference) {
  .job-detail__head { position: relative; }
  .job-detail__head-main {
    animation: job-heading-impress 630ms var(--portal-motion-ease, ease-out) backwards;
  }

  .job-detail__head::after {
    position: absolute;
    inset: auto 0 -1px;
    height: 2px;
    background: linear-gradient(90deg, var(--job-accent), transparent 85%);
    content: '';
    transform-origin: left;
    animation: job-detail-divider 940ms var(--portal-motion-ease, ease-out) 110ms backwards;
    pointer-events: none;
  }

  .job-detail__apply:focus-within { box-shadow: 0 0 0 3px var(--portal-accent-soft); }
  .job-detail__apply { transition: border-color 180ms ease, box-shadow 220ms ease; }
  .job-detail__apply-pulse {
    position: absolute;
    inset: -1px 8px auto;
    display: block;
    height: 2px;
    background: linear-gradient(90deg, var(--job-accent), transparent);
    transform-origin: left;
    animation: job-apply-locate 1.08s var(--portal-motion-ease, ease-out) both;
    pointer-events: none;
  }
  html[data-portal-theme='tech'] .job-detail__apply-pulse { transform-origin: right; }

  @supports (animation-timeline: view()) {
    .job-detail__section,
    .job-detail__apply:not(:focus-within) h2 {
      animation: job-detail-section-in 1s var(--portal-motion-ease, ease-out) both;
      animation-timeline: view();
      animation-range: entry 0% entry 75%;
    }
  }
}

@keyframes job-heading-impress {
  from { opacity: .36; translate: 0 17px; }
}

@keyframes job-detail-divider {
  from { opacity: 0; scale: .05 1; }
}

@keyframes job-detail-section-in {
  from { opacity: .4; translate: 14px 0; }
}

@keyframes job-apply-locate {
  from { opacity: 0; scale: .05 1; }
  57% { opacity: 1; scale: 1 1; }
  to { opacity: 0; }
}

@media (max-width: 767px) {
  .job-detail .job-detail__head { padding: 16px; gap: 14px; }
  .job-detail__head-main, .job-detail__head .job-detail__head-cta { width: 100%; }
  .job-detail__salary, .job-detail__meta li { max-width: 100%; overflow-wrap: anywhere; }
  .job-detail__meta li { flex-wrap: wrap; }
  .job-detail__name { font-size: 24px; }
}
@media (min-width: 900px) {
  .job-detail__layout { grid-template-columns: minmax(0, 1fr) minmax(315px, 36%); }
}

html[data-portal-theme='porcelain']:not([data-veqnix-app]) :is(.job-detail__head,.job-detail__info,.job-detail__apply) {
  border: 1px solid var(--portal-border);
  border-radius: 20px;
  box-shadow: 0 4px 16px rgb(34 38 80 / 3%);
  background-color: var(--portal-surface);
}
@media(min-width: 780px) {
  html[data-portal-theme='porcelain']:not([data-veqnix-app]) :is(.job-detail__head,.job-detail__info,.job-detail__apply) { padding: 22px 26px; }
}
</style>
