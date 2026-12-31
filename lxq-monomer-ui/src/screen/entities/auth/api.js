import { anonApi, authApi } from '@/screen/shared/api/request'
import { inApp, supports } from '@/screen/shared/native'
import { getToken, deviceSession, deviceHeaders, deviceRequest } from '@/screen/shared/api/token'

async function signIn(url, body) {
  const device = inApp && await supports('cookiesChanged')
  return anonApi.post(url, body, { skipSessionRedirect: true, ...(device && { headers: deviceHeaders }) })
}

// 平台认证（/auth 走匿名实例：登录本身不需要 token）
// 图形验证码已启用（security.captcha.enabled）：登录需携带 /code 下发的 code/uuid

/** 登录 → { access_token, expires_in }（code/uuid 为图形验证码；后端关闭验证码时可不传）
 *  username 兼容邮箱：含 @ 且合法时后端自动按邮箱分流（邮箱须已验证） */
export const login = (username, password, code, uuid) =>
  // 匿名密码校验失败只反馈给原表单，迟到的 401 不能注销后续签发的会话。
  signIn('/auth/login', { username, password, code, uuid })

/** 图形验证码 → { captchaEnabled, uuid, img }（img 为裸 base64，展示需自拼 data:image/jpeg;base64 前缀） */
export const getCaptcha = () => anonApi.get('/code')

/** 登出（使服务端 token 失效） */
export const logout = () => revokeSession(getToken())
export function revokeSession(token) {
  const session = deviceSession(token)
  if (session) {
    // 旧访问令牌可能已过期，设备凭据也可能未落盘。两条撤销路径分别可用。
    return Promise.allSettled([
      deviceRequest('revoke', session),
      anonApi.delete('/auth/logout', { headers: { Authorization: 'Bearer ' + token }, skipSessionRedirect: true })
    ])
  }
  return token ? anonApi.delete('/auth/logout', {
    headers: { Authorization: 'Bearer ' + token }, skipSessionRedirect: true
  }) : Promise.resolve()
}

export const sendEmailCode = (email, scene) =>
  anonApi.post('/auth/email/code', { email, scene })

export const register = (payload) => anonApi.post('/auth/register', payload)

/** 注册字段防重复预检：{ username?/email?/phone? } → { 字段: true可用/false已占用 } */
export const checkRegisterAvailability = (payload) => anonApi.post('/auth/register/availability', payload)

export const resetPassword = (payload) => anonApi.post('/auth/password/reset', payload)

// 授权流程有独立的 HttpOnly Cookie，过期时在回调页提示重试。
const socialRequest = { skipSessionRedirect: true }
export const getSocialProviders = () => anonApi.get('/auth/social/providers', socialRequest)
export const socialStartUrl = (provider, redirect) =>
  anonApi.getUri({ url: '/auth/social/' + encodeURIComponent(provider) + '/start', params: { redirect } })
export const getSocialSession = () => anonApi.get('/auth/social/session', socialRequest)
export const exchangeSocialSession = () => signIn('/auth/social/exchange', {})

// 绑定的发起和兑换均需当前会话，登录接口仅接受一次性材料。
export const beginAppAuthorization = (mode, body) => mode === 'bind'
  ? authApi.post('/auth/social/app/bind', body)
  : anonApi.post('/auth/social/app/login', body, socialRequest)
export const exchangeAppAuthorization = (mode, body) => mode === 'bind'
  ? authApi.post('/auth/social/app/bind/exchange', body)
  : signIn('/auth/social/app/login/exchange', body)

// ===== 微信登录/绑定（匿名链路走 anonApi；登录态管理走 authApi） =====

/** 微信登录开关 → { websiteEnabled, oaEnabled }（前端据此显隐微信入口） */
export const getWechatStatus = () => anonApi.get('/auth/wechat/status')

/** 微信登录授权地址 → { url }（整页跳转，state 已存后端 Redis 5 分钟一次性；
 *  redirect 为登录后回跳路径，随 state 存后端——微信不透传授权 URL 上的额外参数） */
export const getWechatLoginUrl = (platform = 'WEBSITE', redirect = '') =>
  anonApi.get('/auth/wechat/login-url', { params: { platform, redirect } })

/** 一次性登录票据换 token → { access_token, expires_in } */
export const exchangeWechatTicket = (ticket) =>
  signIn('/auth/wechat/ticket', { ticket })

/** 绑定票据预览微信身份 → { nickname, avatar }（只读不消费） */
export const getWechatTicketInfo = (ticket) =>
  anonApi.get('/auth/wechat/ticket-info', { params: { ticket } })

/** 完成微信绑定（EXISTING 老账号+密码 / NEW 新邮箱+验证码），成功即登录返回 token */
export const wechatBind = (payload) => signIn('/auth/wechat/bind', payload)

/** 我的微信绑定列表（登录态） */
export const fetchWechatBindings = () => authApi.get('/auth/wechat/binding')

/** 已登录绑定微信：取授权地址（state 关联当前用户）→ { url } */
export const getWechatBindUrl = (platform = 'WEBSITE') =>
  authApi.get('/auth/wechat/bind-url', { params: { platform } })

/** 解绑微信（登录态；body 携带密码或邮箱验证码完成身份验证） */
export const unbindWechat = (payload) => authApi.delete('/auth/wechat/unbind', { data: payload })

/** 为无密码账号（微信建号）设置登录密码（登录态） */
export const setPassword = (payload) => authApi.post('/auth/password/set', payload)
