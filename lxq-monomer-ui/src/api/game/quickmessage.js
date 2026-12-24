import request from '@/utils/request'

/** 后台快捷消息分页列表。 */
export function listGameQuickMessages(query) {
  return request({ url: '/api/game/admin/quick-messages', method: 'get', params: query })
}

/** 新增快捷消息。 */
export function addGameQuickMessage(data) {
  return request({ url: '/api/game/admin/quick-messages', method: 'post', data })
}

/** 修改快捷消息。 */
export function updateGameQuickMessage(id, data) {
  return request({ url: `/api/game/admin/quick-messages/${id}`, method: 'put', data })
}

/** 批量删除快捷消息。 */
export function deleteGameQuickMessages(ids) {
  return request({ url: `/api/game/admin/quick-messages/${ids}`, method: 'delete' })
}
