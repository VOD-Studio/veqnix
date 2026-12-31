<template>
  <div class="hr-page candidates">
    <header class="candidates__header">
      <YunduArt v-if="yundu" class="yd-page-art" scene="crane" />
      <div>
        <h1>候选人</h1>
        <p>查看投递信息、筛选进度与评估结果</p>
      </div>
      <span v-if="!loading && !loadError" class="candidates__count">共 {{ total }} 位</span>
      <div v-if="cloudWeb" class="candidate-mode" role="group" aria-label="候选人展示方式">
        <button type="button" :aria-pressed="showBoard" @click="setView('board')">
          <AppIcon name="grid" :size="16" />看板
        </button>
        <button type="button" :aria-pressed="!showBoard" @click="setView('list')">
          <AppIcon name="menu" :size="16" />列表
        </button>
      </div>
    </header>

    <div class="candidates__controls">
      <nav class="candidates__filters" aria-label="候选人状态筛选"
           v-sliding-highlight="{ items: 'button', selected: 'button[aria-pressed=true]' }">
        <button v-for="tab in statusTabs" :key="tab.value" type="button"
                :aria-pressed="query.status === tab.value" @click="setStatus(tab.value)">
          {{ tab.label }}
        </button>
      </nav>

      <form class="candidates__extra-filters" aria-label="岗位与等级筛选" @submit.prevent="applyExtraFilters">
        <label>意向岗位<input v-model.trim="positionInput" type="search" data-search-field :placeholder="cloudWeb ? '岗位名称' : '输入岗位名称'" /></label>
        <label>最终等级
          <select v-model="gradeInput">
            <option value="">全部等级</option>
            <option v-for="grade in grades" :key="grade" :value="grade">{{ grade }} 级</option>
          </select>
        </label>
        <AppButton type="primary" native-type="submit">应用筛选</AppButton>
        <AppButton v-if="hasFilter" type="plain" @click="clearAll">重置</AppButton>
      </form>
    </div>

    <div v-if="keyword" class="candidates__keyword">
      <span>“{{ keyword }}”在当前筛选返回的最近 100 条内匹配姓名、手机号、邮箱和岗位。</span>
      <button type="button" @click="clearKeyword">清除搜索</button>
    </div>

    <div v-if="loading" class="candidates__loading" aria-busy="true" aria-label="候选人加载中">
      <SkeletonBlock v-for="n in 5" :key="n" height="62px" />
    </div>

    <EmptyState v-else-if="loadError" title="候选人列表暂时无法加载" :description="loadError">
      <template #action><AppButton @click="load()">重新加载</AppButton></template>
    </EmptyState>

    <EmptyState
      v-else-if="!rows.length"
      :title="hasFilter ? '没有符合条件的候选人' : '暂无候选人'"
      :description="hasFilter ? '调整筛选条件后再试。' : '收到新投递后，候选人会显示在这里。'"
    >
      <template v-if="hasFilter" #action>
        <AppButton plain @click="clearAll">重置筛选</AppButton>
      </template>
    </EmptyState>

    <section v-else-if="showBoard" aria-label="候选人看板">
      <p v-if="total > query.size" class="candidate-scope">按本页 {{ rows.length }} 位候选人的筛选状态分组</p>
      <div class="candidate-board" :class="{ 'is-filtered': query.status }">
        <section v-for="lane in lanes" :key="lane.value" :class="['candidate-lane', statusClass(lane.value)]"
                 :aria-label="lane.label">
          <h2>
            <AppIcon :name="lane.icon" :size="19" />{{ lane.label }}
            <span>{{ lane.rows.length }}</span>
          </h2>
          <p v-if="!lane.rows.length" class="candidate-lane__empty">本页暂无候选人</p>
          <article v-for="row in lane.rows" :key="row.flowId || row.candidateId" class="candidate-card">
            <div class="candidates__person">
              <AppAvatar :name="row.name" :src="row.avatarUrl || row.avatar" :size="43" />
              <div>
                <router-link v-if="row.flowId" class="candidates__name" :data-candidate-flow="row.flowId"
                             :to="{ name: 'FlowResult', params: { id: row.flowId } }"
                             @click="rememberVisit(row, $event)">
                  {{ row.name || '未命名候选人' }}
                </router-link>
                <button v-else type="button" class="candidates__name" @click="openCandidateDetail(row, $event)">
                  {{ row.name || '未命名候选人' }}
                </button>
                <p class="candidates__position">{{ row.targetPosition || '未填写意向岗位' }}</p>
              </div>
            </div>
            <div class="candidate-card__summary">
              <span>{{ stageLabel(row) }}</span>
              <small v-if="row.finalScore != null">{{ row.finalScore }} 分</small>
              <button v-if="row.flowId" type="button" :aria-label="`复制 ${row.name || '该候选人'} 的投递进度链接`"
                      title="复制投递进度链接" @click="copyFlowLink(row)">
                <AppIcon :name="copiedId === row.flowId ? 'check' : 'copy'" :size="16" />
              </button>
            </div>
            <footer>
              <time :title="formatDate(row.createdAt)">{{ formatDate(row.createdAt).slice(5) || '时间待确认' }}</time>
              <button type="button" :aria-label="`查看 ${row.name || '该候选人'} 详情`" @click="openCandidateDetail(row, $event)">
                查看档案 <AppIcon name="chevron-right" :size="14" />
              </button>
            </footer>
          </article>
        </section>
      </div>
    </section>

    <section v-else class="candidates__results" aria-label="候选人列表">
      <div class="candidates__columns" aria-hidden="true">
        <span>候选人</span><span>筛选状态</span><span>评估结果</span><span>投递时间</span><span>操作</span>
      </div>
      <ul class="candidates__list" v-sliding-highlight="{ items: '.candidates__row' }">
        <li v-for="row in rows" :key="row.candidateId"
            class="candidates__row"
            tabindex="0"
            @click="onRowClick(row, $event)"
            @keydown.enter.self.prevent="openCandidateDetail(row, $event)">
          <div class="candidates__person">
            <AppAvatar :name="row.name" :src="row.avatarUrl || row.avatar" :size="38" />
            <div>
              <router-link v-if="row.flowId" class="candidates__name" :data-candidate-flow="row.flowId"
                           :to="{ name: 'FlowResult', params: { id: row.flowId } }"
                           @click.stop="rememberVisit(row, $event)">
                {{ row.name || '未命名候选人' }}
              </router-link>
              <button v-else type="button" class="candidates__name candidates__name-btn" @click.stop="openCandidateDetail(row, $event)">
                {{ row.name || '未命名候选人' }}
              </button>
              <p class="candidates__position">{{ row.targetPosition || '未填写意向岗位' }}</p>
            </div>
          </div>
          <div class="candidates__state">
            <span class="hr-status" :class="statusClass(row.status)">{{ shortStatus(row.status) }}</span>
          </div>
          <div class="candidates__result">
            <strong v-if="row.finalGrade">{{ row.finalGrade }} 级</strong>
            <span v-if="row.finalScore != null">{{ row.finalScore }} 分</span>
            <span v-else-if="!row.finalGrade" class="candidates__muted">待评估</span>
          </div>
          <time class="candidates__date">{{ formatDate(row.createdAt) }}</time>
          <div class="candidates__actions">
            <button type="button" class="candidates__detail-link"
                    :aria-label="`查看 ${row.name || '该候选人'} 详情`"
                    @click.stop="openCandidateDetail(row, $event)">
              <AppIcon name="eye" :size="14" />
              查看详情
            </button>
            <button v-if="row.flowId" type="button" class="candidates__copy-link"
                    :aria-label="`复制 ${row.name || '该候选人'} 的投递进度链接`" @click.stop="copyFlowLink(row)">
              <AppIcon name="copy" :size="14" />
              {{ copiedId === row.flowId ? '已复制' : '进度链接' }}
            </button>
          </div>
        </li>
      </ul>
    </section>

    <nav v-if="!loading && !loadError && total > query.size" class="candidates__pager" aria-label="候选人分页">
      <AppButton type="plain" :disabled="query.page <= 1" @click="updateQuery({ page: query.page - 1 })">← 上一页</AppButton>
      <span>第 {{ query.page }} 页 / 共 {{ Math.ceil(total / query.size) }} 页</span>
      <AppButton type="plain" :disabled="query.page * query.size >= total" @click="updateQuery({ page: query.page + 1 })">下一页 →</AppButton>
    </nav>

    <CandidateDetailModal v-model="detailOpen" :candidate-id="detailCandidateId" />
  </div>
