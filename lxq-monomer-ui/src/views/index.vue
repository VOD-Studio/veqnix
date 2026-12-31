<template>
  <Teleport v-if="route.name === 'Index'" defer to="#admin-overview-heading">
    <div class="overview-heading">
      <h1>概览</h1>
      <span class="overview-time" role="status">
        <time v-if="updatedAt" :datetime="updatedAt.toISOString()">{{ stamp.format(updatedAt) }} 更新</time>
        <template v-else>{{ busy ? '正在更新' : '概览待更新' }}</template>
      </span>
      <button type="button" class="overview-icon-button" title="刷新概览" aria-label="刷新概览"
              :aria-disabled="busy" @click="refresh">
        <el-icon aria-hidden="true" :class="{ 'is-loading': busy }"><RefreshRight /></el-icon>
      </button>
    </div>
  </Teleport>

  <div class="admin-overview">
    <div class="overview-content">
      <template v-if="yundu">
        <section class="yd-admin-welcome" aria-label="工作台">
          <YunduAdminScene />
          <RouterLink to="/admin/user/profile" aria-label="后台个人中心">
            <YunduAvatar :src="user.avatar" :name="user.nickName || user.name" :size="68" />
          </RouterLink>
          <div>
            <p>{{ greeting }}，{{ user.nickName || user.name }}</p>
            <time :datetime="today">{{ dayLabel }}</time>
          </div>
        </section>
        <nav v-if="shortcuts.length" class="yd-admin-shortcuts" aria-label="常用功能">
          <RouterLink v-for="item in shortcuts" :key="item.path" :to="item.path">
            <YunduArt :mark="item.mark" />{{ item.title }}
          </RouterLink>
        </nav>
      </template>
      <section class="overview-metrics" aria-label="核心指标">
        <article v-for="(metric, index) in metrics" :key="metric.label" class="overview-card overview-metric">
          <YunduArt v-if="yundu" :scene="['mountain', 'crane', 'books'][index % 3]" class="yd-admin-metric-art" />
          <header class="overview-card-heading">
            <el-icon aria-hidden="true"><component :is="metric.icon" /></el-icon>
            <h2><RouterLink v-if="metric.link" :to="metric.link">{{ metric.label }}</RouterLink><template v-else>{{ metric.label }}</template></h2>
          </header>
          <div class="overview-reading">
            <strong><OverviewNumber v-if="metric.value !== null" :value="metric.value" :formatter="format" /><template v-else>—</template></strong>
            <span class="overview-badge" :data-tone="metric.badge.tone">{{ metric.badge.label }}</span>
          </div>
          <div class="overview-metric-foot">
            <div class="overview-split overview-meta">
              <span>{{ metric.before }}</span><span>{{ metric.after }}</span>
            </div>
            <div class="overview-segments" aria-hidden="true">
              <i v-for="segment in 20" :key="segment" :data-filled="segment <= metric.filled"></i>
            </div>
          </div>
        </article>
      </section>

      <section class="overview-analysis" aria-label="活动分析">
        <article class="overview-card overview-trend">
          <header class="overview-card-heading">
            <el-icon aria-hidden="true"><DataAnalysis /></el-icon>
            <h2>活动趋势</h2>
            <div class="overview-range" role="group" aria-label="趋势时间范围"
                 v-sliding-highlight="{ items: 'button', active: 'button[aria-pressed=true]', pointer: false }">
              <button v-for="range in [7, 30]" :key="range" type="button" :aria-pressed="range === chartRange"
                      @click="chartRange = range">{{ range }} 天</button>
            </div>
          </header>
          <p class="overview-caption">{{ activityCaption }}</p>
          <dl class="overview-trend-stats">
            <div v-for="item in rollups" :key="item.label">
              <dt>{{ item.label }}</dt>
              <dd><strong>{{ format(item.value) }}</strong><span :data-tone="item.badge.tone">{{ item.badge.label }}</span></dd>
            </div>
          </dl>
          <ActivityTimeline :days="chartDays" :series="activitySeries">
            <span v-if="peak && peak.count > 0">调用峰值 {{ peak.day.slice(5) }} · {{ format(peak.count) }} 次</span>
            <span v-else-if="sources.calls.value">此区间暂无 AI 调用</span>
            <span v-else>AI 调用 · {{ stateLabel(sources.calls) }}</span>
            <span v-if="callCount !== null" class="overview-end">近 {{ chartRange }} 天共 {{ format(callCount) }} 次调用</span>
          </ActivityTimeline>
        </article>

        <article class="overview-card overview-distribution">
          <header class="overview-card-heading">
            <el-icon aria-hidden="true"><PieChart /></el-icon>
            <h2><RouterLink v-if="links.ai" :to="links.ai">调用分布</RouterLink><template v-else>调用分布</template></h2>
            <span class="overview-meta overview-end">累计 · 前 {{ rankingLimit }} 位</span>
          </header>
          <p v-if="sources.ranking.value && sources.ranking.status === 'error'" class="overview-caption" role="status">刷新失败 · 显示上次结果</p>
          <CallDistribution :rows="sources.ranking.value" :description="stateLabel(sources.ranking, '暂无调用记录')" />
        </article>
      </section>

      <section class="overview-operations" aria-label="待办与运行">
        <article class="overview-card overview-small-card">
          <header class="overview-card-heading">
            <el-icon aria-hidden="true"><Files /></el-icon><h2>待处理</h2>
            <span class="overview-meta overview-end" v-if="queueTotal !== null">{{ format(queueTotal) }} 项</span>
          </header>
          <ul class="overview-queue">
            <li v-for="item in queues" :key="item.label">
              <div class="overview-queue-row">
                <el-icon aria-hidden="true"><component :is="item.icon" /></el-icon>
                <RouterLink v-if="item.path" :to="item.path">{{ item.label }}</RouterLink><span v-else>{{ item.label }}</span>
                <span class="overview-end" :title="stateLabel(item.source)">{{ format(item.count) }}</span>
              </div>
              <div class="overview-queue-track" aria-hidden="true"><i :style="{ width: ratio(item.count, Math.max(1, queueTotal ?? 0)) + '%' }"></i></div>
            </li>
          </ul>
          <footer class="overview-panel-footer">
            <span>{{ queueStatus }}</span>
            <RouterLink v-if="queueLink" :to="queueLink">去处理 <el-icon aria-hidden="true"><Right /></el-icon></RouterLink>
          </footer>
        </article>

        <article class="overview-card overview-small-card">
          <header class="overview-card-heading">
            <el-icon aria-hidden="true"><Clock /></el-icon><h2>公告日历</h2>
            <span class="overview-meta overview-end">最近 5 条</span>
          </header>
          <div ref="calendar" class="overview-calendar" role="group" aria-label="选择公告日期"
               v-sliding-highlight="{ items: 'button', selected: 'button[aria-pressed=true]' }">
            <button v-for="(day, index) in week" :key="day" type="button" :data-has-notice="hasNotice(day)"
                    :aria-current="day === today ? 'date' : undefined" :aria-pressed="selectedDate === day"
                    :aria-label="`${day}${hasNotice(day) ? '，有公告' : ''}`" :tabindex="focusedDate === day ? 0 : -1"
                    @click="selectDate(day)" @keydown="moveCalendarFocus($event, index)">
              <span>{{ day === today ? '今天' : weekdays[index] }}</span>
              <strong>{{ Number(day.slice(-2)) }}</strong>
            </button>
          </div>
          <ul v-if="dayNotices.length" class="overview-notices" aria-label="所选日期公告">
            <li v-for="notice in dayNotices" :key="notice.noticeId">
              <button type="button" :title="notice.noticeTitle" @click="openNotice(notice.noticeId, $event)">{{ notice.noticeTitle }}</button>
            </li>
          </ul>
          <p v-else class="overview-caption" role="status">
            {{ stateLabel(sources.notices, selectedDate ? '最近公告中，这天暂无记录' : '最近公告中，本周暂无记录') }}
          </p>
          <RouterLink v-if="links.notices" :to="links.notices" class="overview-calendar-link">查看全部公告</RouterLink>
        </article>

        <article class="overview-card overview-small-card">
          <header class="overview-card-heading">
            <el-icon aria-hidden="true"><TrendCharts /></el-icon><h2>近 7 天</h2>
            <span class="overview-meta overview-end">每日 AI 调用</span>
          </header>
          <div class="overview-reading overview-reading--small">
            <strong>{{ format(weekCalls) }}</strong><span class="overview-badge" :data-tone="weekChange.tone">{{ weekChange.label }}</span>
          </div>
          <ul v-if="callDays" class="overview-week-bars" aria-label="近七天每日 AI 调用">
            <li v-for="day in weekBarValues" :key="day.date" :aria-label="day.label" :title="day.label">
              <div><span>{{ format(day.count) }}</span><i :style="{ height: day.share + '%' }"></i></div>
              <time :datetime="day.date">{{ day.date === today ? '今天' : Number(day.date.slice(-2)) }}</time>
            </li>
          </ul>
          <p v-else class="overview-caption" role="status">{{ stateLabel(sources.calls) }}</p>
        </article>

        <article class="overview-card overview-small-card">
          <header class="overview-card-heading">
            <el-icon aria-hidden="true"><Monitor /></el-icon><h2>系统</h2>
            <span class="overview-badge overview-end" :data-tone="sources.system.status === 'ready' ? 'up' : undefined">
              {{ stateLabel(sources.system, '服务可达') }}
            </span>
          </header>
          <div class="overview-reading overview-reading--small">
            <strong>{{ format(cpu) }}<small v-if="cpu !== null">%</small></strong>
            <span v-if="system?.cpu?.cpuNum != null" class="overview-badge">{{ system.cpu.cpuNum }} 逻辑核</span>
          </div>
          <p class="overview-caption">CPU 使用率</p>
          <div class="overview-resource-rows">
            <div v-for="resource in resources" :key="resource.label">
              <div class="overview-split overview-meta"><span>{{ resource.label }}</span><span>{{ format(resource.usage) }}{{ resource.usage === null ? '' : '%' }}</span></div>
              <div class="overview-queue-track" aria-hidden="true"><i :style="{ width: ratio(resource.usage, 100) + '%' }"></i></div>
            </div>
          </div>
          <footer v-if="links.system || system?.sys?.osName" class="overview-panel-footer">
            <span>{{ system?.sys?.osName }}</span><RouterLink v-if="links.system" :to="links.system">服务监控 <el-icon aria-hidden="true"><Right /></el-icon></RouterLink>
          </footer>
        </article>
      </section>
    </div>
    <NoticeDetail ref="noticeDetail" @closed="restoreNoticeFocus" />
  </div>
