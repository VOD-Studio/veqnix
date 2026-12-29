import { createWebHistory, createRouter } from 'vue-router'
/* 门户布局（screen 切片） */
import { inviteUser } from '@/screen/features/im/qqInvite'
import { inApp } from '@/screen/shared/native'
import { isLegacyAppRouteName } from '@/screen/veqnix/legacyRoutes'
import { gameRoutes } from '@/screen/features/game/gameRegistry'
import { installViewTransitions } from '@/screen/shared/motion/viewTransition'
import { installPortalRouteProgress } from '@/screen/shared/utils/portalRouteProgress'
import { setToken, setExpiresIn } from '@/utils/auth'

export const Layout = () => import('@/layout/index.vue')

// App 内由 VeqnixAppShell 承接的路由使用空占位组件，防止 vue-router 导航时下载从不渲染的旧页面分包；
// 交还给旧实现的路由（LEGACY_APP_ROUTES）与非 App 端保持原懒加载不变。
const VxRouteStub = { name: 'VxRouteStub', render: () => null }
const PortalLayout = inApp
  ? () => import('@/screen/app/layouts/AppSiteLayout.vue')
  : () => import('@/screen/app/layouts/SiteLayout.vue')

function adaptPortalRoutes(routes) {
  if (!inApp) return routes
  return routes.map((r) => {
    if (!r.component || isLegacyAppRouteName(r.name)) return r
    return { ...r, component: VxRouteStub }
  })
}

/**
 * lxq-monomer-ui 统一路由（由 lxq-cloud-ui 管理端与 lxq-cloud-screen-ui 门户合并）：
 *
 * - `/`        云门户（SiteLayout）：发现页/机会刊/投递/进度匿名可用；登录/注册/找回密码在门户内
 *              （原管理端 /login、/register 路由与页面删除，由门户 UserLogin/UserRegister 承接，
 *               LoginForm 原生支持 ?redirect= 回跳）
 * - `/hr/**`   HR 工作台（HrLayout，screen 切片）
 * - `/admin/**` 后台管理（Layout + sys_menu 动态菜单）：动态菜单顶级路径在
 *              store/modules/permission.js 统一注入 /admin 前缀；本文件的常量路由与
 *              dynamicRoutes（hidden 详情页）直接写 /admin 前缀
 * - `/lock`、`/redirect`、`/401`、404 兜底为全局隐藏路由
 *
 * Note: 路由配置项（hidden/alwaysShow/redirect/name/query/roles/permissions/meta）语义同框架
 */

