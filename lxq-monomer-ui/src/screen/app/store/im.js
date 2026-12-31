import { defineStore } from 'pinia'
import { reactive } from 'vue'
import {
  castImGroupVote,
  closeImGroupVote,
  confirmImGroupTask,
  createImConversation,
  createImFederatedDirectConversation,
  createImGroup,
  createImGroupTask,
  createImGroupVote,
  deleteImConversation,
  deleteImGroupConversation,
  deleteImGroupMessage,
  deleteImMessage,
  fetchImConversations,
  fetchImGroupAnnouncement,
  fetchImGroupContacts,
  fetchImGroupConversations,
  fetchImGroupFederation,
  fetchImGroupMembers,
  fetchImGroupMessages,
  fetchImGroupPins,
  fetchImGroupTask,
  fetchImGroupVote,
  fetchImMessages,
  fetchImUnread,
  fetchImUserProfile,
  fetchImUsers,
  finishImGroupTask,
  openImGroupConversation,
  patImUser,
  muteImConversation,
  muteImGroupConversation,
  pinImConversation,
  pinImGroupConversation,
  pinImGroupMessage,
  readImGroupAnnouncement,
  readImGroupMessages,
  readImMessages,
  revokeImGroupMessage,
  revokeImMessage,
  unpinImGroupMessage,
  updateImGroupAnnouncement,
  updateImGroupHeader,
  updateImGroupIdentity,
  updateImGroupTaskItem,
  uploadImAttachment,
  uploadImFile
} from '@/screen/entities/im/api'
import { buildImageContent, FILE_MESSAGE_TYPE, IMAGE_BATCH_MAX, newImageBatchId, normalizeMediaUrl, parseAttachmentContent } from '@/screen/entities/im/media'
import { canStagePicture, canSendVideoInline, validateAttachmentFile } from '@/screen/entities/im/attachmentFiles'
import { isClosedFederationOwner, isFederatedDirectConversation, usesFederatedGroupRules } from '@/screen/entities/im/federation'
import { notifyGroupEvent, notifyIncomingMessage, notifyTaskReminder } from '@/screen/features/im/notify'
import { isChatForeground } from '@/screen/features/im/chatForeground'
import { clearRecalledText, conversationDraftKey, rememberRecalledText } from '@/screen/features/im/drafts'
import { isChatPipActive, onChatPipChange } from '@/screen/features/im/chatPip'
import { useAuthStore } from '@/screen/app/store/auth'
import { useImAppearanceStore } from '@/screen/app/store/imAppearance'
import { useNotifyStore } from '@/screen/app/store/notify'
import { groupMemberName, groupNameById, hasCustomRemark } from '@/screen/entities/im/mentions'
import { useRemarkStore } from '@/screen/app/store/remark'
import {
  deletePendingImage,
  listPendingImages,
  loadPendingImage,
  savePendingImage
} from '@/screen/entities/im/pendingImages'

export function newClientMsgId() {
  return globalThis.crypto?.randomUUID?.()
    || `web-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`
}
import { getToken } from '@/screen/shared/api/token'
import { handleUnauthorized } from '@/screen/shared/api/request'

let socket = null
let socketToken = ''
let manualClose = true
let reconnectAttempts = 0
let reconnectTimer = null
let heartbeatTimer = null
/** 联系人搜索请求序号（丢弃乱序返回的旧结果） */
let userSearchSeq = 0
let readyTimer = null
let lastHeartbeatAck = 0
let refreshTimer = null
let refreshGroupContactsWithList = false
let reconnectProbe = null
let sessionRevision = 0
let conversationRequest = 0
let presenceSequence = 0
let conversationVersion = 0
let groupContactsRequest = 0
let unreadRequest = 0
let unreadInFlight
let activeHistoryRequest
let olderHistoryRequest
const pendingMessages = new Map()
const mediaDrafts = new Map()
const seenMessageIds = new Set()
const HISTORY_LIMIT = 90

function rememberMessage(identity) {
  if (!identity) return
  seenMessageIds.add(identity)
  if (seenMessageIds.size > 4096) seenMessageIds.delete(seenMessageIds.values().next().value)
}
const hiddenMessageIds = new Set()
const historyVersions = new Map()
const historyRequests = new Map()
const pendingConversationDeletes = new Map()
const pendingConversationPins = new Map()
const profileRequests = new Map()
const observedProfileUsers = new Map()
const memberRequests = new Map()
const readMarkers = new Map()
const groupHighlightScopes = new Map()
const departedGroups = new Set()
const revokedGroupMessages = new Set()
const groupTaskDetailRequests = new Map()

/* ---------------- 「正在输入」提示（单聊 2026-09-14；跨站群 2026-12-24 点名到成员） ----------------
 * 上行 typing 帧（{ receiverId }）/ group_typing 帧（{ groupId }）按 2.5s 节流上报，服务端校验归属后转推对方或群内其他成员的在线设备；
 * 下行 typing 帧 / federation_typing 群事件置位 typingByConversation（会话键 → { 成员ID → true }），
 * 按人 4s 无续报自动过期（不落库、无 ack、无补推）。 */
const typingTimers = new Map()
const federationPresenceTimers = new Map()
/** 其他站点机器人草稿的过期定时器（会话键|成员|事务 → timer） */
const draftTimers = new Map()
let typingReportedKey = ''
let typingReportedAt = 0
const TYPING_REPORT_INTERVAL = 2500
const TYPING_EXPIRE_MS = 4000

const sameId = (left, right) => left != null && right != null && String(left) === String(right)

function sameClientMessage(left, right) {
  return Boolean(left?.clientMsgId && left.clientMsgId === right.clientMsgId && sameId(left.senderId, right.senderId))
}

function sameMessage(left, right) {
  return sameId(left.msgId, right.msgId) || sameClientMessage(left, right)
}

function signedInUserId(store) {
  return store.socketUserId ?? useAuthStore().userInfo?.userId
}

/** 记住请求期间收到的完结状态，防止旧详情把任务恢复为进行中。 */
async function updateGroupTaskDetail(store, taskId, groupId, request) {
  const key = String(taskId)
  const pending = groupTaskDetailRequests.get(key) ?? { groupId, count: 0 }
  groupTaskDetailRequests.set(key, pending)
  pending.count += 1
  try {
    const detail = await request()
    if (groupTaskDetailRequests.get(key) !== pending || departedGroups.has(String(groupId))) return null
    const status = pending.status ?? store.collabTasks[taskId]?.status
    const next = detail?.status === 0 && (status === 1 || status === 2) ? { ...detail, status } : detail
    store.collabTasks = { ...store.collabTasks, [taskId]: next }
    return next
  } finally {
    pending.count -= 1
    if (pending.count === 0 && groupTaskDetailRequests.get(key) === pending) groupTaskDetailRequests.delete(key)
  }
}

/* ---------------- 单聊/群聊键命名空间（2026-09-11 群聊） ----------------
 * 群 id 与单聊会话 id 是两套自增序列：会话/消息缓存统一以 conversationId 为键，
 * 群聊项把 conversationId 归一化为 `g${groupId}` 字符串（单聊保持数字），
 * 全链路（messagesByConversation/readMarkers/IndexedDB 待发媒体/未读 map）即天然隔离。 */
const isGroupKey = (conversationId) => String(conversationId ?? '').startsWith('g')
/** 由键还原数值群ID（REST 参数用）；非群键返回 null */
const groupIdOf = (conversationId) =>
  isGroupKey(conversationId) ? Number(String(conversationId).slice(1)) : null

function hasOnlineFederatedPeer(store, groupId) {
  const bucket = store.federationOnlineByGroup?.[String(groupId)]
  return Boolean(bucket && Object.keys(bucket).length > 0)
}

/** 群会话 VO 归一化：conversationId 变为 `g${groupId}` 键，保留 groupId 数值供 REST 调用 */
function normalizeGroupConversation(item, store) {
  const conversation = { ...item, conversationId: `g${item.groupId}`, chatType: 'group' }
  if (isFederatedDirectConversation(conversation)) {
    conversation.online = Boolean(item.online || hasOnlineFederatedPeer(store, item.groupId))
  }
  const announcement = store.groupAnnouncements[item.groupId]
  if (announcement && (announcement.updatedAt ?? '') >= (item.announcementUpdatedAt ?? '')) {
    Object.assign(conversation, announcementFields(announcement))
  }
  return conversation
}

function announcementFields(announcement) {
  const preview = (announcement.content || '').replace(/\r\n?|\n/g, ' ')
  // 不在第 120 字的 UTF-16 代理对中间截断。
  const cut = /[\uD800-\uDBFF]/.test(preview.charAt(119)) ? 119 : 120
  return {
    announcementPreview: preview.slice(0, cut),
    announcementUpdatedAt: announcement.updatedAt,
    announcementUnread: announcement.unread
  }
}

function groupConversation(store, groupId) {
  return store.conversations.find((item) => sameId(item.groupId, groupId))
    || store.groupContacts.find((item) => sameId(item.groupId, groupId))
}

function applyAnnouncement(store, announcement) {
  const { groupId, updatedAt } = announcement
  const previous = store.groupAnnouncements[groupId]
  if ((previous?.updatedAt ?? '') > (updatedAt ?? '')) return previous
  store.groupAnnouncements[groupId] = announcement
  const fields = announcementFields(announcement)
  for (const list of [store.conversations, store.groupContacts]) {
    const item = list.find((entry) => sameId(entry.groupId, groupId))
    if (item && (item.announcementUpdatedAt ?? '') <= (updatedAt ?? '')) Object.assign(item, fields)
  }
  return announcement
}

// 群级作用域仅跟踪在途操作。清理后，已退出群或上一个登录态的回包不能回填缓存。
function groupHighlightScope(key) {
  if (!groupHighlightScopes.has(key)) groupHighlightScopes.set(key, {})
  return groupHighlightScopes.get(key)
}

const pinOrder = (a, b) => String(b.pinnedAt).localeCompare(String(a.pinnedAt)) || Number(b.id) - Number(a.id)
const pinIdentity = (messageId) => messageIdentity({ msgId: messageId, chatType: 'group' })

function visiblePin(pin) {
  const identity = pinIdentity(pin.messageId)
  if (hiddenMessageIds.has(identity)) return null
  return pin.revoked || revokedGroupMessages.has(identity)
    ? { ...pin, content: '', msgType: 4, revoked: true }
    : pin
}

function applyPin(store, key, messageId, pin, fromSocket = false) {
  const id = String(messageId)
  const scope = groupHighlightScopes.get(key)
  scope?.pins?.changed.add(id)
  const write = fromSocket && scope?.pinWrites?.get(id)
  if (write) write.notified = true
  const pins = store.groupPins[key] || []
  const next = pin && visiblePin(pin)
  if (!next && !pins.some((item) => sameId(item.messageId, id))) return
  const updated = pins.filter((item) => !sameId(item.messageId, id))
  if (next) updated.push(next)
  store.groupPins[key] = updated.sort(pinOrder)
}

function redactPinnedMessage(store, groupId, messageId) {
  revokedGroupMessages.add(pinIdentity(messageId))
  const key = String(groupId)
  const pin = store.groupPins[key]?.find((item) => sameId(item.messageId, messageId))
  if (pin && !pin.revoked) applyPin(store, key, messageId, pin)
}

async function changeGroupPin(store, groupId, messageId, change) {
  const key = String(groupId)
  const scope = groupHighlightScope(key)
  const writes = scope.pinWrites ??= new Map()
  const id = String(messageId)
  const write = { notified: false }
  writes.set(id, write)
  try {
    const pin = await change(groupId, messageId)
    if (groupHighlightScopes.get(key) === scope && writes.get(id) === write && !write.notified) {
      applyPin(store, key, id, pin)
    }
    return pin
  } finally {
    if (writes.get(id) === write) writes.delete(id)
  }
}

function resetGroupHighlights(store) {
  groupHighlightScopes.clear()
  store.groupAnnouncements = {}
  store.groupPins = {}
  store.groupPinsLoaded = {}
}

function upsertConversation(list, conversation) {
  const index = list.findIndex((item) => sameId(item.conversationId, conversation.conversationId))
  if (index >= 0) list.splice(index, 1, conversation)
  else list.unshift(conversation)
}

function applyConversationPin(store, conversationId, pinnedAt) {
  for (const list of [store.conversations, store.groupContacts]) {
    const item = list.find((entry) => sameId(entry.conversationId, conversationId))
    if (item) item.pinnedAt = pinnedAt ?? null
  }
}

function applyConversationMuted(store, conversationId, muted) {
  for (const list of [store.conversations, store.groupContacts]) {
    const item = list.find((entry) => sameId(entry.conversationId, conversationId))
    if (item) item.notifyMuted = Boolean(muted)
  }
}

function clearHistoryLoading(store) {
  activeHistoryRequest = undefined
  store.loadingMessages = false
  store.loadingOlder = false
}

function invalidateConversationHistory(store, conversationId) {
  const key = String(conversationId)
  store.historyLoaded[key] = false
  const request = historyRequests.get(key)
  historyRequests.delete(key)
  if (request && request === activeHistoryRequest) clearHistoryLoading(store)
}

/** 群消息 VO 归一化：键化为 `g${groupId}`；无 receiverId/status（群聊无单接收者语义） */
function normalizeGroupMessage(message) {
  return { ...message, conversationId: `g${message.groupId}`, chatType: 'group' }
}

/** 群消息是否提及本人（mentionList 含 @所有人 哨兵 -1 或本人 id） */
function mentionsMe(message, userId) {
  return Array.isArray(message?.mentionList)
    && message.mentionList.some((item) => Number(item?.userId) === -1 || sameId(item?.userId, userId))
}

function groupMentionPayload(mentions) {
  if (!mentions.length) return {}
  const mentionUserIds = [...new Set(mentions.map((item) => item.userId))]
  const mentionRanges = mentions.filter((item) => Number.isInteger(item.start) && Number.isInteger(item.end))
    .map(({ userId, start, end }) => ({ userId, start, end }))
  return mentionRanges.length ? { mentionUserIds, mentionRanges } : { mentionUserIds }
}

// 消息时间解析成时间戳再比较：本地乐观消息是 ISO 格式（含 T/Z），服务端是"yyyy-MM-dd HH:mm:ss.SSS"，
// 直接字符串比较会让失败/发送中的消息永远沉底，必须按真实时间插回时间线原位。
function timeOf(message) {
  const raw = String(message?.sendTime || '').trim()
  if (!raw) return 0
  const ms = new Date(raw.includes('T') ? raw : raw.replace(' ', 'T')).getTime()
  return Number.isNaN(ms) ? 0 : ms
}

const conversationTime = (item) => timeOf({ sendTime: item.lastMessageTime || item.createTime })
const conversationPinTime = (item) => timeOf({ sendTime: item.pinnedAt })
// 普通群聊与在线好友同档。跨站私聊复用群会话模型，仍按对方的在线状态排序。
function isPriorityChat(item) {
  if (item.chatType !== 'group') return Boolean(item.online && !item.peerBot)
  return !isFederatedDirectConversation(item) || Boolean(item.online && !item.federation?.archived)
}

/** 读取视频时长（秒，取整）：加载元数据失败/超时返回 0（视频消息 duration 可选）。 */
function readVideoDuration(file) {
  return new Promise((resolve) => {
    if (!file || typeof document === 'undefined') {
      resolve(0)
      return
    }
    const element = document.createElement('video')
    const url = URL.createObjectURL(file)
    const done = (value) => {
      element.onerror = element.onloadedmetadata = null
      URL.revokeObjectURL(url)
      element.removeAttribute('src')
      element.load?.()
      resolve(value)
    }
    const timer = window.setTimeout(() => done(0), 3000)
    element.preload = 'metadata'
    element.onloadedmetadata = () => {
      window.clearTimeout(timer)
      done(Number.isFinite(element.duration) ? Math.round(element.duration) : 0)
    }
    element.onerror = () => {
      window.clearTimeout(timer)
      done(0)
    }
    element.src = url
  })
}

function mergeMessages(existing, incoming) {
  const result = [...existing]
  incoming.forEach((message) => {
    const index = result.findIndex((item) => sameMessage(item, message))
    if (index < 0) {
      result.push(message)
      return
    }
    let previous = result[index]
    if (previous.msgId && !message.msgId) return

    // 历史中的服务端 ID 与乐观气泡的 clientMsgId 可能先以两条记录到达，确认时一并合并。
    for (let duplicate = result.length - 1; duplicate > index; duplicate--) {
      if (!sameMessage(result[duplicate], message)) continue
      previous = { ...previous, ...result[duplicate] }
      result.splice(duplicate, 1)
    }
    const merged = { ...previous, ...message }
    if (previous.federationStatus === 'confirmed' && message.federationStatus === 'pending') {
      merged.federationStatus = previous.federationStatus
      merged.federationId = previous.federationId
      merged.federationSeq = previous.federationSeq
      if (Number(previous.msgType) === 4) {
        merged.msgType = previous.msgType
        merged.content = previous.content
      }
    }
    if (previous.status != null && message.status != null && Number(previous.status) > Number(message.status)) {
      merged.status = previous.status
    }
    result[index] = merged
  })
  return result.sort((a, b) => {
    // 以本地 ID 排列已确认消息，与两个方向的游标和裁剪边界一致。
    if (a.msgId && b.msgId) return Number(a.msgId) - Number(b.msgId)
    if (a.msgId || b.msgId) return a.msgId ? -1 : 1
    return timeOf(a) - timeOf(b)
  })
}

