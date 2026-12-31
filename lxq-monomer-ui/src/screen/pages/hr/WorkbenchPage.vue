<template>
  <div class="hr-page workbench">
    <header class="workbench__heading">
      <YunduArt v-if="yundu" class="yd-page-art" scene="pagoda" />
      <div>
        <h1>工作台</h1>
        <p><AppAvatar v-if="yundu" :src="auth.userInfo?.avatar || ''" :name="auth.displayName" :size="30" />你好，{{ auth.displayName || '面试官' }}</p>
      </div>
      <time>{{ todayText }}</time>
    </header>

    <div v-if="loading" class="workbench__loading" aria-busy="true" aria-label="招聘概览加载中">
      <SkeletonBlock height="96px" />
      <SkeletonBlock height="250px" />
    </div>
    <EmptyState v-else-if="error" title="招聘概览暂时无法加载" :description="error">
      <template #action><AppButton @click="load">重新加载</AppButton></template>
    </EmptyState>
    <template v-else>
      <section aria-labelledby="hr-overview">
        <div class="workbench__section-heading">
          <h2 id="hr-overview">招聘概览</h2>
          <div class="workbench__overview-tools">
            <span v-if="total > rows.length">流程计数基于最近 {{ rows.length }} 份投递</span>
            <button v-if="!reducedMotion" type="button" data-no-scene-pulse aria-label="重播招聘概览动效"
                    title="重播概览动效" @click="overviewReplay += 1">
              <AppIcon name="refresh" :size="15" />
            </button>
          </div>
        </div>
        <div :key="overviewReplay" class="workbench__overview" v-sliding-highlight="{ items: 'a' }">
          <router-link v-for="item in stats" :key="item.label" :to="candidateList(item.status)">
            <span>{{ item.label }}</span>
            <strong>{{ item.value }}</strong>
            <AppIcon name="arrow-right" :size="16" aria-hidden="true" />
          </router-link>
        </div>
      </section>

      <section class="workbench__recent" aria-labelledby="hr-recent">
        <div class="workbench__section-heading">
          <h2 id="hr-recent">最近投递</h2>
          <router-link :to="candidateList()">全部候选人 <AppIcon name="arrow-right" :size="14" /></router-link>
        </div>
        <ul v-if="recent.length" class="workbench__list" v-sliding-highlight="{ items: 'li' }">
          <li v-for="row in recent" :key="row.candidateId"
              class="workbench__row"
              @click="openDetail(row, $event)">
            <AppAvatar class="workbench__avatar" :name="row.name" :src="row.avatarUrl || row.avatar" :size="38" />
            <div class="workbench__person">
              <router-link v-if="row.flowId" :to="{ name: 'FlowResult', params: { id: row.flowId } }" @click.stop>
                {{ row.name || '未命名候选人' }}
              </router-link>
              <strong v-else>{{ row.name || '未命名候选人' }}</strong>
              <p>{{ row.targetPosition || '未填写意向岗位' }}</p>
            </div>
            <span class="hr-status workbench__status" :class="statusClass(row.status)">{{ statusText(row.status) }}</span>
            <time class="workbench__time">{{ formatDate(row.createdAt) }}</time>
            <button type="button" class="workbench__detail-btn"
                    :aria-label="`查看 ${row.name || '该候选人'} 详情`"
                    @click.stop="openDetail(row, $event)">
              查看详情 <AppIcon name="arrow-right" :size="13" />
            </button>
          </li>
        </ul>
        <EmptyState v-else title="暂无投递" description="收到新投递后，候选人会显示在这里。">
          <template #action><router-link class="workbench__empty-link" :to="{ name: 'PositionManage' }">管理职位</router-link></template>
        </EmptyState>
      </section>
    </template>

    <CandidateDetailModal v-model="detailOpen" :candidate-id="detailCandidateId" />
  </div>
</template>

<script setup>
import { useYundu } from '@/screen/shared/theme/yundu'
import YunduArt from '@/screen/widgets/ink/YunduArt.vue'

const yundu = useYundu()

