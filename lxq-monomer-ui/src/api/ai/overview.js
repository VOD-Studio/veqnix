import request from '@/utils/request'

// 用户卡片列表（分页）
export function listUserOverview(query) {
  return request({ url: '/ai/overview/list', method: 'get', params: query })
}

// 某用户的全部会话
export function listSessionsOfUser(userId) {
  return request({ url: '/ai/overview/sessions/' + userId, method: 'get' })
}

// 会话内完整对话记录（只读）
export function listSessionMessages(sessionId) {
  return request({ url: '/ai/overview/messages/' + sessionId, method: 'get' })
}

// 会话内全部 Agent 操作（含已执行/取消/超时/失败终态），总览回放确认卡片用
export function listSessionActions(sessionId) {
  return request({ url: '/ai/overview/actions/' + sessionId, method: 'get' })
}
