// 统一会话：与管理端共用 Cookie Admin-Token（门户/HR/后台/ssoToken 接管/IM WebSocket 同一登录态）。
// 原实现为 localStorage['screen_hr_token']，两前端合并后废弃。
import { getToken, setToken as write, removeToken } from '@/utils/auth'
import axios from 'axios'
import { inApp, supports, cookiesChanged } from '@/screen/shared/native'

export { getToken }

// JWT 载荷只决定客户端刷新时机。权限和有效期始终由服务器复核。
export function deviceSession(token) {
  if (!inApp || !token) return null
  try {
    const payload = token.split('.')[1].replace(/-/g, '+').replace(/_/g, '/')
    const { device, exp } = JSON.parse(atob(payload))
    if (/^[a-f0-9-]{36}$/.test(device) && Number.isSafeInteger(exp)) return { id: device, expires: exp * 1000 }
  } catch { /* 网页和旧客户端 */ }
  return null
}

export function sameDevice(first, second) {
  const session = deviceSession(first)
  return Boolean(session && session.id === deviceSession(second)?.id)
}

export const deviceHeaders = { 'X-LXQ-Client': 'app', 'X-LXQ-Device-Session': 'v1' }

export function deviceRequest(action, session) {
  return axios.post('/auth/device/' + action, null, {
    baseURL: import.meta.env.VITE_SCREEN_BASE_API, timeout: 10000,
    headers: { ...deviceHeaders, 'X-LXQ-Session-Id': session.id }
  })
}

let pending
export async function ensureDeviceAccess(token = getToken(), { force = false, boot = false } = {}) {
  const session = deviceSession(token)
  if (!session || (!force && session.expires > Date.now() + 30 * 60000)) return token
  if (token !== getToken()) throw new Error('登录设备已切换')
  if (pending?.token === token) return pending.promise
  const promise = deviceRequest('renew', session).then(({ data }) => {
    if (token !== getToken()) throw new Error('登录设备已切换')
    if (!sameDevice(token, data?.access_token)) throw new Error('设备续签响应异常')
    setToken(data.access_token, data.expires_in)
    window.dispatchEvent(new Event('yunmenhu:renewed'))
    return data.access_token
  }).catch(error => {
    if (error.response?.status === 401 && token === getToken()) {
      // 启动时路由尚未安装，首个导航会按未登录处理。
      if (boot) {
        clearToken()
        throw error
      }
      return import('./request').then(async ({ handleUnauthorized }) => {
        await handleUnauthorized(token)
        throw error
      })
    }
    throw error
  }).finally(() => {
    if (pending?.promise === promise) pending = null
  })
  pending = { token, promise }
  return promise
}

const appOptions = { path: '/', sameSite: 'Lax', secure: true }

export async function renewToken(token, minutes) {
  if (!inApp || !token || deviceSession(token) || !Number.isSafeInteger(minutes) || minutes < 1 || minutes > 43200) return
  const expires = new Date(Date.now() + minutes * 60000)
  if (!await supports('cookiesChanged') || token !== getToken()) return
  write(token, { ...appOptions, expires })
  cookiesChanged()
}

// expires_in 与 Redis TTL 均为分钟。普通浏览器、缺少可信期限和旧客户端保留会话级 Cookie。
export function setToken(token, minutes) {
  if (!inApp) return write(token)
  if (deviceSession(token)) {
    // 过期的短令牌只能用于定位设备 Cookie，不能直接访问业务接口。
    write(token, { ...appOptions, expires: new Date(Date.now() + 180 * 86400000) })
    cookiesChanged()
    return
  }
  write(token, appOptions)
  if (Number.isSafeInteger(minutes) && minutes > 0 && minutes <= 43200) {
    renewToken(token, minutes)
  } else {
    cookiesChanged()
  }
}

export function clearToken() {
  removeToken()
  cookiesChanged()
}
