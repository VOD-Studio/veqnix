import { buildMessageRows, galleryItems, isInlineEmojiMedia, parseMediaContent } from '@/screen/entities/im/media'
import { inApp, supports } from '@/screen/shared/native'
import { getToken } from '@/screen/shared/api/token'
import { savePrivateFile } from '@/screen/shared/nativeFiles'

// Keep the visible gallery index, including when the same file occurs twice.
export function mediaOf(message) {
  if (!message?.msgId || message.failed || message.pending || message.revoked) return []
  const media = parseMediaContent(message)
  if (!media || media.kind === 'voice') return []
  const items = galleryItems(media)
  return (items.length ? items : [media]).map((item, index) => ({
    ...item, message, index, key: message.msgId + ':' + index
  })).filter(item => item.url && !item.sticker && !isInlineEmojiMedia(item) && !item.url.includes('/stickers/'))
}

export function timeline(messages) {
  return buildMessageRows(messages).flatMap(row => (row.stack || [row.message]).flatMap(mediaOf))
}

export async function saveLocal(blob, name, account, doc, album = false, audio = false) {
  if (account !== getToken()) throw new Error('登录状态已变化，请重新下载')
  if (inApp) {
    const chat = await supports('chatSave')
    // A legacy saveBegin without album would open Android's document picker.
    if (!chat && (!album || !await supports('saveAlbum'))) throw new Error('请更新 APP 后直接保存附件')
    const result = await savePrivateFile(blob.slice(0, blob.size, 'application/octet-stream'), name, blob.size, account, { album, chat, audio })
    return result?.notice || (album ? '已保存到系统相册' : '已保存到下载目录')
  }
  const target = doc?.defaultView && !doc.defaultView.closed ? doc : document
  const link = target.createElement('a')
  link.href = URL.createObjectURL(blob)
  link.download = name
  target.body.appendChild(link)
  link.click()
  link.remove()
  setTimeout(() => URL.revokeObjectURL(link.href), 30000)
  return '已开始下载'
}

const extensions = {
  image: /^(?:jpg|jpeg|png|gif|webp|heic|heif|bmp|avif|apng)$/,
  video: /^(?:mp4|webm|mov|m4v|mkv|3gp|avi|mpeg|ogg|ogv)$/,
  voice: /^(?:mp3|mp4|m4a|ogg|webm|wav|aac|amr|opus|flac|oga)$/
}

export async function mediaFile(item, progress, signal) {
  const account = getToken()
  const url = new URL(item.url, location.href)
  if (url.origin !== location.origin || !url.pathname.includes('/file/statics/')) throw new Error('媒体地址无效')
  const response = await fetch(url, { mode: 'same-origin', redirect: 'error', signal })
  const type = response.headers.get('content-type')?.split(';')[0] || ''
  if (!response.ok || /html|json|xml/i.test(type)) throw new Error('媒体已失效或暂时无法下载')
  const ext = url.pathname.split('.').pop().toLowerCase()
  const fallbacks = { 'audio/mpeg': 'mp3', 'video/quicktime': 'mov', 'video/x-matroska': 'mkv', 'audio/x-wav': 'wav' }
  const suffix = extensions[item.kind].test(ext) ? ext : fallbacks[type] || type.split('/')[1]
  if (!extensions[item.kind].test(suffix)) throw new Error('暂不支持此媒体格式')
  const total = Number(response.headers.get('content-length'))
  const reader = response.body.getReader()
  const parts = []
  let size = 0
  while (true) {
    const { done, value } = await reader.read()
    if (done) break
    parts.push(value)
    size += value.length
    if (size > 500 * 1024 * 1024) {
      await reader.cancel()
      throw new Error('文件超过 500 MB')
    }
    progress?.(total ? Math.min(100, Math.floor(100 * size / total)) + '%' : (size / 1048576).toFixed(1) + ' MB')
  }
  if (!size) throw new Error('文件为空')
  const name = '聊天_' + item.message.msgId + '_' + (item.index + 1) + '.' + suffix
  if (account !== getToken()) throw new Error('登录状态已变化')
  return new File(parts, name, { type: type.startsWith(item.kind + '/') ? type : item.kind + '/' + suffix })
}

export async function saveMedia(item, doc, progress, signal) {
  const account = getToken()
  const file = await mediaFile(item, progress, signal)
  const voice = item.kind === 'voice'
  return saveLocal(file, file.name, account, doc, !voice && !/\.ogg$/i.test(file.name), voice)
}