function messageIdentity(message) {
  // 群聊消息与单聊消息 id 各自自增：身份串加 g 前缀防 seenMessageIds 跨会话类型误判重复
  const prefix = message?.chatType === 'group' ? 'g:' : ''
  if (message?.msgId) return `${prefix}id:${message.msgId}`
  if (message?.clientMsgId) return `${prefix}client:${message.senderId ?? ''}:${message.clientMsgId}`
  return ''
}

function confirmedMessage(message) {
  return { ...message, pending: false, failed: false, uploading: false, retryError: '' }
}

function buildSocketUrl() {
  const base = String(import.meta.env.VITE_SCREEN_BASE_API || '').replace(/\/+$/, '')
  const url = new URL(`${base}/ws/chat`, window.location.origin)
  url.protocol = url.protocol === 'https:' ? 'wss:' : 'ws:'
  return url.toString()
}

function clearConnectionTimers() {
  window.clearTimeout(reconnectTimer)
  window.clearTimeout(readyTimer)
  window.clearInterval(heartbeatTimer)
  reconnectTimer = null
  readyTimer = null
  heartbeatTimer = null
}

function clearPending(clientMsgId) {
  const pending = pendingMessages.get(clientMsgId)
  if (pending?.timeout) window.clearTimeout(pending.timeout)
  pendingMessages.delete(clientMsgId)
}

// 跨站图集整条发送。失败后只补传缺失的图片，重试沿用原 clientMsgId。
function imageGalleryContent(record) {
  if (!record.gallery.every((image) => image.url)) return ''
  const images = record.gallery.map((image) => ({ url: image.url }))
  return JSON.stringify({ url: images[0].url, images, ...(record.caption ? { caption: record.caption } : {}) })
}

async function uploadImageGallery(record, currentAttempt) {
  for (const image of record.gallery) {
    if (!currentAttempt()) return ''
    if (image.url) continue
    if (!(image.blob instanceof Blob)) throw new Error('图集文件已丢失，请重新选择')
    const uploaded = await uploadImFile(image.blob)
    if (!currentAttempt()) return ''
    image.url = normalizeMediaUrl(uploaded?.url)
    if (!image.url) throw new Error('上传返回的文件地址不合法')
    await savePendingImage(record)
  }
  const content = imageGalleryContent(record)
  if (content.length > 4096) throw new Error('图片地址和配文过长，无法合并发送')
  return content
}

function confirmOutgoing(store, message) {
  const id = message.clientMsgId
  if (!message.msgId || !id || !sameId(message.senderId, signedInUserId(store))) return
  const pending = pendingMessages.get(id)
  if (pending && !sameId(pending.conversationId, message.conversationId)) return
  clearPending(id)
  mediaDrafts.delete(id)
  if (Number(message.msgType) === 2) {
    const previous = store.messagesByConversation[message.conversationId]?.find((item) => sameClientMessage(item, message))
    if (previous?.gallerySize > 1 && previous.localPreview?.startsWith('blob:')) {
      URL.revokeObjectURL(previous.localPreview)
      previous.localPreview = ''
    }
  }
  if ([2, 3, 6, FILE_MESSAGE_TYPE].includes(Number(message.msgType))) deletePendingImage(id)
}

function refreshConversations(store) {
  return Promise.allSettled([store.loadConversations(), store.loadUnread()])
}

function scheduleListRefresh(store, includeGroupContacts = false, delay = 180) {
  refreshGroupContactsWithList ||= includeGroupContacts
  window.clearTimeout(refreshTimer)
  refreshTimer = window.setTimeout(() => {
    refreshTimer = null
    const refreshGroupContacts = refreshGroupContactsWithList
    refreshGroupContactsWithList = false
    refreshConversations(store)
    if (refreshGroupContacts) store.loadGroupContacts().catch(() => {})
  }, delay)
}

function sendSocketEnvelope(type, data) {
  if (!socket || socket.readyState !== WebSocket.OPEN) return false
  try {
    socket.send(JSON.stringify(data === undefined ? { type } : { type, data }))
    return true
  } catch {
    return false
  }
}

let visibilityHeartbeatBound = false

function bindVisibilityHeartbeat() {
  if (visibilityHeartbeatBound) return
  visibilityHeartbeatBound = true
  // 切到后台立即上报，返回时补一拍。
  const report = () => sendHeartbeat()
  document.addEventListener('visibilitychange', report)
  onChatPipChange(report)
}

function sendHeartbeat() {
  return sendSocketEnvelope('heartbeat', { foreground: !document.hidden || isChatPipActive() })
}

function startHeartbeat(store) {
  window.clearInterval(heartbeatTimer)
  lastHeartbeatAck = Date.now()
  bindVisibilityHeartbeat()
  sendHeartbeat()
  let lastSync = Date.now()
  heartbeatTimer = window.setInterval(() => {
    if (!socket || socket.readyState !== WebSocket.OPEN) return
    if (Date.now() - lastHeartbeatAck > 75_000) {
      socket.close(4000, '心跳超时')
      return
    }
    sendHeartbeat()
    // 漏掉离线广播或节点异常时，前台聊天列表仍能纠正状态。
    if (!document.hidden && store.conversations.length && Date.now() - lastSync >= 60_000) {
      lastSync = Date.now()
      if (!store.loadingConversations) store.loadConversations().catch(() => {})
    }
  }, 25_000)
  store.socketError = ''
}

function retryPendingMessages() {
  pendingMessages.forEach(({ payload, type }) => sendSocketEnvelope(type || 'message', payload))
}

function scheduleReconnect(store, restarting = false) {
  if (manualClose || !socketToken) return
  window.clearTimeout(reconnectTimer)
  reconnectAttempts += 1
  const baseDelay = Math.min(30_000, 1000 * 2 ** Math.min(reconnectAttempts - 1, 5))
  // 1012 表示新实例已就绪。仅首次快速重连，失败后仍按原策略退避。
  const delay = restarting && reconnectAttempts === 1
    ? Math.floor(Math.random() * 200)
    : baseDelay + Math.floor(Math.random() * 500)
  store.socketState = 'reconnecting'
  reconnectTimer = window.setTimeout(() => openSocket(store), delay)

  // 浏览器拿不到 WebSocket 握手阶段的 HTTP 401，只会收到 code=1006。
  // 用同一登录态补做一次 REST 校验；确认会话失效后立即停止重连，统一 401 处理会跳回登录页。
  if (!reconnectProbe) {
    reconnectProbe = store.loadUnread()
      .catch(() => {
        if (!getToken()) store.disconnect()
      })
      .finally(() => { reconnectProbe = null })
  }
}

function openSocket(store) {
  if (!socketToken || manualClose) return
  clearConnectionTimers()
  store.socketState = reconnectAttempts ? 'reconnecting' : 'connecting'
  store.socketError = ''
  try {
    const connectionToken = socketToken
    const currentSocket = new WebSocket(buildSocketUrl(), ['lxq-im', connectionToken])
    socket = currentSocket
    currentSocket.onopen = () => {
      if (socket !== currentSocket) return
      readyTimer = window.setTimeout(() => {
        if (store.socketState !== 'connected' && socket === currentSocket) currentSocket.close(4001, '认证响应超时')
      }, 10_000)
    }
    currentSocket.onmessage = (event) => {
      if (socket !== currentSocket) return
      try {
        store.handleSocketEnvelope(JSON.parse(event.data))
      } catch {
        store.socketError = '收到无法识别的实时消息'
      }
    }
    currentSocket.onerror = () => {
      if (socket === currentSocket) store.socketError = '实时连接异常，正在尝试恢复'
    }
    currentSocket.onclose = (event) => {
      if (socket !== currentSocket) return
      socket = null
      window.clearTimeout(readyTimer)
      window.clearInterval(heartbeatTimer)
      readyTimer = null
      heartbeatTimer = null
      store.socketState = 'disconnected'
      if (event.code === 4003) {
        handleUnauthorized(socketToken)
        return
      }
      scheduleReconnect(store, event.code === 1012)
    }
  } catch (error) {
    socket = null
    store.socketError = error?.message || '无法建立实时连接'
    scheduleReconnect(store)
  }
}

/**
 * 一对一即时聊天状态。WebSocket 保留在模块作用域，避免被 Vue 深层代理；
 * Pinia 仅保存可序列化的界面状态和服务端数据。
 */