</template>

<script setup name="Index">
import { useYundu } from '@/screen/shared/theme/yundu'
import YunduAvatar from '@/layout/components/YunduAvatar.vue'
import useUserStore from '@/store/modules/user'
import YunduArt from '@/screen/widgets/ink/YunduArt.vue'
import YunduAdminScene from '@/layout/components/YunduAdminScene.vue'
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Clock, Connection, DataAnalysis, Document, Files, Monitor, PieChart, RefreshRight, Right, Timer, TrendCharts } from '@element-plus/icons-vue'
import { collectMenuItems } from '@/components/HeaderSearch/menuItems'
import OverviewNumber from '@/components/OverviewNumber/index.vue'
import NoticeDetail from '@/layout/components/HeaderNotice/DetailView.vue'
import auth from '@/plugins/auth'
import usePermissionStore from '@/store/modules/permission'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import ActivityTimeline from './admin-overview/ActivityTimeline.vue'
import CallDistribution from './admin-overview/CallDistribution.vue'
import { addDays, auditLimit, numeric, previousDays, rankingLimit, stamp, useOverviewData, weekStartingWith } from './admin-overview/data'

const route = useRoute()
const router = useRouter()
const yundu = useYundu()
const user = useUserStore()
const permissions = usePermissionStore()
const { sources, busy, today, updatedAt, refresh } = useOverviewData()
const chartRange = ref(30)
const noticeDetail = ref(null)
const calendar = ref(null)
const selectedDate = ref(today.value)
const focusedDate = ref(today.value)
const weekdays = ['一', '二', '三', '四', '五', '六', '日']
const countFormat = new Intl.NumberFormat('zh-CN', { maximumFractionDigits: 1 })
const percentFormat = new Intl.NumberFormat('zh-CN', { style: 'percent', maximumFractionDigits: 1, signDisplay: 'exceptZero' })
let noticeTrigger

