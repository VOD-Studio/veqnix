import request from '@/utils/request'

const ROOT = '/api/im/monitor/titles'

export function listTitles(query) {
  return request({ url: ROOT, method: 'get', params: query })
}

export function addTitle(data) {
  return request({ url: ROOT, method: 'post', data })
}

export function updateTitle(titleCode, data) {
  return request({ url: `${ROOT}/${encodeURIComponent(titleCode)}`, method: 'put', data })
}

export function delTitle(titleCode) {
  return request({ url: `${ROOT}/${encodeURIComponent(titleCode)}`, method: 'delete' })
}

export function searchTitleUsers(query) {
  return request({ url: `${ROOT}/users`, method: 'get', params: query })
}

export function listUserGrants(userId) {
  return request({ url: `${ROOT}/${encodeURIComponent(userId)}/grants`, method: 'get' })
}

export function grantTitles(userId, titleCodes) {
  return request({ url: `${ROOT}/${encodeURIComponent(userId)}/grants`, method: 'put', data: { titleCodes } })
}

export function revokeTitle(userId, titleCode) {
  return request({
    url: `${ROOT}/${encodeURIComponent(userId)}/grants/${encodeURIComponent(titleCode)}`,
    method: 'delete'
  })
}
