import { IM_CHUNK_SIZE } from './attachmentFiles'
import { authApi } from '@/screen/shared/api/request'

export const fetchImAppearance = () => authApi.get('/api/im/appearance/me')
export const saveImAppearance = (payload) => authApi.put('/api/im/appearance/me', payload)
export const fetchImAppearances = (userIds) =>
  authApi.get('/api/im/appearances', { params: { userIds: userIds.join(',') } })
export const fetchImTitles = () => authApi.get('/api/im/titles')
export const fetchMyImTitles = () => authApi.get('/api/im/titles/mine')

/** 分页搜索可聊天用户。 */
export const fetchImUsers = (params) => authApi.get('/api/im/users', { params })

export const fetchQqInvite = (userId) => authApi.post(`/api/im/users/${userId}/qq-invite`)

/** 查看用户资料卡片（点击聊天对方头像）。 */
export const fetchImUserProfile = (userId) => authApi.get(`/api/im/users/${userId}/profile`)

/** 我设置的全部好友备注（门户排行榜/论坛/游戏等展示名全局映射）。 */
export const fetchImFriendRemarks = () => authApi.get('/api/im/users/remarks')

/** 设置好友私有备注；传空字符串恢复为好友当前昵称。 */
export const updateImFriendRemark = (userId, remark) =>
  authApi.put(`/api/im/users/${userId}/remark`, { remark })

/** 修改本人 IM 资料（个人签名/拍一拍用语，资料卡内编辑）。 */
export const updateImUserProfile = (payload) => authApi.put('/api/im/users/profile', payload)

/** 拍一拍（即时提醒，不落库）：params 二选一 { groupId } 群聊 / { conversationId } 单聊。 */
export const patImUser = (userId, params) => authApi.post(`/api/im/users/${userId}/pat`, null, { params })

/** 查询当前用户的会话列表。 */
export const fetchImConversations = () => authApi.get('/api/im/conversations')

/** 创建或获取与指定用户的一对一会话。 */
export const createImConversation = (userId) => authApi.post('/api/im/conversation', { userId })

/** 从本人的最近会话移除单聊。 */
export const deleteImConversation = (conversationId) => authApi.delete(`/api/im/conversations/${conversationId}`)

/** 更新当前账号的私聊置顶状态。 */
export const pinImConversation = (conversationId, pinned) => authApi.put(`/api/im/conversations/${conversationId}/pin`, { pinned })

/** 更新当前账号的私聊免打扰状态。 */
export const muteImConversation = (conversationId, muted) => authApi.put(`/api/im/conversations/${conversationId}/notify`, { muted })

/** REST 发送入口（WebSocket 不可用时供诊断和接口调用使用）。 */
export const sendImMessage = (payload) => authApi.post('/api/im/message', payload)

/** 分页查询历史消息；每页数据按发送时间升序返回。 */
export const fetchImMessages = (params) => authApi.get('/api/im/messages', { params })

/** 搜索单聊历史记录（倒序，支持 keyword 与 category=all|media|file|link）。 */
export const searchImMessages = (params) => authApi.get('/api/im/messages/search', { params })

/** 解析聊天消息中的网页链接元数据（标题/摘要/域名/图标，后端带 SSRF 防护与缓存）。 */
export const fetchImLinkPreview = (url) => authApi.get('/api/im/link-preview', { params: { url } })

/** 查询总未读数和各会话未读数。 */
export const fetchImUnread = () => authApi.get('/api/im/unread/count')

/** 内置表情包列表（大表情，点击直发，无需上传）。 */
export const fetchImStickers = () => authApi.get('/api/im/stickers')

/** 标记会话内收到的消息为已读。 */
export const readImMessages = (conversationId) => authApi.put('/api/im/messages/read', { conversationId })

/** 撤回自己发送的消息（服务端限 2 分钟内）。 */
export const revokeImMessage = (messageId) => authApi.post('/api/im/message/revoke', { messageId })

/** 从本人的记录删除已发送的消息。 */
export const deleteImMessage = (messageId) => authApi.delete(`/api/im/messages/${messageId}`)

