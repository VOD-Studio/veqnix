// 自定义表情收藏：云端存储（/api/im/stickers/favorites，跨设备一致），
// localStorage 仅作离线读取的缓存兜底。url 统一为 /file/statics/ 相对路径，
// 收藏项可直接走 sendStickerMessage 发送。

import { addImFavoriteSticker, fetchImFavoriteStickers, removeImFavoriteSticker } from './api'
import { normalizeMediaUrl } from './media'

const CACHE_KEY = 'im-custom-stickers'

function readCache() {
  try {
    const saved = JSON.parse(localStorage.getItem(CACHE_KEY) || '[]')
    return Array.isArray(saved)
      ? saved.filter((item) => item?.url && String(item.url).startsWith('/file/statics/'))
      : []
  } catch {
    return []
  }
}

function writeCache(list) {
  try { localStorage.setItem(CACHE_KEY, JSON.stringify(list)) } catch { /* 隐私模式等存储失败静默 */ }
}

/** 读取收藏列表；云端不可达时退回本地缓存。 */
export async function listCustomStickers() {
  try {
    const remote = await fetchImFavoriteStickers()
    const list = (Array.isArray(remote) ? remote : [])
      .map((item) => (item?.url ? { url: String(item.url) } : null))
      .filter(Boolean)
    writeCache(list)
    return list
  } catch {
    return readCache()
  }
}

/**
 * 收藏一张表情（幂等，已在收藏中返回成功）。
 * @returns 'saved' | 'invalid'（地址不合法）| 'error'（网络失败）
 */
export async function saveCustomSticker(rawUrl) {
  const url = normalizeMediaUrl(rawUrl)
  if (!url) return 'invalid'
  try {
    await addImFavoriteSticker(url)
    const cache = readCache()
    if (!cache.some((item) => item.url === url)) writeCache([{ url }, ...cache].slice(0, 60))
    return 'saved'
  } catch {
    return 'error'
  }
}

/** 取消收藏（按 url 精确匹配）。 */
export async function removeCustomSticker(url) {
  try {
    await removeImFavoriteSticker(url)
    writeCache(readCache().filter((item) => item.url !== url))
    return true
  } catch {
    return false
  }
}
