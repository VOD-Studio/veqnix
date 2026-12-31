import { useCollection } from '../composables/useCollection'
import { computed, ref, watch } from 'vue'
import { defineStore } from 'pinia'
import {
  fetchLikedIds,
  fetchMusicConfig,
  fetchPlayerLyrics,
  fetchPlayerPlaylist,
  fetchPlayerTrack,
  fetchPublicLyrics,
  fetchPublicTrack,
  likeSong
} from '@/screen/entities/music/api'
import {
  QUALITY_LABELS,
  QUALITY_LEVELS,
  absoluteUrl,
  createLxqMusicSource,
  effectiveQuality,
  getLxqMusicPlayer,
  getQualityCap,
  guardIdentity,
  resetMusicSource,
  setPreferredQuality,
  setQualityCap,
  toPlayerTrack
} from '@/screen/features/music-player/musicSource'
import { useAuthStore } from '@/screen/app/store/auth'

export { QUALITY_LABELS, QUALITY_LEVELS }

function parseLrcText(raw) {
  if (!raw) return []
  const lines = []
  const regex = /\[(\d{1,2}):(\d{2})(?:\.(\d{1,3}))?\]/g
  for (const row of String(raw).split(/\r?\n/)) {
    const matches = [...row.matchAll(regex)]
    if (!matches.length) continue
    const text = row.replace(regex, '').trim()
    if (!text) continue
    for (const m of matches) {
      const min = Number(m[1])
      const sec = Number(m[2])
      const ms = m[3] ? Number(m[3].padEnd(3, '0')) : 0
      lines.push({ time: min * 60 + sec + ms / 1000, text, translation: '' })
    }
  }
  return lines.sort((a, b) => a.time - b.time)
}

/** 将后端 MusicLyricsVO（{ lines: [{ time(ms), text, translation }], chorus, instrumental }）或 LRC 文本统一为秒级数组 */
export function normalizeLyrics(lrcRes) {
  if (!lrcRes) return { lines: [], instrumental: false }
  if (typeof lrcRes === 'string') return { lines: parseLrcText(lrcRes), instrumental: false }
  if (Array.isArray(lrcRes.lines)) {
    const lines = lrcRes.lines
      .filter((item) => item && (item.text != null || item.translation != null))
      .map((item) => ({
        time: Number(item.time || 0) / 1000,
        text: String(item.text || ''),
        translation: String(item.translation || '')
      }))
      .sort((a, b) => a.time - b.time)
    return { lines, instrumental: Boolean(lrcRes.instrumental) }
  }
  const raw = lrcRes.lyric || lrcRes.lrc || ''
  return { lines: parseLrcText(raw), instrumental: Boolean(lrcRes.instrumental) }
}

/** 将后端 MusicTrackVO / 搜索项 / 分享项统一规范为展示与播放字段 */
export function normalizeTrack(song) {
  if (!song) return null
  const artistsList = Array.isArray(song.artists)
    ? song.artists.map((a) => (typeof a === 'string' ? { id: '', name: a } : a)).filter((a) => a?.name)
    : []
  const artistText = artistsList.map((a) => a.name).join(' / ') || song.artist || song.singer || ''
  const albumObj = song.album && typeof song.album === 'object'
    ? song.album
    : { id: '', name: typeof song.album === 'string' ? song.album : (song.albumName || ''), cover: song.cover || song.coverUrl || song.picUrl || '' }
  const cover = albumObj.cover || song.cover || song.coverUrl || song.picUrl || ''
  const title = song.title || song.name || '未知歌曲'
  return {
    ...song,
    id: String(song.id),
    title,
    name: title,
    artists: artistsList.length ? artistsList : (artistText ? [{ id: '', name: artistText }] : []),
    artist: artistText,
    album: { id: albumObj.id || '', name: albumObj.name || '', cover },
    albumName: albumObj.name || '',
    cover,
    durationMs: Number(song.durationMs || song.duration || 0),
    playable: song.playable !== false,
    access: song.access || 'free',
    stream: song.stream || ''
  }
}

