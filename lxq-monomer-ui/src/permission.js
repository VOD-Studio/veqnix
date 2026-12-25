import { inApp } from '@/screen/shared/native'
import feedback from '@/utils/feedback'
import router from './router'
import NProgress from 'nprogress'
import 'nprogress/nprogress.css'
import { getToken } from '@/utils/auth'
import { isHttp } from '@/utils/validate'
import { isRelogin } from '@/utils/request'
import useUserStore from '@/store/modules/user'
import useLockStore from '@/store/modules/lock'
import useSettingsStore from '@/store/modules/settings'
import usePermissionStore from '@/store/modules/permission'
import { useAuthStore } from '@/screen/app/store/auth'

NProgress.configure({ showSpinner: false })

export const isAdminArea = (path) => path === '/admin' || path.startsWith('/admin/')

router.beforeEach(async (to) => {
  if (inApp && /^\/(?:admin|hr|download|redirect|401|lock)(?:\/|$)/i.test(to.path)) {
    return { path: '/', replace: true }
  }
  // 管理端继续使用既有 NProgress；门户由 router/index 的 2px token 能量条接管。
  if (isAdminArea(to.path)) NProgress.start()

  // 标题：后台走 settings 动态标题（xx - 云门户）；门户/HR 走「xx · 云门户」
  if (isAdminArea(to.path)) {
    to.meta.title && useSettingsStore().setTitle(to.meta.title)
  } else {
    const brand = inApp ? 'veqnix' : '云门户'
    document.title = to.meta.title ? `${to.meta.title} · ${brand}` : brand
  }

  // Cookie（Admin-Token）与门户侧 auth store 双向同步：门户登录/ssoToken 接管写 cookie、
  // 后台登出清 cookie 都先反映在 cookie 上，这里治疗 screen store（含 IM 连接的 watch 触发）
  const auth = useAuthStore()
  const cookieToken = getToken()
  if (cookieToken !== auth.token) {
    if (cookieToken) {
      auth.setToken(cookieToken)
    } else if (auth.token) {
      auth.logout()
    }
  }

  if (cookieToken) {
    if (to.path === '/login') {
      // 已登录访问登录页 → 回门户首页
      NProgress.done()
      return { path: '/' }
    }
    // 门户侧用户信息懒加载（供页面权限判断；失败不阻塞）
    if (auth.isLoggedIn && !auth.userInfo) {
      try { await auth.fetchUser() } catch { /* 页面内按无权限兜底 */ }
    }
    if (isAdminArea(to.path)) {
      const lock = useLockStore()
      if (lock.isLock && to.path !== '/lock') {
        NProgress.done()
        return { path: '/lock' }
      }
      if (!lock.isLock && to.path === '/lock') {
        NProgress.done()
        return { path: '/admin/index' }
      }
      const user = useUserStore()
      const permission = usePermissionStore()
      if (user.roles.length === 0 || permission.routes.length === 0) {
        if (user.roles.length === 0) {
          isRelogin.show = true
          try {
            await user.getInfo()
          } catch (err) {
            await user.logOut().catch(() => auth.logout())
            feedback.error(err)
            return { path: '/login', query: { redirect: to.fullPath } }
          } finally {
            isRelogin.show = false
          }
        }
        // 根据roles权限生成可访问的路由（顶级菜单路径已注入 /admin 前缀）
        const accessRoutes = await permission.generateRoutes()
        accessRoutes.forEach(route => {
          if (!isHttp(route.path)) {
            router.addRoute(route)
          }
        })
        // 重新导航到目标路由，确保动态路由已注册
        return { ...to, replace: true }
      }
    }
    return true
  }

  // ===== 无 token =====
  if (isAdminArea(to.path)) {
    // 后台整区需登录：回门户登录页并带 redirect（query 对象自动编码）
    NProgress.done()
    return { path: '/login', query: { redirect: to.fullPath } }
  }
  if (to.meta.requiresAuth) {
    // 门户/HR 受保护页：HR 区回 HR 登录页，其余回用户登录页
    NProgress.done()
    const loginName = to.path.startsWith('/hr') ? 'HrLogin' : 'UserLogin'
    return { name: loginName, query: { redirect: to.fullPath } }
  }
  return true
})

router.afterEach(() => {
  NProgress.done()
})

router.onError(() => NProgress.done())