export const useImStore = defineStore('im', {
  state: () => ({
    conversations: [],
    groupContacts: [],
    groupContactsLoaded: false,
    loadingGroupContacts: false,
    groupContactsError: '',
    users: [],
    userPage: 1,
    userHasMore: false,
    userKeyword: '',
    messagesByConversation: {},
    /** 是否已从服务端拉取过该会话的历史（恢复的失败图片/实时消息会先写缓存，不能以缓存非空判断） */
    historyLoaded: {},
    messagePageByConversation: {},
    messageHasNewer: {},
    messageHasMoreByConversation: {},
    /** 正在输入的成员（会话键 → { 成员ID → true }；typing 帧 / federation_typing 群事件置位，按人 4s 自动过期，该成员消息到达即清） */
    typingByConversation: {},
    /** 其他站点机器人正在生成的回复（会话键 → { 成员|事务 → 消息形状的草稿 }），正式消息到达或过期即清 */
    draftsByConversation: {},
    currentConversationId: null,
    readingConversationId: null,
    chatVisible: false,
    unreadTotal: 0,
    unreadLoaded: false,
    unreadLoading: false,
    unreadError: '',
    socketUserId: null,
    /** 群成员名录缓存（groupId → 成员数组）：群消息气泡的昵称/头像数据源，成员变更时失效重拉 */
    groupMembers: {},
    liveProfiles: {},
    livePresence: {},
    networkAvailable: navigator.onLine,
    /** 跨站房间实时在线成员映射（groupId -> { userId: true }），用于左侧跨站私聊列表与窗口头部同步在线态 */
    federationOnlineByGroup: {},
    unavailableProfiles: {},
    groupAnnouncements: {},
    groupPins: {},
    groupPinsLoaded: {},
    groupReadVersion: 0,
    /** 群任务详情缓存（taskId → 详情 VO）：卡片与确认弹窗共用，collab_event 实时刷新 */
    collabTasks: {},
    /** 群投票详情缓存（voteId → 详情 VO）：卡片与投票弹窗共用，collab_event 实时刷新 */
    collabVotes: {},
    loadingConversations: false,
    conversationError: '',
    loadingUsers: false,
    loadingMessages: false,
    loadingOlder: false,
    socketState: 'disconnected',
    socketError: ''
  }),
  getters: {
    presenceKnown: (state) => state.networkAvailable && state.socketState === 'connected',
    currentConversation: (state) =>
      state.conversations.find((item) => sameId(item.conversationId, state.currentConversationId)) || null,
    orderedConversations() {
      const onlineFirst = this.presenceKnown
      return [...this.conversations].sort((a, b) =>
        conversationPinTime(b) - conversationPinTime(a)
        || (onlineFirst && (Number(isPriorityChat(b)) - Number(isPriorityChat(a))))
        || conversationTime(b) - conversationTime(a))
    },
    orderedUsers: (state) => {
      const lastChat = new Map(state.conversations.filter((item) => item.chatType !== 'group')
        .map((item) => [String(item.peerUserId), conversationTime(item)]))
      return state.users.map(user => {
        const presence = state.livePresence[user.userId]
        return presence ? { ...user, online: presence.online, away: presence.away } : user
      }).sort((a, b) => Number(Boolean(b.online)) - Number(Boolean(a.online))
        || (lastChat.get(String(b.userId)) ?? 0) - (lastChat.get(String(a.userId)) ?? 0))
    },
    currentMessages(state) {
      return state.currentConversationId
        ? (state.messagesByConversation[state.currentConversationId] || [])
        : []
    },
    currentDrafts(state) {
      return Object.values(state.draftsByConversation[state.currentConversationId] || {})
    },
    groupDisplayName: (state) => (groupId, userId, fallback, federationId) => {
      const members = state.groupMembers[groupId]
      // Shadow IDs are local to a site. Resolve portable references before looking up a private remark.
      if (federationId) {
        const member = members?.find(entry => entry.federationId === federationId)
        return member ? groupMemberName(member, useRemarkStore()) : fallback
      }
      return groupNameById(members, useRemarkStore(), userId, fallback)
    },
    liveProfileFor: (state) => (profile) => {
      if (!profile?.userId) return profile
      const id = String(profile.userId)
      const latest = state.liveProfiles[id]
      const presence = state.livePresence[id]
      if (!latest && !presence) return profile
      return { ...profile, ...latest, ...(presence && { online: presence.online, away: presence.away }) }
    },
    currentHasNewer(state) {
      return Boolean(state.messageHasNewer[state.currentConversationId])
    },
    currentHasMore(state) {
      return state.currentConversationId
        ? Boolean(state.messageHasMoreByConversation[state.currentConversationId])
        : false
    }
  },
  actions: {
    updateAccess(token) {
      if (manualClose) return
      socketToken = token
      if (!socket || socket.readyState === WebSocket.CLOSED) openSocket(this)
    },
    connect(token) {
      const normalizedToken = String(token || '').trim()
      if (!normalizedToken) {
        this.disconnect()
        return
      }
      manualClose = false
      if (socketToken === normalizedToken && socket
          && (socket.readyState === WebSocket.OPEN || socket.readyState === WebSocket.CONNECTING)) return
      if (socket) {
        const previous = socket
        socket = null
        previous.close(1000, '登录状态更新')
      }
      socketToken = normalizedToken
      reconnectAttempts = 0
      openSocket(this)
    },
    // 另一台设备可能刚修改或清空备注。只重取受影响且已缓存的资料。
    async refreshFriendRemarks() {
      const userId = signedInUserId(this)
      const remarks = useRemarkStore()
      if (!userId || remarks.loading || !sameId(remarks.ownerId, userId)) return
      const revision = sessionRevision
      const previous = remarks.map
      const next = await remarks.load(userId, true)
      if (revision !== sessionRevision || !sameId(remarks.ownerId, userId)) return
      for (const id of new Set([...Object.keys(previous), ...Object.keys(next)])) {
        if (previous[id] !== next[id]) this.handleProfileChanged(id)
      }
    },
    resume() {
      if (!socketToken || manualClose) return
      if (socket?.readyState === WebSocket.OPEN && Date.now() - lastHeartbeatAck > 75_000) {
        const stale = socket
        socket = null
        stale.close(4000, '恢复前台时连接已超时')
        reconnectAttempts = 1
      }
      if (!socket) openSocket(this)
      else if (socket.readyState === WebSocket.OPEN) sendHeartbeat()
      this.refreshFriendRemarks().catch(() => {})
      refreshConversations(this)
      const id = this.currentConversationId
      // 阅读历史时保留当前位置。推送与补拉并发时沿用 loadMessages 的去重逻辑。
      if (id && this.chatVisible && !this.currentHasNewer && !this.loadingOlder && !this.loadingMessages) {
        this.loadMessages(id, true, true).catch(() => {})
      }
    },
    disconnect() {
      manualClose = true
      socketToken = ''
      reconnectAttempts = 0
      clearConnectionTimers()
      if (socket) {
        const current = socket
        socket = null
        current.close(1000, '客户端主动断开')
      }
      this.socketState = 'disconnected'
      this.socketUserId = null
    },
    resetState() {
      sessionRevision += 1
      userSearchSeq += 1
      unreadInFlight = undefined
      this.disconnect()
      window.clearTimeout(refreshTimer)
      refreshTimer = null
      refreshGroupContactsWithList = false
      pendingMessages.forEach((item) => window.clearTimeout(item.timeout))
      pendingMessages.clear()
      mediaDrafts.clear()
      seenMessageIds.clear()
      hiddenMessageIds.clear()
      revokedGroupMessages.clear()
      clearRecalledText()
      departedGroups.clear()
      groupHighlightScopes.clear()
      groupTaskDetailRequests.clear()
      historyVersions.clear()
      historyRequests.clear()
      pendingConversationDeletes.clear()
      pendingConversationPins.clear()
      profileRequests.clear()
      observedProfileUsers.clear()
      memberRequests.clear()
      activeHistoryRequest = undefined
      olderHistoryRequest = undefined
      readMarkers.clear()
      typingTimers.forEach((timer) => window.clearTimeout(timer))
      typingTimers.clear()
      federationPresenceTimers.forEach((timer) => window.clearTimeout(timer))
      federationPresenceTimers.clear()
      draftTimers.forEach((timer) => window.clearTimeout(timer))
      draftTimers.clear()
      this.$reset()
    },
    async initialize() {
      await Promise.allSettled([this.loadConversations(), unreadInFlight ?? this.loadUnread()])
    },
    // 请求发出之后到达的实时事件优先。此前的旧缓存不能遮住本次快照。
    acceptPresence(id, item, sequence) {
      if (typeof item?.online !== 'boolean') return
      if ((this.livePresence[id]?.sequence ?? -1) > sequence) return
      const online = item.online
      const away = !online && Boolean(item.away)
      this.livePresence[id] = { online, away, sequence }
      if (this.liveProfiles[id]) Object.assign(this.liveProfiles[id], { online, away })
    },
    async loadConversations() {
      const sequence = ++presenceSequence
      const revision = sessionRevision
      const request = ++conversationRequest
      const version = conversationVersion
      this.loadingConversations = true
      this.conversationError = ''
      try {
        // 单聊和群聊合并为同一份会话数据，列表通过 orderedConversations 实时排序。
        const [single, groups] = await Promise.all([fetchImConversations(), fetchImGroupConversations()])
        if (revision !== sessionRevision) return []
        if (request !== conversationRequest || version !== conversationVersion) return this.conversations
        const singleItems = (single || []).map((item) => {
          const conversation = { ...item, chatType: 'single' }
          this.acceptPresence(String(item.peerUserId), item, sequence)
          this.updateConversationProfile(conversation, String(item.peerUserId))
          return conversation
        })
        const groupItems = (groups || []).map((item) => normalizeGroupConversation(item, this))
        const newlyClosed = groupItems.filter((item) =>
          isClosedFederationOwner(item.federation)
          && !isClosedFederationOwner(groupConversation(this, item.groupId)?.federation))
        const next = [...singleItems, ...groupItems].sort((a, b) => conversationTime(b) - conversationTime(a))
        const ids = new Set(next.map((item) => String(item.conversationId)))
        this.conversations.forEach((item) => {
          if (!ids.has(String(item.conversationId))) invalidateConversationHistory(this, item.conversationId)
        })
        this.conversations = next
        // 普通摘要由服务端按查看者返回发送者名称，含其他成员的摘要才需补齐名录。
        for (const item of groupItems) {
          if (item.lastMessageMentionList?.length || [8, 12].includes(Number(item.lastMessageType))) {
            this.loadGroupMembers(item.groupId).catch(() => {})
          }
        }
        newlyClosed.forEach((item) => this.refreshClosedGroupHistory(item.groupId))
        if (this.currentConversationId && !this.currentConversation) {
          invalidateConversationHistory(this, this.currentConversationId)
          this.currentConversationId = null
        }
        return this.conversations
      } catch (error) {
        if (revision === sessionRevision && request === conversationRequest && version === conversationVersion) {
          this.conversationError = '会话暂时无法加载'
        }
        throw error
      } finally {
        if (revision === sessionRevision && request === conversationRequest) this.loadingConversations = false
      }
    },
    loadUnread() {
      const revision = sessionRevision
      const request = ++unreadRequest
      const version = conversationVersion
      this.unreadLoading = true
      this.unreadError = ''
      const inFlight = fetchImUnread().then((result) => {
        if (revision !== sessionRevision) return 0
        if (request !== unreadRequest || version !== conversationVersion) return this.unreadTotal
        this.unreadTotal = Number(result?.total || 0)
        this.unreadLoaded = true
        const counts = result?.conversations || {}
        const groupCounts = result?.groups || {}
        this.conversations.forEach((item) => {
          if (item.chatType === 'group') {
            if (Object.prototype.hasOwnProperty.call(groupCounts, item.groupId)) {
              item.unreadCount = Number(groupCounts[item.groupId] || 0)
            }
          } else if (Object.prototype.hasOwnProperty.call(counts, item.conversationId)) {
            item.unreadCount = Number(counts[item.conversationId] || 0)
          }
        })
        return this.unreadTotal
      }).catch((error) => {
        if (revision === sessionRevision && request === unreadRequest && version === conversationVersion) {
          this.unreadError = '协作未读暂时无法同步'
        }
        throw error
      }).finally(() => {
        if (unreadInFlight === inFlight) unreadInFlight = undefined
        if (revision === sessionRevision && request === unreadRequest) this.unreadLoading = false
      })
      unreadInFlight = inFlight
      return inFlight
    },
    async searchUsers(keyword = '', append = false) {
      const normalized = String(keyword || '').trim()
      const pageNum = append && normalized === this.userKeyword ? this.userPage + 1 : 1
      // 快速输入时请求可能乱序返回：只采纳最后一次发起的搜索，旧关键词的结果不得覆盖新列表
      const sequence = ++presenceSequence
      const seq = ++userSearchSeq
      this.loadingUsers = true
      try {
        const result = await fetchImUsers({ keyword: normalized || undefined, pageNum, pageSize: 30 })
        if (seq !== userSearchSeq) return this.users
        this.userKeyword = normalized
        this.userPage = Number(result?.pageNum || pageNum)
        this.userHasMore = Boolean(result?.hasMore)
        const users = (result?.records || []).map((user) => {
          this.acceptPresence(String(user.userId), user, sequence)
          return this.liveProfileFor(user)
        })
        const userMap = new Map(users.map(user => [String(user.userId), user]))
        for (const c of this.conversations) {
          if (c.chatType === 'group') continue
          const user = userMap.get(String(c.peerUserId))
          if (user) Object.assign(c, { online: user.online, away: user.away })
        }
        this.users = append ? [...this.users, ...users] : users
        return this.users
      } finally {
        if (seq === userSearchSeq) this.loadingUsers = false
      }
    },
    async loadGroupContacts() {
      const revision = sessionRevision
      const request = ++groupContactsRequest
      this.loadingGroupContacts = true
      this.groupContactsError = ''
      try {
        const groups = await fetchImGroupContacts()
        if (revision !== sessionRevision || request !== groupContactsRequest) return this.groupContacts
        this.groupContacts = (groups || []).map((item) => normalizeGroupConversation(item, this))
        this.groupContactsLoaded = true
        return this.groupContacts
      } catch (error) {
        if (revision === sessionRevision && request === groupContactsRequest) {
          this.groupContactsError = '群聊暂时无法加载'
        }
        throw error
      } finally {
        if (revision === sessionRevision && request === groupContactsRequest) this.loadingGroupContacts = false
      }
    },
    /** 资料卡和选人弹层登记正在显示的用户，其他变更无需在本机拉取。 */
    trackProfileUsers(userIds) {
      const ids = [...new Set(userIds.map(String).filter((id) => /^[1-9]\d*$/.test(id)))]
      const revision = sessionRevision
      for (const id of ids) observedProfileUsers.set(id, (observedProfileUsers.get(id) || 0) + 1)
      return () => {
        if (revision !== sessionRevision) return
        for (const id of ids) {
          const count = observedProfileUsers.get(id)
          if (count > 1) observedProfileUsers.set(id, count - 1)
          else observedProfileUsers.delete(id)
        }
      }
    },
    async loadUserProfile(userId, force = false) {
      const id = String(userId)
      if (!/^[1-9]\d*$/.test(id)) return null
      if (!force && profileRequests.has(id)) return profileRequests.get(id)

      const revision = sessionRevision
      const sequence = ++presenceSequence
      const request = fetchImUserProfile(id).then((profile) => {
        if (revision !== sessionRevision) return null
        const latest = profileRequests.get(id)
        if (latest !== request) return latest ?? this.liveProfiles[id] ?? null
        if (sameId(profile?.userId, id)) {
          this.acceptPresence(id, profile, sequence)
          this.applyUserProfile({
            ...profile, online: this.livePresence[id]?.online ?? profile.online, away: this.livePresence[id]?.away ?? profile.away
          }, true)
        }
        return profile
      }).catch((error) => {
        if (revision !== sessionRevision) return null
        if (profileRequests.get(id) !== request) return this.liveProfiles[id] ?? null
        throw error
      }).finally(() => {
        if (profileRequests.get(id) === request) profileRequests.delete(id)
      })
      profileRequests.set(id, request)
      return request
    },
    handleProfileChanged(userId) {
      const id = String(userId)
      if (!/^[1-9]\d*$/.test(id)) return
      // 默认群头像是当前群成员头像的拼图，成员还可能是首次设置头像。
      const conversationsHaveMosaics = this.conversations.some((item) => item.chatType === 'group' && !item.groupAvatar)
      const contactsHaveMosaics = this.groupContacts.some((item) => !item.groupAvatar)
      if (conversationsHaveMosaics || contactsHaveMosaics) scheduleListRefresh(this, contactsHaveMosaics)
      const relevant = sameId(signedInUserId(this), id) || observedProfileUsers.has(id) || profileRequests.has(id)
        || Object.hasOwn(this.liveProfiles, id) || Object.hasOwn(this.unavailableProfiles, id)
        || this.users.some((user) => sameId(user.userId, id))
        || this.conversations.some((conversation) => sameId(conversation.peerUserId, id) || sameId(conversation.lastSenderId, id))
        || Object.values(this.groupMembers).some((members) => members.some((member) => sameId(member.userId, id)))
      if (!relevant) return
      const revision = sessionRevision
      this.loadUserProfile(id, true).catch((error) => {
        if (revision !== sessionRevision || Number(error?.code) !== 404) return
        delete this.liveProfiles[id]
        delete this.livePresence[id]
        this.unavailableProfiles[id] = true
        this.users = this.users.filter((user) => !sameId(user.userId, id))
        scheduleListRefresh(this)
        for (const [groupId, members] of Object.entries(this.groupMembers)) {
          if (members.some((member) => sameId(member.userId, id))) this.loadGroupMembers(groupId, true).catch(() => {})
        }
      })
    },
    updateConversationProfile(conversation, id) {
      const profile = this.liveProfiles[id]
      if (conversation.chatType === 'group') {
        if (isFederatedDirectConversation(conversation) && sameId(conversation.directPeerUserId, id)) {
          conversation.groupName = profile?.remark || profile?.nickName || conversation.groupName
          if (profile?.avatar) conversation.groupAvatar = profile.avatar
        }
        if (!sameId(conversation.lastSenderId, id)) return
        const member = this.groupMembers[conversation.groupId]?.find((entry) => sameId(entry.userId, id))
        if (member) conversation.lastSenderNickName = groupMemberName(member, useRemarkStore())
        else if (profile?.customRemark) conversation.lastSenderNickName = profile.remark
        else if (profile && !this.groupMembers[conversation.groupId] && !isFederatedDirectConversation(conversation)) {
          this.loadGroupMembers(conversation.groupId).catch(() => {})
        }
        return
      }
      if (!sameId(conversation.peerUserId, id)) return
      conversation.peerUserName = profile?.userName ?? conversation.peerUserName
      conversation.peerNickName = profile?.nickName ?? conversation.peerNickName
      conversation.peerRemark = profile?.remark ?? conversation.peerRemark
      conversation.peerAvatar = profile?.avatar ?? conversation.peerAvatar
      conversation.online = this.livePresence[id]?.online ?? conversation.online ?? profile?.online
      conversation.away = this.livePresence[id]?.away ?? conversation.away ?? profile?.away
    },
    /** 保存结果和实时重取共用一份资料，避免已打开的会话、列表和卡片各自滞后。 */
    applyUserProfile(profile, fromRead = false) {
      if (!profile?.userId) return
      const id = String(profile.userId)
      delete this.unavailableProfiles[id]
      const latest = { ...this.liveProfiles[id], ...profile }
      if (Object.hasOwn(profile, 'remark')) {
        latest.customRemark = hasCustomRemark({ ...latest, customRemark: profile.customRemark })
      }
      this.liveProfiles[id] = latest
      if (Object.hasOwn(latest, 'remark')) useRemarkStore().applyProfile(latest)

      const assignUser = (target) => {
        if (!target || !sameId(target.userId, id)) return
        Object.assign(target, {
          userName: latest.userName ?? target.userName,
          nickName: latest.nickName ?? target.nickName,
          remark: latest.remark ?? target.remark,
          customRemark: latest.customRemark ?? target.customRemark,
          avatar: latest.avatar ?? target.avatar,
          online: this.livePresence[id]?.online ?? latest.online ?? target.online,
          away: this.livePresence[id]?.away ?? latest.away ?? target.away
        })
      }
      this.users.forEach(assignUser)
      Object.values(this.groupMembers).forEach((members) => (members || []).forEach(assignUser))
      for (const conversation of [...this.conversations, ...this.groupContacts]) {
        this.updateConversationProfile(conversation, id)
      }
      const auth = useAuthStore()
      if (sameId(auth.userInfo?.userId, id)) {
        for (const field of ['userName', 'nickName', 'avatar', 'sex', 'email', 'phonenumber']) {
          if (Object.hasOwn(profile, field)) auth.userInfo[field] = profile[field]
        }
      }
      if (!fromRead) this.loadUserProfile(id, true).catch(() => {})
    },
    async startConversation(userId) {
      const revision = sessionRevision
      const conversation = { ...(await createImConversation(userId)), chatType: 'single' }
      if (revision !== sessionRevision) return null
      this.updateConversationProfile(conversation, String(userId))
      pendingConversationDeletes.delete(String(conversation.conversationId))
      conversationVersion += 1
      upsertConversation(this.conversations, conversation)
      this.loadUnread().catch(() => {})
      return conversation
    },
    async startFederatedDirectConversation(address) {
      const revision = sessionRevision
      const group = await createImFederatedDirectConversation(address)
      if (revision !== sessionRevision) return null
      const conversation = normalizeGroupConversation(group, this)
      pendingConversationDeletes.delete(conversation.conversationId)
      conversationVersion += 1
      upsertConversation(this.conversations, conversation)
      this.loadUnread().catch(() => {})
      return conversation
    },
    async openGroup(groupId) {
      const key = String(groupId)
      const scope = groupHighlightScope(key)
      const group = await openImGroupConversation(groupId)
      if (groupHighlightScopes.get(key) !== scope) return null
      departedGroups.delete(key)
      const conversation = normalizeGroupConversation(group, this)
      pendingConversationDeletes.delete(conversation.conversationId)
      conversationVersion += 1
      upsertConversation(this.conversations, conversation)
      upsertConversation(this.groupContacts, conversation)
      this.loadUnread().catch(() => {})
      return conversation
    },
    /** 发起群聊：建群成功后置顶，由聊天页打开。 */
    async startGroup(payload) {
      const revision = sessionRevision
      const group = await createImGroup(payload)
      if (revision !== sessionRevision) return null
      const conversation = normalizeGroupConversation(group, this)
      conversationVersion += 1
      upsertConversation(this.conversations, conversation)
      upsertConversation(this.groupContacts, conversation)
      return conversation
    },
    async updateGroupHeader(groupId, changes) {
      const revision = sessionRevision
      await updateImGroupHeader(groupId, changes)
      if (revision !== sessionRevision || departedGroups.has(String(groupId))) return
      for (const item of [...this.conversations, ...this.groupContacts]) {
        if (sameId(item.groupId, groupId)) Object.assign(item, changes)
      }
      if (this.loadingConversations || this.loadingGroupContacts) {
        if (this.loadingConversations) conversationVersion += 1
        if (this.loadingGroupContacts) groupContactsRequest += 1
        scheduleListRefresh(this, this.loadingGroupContacts)
      }
    },
    updateGroupFederation({ groupId, federation, memberCount }) {
      const previous = groupConversation(this, groupId)?.federation
      if (previous?.archived && !federation?.archived) return
      const changed = (previous?.role ?? null) !== (federation?.role ?? null)
        || Boolean(previous?.archived) !== Boolean(federation?.archived)
      for (const conversation of [...this.conversations, ...this.groupContacts]) {
        if (!sameId(conversation.groupId, groupId)) continue
        conversation.federation = federation
        if (memberCount != null) conversation.memberCount = memberCount
      }
      if (!changed) return
      if (this.loadingConversations) conversationVersion += 1
      if (this.loadingGroupContacts) groupContactsRequest += 1
      scheduleListRefresh(this, this.groupContactsLoaded || this.loadingGroupContacts)
      if (this.groupMembers[groupId] || sameId(this.currentConversationId, `g${groupId}`)) {
        this.loadGroupMembers(groupId, true).catch(() => {})
      }
      if (isClosedFederationOwner(federation)) this.refreshClosedGroupHistory(groupId)
    },
    refreshClosedGroupHistory(groupId) {
      const key = `g${groupId}`
      if (this.messagesByConversation[key]) this.mergeConversationMessages(key, [])
      invalidateConversationHistory(this, key)
      if (sameId(this.currentConversationId, key)) this.loadMessages(key, true, true).catch(() => {})
    },
    mergeConversationMessages(conversationId, incoming, existing = this.messagesByConversation[conversationId] || [], prepend = false) {
      incoming.forEach((message) => {
        if (message.federationTxnId) this.dropDraft(String(conversationId), `${message.senderId}|${message.federationTxnId}`)
      })
      const merged = mergeMessages(existing, incoming)
      // 只裁剪已落库的记录，保留上传中、失败及待确认消息。
      const confirmed = merged.filter(item => item.msgId && !item.failed && !item.pending)
      if (confirmed.length > HISTORY_LIMIT) {
        const discarded = new Set(prepend ? confirmed.slice(HISTORY_LIMIT) : confirmed.slice(0, -HISTORY_LIMIT))
        if (prepend) this.messageHasNewer[conversationId] = true
        else this.messageHasMoreByConversation[conversationId] = true
        this.messagesByConversation[conversationId] = merged.filter(item => !discarded.has(item))
      } else {
        this.messagesByConversation[conversationId] = merged
      }
    },
    /** 群成员名录（群消息气泡昵称/头像 + 群管理抽屉共用）；成员变更后 force 重拉。 */
    async loadGroupMembers(groupId, force = false) {
      if (!force && this.groupMembers[groupId]) return this.groupMembers[groupId]
      const revision = sessionRevision
      const id = String(groupId)
      if (!force && memberRequests.has(id)) return memberRequests.get(id)
      const request = fetchImGroupMembers(groupId).then((list) => {
        if (revision !== sessionRevision || departedGroups.has(id)) return []
        const latest = memberRequests.get(id)
        if (latest !== request) return latest ?? this.groupMembers[id] ?? []
        const members = (list || []).map((member) => {
          const profile = this.liveProfileFor(member)
          const isOnline = member.federationId && (
            federationPresenceTimers.has(`${id}:${member.userId}`)
            || Boolean(this.federationOnlineByGroup?.[id]?.[String(member.userId)])
          )
          return isOnline ? { ...profile, online: true } : profile
        })
        this.groupMembers = { ...this.groupMembers, [id]: members }
        return members
      }).finally(() => {
        if (memberRequests.get(id) === request) memberRequests.delete(id)
      })
      memberRequests.set(id, request)
      return request
    },
    /* ---------------- 群协作：成员身份 / 任务 / 投票（2026-12-09） ---------------- */
    /** 更新我的群昵称并同步成员名录。 */
    async updateMyGroupIdentity(groupId, payload) {
      const revision = sessionRevision
      const identity = await updateImGroupIdentity(groupId, payload)
      if (revision === sessionRevision) {
        const member = this.groupMembers[groupId]?.find((entry) => sameId(entry.userId, identity.userId))
        if (member) {
          member.groupNickname = identity.groupNickname
          for (const conversation of [...this.conversations, ...this.groupContacts]) {
            if (sameId(conversation.groupId, groupId)) this.updateConversationProfile(conversation, String(identity.userId))
          }
        }
      }
      return identity
    },
    /** 聊天卡片优先使用任务缓存，打开详情时重新请求。 */
    async ensureGroupTask(taskId, groupId) {
      return this.collabTasks[taskId] ?? this.refreshGroupTask(taskId, groupId)
    },
    async refreshGroupTask(taskId, groupId = this.collabTasks[taskId]?.groupId) {
      if (!groupId || departedGroups.has(String(groupId))) return null
      return updateGroupTaskDetail(this, taskId, groupId, () => fetchImGroupTask(groupId, taskId))
    },
    /** 创建群任务（聊天流卡片消息经 WS group_message 到达）。 */
    async createGroupTask(groupId, payload) {
      return createImGroupTask(groupId, payload)
    },
    async confirmGroupTask(taskId, groupId = this.collabTasks[taskId]?.groupId) {
      if (!groupId) throw new Error('任务状态已变化，请重新打开详情后确认')
      return updateGroupTaskDetail(this, taskId, groupId, () => confirmImGroupTask(groupId, taskId))
    },
    async updateGroupTaskItem(taskId, itemId, done, groupId = this.collabTasks[taskId]?.groupId) {
      return updateGroupTaskDetail(this, taskId, groupId, () => updateImGroupTaskItem(groupId, taskId, itemId, done))
    },
    async finishGroupTask(taskId, cancel = false, groupId = this.collabTasks[taskId]?.groupId) {
      if (!groupId) throw new Error('任务状态已变化，请重新打开详情后操作')
      return updateGroupTaskDetail(this, taskId, groupId, () => finishImGroupTask(groupId, taskId, cancel))
    },
    /** 聊天卡片优先使用投票缓存，打开详情时重新请求。 */
    async ensureGroupVote(voteId, groupId) {
      return this.collabVotes[voteId] ?? this.refreshGroupVote(voteId, groupId)
    },
    async refreshGroupVote(voteId, groupId = this.collabVotes[voteId]?.groupId) {
      if (!groupId || departedGroups.has(String(groupId))) return null
      const revision = sessionRevision
      const detail = await fetchImGroupVote(groupId, voteId)
      if (revision !== sessionRevision || departedGroups.has(String(groupId))) return null
      this.collabVotes = { ...this.collabVotes, [voteId]: detail }
      return detail
    },
    async createGroupVote(groupId, payload) {
      return createImGroupVote(groupId, payload)
    },
    /** 投票/改票：返回最新统计。 */
    async castGroupVote(voteId, optionIds, groupId = this.collabVotes[voteId]?.groupId) {
      if (!groupId) throw new Error('投票状态已变化，请重新打开详情后投票')
      const detail = await castImGroupVote(groupId, voteId, optionIds)
      this.collabVotes = { ...this.collabVotes, [voteId]: detail }
      return detail
    },
    async closeGroupVote(voteId, groupId = this.collabVotes[voteId]?.groupId) {
      if (!groupId) throw new Error('投票状态已变化，请重新打开详情后操作')
      const detail = await closeImGroupVote(groupId, voteId)
      this.collabVotes = { ...this.collabVotes, [voteId]: detail }
      return detail
    },
    /** 群解散/退群时清掉该群的协作缓存（与成员名录同生命周期）。 */
    clearCollabForGroup(groupId) {
      groupTaskDetailRequests.forEach((request, taskId) => {
        if (sameId(request.groupId, groupId)) groupTaskDetailRequests.delete(taskId)
      })
      const tasks = { ...this.collabTasks }
      Object.keys(tasks).forEach((taskId) => {
        if (sameId(tasks[taskId]?.groupId, groupId)) delete tasks[taskId]
      })
      this.collabTasks = tasks
      const votes = { ...this.collabVotes }
      Object.keys(votes).forEach((voteId) => {
        if (sameId(votes[voteId]?.groupId, groupId)) delete votes[voteId]
      })
      this.collabVotes = votes
    },
    /**
     * 群协作事件帧（collab_event）：任务确认/提醒、投票进度/截止的实时同步。
     * 缓存命中即用事件统计热更（弹窗名单下次打开重拉），缓存未命中不主动拉详情。
     */
    handleCollabEvent(data) {
      if (!data?.event) return
      const payload = data.data || {}
      if (data.event === 'task_confirmed' && data.taskId) {
        const task = this.collabTasks[data.taskId]
        if (task) {
          task.confirmedCount = Math.max(task.confirmedCount, Number(payload.confirmedCount ?? task.confirmedCount))
          task.pendingCount = Math.min(task.pendingCount, Number(payload.pendingCount ?? task.pendingCount))
          const mine = (task.confirms || []).find((item) => sameId(item.userId, payload.userId))
          if (mine) {
            mine.confirmed = true
            mine.confirmTime = mine.confirmTime || new Date().toISOString()
          }
          if (sameId(payload.userId, signedInUserId(this))) task.myConfirmed = true
          this.collabTasks = { ...this.collabTasks, [data.taskId]: { ...task } }
        }
        return
      }
      if (data.event === 'task_item_changed' && data.taskId) {
        const task = this.collabTasks[data.taskId]
        if (task && payload.item) {
          const items = (task.items || []).map((item) => sameId(item.itemId, payload.item.itemId) ? payload.item : item)
          this.collabTasks = { ...this.collabTasks, [data.taskId]: { ...task, items, itemDoneCount: payload.itemDoneCount } }
        }
        return
      }
      if (data.event === 'task_remind' && data.taskId) {
        const task = this.collabTasks[data.taskId]
        if (task) task.remindSent = true
        notifyTaskReminder(`群任务提醒：「${payload.title || ''}」到点了，记得确认`)
        return
      }
      if ((data.event === 'task_finished' || data.event === 'vote_closed') && (data.taskId || data.voteId)) {
        const key = data.taskId || data.voteId
        const status = data.taskId ? Number(payload.status ?? 1) : 1
        const cache = data.taskId ? this.collabTasks : this.collabVotes
        const cached = cache[key]
        if (data.taskId) {
          const pending = groupTaskDetailRequests.get(String(data.taskId))
          if (pending) pending.status = status
        }
        if (cached) {
          cached.status = status
          this.collabTasks = { ...this.collabTasks }
          this.collabVotes = { ...this.collabVotes }
          // 跨站截止回调可能和最后几张票一起补发，重新获取最终名单。
          if (data.event === 'vote_closed' && cached.federated) this.refreshGroupVote(key).catch(() => {})
        }
        return
      }
      if (data.event === 'vote_updated' && this.collabVotes[data.voteId]) {
        // 进度事件不带明细统计，刷新已加载的投票详情。
        this.refreshGroupVote(data.voteId).catch(() => {})
      }
    },
    /* ---------------- 群公告 / 群置顶（远程 2026-12 功能） ---------------- */
    async loadGroupAnnouncement(groupId, force = false) {
      const key = String(groupId)
      const cached = this.groupAnnouncements[key]
      if (!force && cached && (cached.updatedAt ?? '') >= (groupConversation(this, groupId)?.announcementUpdatedAt ?? '')) {
        return cached
      }
      const scope = groupHighlightScope(key)
      if (scope.announcement) return scope.announcement
      scope.announcement = fetchImGroupAnnouncement(groupId).then((result) => {
        if (groupHighlightScopes.get(key) !== scope || !result?.groupId) return null
        const current = this.groupAnnouncements[key]
        // 同版本在途期间刚确认已读，旧请求的未读结果不能把红点点回来。
        if (current !== cached && current?.updatedAt === result.updatedAt && !current?.unread && result.unread) return current
        return applyAnnouncement(this, result)
      }).finally(() => { scope.announcement = null })
      return scope.announcement
    },
    async saveGroupAnnouncement(groupId, content) {
      const key = String(groupId)
      const scope = groupHighlightScope(key)
      const result = await updateImGroupAnnouncement(groupId, content)
      if (groupHighlightScopes.get(key) !== scope) return null
      return applyAnnouncement(this, result)
    },
    async markGroupAnnouncementRead(groupId, updatedAt) {
      const key = String(groupId)
      const cached = this.groupAnnouncements[key]
      if (!cached?.unread || cached.updatedAt !== updatedAt) return
      const scope = groupHighlightScope(key)
      await readImGroupAnnouncement(groupId, updatedAt)
      const current = this.groupAnnouncements[key]
      if (groupHighlightScopes.get(key) === scope && current?.updatedAt === updatedAt) {
        applyAnnouncement(this, { ...current, unread: false })
      }
    },
    async loadGroupPins(groupId, force = false) {
      const key = String(groupId)
      if (!force && this.groupPinsLoaded[key]) return this.groupPins[key]
      const scope = groupHighlightScope(key)
      if (scope.pins) return scope.pins.promise
      const request = { changed: new Set() }
      scope.pins = request
      request.promise = fetchImGroupPins(groupId).then((pins) => {
        if (groupHighlightScopes.get(key) !== scope) return []
        // 仅用在途变更覆盖同一 messageId；REST 仍负责补齐未受影响的旧置顶。
        const merged = new Map()
        for (const raw of pins || []) {
          const id = String(raw.messageId)
          if (request.changed.has(id)) continue
          const pin = visiblePin(raw)
          if (pin) merged.set(id, pin)
        }
        for (const pin of this.groupPins[key] || []) {
          const id = String(pin.messageId)
          if (request.changed.has(id)) merged.set(id, pin)
        }
        this.groupPins[key] = [...merged.values()].sort(pinOrder)
        this.groupPinsLoaded[key] = true
        return this.groupPins[key]
      }).finally(() => { scope.pins = null })
      return request.promise
    },
    pinGroupMessage(groupId, messageId) {
      return changeGroupPin(this, groupId, messageId, pinImGroupMessage)
    },
    unpinGroupMessage(groupId, messageId) {
      return changeGroupPin(this, groupId, messageId, unpinImGroupMessage)
    },
    async selectConversation(conversationId) {
      const revision = sessionRevision
      if (!sameId(this.currentConversationId, conversationId)) clearHistoryLoading(this)
      this.currentConversationId = conversationId
      // 群会话：同步预热成员名录（气泡昵称/头像映射），不阻塞消息加载
      const groupId = groupIdOf(conversationId)
      if (groupId) {
        this.loadGroupMembers(groupId).catch(() => {})
        if (!isFederatedDirectConversation(this.currentConversation)) {
          this.loadGroupAnnouncement(groupId).catch(() => {})
          this.loadGroupPins(groupId).catch(() => {})
        }
      }
      // 以"是否拉取过服务端历史"为准：失败图片恢复、实时消息会预先写入消息缓存，
      // 若按缓存是否为空判断会跳过历史加载，导致会话里只显示本地消息。
      if (!this.historyLoaded[conversationId] || this.messageHasNewer[conversationId]) await this.loadMessages(conversationId, true)
      if (revision === sessionRevision && sameId(this.currentConversationId, conversationId)
        && isChatForeground()) {
        await this.markRead(conversationId)
      }
    },
    cancelHistoryJump(conversationId) {
      const key = String(conversationId)
      const request = historyRequests.get(key)
      if (request?.cursor !== 'around') return
      historyRequests.delete(key)
      if (request === activeHistoryRequest) clearHistoryLoading(this)
    },
    async loadMessages(conversationId, reset = false, keepCached = false, options = {}) {
      const { cursor = reset ? 'latest' : 'before', target } = options
      const messages = this.messagesByConversation[conversationId] || []
      const anchorId = target ?? (cursor === 'after' ? messages.findLast(item => item.msgId)?.msgId
        : cursor === 'before' ? messages.find(item => item.msgId)?.msgId : undefined)
      if (cursor !== 'latest' && !anchorId) return []
      const revision = sessionRevision
      const key = String(conversationId)
      const version = historyVersions.get(key)
      const request = { cursor, arrivals: [] }
      historyRequests.set(key, request)
      activeHistoryRequest = request
      const pageNum = reset ? 1 : Number(this.messagePageByConversation[conversationId] || 0) + 1
      const replaceWindow = reset && (!keepCached || this.messageHasNewer[key])
      this.loadingMessages = reset
      this.loadingOlder = !reset
      try {
        const groupId = groupIdOf(conversationId)
        const params = { pageNum, pageSize: 30, cursor, anchorId }
        const result = groupId
          ? await fetchImGroupMessages({ groupId, ...params })
          : await fetchImMessages({ conversationId, ...params })
        if (revision !== sessionRevision || historyRequests.get(key) !== request) return []
        const historyChanged = version !== historyVersions.get(key)
        if (historyChanged && !reset) return []
        const records = (result?.records || []).map((message) =>
          confirmedMessage(groupId ? normalizeGroupMessage(message) : message))
          .filter((message) => !hiddenMessageIds.has(messageIdentity(message)))
        // 原文不可见时保持当前窗口和阅读位置。
        if (cursor === 'around' && !records.some(item => sameId(item.msgId, target))) return []
        records.forEach((message) => {
          const identity = messageIdentity(message)
          rememberMessage(identity)
          confirmOutgoing(this, message)
          if (groupId && Number(message.msgType) === 4) redactPinnedMessage(this, groupId, message.msgId)
        })
        const cached = this.messagesByConversation[conversationId] || []
        if (cursor !== 'after') this.messageHasMoreByConversation[key] = Boolean(result?.hasMore)
        if (cursor !== 'before') this.messageHasNewer[key] = Boolean(result?.hasNewer)
        // 旧窗口不能拼接跨越空档的推送，否则下一页会从错误的位置开始。
        const retained = replaceWindow ? cached.filter(item => item.pending || item.failed) : cached
        // 末页查库后、回包前收到的推送不会出现在查询结果中。
        const arrivals = this.messageHasNewer[key] ? [] : request.arrivals.filter(item =>
          !hiddenMessageIds.has(messageIdentity(item)))
        this.mergeConversationMessages(conversationId, records.concat(arrivals), retained, cursor === 'before')
        this.messagePageByConversation[conversationId] = historyChanged ? 0 : Number(result?.pageNum || pageNum)
        if (reset) this.historyLoaded[conversationId] = true
        return records
      } finally {
        if (revision === sessionRevision) {
          if (historyRequests.get(key) === request) historyRequests.delete(key)
          if (activeHistoryRequest === request) clearHistoryLoading(this)
        }
      }
    },
    loadNewer() {
      if (this.loadingOlder || this.loadingMessages || !this.currentHasNewer) return Promise.resolve([])
      return this.loadMessages(this.currentConversationId, false, false, { cursor: 'after' })
    },
    loadOlder() {
      const id = this.currentConversationId
      if (sameId(olderHistoryRequest?.id, id) && this.loadingOlder) return olderHistoryRequest.promise
      if (!id || this.loadingMessages || this.loadingOlder || !this.currentHasMore) return Promise.resolve([])
      const request = { id }
      olderHistoryRequest = request
      request.promise = this.loadMessages(id, false).finally(() => {
        if (olderHistoryRequest === request) olderHistoryRequest = undefined
      })
      return request.promise
    },
    applyReadLocally(conversationId) {
      const conversation = this.conversations.find((item) => sameId(item.conversationId, conversationId))
      if (!conversation) return
      this.unreadTotal = Math.max(0, this.unreadTotal - Number(conversation.unreadCount || 0))
      conversation.unreadCount = 0
      // 两个"有人@我"标记一并清：服务端镜像 mentionUnread（列表刷新带入的）
      // 与实时帧本地置位的 mentionedMeUnread——只清其一会让红标残留到下次列表刷新
      conversation.mentionUnread = false
      conversation.mentionedMeUnread = false
    },
    async markRead(conversationId = this.currentConversationId) {
      if (!conversationId || this.messageHasNewer[conversationId] || !this.chatVisible || !isChatForeground()) return
      const groupId = groupIdOf(conversationId)
      if (groupId && !sameId(this.currentConversationId, conversationId)) return
      const messages = this.messagesByConversation[conversationId] || []
      // 群聊"他人最新消息"按 senderId!=本人 判定（群消息无 receiverId）
      const newestIncomingId = [...messages].reverse().find((message) =>
        groupId ? !sameId(message.senderId, this.socketUserId)
          : sameId(message.receiverId, this.socketUserId))?.msgId || 0
      const marker = `${conversationId}:${newestIncomingId}`
      if (readMarkers.get(conversationId) === marker) {
        this.applyReadLocally(conversationId)
        return
      }
      readMarkers.set(conversationId, marker)
      this.applyReadLocally(conversationId)
      if (groupId) {
        if (this.socketState === 'connected' && sendSocketEnvelope('group_read', { groupId })) return
        try {
          await readImGroupMessages(groupId)
        } catch (error) {
          readMarkers.delete(conversationId)
          throw error
        }
        return
      }
      if (this.socketState === 'connected' && sendSocketEnvelope('read', { conversationId })) return
      try {
        await readImMessages(conversationId)
      } catch (error) {
        readMarkers.delete(conversationId)
        throw error
      }
    },
    /** 输入时每 2.5 秒至多上报一次，连接断开时直接跳过。 */
    reportTyping() {
      const conversation = this.currentConversation
      if (!conversation) return
      const group = conversation.chatType === 'group'
      if (group && (!usesFederatedGroupRules(conversation.federation) || conversation.federation?.archived)) return
      const key = String(conversation.conversationId)
      if (typingReportedKey !== key) {
        typingReportedKey = key
        typingReportedAt = 0
      }
      const now = Date.now()
      if (now - typingReportedAt < TYPING_REPORT_INTERVAL) return
      const sent = group
        ? sendSocketEnvelope('group_typing', { groupId: conversation.groupId })
        : sendSocketEnvelope('typing', { receiverId: conversation.peerUserId })
      if (!sent) return
      typingReportedAt = now
    },
    /** 下行 typing 帧 / federation_typing 群事件：置位该成员输入中，4 秒无续报自动过期（该成员消息到达也会即清）。 */
    markTyping(conversationId, userId, ttl = TYPING_EXPIRE_MS) {
      const key = String(conversationId ?? '')
      if (!key) return
      const member = String(userId ?? '')
      const timerKey = `${key}|${member}`
      this.typingByConversation = {
        ...this.typingByConversation,
        [key]: { ...this.typingByConversation[key], [member]: true }
      }
      const previous = typingTimers.get(timerKey)
      if (previous) window.clearTimeout(previous)
      typingTimers.set(timerKey, window.setTimeout(() => {
        typingTimers.delete(timerKey)
        this.clearTyping(key, member)
      }, ttl))
    },
    /** 清除输入中提示（含过期定时器）：给 userId 只清该成员，不给则清整个会话。 */
    clearTyping(conversationId, userId) {
      const key = String(conversationId ?? '')
      const member = userId == null ? '' : String(userId)
      const dropTimer = (timerKey) => {
        const timer = typingTimers.get(timerKey)
        if (timer) window.clearTimeout(timer)
        typingTimers.delete(timerKey)
      }
      if (member) {
        dropTimer(`${key}|${member}`)
      } else {
        typingTimers.forEach((_timer, timerKey) => {
          if (timerKey.startsWith(`${key}|`)) dropTimer(timerKey)
        })
      }
      const typing = this.typingByConversation[key]
      if (!typing || (member && !Object.prototype.hasOwnProperty.call(typing, member))) return
      if (member) {
        const { [member]: _dropped, ...others } = typing
        // 群里还有别人在输入时保留其余成员，没人了才摘掉整条会话键
        if (Object.keys(others).length) {
          this.typingByConversation = { ...this.typingByConversation, [key]: others }
          return
        }
      }
      const { [key]: _dropped, ...rest } = this.typingByConversation
      this.typingByConversation = rest
    },
    /** 其他站点机器人的草稿（federation_draft 群事件）：正文是全文，按 rev 只保留最新的一版。 */
    applyFederatedDraft(groupId, data) {
      const key = `g${groupId}`
      const { txnId, rev, content } = data.draft || {}
      if (!txnId || !data.memberUserId) return
      const draft = `${data.memberUserId}|${txnId}`
      if (!data.active) {
        this.dropDraft(key, draft)
        return
      }
      const previous = this.draftsByConversation[key]?.[draft]
      if (previous && Number(rev) <= previous.rev) return
      if (this.messagesByConversation[key]?.some((item) => item.federationTxnId === txnId && sameId(item.senderId, data.memberUserId))) return
      if (!content) return
      this.clearTyping(key, data.memberUserId)
      const member = this.groupMembers[groupId]?.find((item) => sameId(item.userId, data.memberUserId))
      this.draftsByConversation = {
        ...this.draftsByConversation,
        [key]: {
          ...this.draftsByConversation[key],
          [draft]: {
            draft: true, rev: Number(rev), conversationId: key, chatType: 'group', groupId: data.groupId,
            clientMsgId: `draft:${txnId}`, federationTxnId: txnId, senderId: data.memberUserId, senderBot: true,
            senderFederationId: member?.federationId, msgType: 1, content, mentionList: [],
            sendTime: previous?.sendTime || new Date().toISOString()
          }
        }
      }
      const timerKey = `${key}|${draft}`
      window.clearTimeout(draftTimers.get(timerKey))
      draftTimers.set(timerKey, window.setTimeout(() => this.dropDraft(key, draft),
        Math.max(1000, Math.min(60_000, Number(data.ttlMs) || 60_000))))
    },
    dropDraft(key, draft) {
      const timerKey = `${key}|${draft}`
      window.clearTimeout(draftTimers.get(timerKey))
      draftTimers.delete(timerKey)
      const { [draft]: dropped, ...others } = this.draftsByConversation[key] || {}
      if (!dropped) return
      const { [key]: _previous, ...rest } = this.draftsByConversation
      this.draftsByConversation = Object.keys(others).length ? { ...rest, [key]: others } : rest
    },
    /** 发送目标：单聊 { receiverId }，群聊 { groupId }（WS 载荷与乐观消息共用）。 */
    buildTarget(conversation) {
      return conversation?.chatType === 'group'
        ? { groupId: conversation.groupId }
        : { receiverId: conversation.peerUserId }
    },
    async sendText(content, mentions = [], conversation = this.currentConversation) {
      const normalized = String(content || '').trim()
      if (!normalized) throw new Error('消息内容不能为空')
      if (normalized.length > 2000) throw new Error('消息内容不能超过 2000 个字符')
      if (!conversation) throw new Error('请先选择聊天对象')
      // 乐观消息与发送帧使用同一份公开正文，私有备注由当前查看者渲染。
      const isGroupChat = conversation.chatType === 'group'
      const clientMsgId = newClientMsgId()
      const optimistic = {
        clientMsgId,
        conversationId: conversation.conversationId,
        chatType: conversation.chatType || 'single',
        ...this.buildTarget(conversation),
        senderId: this.socketUserId,
        content: normalized,
        msgType: 1,
        status: 0,
        sendTime: new Date().toISOString(),
        pending: true,
        failed: false,
        mentionList: isGroupChat ? mentions : []
      }
      const sent = this.transmitMessage(
        { clientMsgId, ...this.buildTarget(conversation), content: normalized, msgType: 1,
          ...groupMentionPayload(isGroupChat ? mentions : []) }, optimistic)
      this.registerOutgoing(sent)
      return sent
    },
    /**
     * 表情包消息：内置大表情（classpath 静态资源）走 msgType=2 图片消息协议，
     * url 已是 /file/statics/stickers/... 相对路径，无需上传，直接经 WebSocket 发出。
     */
    async sendStickerMessage(url) {
      const conversation = this.currentConversation
      if (!conversation) throw new Error('请先选择聊天对象')
      const normalized = normalizeMediaUrl(url)
      if (!normalized) throw new Error('表情地址不合法')
      const clientMsgId = newClientMsgId()
      const optimistic = reactive({
        clientMsgId,
        conversationId: conversation.conversationId,
        chatType: conversation.chatType || 'single',
        ...this.buildTarget(conversation),
        senderId: this.socketUserId,
        content: JSON.stringify({ url: normalized }),
        msgType: 2,
        status: 0,
        sendTime: new Date().toISOString(),
        pending: true,
        failed: false
      })
      this.registerOutgoing(optimistic)
      return this.transmitMessage(
        { clientMsgId, ...this.buildTarget(conversation), content: optimistic.content, msgType: 2 }, optimistic)
    },
    /**
     * 图片消息全流程：本地先上屏（objectURL 预览）→ 上传文件服务 → WebSocket 发送。
     * 中间状态写入 IndexedDB，失败/刷新后仍可在发送者视角看到并一键重发。
     */
    async sendImageMessage(file, clientMsgId = null, batch = null, conversation = this.currentConversation) {
      if (!conversation) throw new Error('请先选择聊天对象')
      const revision = sessionRevision
      const ownerId = signedInUserId(this)
      const messageId = clientMsgId || newClientMsgId()
      // 合并发送的批次标记 { id, i, n }：随 IndexedDB 记录持久化，失败重发/刷新恢复后仍归属同一叠图
      const record = {
        ownerId,
        clientMsgId: messageId,
        conversationId: conversation.conversationId,
        ...this.buildTarget(conversation),
        blob: file, url: '',
        msgType: 2,
        sendTime: new Date().toISOString(),
        error: '',
        ...(batch ? { batch } : {})
      }
      mediaDrafts.set(messageId, record)
      await savePendingImage(record)
      if (revision !== sessionRevision) return
      const optimistic = reactive({
        clientMsgId: messageId,
        conversationId: conversation.conversationId,
        chatType: conversation.chatType || 'single',
        ...this.buildTarget(conversation),
        senderId: ownerId,
        content: '',
        msgType: 2,
        status: 0,
        sendTime: record.sendTime,
        pending: true,
        failed: false,
        uploading: true,
        retryError: '',
        localPreview: URL.createObjectURL(file),
        // 上传期间 content 为空，叠图分组靠这个前端字段识别批次（送达后以服务端 content 里的标记为准）
        ...(batch ? { batch } : {})
      })
      this.registerOutgoing(optimistic)
      try {
        const uploaded = await uploadImFile(file)
        record.url = normalizeMediaUrl(uploaded?.url)
        if (!record.url) throw new Error('上传返回的文件地址不合法')
        if (revision !== sessionRevision) return
        const content = buildImageContent(record.url, batch)
        record.error = ''
        await savePendingImage(record)
        if (revision !== sessionRevision) return
        optimistic.content = content
        optimistic.uploading = false
        await this.transmitMessage(
          { clientMsgId: messageId, ...this.buildTarget(conversation), content: optimistic.content, msgType: 2 },
          optimistic)
        return optimistic
      } catch (error) {
        optimistic.pending = false
        optimistic.failed = true
        optimistic.uploading = false
        optimistic.retryError = error?.message || '发送失败'
        record.error = optimistic.retryError
        await savePendingImage(record)
        throw error
      }
    },
    /**
     * 语音消息全流程：本地先上屏（占位转圈）→ 上传文件服务 → WebSocket 发送。
     * 与图片共用 IndexedDB 待发队列；duration 随记录持久化，刷新后重发不丢时长。
     */
    async sendVoiceMessage(file, duration, clientMsgId = null) {
      const conversation = this.currentConversation
      if (!conversation) throw new Error('请先选择聊天对象')
      const revision = sessionRevision
      const ownerId = signedInUserId(this)
      const seconds = Math.min(120, Math.max(1, Math.round(Number(duration) || 1)))
      const messageId = clientMsgId || newClientMsgId()
      const record = {
        ownerId,
        clientMsgId: messageId,
        conversationId: conversation.conversationId,
        ...this.buildTarget(conversation),
        blob: file,
        url: '',
        duration: seconds,
        msgType: 3,
        sendTime: new Date().toISOString(),
        error: ''
      }
      mediaDrafts.set(messageId, record)
      await savePendingImage(record)
      if (revision !== sessionRevision) return
      const optimistic = reactive({
        clientMsgId: messageId,
        conversationId: conversation.conversationId,
        chatType: conversation.chatType || 'single',
        ...this.buildTarget(conversation),
        senderId: ownerId,
        content: '',
        msgType: 3,
        status: 0,
        sendTime: record.sendTime,
        pending: true,
        failed: false,
        uploading: true,
        retryError: '',
        localPreview: ''
      })
      this.registerOutgoing(optimistic)
      try {
        const uploaded = await uploadImFile(file)
        record.url = normalizeMediaUrl(uploaded?.url)
        if (!record.url) throw new Error('上传返回的文件地址不合法')
        record.error = ''
        await savePendingImage(record)
        if (revision !== sessionRevision) return
        optimistic.content = JSON.stringify({ url: record.url, duration: seconds })
        optimistic.uploading = false
        await this.transmitMessage(
          { clientMsgId: messageId, ...this.buildTarget(conversation), content: optimistic.content, msgType: 3 }, optimistic)
        return optimistic
      } catch (error) {
        optimistic.pending = false
        optimistic.failed = true
        optimistic.uploading = false
        optimistic.retryError = error?.message || '发送失败'
        record.error = optimistic.retryError
        await savePendingImage(record)
        throw error
      }
    },
    /**
     * 视频消息全流程（2026-09-11，msgType=6）：本地先上屏（objectURL 预览）→ 尽力读取时长
     * → 上传文件服务 → WebSocket 发送 content {"url":...,"duration"?}。与图片共用 IndexedDB 待发队列。
     */
    async sendVideoMessage(file, clientMsgId = null, conversation = this.currentConversation, batch = null) {
      if (!canSendVideoInline(file, usesFederatedGroupRules(conversation?.federation))) {
        return this.sendAttachmentMessage(file, conversation?.conversationId, clientMsgId || newClientMsgId())
      }
      if (!conversation) throw new Error('请先选择聊天对象')
      const revision = sessionRevision
      const ownerId = signedInUserId(this)
      const messageId = clientMsgId || newClientMsgId()
      const duration = await readVideoDuration(file)
      if (revision !== sessionRevision) return
      const record = {
        ownerId,
        clientMsgId: messageId,
        conversationId: conversation.conversationId,
        ...this.buildTarget(conversation),
        blob: file,
        url: '',
        duration,
        msgType: 6,
        ...(batch ? { batch } : {}),
        sendTime: new Date().toISOString(),
        error: ''
      }
      mediaDrafts.set(messageId, record)
      await savePendingImage(record)
      if (revision !== sessionRevision) return
      const optimistic = reactive({
        clientMsgId: messageId,
        conversationId: conversation.conversationId,
        chatType: conversation.chatType || 'single',
        ...this.buildTarget(conversation),
        senderId: ownerId,
        content: '',
        msgType: 6,
        ...(batch ? { batch } : {}),
        status: 0,
        sendTime: record.sendTime,
        pending: true,
        failed: false,
        uploading: true,
        retryError: '',
        localPreview: URL.createObjectURL(file)
      })
      this.registerOutgoing(optimistic)
      try {
        const uploaded = await uploadImFile(file)
        record.url = normalizeMediaUrl(uploaded?.url)
        if (!record.url) throw new Error('上传返回的文件地址不合法')
        record.error = ''
        await savePendingImage(record)
        if (revision !== sessionRevision) return
        optimistic.content = buildImageContent(record.url, batch, duration)
        optimistic.uploading = false
        await this.transmitMessage(
          { clientMsgId: messageId, ...this.buildTarget(conversation), content: optimistic.content, msgType: 6 },
          optimistic)
        return optimistic
      } catch (error) {
        optimistic.pending = false
        optimistic.failed = true
        optimistic.uploading = false
        optimistic.retryError = error?.message || '发送失败'
        record.error = optimistic.retryError
        await savePendingImage(record)
        throw error
      }
    },
    /** 跨站合并图片：对端只认单条消息里的图集，看不到本站的批次标记，所以整组作为一条消息发出。 */
    async sendImageGallery(files, conversation) {
      const revision = sessionRevision
      const ownerId = signedInUserId(this)
      const messageId = newClientMsgId()
      const sendTime = new Date().toISOString()
      const target = this.buildTarget(conversation)
      const record = {
        ownerId, clientMsgId: messageId, conversationId: conversation.conversationId, ...target,
        gallery: files.map(blob => ({ blob, url: '' })), msgType: 2, sendTime, error: ''
      }
      mediaDrafts.set(messageId, record)
      await savePendingImage(record)
      if (revision !== sessionRevision) return
      const optimistic = reactive({
        clientMsgId: messageId, conversationId: conversation.conversationId, ...target,
        chatType: conversation.chatType || 'single', senderId: ownerId, content: '', msgType: 2, status: 0,
        sendTime, pending: true, failed: false, uploading: true, retryError: '',
        gallerySize: files.length, localPreview: URL.createObjectURL(files[0])
      })
      this.registerOutgoing(optimistic)
      try {
        const content = await uploadImageGallery(record, () => revision === sessionRevision)
        if (!content) return
        optimistic.content = content
        optimistic.uploading = false
        await this.transmitMessage({ clientMsgId: messageId, ...target, content, msgType: 2 }, optimistic)
      } catch (error) {
        optimistic.pending = false
        optimistic.failed = true
        optimistic.uploading = false
        optimistic.retryError = error?.message || '发送失败'
        record.error = optimistic.retryError
        await savePendingImage(record)
        throw error
      }
    },
    // 串行处理，避免多个大视频同时占用内存。选中目标和会话版本在第一次异步操作前固定。
    async sendAlbum(files, merge, byType = false) {
      const conversation = this.currentConversation
      const revision = sessionRevision
      if (!conversation || !files.length || files.length > IMAGE_BATCH_MAX) throw new Error('请选择 1 至 9 项')
      // 站内每项独立发送、重试和引用，合并只影响展示。跨站合并时图片组成一条图集，视频仍逐条发送。
      const federated = isGroupKey(conversation.conversationId) && usesFederatedGroupRules(conversation.federation)
      const privateFiles = new Set(files.filter(file => file.type.startsWith('image/')
        ? !canStagePicture(file) : !canSendVideoInline(file, federated)))
      const groups = new Map()
      for (const file of files) {
        const key = privateFiles.size ? file : merge && byType ? file.type.split('/')[0] : 'all'
        if (!groups.has(key)) groups.set(key, [])
        groups.get(key).push(file)
      }
      const queue = Array.from(groups.values()).flatMap(group => {
        const images = group.filter(file => file.type.startsWith('image/'))
        if (merge && federated && images.length > 1) {
          return [{ gallery: images }, ...group.filter(file => !images.includes(file)).map(file => ({ file, marker: null }))]
        }
        const grouped = merge && group.length > 1
        const id = grouped ? newImageBatchId() : null
        return group.map((file, i) => ({ file, marker: id ? { id, i, n: group.length } : null }))
      })
      let failures = 0
      for (const { file, marker, gallery } of queue) {
        if (revision !== sessionRevision) return
        try {
          if (gallery) {
            await this.sendImageGallery(gallery, conversation)
          } else if (privateFiles.has(file)) {
            await this.sendAttachmentMessage(file, conversation.conversationId)
          } else if (!file.type.startsWith('image/')) {
            await this.sendVideoMessage(file, null, conversation, marker)
          } else {
            await this.sendImageMessage(file, null, marker, conversation)
          }
        } catch { failures += gallery?.length ?? 1 }
      }
      if (revision !== sessionRevision) return
      if (failures) throw new Error(`${failures} 项未能发送，请检查会话中的失败消息`)
    },
    /** 附件选中时记录会话，上传期间切换窗口或会话也仍发到原会话。 */
    async sendAttachmentMessage(file, conversationId = this.currentConversationId, clientMsgId = newClientMsgId()) {
      const conversation = this.conversations.find((item) => sameId(item.conversationId, conversationId))
      if (!conversation) throw new Error('请先选择聊天对象')
      const ownerId = signedInUserId(this)
      if (ownerId == null || this.socketState !== 'connected') throw new Error('实时连接已断开，请等待自动重连')
      if (typeof file?.name !== 'string' || !Number.isSafeInteger(file.size) || file.size < 0) {
        throw new Error('请选择要发送的文件')
      }
      const validationError = validateAttachmentFile(file)
      if (validationError) throw new Error(validationError)

      const revision = sessionRevision
      const sendTime = new Date().toISOString()
      const target = this.buildTarget(conversation)
      const attachment = { attachmentId: null, name: file.name, size: file.size, mediaType: file.type }
      const record = {
        ownerId, clientMsgId, conversationId: conversation.conversationId, ...target,
        blob: file, attachment, msgType: FILE_MESSAGE_TYPE, sendTime, error: ''
      }
      const message = reactive({
        clientMsgId, conversationId: conversation.conversationId, ...target,
        chatType: conversation.chatType || 'single', senderId: ownerId, content: JSON.stringify(attachment),
        msgType: FILE_MESSAGE_TYPE, sendTime, status: 0, pending: true, failed: false, uploading: true, retryError: ''
      })
      mediaDrafts.set(clientMsgId, record)
      this.registerOutgoing(message)
      await savePendingImage(record)
      return this.continueAttachmentSend(message, revision)
    },
    async continueAttachmentSend(message, revision) {
      const currentAttempt = () => revision === sessionRevision &&
        this.messagesByConversation[message.conversationId]?.includes(message)
      if (!currentAttempt()) return

      const { clientMsgId, senderId } = message
      let attachment = parseAttachmentContent(message)
      let record
      message.uploading = !attachment?.attachmentId
      try {
        if (!attachment?.attachmentId) {
          record = mediaDrafts.get(clientMsgId) ?? await loadPendingImage(clientMsgId)
          if (!currentAttempt()) return
          if (!record?.blob || !sameId(record.ownerId, senderId)) throw new Error('本地文件已丢失，请重新选择')
          attachment = record.attachment
          if (!attachment?.attachmentId) {
            const uploaded = await uploadImAttachment(record.blob, clientMsgId, currentAttempt, percent => { message.uploadPercent = percent })
            if (!currentAttempt()) return
            attachment = parseAttachmentContent({ msgType: FILE_MESSAGE_TYPE, content: JSON.stringify(uploaded) })
            if (!attachment?.attachmentId) throw new Error('上传返回的附件信息无效')
            record.attachment = attachment
            record.error = ''
            mediaDrafts.set(clientMsgId, record)
            await savePendingImage(record)
          }
        }
        if (!currentAttempt()) return
        message.content = JSON.stringify(attachment)
        message.uploading = false
        const target = message.groupId ? { groupId: message.groupId } : { receiverId: message.receiverId }
        return this.transmitMessage({
          clientMsgId, ...target, content: JSON.stringify({ attachmentId: attachment.attachmentId }),
          msgType: FILE_MESSAGE_TYPE
        }, message)
      } catch (error) {
        if (!currentAttempt()) return
        message.pending = false
        message.failed = true
        message.uploading = false
        message.retryError = error?.message || '发送失败'
        if (record && sameId(record.ownerId, senderId)) {
          record.error = message.retryError
          await savePendingImage(record)
        }
        throw error
      }
    },
    /** 引用回复（msgType=5）：quote={ id, snippet, sender }，content 为四字段 JSON；mentions=群聊 @ 提及。 */
    async sendQuotedText(text, quote, mentions = []) {
      const normalized = String(text || '').trim()
      if (!normalized) throw new Error('消息内容不能为空')
      if (normalized.length > 2000) throw new Error('消息内容不能超过 2000 个字符')
      const conversation = this.currentConversation
      if (!conversation) throw new Error('请先选择聊天对象')
      if (!quote?.id) throw new Error('引用的消息无效')
      const content = JSON.stringify({
        quoteId: Number(quote.id),
        quoteText: String(quote.snippet || '').slice(0, 200),
        quoteSender: String(quote.sender || '').slice(0, 64),
        text: normalized
      })
      const isGroupChat = conversation.chatType === 'group'
      const clientMsgId = newClientMsgId()
      const optimistic = {
        clientMsgId,
        conversationId: conversation.conversationId,
        chatType: conversation.chatType || 'single',
        ...this.buildTarget(conversation),
        senderId: this.socketUserId,
        content,
        msgType: 5,
        quoteSenderId: isGroupChat ? quote.senderId : undefined,
        status: 0,
        sendTime: new Date().toISOString(),
        pending: true,
        failed: false,
        mentionList: isGroupChat ? mentions : []
      }
      const sent = this.transmitMessage(
        { clientMsgId, ...this.buildTarget(conversation), content, msgType: 5,
          ...groupMentionPayload(isGroupChat ? mentions : []) }, optimistic)
      this.registerOutgoing(sent)
      return sent
    },
    /** 撤回（2 分钟内，服务端校验）：按当前会话类型分流单聊/群聊撤回接口；
     * REST 成功后本地立即合并撤回态；服务端还会经 WS 推送，按 msgId 去重。 */
    async revokeMessage(messageId) {
      const revision = sessionRevision
      const isGroup = this.currentConversation?.chatType === 'group'
      const view = isGroup ? await revokeImGroupMessage(messageId) : await revokeImMessage(messageId)
      if (view && revision === sessionRevision) {
        if (isGroup) this.handleGroupSocketMessage(view)
        else this.handleSocketMessage(view)
      }
    },
    async deleteMessage(messageId, conversationId = this.currentConversationId) {
      if (!messageId || !conversationId) throw new Error('消息信息缺失')
      const revision = sessionRevision
      const groupId = groupIdOf(conversationId)
      if (groupId) await deleteImGroupMessage(groupId, messageId)
      else await deleteImMessage(messageId)
      if (revision === sessionRevision) this.applyMessageHidden(conversationId, messageId)
    },
    async deleteConversation(conversationId) {
      if (!conversationId) throw new Error('会话信息缺失')
      const revision = sessionRevision
      const key = String(conversationId)
      const request = Symbol()
      pendingConversationDeletes.set(key, request)
      const groupId = groupIdOf(conversationId)
      try {
        if (groupId) await deleteImGroupConversation(groupId)
        else await deleteImConversation(conversationId)
        if (revision !== sessionRevision) return
        // 期间已有广播、新消息或重新打开时，以服务器最新会话列表为准。
        if (pendingConversationDeletes.get(key) === request) this.applyConversationHidden(conversationId)
        else await refreshConversations(this)
      } finally {
        if (pendingConversationDeletes.get(key) === request) pendingConversationDeletes.delete(key)
      }
    },
    async setConversationPinned(conversationId, pinned) {
      const key = String(conversationId)
      if (!this.conversations.some((item) => sameId(item.conversationId, conversationId)) || pendingConversationPins.has(key)) return
      const revision = sessionRevision
      const request = { notified: false }
      pendingConversationPins.set(key, request)
      try {
        const groupId = groupIdOf(conversationId)
        const updated = groupId
          ? await pinImGroupConversation(groupId, pinned)
          : await pinImConversation(conversationId, pinned)
        if (revision !== sessionRevision) return
        conversationVersion += 1
        if (request.notified) {
          // 如果期间收到同账号通知，用服务端列表收敛较晚返回的请求。
          await refreshConversations(this)
          return
        }
        applyConversationPin(this, conversationId, updated?.pinnedAt)
        scheduleListRefresh(this)
      } finally {
        if (pendingConversationPins.get(key) === request) pendingConversationPins.delete(key)
      }
    },
    /** 免打扰只关闭主动提醒，未读照常累计；被 @ 时仍会提醒。 */
    async setConversationMuted(conversationId, muted) {
      if (!this.conversations.some((item) => sameId(item.conversationId, conversationId))) return
      const revision = sessionRevision
      const groupId = groupIdOf(conversationId)
      const updated = groupId
        ? await muteImGroupConversation(groupId, muted)
        : await muteImConversation(conversationId, muted)
      if (revision !== sessionRevision) return
      conversationVersion += 1
      applyConversationMuted(this, conversationId, updated?.notifyMuted ?? muted)
      scheduleListRefresh(this)
    },
    applyMessageHidden(conversationId, messageId) {
      const key = String(conversationId)
      const identity = messageIdentity({ msgId: messageId, chatType: isGroupKey(key) ? 'group' : 'single' })
      if (hiddenMessageIds.has(identity)) return
      hiddenMessageIds.add(identity)
      clearRecalledText(conversationDraftKey(signedInUserId(this), key), messageId)
      if (isGroupKey(key)) applyPin(this, key.slice(1), messageId, null)
      conversationVersion += 1
      historyVersions.set(key, (historyVersions.get(key) || 0) + 1)

      const cached = this.messagesByConversation[key]
      if (cached?.some((message) => sameId(message.msgId, messageId))) {
        this.messagesByConversation[key] = cached.filter((message) => !sameId(message.msgId, messageId))
        // 删除结果会让后续页前移一条。下一次先重读末页，并与已显示的历史合并。
        this.messagePageByConversation[key] = Math.max(0, Number(this.messagePageByConversation[key] || 0) - 1)
      }
      const conversation = this.conversations.find((item) => sameId(item.conversationId, key))
      if (sameId(conversation?.lastMessageId, messageId)) {
        const previous = this.messagesByConversation[key]?.slice().reverse().find((message) => Boolean(message.msgId))
        if (previous) this.touchConversation(previous, false)
        else {
          conversation.lastMessageId = null
          conversation.lastMessageType = null
          conversation.lastMessageContent = ''
          conversation.lastMessageMentionList = []
          conversation.lastMessageTime = null
          conversation.lastMessageStatus = null
          conversation.lastSenderId = null
          conversation.lastSenderNickName = ''
        }
      }
      scheduleListRefresh(this)
    },
    applyConversationHidden(conversationId) {
      clearRecalledText(conversationDraftKey(signedInUserId(this), conversationId))
      pendingConversationDeletes.delete(String(conversationId))
      conversationVersion += 1
      const index = this.conversations.findIndex((item) => sameId(item.conversationId, conversationId))
      if (index >= 0) {
        const [conversation] = this.conversations.splice(index, 1)
        this.unreadTotal = Math.max(0, this.unreadTotal - Number(conversation.unreadCount || 0))
        readMarkers.delete(conversation.conversationId)
      }
      this.clearTyping(conversationId)
      invalidateConversationHistory(this, conversationId)
      if (sameId(this.currentConversationId, conversationId)) this.currentConversationId = null
      scheduleListRefresh(this)
    },
    removeGroup(groupId) {
      const id = String(groupId)
      const key = `g${id}`
      departedGroups.add(id)
      groupHighlightScopes.delete(id)
      delete this.groupAnnouncements[id]
      delete this.groupPins[id]
      delete this.groupPinsLoaded[id]
      delete this.groupMembers[id]
      this.clearCollabForGroup(id)
      Object.keys(this.draftsByConversation[key] || {}).forEach((draft) => this.dropDraft(key, draft))
      this.applyConversationHidden(key)
      this.groupContacts = this.groupContacts.filter((item) => !sameId(item.conversationId, key))
      if (this.loadingGroupContacts) this.loadGroupContacts().catch(() => {})
      delete this.messagesByConversation[key]
      delete this.historyLoaded[key]
      delete this.messageHasNewer[key]
      readMarkers.delete(key)
    },
    /** 拍一拍（头像菜单发起）：REST 落库 msgType=8 系统消息（持久化，2026-09-14 起），
     * 双方/全员实时收 message 帧；发起方用返回的 clientMsgId 本地乐观插行，WS 帧到达按幂等键合并去重。 */
    async patUser(targetUserId, conversation = this.currentConversation) {
      if (!targetUserId || !conversation) throw new Error('会话信息缺失')
      const params = conversation.chatType === 'group'
        ? { groupId: conversation.groupId }
        : { conversationId: conversation.conversationId }
      const view = await patImUser(targetUserId, params)
      this.insertPatLine(view, false)
      return view
    },
    /** 拍一拍提示行落位（本地乐观插行，与落库消息共用 clientMsgId 以便去重；
     * content 与后端 msgType=8 快照同构，MessageBubble 解析渲染；
     * patText 的参与者名按本人备注优先解析（与 MessageBubble 持久行同口径） */
    insertPatLine(view, incoming) {
      if (!view?.actorUserId || !view?.targetUserId) return
      const conversationId = view.groupId ? `g${view.groupId}` : String(view.conversationId || '')
      if (!conversationId) return
      const suffix = String(view.suffix || '')
      const actorName = this.groupDisplayName(view.groupId, view.actorUserId, view.actorNickName)
      const targetName = this.groupDisplayName(view.groupId, view.targetUserId, view.targetNickName)
      const patText = incoming
        ? `${actorName}拍了拍你${suffix}`
        : `你拍了拍${targetName}${suffix}`
      const line = {
        clientMsgId: view.clientMsgId
          || `pat-${view.actorUserId}-${view.targetUserId}-${view.time || ''}-${Math.random().toString(36).slice(2, 6)}`,
        conversationId,
        groupId: view.groupId,
        chatType: view.groupId ? 'group' : 'single',
        senderId: view.actorUserId,
        msgType: view.clientMsgId ? 8 : 'pat',
        content: JSON.stringify({
          actorId: view.actorUserId,
          actorNickName: view.actorNickName,
          targetId: view.targetUserId,
          targetNickName: view.targetNickName,
          suffix
        }),
        patText,
        sendTime: view.time || new Date().toISOString(),
        pending: false,
        failed: false
      }
      // 会话消息缓存已加载（或正是当前会话）才插行；拍别人的陌生会话不产生本地痕迹
      if (this.messagesByConversation[conversationId]
          || sameId(this.currentConversationId, conversationId)) {
        this.mergeConversationMessages(conversationId, [line])
      }
    },
    async discardFailedOutgoing(clientMsgId, conversationId = this.currentConversationId) {
      const key = String(conversationId || '')
      const senderId = signedInUserId(this)
      if (!key || !clientMsgId || senderId == null) return false
      const identity = { clientMsgId, senderId }
      const message = this.messagesByConversation[key]?.find((item) => sameClientMessage(item, identity))
      if (!message?.failed || message.msgId || message.pending || message.uploading || message.discarding) return false

      const revision = sessionRevision
      message.discarding = true
      try {
        if ([2, 3, 6, FILE_MESSAGE_TYPE].includes(Number(message.msgType))) {
          await deletePendingImage(clientMsgId, { strict: true })
        }
      } catch (error) {
        message.discarding = false
        if (revision !== sessionRevision) return true
        throw new Error('无法删除本地待重发记录，请稍后重试。', { cause: error })
      }
      if (revision !== sessionRevision) return true
      clearPending(clientMsgId)
      mediaDrafts.delete(clientMsgId)
      const cached = this.messagesByConversation[key] || []
      // 超时的外发可能先于删除提交收到编号，保留服务端已确认的消息。
      const discarded = cached.find((item) => !item.msgId && sameClientMessage(item, identity))
      if (!discarded) return true
      const remaining = cached.filter((item) => item !== discarded)
      this.messagesByConversation[key] = remaining
      if (discarded.localPreview?.startsWith('blob:')) URL.revokeObjectURL(discarded.localPreview)

      const conversation = this.conversations.find((item) => sameId(item.conversationId, key))
      if (conversation?.lastClientMsgId === clientMsgId) {
        const previous = remaining.at(-1)
        if (previous) this.touchConversation(previous, false)
        else Object.assign(conversation, {
          lastClientMsgId: null, lastMessageId: null, lastMessageType: null, lastMessageContent: '',
          lastMessageMentionList: [],
          lastMessageTime: null, lastMessageStatus: null, lastSenderId: null, lastSenderNickName: ''
        })
        scheduleListRefresh(this)
      }
      return true
    },
    /** 使用原 clientMsgId 重发。媒体已上传时复用地址，否则重新上传本地保留的文件。 */
    async retryOutgoingMessage(clientMsgId) {
      const revision = sessionRevision
      const identity = { clientMsgId, senderId: signedInUserId(this) }
      let message
      for (const items of Object.values(this.messagesByConversation)) {
        message = items.find((item) => sameClientMessage(item, identity))
        if (message) break
      }
      const msgType = Number(message?.msgType)
      if (!message?.failed || message.discarding || ![1, 2, 3, 5, 6, FILE_MESSAGE_TYPE].includes(msgType)) return
      message.pending = true
      message.failed = false
      message.retryError = ''
      if (msgType === FILE_MESSAGE_TYPE) return this.continueAttachmentSend(message, revision)
      // 重发目标：消息本体上已存 groupId（群）或 receiverId（单聊）
      const target = message.groupId ? { groupId: message.groupId } : { receiverId: message.receiverId }
      if (msgType === 1 || msgType === 5) {
        return this.transmitMessage({
          clientMsgId, ...target, content: message.content, msgType,
          ...groupMentionPayload(message.groupId ? message.mentionList || [] : [])
        }, message)
      }
      // content 已带 url（内置表情包直发、或上传已完成）：无需 IndexedDB 记录，直接重发
      let knownUrl = ''
      try { knownUrl = JSON.parse(message.content || '')?.url || '' } catch { /* content 为空/非 JSON 忽略 */ }
      if (knownUrl) {
        return this.transmitMessage(
          { clientMsgId, ...target, content: message.content, msgType }, message)
      }

      // 先占住发送状态，再读本地草稿；连点重试不会重复上传同一份附件。
      message.uploading = true
      const currentAttempt = () => revision === sessionRevision &&
        this.messagesByConversation[message.conversationId]?.includes(message)
      let record
      try {
        record = mediaDrafts.get(clientMsgId) ?? await loadPendingImage(clientMsgId)
        if (!currentAttempt()) return
        if (record && !sameId(record.ownerId, identity.senderId)) record = null
        if (record?.gallery) {
          const content = await uploadImageGallery(record, currentAttempt)
          if (!currentAttempt() || !content) return
          record.error = ''
          await savePendingImage(record)
          if (!currentAttempt()) return
          message.content = content
          message.uploading = false
          return this.transmitMessage({ clientMsgId, ...target, content, msgType }, message)
        }
        if (!record?.url) {
          if (!record?.blob) throw new Error('媒体数据已丢失，请重新发送')
          const uploaded = await uploadImFile(record.blob)
          if (!currentAttempt()) return
          record.url = normalizeMediaUrl(uploaded?.url)
          if (!record.url) throw new Error('上传返回的文件地址不合法')
          record.error = ''
          mediaDrafts.set(clientMsgId, record)
          await savePendingImage(record)
        }
        if (!currentAttempt()) return
        message.content = msgType === 3
          ? JSON.stringify({ url: record.url, duration: record.duration || 1 })
          : buildImageContent(record.url, record.batch, msgType === 6 ? record.duration : 0)
        message.uploading = false
        return this.transmitMessage(
          { clientMsgId, ...target, content: message.content, msgType }, message)
      } catch (error) {
        if (!currentAttempt()) return
        message.pending = false
        message.failed = true
        message.uploading = false
        message.retryError = error?.message || '发送失败'
        if (record) {
          record.error = message.retryError
          await savePendingImage(record)
        }
        throw error
      }
    },
    /** 刷新后恢复未完成的媒体外发（一律标记为失败待重发）。 */
    async restorePendingImages(myUserId = null) {
      const revision = sessionRevision
      const ownerId = myUserId ?? this.socketUserId
      if (ownerId == null) return 0
      const records = (await listPendingImages()).filter((record) =>
        record.ownerId != null && sameId(record.ownerId, ownerId))
      if (revision !== sessionRevision) return 0
      records.forEach((record) => {
        const cached = this.messagesByConversation[record.conversationId] || []
        if (cached.some((item) => sameClientMessage(item, { clientMsgId: record.clientMsgId, senderId: ownerId }))) return
        const storedType = Number(record.msgType)
        const msgType = [3, 6, FILE_MESSAGE_TYPE].includes(storedType) ? storedType : 2
        let content = ''
        if (msgType === FILE_MESSAGE_TYPE && record.attachment) {
          content = JSON.stringify(record.attachment)
        } else if (msgType === 2 && record.gallery) {
          const galleryContent = imageGalleryContent(record)
          if (galleryContent.length <= 2000) content = galleryContent
        } else if (record.url) {
          content = msgType === 3
            ? JSON.stringify({ url: record.url, duration: record.duration || 1 })
            : buildImageContent(record.url, record.batch, msgType === 6 ? record.duration : 0)
        }
        // 群聊记录的 conversationId 即 `g${groupId}` 键（旧版本单聊记录为数字，天然兼容）
        const groupId = groupIdOf(record.conversationId)
        const previewBlob = record.gallery?.[0]?.blob ?? record.blob
        const message = {
          clientMsgId: record.clientMsgId,
          conversationId: record.conversationId,
          chatType: groupId ? 'group' : 'single',
          ...(groupId ? { groupId } : { receiverId: record.receiverId }),
          senderId: ownerId,
          content,
          msgType,
          status: 0,
          sendTime: record.sendTime,
          pending: false,
          failed: true,
          uploading: false,
          retryError: record.error || '发送中断，请重发',
          localPreview: typeof Blob !== 'undefined' && previewBlob instanceof Blob && (msgType === 2 || msgType === 6)
            ? URL.createObjectURL(previewBlob) : '',
          ...(msgType === 2 && record.gallery ? { gallerySize: record.gallery.length } : {}),
          ...([2, 6].includes(msgType) && record.batch ? { batch: record.batch } : {})
        }
        this.mergeConversationMessages(record.conversationId, [message], cached)
      })
      return records.length
    },
    /** 乐观消息上屏：插入消息列表并把会话顶到最前。 */
    registerOutgoing(optimistic) {
      this.mergeConversationMessages(optimistic.conversationId, [optimistic])
      this.touchConversation(optimistic, false)
    },
    /** 经 WebSocket 发出并等待 ack（群聊走 group_message / group_message_ack）；登记超时，超时/断线把消息标记为失败。 */
    transmitMessage(payload, optimistic) {
      if (this.socketState !== 'connected' || !socket || socket.readyState !== WebSocket.OPEN) {
        optimistic.pending = false
        optimistic.failed = true
        optimistic.retryError = optimistic.retryError || '实时连接已断开'
        throw new Error('实时连接已断开，请等待自动重连')
      }
      const envelopeType = payload.groupId ? 'group_message' : 'message'
      const clientMsgId = payload.clientMsgId
      const timeout = window.setTimeout(() => {
        const messages = this.messagesByConversation[optimistic.conversationId] || []
        const pending = messages.find((message) => sameClientMessage(message, optimistic))
        if (pending?.pending) {
          pending.pending = false
          pending.failed = true
          if (!pending.retryError) pending.retryError = '发送超时'
        }
        pendingMessages.delete(clientMsgId)
      }, 30_000)
      pendingMessages.set(clientMsgId, { payload, type: envelopeType, timeout, conversationId: optimistic.conversationId })
      if (!sendSocketEnvelope(envelopeType, payload)) {
        clearPending(clientMsgId)
        optimistic.pending = false
        optimistic.failed = true
        optimistic.retryError = optimistic.retryError || '实时连接已断开'
        throw new Error('消息发送失败，实时连接已断开')
      }
      this.socketError = ''
      return optimistic
    },
    touchConversation(message, countUnread) {
      const index = this.conversations.findIndex((item) => sameId(item.conversationId, message.conversationId))
      if (index < 0) {
        // 跨站用户发来消息时若本地会话曾被删除或尚未拉取，先立即补建占位会话并同步拉取服务端完整信息，
        // 保证侧边栏立即恢复会话且提醒能显示正确名称/备注与头像。
        if (message.chatType === 'group' && message.groupId && Number(message.msgType) !== 4) {
          const remarkStore = useRemarkStore()
          const senderName = remarkStore.displayNameOf(
            message.senderId,
            message.senderDisplayName || message.senderFederationId || '跨站好友'
          )
          const synthesized = {
            conversationId: message.conversationId,
            chatType: 'group',
            groupId: Number(message.groupId),
            groupName: senderName,
            groupAvatar: message.senderAvatar || '',
            directPeerUserId: message.senderFederationId ? message.senderId : null,
            directPeerFederationId: message.senderFederationId || null,
            federation: message.senderFederationId
              ? { available: true, kind: 'direct', archived: false }
              : null,
            lastMessageId: message.msgId || null,
            lastSenderId: message.senderId,
            lastSenderNickName: senderName,
            lastMessageType: message.msgType,
            lastMessageContent: message.content,
            lastMessageTime: message.sendTime,
            unreadCount: countUnread ? 1 : 0,
            mentionedMeUnread: false
          }
          this.conversations.unshift(synthesized)
          if (countUnread) this.unreadTotal += 1
        }
        scheduleListRefresh(this)
        return
      }
      const conversation = this.conversations[index]
      conversation.lastClientMsgId = message.msgId ? null : message.clientMsgId
      conversation.lastMessageId = message.msgId || conversation.lastMessageId
      if (conversation.chatType === 'group' && !sameId(conversation.lastSenderId, message.senderId)) {
        conversation.lastSenderNickName = message.senderDisplayName || ''
      }
      conversation.lastSenderId = message.senderId
      conversation.lastMessageType = message.msgType || conversation.lastMessageType
      conversation.lastMessageContent = message.content
      if (conversation.chatType === 'group') {
        conversation.lastMessageMentionList = message.mentionList || []
        this.updateConversationProfile(conversation, String(message.senderId))
      } else {
        conversation.lastMessageStatus = message.status
      }
      conversation.lastMessageTime = message.sendTime
      if (countUnread) {
        conversation.unreadCount = Number(conversation.unreadCount || 0) + 1
        this.unreadTotal += 1
        // 他人新消息提及本人（含 @所有人）→ 会话挂"有人@我"本地标记（服务端 mention_unread 同语义）
        if (conversation.chatType === 'group' && !isFederatedDirectConversation(conversation)
            && mentionsMe(message, signedInUserId(this))) {
          conversation.mentionedMeUnread = true
        }
      }
      if (index > 0) {
        this.conversations.splice(index, 1)
        this.conversations.unshift(conversation)
      }
    },
    handleSocketMessage(message) {
      // 单聊：发给本人才算 incoming
      this.ingestMessage(message, sameId(message?.receiverId, this.socketUserId))
    },
    /** 群聊消息帧（group_message / group_message_ack / 撤回 REST 回包）：键化后并入统一消息流。 */
    handleGroupSocketMessage(raw) {
      if (!raw?.groupId) return
      if (Number(raw.msgType) === 4) redactPinnedMessage(this, raw.groupId, raw.msgId)
      // 群聊：非本人发送才算 incoming（群消息无 receiverId）
      this.ingestMessage(normalizeGroupMessage(raw), !sameId(raw.senderId, this.socketUserId))
    },
    /** 消息入库统一入口：去重合并、会话置顶、未读累加、查看中即读、新消息提醒。 */
    ingestMessage(message, incoming) {
      if (!message?.conversationId) return
      const conversationId = message.conversationId
      const confirmed = confirmedMessage(message)
      confirmOutgoing(this, confirmed)
      const identity = messageIdentity(message)
      if (hiddenMessageIds.has(identity)) {
        // 同账号其他设备可能在本地待发气泡收到 ACK 之前删除该消息。
        const cached = this.messagesByConversation[conversationId]
        if (cached) this.messagesByConversation[conversationId] = cached.filter((item) => !sameMessage(item, confirmed))
        return
      }
      const isNew = !identity || !seenMessageIds.has(identity)
      if (isNew && incoming && confirmed.senderBot) confirmed.arrivedAt = Date.now()
      rememberMessage(identity)
      if (isNew && Number(message.msgType) !== 4) pendingConversationDeletes.delete(String(conversationId))
      // 对方消息到达即消该成员的"正在输入"提示（消息就是输入的终点；群里其他人还在输入的不受影响）
      if (incoming) this.clearTyping(conversationId, confirmed.senderId)
      const cached = this.messagesByConversation[conversationId]
      // 跨站撤回可能稍后才由 WS 确认。只在撤回生效、原文尚未被覆盖时提供重编。
      if (Number(confirmed.msgType) === 4 && sameId(confirmed.senderId, signedInUserId(this))) {
        const original = cached?.find(item => sameId(item.msgId, confirmed.msgId) && sameId(item.senderId, confirmed.senderId))
        rememberRecalledText(conversationDraftKey(confirmed.senderId, conversationId), original)
      }
      const request = historyRequests.get(String(conversationId))
      if (request && request.cursor !== 'before') {
        request.arrivals.push(confirmed)
        if (request.arrivals.length > HISTORY_LIMIT) request.arrivals.shift()
      }
      if (incoming && isNew && cached?.length >= HISTORY_LIMIT
          && sameId(this.readingConversationId, conversationId)) {
        this.messageHasNewer[conversationId] = true
      }
      const readingHistory = this.messageHasNewer[conversationId]
      if ((cached || sameId(this.currentConversationId, conversationId))
          && (!readingHistory || cached?.some(item => sameMessage(item, confirmed)))) {
        this.mergeConversationMessages(conversationId, [confirmed])
      }
      const viewing = incoming && !readingHistory && this.chatVisible && sameId(this.currentConversationId, conversationId) && isChatForeground()
      const isGroupNotice = Number(confirmed.msgType) === 12
      // 新消息比正在核对的列表、未读快照更新，防止慢响应回滚预览和计数。
      if (this.conversations.length && (this.loadingConversations || this.unreadLoading)) conversationVersion += 1
      this.touchConversation(confirmed, Boolean(isNew && incoming && !viewing && !isGroupNotice))
      if (viewing) {
        // 成员发送消息也可能推进已读水位。
        if (isNew && isGroupKey(conversationId)) this.groupReadVersion += 1
        readMarkers.delete(conversationId)
        this.markRead(conversationId).catch(() => {})
      }
      // 与未读累加同一时机：他人新消息且本人未正在查看 → 悬浮卡片/桌面通知/提示音（@我 走专门提醒；群动态系统条静默入流）
      if (isNew && incoming && !viewing && !isGroupNotice) {
        const conversation = this.conversations.find((item) => sameId(item.conversationId, conversationId))
        const mentioned = confirmed.chatType === 'group' && !isFederatedDirectConversation(conversation)
          && mentionsMe(confirmed, signedInUserId(this))
        if (confirmed.groupId && !this.groupMembers[confirmed.groupId] && !isFederatedDirectConversation(conversation)) {
          const revision = sessionRevision
          this.loadGroupMembers(confirmed.groupId).catch(() => {}).then(() => {
            if (revision !== sessionRevision || departedGroups.has(String(confirmed.groupId))) return
            if (this.chatVisible && sameId(this.currentConversationId, conversationId) && isChatForeground()) return
            notifyIncomingMessage(this, confirmed, { mentioned })
          })
        } else {
          notifyIncomingMessage(this, confirmed, { mentioned })
        }
      }
      // 会话预览和未读已在本地同步。普通推送按秒合并核对，持续收信也不会无限推迟。
      // 新会话在 touchConversation 中先安排快速同步，撤回和群动态也沿用快速路径。
      if (isGroupNotice || Number(confirmed.msgType) === 4) scheduleListRefresh(this)
      else if (refreshTimer === null) scheduleListRefresh(this, false, 1000)
    },
    applyReceipt(receipt) {
      if (!receipt?.conversationId || !receipt.messageId) return
      const messages = this.messagesByConversation[receipt.conversationId] || []
      messages.forEach((message) => {
        if (message.msgId && Number(message.msgId) <= Number(receipt.messageId)
            && sameId(message.senderId, this.socketUserId)) {
          message.status = Math.max(Number(message.status || 0), Number(receipt.status || 0))
        }
      })
      const conversation = this.conversations.find((item) => sameId(item.conversationId, receipt.conversationId))
      if (conversation?.lastMessageId && Number(conversation.lastMessageId) <= Number(receipt.messageId)
          && sameId(conversation.lastSenderId, this.socketUserId)) {
        conversation.lastMessageStatus = Math.max(Number(conversation.lastMessageStatus || 0), Number(receipt.status || 0))
      }
    },
    /** 单聊或群消息的附加内容变化（回应、跨站编辑）；只更新已加载的消息，不影响未读和会话顺序。 */
    applyMessageUpdate(raw) {
      if (raw?.groupId) {
        this.applyFederationMessageUpdate(raw)
        return
      }
      if (!raw?.conversationId || !raw.msgId) return
      const cached = this.messagesByConversation[raw.conversationId]
      if (cached?.some((item) => sameId(item.msgId, raw.msgId) && Number(item.msgType) !== 4)) {
        this.mergeConversationMessages(raw.conversationId, [raw])
      }
    },
    applyFederationMessageUpdate(raw) {
      if (!raw?.groupId || !raw?.msgId || departedGroups.has(String(raw.groupId))) return
      const message = normalizeGroupMessage(raw)
      const cached = this.messagesByConversation[message.conversationId]
      if (cached?.some((item) => sameId(item.msgId, raw.msgId) && Number(item.msgType) !== 4)) {
        this.mergeConversationMessages(message.conversationId, [message])
      }
      const conversation = groupConversation(this, String(raw.groupId))
      if (raw.edited && conversation && sameId(conversation.lastMessageId, raw.msgId)) {
        conversation.lastMessageContent = raw.content
        conversation.lastMessageType = raw.msgType
        conversation.lastMessageMentionList = message.mentionList || []
      }
      const userId = signedInUserId(this)
      const viewing = this.chatVisible && sameId(this.currentConversationId, message.conversationId) && isChatForeground()
      if (raw.edited && !viewing && !sameId(raw.senderId, userId)
          && !isFederatedDirectConversation(conversation) && mentionsMe(message, userId)) {
        const alreadyMentioned = Boolean(conversation?.mentionedMeUnread || conversation?.mentionUnread)
        if (conversation) conversation.mentionedMeUnread = true
        if (!alreadyMentioned) notifyIncomingMessage(this, message, { mentioned: true })
      }
    },
    applyFederatedPresence(groupId, userId, active, ttl) {
      const gid = String(groupId)
      const uid = String(userId)
      const key = `${gid}:${uid}`
      window.clearTimeout(federationPresenceTimers.get(key))
      federationPresenceTimers.delete(key)

      const nextBucket = { ...(this.federationOnlineByGroup[gid] || {}) }
      if (active) nextBucket[uid] = true
      else delete nextBucket[uid]
      const nextMap = { ...this.federationOnlineByGroup }
      if (Object.keys(nextBucket).length) nextMap[gid] = nextBucket
      else delete nextMap[gid]
      this.federationOnlineByGroup = nextMap

      const member = this.groupMembers[gid]?.find((item) => item.federationId && sameId(item.userId, uid))
      if (member) member.online = active

      const conversation = groupConversation(this, gid)
      if (conversation && isFederatedDirectConversation(conversation)) {
        conversation.online = Object.keys(nextBucket).length > 0
      }

      if (active) {
        federationPresenceTimers.set(key, window.setTimeout(() => this.applyFederatedPresence(gid, uid, false, 0), ttl))
      }
    },
    /** 群变更事件帧（group_event）：成员/角色/群信息/解散的实时同步。 */
    handleGroupEvent(data) {
      if (!data?.groupId) return
      const groupId = String(data.groupId)
      if (data.action === 'message_updated') {
        this.applyFederationMessageUpdate(data.updatedMessage)
        return
      }
      if (data.action === 'federation_typing' || data.action === 'federation_presence') {
        if (departedGroups.has(groupId)) return
        const ttl = Math.max(1000, Math.min(90000, Number(data.ttlMs) || 4000))
        if (data.action === 'federation_presence' && data.memberUserId) {
          this.applyFederatedPresence(groupId, data.memberUserId, Boolean(data.active), ttl)
        } else if (data.action === 'federation_typing') {
          // 按成员点名：谁停手（active=false）或过期只清他自己，群里其他正在输入的人照常显示
          if (data.active) this.markTyping(`g${groupId}`, data.memberUserId, Math.min(ttl, 8000))
          else this.clearTyping(`g${groupId}`, data.memberUserId)
        }
        return
      }
      if (data.action === 'federation_draft') {
        if (!departedGroups.has(groupId)) this.applyFederatedDraft(groupId, data)
        return
      }
      if (data.action === 'federation_changed') {
        if (departedGroups.has(groupId)) return
        const revision = sessionRevision
        fetchImGroupFederation(groupId).then((federation) => {
          if (revision !== sessionRevision || departedGroups.has(groupId)) return
          this.updateGroupFederation({ groupId, federation, memberCount: data.memberCount })
        }).catch(() => {})
        scheduleListRefresh(this, this.groupContactsLoaded || this.loadingGroupContacts)
        return
      }
      if (data.action === 'announcement_updated') {
        if (departedGroups.has(groupId)) return
        const previous = this.groupAnnouncements[groupId]
        const conversation = groupConversation(this, groupId)
        const updatedAt = data.announcementUpdatedAt
        if ((previous && (previous.updatedAt ?? '') >= updatedAt)
            || (conversation?.announcementUpdatedAt ?? '') > updatedAt) return
        const content = data.announcement || ''
        applyAnnouncement(this, {
          groupId: data.groupId, content, updatedAt,
          updatedBy: data.actorUserId, updatedByName: data.actorNickName,
          unread: Boolean(content) && !sameId(data.actorUserId, signedInUserId(this))
            && !(conversation?.announcementUpdatedAt === updatedAt && conversation.announcementUnread === false),
          canEdit: previous?.canEdit ?? [1, 2].includes(Number(conversation?.myRole))
        })
        return
      }
      if (data.action === 'pin_added' || data.action === 'pin_removed') {
        if (departedGroups.has(groupId)) return
        const pin = data.action === 'pin_added' ? data.pinnedMessage : null
        const messageId = pin?.messageId ?? data.messageId
        if (messageId) applyPin(this, groupId, messageId, pin, true)
        return
      }
      const key = `g${data.groupId}`
      if (['messages_read', 'member_joined', 'member_removed', 'member_left'].includes(data.action)
          && sameId(this.currentConversationId, key)) {
        this.groupReadVersion += 1
      }
      if (data.action === 'messages_read') return
      const mine = sameId(data.memberUserId, this.socketUserId)
      if (data.action === 'created' || (data.action === 'member_joined' && mine)) departedGroups.delete(groupId)
      const membershipEnded = (['member_removed', 'member_left'].includes(data.action) && mine) || data.action === 'dissolved'
      const rosterChanged = ['member_joined', 'member_removed', 'member_left',
        'admin_granted', 'admin_revoked', 'owner_transferred',
        'member_muted', 'member_unmuted', 'member_identity_updated', 'bot_updated'].includes(data.action)
      if (rosterChanged && !membershipEnded && !departedGroups.has(groupId)
          && (this.groupMembers[groupId] || sameId(this.currentConversationId, key))) {
        this.loadGroupMembers(groupId, true).then(() => {
          if (data.action !== 'member_identity_updated' || data.memberUserId == null) return
          for (const conversation of [...this.conversations, ...this.groupContacts]) {
            if (sameId(conversation.groupId, groupId)) this.updateConversationProfile(conversation, String(data.memberUserId))
          }
        }).catch(() => {})
      }
      if (data.action === 'member_identity_updated' && !this.groupMembers[groupId]) {
        const conversation = groupConversation(this, groupId)
        if (conversation && sameId(conversation.lastSenderId, data.memberUserId)) {
          scheduleListRefresh(this, this.groupContactsLoaded)
        }
      }
      // 改名/换头像：直接改列表项，不用整刷
      if (data.action === 'renamed' || data.action === 'avatar_updated' || data.action === 'created') {
        for (const list of [this.conversations, this.groupContacts]) {
          const conversation = list.find((item) => sameId(item.conversationId, key))
          if (conversation) {
            conversation.groupName = data.groupName ?? conversation.groupName
            conversation.groupAvatar = data.groupAvatar ?? conversation.groupAvatar
          }
        }
      }
      if (data.action === 'renamed' || data.action === 'avatar_updated') {
        // 在途列表可能仍含修改前的群名或头像，废弃旧结果后再读。
        if (this.loadingConversations) {
          conversationVersion += 1
          scheduleListRefresh(this)
        }
        if (this.loadingGroupContacts) this.loadGroupContacts().catch(() => {})
        return
      }
      if (data.action === 'member_identity_updated') return

      // 本人成员关系结束或群解散时，联系人和历史缓存一起移除。
      if (membershipEnded) {
        if (data.action !== 'member_left') notifyGroupEvent(data, this.groupMembers[groupId])
        this.removeGroup(groupId)
        return
      }
      // 其余（被拉入/他人进出/角色变化/转让）：整刷会话列表拿服务端真相
      if (this.groupContactsLoaded || this.loadingGroupContacts) this.loadGroupContacts().catch(() => {})
      scheduleListRefresh(this)
    },
    handleSocketEnvelope(envelope) {
      const type = envelope?.type
      const data = envelope?.data
      if (type === 'ready') {
        const reconnecting = this.socketState === 'reconnecting'
        window.clearTimeout(readyTimer)
        readyTimer = null
        this.socketUserId = data?.userId
        this.socketState = 'connected'
        this.socketError = ''
        reconnectAttempts = 0
        startHeartbeat(this)
        retryPendingMessages()
        // 重连时刷新当前会话，其他会话在下次打开时补齐离线期间的消息与删除操作。
        const currentId = this.currentConversationId
        const hasHistory = this.historyLoaded[currentId]
        if (reconnecting) {
          this.refreshFriendRemarks().catch(() => {})
          this.historyLoaded = {}
          historyRequests.clear()
          resetGroupHighlights(this)
          this.livePresence = {}
          useImAppearanceStore().refreshAfterReconnect()
          for (const id of new Set([signedInUserId(this), ...Object.keys(this.liveProfiles),
            ...Object.keys(this.unavailableProfiles), ...observedProfileUsers.keys()])) {
            this.handleProfileChanged(id)
          }
          for (const groupId of Object.keys(this.groupMembers)) this.loadGroupMembers(groupId, true).catch(() => {})
          if (this.users.length) this.searchUsers(this.userKeyword).catch(() => {})
          const groupId = groupIdOf(currentId)
          if (groupId) {
            if (!this.groupMembers[groupId]) this.loadGroupMembers(groupId, true).catch(() => {})
            if (!isFederatedDirectConversation(this.currentConversation)) {
              this.loadGroupAnnouncement(groupId).catch(() => {})
              this.loadGroupPins(groupId).catch(() => {})
            }
          }
          clearHistoryLoading(this)
          if (this.groupContactsLoaded) this.loadGroupContacts().catch(() => {})
          scheduleListRefresh(this)
        }
        if (currentId && (reconnecting || (isGroupKey(currentId) && hasHistory))) {
          this.loadMessages(currentId, true)
            .then(() => this.markRead(currentId))
            .catch(() => {})
        }
        return
      }
      if (type === 'heartbeat_ack') {
        lastHeartbeatAck = Date.now()
        return
      }
      if (type === 'message' || type === 'message_ack') {
        this.handleSocketMessage(data)
        return
      }
      if (type === 'message_updated') {
        this.applyMessageUpdate(data)
        return
      }
      if (type === 'group_message' || type === 'group_message_ack') {
        this.handleGroupSocketMessage(data)
        return
      }
      if (type === 'group_event') {
        this.handleGroupEvent(data)
        return
      }
      if (type === 'appearance_changed') {
        const groupId = this.currentConversation?.groupId
        const visibleUsers = data?.catalog === true ? [
          ...observedProfileUsers.keys(),
          ...this.currentMessages.map((message) => message.senderId),
          ...(this.groupMembers[groupId] ?? []).map((member) => member.userId),
          ...this.conversations.map((conversation) => conversation.peerUserId),
          ...this.users.map((user) => user.userId)
        ] : []
        useImAppearanceStore().handleChange(data ?? {}, signedInUserId(this), visibleUsers)
        return
      }
      if (type === 'profile_changed') {
        this.handleProfileChanged(data?.userId)
        return
      }
      if (type === 'collab_event') {
        this.handleCollabEvent(data)
        return
      }
      if (type === 'visibility_changed') {
        const id = data?.groupId ? `g${data.groupId}` : data?.conversationId
        if (!id) return
        if (data.messageId) this.applyMessageHidden(id, data.messageId)
        else {
          // 会话删除可被新消息或联系人重开，跨连接的通知可能晚于恢复。
          pendingConversationDeletes.delete(String(id))
          conversationVersion += 1
          refreshConversations(this)
        }
        return
      }
      if (type === 'conversation_pin') {
        const id = data?.groupId ? `g${data.groupId}` : data?.conversationId
        if (!id) return
        conversationVersion += 1
        if (Object.hasOwn(data, 'pinnedAt')) {
          const pending = pendingConversationPins.get(String(id))
          if (pending) pending.notified = true
          applyConversationPin(this, id, data.pinnedAt)
        }
        scheduleListRefresh(this)
        return
      }
      if (type === 'conversation_notify') {
        const id = data?.groupId ? `g${data.groupId}` : data?.conversationId
        if (!id) return
        conversationVersion += 1
        applyConversationMuted(this, id, data.muted)
        scheduleListRefresh(this)
        return
      }
      if (type === 'group_read_ack') {
        this.applyReadLocally(`g${data?.groupId}`)
        return
      }
      if (type === 'pat') {
        // 拍一拍（不落库）：按视角拼文案后在对应会话插居中灰字提示行
        this.insertPatLine(data, true)
        return
      }
      if (type === 'typing') {
        // 对方正在输入（仅单聊，不落库）：置位 4 秒自动过期
        this.markTyping(data?.conversationId, data?.senderId)
        return
      }
      if (type === 'receipt') {
        this.applyReceipt(data)
        return
      }
      if (type === 'read_ack') {
        this.applyReadLocally(data?.conversationId)
        return
      }
      if (type === 'presence') {
        const online = Boolean(data?.online)
        const away = !online && Boolean(data?.away)
        const id = String(data?.userId)
        let known = observedProfileUsers.has(id) || Object.hasOwn(this.liveProfiles, id)
        this.conversations.forEach((item) => {
          if (item.chatType !== 'group' && sameId(item.peerUserId, id)) {
            known = true
            item.online = online
            item.away = away
            if (!online) this.clearTyping(item.conversationId)
          }
        })
        this.users.forEach((item) => {
          if (sameId(item.userId, id)) {
            known = true
            item.online = online
            item.away = away
          }
        })
        for (const members of Object.values(this.groupMembers)) {
          const member = members.find((entry) => sameId(entry.userId, id))
          if (member) {
            known = true
            member.online = online
          }
        }
        if (known) this.acceptPresence(id, { online, away }, ++presenceSequence)
        return
      }
      if (type === 'offline_sync_complete') {
        scheduleListRefresh(this)
        return
      }
      if (type === 'notify') {
        // 站内通知（用户数据被他人修改提醒）：转发给 notify store 更新铃铛角标/面板
        useNotifyStore().handleIncoming(data)
        return
      }
      if (type === 'error') {
        this.socketError = data?.message || '实时消息处理失败'
        // 现有错误帧没有消息 ID，亦可由已读等动作产生。待确认消息仍按 ACK 或超时更新。
      }
    }
  }
})
