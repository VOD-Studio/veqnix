import { authApi } from '@/screen/shared/api/request'

// ========== 狼人杀（后端 lxq-modules-game /api/game/werewolf/**；WS 主通道帧见 store/game.js） ==========

/** 创建房间 { rule?: RuleConfig, withBots? } → WerewolfStateVO（我的视角快照，含 roomId） */
export const createWerewolfRoom = (payload) => authApi.post('/api/game/werewolf/rooms', payload)

/** 大厅开放房间 → [WerewolfRoomItemVO] */
export const fetchWerewolfOpenRooms = () => authApi.get('/api/game/werewolf/rooms/open')

/** 我参与的未结束房间 → [WerewolfRoomItemVO] */
export const fetchWerewolfActiveRooms = () => authApi.get('/api/game/werewolf/rooms/active')

/** 按房间号加入 { roomNo } → WerewolfStateVO */
export const joinWerewolfByNo = (roomNo) => authApi.post('/api/game/werewolf/rooms/join-by-no', { roomNo })

/** 大厅直接加入 → WerewolfStateVO */
export const joinWerewolfRoom = (roomId, viaLink = false) => authApi.post(`/api/game/werewolf/rooms/${roomId}/join`, null, { params: viaLink ? { viaLink: true } : undefined })

/** 准备/取消准备 { ready } → WerewolfStateVO（仅展示，满员房主即可开始） */
export const readyWerewolfRoom = (roomId, ready = true) =>
  authApi.post(`/api/game/werewolf/rooms/${roomId}/ready`, { ready })

/** 房主添加机器人 → WerewolfStateVO */
export const addWerewolfBot = (roomId) => authApi.post(`/api/game/werewolf/rooms/${roomId}/bots`)

/** 房主移除机器人 → WerewolfStateVO */
export const removeWerewolfBot = (roomId, seatNo) =>
  authApi.delete(`/api/game/werewolf/rooms/${roomId}/bots/${seatNo}`)

/** 房主开始游戏（须满员）→ WerewolfStateVO */
export const startWerewolfGame = (roomId) => authApi.post(`/api/game/werewolf/rooms/${roomId}/start`)

/** 退出房间（等待期=释放座位/房主解散；对局期=整房流局） */
export const leaveWerewolfRoom = (roomId) => authApi.post(`/api/game/werewolf/rooms/${roomId}/leave`)

/** 房主取消未开局房间 */
export const cancelWerewolfRoom = (roomId) => authApi.post(`/api/game/werewolf/rooms/${roomId}/cancel`)

/** 邀请好友入座 { inviteeId } → WerewolfInviteVO */
export const inviteWerewolf = (roomId, inviteeId) =>
  authApi.post(`/api/game/werewolf/rooms/${roomId}/invite`, { inviteeId })

/** 我收到的待处理狼人杀邀请 → [WerewolfInviteVO] */
export const fetchWerewolfPendingInvites = () => authApi.get('/api/game/werewolf/invites/pending')

/** 接受邀请即入座 → WerewolfStateVO */
export const acceptWerewolfInvite = (inviteId) => authApi.post(`/api/game/werewolf/invites/${inviteId}/accept`)

/** 拒绝邀请 */
export const rejectWerewolfInvite = (inviteId) => authApi.post(`/api/game/werewolf/invites/${inviteId}/reject`)

/** 房间详情=我的视角脱敏快照（断线重连恢复入口） → WerewolfStateVO */
export const fetchWerewolfRoom = (roomId) => authApi.get(`/api/game/werewolf/rooms/${roomId}`)

/** 动作（REST 备用通道；主通道为 WS werewolf_action 帧） */
export const sendWerewolfActionRest = (roomId, payload) =>
  authApi.post(`/api/game/werewolf/rooms/${roomId}/action`, payload)

/** 动作审计时间线（进行中脱敏）→ [WerewolfMoveVO] */
export const fetchWerewolfMoves = (roomId) => authApi.get(`/api/game/werewolf/rooms/${roomId}/moves`)

/** 再来一局（全员确认后自动建新房同座次） → WerewolfRematchVO */
export const rematchWerewolf = (roomId) => authApi.post(`/api/game/werewolf/rooms/${roomId}/rematch`)

/** 房间聊天分页（旧→新） */
export const fetchWerewolfRoomMessages = (roomId, params) =>
  authApi.get(`/api/game/werewolf/rooms/${roomId}/messages`, { params })

/** 房间聊天发送（REST 通道） */
export const sendWerewolfRoomMessage = (roomId, content) =>
  authApi.post(`/api/game/werewolf/rooms/${roomId}/messages`, { content })

/** 我的狼人杀历史（已结算，分页） → GamePageResult<WerewolfRoomItemVO> */
export const fetchWerewolfHistory = (params) => authApi.get('/api/game/werewolf/history', { params })

/** 我的战绩 → DdzMyStatVO（同构） */
export const fetchWerewolfMyStats = () => authApi.get('/api/game/werewolf/stats/me')

/** 战绩排行榜 → [DdzLeaderboardItemVO] */
export const fetchWerewolfLeaderboard = (params) => authApi.get('/api/game/werewolf/stats/leaderboard', { params })

/** 默认规则 → RuleConfig */
export const fetchWerewolfDefaultRule = () => authApi.get('/api/game/werewolf/rules')