onMounted(refresh)
watch(today, (day) => { selectedDate.value = focusedDate.value = day })

const menuPaths = computed(() => Array.from(collectMenuItems(permissions.defaultRoutes).values(), item => item.path))
const greeting = computed(() => {
  const hour = (updatedAt.value || new Date()).getHours()
  return hour < 6 ? '夜深了' : hour < 12 ? '上午好' : hour < 18 ? '下午好' : '晚上好'
})
const dayLabel = computed(() => new Intl.DateTimeFormat('zh-CN', {
  timeZone: 'Asia/Shanghai', month: 'long', day: 'numeric', weekday: 'long',
}).format(new Date(today.value + 'T00:00:00+08:00')))
const shortcuts = computed(() => {
  const menus = [...collectMenuItems(permissions.defaultRoutes).values()]
  return [
    ['/system/user', 'scroll'], ['/system/notice', 'letter'], ['/monitor/online', 'fan'],
    ['/resume/manage/records', 'case'], ['/ai/knowledge', 'book'], ['/im/chatlog', 'talk'],
  ].flatMap(([suffix, mark]) => {
    const item = menus.find(menu => menu.path.startsWith('/admin/') && menu.path.endsWith(suffix) && !menu.query)
    return item ? [{ path: item.path, title: item.title.at(-1), mark }] : []
  })
})
const documentPath = computed(() => {
  if (!auth.hasPermi('kb:doc:list')) return undefined
  return menuPaths.value.find(path => /\/(ai|forum)\/(knowledge|ai\/knowledge)$/.test(path)
    && router.resolve(path).matched.some(record => record.path === path && record.components?.default))
})
const links = computed(() => ({
  ai: menuPaths.value.find(path => /\/ai\/dashboard$/.test(path)),
  documents: documentPath.value,
  failedDocuments: documentPath.value ? { path: documentPath.value, query: { status: 'FAILED' } } : undefined,
  notices: menuPaths.value.find(path => path === '/admin/system/notice'),
  jobs: auth.hasPermi('monitor:job:list') && menuPaths.value.includes('/admin/monitor/job') && router.hasRoute('JobLog') ? {
    name: 'JobLog', params: { jobId: '0' },
    query: { status: '1', beginTime: addDays(today.value, -6), endTime: today.value, from: 'overview' }
  } : undefined,
  system: menuPaths.value.find(path => path === '/admin/monitor/server')
}))

