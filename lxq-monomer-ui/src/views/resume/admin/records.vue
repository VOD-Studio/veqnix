<template>
  <div ref="pageRoot" class="app-container resume-admin">
    <header class="page-heading">
      <h1>提交记录</h1>
      <p>按岗位、流程状态和最终等级查看投递结果</p>
    </header>
    <div class="panel" v-sliding-highlight="{ items: '.record' }">
      <form class="filter-bar" aria-label="提交记录筛选" @submit.prevent="searchRecords">
        <el-select v-model="filterPosition" aria-label="意向岗位" placeholder="意向岗位" clearable filterable allow-create default-first-option class="filter-select">
          <el-option v-for="p in positions" :key="p.id" :label="p.name" :value="p.name"/>
        </el-select>
        <el-select v-model="filterStatus" aria-label="流程状态" placeholder="流程状态" clearable class="filter-select">
          <el-option label="进行中" value="RUNNING"></el-option>
          <el-option label="等待人工处理" value="WAITING_HUMAN"></el-option>
          <el-option label="已通过" value="FINISHED_PASSED"></el-option>
          <el-option label="未通过" value="FINISHED_REJECTED"></el-option>
          <el-option label="流程异常" value="FAILED"></el-option>
        </el-select>
        <el-select v-model="filterGrade" aria-label="最终等级" placeholder="最终等级" clearable class="filter-grade">
          <el-option v-for="g in ['S','A','B','C','D']" :key="g" :label="g + ' 级'" :value="g"/>
        </el-select>
        <div class="filter-actions">
          <el-button type="primary" icon="Search" native-type="submit">查询</el-button>
          <el-button @click="resetFilter">重置</el-button>
        </div>
      </form>
      <div class="toolbar">
        <span v-if="!loading && !loadError" class="count">共 {{ total }} 条提交记录</span>
        <el-button plain icon="Refresh" :loading="loading" @click="loadRecords()">刷新</el-button>
      </div>
      <div v-if="loading" class="empty" role="status">正在加载提交记录…</div>
      <div v-else-if="loadError" class="empty" role="status">{{ loadError }} 可点击刷新重试。</div>
      <div v-else-if="records.length === 0" class="empty">没有符合当前条件的提交记录</div>
      <article v-for="r in visibleRecords" :key="r.candidateId" class="record">
        <div class="avatar" aria-hidden="true">{{ (r.name || '?')[0] }}</div>
        <div class="r-main">
          <div class="r-name">{{ r.name }}</div>
          <div v-if="r.phone || r.email" class="r-sub">{{ [r.phone, r.email].filter(Boolean).join(' · ') }}</div>
        </div>
        <div class="r-cell">
          <div class="r-label">意向岗位</div>
          <div class="r-value">{{ r.targetPosition || '—' }}</div>
        </div>
        <div class="r-cell">
          <div class="r-label">流程状态</div>
          <div class="r-value">
            <el-tag size="small" effect="light" :type="statusType(r.status)" round>{{ statusText(r.status) }}</el-tag>
          </div>
        </div>
        <div class="r-cell">
          <div class="r-label">最终评定</div>
          <div class="r-value">
            <template v-if="r.finalGrade"><span class="r-grade">{{ r.finalGrade }}</span> 级 · {{ r.finalScore }} 分</template>
            <template v-else>—</template>
          </div>
        </div>
        <div class="r-actions">
          <a v-if="r.flowId" class="detail-btn" :data-resume-flow="r.flowId"
             :href="router.resolve(boardLocation(r.flowId)).href" @click="goBoard(r.flowId, $event)"
             :aria-label="`查看 ${r.name || '该候选人'} 的详情`">查看详情</a>
          <span v-else class="r-sub">暂无流程</span>
          <button v-if="r.flowId" type="button" class="copy-btn" @click="copyFlowLink(r.flowId)"
                  :aria-label="`复制 ${r.name || '该候选人'} 的进度链接`">
            {{ copiedId === r.flowId ? '✓ 已复制' : '复制链接' }}
          </button>
        </div>
        <div class="r-extra">
          <span>{{ r.targetPosition || '—' }}</span>
          <el-tag size="small" effect="light" :type="statusType(r.status)" round>{{ statusText(r.status) }}</el-tag>
          <span v-if="r.finalGrade"><b class="r-grade">{{ r.finalGrade }}</b> 级 · {{ r.finalScore }} 分</span>
        </div>
      </article>
      <div v-if="!loading && !loadError && total > 0" class="pager">
        <el-pagination :current-page="page" :page-size="size" :total="total"
                       :page-sizes="[5, 10, 20, 50]" :pager-count="compact ? 5 : 7"
                       :layout="compact ? 'prev, pager, next' : 'total, sizes, prev, pager, next'"
                       background @current-change="setPage" @size-change="setSize"/>
      </div>
    </div>
  </div>
