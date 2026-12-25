import request from '@/utils/request'

/** 获取全局机器人完整配置与统计 */
export function getGlobalBotConfig() {
  return request({
    url: '/api/im/global-bot/admin/config',
    method: 'get'
  })
}

/** 更新全局机器人身份、性格、人设与模仿策略 */
export function updateGlobalBotConfig(data) {
  return request({
    url: '/api/im/global-bot/admin/config',
    method: 'put',
    data
  })
}

/** 分页查询全站用户性格与说话风格档案 */
export function listGlobalBotProfiles(params) {
  return request({
    url: '/api/im/global-bot/admin/profiles',
    method: 'get',
    params
  })
}

/** 查询单个用户性格与说话风格档案详情 */
export function getGlobalBotProfile(userId) {
  return request({
    url: `/api/im/global-bot/admin/profiles/${userId}`,
    method: 'get'
  })
}

/** 人工编辑或锁定指定用户的性格与说话风格记录 */
export function saveGlobalBotProfile(userId, data) {
  return request({
    url: `/api/im/global-bot/admin/profiles/${userId}`,
    method: 'put',
    data
  })
}

/** 基于历史发言样本触发 AI 重新分析用户性格与说话风格 */
export function reanalyzeGlobalBotProfile(userId) {
  return request({
    url: `/api/im/global-bot/admin/profiles/${userId}/reanalyze`,
    method: 'post'
  })
}

/** 清空重置指定用户的风格档案 */
export function resetGlobalBotProfile(userId) {
  return request({
    url: `/api/im/global-bot/admin/profiles/${userId}`,
    method: 'delete'
  })
}

/** 上传全局机器人头像 */
export function uploadGlobalBotAvatar(file) {
  const formData = new FormData()
  formData.append('file', file)
  return request({
    url: '/file/upload',
    method: 'post',
    data: formData,
    headers: { 'Content-Type': 'multipart/form-data' }
  })
}
