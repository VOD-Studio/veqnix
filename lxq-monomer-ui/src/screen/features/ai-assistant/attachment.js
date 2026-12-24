// AI 问答附件（多模态）工具：校验 / 类型识别 / 大小格式化 / 历史解析。
// 上传走 entities/ai/api.uploadAiAttachment；URL 展示归一复用 IM 的 media.js（纯函数）。
import { normalizeMediaUrl, resolveMediaUrl } from '@/screen/entities/im/media'

/** 文件选择框 accept：图片 + 支持解析的文档类型（与后端 ai.attachment 白名单一致） */
export const ATTACH_ACCEPT = 'image/*,.pdf,.doc,.docx,.xls,.xlsx,.csv,.txt,.md'

export const IMAGE_EXTENSIONS = ['png', 'jpg', 'jpeg', 'webp', 'bmp', 'gif']
export const FILE_EXTENSIONS = ['pdf', 'doc', 'docx', 'xls', 'xlsx', 'csv', 'txt', 'md']

export const MAX_COUNT = 6
export const IMAGE_MAX_SIZE = 10 * 1024 * 1024
export const FILE_MAX_SIZE = 20 * 1024 * 1024

export function extOf(name) {
  const dot = (name || '').lastIndexOf('.')
  if (dot < 0 || dot === name.length - 1) return ''
  return name.substring(dot + 1).toLowerCase()
}

/** 按扩展名判断附件 kind：image / file（剪贴板粘贴的 File 可能没有 MIME，只看扩展名，与后端白名单一致） */
export function kindOf(file) {
  return IMAGE_EXTENSIONS.includes(extOf(file.name)) ? 'image' : 'file'
}

/** 入口校验：返回错误文案（通过返回 null） */
export function validateFile(file, currentCount) {
  if (currentCount >= MAX_COUNT) return `单条消息最多上传 ${MAX_COUNT} 个附件`
  const ext = extOf(file.name)
  const isImage = IMAGE_EXTENSIONS.includes(ext)
  if (!isImage && !FILE_EXTENSIONS.includes(ext)) {
    return `不支持的文件类型「.${ext || '?'}」，仅支持图片和 ${FILE_EXTENSIONS.join('/')} 文档`
  }
  if (isImage && file.size > IMAGE_MAX_SIZE) return `图片「${file.name}」超过 10MB 上限`
  if (!isImage && file.size > FILE_MAX_SIZE) return `文件「${file.name}」超过 20MB 上限`
  return null
}

/** 存储相对路径 → 浏览器可访问地址（/statics/... → ${VITE_SCREEN_BASE_API}/file/statics/...） */
export function resolveAttachmentUrl(url) {
  return resolveMediaUrl(normalizeMediaUrl(url))
}

/** 文件卡片配色（按扩展名）：水墨态由 fallback 保持原色，科技态由主题变量接管。 */
export function fileTheme(name) {
  const ext = extOf(name)
  if (ext === 'pdf') return 'var(--screen-file-pdf, #b3342a)'
  if (ext === 'xls' || ext === 'xlsx' || ext === 'csv') return 'var(--screen-file-excel, #476b56)'
  if (ext === 'doc' || ext === 'docx') return 'var(--screen-file-word, #2f3e46)'
  return 'var(--screen-file-generic, #6b6b6b)'
}

export function formatSize(bytes) {
  if (!bytes && bytes !== 0) return ''
  if (bytes < 1024) return bytes + ' B'
  if (bytes < 1024 * 1024) return (bytes / 1024).toFixed(1) + ' KB'
  return (bytes / 1024 / 1024).toFixed(1) + ' MB'
}

/** ai_message.attachments JSON 字符串 → 数组（解析失败返回空数组） */
export function parseAttachments(json) {
  if (!json) return []
  try {
    const list = JSON.parse(json)
    return Array.isArray(list) ? list : []
  } catch {
    return []
  }
}
