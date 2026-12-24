import { anonApi, authApi } from '@/screen/shared/api/request'

// ========== 云音乐（后端 lxq-modules-music，无 URL 前缀，/api/music/**；自研对接各音乐平台） ==========
// provider 为平台编码（netease / qq / kugou …），不传即默认平台；带 ID 的接口按 ID 前缀自动路由，前端原样透传 ID。

const withProvider = (provider, params = {}) => (provider ? { ...params, provider } : params)

/** 组出对外 ID：网易云保持裸 ID（兼容旧链接），其余平台带前缀，与后端 MusicId 规则一致 */
export const formatMusicId = (provider, rawId) => (!provider || provider === 'netease' ? rawId : `${provider}:${rawId}`)

/** 播放器启动配置（匿名）→ { enabled, playlists: [id], quality } */
export const fetchMusicConfig = () => anonApi.get('/api/music/public/config')
/** 已开启平台 → [{ code, name, defaultProvider, capabilities: ['SEARCH', ...] }] */
export const fetchMusicProviders = () => anonApi.get('/api/music/public/providers')

// ---- 账号绑定 ----
/** 绑定状态 → { serviceEnabled, bindable, provider, providerName, bound, status('0'正常/'2'失效), nickname, avatarUrl, ... } */
export const fetchMusicAccount = (provider) => authApi.get('/api/music/account', { params: withProvider(provider) })
export const fetchMusicMembership = (provider, signal) =>
  authApi.get('/api/music/account/membership', { params: withProvider(provider), signal })
/** 获取扫码二维码 → { key, qrImage, url, expireSeconds } */
export const createMusicQrcode = (provider) => authApi.post('/api/music/account/qrcode', null, { params: withProvider(provider) })
/** 轮询扫码 → { status: WAITING|SCANNED|CONFIRMED|EXPIRED, message, account? } */
export const checkMusicQrcode = (key, provider) =>
  authApi.get('/api/music/account/qrcode/check', { params: withProvider(provider, { key }) })
export const refreshMusicAccount = (provider) => authApi.post('/api/music/account/refresh', null, { params: withProvider(provider) })
export const unbindMusicAccount = (provider) => authApi.delete('/api/music/account', { params: withProvider(provider) })

// ---- 浏览 ----
/** 搜索 type=song|playlist → { type, total, songs, playlists } */
export const searchMusic = (params, signal) => authApi.get('/api/music/search', { params, signal })
export const fetchSuggest = (keyword, provider) => authApi.get('/api/music/suggest', { params: withProvider(provider, { keyword }) })
export const fetchHotKeywords = (provider) => authApi.get('/api/music/hot', { params: withProvider(provider) })
export const fetchRecommendPlaylists = (limit = 12, provider) =>
  authApi.get('/api/music/recommend/playlists', { params: withProvider(provider, { limit }) })
export const fetchNewSongs = (limit = 10, provider) =>
  authApi.get('/api/music/recommend/new-songs', { params: withProvider(provider, { limit }) })
export const fetchToplists = (provider) => authApi.get('/api/music/toplists', { params: withProvider(provider) })
export const fetchAlbum = (albumId) => authApi.get(`/api/music/albums/${encodeURIComponent(albumId)}`)
export const fetchArtistTop = (artistId) => authApi.get(`/api/music/artists/${encodeURIComponent(artistId)}/top`)
export const fetchDailySongs = (provider) => authApi.get('/api/music/recommend/daily', { params: withProvider(provider) })
export const fetchDailyPlaylists = (provider) => authApi.get('/api/music/recommend/daily-playlists', { params: withProvider(provider) })
export const fetchPersonalFm = (provider) => authApi.get('/api/music/fm', { params: withProvider(provider) })
/** 我的歌单 filter=all|created|subscribed → { total, records } */
export const fetchMyPlaylists = (params) => authApi.get('/api/music/me/playlists', { params })
export const fetchLikedIds = (provider) => authApi.get('/api/music/me/liked', { params: withProvider(provider) })
export const likeSong = (songId, like) => authApi.post(`/api/music/songs/${encodeURIComponent(songId)}/like`, { like })

// ---- 播放器数据源（登录态 / 匿名两套） ----
const enc = encodeURIComponent
export const fetchPlayerPlaylist = (id) => authApi.get(`/api/music/player/playlists/${enc(id)}`)
export const fetchPlayerTrack = (id, params) => authApi.get(`/api/music/player/tracks/${enc(id)}`, { params })
export const fetchPlayerLyrics = (id) => authApi.get(`/api/music/player/tracks/${enc(id)}/lyrics`)
export const fetchPublicPlaylist = (id) => anonApi.get(`/api/music/public/playlists/${enc(id)}`)
export const fetchPublicTrack = (id) => anonApi.get(`/api/music/public/tracks/${enc(id)}`)
export const fetchPublicLyrics = (id) => anonApi.get(`/api/music/public/tracks/${enc(id)}/lyrics`)
