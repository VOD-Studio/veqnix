// IM 新消息提醒中枢：站内悬浮卡片 + 桌面系统通知 + 提示音 + 标题闪烁。
// im store 收到"他人新发且本人未正在查看"的消息时调 notifyIncomingMessage()；
// 本模块不反向依赖 store，悬浮卡片状态经 notifyState 由 ImNotifyHost.vue 渲染。
import { reactive, ref } from 'vue'
import { imageVariant } from '@/utils/imageVariant'
import { portalLogo } from '@/screen/shared/brand'
import { mediaPreviewText } from '@/screen/entities/im/media'
import { groupNameById, groupPreviewText } from '@/screen/entities/im/mentions'
import { readSitePreferences } from '@/screen/app/store/sitePreferences'
import { useRemarkStore } from '@/screen/app/store/remark'
import { isChatForeground, watchChatVisibility } from '@/screen/features/im/chatForeground'
import { inApp } from '@/screen/shared/native'

export const notifyState = reactive({ toasts: [] })
// 手机横屏仍用移动提醒策略。切换布局时清空旧卡片，避免解锁、旋转或返回聊天后重放。
const phone = globalThis.matchMedia?.('(max-width: 767px), (pointer: coarse) and (max-height: 767px)')
export const desktopAlerts = ref(!inApp && !phone?.matches)
phone?.addEventListener('change', () => {
  desktopAlerts.value = !inApp && !phone.matches
  if (!desktopAlerts.value) resetIncomingNotifications()
})

const TOAST_TTL = 6500
const MENTION_TOAST_TTL = 9000
const MAX_TOASTS = 3
const DING_MIN_INTERVAL = 1200
let toastSeq = 0
let lastDingAt = 0
let lastDingUrgent = false
let audioCtx = null
let titleTimer = null
let savedTitle = ''
let flashText = ''

/* ---------------- 提示音：WebAudio 双音"叮"，无音频资源 ----------------
 * 浏览器自动播放策略要求音频上下文必须先经一次用户手势解锁，
 * 因此在首次 pointerdown/keydown 时创建并 resume；未解锁前静默跳过。 */
if (typeof window !== 'undefined') {
  const unlockAudio = () => {
    if (!desktopAlerts.value || audioCtx?.state === 'running') return
    try {
      const Ctor = window.AudioContext || window.webkitAudioContext
      if (!Ctor) return
      audioCtx = audioCtx || new Ctor()
      if (audioCtx.state === 'suspended') audioCtx.resume()
    } catch { /* 无音频设备等情况忽略 */ }
  }
  window.addEventListener('portal:hide-notifications', resetIncomingNotifications)
  window.addEventListener('pointerdown', unlockAudio)
  window.addEventListener('keydown', unlockAudio)
  // iOS Safari 的 AudioContext 有时只在 touchend 里才允许 resume
  window.addEventListener('touchend', unlockAudio)
}

function playDing(urgent = false) {
  if (!audioCtx || audioCtx.state !== 'running') return
  const now = Date.now()
  if (now - lastDingAt < DING_MIN_INTERVAL && (!urgent || lastDingUrgent)) return
  lastDingAt = now
  lastDingUrgent = urgent
  try {
    const tones = urgent ? [880, 1046, 784] : [880, 587]
    const gainPeak = urgent ? 0.09 : 0.07
    tones.forEach((freq, index) => {
      const osc = audioCtx.createOscillator()
      const gain = audioCtx.createGain()
      const start = audioCtx.currentTime + index * 0.12
      osc.type = 'sine'
      osc.frequency.value = freq
      gain.gain.setValueAtTime(0.0001, start)
      gain.gain.exponentialRampToValueAtTime(gainPeak, start + 0.02)
      gain.gain.exponentialRampToValueAtTime(0.0001, start + 0.3)
      osc.connect(gain).connect(audioCtx.destination)
      osc.start(start)
      osc.stop(start + 0.32)
    })
  } catch { /* 播放失败静默 */ }
}

