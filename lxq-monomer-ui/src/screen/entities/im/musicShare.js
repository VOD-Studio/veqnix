const NETEASE_HOSTS = new Set(['music.163.com', 'y.music.163.com', 'm.music.163.com', 'www.music.163.com'])
const AUDIO_FILE = /\.(?:mp3|wav|m4a|aac|flac|ogg|oga|opus)$/i
const TRACK_ID = /^[1-9]\d{0,18}$/
const NETEASE_SONG = /^\/(?:m\/)?song(?:\/([1-9]\d{0,18}))?\/?$/
const CATALOG_SHARE = /^分享歌曲：([^\r\n]+)\r?\n歌手：([^\r\n]*)\r?\n(?:时长：(\d{1,4}:[0-5]\d)\r?\n)?(https:\/\/music\.163\.com\/song\?id=[1-9]\d{0,18})$/
const SHARE_PREFIX = /^(?:\[分享歌曲\]|【分享歌曲】|分享歌曲\s*[:：])\s*/

const EMBED_RULES = {
  qq: ['i.y.qq.com', /^\/n2\/m\/outchain\/player\/index\.html$/],
  spotify: ['open.spotify.com', /^\/embed\/track\/[a-z\d]{22}\/?$/i],
  apple: ['embed.music.apple.com', /^\/[a-z]{2}\/(?:song|album)\/(?:[\w.~%-])+\/[1-9]\d{0,18}\/?$/i],
  soundcloud: ['w.soundcloud.com', /^\/player\/?$/]
}

export const MUSIC_SHARE_PROVIDERS = {
  netease: '网易云音乐',
  qq: 'QQ 音乐',
  spotify: 'Spotify',
  apple: 'Apple Music',
  soundcloud: 'SoundCloud',
  audio: '音频链接'
}

export function neteaseSongUrl(id) {
  return TRACK_ID.test(id ?? '') ? `https://music.163.com/song?id=${id}` : ''
}

export function formatCatalogMusicShare(track) {
  const url = neteaseSongUrl(track.id)
  if (!url) return ''

  const title = shareLine(track.title) || '未命名歌曲'
  const artist = shareLine(track.artists?.map((entry) => entry.name).filter(Boolean).join('、'))
  const duration = formatMusicDuration(Number(track.durationMs) / 1000)
  return `分享歌曲：${title}\n歌手：${artist}\n${duration ? `时长：${duration}\n` : ''}${url}`
}

function shareLine(value) {
  return Array.from(String(value ?? '').replace(/\s+/g, ' ').trim()).slice(0, 160).join('')
}

export function readCatalogMusicShare(text) {
  const match = CATALOG_SHARE.exec(text || '')
  return match ? { title: match[1], artist: match[2], duration: match[3] || '', url: match[4] } : null
}

export function formatMusicDuration(value) {
  const seconds = Math.floor(value)
  if (!Number.isFinite(seconds) || seconds < 1 || seconds >= 600_000) return ''
  return `${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, '0')}`
}

/** 完整的分享文案可以用单张卡片显示，带用户附言的消息保留正文。 */
export function isStandaloneMusicShare(text, url) {
  if (!url) return false
  const [first, second, ...extra] = text.trim().split(/\r?\n/)
  return second === undefined ? first === url : !extra.length && SHARE_PREFIX.test(first) && second.trim() === url
}

function httpUrl(value) {
  if (typeof value !== 'string' || !value) return null
  try {
    const url = new URL(value)
    return ['http:', 'https:'].includes(url.protocol) && !url.username && !url.password ? url : null
  } catch {
    return null
  }
}

function neteaseTrackId(url) {
  if (!NETEASE_HOSTS.has(url.hostname) || url.port) return ''
  const fragment = url.hash.startsWith('#/') ? httpUrl(url.origin + url.hash.slice(1)) : null
  for (const address of [url, fragment]) {
    if (!address) continue
    const match = NETEASE_SONG.exec(address.pathname)
    const id = match && (match[1] || address.searchParams.get('id'))
    if (TRACK_ID.test(id || '')) return id
  }
  return ''
}

function officialEmbed(provider, rawUrl) {
  if (!Object.hasOwn(EMBED_RULES, provider)) return ''
  const [host, path] = EMBED_RULES[provider]
  const url = httpUrl(rawUrl)
  if (url?.protocol !== 'https:' || url.hostname !== host || url.port || !path.test(url.pathname)) return ''
  if (provider === 'qq' && (!TRACK_ID.test(url.searchParams.get('songid') || '')
    || url.searchParams.get('songtype') !== '0')) return ''
  if (provider === 'soundcloud') {
    const track = httpUrl(url.searchParams.get('url'))
    if (track?.protocol !== 'https:' || track.port) return ''
    const publicTrack = track.hostname === 'soundcloud.com' && /^\/[\w][\w.-]*\/[\w][\w.-]*\/?$/.test(track.pathname)
    const apiTrack = track.hostname === 'api.soundcloud.com' && /^\/tracks\/[1-9]\d*\/?$/.test(track.pathname)
    if (!publicTrack && !apiTrack) return ''
  }
  return url.href
}

export function resolveMusicShare(rawUrl, metadata) {
  const url = httpUrl(rawUrl)
  if (!url) return null
  const trackId = neteaseTrackId(url)
    || (metadata?.provider === 'netease' && TRACK_ID.test(metadata.trackId) ? String(metadata.trackId) : '')
  if (trackId) return { provider: 'netease', trackId }

  const provider = metadata?.provider
  if (Object.hasOwn(MUSIC_SHARE_PROVIDERS, provider)) {
    const audio = httpUrl(metadata.audioUrl)
    if (audio) return { provider, audioUrl: audio.href }
    const embedUrl = officialEmbed(provider, metadata.embedUrl)
    if (embedUrl) return { provider, embedUrl }
  }
  return AUDIO_FILE.test(url.pathname) ? { provider: 'audio', audioUrl: url.href } : null
}

export function musicShareTitle(text, preview, share) {
  const catalogShare = readCatalogMusicShare(text)
  const previewArtist = preview?.music?.artist || ''
  if (catalogShare) return { title: catalogShare.title, artist: catalogShare.artist || previewArtist }
  const line = (text || '').trimStart()
  const prefix = SHARE_PREFIX.exec(line)
  if (prefix) {
    const label = line.slice(prefix[0].length).split(/\r?\n|\s+https?:\/\//, 1)[0].trim()
    const [, title, artist = ''] = /^(.*?)(?:\s+[-–—]\s+(.+))?$/.exec(label)
    if (title) return { title, artist: artist || previewArtist }
  }
  if (preview?.resolved && preview.title && preview.title !== preview.domain) {
    return { title: preview.title, artist: previewArtist }
  }
  if (share.audioUrl) {
    const filename = new URL(share.audioUrl).pathname.split('/').pop()
    if (AUDIO_FILE.test(filename)) {
      try { return { title: decodeURIComponent(filename), artist: '' } } catch { return { title: filename, artist: '' } }
    }
  }
  return { title: `${MUSIC_SHARE_PROVIDERS[share.provider]}分享`, artist: '' }
}