/** 自定义表情收藏（云同步，跨设备一致）。 */
export const fetchImFavoriteStickers = () => authApi.get('/api/im/stickers/favorites')
export const addImFavoriteSticker = (url) => authApi.post('/api/im/stickers/favorites', { url })
export const removeImFavoriteSticker = (url) => authApi.delete('/api/im/stickers/favorites', { params: { url } })

/** 个人消息收藏：内容和来源由服务端从原消息取快照。 */
export const addImFavorite = (payload) => authApi.post('/api/im/favorites', payload)
export const fetchImFavorites = (params) => authApi.get('/api/im/favorites', { params })
export const deleteImFavorite = (id) => authApi.delete(`/api/im/favorites/${id}`)

/** 上传聊天图片/语音文件（复用平台文件服务，经网关 /file/upload，需 JWT）。 */
export const uploadImFile = (file) => {
  const formData = new FormData()
  formData.append('file', file)
  return authApi.post('/file/upload', formData, { timeout: 60000 })
}

export const fetchAttachmentText = (id, signal) => authApi.get('/api/im/attachments/' + encodeURIComponent(id) + '/preview', { signal, timeout: 90000 })

// 重试复用持久化草稿中的 clientMsgId，先查询服务端实际保存的偏移。
const uploadWaiters = []
let activeUploads = 0

export async function uploadImAttachment(file, key, current = () => true, progress = () => {}) {
  if (activeUploads >= 2) await new Promise(resolve => uploadWaiters.push(resolve))
  else activeUploads++
  try {
    if (!current()) throw new Error('上传已中止')
    return await transferAttachment(file, key, current, progress)
  } finally {
    const next = uploadWaiters.shift()
    if (next) next()
    else activeUploads--
  }
}

async function transferAttachment(file, key, current, progress) {
  if (file.size > IM_CHUNK_SIZE) {
    let offset = -1
    while (current()) {
      const form = new FormData()
      for (const [field, value] of Object.entries({ key, name: file.name, total: file.size, offset })) form.append(field, value)
      if (offset >= 0 && offset < file.size) form.append('file', file.slice(offset, offset + IM_CHUNK_SIZE), 'part')
      const result = await authApi.post('/api/im/attachments/chunks', form, { timeout: 300000 })
      if (result?.attachment) return result.attachment
      if (!Number.isSafeInteger(result?.offset) || result.offset < 0 || result.offset > file.size || result.offset === offset) {
        throw new Error('分片上传进度异常，请重试')
      }
      offset = result.offset
      progress(Math.floor(offset * 100 / file.size))
    }
    throw new Error('上传已中止')
  }
  const formData = new FormData()
  formData.append('file', file, file.name)
  return authApi.post('/api/im/attachments', formData, { timeout: 300000 })
}

/** 私有附件经鉴权 API 获取为 Blob，不在消息里保存文件地址。 */
export async function downloadImAttachment(attachmentId, { signal, headers } = {}) {
  const blob = await authApi.get(`/api/im/attachments/${encodeURIComponent(attachmentId)}`, {
    responseType: 'blob', signal, headers,
    timeout: 1200000
  })
  if (blob?.type === 'application/octet-stream') return blob
  // 网关若返回包装后的 JSON 错误，不能把错误正文当作文件保存。
  let message
  if (blob?.type?.startsWith('application/json')) {
    try { message = JSON.parse(await blob.text())?.msg } catch { /* 统一提示下载失败 */ }
  }
  throw new Error(message || '附件下载失败，请稍后重试')
}

/* ---------------- 群聊（2026-09-11） ---------------- */

/** 创建群聊：{ name, memberIds, avatar? }。 */
export const createImGroup = (payload) => authApi.post('/api/im/groups', payload)

/** 查询当前用户的群会话列表（与单聊会话混排的数据源）。 */
export const fetchImGroupConversations = () => authApi.get('/api/im/groups/conversations')

