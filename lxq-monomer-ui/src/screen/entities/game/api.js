import { authApi } from '@/screen/shared/api/request'

// ========== 游戏中心（后端 lxq-modules-game，无 URL 前缀，/api/game/**） ==========

/** 已开放的游戏类型列表 → [{ typeCode, name, description }] */
export const fetchGameTypes = () => authApi.get('/api/game/types')

/** 创建房间（如 gomoku；房主后续执黑先行） → GameRoomVO（含 roomNo/status） */
export const createGameRoom = (gameType) => authApi.post(`/api/game/${gameType}/rooms`)

/** 邀请对战 { inviteeId } → GameInviteVO */
export const inviteGame = (roomId, inviteeId) =>
  authApi.post(`/api/game/rooms/${roomId}/invite`, { inviteeId })

/** 我收到的待处理邀请 → [GameInviteVO]（含邀请人昵称/头像与房间号） */
export const fetchPendingInvites = () => authApi.get('/api/game/invites/pending')

/** 接受邀请（即自动开局） → GameRoomVO（含 myColor 与当前棋盘） */
export const acceptGameInvite = (inviteId) => authApi.post(`/api/game/invites/${inviteId}/accept`)

/** 拒绝邀请（房间回到待邀请） */
export const rejectGameInvite = (inviteId) => authApi.post(`/api/game/invites/${inviteId}/reject`)

/** 我参与的未结束房间（大厅"进行中"卡片） → [GameRoomVO] */
export const fetchActiveGameRooms = () => authApi.get('/api/game/rooms/active')

/** 房间详情（断线重连恢复入口；含当前棋盘/双方玩家/myColor） → GameRoomVO */
export const fetchGameRoom = (roomId) => authApi.get(`/api/game/rooms/${roomId}`)

/** 加入机器人发布的开放五子棋房间 */
export const joinGameRoom = (roomId) => authApi.post(`/api/game/rooms/${roomId}/join`)

/** 房间落子记录（按步数升序，回放用） → [GameMoveVO] */
export const fetchGameMoves = (roomId) => authApi.get(`/api/game/rooms/${roomId}/moves`)

/** 落子（REST 备用通道；主通道为 game WS game_move 帧） → { made, over? } */
export const placeGameMove = (roomId, x, y) => authApi.post(`/api/game/rooms/${roomId}/move`, { x, y })

/** 认输（对方胜） → GameOverVO */
export const resignGame = (roomId) => authApi.post(`/api/game/rooms/${roomId}/resign`)

/** 房主取消未开局的房间 */
export const cancelGameRoom = (roomId) => authApi.post(`/api/game/rooms/${roomId}/cancel`)

/** 断线判胜申请（对方 game WS 全端断开超阈值方可判胜，服务端权威校验） → GameOverVO */
export const claimGameTimeout = (roomId) => authApi.post(`/api/game/rooms/${roomId}/timeout-claim`)

/** 再来一局（双方确认后自动建新房黑白互换） → GameRematchVO（newRoomId 非空即已开局） */
export const rematchGame = (roomId) => authApi.post(`/api/game/rooms/${roomId}/rematch`)

/** 我的对局历史（已终局，分页） → GamePageResult<GameRoomVO> */
export const fetchGameHistory = (params) => authApi.get('/api/game/history', { params })

/** 观战大厅：全部进行中对局（含实时观战人数） → GamePageResult<GameRoomVO> */
export const fetchLiveGameRooms = (params) => authApi.get('/api/game/rooms/live', { params })

/** 我的五子棋战绩（场次/胜场/胜率/胜率名次） → DdzMyStatVO */
export const fetchGomokuMyStats = () => authApi.get('/api/game/gomoku/stats/me')

/** 五子棋排行榜（sortBy：winRate/winGames/totalGames） → [DdzLeaderboardItemVO] */
export const fetchGomokuLeaderboard = (params) =>
  authApi.get('/api/game/gomoku/stats/leaderboard', { params })

/** 对局内聊天消息分页（旧→新；对局方与观战者可见） → GamePageResult<GameRoomMessageVO> */
export const fetchGameRoomMessages = (roomId, params) =>
  authApi.get(`/api/game/rooms/${roomId}/messages`, { params })

/** 对局内发送消息（REST 通道；主通道为 WS room_message 帧） → GameRoomMessageVO */
export const sendGameRoomMessage = (roomId, content) =>
  authApi.post(`/api/game/rooms/${roomId}/messages`, { content })

/** 观战者名单（实时订阅中的用户，watch.ack 帧驱动刷新） → [GameWatcherVO] */
export const fetchGameRoomWatchers = (roomId) => authApi.get(`/api/game/rooms/${roomId}/watchers`)
