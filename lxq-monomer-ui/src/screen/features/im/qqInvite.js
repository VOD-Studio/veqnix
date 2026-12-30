export function inviteUser(value) {
  return typeof value === 'string' && /^[1-9]\d{0,18}$/.test(value)
    && (value.length < 19 || value <= '9223372036854775807') ? value : null
}

// 只显示已知含义，不渲染 QQ 原始回调或把未知错误当作未安装。
export function qqInstallResult(reply) {
  const message = typeof reply === 'string' ? reply : reply?.msg || reply?.message || reply?.result
  if (typeof message === 'string') {
    const text = message.trim().toLowerCase()
    if (text === 'permission denied') return '查询权限被拒绝'
    if (text === 'no such method') return 'QQ 不支持此接口'
    if (text === 'error') return '查询返回错误'
  }
  const code = reply?.code ?? reply?.ret ?? reply?.r
  if (code != null && code !== 0 && code !== '0') return '查询返回错误'
  const value = reply?.installed ?? reply?.isInstalled ?? reply?.result ?? reply
  if ([true, 1, '1', 'true'].includes(value)) return '已识别云门户'
  if ([false, 0, '0', 'false'].includes(value)) return '未识别到云门户'
  return '返回值无法识别'
}

// SDK 可能保留回调。结束或取消本次检测后断开与页面的关联。
export function qqInstallCallback(onResult) {
  return {
    receive: reply => onResult?.(qqInstallResult(reply)),
    cancel: () => { onResult = null }
  }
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