import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { useMediaQuery } from '@vueuse/core'
import { useAuthStore } from '@/screen/app/store/auth'
import { fetchCandidateFlows } from '@/screen/entities/candidate/api'
import { FLOW_REVIEW_STATUS_TEXT } from '@/screen/entities/flow/nodes'
import { formatDate } from '@/screen/shared/utils/formatDate'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import AppAvatar from '@/screen/shared/ui/AppAvatar.vue'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import EmptyState from '@/screen/shared/ui/EmptyState.vue'
import SkeletonBlock from '@/screen/shared/ui/SkeletonBlock.vue'
import CandidateDetailModal from './CandidateDetailModal.vue'

const router = useRouter()
const auth = useAuthStore()
const detailOpen = ref(false)
const detailCandidateId = ref(null)
const reducedMotion = useMediaQuery('(prefers-reduced-motion: reduce)')
const overviewReplay = ref(0)
const rows = ref([])
const total = ref(0)
const loading = ref(true)
const error = ref('')
const todayText = new Date().toLocaleDateString('zh-CN', {
  year: 'numeric', month: 'long', day: 'numeric', weekday: 'long'
})
const recent = computed(() => rows.value.slice(0, 6))
const stats = computed(() => [
  { label: '候选人总数', value: total.value },
  { label: '筛选进行中', value: rows.value.filter((row) => row.status === 'RUNNING').length, status: 'RUNNING' },
  { label: '待人工处理', value: rows.value.filter((row) => row.status === 'WAITING_HUMAN').length, status: 'WAITING_HUMAN' }
])

function candidateList(status) {
  return { name: 'CandidateManage', query: status ? { status } : {} }
}

function openDetail(row, event) {
  if (event?.target?.closest?.('a')) return
  if (row?.flowId) {
    router.push({ name: 'FlowResult', params: { id: row.flowId } })
    return
  }
  if (row?.candidateId) {
    detailCandidateId.value = row.candidateId
    detailOpen.value = true
  }
}

function statusText(status) {
  return FLOW_REVIEW_STATUS_TEXT[status] || status || '待处理'
}

function statusClass(status) {
  return {
    RUNNING: 'is-running', WAITING_HUMAN: 'is-waiting',
    FINISHED_PASSED: 'is-passed', FINISHED_REJECTED: 'is-rejected', FAILED: 'is-failed'
  }[status] || ''
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    const response = await fetchCandidateFlows({ page: 1, size: 100 })
    rows.value = response.records || response.rows || response.list || []
    total.value = response.total ?? response.count ?? rows.value.length
  } catch (exception) {
    error.value = exception?.code === 403 ? '当前账号没有查看招聘概览的权限。' : '请检查连接后重试。'
  } finally {
    loading.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.workbench { font-family: var(--hr-font-sans); }

.workbench__heading,
.workbench__section-heading {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 6px 16px;
}

.workbench__heading { position: relative; isolation: isolate; margin-bottom: clamp(26px, 4vw, 42px); }
.workbench__heading h1,
.workbench__section-heading h2 { color: var(--hr-ink); font-family: var(--hr-font-serif); }

.workbench__heading h1 { font-size: clamp(29px, 4.1vw, 44px); line-height: 1.2; letter-spacing: -.035em; }
.workbench__heading p { margin: 5px 0 0; color: var(--hr-ink-soft); }
.workbench__heading time,
.workbench__section-heading span,
.workbench__list p,
.workbench__list time { color: var(--hr-muted); font-size: 13px; }

.workbench__loading { display: grid; gap: 14px; }
.workbench__section-heading { margin-bottom: 8px; }
.workbench__section-heading h2 { font-size: 18px; }
.workbench__section-heading a { color: var(--hr-accent); font-size: 13px; }
.workbench__overview-tools { display: flex; min-width: 0; align-items: center; gap: 8px; }
.workbench__overview-tools button {
  display: grid;
  width: 44px;
  height: 44px;
  flex: 0 0 auto;
  place-items: center;
  color: var(--hr-accent);
  background: var(--hr-accent-soft);
  border: 1px solid var(--hr-line-strong);
  border-radius: 9px 6px 9px 6px;
}
.workbench__overview-tools button:hover { background: var(--hr-card); }
html[data-portal-theme='tech'] .workbench__overview-tools button { border-radius: 5px; }

.workbench__overview {
  --sliding-highlight-background: var(--screen-bg-soft);
  position: relative;
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  border-block: 1px solid var(--hr-line);
}

.workbench__overview a {
  position: relative;
  display: grid;
  min-width: 0;
  min-height: 90px;
  padding: 12px 16px;
  gap: 4px;
  color: var(--hr-ink);
}

.workbench__overview a + a { border-left: 1px solid var(--hr-line); }
.workbench__overview span { color: var(--hr-ink-soft); font-size: 13px; }
.workbench__overview strong { font-family: var(--screen-font-numeric); font-size: 26px; font-weight: 550; line-height: 1.25; }
.workbench__overview svg { position: absolute; right: 12px; bottom: 12px; color: var(--hr-accent); }
:where(html:not([data-portal-theme='porcelain'])) .workbench__overview::before {
  position: absolute;
  inset: auto 7px -1px;
  height: 2px;
  background: linear-gradient(90deg, transparent, var(--hr-accent) 34%, transparent 80%);
  opacity: 0;
  pointer-events: none;
  transform-origin: left;
  content: '';
}

.workbench__recent { margin-top: clamp(24px, 4vw, 40px); }
.workbench__list {
  --sliding-highlight-background: var(--screen-bg-hover);
  border-block: 1px solid var(--hr-line);
}

.workbench__list li {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr) auto auto auto;
  align-items: center;
  gap: 6px 12px;
  min-height: 64px;
  padding: 8px 12px;
  cursor: pointer;
}

