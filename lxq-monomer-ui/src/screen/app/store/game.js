// 游戏 WebSocket store（/ws/game，子协议 lxq-game）：实时对战主通道。
// 与 im store 同构的模块作用域 socket（避免 Vue 代理），但刻意精简：
// - 帧分发只做 invite.received 的内置状态维护，其余帧（move.made/game.over/…）交给页面注册的监听器
// - 无离线补发：掉线方的兜底是铃铛通知（后端 UserModifiedEvent → im_notify）与大厅/房间 REST 详情
import { defineStore } from 'pinia'
import { fetchPendingInvites } from '@/screen/entities/game/api'
import { getToken } from '@/screen/shared/api/token'
import { handleUnauthorized } from '@/screen/shared/api/request'

let socket = null
let socketToken = null
let manualClose = false
let reconnectTimer = null
let readyTimer = null
let heartbeatTimer = null
let lastHeartbeatAck = 0
let reconnectAttempts = 0
let reconnectProbe = null
let sessionRevision = 0

/** 页面级帧监听器（(type, data) => void）：房间页/大厅页挂载时注册、卸载时移除 */
const frameListeners = new Set()

function buildSocketUrl() {
  const base = String(import.meta.env.VITE_SCREEN_BASE_API || '').replace(/\/+$/, '')
  const url = new URL(`${base}/ws/game`, window.location.origin)
  url.protocol = url.protocol === 'https:' ? 'wss:' : 'ws:'
  return url.toString()
}

function sendEnvelope(type, data) {
  if (!socket || socket.readyState !== WebSocket.OPEN) return false
  socket.send(JSON.stringify(data === undefined ? { type } : { type, data }))
  return true
}

function clearTimers() {
  window.clearTimeout(reconnectTimer)
  window.clearTimeout(readyTimer)
  window.clearInterval(heartbeatTimer)
  reconnectTimer = null
  readyTimer = null
  heartbeatTimer = null
}

let visibilityBound = false

function bindVisibilityHeartbeat() {
  if (visibilityBound) return
  visibilityBound = true
  document.addEventListener('visibilitychange', () => {
    if (document.visibilityState === 'visible' && socket?.readyState === WebSocket.OPEN) {
      sendEnvelope('heartbeat')
    }
  })
}

function startHeartbeat(store) {
  window.clearInterval(heartbeatTimer)
  lastHeartbeatAck = Date.now()
  bindVisibilityHeartbeat()
  sendEnvelope('heartbeat')
  heartbeatTimer = window.setInterval(() => {
    if (!socket || socket.readyState !== WebSocket.OPEN) return
    if (Date.now() - lastHeartbeatAck > 75_000) {
      socket.close(4000, '心跳超时')
      return
    }
    sendEnvelope('heartbeat')
  }, 25_000)
  store.socketError = ''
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

  // 浏览器拿不到 WS 握手 401（只见 1006）：REST 探测会话是否仍有效，失效即停止重连
  if (!reconnectProbe) {
    reconnectProbe = store.loadPendingInvites()
      .catch(() => {
        if (!getToken()) store.disconnect()
      })
      .finally(() => { reconnectProbe = null })
  }
}

