import request from '@/utils/request'

// 用户审计卡片分页（返回 R<ImPageResult>：res.data.records / total / hasMore）
export function listUsers(query) {
  return request({ url: '/api/im/monitor/users', method: 'get', params: query })
}

// 会话分页（userId 可选过滤该用户参与的会话）
export function listConversations(query) {
  return request({ url: '/api/im/monitor/conversations', method: 'get', params: query })
}

// 会话消息分页（DESC：第1页为最新一页，前端反转后正序渲染）
export function listMessages(query) {
  return request({ url: '/api/im/monitor/messages', method: 'get', params: query })
}

// 群聊审计卡片分页（含已解散群；keyword 匹配群名/群主昵称/群主账号）
export function listGroups(query) {
  return request({ url: '/api/im/monitor/groups', method: 'get', params: query })
}

// 群消息分页（DESC：第1页为最新一页；管理员视角不带入群水位）
export function listGroupMessages(query) {
  return request({ url: '/api/im/monitor/groups/messages', method: 'get', params: query })
}