/* ---------------- 标题闪烁：仅标签页隐藏时，回到前台立即恢复 ---------------- */
function startTitleFlash(text, urgent = false) {
  if (titleTimer) {
    if (urgent || !flashText.startsWith('有人@你')) flashText = text
    return
  }
  flashText = text
  savedTitle = document.title
  let lit = false
  titleTimer = window.setInterval(() => {
    const label = hideDetails() ? '你有新消息' : flashText
    if (!titleTimer) return // 偏好切换时已同步停止闪烁
    lit = !lit
    document.title = lit ? `【${label}】${savedTitle}` : savedTitle
  }, 1200)
}

function stopTitleFlash() {
  if (!titleTimer) return
  window.clearInterval(titleTimer)
  titleTimer = null
  document.title = savedTitle
}

if (typeof document !== 'undefined') {
  watchChatVisibility(() => {
    if (!isChatForeground()) {
      pauseToastTimers()
      return
    }
    stopTitleFlash()
    // 后台期间排队的卡片不计时，回到前台才续跑自动消失倒计时
    notifyState.toasts.forEach(armToastTimer)
  })
}

/* ---------------- 站内悬浮卡片 ---------------- */
export function dismissToast(id) {
  const index = notifyState.toasts.findIndex((item) => item.id === id)
  if (index < 0) return
  window.clearTimeout(notifyState.toasts[index].timer)
  notifyState.toasts.splice(index, 1)
}

/** 标签页隐藏时暂停倒计时（记录剩余毫秒），回到前台续跑，保证后台期间卡片不消失。 */
function armToastTimer(toast) {
  if (toast.timer || toast.holds.size || !isChatForeground()) return
  const delay = toast.remaining ?? toast.duration ?? TOAST_TTL
  toast.expiresAt = performance.now() + delay
  toast.timer = window.setTimeout(() => dismissToast(toast.id), delay)
}

function pauseToastTimer(toast) {
  if (!toast.timer) return
  window.clearTimeout(toast.timer)
  toast.timer = null
  toast.remaining = Math.max(0, toast.expiresAt - performance.now())
}

function pauseToastTimers() {
  notifyState.toasts.forEach(pauseToastTimer)
}

const desktopMessages = new Set()

export function resetIncomingNotifications() {
  for (const message of desktopMessages) {
    try { message.close?.() } catch { /* 系统通知不可关闭时也要清除标题和浮窗 */ }
  }
  desktopMessages.clear()
  for (const toast of notifyState.toasts) window.clearTimeout(toast.timer)
  notifyState.toasts = []
  stopTitleFlash()
}

export function holdToast(id, reason, held) {
  const toast = notifyState.toasts.find((item) => item.id === id)
  if (!toast) return
  if (held) {
    toast.holds.add(reason)
    pauseToastTimer(toast)
  } else {
    toast.holds.delete(reason)
    armToastTimer(toast)
  }
}

function insertToast(payload) {
  const id = ++toastSeq
  notifyState.toasts.unshift({ ...payload, id, timer: null, remaining: null, holds: new Set() })
  armToastTimer(notifyState.toasts[0])
  while (notifyState.toasts.length > MAX_TOASTS) dismissToast(notifyState.toasts.at(-1).id)
  return id
}

export function notifyTaskReminder(title) {
  if (!desktopAlerts.value) return
  return insertToast({ kind: 'reminder', title })
}

export function dismissWithUndo(id) {
  const toast = notifyState.toasts.find((item) => item.id === id)
  dismissToast(id)
  if (toast?.kind !== 'message') return undefined

  const { conversationId, title, preview, avatar, count, mentioned } = toast
  return insertToast({
    kind: 'undo',
    title: '已关闭提醒',
    duration: 5000,
    undo() {
      const hidden = hideDetails()
      const current = notifyState.toasts.find((item) =>
        item.kind === 'message' && String(item.conversationId) === String(conversationId))
      if (hidden) return current?.id ?? privateToast(conversationId)
      return current?.id ?? insertToast({
        kind: 'message', conversationId, title, preview, avatar, count, mentioned: Boolean(mentioned),
        duration: mentioned ? MENTION_TOAST_TTL : TOAST_TTL
      })
    }
  })
}

function dismissByConversation(conversationId) {
  notifyState.toasts
    .filter((item) => item.kind === 'message' && String(item.conversationId) === String(conversationId))
    .forEach((item) => dismissToast(item.id))
}

