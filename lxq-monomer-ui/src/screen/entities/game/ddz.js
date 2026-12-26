import { authApi } from '@/screen/shared/api/request'

// ========== 斗地主（后端 lxq-modules-game /api/game/ddz/**；WS 主通道帧见 store/game.js） ==========

/** 创建房间 { playerMode: 3|4 } → DdzStateVO（我的视角快照，含 roomId） */
export const createDdzRoom = (playerMode) => authApi.post('/api/game/ddz/rooms', { playerMode })

/** 大厅开放房间（未满员可直接入座） → [DdzRoomItemVO] */
export const fetchDdzOpenRooms = () => authApi.get('/api/game/ddz/rooms/open')

/** 我参与的未结束房间 → [DdzRoomItemVO] */
export const fetchDdzActiveRooms = () => authApi.get('/api/game/ddz/rooms/active')

/** 大厅直接加入（满员自动开局） → DdzStateVO */
export const joinDdzRoom = (roomId, viaLink = false) => authApi.post(`/api/game/ddz/rooms/${roomId}/join`, null, { params: viaLink ? { viaLink: true } : undefined })

/** 退出房间（等待期=释放座位/房主解散；叫分期=整房流局） */
export const leaveDdzRoom = (roomId) => authApi.post(`/api/game/ddz/rooms/${roomId}/leave`)

/** 房主取消未开局房间 */
export const cancelDdzRoom = (roomId) => authApi.post(`/api/game/ddz/rooms/${roomId}/cancel`)

/** 邀请好友入座 { inviteeId } → DdzInviteVO */
export const inviteDdz = (roomId, inviteeId) =>
  authApi.post(`/api/game/ddz/rooms/${roomId}/invite`, { inviteeId })

/** 我收到的待处理斗地主邀请 → [DdzInviteVO] */
export const fetchDdzPendingInvites = () => authApi.get('/api/game/ddz/invites/pending')

/** 接受邀请即入座 → DdzStateVO */
export const acceptDdzInvite = (inviteId) => authApi.post(`/api/game/ddz/invites/${inviteId}/accept`)

/** 拒绝邀请 */
export const rejectDdzInvite = (inviteId) => authApi.post(`/api/game/ddz/invites/${inviteId}/reject`)

/** 房间详情=我的视角全量快照（断线重连恢复入口） → DdzStateVO */
export const fetchDdzRoom = (roomId) => authApi.get(`/api/game/ddz/rooms/${roomId}`)

/** 动作记录时间线（进行中 DEAL 只给本人手牌；结算后全员亮牌） → [DdzMoveVO] */
export const fetchDdzMoves = (roomId) => authApi.get(`/api/game/ddz/rooms/${roomId}/moves`)

/** 对局动作（REST 备用通道；主通道为 WS ddz_action 帧） { action:'bid'|'play'|'pass', bidScore?, cards? } */
export const sendDdzActionRest = (roomId, payload) =>
  authApi.post(`/api/game/ddz/rooms/${roomId}/action`, payload)

/** 出牌提示（mustPass=true 表示要不起） → DdzHintVO */
export const fetchDdzHint = (roomId) => authApi.post(`/api/game/ddz/rooms/${roomId}/hint`)

/** 认输（立即结算认输方负） */
export const resignDdz = (roomId) => authApi.post(`/api/game/ddz/rooms/${roomId}/resign`)

/** 再来一局（全员确认后自动建新房同座次） → DdzRematchVO */
export const rematchDdz = (roomId) => authApi.post(`/api/game/ddz/rooms/${roomId}/rematch`)

/** 我的斗地主历史（已结算，分页） → GamePageResult<DdzRoomItemVO> */
export const fetchDdzHistory = (params) => authApi.get('/api/game/ddz/history', { params })

/** 房间聊天分页（旧→新） */
export const fetchDdzRoomMessages = (roomId, params) =>
  authApi.get(`/api/game/ddz/rooms/${roomId}/messages`, { params })

/** 房间聊天发送（REST 通道） */
export const sendDdzRoomMessage = (roomId, content) =>
  authApi.post(`/api/game/ddz/rooms/${roomId}/messages`, { content })

/** 我的战绩（场次/胜场/胜率/春天数/胜率名次） → DdzMyStatVO */
export const fetchDdzMyStats = () => authApi.get('/api/game/ddz/stats/me')

/** 战绩排行榜（sortBy：winRate 默认/winGames/totalGames） → [DdzLeaderboardItemVO] */
export const fetchDdzLeaderboard = (params) => authApi.get('/api/game/ddz/stats/leaderboard', { params })