function openSocket(store) {
  if (!socketToken || manualClose) return
  clearTimers()
  store.socketState = reconnectAttempts ? 'reconnecting' : 'connecting'
  store.socketError = ''
  try {
    const connectionToken = socketToken
    const currentSocket = new WebSocket(buildSocketUrl(), ['lxq-game', connectionToken])
    socket = currentSocket
    currentSocket.onopen = () => {
      if (socket !== currentSocket) return
      readyTimer = window.setTimeout(() => {
        if (store.socketState !== 'connected' && socket === currentSocket) {
          currentSocket.close(4001, '认证响应超时')
        }
      }, 10_000)
    }
    currentSocket.onmessage = (event) => {
      if (socket !== currentSocket) return
      try {
        store.handleFrame(JSON.parse(event.data))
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

export const useGameStore = defineStore('game', {
  state: () => ({
    socketUserId: null,
    /** 待处理邀请（invite.received 帧实时维护 + REST 兜底刷新） */
    pendingInvites: [],
    /** 最近一次非法落子提示 { roomId, message, at }（房间页 watch 弹提示） */
    lastMoveError: null,
    socketState: 'disconnected',
    socketError: ''
  }),
  actions: {
    updateAccess(token) {
      if (manualClose) return
      socketToken = token
      if (!socket || socket.readyState === WebSocket.CLOSED) openSocket(this)
    },
    connect(token) {
      socketToken = token || null
      manualClose = false
      reconnectAttempts = 0
      if (!socketToken) return
      this.loadPendingInvites().catch(() => {})
      openSocket(this)
    },
    resume() {
      if (!socketToken || manualClose) return
      if (!socket) openSocket(this)
      else if (socket.readyState === WebSocket.OPEN) sendEnvelope('heartbeat')
      this.loadPendingInvites().catch(() => {})
    },
    disconnect() {
      manualClose = true
      socketToken = null
      clearTimers()
      if (socket) {
        socket.onclose = null
        socket.close()
        socket = null
      }
      this.socketState = 'disconnected'
      this.socketUserId = null
    },
    /** 登出清空界面态 */
    resetState() {
      sessionRevision++
      this.disconnect()
      this.pendingInvites = []
      this.lastMoveError = null
      this.socketError = ''
    },
    async loadPendingInvites() {
      const revision = sessionRevision
      const list = await fetchPendingInvites()
      if (revision !== sessionRevision) return []
      this.pendingInvites = list || []
      return this.pendingInvites
    },
    /** 页面帧监听：onMounted 注册 / onBeforeUnmount 移除 */
    addFrameListener(fn) {
      if (typeof fn === 'function') frameListeners.add(fn)
      return () => frameListeners.delete(fn)
    },
    /** 帧统一分发：内置状态维护 + 页面监听器 */
    handleFrame(envelope) {
      const { type, data } = envelope || {}
      switch (type) {
        case 'ready':
          reconnectAttempts = 0
          this.socketUserId = data?.userId ?? null
          this.socketState = 'connected'
          startHeartbeat(this)
          break
        case 'heartbeat_ack':
          lastHeartbeatAck = Date.now()
          break
        case 'invite.received':
          if (data?.id && !this.pendingInvites.some((item) => String(item.id) === String(data.id))) {
            this.pendingInvites.unshift(data)
          }
          break
        case 'move.rejected':
          this.lastMoveError = {
            roomId: data?.roomId,
            message: data?.message || '落子失败',
            at: Date.now()
          }
          break
        default:
          break
      }
      frameListeners.forEach((fn) => {
        try { fn(type, data) } catch { /* 单个监听器异常不影响其余 */ }
      })
    },
    // ---- WS 上行（REST 备用通道见 entities/game/api） ----
    sendMove(roomId, x, y) {
      return sendEnvelope('game_move', { roomId: Number(roomId), x, y })
    },
    sendResign(roomId) {
      return sendEnvelope('resign', { roomId: Number(roomId) })
    },
    sendRematch(roomId) {
      return sendEnvelope('rematch', { roomId: Number(roomId) })
    },
    /** 观战订阅（房间页非对局方进入时发；服务端回 watch.ack 携带实时观战人数） */
    sendWatch(roomId) {
      return sendEnvelope('watch', { roomId: Number(roomId) })
    },
    sendUnwatch(roomId) {
      return sendEnvelope('unwatch', { roomId: Number(roomId) })
    },
    /** 对局内聊天主通道（REST 备用 sendGameRoomMessage） */
    sendRoomMessage(roomId, content) {
      return sendEnvelope('room_message', { roomId: Number(roomId), content })
    },
    /** 斗地主动作主通道（data：roomId/action/bidScore/cards；REST 备用 sendDdzActionRest） */
    sendDdzAction(roomId, action, payload = {}) {
      return sendEnvelope('ddz_action', { roomId: Number(roomId), action, ...payload })
    },
    /** 牛马杀动作/应答主通道（kind=act 出牌动作 / kind=reply 询问应答；REST 备用见 entities/game/nms） */
    sendNmsAct(roomId, payload = {}) {
      return sendEnvelope('nms_action', { roomId: Number(roomId), kind: 'act', ...payload })
    },
    sendNmsReply(roomId, payload = {}) {
      return sendEnvelope('nms_action', { roomId: Number(roomId), kind: 'reply', ...payload })
    },
    /** 麻将动作主通道（data：roomId/action=DISCARD|HU|GANG|PENG|CHI|PASS/tile/gangKind；REST 备用见 entities/game/mahjong） */
    sendMahjongAction(roomId, payload = {}) {
      return sendEnvelope('mahjong_action', { roomId: Number(roomId), ...payload })
    },

    /** 狼人杀对局动作（action=GUARD|WOLF_KILL|WOLF_CHAT|SEER_CHECK|SEER_SKIP|WITCH_SAVE|
     *  WITCH_POISON|WITCH_SKIP|SPEECH_DONE|VOTE|VOTE_ABSTAIN|HUNTER_SHOT|HUNTER_SKIP） */
    sendWerewolfAction(roomId, payload = {}) {
      return sendEnvelope('werewolf_action', { roomId: Number(roomId), ...payload })
    }
  }
})
