// veqnix APP 统一业务接口补充封装（覆盖合入的 13 个特性分支接口，不改动 PC 原有 entity 导出签名）
import { anonApi, authApi } from '@/screen/shared/api/request'

// ---- 论坛点赞（feat/forum-post-likes） ----
export const likeForumPost = (postId) => authApi.put(`/forum/posts/${postId}/like`)
export const unlikeForumPost = (postId) => authApi.delete(`/forum/posts/${postId}/like`)
export const fetchLikedForumPostIds = (ids) => {
  if (!ids?.length) return Promise.resolve([])
  return authApi.get('/forum/posts/likes', { params: { ids: ids.slice(0, 100).join(',') } })
}

// ---- IM 全局搜索 / 最近分享歌（feat/im-global-search, feat/im-recent-music） ----
export const searchGlobalImMessages = (keyword, { before, pageSize = 20 } = {}) =>
  authApi.get('/api/im/messages/search/global', { params: { keyword, before, pageSize } })

export const fetchRecentImMusicShares = (limit = 20) =>
  authApi.get('/api/im/music/shares', { params: { limit } })

// ---- IM 语音转文字 ----
export const transcribeImVoice = (messageId) =>
  authApi.post(`/api/im/messages/${messageId}/transcription`)

// ---- 订阅城市明早天气（feat/email-weather-tomorrow） ----
export const fetchTomorrowWeather = (recipientId) =>
  authApi.get('/email/api/weather/tomorrow', { params: { id: recipientId } })

// ---- 求职：我的投递、笔试草稿、职位收藏（feat/resume-my-applications, feat/job-details-favorites） ----
export const fetchMyApplicationFlows = () =>
  authApi.get('/resume/api/candidates/mine/flows')

export const saveExamDraft = (flowId, answers) =>
  anonApi.put(`/resume/api/flow/${encodeURIComponent(flowId)}/exam/draft`, { answers })

export const fetchFavoritePositions = () =>
  authApi.get('/resume/api/positions/favorites')

export const addFavoritePosition = (id) =>
  authApi.put(`/resume/api/positions/${encodeURIComponent(id)}/favorite`)

export const removeFavoritePosition = (id) =>
  authApi.delete(`/resume/api/positions/${encodeURIComponent(id)}/favorite`)

// ---- 游戏：带 accessMode / rounds 开房 & 本周榜（feat/game-match-rounds, feat/game-room-access, feat/game-weekly-board） ----
export const createDdzRoomExt = (payload) => authApi.post('/api/game/ddz/rooms', payload)
export const joinDdzByNo = (roomNo) => authApi.post('/api/game/ddz/rooms/join-by-no', { roomNo })
export const joinNmsByNo = (roomNo) => authApi.post('/api/game/nms/rooms/join-by-no', { roomNo })

export const fetchGameLeaderboardPeriod = (game, { sortBy = 'winRate', limit = 10, period = 'week' } = {}) => {
  const path = game === 'gomoku' ? '/api/game/gomoku/stats/leaderboard' : `/api/game/${game}/stats/leaderboard`
  return authApi.get(path, { params: { sortBy, limit, period } })
}

// ---- 公开政策正文（隐私政策 / 用户服务协议） ----
export async function fetchPolicyHtml(path) {
  const res = await fetch(path, { credentials: 'same-origin' })
  if (!res.ok) throw new Error('加载失败')
  return res.text()
}