</template>

<script setup>
import { useYundu } from '@/screen/shared/theme/yundu'
import YunduArt from '@/screen/widgets/ink/YunduArt.vue'

const yundu = useYundu()

import feedback from '@/utils/feedback'
import { copyText } from '@/utils/clipboard'
import { computed, nextTick, onBeforeUnmount, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { fetchCandidateFlows } from '@/screen/entities/candidate/api'
import { FLOW_NODES, FLOW_REVIEW_STATUS_TEXT } from '@/screen/entities/flow/nodes'
import { useThemeStore } from '@/screen/app/store/theme'
import { inApp } from '@/screen/shared/native'
import { readStorage, writeStorage } from '@/screen/shared/theme/appearance'
import { formatDate } from '@/screen/shared/utils/formatDate'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import AppAvatar from '@/screen/shared/ui/AppAvatar.vue'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import EmptyState from '@/screen/shared/ui/EmptyState.vue'
import SkeletonBlock from '@/screen/shared/ui/SkeletonBlock.vue'
import CandidateDetailModal from './CandidateDetailModal.vue'

const statusTabs = [
  { value: '', label: '全部' },
  { value: 'RUNNING', label: '筛选进行中', icon: 'clock' },
  { value: 'WAITING_HUMAN', label: '待人工处理', icon: 'user' },
  { value: 'FINISHED_PASSED', label: '已通过', icon: 'check-circle' },
  { value: 'FINISHED_REJECTED', label: '未通过', icon: 'file' }
]
const grades = ['S', 'A', 'B', 'C', 'D']

const route = useRoute()
const router = useRouter()
const rows = ref([])
const total = ref(0)
const loading = ref(true)
const loadError = ref('')
const keyword = ref('')
const positionInput = ref('')
const gradeInput = ref('')
const detailOpen = ref(false)
const detailCandidateId = ref(null)
const query = reactive({ page: 1, size: 12, status: '', position: '', grade: '' })
let requestId = 0

const hasFilter = computed(() => Boolean(query.status || query.position || query.grade || keyword.value))
const theme = useThemeStore()
const cloudWeb = computed(() => !inApp && theme.isCloud)
const viewKey = 'lxq-hr-candidates-view'
const displayMode = ref(!inApp && readStorage(viewKey) === 'list' ? 'list' : 'board')
const showBoard = computed(() => cloudWeb.value && displayMode.value === 'board')

function setView(mode) {
  displayMode.value = mode
  writeStorage(viewKey, mode)
}

// Keep every returned record, including failed flows and statuses introduced by a newer API.
const lanes = computed(() => {
  const columns = new Map(statusTabs.slice(1).filter(tab => !query.status || tab.value === query.status)
    .map(tab => [tab.value, { ...tab, rows: [] }]))
  for (const row of rows.value) {
    if (!columns.has(row.status)) {
      columns.set(row.status, { value: row.status, label: shortStatus(row.status), icon: 'warning', rows: [] })
    }
    columns.get(row.status).rows.push(row)
  }
  return [...columns.values()]
})

function stageLabel(row) {
  if (row.finalGrade) return row.finalGrade + ' 级'
  return FLOW_NODES.find(node => node.key === row.currentNode)?.name || shortStatus(row.status)
}

function shortStatus(status) {
  return FLOW_REVIEW_STATUS_TEXT[status] || status || '待处理'
}

function statusClass(status) {
  const classes = {
    RUNNING: 'is-running',
    WAITING_HUMAN: 'is-waiting',
    FINISHED_PASSED: 'is-passed',
    FINISHED_REJECTED: 'is-rejected',
    FAILED: 'is-failed'
  }
  return classes[status] || ''
}

function setStatus(value) {
  if (query.status === value) return
  updateQuery({ status: value, page: 1 })
}

function applyExtraFilters() {
  updateQuery({ position: positionInput.value, grade: gradeInput.value, page: 1 })
}

function clearKeyword() {
  updateQuery({ kw: '', page: 1 })
}

function clearAll() {
  updateQuery({ kw: '', status: '', position: '', grade: '', page: 1 })
}

function updateQuery(patch) {
  const next = { ...route.query, ...patch }
  const target = {
    name: 'CandidateManage',
    query: Object.fromEntries(Object.entries(next).filter(([key, value]) => value && (key !== 'page' || Number(value) > 1)))
  }
  if (router.resolve(target).fullPath === route.fullPath) load()
  else router.replace(target)
}

// 复制候选人进度链接（候选人本人打开即进入筛选旅程，等待其操作的节点可直接处理）
const copiedId = ref(null)
let copiedTimer = null
async function copyFlowLink(row) {
  if (!row.flowId) return
  const link = `${window.location.origin}/flow/${row.flowId}`
  const copied = await copyText(link)
  if (copied) feedback.success('已复制投递进度链接。')
  else feedback.error('未能复制进度链接，请重试。')
  copiedId.value = copied ? row.flowId : null
  clearTimeout(copiedTimer)
  copiedTimer = setTimeout(() => { copiedId.value = null }, 2000)
}

function rememberVisit(row, event) {
  if (event && (event.metaKey || event.ctrlKey || event.shiftKey || event.altKey || (event.button != null && event.button !== 0))) return
  const id = String(row.flowId)
  const top = event?.currentTarget?.getBoundingClientRect ? event.currentTarget.getBoundingClientRect().top : 0
  history.replaceState({
    ...history.state,
    hrCandidateVisit: {
      path: route.fullPath,
      id,
      top,
      scrollTop: window.scrollY
    },
  }, '')
}

function onRowClick(row, event) {
  if (event?.target?.closest?.('a, button')) return
  openCandidateDetail(row, event)
}

function openCandidateDetail(row, event) {
  if (row?.flowId) {
    rememberVisit(row, event)
    router.push({ name: 'FlowResult', params: { id: row.flowId } })
    return
  }
  if (row?.candidateId) {
    detailCandidateId.value = row.candidateId
    detailOpen.value = true
  }
}

function findCandidate(id) {
  return document.querySelector(`[data-candidate-flow="${CSS.escape(id)}"]`)
}

async function load(visit = null) {
  const request = ++requestId
  const value = keyword.value.toLowerCase()
  const { page, size, status, position, grade } = query
  loading.value = true
  loadError.value = ''
  try {
    const response = await fetchCandidateFlows({
      page: value ? 1 : page,
      size: value ? 100 : size,
      status: status || undefined,
      position: position || undefined,
      grade: grade || undefined
    })
    if (request !== requestId) return
    let list = response.records || response.rows || response.list || []
    if (value) {
      list = list.filter((row) =>
        [row.name, row.targetPosition, row.email, row.phone]
          .some((field) => String(field || '').toLowerCase().includes(value))
      )
    }
    total.value = value ? list.length : (response.total ?? response.count ?? list.length)
    const lastPage = Math.max(1, Math.ceil(total.value / size))
    if (page > lastPage) {
      updateQuery({ page: lastPage })
      return
    }
    rows.value = value ? list.slice((page - 1) * size, page * size) : list
  } catch (error) {
    if (request !== requestId) return
    rows.value = []
    total.value = 0
    loadError.value = error?.code === 403 ? '当前账号没有查看该列表的权限。' : '请检查连接后重试。'
  } finally {
    if (request === requestId) loading.value = false
  }
  if (visit?.path !== route.fullPath || request !== requestId) return
  await nextTick()
  if (request !== requestId) return
  const element = findCandidate(visit.id)
  if (showBoard.value) element?.scrollIntoView({ block: 'nearest', inline: 'nearest', behavior: 'instant' })
  window.scrollTo({ top: element ? window.scrollY + element.getBoundingClientRect().top - visit.top : visit.scrollTop, behavior: 'instant' })
  element?.focus({ preventScroll: true })
}

watch(() => route.fullPath, () => {
  if (route.name !== 'CandidateManage') return
  const { kw, page, status, position, grade } = route.query
  keyword.value = typeof kw === 'string' ? kw : ''
  query.page = /^\d{1,6}$/.test(String(page)) ? Math.max(1, Number(page)) : 1
  query.status = statusTabs.some((tab) => tab.value === status) ? status : ''
  query.position = typeof position === 'string' ? position : ''
  query.grade = grades.includes(grade) ? grade : ''
  positionInput.value = query.position
  gradeInput.value = query.grade
  load(history.state?.hrCandidateVisit)
}, { immediate: true })

onBeforeUnmount(() => {
  requestId += 1
  clearTimeout(copiedTimer)
})
</script>

<style scoped>
.candidates {
  max-width: 1160px;
  font-family: var(--hr-font-sans);
}

.candidates__header {
  display: flex;
  align-items: end;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 6px 16px;
  margin-bottom: 20px;
}

.candidates__header h1 {
  color: var(--hr-ink);
  font-family: var(--hr-font-serif);
  font-size: clamp(29px, 4.1vw, 44px);
  font-weight: 650;
  line-height: 1.2;
  letter-spacing: -.035em;
}

.candidates__header p,
.candidates__count,
.candidates__muted,
.candidates__position,
.candidates__date {
  color: var(--hr-muted);
  font-size: 13px;
}

.candidates__header p { margin: 6px 0 0; }

.candidates__controls {
  margin-bottom: 16px;
  border-top: 1px solid var(--hr-line);
  border-bottom: 1px solid var(--hr-line);
}

.candidates__filters,
.candidates__extra-filters {
  display: flex;
  flex-wrap: wrap;
  align-items: end;
  gap: 6px 10px;
}

.candidates__filters {
  --sliding-highlight-background: var(--screen-bg-hover);
  --sliding-highlight-radius: 999px;
  --sliding-selected-background: var(--hr-accent-soft);
  --sliding-selected-radius: var(--sliding-highlight-radius);
  --sliding-selected-shadow: inset 0 0 0 1px var(--hr-line);
  padding: 8px 0 0;
}

.candidates__filters button {
  min-height: 40px;
  padding: 0 10px;
  border: 1px solid transparent;
  border-radius: 999px;
  color: var(--hr-muted);
  font-size: 13px;
}

.candidates__filters button[aria-pressed='true'] {
  color: var(--hr-ink);
  font-weight: 650;
}

.candidates__filters button:hover { color: var(--hr-ink); }

.candidates__extra-filters { padding: 10px 0 12px; }

.candidates__extra-filters label {
  display: grid;
  gap: 4px;
  max-width: 100%;
  color: var(--hr-ink);
  font-size: 12px;
}

.candidates__extra-filters input,
.candidates__extra-filters select {
  min-width: 0;
  min-height: 42px;
  max-width: 100%;
  padding: 0 10px;
  border: 1px solid transparent;
  border-radius: 9px;
  background: var(--screen-bg-soft);
  color: var(--hr-ink);
}

.candidates__extra-filters input[type='search']:focus { border-color: var(--hr-accent); }

.candidates__keyword {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px 12px;
  padding: 5px 10px;
  margin-bottom: 12px;
  border-left: 2px solid var(--hr-accent);
  background: var(--hr-accent-soft);
  color: var(--hr-ink);
  font-size: 12px;
}

.candidates__keyword span { overflow-wrap: anywhere; }
.candidates__keyword button {
  min-height: 34px;
  flex: none;
  color: var(--hr-accent);
  text-decoration: underline;
  text-underline-offset: 3px;
}

.candidates__loading { display: grid; gap: 8px; }

.candidates__results {
  border-bottom: 1px solid var(--hr-line);
}

.candidates__columns,
.candidates__row {
  display: grid;
  grid-template-columns: minmax(0, 2fr) minmax(92px, .95fr) minmax(82px, .75fr) minmax(85px, .85fr) 188px;
  align-items: center;
  gap: 12px;
  padding: 9px 14px;
}

.candidates__columns {
  min-height: 38px;
  color: var(--hr-muted);
  font-size: 12px;
  font-weight: 600;
}

.candidates__row {
  min-height: 64px;
  border-top: 1px solid var(--hr-line);
  cursor: pointer;
}

.candidates__list { --sliding-highlight-background: var(--screen-bg-hover, var(--screen-bg-soft)); }

.candidates__person,
.candidates__result {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}

.candidates__person > div { min-width: 0; }

.candidates__name {
  color: var(--hr-ink);
  font-size: 15px;
  font-weight: 650;
  overflow-wrap: anywhere;
}

a.candidates__name:hover { text-decoration: underline; text-underline-offset: 4px; }

.candidates__position {
  min-width: 0;
  overflow-wrap: anywhere;
}

.candidates__state { min-width: 0; }
.candidates__result { flex-wrap: wrap; color: var(--hr-ink); font-size: 13px; }

.candidates__name-btn {
  padding: 0;
  text-align: left;
  background: transparent;
  border: 0;
  cursor: pointer;
}
.candidates__name-btn:hover { text-decoration: underline; text-underline-offset: 4px; }

.candidates__actions {
  display: inline-flex;
  align-items: center;
  justify-content: flex-start;
  gap: 6px;
  flex-wrap: nowrap;
}

.candidates__detail-link,
.candidates__copy-link {
  display: inline-flex;
  justify-content: center;
  align-items: center;
  gap: 4px;
  min-height: 36px;
  padding: 2px 8px;
  border-radius: 6px;
  font-size: 13px;
  white-space: nowrap;
}

.candidates__detail-link {
  color: var(--hr-ink);
  border: 1px solid var(--hr-line);
  background: var(--hr-card);
}

.candidates__detail-link:hover {
  color: var(--hr-accent);
  border-color: var(--hr-accent);
  background: var(--hr-accent-soft);
}

.candidates__copy-link {
  color: var(--hr-accent);
}

.candidates__copy-link:hover { background: var(--hr-accent-soft); }

.candidates__pager {
  display: flex;
  justify-content: center;
  align-items: center;
  gap: 12px;
  margin-top: 18px;
  color: var(--hr-muted);
  font-size: 12px;
}

html[data-portal-theme='tech'] .candidates__filters {
  --sliding-selected-shadow: inset 0 0 0 1px color-mix(in srgb, var(--hr-accent) 38%, var(--hr-line));
}
html[data-portal-theme='tech'] .candidates__filters button[aria-pressed='true'] { color: var(--hr-accent); }

html[data-portal-theme='tech'] .candidates__columns {
  color: var(--hr-accent);
  background: color-mix(in srgb, var(--hr-accent) 7%, var(--hr-bg));
}

@media (prefers-reduced-motion: no-preference) {
  .candidates__filters button,
  .candidates__copy-link { transition: color 140ms ease, background-color 140ms ease, border-color 140ms ease; }

  .candidates__person :deep(.app-avatar) { transition: scale 230ms var(--screen-ease), box-shadow 230ms ease; }
  .candidates__person:has(a:is(:hover,:focus-visible)) :deep(.app-avatar) {
    scale: 1.08;
    box-shadow: 0 0 0 2px var(--hr-bg), 0 0 0 3px var(--hr-accent);
  }
}

@media (max-width: 767px) {
  .candidates__header { margin-bottom: 14px; }
  .candidates__columns { display: none; }
  .candidates__filters { gap: 0 4px; }
  .candidates__filters button { min-height: 44px; padding-inline: 8px; }
  .candidates__extra-filters label:first-child { flex: 1; min-width: min(45%, 165px); }
  .candidates__extra-filters input,
  .candidates__extra-filters select { min-height: 44px; font-size: 16px; }

  .candidates__row {
    grid-template-columns: minmax(0, 1fr) auto;
    grid-template-areas: 'person state' 'date result' 'copy copy';
    gap: 3px 8px;
    padding: 10px 12px;
  }

  .candidates__row:first-child { border-top: 0; }
  .candidates__person { grid-area: person; }
  .candidates__state { grid-area: state; }
  .candidates__result { grid-area: result; justify-content: flex-end; }
  .candidates__date { grid-area: date; padding-top: 4px; }
  .candidates__actions {
    grid-area: copy;
    display: flex;
    width: 100%;
    gap: 8px;
    margin-top: 8px;
    padding-top: 8px;
    border-top: 1px dashed var(--hr-line);
  }
  .candidates__detail-link,
  .candidates__copy-link {
    flex: 1 1 0;
    min-height: 40px;
    border-radius: 8px;
  }
  .candidates__copy-link {
    border: 1px solid color-mix(in srgb, var(--hr-accent) 28%, var(--hr-line));
    background: var(--hr-accent-soft);
  }
  .candidates__pager { gap: 6px; }
  .candidates__pager :deep(button) { padding-inline: 8px; }
}

html[data-portal-theme='porcelain']:not([data-veqnix-app]) :is(.candidates__controls,.candidates__results) {
  border: 1px solid var(--portal-border);
  border-radius: 20px;
  box-shadow: 0 4px 16px rgb(34 38 80 / 3%);
  background-color: var(--portal-surface);
}
@media(min-width: 780px) {
  html[data-portal-theme='porcelain']:not([data-veqnix-app]) :is(.candidates__controls,.candidates__results) { padding: 22px 26px; }
}
</style>
