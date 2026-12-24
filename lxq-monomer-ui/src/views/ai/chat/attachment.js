import request from '@/utils/request'

/** 文件选择框 accept：图片 + 支持解析的文档类型（与后端 ai.attachment 白名单一致） */
export const ATTACH_ACCEPT = 'image/*,.pdf,.doc,.docx,.xls,.xlsx,.csv,.txt,.md'

/** 允许的图片 / 文档扩展名（前端初筛，后端仍强校验） */
export const IMAGE_EXTENSIONS = ['png', 'jpg', 'jpeg', 'webp', 'bmp', 'gif']
export const FILE_EXTENSIONS = ['pdf', 'doc', 'docx', 'xls', 'xlsx', 'csv', 'txt', 'md']

/** 单条消息附件数量与大小上限（与后端 ai.attachment.* 保持一致） */
export const MAX_COUNT = 6
export const IMAGE_MAX_SIZE = 10 * 1024 * 1024
export const FILE_MAX_SIZE = 20 * 1024 * 1024

/** 取扩展名（小写，无点返回空串） */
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

/** 存储相对路径（/statics/...）→ 可访问地址：走网关 /file 前缀（dev /dev-api、prod /prod-api 均通） */
export function resolveFileUrl(url) {
  if (!url) return ''
  const value = url.startsWith('/file/') ? url : '/file' + url
  return import.meta.env.VITE_APP_BASE_API + value
}

/** 文件卡片配色（按扩展名） */
export function fileTheme(name) {
  const ext = extOf(name)
  if (ext === 'pdf') return 'var(--el-color-danger-light-9)'
  if (ext === 'xls' || ext === 'xlsx' || ext === 'csv') return 'var(--el-color-success-light-9)'
  if (ext === 'doc' || ext === 'docx') return 'var(--el-color-info-light-9)'
  return 'var(--admin-selected)'
}

/** 字节数人性化显示 */
export function formatSize(bytes) {
  if (!bytes && bytes !== 0) return ''
  if (bytes < 1024) return bytes + ' B'
  if (bytes < 1024 * 1024) return (bytes / 1024).toFixed(1) + ' KB'
  return (bytes / 1024 / 1024).toFixed(1) + ' MB'
}

/** 上传附件到平台文件服务（POST /file/upload，返回 R<SysFile>{name,url}）。
 *  显式 60s 超时（axios 实例默认 10s 对大图/大文档不够）。 */
export function uploadAttachment(file) {
  const formData = new FormData()
  formData.append('file', file)
  return request({ url: '/file/upload', method: 'post', data: formData, timeout: 60000 })
}

/** ai_message.attachments JSON 字符串 → 数组（解析失败返回空数组） */
export function parseAttachments(json) {
  if (!json) return []
  try {
    const list = JSON.parse(json)
    return Array.isArray(list) ? list : []
  } catch (e) {
    return []
  }
}