/** 查询本人加入的群，包含已从最近会话移除的群。 */
export const fetchImGroupContacts = () => authApi.get('/api/im/groups/contacts')

/** 将已加入的群重新打开到最近会话。 */
export const openImGroupConversation = (groupId) => authApi.post(`/api/im/groups/${groupId}/conversation`)

/** 从本人的最近会话移除群聊。 */
export const deleteImGroupConversation = (groupId) => authApi.delete(`/api/im/groups/${groupId}/conversation`)

/** 更新当前账号的群聊置顶状态。 */
export const pinImGroupConversation = (groupId, pinned) => authApi.put(`/api/im/groups/${groupId}/conversation/pin`, { pinned })

/** 更新当前账号的群聊免打扰状态，与管理员禁言无关。 */
export const muteImGroupConversation = (groupId, muted) => authApi.put(`/api/im/groups/${groupId}/conversation/notify`, { muted })

export const updateImGroupHeader = (groupId, changes) => authApi.put(`/api/im/groups/${groupId}/conversation/header`, changes)

/** 群详情。 */
export const fetchImGroup = (groupId) => authApi.get(`/api/im/groups/${groupId}`)

export const fetchImGroupFederation = (groupId) => authApi.get(`/api/im/groups/${groupId}/federation`)
export const enableImGroupFederation = (groupId) => authApi.post(`/api/im/groups/${groupId}/federation`)
export const disableImGroupFederation = (groupId) => authApi.post(`/api/im/groups/${groupId}/federation/disable`)
export const inviteImFederationMember = (groupId, address, requestId) =>
  authApi.post(`/api/im/groups/${groupId}/federation/invitations`, { address, requestId })
export const fetchImGroupBotCommands = (groupId) => authApi.get(`/api/im/groups/${groupId}/federation/bot-commands`)
export const fetchImFederationMe = () => authApi.get('/api/im/federation/me')
export const updateImFederationPreferences = (patch) => authApi.put('/api/im/federation/preferences', patch)
export const revokeImFederationInvitation = (groupId, invitationId) =>
  authApi.post(`/api/im/groups/${groupId}/federation/invitations/${invitationId}/revoke`)
export const createImFederatedDirectConversation = (address) =>
  authApi.post('/api/im/federation/direct-messages', { address })
export const updateImFederatedMessage = (groupId, messageId, text) =>
  authApi.patch(`/api/im/federation/rooms/${groupId}/messages/${messageId}`, { text })
export const reactToImFederatedMessage = (groupId, messageId, emoji, active, media) =>
  authApi.put(`/api/im/federation/rooms/${groupId}/messages/${messageId}/reactions`,
    { emoji, active, ...(active && media ? { media } : {}) })

/** 答复机器人的卡片；action 为 approve 或 reject，values 是在卡片上填写的内容。 */
export const answerImFederationCard = (groupId, messageId, action, values) =>
  authApi.post(`/api/im/federation/rooms/${groupId}/messages/${messageId}/card/answer`, { action, values })
/** operation 为 withdraw（撤回申请）或 revoke（收回授权）。 */
export const changeImFederationCard = (groupId, messageId, operation) =>
  authApi.post(`/api/im/federation/rooms/${groupId}/messages/${messageId}/card/${operation}`)

/** 本站单聊和普通群消息的表情回应，返回更新后的消息。 */
export const reactToImMessage = (message, emoji, active) => authApi.put(message.groupId
  ? `/api/im/groups/${message.groupId}/messages/${message.msgId}/reactions`
  : `/api/im/messages/${message.msgId}/reactions`, { emoji, active })

/** 群公告的确认针对已打开的版本。 */
export const fetchImGroupAnnouncement = (groupId) => authApi.get(`/api/im/groups/${groupId}/announcement`)
export const updateImGroupAnnouncement = (groupId, content) =>
  authApi.put(`/api/im/groups/${groupId}/announcement`, { content })
export const readImGroupAnnouncement = (groupId, updatedAt) =>
  authApi.post(`/api/im/groups/${groupId}/announcement/read`, null, { params: { updatedAt } })

