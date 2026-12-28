import request from '@/utils/request'

/** 获取全局机器人完整配置、触发策略与统计 */
export function getGlobalBotConfig() {
  return request({
    url: '/api/im/global-bot/admin/config',
    method: 'get'
  })
}

/** 更新全局机器人身份、性格、人设、模仿策略或触发频控规则 */
export function updateGlobalBotConfig(data) {
  return request({
    url: '/api/im/global-bot/admin/config',
    method: 'put',
    data
  })
}

/** 保存全量功能开关（AI 管理员与超级管理员均可用，不触碰任何敏感密钥） */
export function updateGlobalBotFeatures(toggles) {
  return request({
    url: '/api/im/global-bot/admin/features',
    method: 'put',
    data: toggles
  })
}

/** 查询全部关键词触发分组 */
export function listGlobalBotKeywordGroups() {
  return request({
    url: '/api/im/global-bot/admin/keyword-groups',
    method: 'get'
  })
}

/** 新增关键词触发分组 */
export function createGlobalBotKeywordGroup(data) {
  return request({
    url: '/api/im/global-bot/admin/keyword-groups',
    method: 'post',
    data
  })
}

/** 更新或启停关键词触发分组 */
export function updateGlobalBotKeywordGroup(id, data) {
  return request({
    url: `/api/im/global-bot/admin/keyword-groups/${id}`,
    method: 'put',
    data
  })
}

/** 删除关键词触发分组 */
export function deleteGlobalBotKeywordGroup(id) {
  return request({
    url: `/api/im/global-bot/admin/keyword-groups/${id}`,
    method: 'delete'
  })
}

/** 查询群级例外名单（禁用 / 降频） */
export function listGlobalBotGroupOverrides() {
  return request({
    url: '/api/im/global-bot/admin/group-overrides',
    method: 'get'
  })
}

/** 按群名搜索全站群聊（用于添加禁用或降频群） */
export function searchGlobalBotCandidateGroups(keyword) {
  return request({
    url: '/api/im/global-bot/admin/groups/search',
    method: 'get',
    params: { keyword: keyword || undefined }
  })
}

/** 新增或更新群级例外 */
export function saveGlobalBotGroupOverride(data) {
  return request({
    url: '/api/im/global-bot/admin/group-overrides',
    method: 'put',
    data
  })
}

/** 移除群级例外（恢复默认覆盖全部群） */
export function deleteGlobalBotGroupOverride(groupId) {
  return request({
    url: `/api/im/global-bot/admin/group-overrides/${groupId}`,
    method: 'delete'
  })
}

/** 实时模拟测试群聊消息是否触发回复（不发送群消息、不写日志） */
export function simulateGlobalBotTrigger(data) {
  return request({
    url: '/api/im/global-bot/admin/simulate',
    method: 'post',
    data
  })
}

/** 分页查询实际回复与管理员配置变更日志（不含未触发静默消息） */
export function listGlobalBotLogs(params) {
  return request({
    url: '/api/im/global-bot/admin/logs',
    method: 'get',
    params
  })
}

/** 标记实际回复反馈（helpful / unwanted） */
export function markGlobalBotLogFeedback(id, feedback) {
  return request({
    url: `/api/im/global-bot/admin/logs/${id}/feedback`,
    method: 'put',
    data: { feedback }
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

/** 按当前全局排除规则批量重析全部未锁定用户档案 */
export function reanalyzeUnlockedGlobalBotProfiles() {
  return request({
    url: '/api/im/global-bot/admin/profiles/reanalyze-unlocked',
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

/** 分页查询全站群聊长期记忆档案 */
export function listGlobalBotGroupMemories(params) {
  return request({
    url: '/api/im/global-bot/admin/group-memories',
    method: 'get',
    params
  })
}

/** 查询单个群聊的长期记忆详情 */
export function getGlobalBotGroupMemory(groupId) {
  return request({
    url: `/api/im/global-bot/admin/group-memories/${groupId}`,
    method: 'get'
  })
}

/** 人工编辑或锁定指定群聊的长期记忆档案 */
export function saveGlobalBotGroupMemory(groupId, data) {
  return request({
    url: `/api/im/global-bot/admin/group-memories/${groupId}`,
    method: 'put',
    data
  })
}

/** 基于近期群聊样本重新执行 AI 群记忆提炼 */
export function reanalyzeGlobalBotGroupMemory(groupId) {
  return request({
    url: `/api/im/global-bot/admin/group-memories/${groupId}/reanalyze`,
    method: 'post'
  })
}

/** 清空重置指定群聊的长期记忆档案 */
export function resetGlobalBotGroupMemory(groupId) {
  return request({
    url: `/api/im/global-bot/admin/group-memories/${groupId}`,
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
