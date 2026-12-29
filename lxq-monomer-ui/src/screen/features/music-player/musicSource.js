import { canPlay, getPlayer } from '@violetjs/kite-player'
import { imageVariant } from '@/utils/imageVariant'
import { readonly, ref } from 'vue'
import { getToken } from '@/screen/shared/api/token'
import {
  fetchPlayerLyrics,
  fetchPlayerPlaylist,
  fetchPlayerTrack,
  fetchPublicLyrics,
  fetchPublicPlaylist,
  fetchPublicTrack
} from '@/screen/entities/music/api'

// kite-player 自定义数据源：对接本站 music 模块（后端自研对接各平台，平台凭据与令牌不出后端）。
// 每次调用按当下登录态选通道——登录走 /api/music/player（任意内容，有绑定按账号权益），
// 匿名走 /api/music/public（仅站点歌单）。stream 是后端签名的相对路径，这里补成绝对地址给 <audio>。

const BASE = import.meta.env.VITE_SCREEN_BASE_API || ''

// kite-player 把整个队列（含服务端签发的带用户 ID 播放链接）存入 localStorage，7 天内启动自动恢复。
// 同一台电脑换人登录/退出时，不清空队列会导致新身份看到并能播放上一个人的私有歌单与会员曲目。
// 身份记录必须与队列快照同寿命（localStorage）：放 sessionStorage 时关浏览器即丢，下一个人打开浏览器
// 首次调用读到 null 只记录不清，会原样看到上一个人恢复出来的队列。
export const MUSIC_IDENTITY_KEY = 'lxq:music-player-identity'
let memoryIdentity = null
let audio
let musicPlayer
let needsNewStream = false
const DIRECT_AUDIO_PREFIX = 'shared-audio:'
const sharedPlaybackListeners = new Set()
const sharedPlayerRequested = ref(false)
let sharedRequest = null

export const sharedPlaybackRequested = readonly(sharedPlayerRequested)

export function getLxqMusicPlayer() {
  if (musicPlayer) return musicPlayer
  if (typeof Audio === 'undefined') return getPlayer()
  audio = new Audio()
  musicPlayer = getPlayer({ audio })
  musicPlayer.subscribe((state) => {
    const { current, highQuality } = state
    if (needsNewStream && canPlay(current) && current.stream) {
      needsNewStream = false
      audio.src = trackStream(current, highQuality ? null : 'standard')
    }
    notifySharedPlayback(state)
  })
  notifySharedPlayback(musicPlayer.state)
  return musicPlayer
}

/** 当前身份：JWT 载荷的 user_id（同一用户重新登录不算换人），解析不了时退化为令牌尾部，未登录为 anon */
function currentIdentity() {
  const token = getToken()
  if (!token) return 'anon'
  try {
    const payload = JSON.parse(atob(token.split('.')[1].replace(/-/g, '+').replace(/_/g, '/')))
    if (payload.user_id != null) return `u:${payload.user_id}`
  } catch {
    /* 非 JWT 格式按令牌区分 */
  }
  return `t:${token.slice(-16)}`
}

function swapIdentity(identity) {
  let last = memoryIdentity
  try {
    last ??= localStorage.getItem(MUSIC_IDENTITY_KEY)
    localStorage.setItem(MUSIC_IDENTITY_KEY, identity)
  } catch {
    /* 隐私模式写不进：退化为本页内存记录 */
  }
  memoryIdentity = identity
  return last
}

/**
 * 登录身份变化时清队列重来。无身份记录（首次启用本逻辑、存储被清）却已从本地恢复出队列时来源不明，
 * 同样按换人处理——宁可清掉一次，也不把别人的私有歌单/会员签名链接留给当前访客。
 */