function openNotice(id, event) {
  noticeTrigger = event.currentTarget
  noticeDetail.value?.open(id)
}

function restoreNoticeFocus() {
  noticeTrigger?.focus({ preventScroll: true })
  noticeTrigger = null
}

function format(value) {
  const result = numeric(value)
  return result === null ? '—' : countFormat.format(result)
}

function ratio(count, maximum) {
  return maximum > 0 && count > 0 ? Math.min(100, Math.max(0, 100 * count / maximum)) : 0
}

function segments(count, maximum) {
  return Math.round(ratio(count, maximum) / 5)
}

function stateLabel(source, ready = '暂无数据') {
  if (source.status === 'denied') return '无查看权限'
  if (source.status === 'loading' && source.value === null) return '读取中'
  if (source.status === 'error') return source.value === null ? '读取失败' : '显示上次结果'
  return ready
}

function dayMap(source) {
  return source.value && new Map(source.value.map(row => [row.day, numeric(row.count) ?? 0]))
}

function sum(days, values) {
  return values && days.reduce((count, day) => count + (values.get(day) ?? 0), 0)
}

function shift(current, previous, source) {
  if (current === null || previous === null || source.status !== 'ready') return { label: stateLabel(source) }
  if (previous === 0) return { label: '无对比' }
  const change = (current - previous) / previous
  return { label: percentFormat.format(change), tone: change > 0 ? 'up' : change < 0 ? 'down' : undefined }
}