// 公共路由
export const constantRoutes = [
  {
    path: '/app/verify-email', hidden: true,
    redirect: () => ({ path: '/me', query: { tab: 'security', method: 'email' }, hash: '' })
  },
  {
    path: '/app/qq-invite', name: 'PortalQqInvite', hidden: true,
    meta: { title: '好友邀请' },
    component: () => import('@/screen/features/im/QqInviteLanding.vue'),
    beforeEnter(to) {
      const user = inviteUser(to.query.user)
      if (!user) return { path: '/', replace: true }
      if (inApp || !/Android/i.test(navigator.userAgent)) return { path: '/chat', query: { user }, replace: true }
    }
  },
  // ===== 云门户（screen 切片，登录后默认落地） =====
  {
    path: '/',
    component: PortalLayout,
    hidden: true,   // 门户路由不进后台侧栏（后台侧栏数据源含 constantRoutes）
    children: adaptPortalRoutes([
      { path: '', name: 'Home', component: () => import('@/screen/pages/candidate/HomePage.vue'), meta: { title: '发现' } },
      { path: 'download', name: 'PortalDownload', component: () => import('@/screen/pages/PortalDownload.vue'), meta: { title: '下载云门户' } },
      { path: 'jobs', name: 'PositionList', component: () => import('@/screen/pages/candidate/PositionList.vue'), meta: { title: '机会刊' } },
      { path: 'job/:id', name: 'JobDetail', component: () => import('@/screen/pages/candidate/JobDetail.vue'), meta: { title: '职位详情' } },
      { path: 'apply/success/:flowId', name: 'ApplySuccess', component: () => import('@/screen/pages/candidate/ApplySuccess.vue'), meta: { title: '投递成功' } },
      { path: 'flow/:flowId', name: 'ScreeningFlow', component: () => import('@/screen/pages/candidate/ScreeningFlow.vue'), meta: { title: '筛选进度' } },
      { path: 'progress', name: 'ProgressQuery', component: () => import('@/screen/pages/candidate/ProgressQuery.vue'), meta: { title: '进度查询' } },
      { path: 'login', name: 'UserLogin', component: () => import('@/screen/pages/UserLogin.vue'), meta: { title: '用户登录' } },
      { path: 'register', name: 'UserRegister', component: () => import('@/screen/pages/UserRegister.vue'), meta: { title: '注册账号' } },
      { path: 'forgot-password', name: 'ForgotPassword', component: () => import('@/screen/pages/ForgotPassword.vue'), meta: { title: '找回密码' } },
      { path: 'social/callback', name: 'SocialCallback', component: () => import('@/screen/pages/SocialCallback.vue'), meta: { title: '完成授权登录' } },
      { path: 'wechat/callback', redirect: { name: 'UserLogin', query: {}, hash: '' } },
      { path: 'wechat/bind', redirect: { name: 'UserLogin', query: {}, hash: '' } },
      { path: 'bind-email', redirect: { name: 'UserCenter', query: { tab: 'security', method: 'email' }, hash: '' } },
      { path: 'me', name: 'UserCenter', component: () => import('@/screen/pages/UserCenter.vue'), meta: { title: '个人空间', requiresAuth: true } },
      { path: 'my-resumes', name: 'MyResumes', component: () => import('@/screen/pages/MyResumes.vue'), meta: { title: '我的简历', requiresAuth: true } },
      { path: 'assistant', name: 'AiAssistant', component: () => import('@/screen/pages/AiAssistant.vue'), meta: { title: '智能助手', requiresAuth: true } },
      { path: 'subscribe', name: 'Subscribe', component: () => import('@/screen/pages/SubscribePage.vue'), meta: { title: '生活订阅', requiresAuth: true } },
      // 路由名带 Portal 前缀：后台动态菜单 name 由菜单 path 首字母大写生成（如 ai/chat → Chat），
      // 撞名会移除门户同名路由记录导致 /chat 直接 404——门户路由名必须避开后台命名空间
      {
        path: 'chat', name: 'PortalChat', meta: { title: '聊天', requiresAuth: true },
        component: () => Promise.all([
          import('@/screen/pages/ChatRoute.vue'),
          import('@/screen/features/im/ChatWorkspace.vue')
        ]).then(([outlet]) => outlet)
      },
      // 门户论坛：游客可浏览，发帖/评论按钮按登录态引导，不加 requiresAuth
      { path: 'forum', name: 'PortalForum', component: () => import('@/screen/pages/forum/ForumListPage.vue'), meta: { title: '门户论坛' } },
      // 聊天头像进入的个人动态时间线：资料/好友备注属于登录用户私有视角
      { path: 'moments/:userId', name: 'PortalUserMoments', component: () => import('@/screen/pages/UserMomentsPage.vue'), meta: { title: '个人动态', requiresAuth: true } },
      { path: 'forum/:id', name: 'PortalForumDetail', component: () => import('@/screen/pages/forum/PostDetailPage.vue'), meta: { title: '帖子详情' } },
      // 门户云音乐（2026-10-28）：搜索/发现/我的；播放统一进 SiteLayout 的全局 kite-player
      { path: 'music', name: 'PortalMusic', component: () => import('@/screen/pages/music/MusicPage.vue'), meta: { title: '云音乐', requiresAuth: true } },
      // 门户游戏中心（2026-09-14 五子棋）：路由段由 gameRegistry 驱动，新增游戏无需改本文件
      ...gameRoutes
    ])
  },
  // ===== 简历公开分享页（匿名可访，支持密码保护） =====
  {
    path: '/resume/share/:token',
    name: 'ResumeShare',
    hidden: true,
    component: () => import('@/screen/pages/ResumeSharePage.vue'),
    meta: { title: '简历分享' }
  },
  // ===== HR 工作台（screen 切片） =====
  { path: '/hr/login', name: 'HrLogin', hidden: true, component: () => import('@/screen/pages/hr/HrLogin.vue'), meta: { title: '招聘工作台登录' } },
  {
    path: '/hr',
    component: () => import('@/screen/app/layouts/HrLayout.vue'),
    hidden: true,
    meta: { requiresAuth: true },
    children: [
      { path: '', name: 'Workbench', component: () => import('@/screen/pages/hr/WorkbenchPage.vue'), meta: { title: '工作台', requiresAuth: true } },
      { path: 'positions', name: 'PositionManage', component: () => import('@/screen/pages/hr/PositionManage.vue'), meta: { title: '职位管理', requiresAuth: true } },
      { path: 'rules', name: 'RuleManage', component: () => import('@/screen/pages/hr/RuleManage.vue'), meta: { title: '筛选规则', requiresAuth: true } },
      { path: 'candidates', name: 'CandidateManage', component: () => import('@/screen/pages/hr/CandidateManage.vue'), meta: { title: '候选人故事库', requiresAuth: true } },
      { path: 'flow/:id', name: 'FlowResult', component: () => import('@/screen/pages/hr/FlowResult.vue'), meta: { title: '候选人档案', requiresAuth: true } }
    ]
  },
  // ===== 后台管理（原管理端常量路由改挂 /admin） =====
  {
    path: '/admin',
    component: Layout,
    redirect: '/admin/index',
    children: [
      {
        path: 'index',
        component: () => import('@/views/index'),
        name: 'Index',
        meta: { title: '概览', icon: 'dashboard', affix: true }
      }
    ]
  },
  {
    path: '/admin/user',
    component: Layout,
    hidden: true,
    redirect: 'noredirect',
    children: [
      {
        path: 'profile/:activeTab?',
        component: () => import('@/views/system/user/profile/index'),
        name: 'Profile',
        meta: { title: '个人中心', icon: 'user' }
      }
    ]
  },
  // 简历看板详情（提交记录/IP 管理「查看详情」跳转目标，?flowId= 进详情模式）。
  // 固定注册为常量隐藏路由：动态菜单路径随菜单树挂载位置漂移（2026-09-09 简历筛选
  // 移入"门户管理"后真实菜单路由为 /admin/forum/resume/board，硬编码跳转 404），
  // 这里提供不随菜单树变化的稳定入口；页面数据接口本身在匿名白名单（/resume/api/flow/**）。
  {
    path: '/admin/resume/board',
    component: Layout,
    hidden: true,
    children: [
      {
        path: '',
        component: () => import('@/views/resume/index'),
        name: 'ResumeBoard',
        meta: { title: '候选人看板', activeMenu: '/admin/forum/resume/manage/records' }
      }
    ]
  },
  // ===== 全局隐藏路由 =====
  {
    path: '/redirect',
    component: Layout,
    hidden: true,
    children: [
      {
        path: '/redirect/:path(.*)',
        component: () => import('@/views/redirect/index.vue')
      }
    ]
  },
  {
    path: '/lock',
    component: () => import('@/views/lock'),
    hidden: true,
    meta: { title: '锁定屏幕' }
  },
  {
    path: '/401',
    component: () => import('@/views/error/401'),
    hidden: true
  },
  // 旧门户部署路径（/screen/...）书签兼容 → 根路径
  { path: '/screen', hidden: true, redirect: '/' },
  { path: '/screen/:rest(.*)', hidden: true, redirect: to => ({ path: '/' + String(to.params.rest || '') }) },
  {
    path: "/:pathMatch(.*)*",
    component: () => import('@/views/error/404'),
    hidden: true
  }
]

