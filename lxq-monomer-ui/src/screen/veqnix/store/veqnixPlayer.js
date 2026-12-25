import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import {
  fetchLikedIds,
  fetchPlayerLyrics,
  fetchPlayerPlaylist,
  fetchPlayerTrack,
  fetchPublicLyrics,
  fetchPublicTrack,
  likeSong
} from '@/screen/entities/music/api'
import { useAuthStore } from '@/screen/app/store/auth'

function parseLrc(raw) {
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
      lines.push({ time: min * 60 + sec + ms / 1000, text })
    }
  }
  return lines.sort((a, b) => a.time - b.time)
}

export const useVeqnixPlayerStore = defineStore('veqnix-player', () => {
  const auth = useAuthStore()
  const queue = ref([])
  const currentIndex = ref(-1)
  const currentTrack = ref(null)
  const playing = ref(false)
  const loading = ref(false)
  const currentTime = ref(0)
  const duration = ref(0)
  const repeatMode = ref('list') // list | single | shuffle
  const lyrics = ref([])
  const likedSet = ref(new Set())
  const error = ref('')

  let audio = null
  let reqSeq = 0

  function ensureAudio() {
    if (audio) return audio
    audio = new Audio()
    audio.preload = 'metadata'
    audio.addEventListener('timeupdate', () => {
      currentTime.value = audio.currentTime || 0
    })
    audio.addEventListener('loadedmetadata', () => {
      duration.value = Number.isFinite(audio.duration) ? audio.duration : 0
    })
    audio.addEventListener('play', () => { playing.value = true })
    audio.addEventListener('pause', () => { playing.value = false })
    audio.addEventListener('ended', () => {
      if (repeatMode.value === 'single') {
        audio.currentTime = 0
        audio.play().catch(() => {})
      } else {
        next()
      }
    })
    audio.addEventListener('error', () => {
      playing.value = false
      error.value = '这首歌暂时播不了'
    })
    return audio
  }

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

  async function loadLikes() {
    if (!auth.isLoggedIn) return
    try {
      const ids = await fetchLikedIds()
      if (Array.isArray(ids)) likedSet.value = new Set(ids.map(String))
    } catch { /* optional */ }
  }

  async function playTrack(song, list = null) {
    if (!song?.id) return
    const seq = ++reqSeq
    if (Array.isArray(list) && list.length) {
      queue.value = list
      currentIndex.value = list.findIndex((s) => String(s.id) === String(song.id))
    } else {
      const existingIdx = queue.value.findIndex((s) => String(s.id) === String(song.id))
      if (existingIdx >= 0) currentIndex.value = existingIdx
      else {
        queue.value = [...queue.value, song]
        currentIndex.value = queue.value.length - 1
      }
    }

    currentTrack.value = {
      id: song.id,
      name: song.name || song.title || '未知歌曲',
      artist: song.artist || song.artists?.map((a) => a.name).join(' / ') || song.singer || '',
      album: song.album || song.albumName || '',
      cover: song.cover || song.coverUrl || song.picUrl || ''
    }
    error.value = ''
    loading.value = true
    lyrics.value = []
    currentTime.value = 0
    duration.value = 0

    try {
      const fetchTrackFn = auth.isLoggedIn ? fetchPlayerTrack : fetchPublicTrack
      const fetchLyricsFn = auth.isLoggedIn ? fetchPlayerLyrics : fetchPublicLyrics
      const [detail, lrcRes] = await Promise.all([
        fetchTrackFn(song.id),
        fetchLyricsFn(song.id).catch(() => null)
      ])
      if (seq !== reqSeq) return
      const url = detail?.url || detail?.playUrl || song.url
      if (detail?.cover || detail?.picUrl) currentTrack.value.cover = detail.cover || detail.picUrl
      if (detail?.name) currentTrack.value.name = detail.name
      if (detail?.artist) currentTrack.value.artist = detail.artist
      const rawLrc = typeof lrcRes === 'string' ? lrcRes : (lrcRes?.lyric || lrcRes?.lrc || '')
      lyrics.value = parseLrc(rawLrc)
      if (!url) {
        error.value = '没有拿到播放地址'
        playing.value = false
        return
      }
      const el = ensureAudio()
      el.src = url
      await el.play()
    } catch {
      if (seq === reqSeq) {
        error.value = '播放失败，换一首试试'
        playing.value = false
      }
    } finally {
      if (seq === reqSeq) loading.value = false
    }
  }

  async function playPlaylist(playlistId) {
    loading.value = true
    try {
      const res = await fetchPlayerPlaylist(playlistId)
      const tracks = res?.tracks || res?.songs || (Array.isArray(res) ? res : [])
      if (tracks.length) await playTrack(tracks[0], tracks)
    } catch {
      error.value = '歌单加载失败'
    } finally {
      loading.value = false
    }
  }

  function togglePlay() {
    if (!currentTrack.value) return
    const el = ensureAudio()
    if (!el.src) {
      playTrack(currentTrack.value)
      return
    }
    if (el.paused) el.play().catch(() => {})
    else el.pause()
  }

  function seek(seconds) {
    if (!audio || !Number.isFinite(seconds)) return
    audio.currentTime = Math.max(0, Math.min(duration.value || seconds, seconds))
    currentTime.value = audio.currentTime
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
    audio?.pause()
  }

  return {
    queue, currentIndex, currentTrack, playing, loading, currentTime, duration,
    repeatMode, lyrics, activeLyricIndex, likedSet, isCurrentLiked, error,
    loadLikes, playTrack, playPlaylist, togglePlay, seek, next, prev, cycleRepeat, toggleLike, pause
  }
})
