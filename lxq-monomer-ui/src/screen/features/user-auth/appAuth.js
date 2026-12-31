import { onBeforeUnmount, ref, watch } from 'vue'
import { useAuthStore } from '@/screen/app/store/auth'
import { beginAppAuthorization, exchangeAppAuthorization, revokeSession } from '@/screen/entities/auth/api'
import { nativeRequest, supports } from '@/screen/shared/native'
import { getToken, sameDevice } from '@/screen/shared/api/token'
import { startProfileGuide } from './profileGuide'

const hex = /^[a-f0-9]{64}$/
const proof = /^[A-Za-z0-9_-]{43}$/
const errors = {
  unsupported: '当前客户端无法进行系统授权，请升级云门户。',
  expired: '授权已过期，请重新发起。',
  cancelled: '你已取消授权，可以重新尝试。',
  unbound: '当前手机 QQ 尚未绑定已有账号。曾在网页绑定过，请用同一个 QQ 选择「QQ 网页登录」。也可用账号密码登录后在「账户安全」中绑定。',
  registerDisabled: '当前暂未开放新用户注册，请使用已有账号登录后在「账户安全」中绑定 QQ。',
  conflict: 'QQ 绑定信息不一致，请用原登录方式进入账户安全核对。',
  qqFailed: '手机 QQ 授权暂不可用，应用审核中或 QQ 版本不支持时，请使用 QQ 网页登录。',
  failed: '授权未完成，请重新尝试。'
}

export async function completeSocialLogin(auth, router, data, session) {
  if (!data?.access_token) throw new Error(errors.failed)
  auth.setToken(data.access_token, data.expires_in)
  try { await auth.fetchUser() } catch { /* 离线时保留已有会话，明确失效由拦截器处理。 */ }
  if (auth.token !== data.access_token || getToken() !== data.access_token) return
  const redirect = data.redirect ?? session.redirect
  if (data.firstLogin) {
    const name = session.providerName || ({ qq: 'QQ', qqandroid: 'QQ', google: 'Google' })[session.provider]
    startProfileGuide(data.userId ?? auth.userInfo?.userId, name)
    // 新账号保留完善资料引导，收到邀请时先进入对应私聊。
    if (typeof redirect !== 'string' || !/^\/chat\?user=[1-9]\d*$/.test(redirect)) {
      await router.replace('/')
      return
    }
  }
  const safe = typeof redirect === 'string' && /^\/(?![/\\])/.test(redirect)
    && !redirect.includes('\\') && !/^\/(?:social|wechat|app\/oauth)(?:\/|$)/.test(redirect)
  await router.replace(safe ? redirect : '/')
}

// 交接材料只留在本次操作的内存中。离开页面、换号或取消后，迟到的消息和 HTTP 结果一律忽略。
export function useAppAuthorization() {
  const auth = useAuthStore()
  const waiting = ref(false)
  let active
  function cancel() {
    if (!active) return
    active.reject(new Error(errors.cancelled))
    active = null
    waiting.value = false
    nativeRequest('oauthCancel').catch(() => {})
  }
  watch(() => auth.sessionIdentity, cancel, { flush: 'sync' })
  onBeforeUnmount(cancel)

  async function authorize(provider, mode, body) {
    if (active || !['qq', 'qqandroid', 'google'].includes(provider)) throw new Error(errors.failed)
    const original = getToken()
    if (mode === 'bind' ? !original || original !== auth.token : original) throw new Error(errors.failed)
    let rejectPending
    const abort = new Promise((_, reject) => { rejectPending = reject })
    const current = { reject: rejectPending }
    active = current
    waiting.value = true
    function ensureActive(result) {
      if (active === current && (original === getToken() || sameDevice(original, getToken()))) return
      if (mode === 'login' && result?.access_token && result.access_token !== getToken()) {
        revokeSession(result.access_token).catch(() => {})
      }
      throw new Error(errors.cancelled)
    }
    let listener
    const timeout = window.setTimeout(() => current.reject(new Error(errors.expired)), 7 * 60000)
    async function run() {
      if (!await supports('oauth')) throw new Error(errors.unsupported)
      ensureActive()
      const { challenge } = await nativeRequest('oauthStart', { mode, provider })
      ensureActive()
      if (!proof.test(challenge)) throw new Error(errors.failed)
      const request = beginAppAuthorization(mode, { ...body, provider, challenge })
      body = null
      const { transaction, appId } = await request
      ensureActive()
      if (!hex.test(transaction)) throw new Error(errors.failed)
      const nativeQq = provider === 'qqandroid'
      if (nativeQq && !/^\d{5,20}$/.test(appId)) throw new Error(errors.qqFailed)
      const callback = new Promise(resolve => {
        listener = ({ detail }) => {
          if (detail?.transaction !== transaction || detail.mode !== mode || detail.provider !== provider) return
          window.removeEventListener('yunmenhu:oauthCallback', listener)
          if (nativeQq && detail.error) {
            current.reject(new Error(detail.error === 'cancelled' ? errors.cancelled : errors.qqFailed))
          } else if (typeof detail.code === 'string' && hex.test(detail.code)
            && typeof detail.verifier === 'string' && proof.test(detail.verifier)) {
            resolve({ code: detail.code, verifier: detail.verifier })
          } else {
            current.reject(new Error(nativeQq ? errors.qqFailed : errors.failed))
          }
        }
        window.addEventListener('yunmenhu:oauthCallback', listener)
      })
      await nativeRequest('oauthOpen', nativeQq ? { transaction, appId } : { transaction })
      const receipt = await callback
      ensureActive()
      const data = await exchangeAppAuthorization(mode, { ...receipt, transaction, provider })
      ensureActive(data)
      if (data?.error) throw new Error(errors[data.error] || errors.failed)
      return data
    }
    try {
      return await Promise.race([run(), abort])
    } catch (error) {
      if (active === current) nativeRequest('oauthCancel').catch(() => {})
      if (Object.values(errors).includes(error?.message)) throw error
      if (/注册/.test(String(error?.message || ''))) throw new Error(errors.registerDisabled)
      if (provider === 'qqandroid') throw new Error(errors.qqFailed)
      // 不展示网关、SDK 或第三方可能回显的 URL、凭证和诊断细节。
      throw new Error(mode === 'bind' ? '绑定未完成，请核对当前账号及密码后重新授权。' : errors.failed)
    } finally {
      if (active === current) {
        active = null
        waiting.value = false
      }
      window.clearTimeout(timeout)
      window.removeEventListener('yunmenhu:oauthCallback', listener)
    }
  }
  return { authorize, waiting, cancel }
}
