export const isFederatedDirectConversation = (conversation) => conversation?.federation?.kind === 'direct'

export const isClosedFederationOwner = (federation) =>
  federation?.kind !== 'direct' && federation?.role === 'owner' && federation.archived === true

export const usesFederatedGroupRules = (federation) =>
  Boolean(federation?.role) && !isClosedFederationOwner(federation)

export const isArchivedFederationMirror = (federation) =>
  federation?.role === 'mirror' && federation.archived === true

export function federationRequestError(error, address, fallback) {
  const message = error?.message
  if (message?.includes('该站点尚未配置为联邦对端')) {
    const domain = address.split('@')[1]
    return `本站尚未将 ${domain} 配置为联邦对端。请联系站点管理员，让双方将彼此域名加入对端配置后重试。`
  }
  return message || fallback
}
