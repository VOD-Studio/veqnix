import { imageOriginal, imageVariant } from '@/utils/imageVariant'

const base = import.meta.env.VITE_APP_BASE_API

// 表单和用户状态始终保留原始值，仅在渲染时选择尺寸和网关。
export function adminPreview(url, size = 'm') {
  return imageVariant(url, size, base)
}

export function adminAvatar(url) {
  return adminPreview(url, 's')
}

export function adminOriginal(url) {
  return imageOriginal(url, base)
}

// 音乐服务的外链继续使用上游缩放参数，站内上传的封面和头像走文件网关。
export function musicPreview(url, pixels = 96) {
  const local = adminPreview(url, pixels === 64 ? 's' : 'm')
  if (local !== url || !/^https?:\/\//i.test(url)) return local
  // 含签名或预设尺寸的链接必须保持完整。
  if (url.includes('?') || url.includes('#')) return local
  return url + '?param=' + pixels + 'y' + pixels
}
