import { getNormalPath } from '@/utils/lxq'
import { isHttp } from '@/utils/validate'

export function collectMenuItems(routes, basePath = '', parentTitles = [], items = new Map()) {
  for (const route of routes) {
    if (route.hidden) continue
    const external = isHttp(route.path)
    const segment = route.path.startsWith('/') ? route.path : '/' + route.path
    const path = external ? route.path : getNormalPath(basePath + segment)
    const title = route.meta?.title ? [...parentTitles, route.meta.title] : parentTitles
    if (route.meta?.title && !/^noredirect$/i.test(route.redirect)) {
      const key = 'menu:' + (route.query ? JSON.stringify([path, route.query]) : path)
      const staticPath = !external && !/[:?#]/.test(path)
      // Store only fixed menu identifiers in the command history.
      const historyId = staticPath && !route.query ? key : undefined
      items.set(key, { key, historyId, path, title, label: title.join(' / '), icon: route.meta.icon, query: route.query })
    }
    if (route.children?.length) collectMenuItems(route.children, path, title, items)
  }
  return items
}