export const useVeqnixPlayerStore = defineStore('veqnix-player', () => {
  const auth = useAuthStore()
  const queue = ref([])
  const currentIndex = ref(-1)
  const currentTrack = ref(null)
  const playing = ref(false)
  const recent = useCollection('recentTracks')
  watch(() => playing.value && currentTrack.value?.id, id => {
    if (!id || String(recent.items.value[0]?.id) === String(id)) return
    const { title, artist, artists, durationMs } = currentTrack.value
    recent.add({ id, title, artist, durationMs, artists: artists?.map(({ id, name }) => ({ id, name })) })
  })
  const loading = ref(false)
  const currentTime = ref(0)
  const duration = ref(0)
  const repeatMode = ref('list') // list | single | shuffle
  const lyrics = ref([])
  const instrumental = ref(false)
  const likedSet = ref(new Set())
  const error = ref('')
  // 获取播放地址失败时，底层队列仍可能停留在上一首。
  const failedRequest = ref(null)
  const failedTrack = computed(() => failedRequest.value?.song || (error.value && !playing.value && !loading.value ? currentTrack.value : null))
  function retryPlayback(direction = 0) {
    const request = failedRequest.value
    if (!request) return direction ? (direction > 0 ? next() : prev()) : playTrack(currentTrack.value, queue.value)
    const { song, list } = request
    const index = list.findIndex(item => String(item.id) === String(song.id))
    const target = direction && list.length ? list[(index + direction + list.length) % list.length] : song
    return playTrack(target, list)
  }
  const volume = ref(1)
  const quality = ref(effectiveQuality())
  const qualityCap = ref(getQualityCap())
  const publicEnabled = ref(false)
  const publicConfigLoaded = ref(false)
  const userActivated = ref(false)

  let subscribed = false
  let reqSeq = 0
  let lyricsTrackId = ''
  let publicPlaylistIds = []

  function syncFromKite(state) {
    if (!state) return
    const nextQueue = Array.isArray(state.queue) ? state.queue.map(normalizeTrack).filter(Boolean) : []
    queue.value = nextQueue
    currentIndex.value = typeof state.index === 'number' ? state.index : -1
    currentTrack.value = state.current ? normalizeTrack(state.current) : null
    playing.value = Boolean(state.playing)
    if (playing.value) {
      userActivated.value = true
      failedRequest.value = null
      if (!state.error) error.value = ''
    }
    loading.value = Boolean(state.loading)
    currentTime.value = Number(state.time || 0)
    const dur = Number(state.duration || 0) || (Number(state.current?.durationMs || 0) / 1000)
    duration.value = Number.isFinite(dur) ? dur : 0
    if (typeof state.volume === 'number' && Number.isFinite(state.volume)) {
      volume.value = state.volume
    }
    if (state.error) {
      error.value = state.current?.playbackIssue?.message || state.error?.message || '这首歌暂时播不了'
    }
    if (currentTrack.value?.id && currentTrack.value.id !== lyricsTrackId && (playing.value || userActivated.value)) {
      fetchLyricsFor(currentTrack.value.id)
    }
    if (!currentTrack.value) {
      lyrics.value = []
      instrumental.value = false
      lyricsTrackId = ''
    }
  }

  function ensurePlayer() {
    const p = getLxqMusicPlayer()
    if (!p.hasSource()) p.setSource(createLxqMusicSource())
    if (!subscribed) {
      subscribed = true
      p.subscribe(syncFromKite)
      syncFromKite(p.state)
    }
    return p
  }

  // 登录态变化时按身份重置队列与音源，退出登录/换号自动停止播放，并重新预载站点歌单封面
  watch(() => auth.sessionIdentity, (next, prev) => {
    if (next === prev) return
    reqSeq++
    ensurePlayer()
    resetMusicSource()
    userActivated.value = false
    likedSet.value = new Set()
    lyrics.value = []
    instrumental.value = false
    lyricsTrackId = ''
    error.value = ''
    failedRequest.value = null
    syncFromKite(getLxqMusicPlayer().state)
    if (publicEnabled.value && publicPlaylistIds.length) {
      preloadFirstPlaylist()
    }
  })

  const activeLyricIndex = computed(() => {
    const t = currentTime.value
    let idx = -1
    for (let i = 0; i < lyrics.value.length; i++) {
      if (lyrics.value[i].time <= t + 0.15) idx = i
      else break
    }
    return idx
  })

  const isCurrentLiked = computed(() => {
    const id = currentTrack.value?.id
    return Boolean(id && likedSet.value.has(String(id)))
  })

  /** 首次进站无曲目时静默预载第一张站点歌单（暂停态），让音乐悬浮头像直接展示真实歌曲封面 */
  async function preloadFirstPlaylist() {
    if (!publicEnabled.value || !publicPlaylistIds.length) return
    const p = ensurePlayer()
    if (p.state?.current || p.state?.queue?.length) return
    const token = auth.token
    try {
      const playlist = await createLxqMusicSource().playlist(String(publicPlaylistIds[0]))
      if (auth.token === token && !p.state?.current && playlist?.tracks?.length) {
        p.setQueue(playlist.tracks, 0, { id: playlist.id, name: playlist.name }, false)
      }
    } catch { /* 预载失败时回退为默认唱片外观，不影响其他页面功能 */ }
  }

  async function initPublicConfig() {
    if (publicConfigLoaded.value) return publicEnabled.value
    try {
      const cfg = await fetchMusicConfig()
      publicEnabled.value = Boolean(cfg?.enabled)
      publicPlaylistIds = Array.isArray(cfg?.playlists) ? cfg.playlists.map(String).filter(Boolean) : []
      if (cfg?.quality) {
        setQualityCap(cfg.quality)
        qualityCap.value = getQualityCap()
        quality.value = effectiveQuality()
      }
      publicConfigLoaded.value = true
      if (publicEnabled.value) {
        ensurePlayer()
        preloadFirstPlaylist()
      }
    } catch {
      publicEnabled.value = false
    }
    return publicEnabled.value
  }

  async function loadLikes() {
    if (!auth.isLoggedIn) {
      likedSet.value = new Set()
      return
    }
    try {
      const ids = await fetchLikedIds()
      if (Array.isArray(ids)) likedSet.value = new Set(ids.map(String))
    } catch { /* optional */ }
  }

  async function fetchLyricsFor(trackId) {
    if (!trackId) return
    lyricsTrackId = String(trackId)
    try {
      const fetchLyricsFn = auth.isLoggedIn ? fetchPlayerLyrics : fetchPublicLyrics
      const lrcRes = await fetchLyricsFn(trackId)
      if (lyricsTrackId !== String(trackId)) return
      const parsed = normalizeLyrics(lrcRes)
      lyrics.value = parsed.lines
      instrumental.value = parsed.instrumental
    } catch {
      if (lyricsTrackId === String(trackId)) {
        lyrics.value = []
        instrumental.value = false
      }
    }
  }

  async function playTrack(rawSong, list = null) {
    const song = normalizeTrack(rawSong)
    if (!song?.id) return
    userActivated.value = true
    guardIdentity()
    const p = ensurePlayer()
    const seq = ++reqSeq

    // J10：切歌前立即暂停旧音频，防止旧歌在新地址就绪前或失败后继续播放
    p.pause()
    failedRequest.value = null
    error.value = ''
    loading.value = true
    lyrics.value = []
    instrumental.value = false
    lyricsTrackId = ''

    const normalizedList = Array.isArray(list) && list.length
      ? list.map(normalizeTrack).filter(Boolean)
      : null

    function fail(message) {
      if (seq !== reqSeq) return
      failedRequest.value = { song, list: normalizedList || queue.value }
      error.value = message
      playing.value = false
    }

    try {
      const q = effectiveQuality()
      const fetchTrackFn = auth.isLoggedIn
        ? (id) => fetchPlayerTrack(id, { checkPlayback: true, quality: q })
        : (id) => fetchPublicTrack(id)
      const fetchLyricsFn = auth.isLoggedIn ? fetchPlayerLyrics : fetchPublicLyrics

      const [detail, lrcRes] = await Promise.all([
        fetchTrackFn(song.id),
        fetchLyricsFn(song.id).catch(() => null)
      ])
      if (seq !== reqSeq) return

      const merged = normalizeTrack({ ...song, ...(detail || {}) })
      if (merged.playable === false && merged.playbackIssue?.message) {
        fail(merged.playbackIssue.message)
        loading.value = false
        return
      }
      if (!merged.stream) {
        fail(merged.playbackIssue?.message || '没有拿到播放地址')
        loading.value = false
        return
      }

      const playerTrack = toPlayerTrack(merged)
      const parsedLrc = normalizeLyrics(lrcRes)
      lyricsTrackId = String(playerTrack.id)
      lyrics.value = parsedLrc.lines
      instrumental.value = parsedLrc.instrumental

      let nextQueue
      let targetIdx
      if (normalizedList) {
        nextQueue = normalizedList.map((item) => (
          String(item.id) === String(playerTrack.id)
            ? playerTrack
            : toPlayerTrack({ ...item, stream: item.stream ? absoluteUrl(item.stream) : '' })
        ))
        targetIdx = nextQueue.findIndex((item) => String(item.id) === String(playerTrack.id))
        if (targetIdx < 0) {
          nextQueue.unshift(playerTrack)
          targetIdx = 0
        }
      } else {
        const curQueue = (p.state.queue || []).slice()
        const existingIdx = curQueue.findIndex((item) => String(item.id) === String(playerTrack.id))
        if (existingIdx >= 0) {
          curQueue[existingIdx] = playerTrack
          nextQueue = curQueue
          targetIdx = existingIdx
        } else {
          curQueue.push(playerTrack)
          nextQueue = curQueue
          targetIdx = curQueue.length - 1
        }
      }

      p.setQueue(nextQueue, targetIdx, p.state.playlist || null, false)
      await p.play()
    } catch (err) {
      if (seq === reqSeq) {
        fail(err?.message || '播放失败，换一首试试')
      }
    } finally {
      if (seq === reqSeq) loading.value = false
    }
  }

  async function playPlaylist(playlistId) {
    loading.value = true
    error.value = ''
    try {
      const res = await fetchPlayerPlaylist(playlistId)
      const tracks = (res?.tracks || res?.songs || (Array.isArray(res) ? res : [])).map(normalizeTrack).filter(Boolean)
      const firstPlayable = tracks.find((t) => t.playable !== false) || tracks[0]
      if (firstPlayable) await playTrack(firstPlayable, tracks)
      else error.value = '这个歌单暂时没有可播歌曲'
    } catch (err) {
      error.value = err?.message || '歌单加载失败'
    } finally {
      loading.value = false
    }
  }

  function togglePlay() {
    const p = ensurePlayer()
    if (!currentTrack.value) return
    userActivated.value = true
    if (p.state.playing) {
      p.pause()
      return
    }
    if (currentTrack.value.id && !lyrics.value.length && lyricsTrackId !== String(currentTrack.value.id)) {
      fetchLyricsFor(currentTrack.value.id)
    }
    if (!p.state.current?.stream) {
      playTrack(currentTrack.value, queue.value)
      return
    }
    p.play().catch(() => {})
  }

  function seek(seconds) {
    if (!Number.isFinite(seconds)) return
    const p = ensurePlayer()
    const target = Math.max(0, Math.min(duration.value || seconds, seconds))
    p.seek(target)
    currentTime.value = target
  }

  function setVolume(val) {
    const clamped = Math.max(0, Math.min(1, Number(val)))
    if (!Number.isFinite(clamped)) return
    const p = ensurePlayer()
    if (typeof p.setVolume === 'function') p.setVolume(clamped)
    volume.value = clamped
  }

  function setQuality(level) {
    ensurePlayer()
    quality.value = setPreferredQuality(level)
  }

  function next() {
    if (!queue.value.length) return
    let idx = currentIndex.value + 1
    if (repeatMode.value === 'shuffle' && queue.value.length > 1) {
      idx = Math.floor(Math.random() * queue.value.length)
    } else if (idx >= queue.value.length) {
      idx = 0
    }
    playTrack(queue.value[idx], queue.value)
  }

  function prev() {
    if (!queue.value.length) return
    const idx = currentIndex.value <= 0 ? queue.value.length - 1 : currentIndex.value - 1
    playTrack(queue.value[idx], queue.value)
  }

  function cycleRepeat() {
    const order = ['list', 'single', 'shuffle']
    repeatMode.value = order[(order.indexOf(repeatMode.value) + 1) % order.length]
  }

  async function toggleLike(songId = currentTrack.value?.id) {
    if (!songId || !auth.isLoggedIn) return
    const key = String(songId)
    const nextLiked = !likedSet.value.has(key)
    const copy = new Set(likedSet.value)
    if (nextLiked) copy.add(key)
    else copy.delete(key)
    likedSet.value = copy
    try {
      await likeSong(songId, nextLiked)
    } catch {
      const revert = new Set(likedSet.value)
      if (nextLiked) revert.delete(key)
      else revert.add(key)
      likedSet.value = revert
    }
  }

  function pause() {
    if (subscribed) getLxqMusicPlayer().pause()
  }

  return {
    recentTracks: recent.items, clearRecent: recent.clear,
    queue, currentIndex, currentTrack, playing, loading, currentTime, duration,
    repeatMode, lyrics, instrumental, activeLyricIndex, likedSet, isCurrentLiked,
    error, failedTrack, retryPlayback, volume, quality, qualityCap, publicEnabled, userActivated,
    ensurePlayer, initPublicConfig, loadLikes, fetchLyricsFor, playTrack, playPlaylist,
    togglePlay, seek, setVolume, setQuality, next, prev, cycleRepeat, toggleLike, pause
  }
})