// 动态路由，基于用户权限动态去加载（hidden 详情页；顶级 path 与 activeMenu 均带 /admin 前缀）
export const dynamicRoutes = [
  {
    path: '/admin/system/user-auth',
    component: Layout,
    hidden: true,
    permissions: ['system:user:edit', 'system:user:query'],
    children: [
      {
        path: 'role/:userId(\\d+)',
        component: () => import('@/views/system/user/authRole'),
        name: 'AuthRole',
        meta: { title: '分配角色', activeMenu: '/admin/system/user' }
      }
    ]
  },
  {
    path: '/admin/system/role-auth',
    component: Layout,
    hidden: true,
    permissions: ['system:role:edit', 'system:role:list'],
    children: [
      {
        path: 'user/:roleId(\\d+)',
        component: () => import('@/views/system/role/authUser'),
        name: 'AuthUser',
        meta: { title: '分配用户', activeMenu: '/admin/system/role' }
      }
    ]
  },
  {
    path: '/admin/system/dict-data',
    component: Layout,
    hidden: true,
    permissions: ['system:dict:list'],
    children: [
      {
        path: 'index/:dictId(\\d+)',
        component: () => import('@/views/system/dict/data'),
        name: 'Data',
        meta: { title: '字典数据', activeMenu: '/admin/system/dict' }
      }
    ]
  },
  {
    path: '/admin/monitor/job-log',
    component: Layout,
    hidden: true,
    permissions: ['monitor:job:list'],
    children: [
      {
        path: 'index/:jobId(\\d+)',
        component: () => import('@/views/monitor/job/log'),
        name: 'JobLog',
        meta: { title: '调度日志', activeMenu: '/admin/monitor/job' }
      }
    ]
  },
  {
    path: '/admin/tool/gen-edit',
    component: Layout,
    hidden: true,
    permissions: ['tool:gen:edit', 'tool:gen:query'],
    children: [
      {
        path: 'index/:tableId(\\d+)',
        component: () => import('@/views/tool/gen/editTable'),
        name: 'GenEdit',
        meta: { title: '修改生成配置', activeMenu: '/admin/tool/gen' }
      }
    ]
  }
]

