import { authApi } from '@/screen/shared/api/request'

// ========== 红中麻将（后端 lxq-modules-game /api/game/mahjong/**；WS 主通道帧见 store/game.js） ==========

/** 创建房间 { rule?: RuleConfig, withBots? } → MahjongStateVO（我的视角快照，含 roomId） */
export const createMahjongRoom = (payload) => authApi.post('/api/game/mahjong/rooms', payload)

/** 大厅开放房间 → [MahjongRoomItemVO] */
export const fetchMahjongOpenRooms = () => authApi.get('/api/game/mahjong/rooms/open')

/** 我参与的未结束房间 → [MahjongRoomItemVO] */
export const fetchMahjongActiveRooms = () => authApi.get('/api/game/mahjong/rooms/active')

/** 按房间号加入 { roomNo } → MahjongStateVO */
export const joinMahjongByNo = (roomNo) => authApi.post('/api/game/mahjong/rooms/join-by-no', { roomNo })

/** 大厅直接加入 → MahjongStateVO */
export const joinMahjongRoom = (roomId, viaLink = false) => authApi.post(`/api/game/mahjong/rooms/${roomId}/join`, null, { params: viaLink ? { viaLink: true } : undefined })

/** 准备/取消准备 { ready } → MahjongStateVO（仅展示，满 4 人房主即可开始） */
export const readyMahjongRoom = (roomId, ready = true) =>
  authApi.post(`/api/game/mahjong/rooms/${roomId}/ready`, { ready })

/** 房主添加机器人 → MahjongStateVO */
export const addMahjongBot = (roomId) => authApi.post(`/api/game/mahjong/rooms/${roomId}/bots`)

/** 房主移除机器人 → MahjongStateVO */
export const removeMahjongBot = (roomId, seatNo) =>
  authApi.delete(`/api/game/mahjong/rooms/${roomId}/bots/${seatNo}`)

/** 房主开始游戏（须满 4 人）→ MahjongStateVO */
export const startMahjongGame = (roomId) => authApi.post(`/api/game/mahjong/rooms/${roomId}/start`)

/** 退出房间（等待期=释放座位/房主解散；对局期=整房流局） */
export const leaveMahjongRoom = (roomId) => authApi.post(`/api/game/mahjong/rooms/${roomId}/leave`)

/** 房主取消未开局房间 */
export const cancelMahjongRoom = (roomId) => authApi.post(`/api/game/mahjong/rooms/${roomId}/cancel`)

/** 邀请好友入座 { inviteeId } → MahjongInviteVO */
export const inviteMahjong = (roomId, inviteeId) =>
  authApi.post(`/api/game/mahjong/rooms/${roomId}/invite`, { inviteeId })

/** 我收到的待处理麻将邀请 → [MahjongInviteVO] */
export const fetchMahjongPendingInvites = () => authApi.get('/api/game/mahjong/invites/pending')

/** 接受邀请即入座 → MahjongStateVO */
export const acceptMahjongInvite = (inviteId) => authApi.post(`/api/game/mahjong/invites/${inviteId}/accept`)

/** 拒绝邀请 */
export const rejectMahjongInvite = (inviteId) => authApi.post(`/api/game/mahjong/invites/${inviteId}/reject`)

/** 房间详情=我的视角脱敏快照（断线重连恢复入口） → MahjongStateVO */
export const fetchMahjongRoom = (roomId) => authApi.get(`/api/game/mahjong/rooms/${roomId}`)

/** 动作（REST 备用通道；主通道为 WS mahjong_action 帧） */
export const sendMahjongActionRest = (roomId, payload) =>
  authApi.post(`/api/game/mahjong/rooms/${roomId}/action`, payload)

/** 动作审计时间线（进行中脱敏）→ [MahjongMoveVO] */
export const fetchMahjongMoves = (roomId) => authApi.get(`/api/game/mahjong/rooms/${roomId}/moves`)

/** 再来一局（全员确认后自动建新房同座次） → MahjongRematchVO */
export const rematchMahjong = (roomId) => authApi.post(`/api/game/mahjong/rooms/${roomId}/rematch`)

/** 房间聊天分页（旧→新） */
export const fetchMahjongRoomMessages = (roomId, params) =>
  authApi.get(`/api/game/mahjong/rooms/${roomId}/messages`, { params })

/** 房间聊天发送（REST 通道） */
export const sendMahjongRoomMessage = (roomId, content) =>
  authApi.post(`/api/game/mahjong/rooms/${roomId}/messages`, { content })

/** 我的麻将历史（已结算，分页） → GamePageResult<MahjongRoomItemVO> */
export const fetchMahjongHistory = (params) => authApi.get('/api/game/mahjong/history', { params })

/** 我的战绩 → DdzMyStatVO（同构） */
export const fetchMahjongMyStats = () => authApi.get('/api/game/mahjong/stats/me')

/** 战绩排行榜 → [DdzLeaderboardItemVO] */
export const fetchMahjongLeaderboard = (params) => authApi.get('/api/game/mahjong/stats/leaderboard', { params })

/** 默认规则与番数表 → RuleConfig */
export const fetchMahjongDefaultRule = () => authApi.get('/api/game/mahjong/rules')
