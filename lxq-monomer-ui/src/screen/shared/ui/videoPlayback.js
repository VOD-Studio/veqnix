// 只对本站公开上传的视频查询派生文件，保留跨站代理、签名地址和本地预览的原始 URL。
export function videoPath(src, origin = globalThis.location?.origin) {
  try {
    const url = new URL(src, origin)
    if (url.origin !== origin || url.search || !/^https?:$/.test(url.protocol)) return ''
    const match = url.pathname.match(/^\/(?:(?:screen|prod|dev|stage)-api\/)?(?:file\/)?statics\/(.+\.(?:mp4|webm|mov|mkv|avi|m4v|ogv|ogg))$/i)
    return match ? decodeURIComponent(match[1]) : ''
  } catch { return '' }
}

export function videoEndpoint(kind, path, version) {
  const params = new URLSearchParams({ path })
  if (version) params.set('v', version)
  return (import.meta.env?.VITE_SCREEN_BASE_API || '') + '/file/video/' + kind + '?' + params
}

export function bufferedAhead(player) {
  const { currentTime, buffered } = player
  for (let i = 0; i < buffered.length; i++) {
    if (buffered.start(i) <= currentTime + 0.05 && buffered.end(i) > currentTime) {
      return buffered.end(i) - currentTime
    }
  }
  return 0
}

// 只计算播放点所在的连续区间。短片和拖动到末尾时无需等满阈值。
export function bufferReady(player, stalls, elapsed) {
  if (player.seeking || player.readyState < 2) return false
  const target = Math.min(2.5 + stalls * 2, 10)
  const remaining = Math.max(0, player.duration - player.currentTime - 0.08)
  return bufferedAhead(player) >= Math.min(target, remaining) || elapsed >= 8000
}

let active
export function claimPlayback(stop) {
  if (active && active !== stop) active()
  active = stop
}

export function releasePlayback(stop) {
  if (active === stop) active = null
}