/** 群内消息置顶，与本人会话置顶独立。 */
export const fetchImGroupPins = (groupId) => authApi.get(`/api/im/groups/${groupId}/pins`)
export const pinImGroupMessage = (groupId, messageId) =>
  authApi.post(`/api/im/groups/${groupId}/pins`, { messageId })
export const unpinImGroupMessage = (groupId, messageId) =>
  authApi.delete(`/api/im/groups/${groupId}/pins/${messageId}`)

/** 群主和管理员可修改群名和头像，按需传入 name 或 avatar。 */
export const updateImGroup = (groupId, payload) => authApi.put(`/api/im/groups/${groupId}`, payload)

/** 群聊虚拟 AI 机器人查询与配置（仅群主和管理员可修改昵称、头像和启停）。 */
export const fetchImGroupBot = (groupId) => authApi.get(`/api/im/groups/${groupId}/bot`)
export const updateImGroupBot = (groupId, payload) => authApi.put(`/api/im/groups/${groupId}/bot`, payload)

/** 群成员名录（含已退出成员，消息昵称映射与管理抽屉共用）。 */
export const fetchImGroupMembers = (groupId) => authApi.get(`/api/im/groups/${groupId}/members`)

/** 邀请成员入群（全员可拉）。 */
export const inviteImGroupMembers = (groupId, memberIds) =>
  authApi.post(`/api/im/groups/${groupId}/members`, { memberIds })

/** 移出群成员（群主踢非群主，管理员踢普通成员）。 */
export const removeImGroupMember = (groupId, userId) =>
  authApi.delete(`/api/im/groups/${groupId}/members/${userId}`)

/** 设置管理员（群主+管理员）。 */
export const grantImGroupAdmin = (groupId, userId) =>
  authApi.post(`/api/im/groups/${groupId}/admins/${userId}`)

/** 取消管理员（群主；管理员可卸任自己）。 */
export const revokeImGroupAdmin = (groupId, userId) =>
  authApi.delete(`/api/im/groups/${groupId}/admins/${userId}`)

/** 解散群聊（仅群主）。 */
export const dissolveImGroup = (groupId) => authApi.post(`/api/im/groups/${groupId}/dissolve`)

/** 禁言成员（群主+管理员；管理员只能禁言普通成员）。 */
export const muteImGroupMember = (groupId, userId, options) =>
  authApi.post(`/api/im/groups/${groupId}/mute/${userId}`, options)

/** 解除禁言（群主+管理员，与禁言同权限）。 */
export const unmuteImGroupMember = (groupId, userId) =>
  authApi.delete(`/api/im/groups/${groupId}/mute/${userId}`)

/** 退出群聊（群主自动转让或解散）。 */
export const leaveImGroup = (groupId) => authApi.post(`/api/im/groups/${groupId}/leave`)

/** 分页查询群历史消息（本人入群水位之后，每页旧→新正序）。 */
export const fetchImGroupMessages = (params) =>
  authApi.get(`/api/im/groups/${params.groupId}/messages`, { params })

/** 分页查询群历史动态（倒序，category: all | member | manage）。 */
export const fetchImGroupActivities = (groupId, params = {}) =>
  authApi.get(`/api/im/groups/${groupId}/activities`, { params })

/** 搜索群聊/跨站会话历史记录（倒序，支持 keyword 与 category=all|media|file|link|notice）。 */
export const searchImGroupMessages = (groupId, params = {}) =>
  authApi.get(`/api/im/groups/${groupId}/messages/search`, { params })

export const fetchImGroupReadSummaries = (groupId, messageIds, signal) =>
  authApi.get(`/api/im/groups/${groupId}/messages/read-receipts`, {
    params: { messageIds: messageIds.join(',') }, signal
  })

export const fetchImGroupReaders = (groupId, messageId, signal) =>
  authApi.get(`/api/im/groups/${groupId}/messages/${messageId}/readers`, { signal })