export function guardIdentity() {
  const identity = currentIdentity()
  const last = swapIdentity(identity)
  const player = getLxqMusicPlayer()
  const unknownQueue = last === null && player.state?.queue?.length > 0
  if ((last !== null && last !== identity) || unknownQueue) {
    clearSharedRequest(player)
    player.pause()
    player.setQueue([], -1, null, false)
    if (audio) {
      // 播放器按曲目 ID 和音质缓存音源。同一首歌换账号时也要换用新身份的签名。
      needsNewStream ||= Boolean(audio.getAttribute('src'))
      audio.removeAttribute('src')
      audio.load()
      // 换源时 load() 可能取消待派发的 pause 事件。
      player.store.set({ playing: false, loading: false })
    }
    return true
  }
  return false
}

export function absoluteUrl(path) {
  if (!path || /^https?:\/\//i.test(path)) return path
  return new URL(BASE + path, window.location.origin).href
}

export function toPlayerTrack(track) {
  const absoluteTrack = { ...track, stream: absoluteUrl(track.stream), lyrics: absoluteUrl(track.lyrics) }
  if (track.album?.cover) absoluteTrack.album = { ...track.album, cover: imageVariant(track.album.cover) }
  return { ...absoluteTrack, stream: trackStream(absoluteTrack, effectiveQuality()) }
}

export function isDirectAudioTrack(track) {
  return typeof track?.id === 'string' && track.id.startsWith(DIRECT_AUDIO_PREFIX)
}

function trackStream(track, quality) {
  return quality && !isDirectAudioTrack(track) ? withQuality(track.stream, quality) : track.stream
}

// ============ 音质偏好（standard / exhigh / lossless / hires，服务端上限封顶） ============
// kite-player 只有"高/标"两档布尔：高音质直接用 track.stream（签发时即带偏好档位），
// 低音质经 streamUrl(track, 'standard') 换低档。偏好档存 localStorage，换档后对在播队列
// 原地重签并从当前位置续播。

export const QUALITY_LEVELS = ['standard', 'exhigh', 'lossless', 'hires']
export const QUALITY_LABELS = { standard: '标准', exhigh: '极高', lossless: '无损', hires: 'Hi-Res' }
const QUALITY_KEY = 'lxq:music-quality'

let qualityCap = 'exhigh'
let preferredQuality = null
try {
  const saved = localStorage.getItem(QUALITY_KEY)
  if (QUALITY_LEVELS.indexOf(saved) >= 0) preferredQuality = saved
} catch {
  /* 坏数据按未设置处理 */
}

export function setQualityCap(cap) {
  if (QUALITY_LEVELS.indexOf(cap) >= 0) qualityCap = cap
}

export function getQualityCap() {
  return qualityCap
}

export function getPreferredQuality() {
  return preferredQuality
}

export function effectiveQuality() {
  const capIndex = QUALITY_LEVELS.indexOf(qualityCap)
  const prefIndex = QUALITY_LEVELS.indexOf(preferredQuality)
  if (prefIndex < 0 || prefIndex > capIndex) return qualityCap
  return preferredQuality
}

/** URL 上的 quality 参数替换为指定档位（去除旧参数再追加；quality 不参与签名） */
function withQuality(url, quality) {
  if (!url) return url
  // 去掉旧 quality：在首位时保留 '?' 给后续参数，否则连同前导 '&' 一起去掉
  const base = url.replace(/([?&])quality=[^&]*(&?)/g, (m, lead, tail) => (tail ? lead : '')).replace(/[?&]$/, '')
  return base + (base.includes('?') ? '&' : '?') + 'quality=' + quality
}

/** 换档：重签在播队列全部 stream，并从当前位置按新档续播（暂停中则只记住，下次播放生效） */
export function setPreferredQuality(level) {
  preferredQuality = QUALITY_LEVELS.indexOf(level) >= 0 ? level : null
  try {
    if (preferredQuality) localStorage.setItem(QUALITY_KEY, preferredQuality)
    else localStorage.removeItem(QUALITY_KEY)
  } catch {
    /* 隐私模式写不进就仅本次会话生效 */
  }
  const player = getLxqMusicPlayer()
  const state = player.state
  if (!state.current || !state.queue.length) return effectiveQuality()
  const position = player.currentTime()
  const wasPlaying = state.playing
  const effective = effectiveQuality()
  const resigned = state.queue.map((t) => isDirectAudioTrack(t) ? t : { ...t, stream: trackStream(t, effective) })
  if (isDirectAudioTrack(state.current)) {
    player.store.set({ queue: resigned })
    return effective
  }
  player.setQueue(resigned, state.index, state.playlist, false)
  player.seek(position)
  if (wasPlaying) player.play()
  return effective
}

export function createLxqMusicSource() {
  return {
    async playlist(id) {
      const identity = currentIdentity()
      const playlist = await (getToken() ? fetchPlayerPlaylist(id) : fetchPublicPlaylist(id))
      assertMusicIdentity(identity)
      return { ...playlist, tracks: (playlist.tracks || []).map(toPlayerTrack) }
    },
    async track(id) {
      if (isDirectAudioTrack({ id })) {
        const track = getLxqMusicPlayer().state.queue.find((item) => item.id === id)
        if (!track) throw new Error('音频已移出播放队列')
        return track
      }
      const identity = currentIdentity()
      const quality = musicPlayer?.state.highQuality === false ? 'standard' : effectiveQuality()
      const track = await (getToken() ? fetchPlayerTrack(id, { checkPlayback: true, quality }) : fetchPublicTrack(id))
      assertMusicIdentity(identity)
      return toPlayerTrack(track)
    },
    async lyrics(track) {
      if (isDirectAudioTrack(track)) return { lines: [], chorus: [], instrumental: false }
      const identity = currentIdentity()
      const lyrics = await (getToken() ? fetchPlayerLyrics(track.id) : fetchPublicLyrics(track.id))
      assertMusicIdentity(identity)
      return lyrics
    },
    // 只能向下选音质（省流量），上限由服务端封顶；quality 不参与签名
    streamUrl(track, quality) {
      return trackStream(track, quality || 'standard')
    }
  }
}

function assertMusicIdentity(identity) {
  if (identity !== currentIdentity()) throw new DOMException('音乐账号已切换', 'AbortError')
}

/**
 * 登录/退出/换号/绑定平台账号后重置数据源：setSource 会清空播放核心的歌单缓存，
 * 下次取歌单时按新身份签发播放地址（VIP 曲目的可播状态随之刷新）。
 * 登录身份（含登录态有无）实际发生变化时（而非仅是绑定/解绑动作）先清空当前播放队列，
 * 避免同一台电脑换人登录后继续播放上一个人的私有歌单与会员曲目。
 */
export function resetMusicSource() {
  const changed = guardIdentity()
  getLxqMusicPlayer().setSource(createLxqMusicSource())
  return changed
}

/**
 * 播放一首歌（音乐页/搜索结果）：已在队列则跳过去，否则插到当前歌后面。
 * 部分平台（如网易云）的搜索结果不带专辑封面，缺封面时先补取一次单曲详情，播放器面板才有封面与正确音质标签。
 */
export async function playTrack(track) {
  const player = getLxqMusicPlayer()
  clearSharedRequest(player)
  const identity = currentIdentity()
  if (!player.hasSource()) player.setSource(createLxqMusicSource())
  let full = track
  if (!track.album?.cover && getToken()) {
    try {
      full = await fetchPlayerTrack(track.id)
    } catch {
      /* 详情取不到就用原数据照常播放 */
    }
  }
  if (identity !== currentIdentity()) return
  return player.playTrack(toPlayerTrack(full))
}

/** 用一组歌替换队列并从第一首能播的开始（每日推荐等没有歌单 ID 的列表） */
export function playQueue(tracks, name) {
  const player = getLxqMusicPlayer()
  clearSharedRequest(player)
  if (!player.hasSource()) player.setSource(createLxqMusicSource())
  const queue = tracks.map(toPlayerTrack)
  const start = Math.max(queue.findIndex((track) => track.playable), 0)
  player.setQueue(queue, start, name ? { id: `lxq-${name}`, name } : null, true)
}

/** 把整张歌单设为队列并播放 */
export function playPlaylist(id, start) {
  const player = getLxqMusicPlayer()
  clearSharedRequest(player)
  if (!player.hasSource()) player.setSource(createLxqMusicSource())
  return player.playPlaylist(String(id), start)
}

function httpUrl(value) {
  try {
    const url = new URL(value)
    return ['http:', 'https:'].includes(url.protocol) && !url.username && !url.password ? url.href : ''
  } catch {
    return ''
  }
}

export function sharedTrackKey({ trackId, audioUrl }) {
  if (trackId != null) {
    const id = String(trackId).trim()
    return /^(?:[a-z][a-z0-9]{1,15}:)?[A-Za-z0-9_-]{1,64}$/.test(id) ? id : null
  }
  const url = httpUrl(audioUrl)
  return url ? DIRECT_AUDIO_PREFIX + url : null
}

function sharedPlaybackSnapshot(state = {}) {
  const issue = state.error && state.current?.playbackIssue
  return {
    key: state.current ? String(state.current.id) : null,
    cover: state.current?.album?.cover || '',
    pendingKey: sharedRequest?.fetching ? sharedRequest.key : null,
    playing: Boolean(state.playing) && audio?.paused !== true,
    loading: Boolean(state.loading),
    currentTime: state.time ?? 0,
    duration: state.duration ?? 0,
    trackDuration: Number(state.current?.durationMs || 0) / 1000,
    trial: state.current?.trial === true,
    error: issue?.message || (state.error?.reason === 'PLAYBACK_FAILED' ? '音频地址未能加载，请重试' : state.error?.message ?? ''),
    errorCode: issue?.code || state.error?.reason || ''
  }
}

function notifySharedPlayback(state) {
  if (!sharedPlaybackListeners.size) return
  const snapshot = sharedPlaybackSnapshot(state)
  for (const listener of sharedPlaybackListeners) listener(snapshot)
}

export function subscribeSharedPlayback(listener) {
  sharedPlaybackListeners.add(listener)
  listener(sharedPlaybackSnapshot(musicPlayer?.state))
  return () => sharedPlaybackListeners.delete(listener)
}

function blockedTrackError(track) {
  const issue = track.playbackIssue
  const fallback = track.access === 'vip' ? '这首歌需要网易云音乐 VIP 播放权限'
    : track.access === 'paid' ? '这首歌需要在网易云音乐单独购买' : '音乐平台未提供可播放的音源'
  return Object.assign(new Error(issue?.message || fallback), { code: issue?.code })
}

function clearSharedRequest(player) {
  if (!sharedRequest) return
  sharedRequest = null
  notifySharedPlayback(player.state)
}

export function pauseSharedPlayback() {
  if (!musicPlayer) return
  musicPlayer.pause()
  // 音频元素先改变 paused，后发 timeupdate 和 pause。界面立即同步，避免刚打开的嵌入播放器被旧状态收起。
  musicPlayer.store.set({ playing: false, loading: false })
  clearSharedRequest(musicPlayer)
}

// 试听使用独立的单曲队列。只有仍持有该队列时才恢复，避免覆盖用户主动切换的音乐。
export function createSharePreview() {
  let previous
  let pending = 0
  let preview
  const identity = currentIdentity()
  function close() {
    pending++
    if (!previous || identity !== currentIdentity()) return
    const player = getLxqMusicPlayer()
    if (player.state.current === preview) {
      pauseSharedPlayback()
      player.setQueue(previous.queue, previous.index, previous.playlist, false)
      if (previous.current) player.seek(previous.time || 0)
      if (previous.playing) player.play().catch(() => {})
    }
    previous = preview = null
  }
  async function toggle(id) {
    guardIdentity()
    const player = getLxqMusicPlayer()
    if (!player.hasSource()) player.setSource(createLxqMusicSource())
    const version = ++pending
    if (preview && preview === player.state.current && String(preview.id) === id && player.state.playing) {
      pauseSharedPlayback()
      return
    }
    const track = await player.loadTrack(id)
    if (version !== pending || identity !== currentIdentity()) return
    if (!track || String(track.id) !== id) throw new Error('无法获取试听信息')
    if (!canPlay(track) || !track.stream) throw blockedTrackError(track)
    if (!previous || player.state.current !== preview) previous = { ...player.state }
    pauseSharedPlayback()
    player.setQueue([track], 0, null, false)
    preview = player.state.current
    await player.play()
    return track
  }
  return { toggle, close }
}

/** 在现有队列选中分享歌曲，直链沿用原地址和同一个音频元素。 */
export async function toggleSharedTrack(share) {
  const key = sharedTrackKey(share)
  if (!key) throw new Error('音乐链接无效')
  guardIdentity()
  const player = getLxqMusicPlayer()
  if (!player.hasSource()) player.setSource(createLxqMusicSource())

  const { current, playing, error } = player.state
  const sameTrack = String(current?.id) === key
  if (sharedRequest?.key === key && sharedRequest.fetching) {
    clearSharedRequest(player)
    return
  }
  if (sharedRequest?.key === key || (sameTrack && playing)) {
    pauseSharedPlayback()
    return
  }

  sharedPlayerRequested.value = true
  const request = { key, fetching: false }
  const identity = currentIdentity()
  sharedRequest = request
  try {
    const direct = isDirectAudioTrack({ id: key })
    // 同一首歌暂停期间也可能换绑、续期或从试听获得完整播放权限。
    if (!sameTrack || error || (!direct && getToken())) {
      request.fetching = !direct
      notifySharedPlayback(player.state)
      const resolved = direct ? {
        id: key,
        title: share.title || '共享音频',
        artists: share.artist ? [{ id: '', name: share.artist }] : [],
        album: { id: '', name: '', cover: imageVariant(httpUrl(share.imageUrl)) },
        access: 'free',
        durationMs: 0,
        playable: true,
        stream: key.slice(DIRECT_AUDIO_PREFIX.length),
        lyrics: ''
      } : await player.loadTrack(key)
      if (sharedRequest !== request || identity !== currentIdentity()) return
      if (String(resolved?.id) !== key) throw new Error('无法获取这首歌的播放信息，请重试')
      request.fetching = false
      const track = { ...resolved, id: key }
      const { queue, index, playlist, highQuality, current: active, error: activeError } = player.state
      const next = queue.slice()
      const existing = next.findIndex((item) => String(item.id) === key)
      const target = existing >= 0 ? existing : index + 1
      next.splice(target, existing >= 0 ? 1 : 0, track)
      const resume = String(active?.id) === key
      if (!canPlay(track) || !track.stream) {
        if (resume) {
          next[target] = { ...track, playable: false, trial: false }
          player.setQueue(next, target, playlist, false)
        }
        throw blockedTrackError(track)
      }
      if (resume && !activeError && Boolean(active.trial) === Boolean(track.trial)) {
        player.store.set({ queue: next, current: track })
      } else {
        player.setQueue(next, target, playlist, false)
        // 同曲重试或试听权限变化时，播放核心可能复用旧音源。
        if (resume && audio) audio.src = trackStream(track, highQuality ? null : 'standard')
      }
    }
    await player.play()
    if (sharedRequest === request && String(player.state.current?.id) === key && audio?.paused && !audio.error && !player.state.error) {
      throw new Error('浏览器暂停了播放，请再点一次播放')
    }
  } catch (failure) {
    if (sharedRequest === request && identity === currentIdentity()) throw failure
  } finally {
    if (sharedRequest === request) clearSharedRequest(player)
  }
}