const callDays = computed(() => dayMap(sources.calls))
const tokenDays = computed(() => dayMap(sources.tokens))
const auditDays = computed(() => {
  if (sources.audit.value === null) return null
  const counts = new Map()
  for (const row of sources.audit.value.rows) {
    const day = row.operTime?.slice(0, 10)
    if (day) counts.set(day, (counts.get(day) ?? 0) + 1)
  }
  return counts
})
const sampledAudit = computed(() => sources.audit.value && sources.audit.value.total > sources.audit.value.rows.length)
const activitySeries = computed(() => [
  { key: 'calls', label: 'AI 调用', tone: 'accent', values: callDays.value },
  { key: 'tokens', label: '词元', tone: 'ink', values: tokenDays.value },
  { key: 'audit', label: '操作', tone: 'jade', values: auditDays.value }
])
const activityCaption = computed(() => {
  if (activitySeries.value.every(item => item.values === null)) return '活动数据暂不可用 · ' + [sources.calls, sources.audit].map(source => stateLabel(source)).filter((value, index, all) => all.indexOf(value) === index).join(' / ')
  const missing = activitySeries.value.filter(item => item.values === null).map(item => item.label)
  if (missing.length) return `气泡大小代表当日数量 · ${missing.join('、')}数据暂不可用`
  if (sampledAudit.value) return `气泡大小代表当日数量 · 操作仅含近 30 天最新 ${auditLimit} 条`
  return '仅标出有记录的日期，同一行内气泡越大数量越多。'
})

const chartDays = computed(() => previousDays(today.value, chartRange.value))
const comparisonDays = computed(() => previousDays(addDays(today.value, -chartRange.value), chartRange.value))
const sevenDays = computed(() => previousDays(today.value, 7))
const previousWeek = computed(() => previousDays(addDays(today.value, -7), 7))
const callCount = computed(() => sum(chartDays.value, callDays.value))
const previousCalls = computed(() => sum(comparisonDays.value, callDays.value))
const weekCalls = computed(() => sum(sevenDays.value, callDays.value))
const weekChange = computed(() => shift(weekCalls.value, sum(previousWeek.value, callDays.value), sources.calls))
const weekTokens = computed(() => sum(sevenDays.value, tokenDays.value))
const beforeTokens = computed(() => sum(previousWeek.value, tokenDays.value))
const chartTokens = computed(() => sum(chartDays.value, tokenDays.value))

const peak = computed(() => {
  if (!callDays.value) return null
  return chartDays.value.reduce((max, day) => {
    const count = callDays.value.get(day) ?? 0
    return count >= max.count ? { day, count } : max
  }, { day: today.value, count: 0 })
})

const metrics = computed(() => {
  const todayCalls = callDays.value ? callDays.value.get(today.value) ?? 0 : null
  const yesterday = callDays.value ? callDays.value.get(addDays(today.value, -1)) ?? 0 : null
  const monthPeak = callDays.value ? Math.max(...previousDays(today.value, 30).map(day => callDays.value.get(day) ?? 0)) : null
  const document = sources.documents.value
  const docsReady = numeric(document?.readyCount)
  const docCount = numeric(document?.documentCount)
  const errors = numeric(document?.failedCount)
  return [
    {
      label: '今日 AI 调用', icon: TrendCharts, value: todayCalls, badge: shift(todayCalls, yesterday, sources.calls),
      before: `昨日 ${format(yesterday)}`, after: `30 日峰值 ${format(monthPeak)}`, filled: segments(todayCalls, monthPeak), link: links.value.ai
    },
    {
      label: '近七天词元消耗', icon: Connection, value: weekTokens.value, badge: shift(weekTokens.value, beforeTokens.value, sources.tokens),
      before: `前 7 日 ${format(beforeTokens.value)}`, after: `日均 ${format(weekTokens.value === null ? null : Math.round(weekTokens.value / 7))}`,
      filled: segments(weekTokens.value, Math.max(weekTokens.value ?? 0, beforeTokens.value ?? 0)), link: links.value.ai
    },
    {
      label: '知识文档', icon: Document, value: docCount, badge: { label: stateLabel(sources.documents, `${format(errors)} 项索引失败`), tone: errors > 0 ? 'down' : undefined },
      before: `已就绪 ${format(docsReady)}`, after: `可检索分片 ${format(document?.searchableChunks)}`, filled: segments(docsReady, docCount), link: links.value.documents
    }
  ]
})

