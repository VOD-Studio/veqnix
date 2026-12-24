import { shallowReactive } from 'vue'
import { restoreDraftMentions } from '@/screen/entities/im/mentions'

const drafts = shallowReactive(new Map())
const prefix = 'lxq-im-draft:'

// 只保留本页已收到的本人原文。点击重新编辑前不写入普通草稿或存储。
const recalled = shallowReactive(new Map())
const reeditWindow = 5 * 60_000

export function rememberRecalledText(key, message) {
  if (!key || !message?.msgId || ![1, 5].includes(Number(message.msgType))) return
  let text = message.content
  let quote = null
  if (Number(message.msgType) === 5) {
    try {
      const data = JSON.parse(text)
      text = data.text
      if (data.quoteId) quote = {
        id: data.quoteId, senderId: message.quoteSenderId, sender: data.quoteSender, snippet: data.quoteText
      }
    } catch {
      return
    }
  }
  if (typeof text !== 'string' || !text) return
  const id = `${key}:${message.msgId}`
  if (recalled.has(id)) return
  const ranges = Array.isArray(message.mentionList) ? message.mentionList : []
  const mentions = restoreDraftMentions(text, ranges.filter(item => item?.nickName)
    .map(item => ({ ...item, label: `@${item.nickName}` })))
  const timer = window.setTimeout(() => recalled.delete(id), reeditWindow)
  recalled.set(id, { text, quote, mentions, timer, expires: Date.now() + reeditWindow })
}

export function recalledText(key, messageId) {
  const item = recalled.get(`${key}:${messageId}`)
  return item && item.expires > Date.now() ? item : null
}

export function clearRecalledText(key, messageId) {
  if (key === '') return
  const prefix = key ? `${key}:` : ''
  for (const [id, item] of recalled) {
    if (messageId != null ? id !== prefix + messageId : !id.startsWith(prefix)) continue
    window.clearTimeout(item.timer)
    recalled.delete(id)
  }
}

export function conversationDraftKey(accountId, conversationId) {
  if (accountId == null || conversationId == null) return ''
  return `${accountId}:${conversationId}`
}

export function readConversationDraft(key) {
  if (!key) return null
  if (drafts.has(key)) return drafts.get(key)
  try {
    return JSON.parse(sessionStorage.getItem(prefix + key) || 'null')
  } catch {
    return null
  }
}

export function writeConversationDraft(key, draft) {
  if (!key) return
  const { text, quote, mentions, images, attachments, voice } = draft
  if (text || quote || images?.length || attachments?.length || voice) drafts.set(key, draft)
  else drafts.set(key, null)
  try {
    if (text || quote) {
      sessionStorage.setItem(prefix + key, JSON.stringify({ text, quote, mentions }))
    } else {
      sessionStorage.removeItem(prefix + key)
    }
  } catch {
    // 当前标签页中的草稿仍可通过内存恢复。
  }
}