function pushToast({ conversationId, title, preview, avatar, mentioned = false }) {
  // 同一会话合并为一张卡片：更新最新预览并累计条数，避免连发消息刷屏；@我 标记升级不降级
  const existing = notifyState.toasts.find(
    (item) => item.kind === 'message' && String(item.conversationId) === String(conversationId))
  if (existing) {
    existing.title = title
    existing.avatar = avatar
    existing.preview = preview
    existing.count += 1
    existing.mentioned = Boolean(existing.mentioned || mentioned)
    existing.duration = existing.mentioned ? MENTION_TOAST_TTL : TOAST_TTL
    window.clearTimeout(existing.timer)
    existing.timer = null
    existing.remaining = null
    armToastTimer(existing)
    return existing.id
  }
  return insertToast({
    kind: 'message',
    conversationId,
    title,
    preview,
    avatar,
    mentioned: Boolean(mentioned),
    duration: mentioned ? MENTION_TOAST_TTL : TOAST_TTL,
    count: 1
  })
}

/* ---------------- 桌面系统通知（Notification API） ---------------- */
export function desktopPermission() {
  if (globalThis.isSecureContext === false) return 'insecure'
  if (typeof Notification === 'undefined') return 'unsupported'
  return Notification.permission
}

/** 必须由用户手势触发（聊天页横幅按钮点击调用）。 */
export async function requestDesktopPermission() {
  const permission = desktopPermission()
  if (permission !== 'default') return permission
  try {
    return await Notification.requestPermission()
  } catch {
    return desktopPermission()
  }
}

/** 通知图标要求绝对地址；头像 127.0.0.1 回环地址改写为当前源经网关路径（同 AppAvatar 策略）。 */
function absoluteIcon(src) {
  const value = String(src || '').trim()
  if (!value) return undefined
  try {
    if (/^https?:\/\//i.test(value)) {
      const url = new URL(value)
      if (url.hostname === '127.0.0.1' || url.hostname === 'localhost') {
        return new URL(`/file${url.pathname}`, window.location.origin).toString()
      }
      return value
    }
    return new URL(value, window.location.origin).toString()
  } catch {
    return undefined
  }
}

function desktopNotify({ conversationId, title, body, avatar }) {
  const prefs = readSitePreferences()
  if (!prefs.desktopNotifyEnabled) return
  if (prefs.desktopNotifyDetailMode === 'hidden') {
    title = '云门户 · 新消息'
    body = '你收到一条新消息'
    avatar = portalLogo
  }
  if (desktopPermission() !== 'granted') return
  try {
    const notification = new Notification(title, {
      body,
      icon: absoluteIcon(imageVariant(avatar, 's')) || absoluteIcon(portalLogo),
      // tag 按会话去重：同一人连发只刷新同一条通知；renotify 保持再次提醒
      tag: `im-${conversationId}`,
      renotify: true,
      // 提示音由 playDing 统一播放，避免与系统提示音重复
      silent: true
    })
    desktopMessages.add(notification)
    notification.onclose = () => desktopMessages.delete(notification)
    notification.onclick = () => {
      window.focus()
      openConversation(conversationId)
      notification.close()
    }
  } catch { /* 部分环境构造即抛（如无通知服务），忽略 */ }
}

/* ---------------- 跳转会话（动态引入 router，规避与 store 的静态循环依赖） ---------------- */
export async function openConversation(conversationId) {
  dismissByConversation(conversationId)
  const { default: router } = await import('@/router')
  if (!conversationId) {
    router.push('/chat')
    return
  }
  const key = String(conversationId)
  // 群事件静态卡片（被移出/解散）：群已不可进入，只回聊天首页
  if (key.startsWith('group-event:')) {
    router.push('/chat')
    return
  }
  // 群会话键 `g${groupId}` → 按 groupId query 进入（ChatPage 解析后键化选中）
  if (key.startsWith('g')) {
    router.push({ path: '/chat', query: { groupId: key.slice(1) } })
    return
  }
  router.push({ path: '/chat', query: { conversationId } })
}

function hideDetails() {
  return readSitePreferences().desktopNotifyDetailMode === 'hidden'
}

function privateToast(conversationId) {
  return pushToast({ conversationId, title: '云门户 · 新消息', preview: '收到一条新消息 · 点击查看', avatar: portalLogo })
}

