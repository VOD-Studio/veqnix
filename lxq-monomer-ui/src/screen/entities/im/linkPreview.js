import { portalLogo } from '@/screen/shared/brand'
import { publicSiteConfig } from '@/screen/shared/siteConfig'
import { fetchImLinkPreview } from '@/screen/entities/im/api'

const URL_PATTERN = /https?:\/\/(?:(?!\[(?:表情|日常|特效|云朵|橘猫)·)[^\s<>"'`\u3000-\u303F\uFF00-\uFFEF])+/gi
const TRAILING_PUNCT = /[.,;:!?'"\])}>，。；：！？）》】]+$/

const previewCache = new Map()
const inflightMap = new Map()

function trimTrailingPunctuation(raw) {
  let url = String(raw || '')
  // 保留成对括号（如 Wikipedia URL），只裁掉不成对的尾部标点
  while (url.length > 8) {
    const last = url[url.length - 1]
    if (last === ')' && (url.match(/\(/g) || []).length >= (url.match(/\)/g) || []).length) {
      break
    }
    if (TRAILING_PUNCT.test(last)) {
      url = url.slice(0, -1)
    } else {
      break
    }
  }
  return url
}

/** 从一段文本中提取全部合法 http(s) URL（去重，保持出现顺序）。 */
export function extractUrls(text) {
  const value = String(text || '')
  if (!value || (!value.includes('http://') && !value.includes('https://'))) return []
  const seen = new Set()
  const urls = []
  URL_PATTERN.lastIndex = 0
  let match
  while ((match = URL_PATTERN.exec(value)) !== null) {
    const cleaned = trimTrailingPunctuation(match[0])
    try {
      const parsed = new URL(cleaned)
      if ((parsed.protocol === 'http:' || parsed.protocol === 'https:') && parsed.hostname) {
        if (!seen.has(cleaned)) {
          seen.add(cleaned)
          urls.push(cleaned)
        }
      }
    } catch { /* 非法 URL 忽略 */ }
  }
  return urls
}

/** 判断文本是否就是一条裸链接（前后仅允许空白）。 */
export function isPureUrlMessage(text) {
  const trimmed = String(text || '').trim()
  if (!trimmed) return false
  const urls = extractUrls(trimmed)
  return urls.length === 1 && urls[0] === trimmed
}

/** 把一段普通文本切分成普通文字段与可点击 URL 段。 */
export function splitUrlSegments(text) {
  const value = String(text || '')
  if (!value || (!value.includes('http://') && !value.includes('https://'))) {
    return [{ type: 'text', text: value }]
  }
  const segments = []
  let cursor = 0
  URL_PATTERN.lastIndex = 0
  let match
  while ((match = URL_PATTERN.exec(value)) !== null) {
    const raw = match[0]
    const cleaned = trimTrailingPunctuation(raw)
    let valid = false
    try {
      const parsed = new URL(cleaned)
      valid = (parsed.protocol === 'http:' || parsed.protocol === 'https:') && Boolean(parsed.hostname)
    } catch { valid = false }
    if (!valid) continue
    const start = match.index
    if (start > cursor) {
      segments.push({ type: 'text', text: value.slice(cursor, start) })
    }
    segments.push({ type: 'link', text: cleaned, url: cleaned })
    cursor = start + cleaned.length
  }
  if (cursor < value.length) {
    segments.push({ type: 'text', text: value.slice(cursor) })
  }
  return segments.length ? segments : [{ type: 'text', text: value }]
}

const configuredSiteHost = (() => {
  const raw = (import.meta.env?.VITE_SITE_ORIGIN || '').trim()
  if (!raw) return ''
  try { return new URL(raw).hostname.toLowerCase() } catch { return raw.replace(/^https?:\/\//i, '').split(/[/:]/)[0].toLowerCase() }
})()

/** 从 URL 本地构造即时兜底预览，避免请求返回前出现空白抖动。 */
export function fallbackLinkPreview(rawUrl) {
  try {
    const parsed = new URL(rawUrl)
    const host = parsed.hostname.toLowerCase()
    const path = parsed.pathname && parsed.pathname !== '/' ? parsed.pathname : ''
    let title = host
    let description = path ? (path.length > 72 ? `${path.slice(0, 71)}…` : path) : ''
    const currentHost = (globalThis.location?.hostname || '').toLowerCase()
    const runtimeHost = (() => {
      const raw = (publicSiteConfig.publicOrigin || '').trim()
      if (!raw) return configuredSiteHost
      try { return new URL(raw).hostname.toLowerCase() } catch { return configuredSiteHost }
    })()
    const isPortal = (Boolean(currentHost) && host === currentHost)
      || (Boolean(runtimeHost) && (host === runtimeHost || host.endsWith('.' + runtimeHost)))
    if (isPortal) {
      title = path.startsWith('/resume/share/') ? '简历分享 · 云门户'
        : path.startsWith('/forum') ? '门户论坛 · 云门户'
          : path.startsWith('/job') ? '机会刊 · 云门户'
            : '云门户'
      description = ''
    } else if (/^(?:www\.|mobile\.)?(?:x|twitter)\.com$/.test(host)) {
      const m = path.match(/^\/([A-Za-z0-9_]{1,32})\/status\/\d+/)
      if (m) {
        title = `@${m[1]} 的 X 推文`
        description = '点击查看原推文内容'
      }
    }
    return {
      url: rawUrl,
      canonicalUrl: rawUrl,
      title,
      description,
      siteName: '',
      domain: host,
      favicon: isPortal ? portalLogo : '',
      image: '',
      resolved: false,
      loading: true
    }
  } catch {
    return {
      url: rawUrl,
      canonicalUrl: rawUrl,
      title: rawUrl,
      description: '',
      siteName: '',
      domain: '',
      favicon: '',
      image: '',
      resolved: false,
      loading: false
    }
  }
}

export function getCachedLinkPreview(url) {
  return previewCache.get(url) || null
}

/** 带内存缓存和并发去重的链接元数据请求。 */
export async function loadLinkPreview(url) {
  if (!url) return null
  if (previewCache.has(url)) return previewCache.get(url)
  if (inflightMap.has(url)) return inflightMap.get(url)

  const task = fetchImLinkPreview(url)
    .then((data) => {
      const fallback = fallbackLinkPreview(url)
      const normalized = {
        url: data?.url || url,
        canonicalUrl: data?.canonicalUrl || url,
        title: (data?.title || '').trim() || fallback.title,
        description: (data?.description || '').trim(),
        siteName: (data?.siteName || '').trim(),
        domain: (data?.domain || '').trim() || fallback.domain,
        favicon: fallback.favicon || (data?.favicon || '').trim(),
        image: (data?.image || '').trim(),
        music: data?.music || null,
        resolved: Boolean(data?.resolved),
        loading: false
      }
      previewCache.set(url, normalized)
      return normalized
    })
    .catch(() => {
      const fallback = { ...fallbackLinkPreview(url), loading: false }
      previewCache.set(url, fallback)
      return fallback
    })
    .finally(() => {
      inflightMap.delete(url)
    })

  inflightMap.set(url, task)
  return task
}
