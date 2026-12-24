import request from '@/utils/request'

// 敏感词列表（分页）
export function listSensitiveWord(query) {
  return request({ url: '/ai/sensitive/list', method: 'get', params: query })
}

// 敏感词详情
export function getSensitiveWord(id) {
  return request({ url: '/ai/sensitive/' + id, method: 'get' })
}

// 新增敏感词
export function addSensitiveWord(data) {
  return request({ url: '/ai/sensitive', method: 'post', data })
}

// 修改敏感词
export function updateSensitiveWord(data) {
  return request({ url: '/ai/sensitive', method: 'put', data })
}

// 删除敏感词
export function delSensitiveWord(ids) {
  return request({ url: '/ai/sensitive/' + ids, method: 'delete' })
}
