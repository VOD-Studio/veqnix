const visitKey = 'lxq-forum-list-visit'

export function rememberForumVisit(visit) {
  history.replaceState({ ...history.state, [visitKey]: visit }, '')
  try {
    sessionStorage.setItem(visitKey, JSON.stringify(visit))
  } catch { /* 浏览器历史仍可恢复本次列表。 */ }
}

export function readForumVisit(path, account) {
  let visit = history.state?.[visitKey]
  if (!visit && history.state?.restoreForumList) {
    try {
      visit = JSON.parse(sessionStorage.getItem(visitKey))
    } catch { /* 无可恢复的列表状态。 */ }
  }
  return visit?.path === path && visit.account === account ? visit : null
}

export function forumOrigin(router, value) {
  if (typeof value !== 'string' || !value.startsWith('/forum')) return null
  const route = router.resolve(value)
  if (route.name !== 'PortalForum') return null
  const query = {}
  if (typeof route.query.kw === 'string') query.kw = route.query.kw
  if (['mine', 'hot'].includes(route.query.scope)) query.scope = route.query.scope
  return { name: 'PortalForum', query }
}