.workbench__detail-btn {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  min-height: 36px;
  padding: 0 10px;
  border: 1px solid var(--hr-line);
  border-radius: 999px;
  background: var(--hr-card);
  color: var(--hr-accent);
  font-size: 12px;
  font-weight: 550;
  white-space: nowrap;
}

.workbench__detail-btn:hover {
  background: var(--hr-accent-soft);
  border-color: var(--hr-accent);
}

html[data-portal-theme='tech'] .workbench__detail-btn {
  border-radius: 5px;
}

.workbench__list li + li { border-top: 1px solid var(--hr-line); }
.workbench__list a { color: var(--hr-ink); font-weight: 650; overflow-wrap: anywhere; }
.workbench__list a:hover,
.workbench__section-heading a:hover,
.workbench__empty-link:hover { text-decoration: underline; text-underline-offset: 4px; }
.workbench__list p { margin: 3px 0 0; overflow-wrap: anywhere; }
.workbench__empty-link { color: var(--hr-accent); font-weight: 600; }

html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .workbench__heading::before {
  position: absolute;
  z-index: -1;
  inset: -18px -10px -16px;
  background-image: var(--portal-ink-wash, radial-gradient(ellipse at 14% 60%, #504b371a, transparent 61%));
  mask-image: linear-gradient(90deg, #000 2%, #000 25%, transparent 75%);
  pointer-events: none;
  content: '';
}

html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .workbench__overview {
  background-color: var(--hr-card);
  background-image: var(--portal-paper-texture, none);
}

html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .workbench__overview strong {
  color: var(--hr-accent);
}

html[data-portal-theme='tech'] .workbench__overview {
  --workbench-grid: color-mix(in srgb, var(--hr-accent) 11%, transparent);
  background:
    linear-gradient(90deg, var(--workbench-grid) 1px, transparent 1px) center / 28px 28px,
    linear-gradient(var(--workbench-grid) 1px, transparent 1px) center / 28px 28px,
    var(--hr-card);
  border-top-color: color-mix(in srgb, var(--hr-accent) 42%, var(--hr-line));
}

html[data-portal-theme='tech'] .workbench__overview a::before {
  position: absolute;
  inset: 0 auto auto 0;
  width: 12px;
  height: 3px;
  background: var(--hr-accent);
  content: '';
}

html[data-portal-theme='tech'] .workbench__overview strong { color: var(--hr-accent); }

@media (prefers-reduced-motion: no-preference) {
  .workbench__overview { animation: hr-overview-open 410ms var(--screen-ease) backwards; }
  .workbench__overview strong { animation: hr-value-enter 380ms var(--screen-ease) 80ms backwards; }
  .workbench__overview a:nth-child(2) strong { animation-delay: 125ms; }
  .workbench__overview a:nth-child(3) strong { animation-delay: 170ms; }
  .workbench__recent .workbench__section-heading { animation: hr-overview-open 410ms var(--screen-ease) 145ms backwards; }

  .workbench__overview svg { transition: transform 160ms var(--screen-ease); }
  .workbench__overview-tools button svg { transition: rotate 250ms var(--screen-ease); }
  .workbench__overview-tools button:is(:hover,:focus-visible) svg { rotate: 33deg; }
  .workbench__overview-tools button:active svg { rotate: -25deg; }
  .workbench__overview a:active svg { transform: translateX(3px); }
  .workbench__overview a:is(:hover,:focus-visible) strong { color: var(--hr-accent); }
  .workbench__list li :deep(.app-avatar) { transition: scale 235ms var(--screen-ease), box-shadow 235ms ease; }
  .workbench__list li:has(a:is(:hover,:focus-visible)) :deep(.app-avatar) {
    scale: 1.08;
    box-shadow: 0 0 0 2px var(--hr-bg), 0 0 0 3px var(--hr-accent);
  }
  html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .workbench__heading::before { animation: hr-wash-in 520ms ease-out backwards; }
  html[data-portal-theme='tech'] .workbench__overview a::before { animation: hr-metric-lock 280ms var(--screen-ease) backwards; transform-origin: left; }
  html:not([data-ambient-paused], [data-ambient-inactive], [data-portal-theme='tech'], [data-portal-theme='porcelain']) .workbench__overview::before {
    animation: hr-ledger-ink 5.4s var(--screen-ease) 240ms infinite;
  }
  html[data-portal-theme='tech']:not([data-ambient-paused], [data-ambient-inactive]) .workbench__overview::before {
    background: linear-gradient(90deg, transparent 6%, var(--hr-accent) 63%, transparent);
    animation: hr-ledger-signal 4.8s var(--screen-ease) 190ms infinite;
  }
}

@media (prefers-reduced-motion: no-preference) and (hover: hover) {
  .workbench__overview a:hover svg { transform: translateX(3px); }
}

@keyframes hr-wash-in {
  from { opacity: 0; scale: .94 .86; }
}

@keyframes hr-metric-lock {
  from { opacity: .35; scale: 0 1; }
}

@keyframes hr-overview-open {
  from { opacity: .48; translate: 0 12px; }
}

@keyframes hr-value-enter {
  from { opacity: .32; translate: 0 10px; }
}

@keyframes hr-ledger-ink {
  0%, 48%, 100% { opacity: 0; scale: .06 1; }
  12% { opacity: .72; scale: .82 1; }
  30% { opacity: 0; scale: 1 1; }
}

@keyframes hr-ledger-signal {
  0%, 46%, 100% { opacity: 0; clip-path: inset(0 84% 0 0); }
  12% { opacity: .94; }
  27% { opacity: .03; clip-path: inset(0 0 0 70%); }
}

@media (max-width: 620px) {
  .workbench__overview a { min-height: 72px; padding-inline: 9px; }
  .workbench__overview svg { right: 6px; bottom: 8px; }
  .workbench__list li {
    grid-template-columns: auto minmax(0, 1fr) auto;
    grid-template-areas:
      'avatar person status'
      'avatar time action';
    gap: 6px 10px;
    padding: 12px 10px;
    align-items: center;
  }
  .workbench__avatar { grid-area: avatar; align-self: start; margin-top: 2px; }
  .workbench__person { grid-area: person; min-width: 0; }
  .workbench__status { grid-area: status; justify-self: end; }
  .workbench__time { grid-area: time; font-size: 12px; }
  .workbench__detail-btn {
    grid-area: action;
    justify-self: end;
    min-height: 36px;
    padding: 0 11px;
  }
}

html[data-portal-theme='porcelain'] .workbench__section-heading > a {color: color-mix(in srgb,var(--portal-accent),var(--portal-text) 22%);}

html[data-portal-theme='porcelain']:not([data-veqnix-app]) :is(.workbench__overview,.workbench__recent) {
  border: 1px solid var(--portal-border);
  border-radius: 20px;
  box-shadow: 0 4px 16px rgb(34 38 80 / 3%);
  background-color: var(--portal-surface);
}
@media(min-width: 780px) {
  html[data-portal-theme='porcelain']:not([data-veqnix-app]) :is(.workbench__overview,.workbench__recent) { padding: 22px 26px; }
}
</style>
