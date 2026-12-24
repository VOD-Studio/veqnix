import { Bell, Headset, Timer, User } from '@element-plus/icons-vue'
import { watch } from 'vue'
import { isNavigationFailure, useRoute, useRouter } from 'vue-router'
import { collectMenuItems } from '@/components/HeaderSearch/menuItems'
import auth from '@/plugins/auth'
import usePermissionStore from '@/store/modules/permission'

export const createQueryKey = 'adminCreate'
export const createTriggerId = 'admin-quick-create'

const createActions = {
  user: { label: '新增用户', path: '/admin/system/user', permissions: ['system:user:add'], icon: User },
  notice: { label: '新建公告', path: '/admin/system/notice', permissions: ['system:notice:add'], icon: Bell },
  job: { label: '新建定时任务', path: '/admin/monitor/job', permissions: ['monitor:job:add'], icon: Timer },
  playlist: { label: '添加站点歌单', path: '/admin/forum/music/playlist', permissions: ['music:playlist:add'], icon: Headset }
}

export function availableCreateActions(routes) {
  const paths = new Set([...collectMenuItems(routes).values()].map(item => item.path))
  return Object.entries(createActions)
    .filter(([, action]) => paths.has(action.path) && auth.hasPermiAnd(action.permissions))
    .map(([id, action]) => ({ id, ...action }))
}

export function useAdminCreate(id, open) {
  const route = useRoute()
  const router = useRouter()
  const permissions = usePermissionStore()
  const { path } = createActions[id]

  watch(() => route.path === path && route.query[createQueryKey] === id, async (requested) => {
    if (!requested) return
    const query = { ...route.query, [createQueryKey]: undefined }
    const result = await router.replace({ path, query, hash: route.hash })
    if (isNavigationFailure(result) || route.path !== path) return
    if (!availableCreateActions(permissions.defaultRoutes).some(action => action.id === id)) return
    open(document.getElementById(createTriggerId))
  }, { immediate: true, flush: 'post' })
}
