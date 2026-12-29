const visitKey = 'lxq-forum-list-visit'
let snapshot
let expiry

// 只在内存中保留最近一次离开的列表，避免把帖子内容写进浏览器历史。
export function cacheForumList(visit, posts, hasMore) {
  clearTimeout(expiry)
  snapshot = { key: JSON.stringify(visit), posts, hasMore }
  expiry = setTimeout(() => { snapshot = null }, 120000)
}

export function takeForumList(visit) {
  const hit = snapshot
  snapshot = null
  return hit?.key === JSON.stringify(visit) ? hit : null
}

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
