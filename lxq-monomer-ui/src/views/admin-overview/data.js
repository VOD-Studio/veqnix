import { onBeforeUnmount, reactive, ref, shallowRef } from 'vue'
import auth from '@/plugins/auth'
import request from '@/utils/request'
import { useServerResources } from '../monitor/server/useServerResources'

const platformTime = { timeZone: 'Asia/Shanghai' }
export const auditLimit = 100
export const rankingLimit = 10
export const platformDate = new Intl.DateTimeFormat('sv-SE', platformTime)
export const stamp = new Intl.DateTimeFormat('zh-CN', {
  ...platformTime, year: 'numeric', month: 'long', day: 'numeric', weekday: 'long',
  hour: '2-digit', minute: '2-digit', hour12: false
})

export function addDays(day, offset) {
  const date = new Date(`${day}T12:00:00Z`)
  date.setUTCDate(date.getUTCDate() + offset)
  return date.toISOString().slice(0, 10)
}

export function previousDays(end, length) {
  return Array.from({ length }, (_, index) => addDays(end, index - length + 1))
}

export function weekStartingWith(day) {
  const weekday = new Date(`${day}T12:00:00Z`).getUTCDay()
  const start = addDays(day, -((weekday + 6) % 7))
  return Array.from({ length: 7 }, (_, index) => addDays(start, index))
}

export function numeric(value) {
  if (value == null || value === '') return null
  const number = Number(value)
  return Number.isFinite(number) && number >= 0 ? number : null
}

function asList(value) {
  if (!Array.isArray(value)) throw new Error('接口未返回列表')
  return value
}

function asAudit(payload) {
  const rows = asList(payload.rows)
  const total = numeric(payload.total)
  if (total === null) throw new Error('接口未返回审计记录数')
  return { rows, total }
}

function asNotices(payload) {
  return asList(payload.data)
}

function asDocuments({ data }) {
  if (numeric(data?.documentCount) === null) throw new Error('接口未返回知识库统计')
  return data
}

function asJobFailures(payload) {
  const total = numeric(payload.total)
  if (total === null) throw new Error('接口未返回调度失败数')
  return total
}

const endpoints = {
  calls: { permission: 'ai:dashboard:list', url: '/ai/dashboard/callTrend', params: () => ({ days: 60 }), read: ({ data }) => asList(data) },
  tokens: { permission: 'ai:dashboard:list', url: '/ai/dashboard/tokenTrend', params: () => ({ days: 60 }), read: ({ data }) => asList(data) },
  ranking: { permission: 'ai:dashboard:list', url: '/ai/dashboard/callsByUser', params: () => ({ limit: rankingLimit }), read: ({ data }) => asList(data) },
  audit: {
    permission: 'system:operlog:list', url: '/system/operlog/list', read: asAudit,
    params: (today) => ({
      pageNum: 1, pageSize: auditLimit, orderByColumn: 'operTime', isAsc: 'desc',
      params: { beginTime: addDays(today, -29), endTime: `${today} 23:59:59.999999` }
    })
  },
  documents: { permission: 'kb:doc:list', url: '/ai/knowledge/admin/stats', read: asDocuments },
  notices: { url: '/system/notice/listTop', read: asNotices },
  failures: {
    permission: 'monitor:job:list', url: '/schedule/job/log/list', read: asJobFailures,
    params: (today) => ({ pageNum: 1, pageSize: 1, status: '1', params: { beginTime: addDays(today, -6), endTime: today } })
  }
}

export function useOverviewData() {
  const today = ref(platformDate.format(new Date()))
  const busy = ref(false)
  const updatedAt = shallowRef(null)
  const { source: system, refresh: refreshSystem } = useServerResources({ checkAccess: () => auth.hasPermi('monitor:server') })
  const sources = reactive({
    ...Object.fromEntries(Object.entries(endpoints).map(([name, endpoint]) => [name, {
      status: endpoint.permission && !auth.hasPermi(endpoint.permission) ? 'denied' : 'loading', value: null
    }])),
    system
  })
  let pending

  async function refresh() {
    if (pending) return
    const controller = new AbortController()
    pending = controller
    busy.value = true
    const day = platformDate.format(new Date())
    if (day !== today.value) {
      today.value = day
      Object.keys(endpoints).forEach(name => { sources[name].value = null })
    }
    const results = await Promise.all([refreshSystem(), ...Object.entries(endpoints).map(async ([name, endpoint]) => {
      const source = sources[name]
      if (endpoint.permission && !auth.hasPermi(endpoint.permission)) {
        source.status = 'denied'
        source.value = null
        return false
      }
      source.status = 'loading'
      try {
        const payload = await request({
          url: endpoint.url, method: 'get', params: endpoint.params?.(day), signal: controller.signal,
          silentError: true, includeBusinessErrorCode: true
        })
        if (controller.signal.aborted) return false
        source.value = endpoint.read(payload)
        source.status = 'ready'
        return true
      } catch (error) {
        if (controller.signal.aborted) return false
        const denied = error?.code === 403 || error?.response?.status === 403
        source.status = denied ? 'denied' : 'error'
        if (denied) source.value = null
        return false
      }
    })])
    if (controller.signal.aborted) return
    if (results.some(Boolean)) updatedAt.value = new Date()
    pending = undefined
    busy.value = false
  }

  onBeforeUnmount(() => pending?.abort())
  return { sources, busy, today, updatedAt, refresh }
}
