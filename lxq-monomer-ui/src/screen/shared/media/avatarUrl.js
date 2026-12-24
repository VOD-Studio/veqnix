/**
 * 用户头像地址归一化：历史数据可能存文件服务绝对地址或 /statics 相对地址。
 * 统一经当前站点网关读取，保证局域网、移动端和生产域名都能打开原图。
 */
import { imageOriginal, imageVariant } from '@/utils/imageVariant'

export function resolveAvatarUrl(rawUrl) {
  const url = String(rawUrl || '').trim()
  // SVG 头像无需转换，但仍通过门户网关加载。
  if (url.startsWith('/statics/') && /\.svg(?:[?#]|$)/i.test(url)) {
    return (import.meta.env.VITE_SCREEN_BASE_API || '') + '/file' + url
  }
  return imageOriginal(url)
}

export function avatarPreviewUrl(rawUrl) {
  return imageVariant(resolveAvatarUrl(rawUrl), 's')
}