/**
 * 新消息提醒总入口。调用条件与未读数累加一致（新发、发给本人、本人未正在查看该会话）：
 * - 手机保留会话未读和安卓系统通知，不入站内提醒队列。
 * - 桌面：站内悬浮卡片 + 提示音（后台到达的卡片暂停计时，回到前台仍能看到）
 * - 标签页隐藏：另加桌面通知（需 https/localhost 且已授权）与标题闪烁
 */
export function notifyIncomingMessage(store, message, options = {}) {
  if (!desktopAlerts.value) return
  const conversationId = message.conversationId
  const conversation = (store.conversations || []).find(
    (item) => String(item.conversationId) === String(conversationId))
  if (conversation?.notifyMuted && !options?.mentioned) return
  if (hideDetails()) {
    privateToast(conversationId)
    playDing()
    if (!isChatForeground()) {
      startTitleFlash('你有新消息', true)
      desktopNotify({ conversationId, title: '云门户 · 新消息', body: '你收到一条新消息', avatar: portalLogo })
    }
    return
  }
  const mentioned = Boolean(options?.mentioned)
  const isGroup = conversation?.chatType === 'group' || message.chatType === 'group'
  let title
  let avatar
  let preview
  if (isGroup) {
    // 群聊：标题=群名，预览带发送者昵称（成员名录优先，跨站消息回退 senderDisplayName），头像=群头像
    title = useRemarkStore().displayNameOf(conversation?.directPeerUserId, conversation?.groupName || '群聊')
    avatar = conversation?.groupAvatar || ''
    const groupId = conversation?.groupId ?? message.groupId
    const members = store.groupMembers?.[groupId]
    const remarks = useRemarkStore()
    const resolveName = (id, fallback, address) => address ? store.groupDisplayName(groupId, id, fallback, address) : groupNameById(members, remarks, id, fallback)
    const senderName = resolveName(message.senderId, message.senderDisplayName)
    const body = mediaPreviewText(message.msgType, message.content, resolveName) || '发来一条消息'
    preview = groupPreviewText(body, message.msgType, message.mentionList, members, remarks).slice(0, 80)
    if (senderName && ![8, 12].includes(Number(message.msgType))) preview = `${senderName}：${preview}`
  } else {
    preview = (mediaPreviewText(message.msgType, message.content) || '发来一条消息').slice(0, 80)
    title = useRemarkStore().peerNameOf(conversation, '新消息')
    avatar = conversation?.peerAvatar || ''
  }

  pushToast({ conversationId, title, preview, avatar, mentioned })
  playDing(mentioned)
  try { navigator.vibrate?.(mentioned ? [120, 60, 120] : 150) } catch { /* 不支持时忽略 */ }

  if (!isChatForeground()) {
    startTitleFlash(mentioned ? `有人@你 · ${title}` : `${title} 发来新消息`, mentioned)
    desktopNotify({
      conversationId,
      title: mentioned ? `有人@你 · ${title}` : `即时协作 · ${title}`,
      body: mentioned ? `[有人@我] ${preview}` : preview,
      avatar
    })
  }
}

/**
 * 群变更提醒（被移出/群解散）：静态卡片（点击只回聊天首页，不进群），不触发桌面通知——
 * 这两类场景已同步发 im_notify 铃铛，悬浮卡片只做即时提示。
 */
export function notifyGroupEvent(payload, members) {
  if (!desktopAlerts.value) return
  if (hideDetails()) {
    privateToast(`group-event:${payload?.groupId || ''}`)
    playDing()
    return
  }
  const removed = payload?.action === 'member_removed'
  const title = payload?.groupName ? `群聊「${payload.groupName}」` : '群聊变更'
  // 操作人按本人备注优先解析（帧内 actorNickName 是操作者昵称快照）
  const actorName = groupNameById(members, useRemarkStore(), payload?.actorUserId, payload?.actorNickName || '')
  const preview = removed
    ? `你已被 ${actorName || '管理员'} 移出该群`
    : `该群已被 ${actorName || '群主'} 解散`
  pushToast({
    conversationId: `group-event:${payload?.groupId || ''}`,
    title,
    preview,
    avatar: payload?.groupAvatar || ''
  })
  playDing()
}
