// 仅转换本站公开上传路径，业务数据和放大查看保留原图地址。
export function imageVariant(rawUrl, size = 'm', base = import.meta.env?.VITE_SCREEN_BASE_API || '') {
  return mapUpload(rawUrl, base, size)
}

export function imageOriginal(rawUrl, base = import.meta.env?.VITE_SCREEN_BASE_API || '') {
  return mapUpload(rawUrl, base, null)
}

const configuredOrigin = (import.meta.env?.VITE_SITE_ORIGIN || '').replace(/\/+$/, '')
const configuredHost = (() => {
  try { return configuredOrigin ? new URL(configuredOrigin).hostname.toLowerCase() : '' } catch { return '' }
})()

function mapUpload(rawUrl, base, size) {
  if (!rawUrl || typeof rawUrl !== 'string') return rawUrl
  const origin = globalThis.location?.origin || configuredOrigin || 'https://example.com'
  let url
  try {
    url = new URL(rawUrl, origin)
  } catch {
    return rawUrl
  }
  if (!/^https?:$/.test(url.protocol)) return rawUrl
  // 网易云封面可直接请求指定尺寸。带签名或已有尺寸的链接保持不变。
  if (size && /^p\d+\.music\.126\.net$/.test(url.hostname) && !url.search) {
    const edge = { s: 128, m: 480, l: 960 }[size]
    url.searchParams.set('param', edge + 'y' + edge)
    return url.href
  }
  const knownHosts = ['localhost', '127.0.0.1']
  if (configuredHost) {
    const bare = configuredHost.replace(/^www\./, '')
    knownHosts.push(bare, 'www.' + bare)
  } else {
    knownHosts.push('example.com', 'www.example.com')
  }
  if (url.origin !== origin && url.hostname !== globalThis.location?.hostname
      && !knownHosts.includes(url.hostname.toLowerCase())) return rawUrl
  const match = url.pathname.match(/^\/(?:(?:screen|dev|prod|stage)-api\/)?(?:file\/)?statics\/(.+)$/)
  if (!match) return rawUrl
  if (match[1].startsWith('stickers/')) size = null
  if (/\.svg$/i.test(match[1]) && !url.pathname.startsWith('/file/')) return rawUrl
  // 缩略图服务解不了 AVIF，直接用原图，由浏览器解码。
  if (/\.(?:svg|avif)$/i.test(match[1])) size = null
  if (!size) return base.replace(/\/$/, '') + '/file/statics/' + match[1] + url.search + url.hash
  const params = new URLSearchParams({ size, v: '2' })
  for (const [key, value] of url.searchParams) {
    if (key === 'v') params.set('source', value)
    else if (!['w', 'size'].includes(key)) params.append(key, value)
  }
  return base.replace(/\/$/, '') + '/file/thumb/' + match[1] + '?' + params
}
