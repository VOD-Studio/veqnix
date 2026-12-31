import { createApp } from 'vue'

console.info('[lxq-monomer-ui] build 2026-09-06T18:15 · 门户+后台+HR 单工程')

// 门户和后台路由守卫也使用程序式提示，组件库其余样式随后台加载。
import 'element-plus/theme-chalk/base.css'
import 'element-plus/theme-chalk/el-badge.css'
import 'element-plus/theme-chalk/el-button.css'
import 'element-plus/theme-chalk/el-input.css'
import 'element-plus/theme-chalk/el-loading.css'
import 'element-plus/theme-chalk/el-message-box.css'
import 'element-plus/theme-chalk/el-overlay.css'
import '@/assets/styles/index.scss'

// 门户与 HR 共用的基础样式。门户规则限定在 .screen-scope 和主题选择器内。
import '@/screen/app/styles/tokens.css'
import '@/screen/app/styles/motion.css'
import '@/screen/app/styles/route-transition.css'
import '@/screen/app/styles/base.css'
import '@fortawesome/fontawesome-free/css/all.min.css'
import '@/screen/app/styles/tech-fonts.css'
import '@/screen/app/styles/tech-theme.css'
import '@/screen/app/styles/tech-fx.css'
import '@/screen/app/styles/portal-editorial.css'
import '@/screen/app/styles/portal-motion.css'
import '@/screen/app/styles/porcelain-portal.css'
import '@/screen/app/styles/porcelain-admin.css'
import '@/screen/app/styles/porcelain-theme.css'
import '@/screen/app/styles/porcelain-motion.css'
import '@/screen/app/styles/cloud-theme.css'
import '@/screen/app/styles/cloud-pages.css'
import '@/screen/app/styles/cloud-social.css'
import '@/assets/styles/cloud-ops.css'
import '@/screen/app/styles/yundu-tokens.css'
import '@/screen/app/styles/yundu.css'
import '@/screen/app/styles/yundu-home.css'
import '@/screen/app/styles/yundu-social.css'
import '@/screen/app/styles/yundu-games.css'
import '@/assets/styles/yundu-ops.css'

import App from './App'
import store from './store'
import { useThemeStore } from '@/screen/app/store/theme'
import router from './router'
import directive from './directive'
import { isAdminArea } from './permission'

// 禁用浏览器刷新时的历史滚动位置自动恢复，确保刷新后稳定停留在页面最顶部。
if (typeof window !== 'undefined' && 'scrollRestoration' in window.history) {
  window.history.scrollRestoration = 'manual'
}

const app = createApp(App)
useThemeStore(store)

const usesAdminUi = (path) => isAdminArea(path) || path === '/401' || path === '/redirect' || path.startsWith('/redirect/')
let adminUiReady

function prepareAdminUi() {
  adminUiReady ??= import('./plugins/adminUi').then(({ default: adminUi }) => {
    app.use(adminUi)
  }).catch((error) => {
    adminUiReady = undefined
    throw error
  })
  return adminUiReady
}

// 通过鉴权后，后台通用组件与目标页面的模块并行加载。
router.beforeEach(({ path }) => {
  if (usesAdminUi(path)) prepareAdminUi().catch(() => {})
})
router.beforeResolve(({ path }) => {
  if (usesAdminUi(path)) return prepareAdminUi()
})

import { deviceSession, getToken, ensureDeviceAccess } from '@/screen/shared/api/token'

function mountPortal() {
  app.use(router)
  app.use(store)
  directive(app)
  app.mount('#app')
}

if (deviceSession(getToken())) {
  ensureDeviceAccess(getToken(), { boot: true }).catch(() => {}).then(mountPortal)
} else {
  mountPortal()
}