/** 标记群消息已读（REST 兜底，WS 断连时降级用）。 */
export const readImGroupMessages = (groupId) => authApi.put(`/api/im/groups/${groupId}/read`)

/** REST 发送群消息（WebSocket 不可用时供诊断和接口调用使用）。 */
export const sendImGroupMessage = (payload) => authApi.post('/api/im/groups/messages', payload)

/** 向群聊发送经过服务端校验的游戏开放房间卡片。 */
export const sendImGroupGameInvite = (groupId, content, clientMsgId) =>
  authApi.post(`/api/im/groups/${groupId}/game-invites`, { content, clientMsgId })

/** 撤回自己发送的群消息（服务端限 2 分钟内）。 */
export const revokeImGroupMessage = (messageId) =>
  authApi.post('/api/im/groups/messages/revoke', { messageId })

/** 从本人的群聊记录删除已发送的消息。 */
export const deleteImGroupMessage = (groupId, messageId) =>
  authApi.delete(`/api/im/groups/${groupId}/messages/${messageId}`)

/* ---------------- 群协作：成员身份 / 群任务 / 群投票（2026-12-09） ---------------- */

/** 设置本群昵称，空串恢复默认。 */
export const updateImGroupIdentity = (groupId, { groupNickname }) =>
  authApi.put(`/api/im/groups/${groupId}/identity`, { groupNickname })

/** 创建群任务：{ title, description?, remindTime? }。 */
export const createImGroupTask = (groupId, payload) =>
  authApi.post(`/api/im/groups/${groupId}/tasks`, payload)

/** 任务详情（确认名单：谁已确认/谁没确认）。 */
export const fetchImGroupTask = (groupId, taskId) =>
  authApi.get(`/api/im/groups/${groupId}/tasks/${taskId}`)

/** 确认群任务（统计实时同步全员）。 */
export const confirmImGroupTask = (groupId, taskId) =>
  authApi.post(`/api/im/groups/${groupId}/tasks/${taskId}/confirm`)

/** 勾选或取消勾选清单项，返回最新任务详情。 */
export const updateImGroupTaskItem = (groupId, taskId, itemId, done) =>
  authApi.put(`/api/im/groups/${groupId}/tasks/${taskId}/items/${itemId}`, { done })

/** 完结/取消群任务（仅创建者）。 */
export const finishImGroupTask = (groupId, taskId, cancel = false) =>
  authApi.post(`/api/im/groups/${groupId}/tasks/${taskId}/finish`, null, { params: { cancel } })

/** 创建群投票：{ title, mode, options[], endTime? }。 */
export const createImGroupVote = (groupId, payload) =>
  authApi.post(`/api/im/groups/${groupId}/votes`, payload)

/** 投票详情与结果统计（选项票数/投票人名单/本人所选）。 */
export const fetchImGroupVote = (groupId, voteId) =>
  authApi.get(`/api/im/groups/${groupId}/votes/${voteId}`)

/** 投票/改票（单选 1 项，多选多项）。 */
export const castImGroupVote = (groupId, voteId, optionIds) =>
  authApi.post(`/api/im/groups/${groupId}/votes/${voteId}/ballots`, { optionIds })

/** 截止投票（仅发起人）。 */
export const closeImGroupVote = (groupId, voteId) =>
  authApi.post(`/api/im/groups/${groupId}/votes/${voteId}/close`)

export const fetchBotActivity = groupId => authApi.get(`/api/im/groups/${groupId}/bot/activity`)
export const saveBotActivity = (groupId, settings) => authApi.put(`/api/im/groups/${groupId}/bot/activity`, settings)
export const fetchBotPersonal = groupId => authApi.get(`/api/im/groups/${groupId}/bot/personal`)
export const saveBotPreference = (groupId, preference) => authApi.put(`/api/im/groups/${groupId}/bot/personal`, { preference })
export const queryBotPersonal = (groupId, payload) => authApi.post(`/api/im/groups/${groupId}/bot/personal/query`, payload)
export const fetchGlobalBotInfo = () => authApi.get('/api/im/global-bot/info')
