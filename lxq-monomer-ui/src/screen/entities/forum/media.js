import { imageOriginal } from '@/utils/imageVariant'

// 论坛附件 URL 归一化：入库统一为 /statics/... 相对路径
// （/file/upload 返回原样；dev 由 vite 代理 /statics → 9299，prod 由 nginx /statics/ alias 直出）。
// 历史绝对地址（127.0.0.1/localhost）只保留 pathname，与 AppAvatar 归一化策略一致。

/** 把存储的附件 url 转成可直接放进 <img>/<video> src 的地址。 */
export function resolveMediaUrl(url) {
  if (!url) return ''
  // 历史 /file/ 前缀仅在 API 网关下可访问，/statics/ 仍可直读。
  if (/^(?:https?:\/\/[^/]+)?\/file\/statics\//i.test(url)) return imageOriginal(url)
  if (/^https?:\/\//i.test(url)) {
    try {
      const parsed = new URL(url)
      if (/^(127\.0\.0\.1|localhost)(:\d+)?$/.test(parsed.host)) {
        return parsed.pathname
      }
      return url
    } catch {
      return url
    }
  }
  return url
}

/** 人类可读的文件大小（列表/预览用）。 */
export function formatMediaSize(bytes) {
  if (!Number.isFinite(bytes) || bytes < 0) return ''
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(0)} KB`
  return `${(bytes / 1024 / 1024).toFixed(1)} MB`
}
