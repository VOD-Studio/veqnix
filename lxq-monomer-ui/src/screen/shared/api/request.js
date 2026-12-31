import axios from 'axios'
import { getToken, clearToken, renewToken, deviceSession, ensureDeviceAccess, sameDevice } from './token'

function getRequestToken(config) {
  const headers = config?.headers
  const authorization = typeof headers?.get === 'function'
    ? headers.get('Authorization')
    : headers?.Authorization || headers?.authorization
  return typeof authorization === 'string'
    ? authorization.replace(/^Bearer\s+/i, '').trim()
    : ''
}

// 响应形态约定（与主 UI 的平台接口不同，注意）：
// - resume 模块（/resume/**）：裸 JSON，数组/对象直返
// - 平台服务（/auth、/system）：R 包装 { code, msg, data }
// 两种情况在此统一解包，业务代码拿到的都是可用数据
function unwrap(response) {
  const body = response.data
  if (body && typeof body === 'object' && typeof body.code === 'number') {
    if (body.code === 200) {
      return body.data !== undefined ? body.data : body
    }
    // 会话失效（含 body 带 401 的业务响应）：清理登录态并送回对应登录页
    if (body.code === 401 && !response.config.skipSessionRedirect) {
      handleUnauthorized(getRequestToken(response.config))
    }
    const error = new Error(body.msg || `请求失败（${body.code}）`)
    error.code = body.code
    return Promise.reject(error)
  }
  return body
}

/**
 * 统一登录态失效处理：任一系统退出/服务端会话过期后，本地 token 即失效，
 * 任何接口拿到 401 都清理登录态并把用户送回登录页（HR 区回 HR 登录页，其余回用户登录页），
 * 携带 redirect 参数便于重新登录后回到当前页面。动态 import router 避免模块循环依赖。
 */
let loginRedirect = null

export async function handleUnauthorized(rejectedToken = '', { passwordChanged = false } = {}) {
  // 旧请求可能在用户重新登录后才返回 401，不能误删刚签发的新会话。
  const currentToken = getToken()
  if (passwordChanged && sameDevice(rejectedToken, currentToken)) rejectedToken = currentToken
  if (rejectedToken && currentToken && rejectedToken !== currentToken) return
  clearToken()
  const pending = loginRedirect
  if (pending && !passwordChanged) return pending
  const redirect = redirectToLogin(pending, rejectedToken || currentToken, passwordChanged)
  loginRedirect = redirect
  try {
    await redirect
  } finally {
    if (loginRedirect === redirect) loginRedirect = null
  }
}

async function redirectToLogin(pending, rejectedToken, passwordChanged) {
  try {
    // 当前页改密成功时，等待同期的 WebSocket 失效跳转，再显示成功提示。
    await pending
    const [{ default: router }, { useAuthStore }] = await Promise.all([
      import('@/router'),
      import('@/screen/app/store/auth')
    ])
    const currentToken = getToken()
    if (rejectedToken && currentToken && rejectedToken !== currentToken) return
    const auth = useAuthStore()
    if (auth.token) auth.logout()
    if (passwordChanged) {
      await router.replace({ name: 'UserLogin', query: { passwordChanged: '1' } })
      return
    }
    const current = router.currentRoute.value
    if (current.name === 'UserLogin' || current.name === 'HrLogin') return
    const loginName = current.path.startsWith('/hr') ? 'HrLogin' : 'UserLogin'
    await router.push({ name: loginName, query: { redirect: current.fullPath } })
  } catch { /* 路由跳转失败不阻塞错误传播 */ }
}

function normalizeError(error) {
  if (error.response) {
    const data = error.response.data || {}
    error.message = data.msg || data.message || `请求失败（${error.response.status}）`
  } else if (error.code === 'ECONNABORTED' || error.code === 'ETIMEDOUT') {
    error.message = '请求超时，请稍后重试'
  } else if (error.code === 'ERR_CANCELED') {
    error.message = '请求已取消'
  } else if (!error.message || error.code === 'ERR_NETWORK' || error.message === 'Network Error') {
    error.message = '网络连接异常，请检查网络后重试'
  }
  return Promise.reject(error)
}

/** 匿名实例：候选人门户专用（接口在网关白名单内，不带 token） */
export const anonApi = axios.create({
  baseURL: import.meta.env.VITE_SCREEN_BASE_API,
  timeout: 20000
})
anonApi.interceptors.response.use(unwrap, normalizeError)

/** 鉴权实例：HR 工作台专用（注入平台 JWT；401 清理登录态，由路由守卫送回登录页） */
export const authApi = axios.create({
  baseURL: import.meta.env.VITE_SCREEN_BASE_API,
  timeout: 20000
})
authApi.interceptors.request.use(async (config) => {
  const current = getToken()
  const token = deviceSession(current) ? await ensureDeviceAccess(current) : current
  if (token && token !== getToken()) throw new Error('登录设备已切换')
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})
// 401 需要单独确认设备授权。禁止自动重放可能已执行的业务写操作。
async function sessionFailure(config, error) {
  const token = getRequestToken(config)
  if (deviceSession(token) && token === getToken()) {
    await ensureDeviceAccess(token, { force: true })
  } else if (token) {
    await handleUnauthorized(token)
  }
  return Promise.reject(error)
}

authApi.interceptors.response.use((response) => {
  if (response.data?.code === 401 && deviceSession(getRequestToken(response.config))) {
    return sessionFailure(response.config, Object.assign(new Error(response.data.msg || '请求未授权'), { code: 401 }))
  }
  const minutes = response.headers?.['x-lxq-session-minutes']
  if (minutes && response.data?.code !== 401) {
    renewToken(getRequestToken(response.config), Number(minutes))
  }
  return unwrap(response)
}, (error) => {
  if (error.response?.status === 401) {
    if (error.config?.url === '/auth/device/renew') return normalizeError(error)
    if (deviceSession(getRequestToken(error.config))) return sessionFailure(error.config, error)
    handleUnauthorized(getRequestToken(error.config))
  }
  return normalizeError(error)
})
