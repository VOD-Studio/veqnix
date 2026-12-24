import { h, shallowReactive } from 'vue'
import { copyText } from '@/utils/clipboard'
import { feedbackFor } from '@/utils/feedback'
import { inApp, nativeRequest, supports } from '@/screen/shared/native'
import { fetchQqInvite } from '@/screen/entities/im/api'
import { canInvite, qqShareUrl } from './qqInvite'

const pending = shallowReactive(new Set())
const recipient = peer => String(peer.peerUserId || peer.userId)
export const isInviting = peer => pending.has(recipient(peer))

async function systemShare(nav, card) {
  const data = { title: card.title, text: card.summary, url: card.targetUrl }
  try {
    if (!nav.share || (nav.canShare && !nav.canShare(data))) return false
    await nav.share(data)
    // Windows 打开面板时就可能返回，不能据此显示“已发送”。
    return true
  } catch (error) {
    return error?.name === 'AbortError'
  }
}

function alternatives(feedback, card, retry, failed = false) {
  const style = 'display:inline-flex;align-items:center;color:inherit;background:none;border:0;padding:0 6px;' +
    'text-decoration:underline;text-underline-offset:3px;cursor:pointer;min-height:44px;font:inherit'
  const notify = failed ? feedback.warning : feedback.info
  const handle = notify(h('span', { style: 'display:flex;align-items:center;flex-wrap:wrap' }, [
    failed && 'QQ 分享失败',
    retry && h('button', { type: 'button', style, onClick: async () => {
      handle.close()
      if (!await retry()) alternatives(feedback, card)
    } }, '系统分享'),
    h('button', { type: 'button', style, async onClick() {
      handle.close()
      if (await copyText(card.targetUrl)) feedback.success('邀请链接已复制，可粘贴到 QQ')
      else feedback.info(h('span', { style: 'user-select:all;overflow-wrap:anywhere' }, card.targetUrl), 10000)
    } }, '复制邀请链接'),
    !inApp && h('a', { href: qqShareUrl(card), target: '_blank', rel: 'noopener noreferrer', style }, 'QQ 网页分享')
  ]), 10000)
}

export async function inviteViaQq(peer, event) {
  if (!canInvite(peer) || isInviting(peer)) return
  const id = recipient(peer)
  const doc = event.currentTarget.ownerDocument
  const feedback = feedbackFor(doc)
  pending.add(id)
  try {
    const { title, summary, imageUrl, targetUrl, appName } = await fetchQqInvite(id)
    const card = { title, summary, imageUrl, targetUrl, appName }
    if (inApp && await supports('qqShare')) {
      const { status } = await nativeRequest('qqShare', { ...card, inviteeId: id }).catch(() => ({ status: 'error' }))
      if (status === 'sent') return feedback.success('已通过 QQ 发送邀请')
      if (status === 'cancelled') return
      return alternatives(feedback, card, null, true)
    } else if (!inApp) {
      const nav = doc.defaultView.navigator
      // 慢请求可能消耗短暂的用户激活，此时由新一次点击恢复系统分享。
      if (nav.share && nav.userActivation?.isActive === false) {
        return alternatives(feedback, card, () => systemShare(nav, card))
      }
      if (await systemShare(nav, card)) return
    }
    alternatives(feedback, card)
  } catch (error) {
    feedback.error(error?.message?.startsWith('对方') ? error.message : '暂时无法生成邀请，请稍后重试')
  } finally {
    pending.delete(id)
  }
}