</template>

<script setup name="ResumeRecords">
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import feedback from '@/utils/feedback'
import { copyText } from '@/utils/clipboard'
import { useMediaQuery } from '@vueuse/core'
import { listAllPositions, listCandidateFlows } from '@/api/resume'
import { statusText, statusType } from './common'

const router = useRouter()
const route = useRoute()
const recordsPath = route.path
const pageRoot = ref(null)
const compact = useMediaQuery('(max-width: 650px)')

/** 岗位列表（筛选项数据源） */
const positions = ref([])
/** 提交记录 */
const records = ref([])
const total = ref(0)
const loading = ref(true)
const loadError = ref('')
const visibleRecords = computed(() => loading.value || loadError.value ? [] : records.value)
const page = ref(1)
const size = ref(10)
const filterPosition = ref('')
const filterStatus = ref('')
const filterGrade = ref('')
let loadId = 0
let pendingVisit = null

function boardLocation(flowId) {
  return { name: 'ResumeBoard', query: { flowId } }
}

function goBoard(flowId, event) {
  if (!flowId || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return
  event.preventDefault()
  const row = event.currentTarget
  history.replaceState({
    ...history.state,
    resumeRecordsVisit: { path: route.fullPath, flowId: String(flowId), top: row.getBoundingClientRect().top },
  }, '')
  router.push({ ...boardLocation(flowId), state: { resumeRecordsFrom: route.fullPath } })
}

function restoreRow() {
  const visit = pendingVisit
  const root = pageRoot.value
  if (!visit || route.fullPath !== visit.path || !root?.isConnected || loading.value || loadError.value) return
  const row = root.querySelector(`[data-resume-flow="${CSS.escape(visit.flowId)}"]`)
  if (!row) return
  pendingVisit = null
  const difference = row.getBoundingClientRect().top - visit.top
  const scroller = row.closest('.app-main')
  if (scroller && scroller.scrollHeight > scroller.clientHeight && getComputedStyle(scroller).overflowY === 'auto') {
    scroller.scrollBy({ top: difference, behavior: 'instant' })
  } else {
    window.scrollBy({ top: difference, behavior: 'instant' })
  }
  row.focus({ preventScroll: true })
}

/** 复制候选人进度页链接（候选人匿名可看，发给本人跟踪进度用） */
const copiedId = ref('')
let copyTimer = null
async function copyFlowLink(flowId) {
  const link = `${window.location.origin}/flow/${flowId}`
  if (!await copyText(link)) {
    feedback.error('未能复制进度链接，请重试')
    return
  }
  copiedId.value = flowId
  clearTimeout(copyTimer)
  copyTimer = setTimeout(() => { copiedId.value = '' }, 2000)
  feedback.success('进度链接已复制，可发给候选人')
}

async function loadPositions() {
  try { positions.value = await listAllPositions() } catch (e) { /* 拦截器已提示 */ }
}

async function loadRecords(visit = null) {
  const id = ++loadId
  loading.value = true
  loadError.value = ''
  try {
    const data = await listCandidateFlows({
      page: page.value,
      size: size.value,
      position: typeof route.query.position === 'string' ? route.query.position : undefined,
      status: typeof route.query.status === 'string' ? route.query.status : undefined,
      grade: typeof route.query.grade === 'string' ? route.query.grade : undefined
    })
    if (id !== loadId || route.path !== recordsPath) return
    const lastPage = Math.max(1, Math.ceil(data.total / size.value))
    if (page.value > lastPage) {
      setPage(lastPage)
      return
    }
    records.value = data.records
    total.value = data.total
  } catch (error) {
    if (id !== loadId) return
    loadError.value = error?.response?.status === 403 ? '当前账号无法查看提交记录。' : '提交记录暂时无法加载。'
  } finally {
    if (id === loadId) loading.value = false
  }
  if (visit?.path !== route.fullPath || id !== loadId || loadError.value) return
  pendingVisit = visit
  await nextTick()
  if (id === loadId) restoreRow()
}

function updateQuery(patch, reload = false) {
  const query = Object.fromEntries(Object.entries({ ...route.query, ...patch }).filter(([, value]) => value))
  const target = { path: recordsPath, query }
  if (router.resolve(target).fullPath !== route.fullPath) router.replace(target)
  else if (reload) loadRecords()
}

function searchRecords() {
  updateQuery({ page: undefined, position: filterPosition.value, status: filterStatus.value, grade: filterGrade.value }, true)
}

function setPage(next) {
  updateQuery({ page: next > 1 ? next : undefined })
}

function setSize(next) {
  updateQuery({ size: next === 10 ? undefined : next, page: undefined })
}

function resetFilter() {
  filterPosition.value = ''
  filterStatus.value = ''
  filterGrade.value = ''
  searchRecords()
}

watch(() => route.fullPath, () => {
  pendingVisit = null
  if (route.path !== recordsPath) {
    loadId += 1
    return
  }
  const query = route.query
  page.value = /^\d{1,6}$/.test(String(query.page)) ? Math.max(1, Number(query.page)) : 1
  size.value = [5, 10, 20, 50].includes(Number(query.size)) ? Number(query.size) : 10
  filterPosition.value = typeof query.position === 'string' ? query.position : ''
  filterStatus.value = typeof query.status === 'string' ? query.status : ''
  filterGrade.value = typeof query.grade === 'string' ? query.grade : ''
  loadRecords(history.state?.resumeRecordsVisit)
}, { immediate: true })

onMounted(() => {
  loadPositions()
  restoreRow()
})
onActivated(restoreRow)
onBeforeUnmount(() => { loadId += 1; clearTimeout(copyTimer) })
</script>

<style scoped>
.resume-admin {
  color: var(--el-text-color-primary);
}

.page-heading { margin: 0 0 16px; }
.page-heading h1 { margin: 0; font-size: 26px; }
.page-heading p { margin: 5px 0 0; color: var(--el-text-color-secondary); font-size: 13px; }

.panel {
  --sliding-highlight-background: var(--admin-hover);
  --sliding-highlight-radius: 6px;
  padding: 16px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
  background: var(--el-bg-color);
}

.filter-bar,
.filter-actions,
.toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.filter-bar { margin-bottom: 12px; }
.filter-select { width: 170px; }
.filter-grade { width: 130px; }
.filter-actions :deep(.el-button + .el-button) { margin-left: 0; }

.toolbar {
  min-height: 44px;
  justify-content: space-between;
  border-bottom: 1px solid var(--el-border-color-lighter);
  padding-bottom: 8px;
}

.count, .r-sub, .r-label { color: var(--el-text-color-secondary); font-size: 12px; }

.record {
  display: grid;
  grid-template-columns: 36px minmax(0, 1.4fr) minmax(90px, 1fr) minmax(82px, .75fr) minmax(65px, .7fr) auto;
  align-items: center;
  gap: 10px;
  min-height: 65px;
  padding: 8px 6px;
  border-bottom: 1px solid var(--el-border-color-lighter);
}

.avatar {
  display: grid;
  place-items: center;
  width: 34px;
  height: 34px;
  border-radius: 6px;
  font-size: 14px;
  font-weight: 650;
  color: var(--portal-accent, var(--el-color-primary));
  background: var(--portal-accent-soft, var(--el-color-primary-light-9));
}

.r-name { overflow-wrap: anywhere; font-size: 15px; font-weight: 650; }
.r-sub { margin-top: 2px; overflow-wrap: anywhere; }
.r-value { margin-top: 3px; overflow-wrap: anywhere; font-size: 13px; }
.r-grade { font-weight: 650; }
.r-actions { display: flex; align-items: center; gap: 7px; }

.detail-btn,
.copy-btn {
  display: inline-flex;
  align-items: center;
  min-height: 40px;
  padding: 0 7px;
  border: 0;
  border-radius: 5px;
  background: transparent;
  font-size: 13px;
  white-space: nowrap;
  cursor: pointer;
}

.detail-btn { color: var(--portal-accent, var(--el-color-primary)); }
.copy-btn { color: var(--el-text-color-secondary); }
.detail-btn:hover,
.copy-btn:hover {
  background: var(--portal-accent-soft, var(--el-color-primary-light-9));
  color: var(--portal-text, var(--el-color-primary));
}

.r-extra { display: none; }
.empty { padding: 40px 8px; text-align: center; color: var(--el-text-color-secondary); font-size: 14px; }
.pager { display: flex; justify-content: flex-end; margin-top: 12px; }

@media (max-width: 740px) {
  .resume-admin { padding: 12px; }
  .page-heading h1 { font-size: 23px; }
  .panel { padding: 10px; }
  .filter-select, .filter-grade { flex: 1 1 120px; min-width: 0; }
  .filter-bar :deep(.el-select__wrapper),
  .filter-actions :deep(.el-button) { min-height: 40px; }
  .pager { justify-content: center; }
  .record {
    grid-template-columns: 34px minmax(0, 1fr);
    grid-template-areas: 'avatar main' 'extra extra' 'actions actions';
    gap: 4px 8px;
    padding: 10px 6px 4px;
  }
  .avatar { grid-area: avatar; }
  .r-main { grid-area: main; }
  .r-extra {
    grid-area: extra;
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 6px 9px;
    margin-top: 4px;
    color: var(--el-text-color-secondary);
    font-size: 12px;
  }
  .r-cell { display: none; }
  .r-actions { grid-area: actions; }
  .detail-btn, .copy-btn { min-height: 44px; }
}
</style>
