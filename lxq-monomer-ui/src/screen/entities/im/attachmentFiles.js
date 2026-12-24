export const IM_ATTACHMENT_MAX_BYTES = 500 * 1024 * 1024
export const IM_ATTACHMENT_STAGE_MAX = 20
export function canStagePicture(file) {
  return /^image\/(png|jpe?g|gif|webp)$/i.test(file.type) && /\.(png|jpe?g|gif|webp)$/i.test(file.name)
    && file.size > 0 && file.size <= 20 * 1024 * 1024
}

export function canSendVideoInline(file, federated) {
  return file.size <= 50 * 1024 * 1024 && /\.(mp4|webm|mov|mkv|avi|ogg)$/i.test(file.name)
    && (!federated || /\.(mp4|mov|webm)$/i.test(file.name))
}

export const IM_CHUNK_SIZE = 4 * 1024 * 1024

export function validateAttachmentFile(file) {
  if (!file?.name?.trim() || !Number.isSafeInteger(file.size) || file.size <= 0) return '不能发送空文件'
  if (file.size > IM_ATTACHMENT_MAX_BYTES) return '单个文件不能超过 500 MB'
  return ''
}

const media = {
  png: 'image/png', jpg: 'image/jpeg', jpeg: 'image/jpeg', webp: 'image/webp', gif: 'image/gif',
  bmp: 'image/bmp', avif: 'image/avif', heic: 'image/heic', heif: 'image/heif', tif: 'image/tiff', tiff: 'image/tiff',
  mp4: 'video/mp4', mov: 'video/quicktime', webm: 'video/webm', mkv: 'video/x-matroska', avi: 'video/x-msvideo',
  ogv: 'video/ogg', m4v: 'video/mp4', mp3: 'audio/mpeg', wav: 'audio/wav', flac: 'audio/flac', ogg: 'audio/ogg',
  aac: 'audio/aac', m4a: 'audio/mp4', opus: 'audio/ogg'
}

const extension = name => String(name || '').toLowerCase().split('.').pop()
export const mediaMime = name => Object.hasOwn(media, extension(name)) ? media[extension(name)] : ''
const text = new Set(('txt md markdown csv tsv java kt kts js mjs cjs jsx ts tsx vue svelte css scss sass less html htm svg xml '
  + 'py pyw c h cc cpp cxx hpp cs go php rs rb swift lua sh bash bat cmd ps1 r dart groovy sql json jsonl json5 yaml yml '
  + 'ini toml conf config cfg properties env log gradle diff patch gitignore gitconfig makefile dockerfile readme license').split(' '))
const documents = new Set('pdf doc docx xls xlsx ppt pptx zip epub tar gz tgz 7z mobi'.split(' '))

export function previewKind(name, sent = false) {
  const ext = extension(name)
  if (text.has(ext)) return 'text'
  if (mediaMime(name)) return mediaMime(name).split('/')[0]
  if (sent && documents.has(ext)) return 'document'
  if (ext === 'pdf') return 'pdf'
  return ''
}

// 未识别格式、脚本和安装包只在确认后下载。HTML、SVG 只能作为文本查看。
export function warnBeforeDownload(name) {
  return !mediaMime(name) && !/\.(docx?|xlsx?|pptx?|pdf|txt|md|markdown|csv|tsv|log|json|yaml|yml|ini|conf)$/i.test(name)
}

export function clipboardFiles(clipboard) {
  const files = Array.from(clipboard?.files || [])
  return files.length ? files : Array.from(clipboard?.items || [])
    .filter(item => item.kind === 'file').map(item => item.getAsFile()).filter(Boolean)
}

export async function previewText(blob, size = blob.size) {
  const bytes = new Uint8Array(await blob.slice(0, 256 * 1024).arrayBuffer())
  const encoding = bytes[0] === 255 && bytes[1] === 254 ? 'utf-16le'
    : bytes[0] === 254 && bytes[1] === 255 ? 'utf-16be' : 'utf-8'
  const truncated = bytes.length < size
  let value
  try { value = new TextDecoder(encoding, { fatal: true }).decode(bytes, { stream: truncated }) }
  catch { value = new TextDecoder('gb18030').decode(bytes, { stream: truncated }) }
  if (value.includes('\0')) throw new Error('包含二进制内容，无法预览')
  return value + (truncated ? '\n…仅显示前 256 KB' : '')
}

export function formatAttachmentSize(size) {
  const bytes = Number(size) || 0
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 ** 2) return `${Math.round(bytes / 1024 * 10) / 10} KB`
  return `${Math.round(bytes / (1024 ** 2) * 10) / 10} MB`
}
