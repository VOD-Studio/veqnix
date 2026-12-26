import { authApi } from '@/screen/shared/api/request'

// ========== 牛马杀（后端 lxq-modules-game /api/game/nms/**；WS 主通道帧见 store/game.js） ==========

/** 创建房间 { playerMode: 4~8, botLevel?, withBots? } → NmsStateVO（我的视角快照，含 roomId） */
export const createNmsRoom = (payload) => authApi.post('/api/game/nms/rooms', payload)

/** 大厅开放房间 → [NmsRoomItemVO] */
export const fetchNmsOpenRooms = () => authApi.get('/api/game/nms/rooms/open')

/** 我参与的未结束房间 → [NmsRoomItemVO] */
export const fetchNmsActiveRooms = () => authApi.get('/api/game/nms/rooms/active')

/** 大厅直接加入 → NmsStateVO */
export const joinNmsRoom = (roomId, viaLink = false) => authApi.post(`/api/game/nms/rooms/${roomId}/join`, null, { params: viaLink ? { viaLink: true } : undefined })

/** 房主添加机器人 { botLevel? } → NmsStateVO */
export const addNmsBot = (roomId, botLevel) =>
  authApi.post(`/api/game/nms/rooms/${roomId}/bots`, botLevel ? { botLevel } : {})

/** 房主移除机器人 → NmsStateVO */
export const removeNmsBot = (roomId, seatNo) =>
  authApi.delete(`/api/game/nms/rooms/${roomId}/bots/${seatNo}`)

/** 房主开始游戏（已入座 4~8 人即可）→ NmsStateVO */
export const startNmsGame = (roomId) => authApi.post(`/api/game/nms/rooms/${roomId}/start`)

/** 退出房间（等待期=释放座位/房主解散；对局期=整房流局） */
export const leaveNmsRoom = (roomId) => authApi.post(`/api/game/nms/rooms/${roomId}/leave`)

/** 房主取消未开局房间 */
export const cancelNmsRoom = (roomId) => authApi.post(`/api/game/nms/rooms/${roomId}/cancel`)

/** 邀请好友入座 { inviteeId } → NmsInviteVO */
export const inviteNms = (roomId, inviteeId) =>
  authApi.post(`/api/game/nms/rooms/${roomId}/invite`, { inviteeId })

/** 我收到的待处理牛马杀邀请 → [NmsInviteVO] */
export const fetchNmsPendingInvites = () => authApi.get('/api/game/nms/invites/pending')

/** 接受邀请即入座 → NmsStateVO */
export const acceptNmsInvite = (inviteId) => authApi.post(`/api/game/nms/invites/${inviteId}/accept`)

/** 拒绝邀请 */
export const rejectNmsInvite = (inviteId) => authApi.post(`/api/game/nms/invites/${inviteId}/reject`)

/** 房间详情=我的视角脱敏快照（断线重连恢复入口） → NmsStateVO */
export const fetchNmsRoom = (roomId) => authApi.get(`/api/game/nms/rooms/${roomId}`)

/** 出牌动作（REST 备用通道；主通道为 WS nms_action 帧） */
export const sendNmsActionRest = (roomId, payload) =>
  authApi.post(`/api/game/nms/rooms/${roomId}/action`, payload)

/** 询问应答/收集提交（REST 备用通道） */
export const sendNmsReplyRest = (roomId, payload) =>
  authApi.post(`/api/game/nms/rooms/${roomId}/reply`, payload)

/** 动作审计时间线 → [NmsMoveVO] */
export const fetchNmsMoves = (roomId) => authApi.get(`/api/game/nms/rooms/${roomId}/moves`)

/** 再来一局（全员确认后自动建新房同座次） → NmsRematchVO */
export const rematchNms = (roomId) => authApi.post(`/api/game/nms/rooms/${roomId}/rematch`)

/** 房间聊天分页（旧→新） */
export const fetchNmsRoomMessages = (roomId, params) =>
  authApi.get(`/api/game/nms/rooms/${roomId}/messages`, { params })

/** 房间聊天发送（REST 通道） */
export const sendNmsRoomMessage = (roomId, content) =>
  authApi.post(`/api/game/nms/rooms/${roomId}/messages`, { content })

/** 我的牛马杀历史（已结算，分页） → GamePageResult<NmsRoomItemVO> */
export const fetchNmsHistory = (params) => authApi.get('/api/game/nms/history', { params })

/** 我的战绩 → NmsMyStatVO */
export const fetchNmsMyStats = () => authApi.get('/api/game/nms/stats/me')

/** 战绩排行榜 → [NmsLeaderboardItemVO] */
export const fetchNmsLeaderboard = (params) => authApi.get('/api/game/nms/stats/leaderboard', { params })

/** 卡牌图鉴（108 张注册表） */
export const fetchNmsCards = () => authApi.get('/api/game/nms/cards')

/** 常驻技能图鉴（16 个） */
export const fetchNmsSkills = () => authApi.get('/api/game/nms/skills')
