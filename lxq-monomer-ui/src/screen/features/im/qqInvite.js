export function inviteUser(value) {
  return typeof value === 'string' && /^[1-9]\d{0,18}$/.test(value)
    && (value.length < 19 || value <= '9223372036854775807') ? value : null
}

export function canInvite(peer) {
  return peer?.qqBound === true && peer.online === false && peer.chatType !== 'group'
    && !peer.bot && !peer.peerBot
    && !peer.federationId && !peer.federation && Boolean(peer.peerUserId || peer.userId)
}

export function qqShareUrl({ targetUrl, title, summary, imageUrl, appName }) {
  const query = new URLSearchParams({ url: targetUrl, title, summary, pics: imageUrl, site: appName })
  return 'https://connect.qq.com/widget/shareqq/index.html?' + query
}