// 旧门户 SSO 链接在路由读取初始 URL 之前处理，保留回跳等其他参数。
const ssoToken = window.location.search.match(/[?&]ssoToken=([^&]*)/)
if (ssoToken) {
  const url = new URL(window.location.href)
  url.searchParams.delete('ssoToken')
  window.history.replaceState(window.history.state, '', url)
  let token
  try {
    token = decodeURIComponent(ssoToken[1])
  } catch { /* 忽略编码损坏的旧链接。 */ }
  if (token && !inApp && !/^\/app\/qq-invite\/?$/i.test(url.pathname)) {
    setToken(token)
    setExpiresIn(720)
  }
}

const router = createRouter({
  history: createWebHistory(),
  routes: constantRoutes,
  // 页面跳转回顶；门户页内锚点平滑滚动（#services）；首页刷新强制锁定最顶部
  scrollBehavior(to, from, savedPosition) {
    // 聊天页更换会话只更新查询参数，消息区自行定位，保持外层页面原位。
    if (!savedPosition && to.name === 'PortalChat' && from.name === to.name && to.hash === from.hash) return false
    if (to.hash) {
      const reduce = window.matchMedia('(prefers-reduced-motion: reduce)').matches
      const smooth = to.path === from.path && !reduce
      return { el: to.hash, top: 72, behavior: smooth ? 'smooth' : 'instant' }
    }
    if (to.path === '/' || to.name === 'Home') {
      return { top: 0, left: 0 }
    }
    if (savedPosition) {
      return savedPosition
    }
    return { top: 0, left: 0 }
  },
})

// 门户路由使用自有 token 化能量条；/admin 保留原管理端 NProgress，不挂本节点。
installPortalRouteProgress(router)
// App 内由 VeqnixAppShell 提供轻量转场，不启用旧视图快照转场
if (!inApp) installViewTransitions(router)

if (inApp) {
  window.addEventListener('yunmenhu:verifyEmailOpen', () => {
    router.push({ path: '/me', query: { tab: 'security', method: 'email' } })
  })
  window.addEventListener('yunmenhu:qqInviteOpen', event => {
    const user = inviteUser(event.detail?.user)
    if (user) router.push({ path: '/chat', query: { userId: user } })
  })
}

export default router
