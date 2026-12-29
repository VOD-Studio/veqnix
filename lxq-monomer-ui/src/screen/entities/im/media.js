// 聊天媒体消息（图片/语音）的地址与内容工具。
// 约定：消息 content 里只存经网关的相对路径（/file/statics/...），
// 不含主机名 —— 本机/局域网/生产域名访问都能正常加载（与 AppAvatar 同策略）。
import { GROUP_NOTICE_MESSAGE_TYPE, formatGroupNotice } from '@/screen/entities/im/groupNotice'
import { imageVariant } from '@/utils/imageVariant'

// 缩略图服务会展平动画。消息、引用、收藏与表情共用同一预览策略。
export function chatPreview(url, size = 'm') {
  return /(?:\.(gif|webp|apng)|-apng\.png)(?:[?#]|$)/i.test(url) ? url : imageVariant(url, size)
}

export function emojiPreview(url) {
  return chatPreview(url, 's')
}

/** 把文件服务返回的地址归一化为网关相对路径；无法识别时返回空串。 */
export function normalizeMediaUrl(rawUrl) {
  const value = String(rawUrl || '').trim()
  if (!value) return ''
  if (/^https?:\/\//i.test(value)) {
    try {
      return normalizeMediaUrl(new URL(value).pathname)
    } catch {
      return ''
    }
  }
  if (value.startsWith('/statics/')) return `/file${value}`
  if (value.startsWith('/file/statics/')) return value
  return ''
}

/** 群头像入库地址归一：统一为 /statics/...（与 sys_user.avatar 同形，门户 AppAvatar 原生可显）。 */
export function normalizeGroupAvatarUrl(rawUrl) {
  const value = normalizeMediaUrl(rawUrl)
  return value.startsWith('/file/') ? value.slice('/file'.length) : value
}

/** 相对路径转浏览器可请求地址（开发走 Vite 代理，生产走 nginx）。 */
export function resolveMediaUrl(relativeUrl) {
  const value = String(relativeUrl || '').trim()
  if (!value) return ''
  if (/^https?:\/\//i.test(value)) return value
  const base = String(import.meta.env.VITE_SCREEN_BASE_API || '')
  return `${base}${value}`
}

const BRACKET_EMOJI_ALT = /^\[[^\]\r\n]{1,24}\]$/
const LEGACY_INLINE_MEDIA_ID = /^(?:emoji|sticker)-[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/

function positiveDimension(value) {
  const number = Number(value)
  return Number.isInteger(number) && number >= 1 && number <= 4096 ? number : 0
}

export function isSmallEmojiDimensions(width, height) {
  return width >= 16 && width <= 96 && height >= 16 && height <= 96
}

function isSquareEmojiIconDimensions(width, height) {
  if (width < 16 || height < 16 || width > 320 || height > 320) return false
  return Math.max(width, height) / Math.min(width, height) <= 1.35
}

/** 判断单张媒体/贴纸是否属于小表情（如跨站同步的 emoji-* 媒体、24~48px 行内表情或方括号名称小表情）。 */
export function isInlineEmojiMedia(media) {
  if (media?.kind !== 'image' || (media.images && media.images.length > 1)) return false
  if (media.emoji === true) return true
  const width = positiveDimension(media.width)
  const height = positiveDimension(media.height)
  if (width >= 16 && width <= 48 && height >= 16 && height <= 48) return true
  return Boolean(BRACKET_EMOJI_ALT.test(String(media.alt || '').trim())
    && (!width || !height || isSquareEmojiIconDimensions(width, height)))
}

/** 判断多图媒体是否应按行内小表情条展示，避免小表情被 2 列相册网格强行拉伸放大。 */
export function isInlineEmojiGallery(images, media = null) {
  if (!Array.isArray(images) || images.length < 2) return false
  if (media?.emoji === true || images.every((item) => item?.emoji === true)) return true
  const allSmallDims = images.every((item) => isSmallEmojiDimensions(positiveDimension(item?.width), positiveDimension(item?.height)))
  if (allSmallDims) return true
  const allSquareOrUnknown = images.every((item) => {
    const width = positiveDimension(item?.width)
    const height = positiveDimension(item?.height)
    return (!width || !height) || isSquareEmojiIconDimensions(width, height)
  })
  if (!allSquareOrUnknown) return false
  if (images.every((item) => BRACKET_EMOJI_ALT.test(String(item?.alt || '').trim()))) return true
  const firstUrl = images[0]?.url
  return Boolean(firstUrl && images.every((item) => item?.url === firstUrl))
}

function escapeRegExp(value) {
  return value.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
}

/** 配文表情必须有同一消息的媒体项。Violet 老格式通过精确媒体标识匹配。 */
export function parseInlineEmojiCaption(caption, emojiItems) {
  const text = String(caption || '')
  if (!text || !Array.isArray(emojiItems) || !emojiItems.length || !text.includes(':')) {
    return { matched: false, segments: text ? [{ text }] : [] }
  }
  const byToken = new Map()
  emojiItems.forEach((item) => {
    if (!item?.url) return
    const alt = String(item?.alt || '').trim()
    const legacyPrefix = 'violet.'
    const reserved = alt.startsWith(legacyPrefix) && LEGACY_INLINE_MEDIA_ID.test(alt.slice(legacyPrefix.length))
    if (alt && !/[:\r\n]/.test(alt) && !reserved && !byToken.has(alt)) byToken.set(alt, item)
    const localMediaId = String(item.mediaId || '').split('@', 1)[0]
    const legacyMarker = `${legacyPrefix}${localMediaId}`
    if (LEGACY_INLINE_MEDIA_ID.test(localMediaId) && !byToken.has(legacyMarker)) byToken.set(legacyMarker, item)
  })
  if (!byToken.size) return { matched: false, segments: [{ text }] }
  const tokens = [...byToken.keys()].sort((a, b) => b.length - a.length || a.localeCompare(b))
  const pattern = new RegExp(`:(${tokens.map(escapeRegExp).join('|')}):`, 'g')
  const segments = []
  let cursor = 0
  let matched = false
  for (const hit of text.matchAll(pattern)) {
    const start = hit.index
    if (start > cursor) segments.push({ text: text.slice(cursor, start), start: cursor })
    segments.push({ emoji: byToken.get(hit[1]) })
    cursor = start + hit[0].length
    matched = true
  }
  if (!matched) return { matched: false, segments: [{ text }] }
  if (cursor < text.length) segments.push({ text: text.slice(cursor), start: cursor })
  return { matched: true, segments }
}

function emojiItemsOf(media) {
  if (!media) return []
  if (Array.isArray(media.items) && media.items.length) return media.items.filter((item) => item.emoji)
  if (Array.isArray(media.images) && media.images.length) {
    return media.images.filter((item) => item?.emoji === true)
  }
  return media.emoji === true && media.url ? [media] : []
}

function formatEmojiCaptionPreview(caption, emojiItems) {
  const parsed = parseInlineEmojiCaption(caption, emojiItems)
  if (!parsed.matched) return caption
  return parsed.segments.map((seg) => (seg.emoji ? `[${seg.emoji.alt || '表情'}]` : seg.text)).join('')
}

function parseFederatedMediaItem(item) {
  const rawUrl = typeof item?.url === 'string' ? item.url.trim() : ''
  const mimeType = typeof item?.mimeType === 'string' ? item.mimeType.toLowerCase() : ''
  if (!rawUrl.startsWith('/file/statics/') || (mimeType && !/^(?:image|video)\/[a-z0-9.+-]+$/.test(mimeType))) return []
  const kind = mimeType.startsWith('video/') ? 'video' : 'image'
  return [{
    kind,
    rawUrl,
    url: resolveMediaUrl(rawUrl),
    mimeType,
    mediaId: kind === 'image' && typeof item.mediaId === 'string' ? item.mediaId : '',
    alt: typeof item.alt === 'string' ? item.alt : '',
    emoji: kind === 'image' && item.emoji === true,
    width: positiveDimension(item.width),
    height: positiveDimension(item.height)
  }]
}

/**
 * 解析媒体消息的 content JSON；文字消息返回 null。
 * 媒体类型即使 content 为空/解析失败（上传中断）也返回占位结构，由气泡展示本地预览或失败态。
 */
export function parseMediaContent(message) {
  const type = Number(message?.msgType)
  if (type !== 2 && type !== 3 && type !== 6) return null
  const kind = type === 2 ? 'image' : (type === 3 ? 'voice' : 'video')
  try {
    const data = JSON.parse(message.content)
    if (data?.url) {
      const media = { kind, url: resolveMediaUrl(data.url), duration: Number(data?.duration || 0) }
      // 语音的 caption 是跨站发送站附带的转写或说明；本站录音没有时长以外的文字。
      if (typeof data.caption === 'string') media.caption = data.caption
      if (kind !== 'voice') {
        if (Array.isArray(data.items)) {
          const items = data.items.flatMap(parseFederatedMediaItem)
          if (items.length) media.items = items
        }
      }
      if (kind === 'image') {
        if (data.emoji === true) media.emoji = true
        if (data.sticker === true) media.sticker = true
        if (typeof data.mediaId === 'string') media.mediaId = data.mediaId
        if (typeof data.alt === 'string') media.alt = data.alt
        const width = positiveDimension(data.width)
        const height = positiveDimension(data.height)
        if (width && height) {
          media.width = width
          media.height = height
        }
        if (Array.isArray(data.images)) {
          media.images = data.images.flatMap((item) => {
            if (typeof item?.url !== 'string' || !item.url.trim()) return []
            const entry = { kind: 'image', rawUrl: item.url, url: resolveMediaUrl(item.url), alt: typeof item.alt === 'string' ? item.alt : '' }
            if (item.emoji === true) entry.emoji = true
            if (item.sticker === true) entry.sticker = true
            if (typeof item.mediaId === 'string') entry.mediaId = item.mediaId
            const itemWidth = positiveDimension(item.width)
            const itemHeight = positiveDimension(item.height)
            if (itemWidth && itemHeight) {
              entry.width = itemWidth
              entry.height = itemHeight
            }
            return [entry]
          })
        }
      }
      return media
    }
  } catch { /* 上传阶段 content 尚为空 */ }
  return { kind, url: '', duration: 0 }
}

// 旧图集共用一个 msgId。按气泡中可见的顺序编号，配文里的小表情不占位置。
export function galleryItems(media) {
  const items = media?.items || media?.images || []
  const attachments = items.filter(item => !item.emoji)
  return attachments.length ? attachments : items
}

// 引用协议只允许四个字段。摘要保留可读序号，缩略图只从可见的原消息解析。
export function galleryQuoteLabel(items, index) {
  if (items.length < 2 || !items[index]) return ''
  const kind = items[index].kind === 'video' ? '视频' : '图片'
  const unit = items.some(item => item.kind === 'video') ? '项' : '张'
  return `[${kind} 第 ${index + 1} ${unit}]`
}

export function galleryQuoteIndex(snippet) {
  const match = /^\[(?:图片|视频) 第 ([1-9]\d*) [张项]\]$/.exec(snippet)
  return match ? Number(match[1]) - 1 : -1
}

export const FILE_MESSAGE_TYPE = 9

/** 私有附件只带 ID 和展示信息。上传中的消息还没有附件 ID。 */
export function parseAttachmentContent(message) {
  if (Number(message?.msgType) !== FILE_MESSAGE_TYPE) return null
  try {
    const { attachmentId, name, size, mediaType } = JSON.parse(message.content)
    if (typeof name !== 'string' || !name.trim() || !Number.isSafeInteger(size) || size < 0) return null
    return {
      attachmentId: typeof attachmentId === 'string' && attachmentId ? attachmentId : null,
      name,
      size,
      mediaType: typeof mediaType === 'string' ? mediaType : ''
    }
  } catch {
    return null
  }
}

// ---- 图片批量合并发送（微信式叠图） ----
// 每张图仍是独立 msgType=2 消息；content 额外带 batch/i/n 三个字段（服务端 ImMessageContentValidator 校验），
// 客户端把"同发送者、同 batch、相邻"的消息叠成一组展示。老客户端忽略字段，退化为逐张显示。

/** 单批合并发送上限（与服务端 MAX_IMAGE_BATCH_SIZE 同值） */
export const IMAGE_BATCH_MAX = 9

/** 生成批次标记基底：[A-Za-z0-9_-]{6,40}，服务端正则同字符集。 */
export function newImageBatchId() {
  return `${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 10)}`
}

/**
 * 拼图片或视频消息 content。键顺序固定 url→duration→batch→i→n（服务端正则按此顺序匹配，勿调换）。
 * batch 形如 { id, i, n }；缺省/非法按单张图处理。
 */
export function buildImageContent(url, batch = null, duration = 0) {
  const media = Number.isInteger(duration) && duration > 0 && duration <= 999 ? { url, duration } : { url }
  if (batch?.id && Number(batch.n) >= 2 && Number(batch.n) <= IMAGE_BATCH_MAX
      && Number(batch.i) >= 0 && Number(batch.i) < Number(batch.n)) {
    return JSON.stringify({ ...media, batch: String(batch.id), i: Number(batch.i), n: Number(batch.n) })
  }
  return JSON.stringify(media)
}

/**
 * 读出图片或视频消息的批次标记 { id, i, n }，非批次图返回 null。
 * 上传中的乐观消息 content 尚为空，批次信息挂在 message.batch 上，优先取它。
 */
export function batchOf(message) {
  if (![2, 6].includes(Number(message?.msgType))) return null
  const direct = message.batch
  if (direct?.id) return direct
  try {
    const data = JSON.parse(message.content)
    if (data?.batch && Number(data.n) >= 2) {
      return { id: String(data.batch), i: Number(data.i) || 0, n: Number(data.n) }
    }
  } catch { /* 上传阶段 content 尚为空 */ }
  return null
}

/**
 * 把消息列表折成"渲染行"：相邻、同发送者、同批次的图片消息并成一行（stack 按 i 排序），其余各自一行。
 * 行 key：批次行用 batch:{id}:{段号}（成员陆续到达/被撤回也保持稳定，避免叠图组件重挂丢展开状态；
 * 同批次被他人消息隔断时按段号区分），普通行沿用消息自身标识。
 * 返回 [{ key, index（首条消息在原列表的下标，供时间分隔判断）, message（锚点=首条）, stack（成员数组，非批次为 null）}]
 */
export function buildMessageRows(messages) {
  const rows = []
  const segmentCount = new Map()
  for (let index = 0; index < messages.length; index += 1) {
    const message = messages[index]
    const batch = batchOf(message)
    if (!batch) {
      // 其他站点机器人的草稿和正式消息共用一个键，替换时气泡不重建。
      const key = message.federationTxnId ? `txn:${message.senderId}:${message.federationTxnId}` : message.clientMsgId
        ? `client:${message.senderId}:${message.clientMsgId}`
        : `message:${message.msgId ?? index}`
      rows.push({ key, index, message, stack: null })
      continue
    }
    const last = rows[rows.length - 1]
    if (last?.stack && last.batchId === batch.id && String(last.message.senderId) === String(message.senderId)) {
      last.stack.push(message)
      continue
    }
    const seg = segmentCount.get(batch.id) || 0
    segmentCount.set(batch.id, seg + 1)
    rows.push({ key: `batch:${batch.id}:${seg}`, index, message, stack: [message], batchId: batch.id })
  }
  rows.forEach((row) => {
    if (!row.stack) return
    row.stack.sort((a, b) => (batchOf(a)?.i ?? 0) - (batchOf(b)?.i ?? 0))
    row.message = row.stack[0]
  })
  return rows
}

/** 会话列表/最后一条消息的预览文案（第二参：文字消息为原文，媒体消息为 content）。 */
export function mediaPreviewText(msgType, content, resolveName) {
  const type = Number(msgType)
  const value = String(content || '')
  if (type === 1 && resolveName && /^(确认|取消) [a-f0-9]{8}$/.test(value)) {
    return value.startsWith('取消') ? '取消本次操作' : '确认执行操作'
  }
  if (type === 13) {
    try {
      const card = JSON.parse(value)
      const target = card.targetId && (resolveName?.(card.targetId, card.targetName, card.targetFederationId) || card.targetName)
      return '[群管理] ' + (card.title || '操作确认') + (target ? ' · ' + target : '')
    } catch { return '[群管理] 操作确认' }
  }
  if (type === 4) return '撤回了一条消息'
  if (type === 5) {
    try { return JSON.parse(value).text || '引用回复' } catch { return '引用回复' }
  }
  if (type === 2) {
    if (value.includes('/stickers/')) return '[表情]'
    const parsed = parseMediaContent({ msgType: 2, content: value })
    const caption = String(parsed?.caption || '').trim()
    const emojiOnly = Boolean(parsed?.emoji || isInlineEmojiMedia(parsed) || isInlineEmojiGallery(parsed?.images, parsed))
    if (emojiOnly) {
      return caption ? formatEmojiCaptionPreview(caption, emojiItemsOf(parsed)) : '[表情]'
    }
    if (parsed?.sticker) return '[表情]'
    if (caption) return `[图片] ${formatEmojiCaptionPreview(caption, emojiItemsOf(parsed))}`
    return '[图片]'
  }
  if (type === 3) {
    const caption = String(parseMediaContent({ msgType: 3, content: value })?.caption || '').trim()
    return caption ? `[语音] ${caption}` : '[语音]'
  }
  if (type === 6) {
    const parsed = parseMediaContent({ msgType: type, content: value })
    const caption = String(parsed?.caption || '').trim()
    if (caption) return `[视频] ${formatEmojiCaptionPreview(caption, emojiItemsOf(parsed))}`
    return '[视频]'
  }
  if (type === FILE_MESSAGE_TYPE) {
    const attachment = parseAttachmentContent({ msgType: type, content: value })
    return attachment ? `[文件] ${attachment.name}` : '[文件]'
  }
  if (type === GROUP_NOTICE_MESSAGE_TYPE) {
    return `[群动态] ${formatGroupNotice(value, { resolveName })}`
  }
  // 游戏对战邀请卡片（msgType=7）：悬浮通知/会话列表预览给文案，绝不能露 JSON 原文
  if (type === 7) {
    try {
      const data = JSON.parse(value)
      const gameName = data.gameType === 'ddz' ? '斗地主' : data.gameType === 'gomoku' ? '五子棋' : (data.gameName || '游戏')
      return `[${gameName}邀请] 房间 ${data.roomNo || ''}，点击${data.status === 'PENDING' ? '接受邀请' : '查看对局'}`
    } catch { return '[游戏对战邀请]' }
  }
  // 拍一拍（msgType=8）
  if (type === 8) {
    try {
      const data = JSON.parse(value)
      const actor = resolveName?.(data.actorId, data.actorNickName) || data.actorNickName || '对方'
      const target = resolveName?.(data.targetId, data.targetNickName) || data.targetNickName || '你'
      return actor + '拍了拍' + target + (data.suffix || '')
    } catch { return '[拍一拍]' }
  }
  // 群任务卡片（msgType=10，2026-12-09 群协作）
  if (type === 10) {
    try {
      const data = JSON.parse(value)
      return `[群任务] ${data.title || ''}${data.remindTime ? `（提醒 ${data.remindTime}）` : ''}`
    } catch { return '[群任务]' }
  }
  // 群投票卡片（msgType=11）
  if (type === 11) {
    try {
      const data = JSON.parse(value)
      return `[群投票] ${data.title || ''}`
    } catch { return '[群投票]' }
  }
  return value
}
