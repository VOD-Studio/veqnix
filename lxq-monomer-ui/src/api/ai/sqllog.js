import request from '@/utils/request'

// SQL 执行日志列表（分页）
export function listSqlLog(query) {
  return request({ url: '/ai/sqllog/list', method: 'get', params: query })
}

// SQL 执行日志详情
export function getSqlLog(id) {
  return request({ url: '/ai/sqllog/' + id, method: 'get' })
}
