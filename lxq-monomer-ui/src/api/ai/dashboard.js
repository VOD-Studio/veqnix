import request from '@/utils/request'

// 各用户 Token 消耗 Top N
export function tokenByUser(limit = 10) {
  return request({ url: '/ai/dashboard/tokenByUser', method: 'get', params: { limit } })
}

// 各用户调用次数 Top N
export function callsByUser(limit = 10) {
  return request({ url: '/ai/dashboard/callsByUser', method: 'get', params: { limit } })
}

// 系统调用趋势
export function callTrend(days = 30) {
  return request({ url: '/ai/dashboard/callTrend', method: 'get', params: { days } })
}

// 系统 Token 消耗趋势
export function tokenTrend(days = 30) {
  return request({ url: '/ai/dashboard/tokenTrend', method: 'get', params: { days } })
}

// 热门问题词云
export function hotWords(limit = 50) {
  return request({ url: '/ai/dashboard/hotWords', method: 'get', params: { limit } })
}
