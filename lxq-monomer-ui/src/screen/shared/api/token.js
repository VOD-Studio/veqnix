// 统一会话：与管理端共用 Cookie Admin-Token（门户/HR/后台/ssoToken 接管/IM WebSocket 同一登录态）。
// 原实现为 localStorage['screen_hr_token']，两前端合并后废弃。
import { getToken, setToken as write, removeToken } from '@/utils/auth'
import { inApp, supports, cookiesChanged } from '@/screen/shared/native'

export { getToken }

const appOptions = { path: '/', sameSite: 'Lax', secure: true }

export async function renewToken(token, minutes) {
  if (!inApp || !token || !Number.isSafeInteger(minutes) || minutes < 1 || minutes > 720) return
  const expires = new Date(Date.now() + minutes * 60000)
  if (!await supports('cookiesChanged') || token !== getToken()) return
  write(token, { ...appOptions, expires })
  cookiesChanged()
}

// expires_in 与 Redis TTL 均为分钟。普通浏览器、缺少可信期限和旧客户端保留会话级 Cookie。
export function setToken(token, minutes) {
  if (!inApp) return write(token)
  write(token, appOptions)
  if (Number.isSafeInteger(minutes) && minutes > 0 && minutes <= 720) {
    renewToken(token, minutes)
  } else {
    cookiesChanged()
  }
}

export function clearToken() {
  removeToken()
  cookiesChanged()
}