const rollups = computed(() => [
  { label: 'AI 调用', value: callCount.value, badge: shift(callCount.value, previousCalls.value, sources.calls) },
  { label: '日均调用', value: callCount.value === null ? null : callCount.value / chartRange.value, badge: shift(callCount.value, previousCalls.value, sources.calls) },
  { label: '词元', value: chartTokens.value, badge: shift(chartTokens.value, sum(comparisonDays.value, tokenDays.value), sources.tokens) },
  { label: '操作', value: sum(chartDays.value, auditDays.value), badge: { label: stateLabel(sources.audit, sampledAudit.value ? '样本' : '已记录') } }
])

const queues = computed(() => [
  { label: '文档索引失败', icon: Document, count: numeric(sources.documents.value?.failedCount), path: links.value.failedDocuments, source: sources.documents },
  { label: '文档待重新向量化', icon: Connection, count: numeric(sources.documents.value?.staleDocuments), path: links.value.documents, source: sources.documents },
  { label: '近 7 天调度失败', icon: Timer, count: numeric(sources.failures.value), path: links.value.jobs, source: sources.failures }
])
const queueTotal = computed(() => queues.value.some(item => item.count !== null) ? queues.value.reduce((total, item) => total + (item.count ?? 0), 0) : null)
const queueLink = computed(() => queues.value.find(item => item.path && item.count > 0)?.path)
const queueStatus = computed(() => {
  if (queues.value.some(item => item.source.status === 'error')) return '部分待办读取失败'
  if (queues.value.some(item => item.source.status === 'loading')) return '正在读取待办'
  if (queueTotal.value === null) return '无可查看的待办队列'
  if (queueTotal.value === 0) return '暂无待处理事项'
  return queueLink.value ? '查看待处理明细' : '暂无可打开的待办明细'
})

const week = computed(() => weekStartingWith(today.value))
function hasNotice(day) { return sources.notices.value?.some(item => item.createTime?.slice(0, 10) === day) || false }
const dayNotices = computed(() => (sources.notices.value ?? []).filter(item => {
  const date = item.createTime?.slice(0, 10)
  return selectedDate.value ? date === selectedDate.value : week.value.includes(date)
}))

function selectDate(day) {
  focusedDate.value = day
  selectedDate.value = selectedDate.value === day ? null : day
}

async function moveCalendarFocus(event, index) {
  const last = week.value.length - 1
  const next = { ArrowLeft: Math.max(0, index - 1), ArrowRight: Math.min(last, index + 1), Home: 0, End: last }[event.key]
  if (next === undefined) return
  event.preventDefault()
  focusedDate.value = week.value[next]
  await nextTick()
  calendar.value?.children[next]?.focus()
}

const weekBarValues = computed(() => {
  const counts = sevenDays.value.map(date => callDays.value?.get(date) ?? 0)
  const max = Math.max(1, ...counts)
  return sevenDays.value.map((date, index) => ({ date, count: counts[index], share: ratio(counts[index], max) * .73, label: `${date} · ${format(counts[index])} 次调用` }))
})

const system = computed(() => sources.system.value)
const cpu = computed(() => numeric(system.value?.cpu?.total))
const resources = computed(() => [
  { label: '内存', usage: numeric(system.value?.mem?.usage) },
  { label: 'JVM', usage: numeric(system.value?.jvm?.usage) }
])
</script>

<style scoped src="./admin-overview/overview.css" />
