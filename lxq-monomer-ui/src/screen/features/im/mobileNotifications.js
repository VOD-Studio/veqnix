import { onBeforeUnmount, onMounted, reactive, watch } from 'vue'
import { useRouter } from 'vue-router'
import { authApi } from '@/screen/shared/api/request'
import { inApp, nativeRequest, supports } from '@/screen/shared/native'
import feedback from '@/utils/feedback'

const endpoint = '/api/im/device/subscription'
const pushEndpoint = '/api/im/device/push'
const previewEndpoint = '/api/im/device/details'
const defaults = { wanted: false, enabled: false, blocked: false, channelBlocked: false, showConflict: false,
  busy: false, error: '', restricted: false, batteryExempt: false,
  preview: false, vendorAvailable: false, vendorEnabled: false, vendorBound: false, backgroundReport: '' }
export const mobileNotifications = reactive({ supported: false, background: false, guide: false, previewSupported: false, ...defaults })
let owner = ''
let serverKey = ''
let revision = 0
let binding = Promise.resolve()
let activeChat = ''
const state = mobileNotifications
const validChat = /^g?[1-9]\d{0,18}$/

// 退出只清理当前会话的订阅。本机按账号记录开关，不保存任何订阅或预览凭据。
const notificationKey = () => `lxq-chat-notifications:${owner}`
const previewKey = () => `${notificationKey()}:preview`

function remembered(key) {
  try { return localStorage.getItem(key) === '1' } catch { return false }
}

function remember(key, enabled) {
  try {
    if (enabled) localStorage.setItem(key, '1')
    else localStorage.removeItem(key)
  } catch {
    state.error = '本机无法保存通知设置，本次更改仅在当前登录期间生效。'
  }
}

function syncReading() {
  if (owner && state.enabled) nativeRequest('chatReading', { owner, chat: activeChat }).catch(() => {})
}

async function register(version) {
  const subscription = await authApi.post(endpoint)
  if (version !== revision) return
  if (subscription?.owner !== owner || !/^[a-f0-9]{64}$/.test(subscription?.grant)) {
    throw new Error('当前服务暂时无法开启消息通知')
  }
  await nativeRequest('chatEnable', { owner, grant: subscription.grant })
  if (version !== revision) return
  // chatEnable 换发订阅时会清除原生预览。续订时只延续仍有效的预览，避免重新开启已撤销的预览。
  const restorePreview = state.enabled ? state.preview : state.wanted && remembered(previewKey())
  if (!state.enabled) remember(notificationKey(), true)
  state.wanted = true
  state.enabled = true
  state.blocked = false
  syncReading()
  serverKey = subscription.pushKey || ''
  if (state.background) await updateVendor(version)
  if (version === revision && state.previewSupported && restorePreview && !state.preview) {
    await setPreview(version, true)
  }
}

function readBackground(status) {
  state.preview = Boolean(state.enabled && state.previewSupported && status.preview === true)
  state.backgroundReport = state.enabled && typeof status.backgroundReport === 'string' ? status.backgroundReport : ''
  state.restricted = Boolean(status.restricted)
  state.batteryExempt = Boolean(status.batteryExempt)
}

export function changePreview() {
  if (!owner || !state.enabled || !state.previewSupported || state.busy) return
  state.error = ''
  return setPreview(++revision, !state.preview)
}

async function setPreview(version, enable) {
  const wasBusy = state.busy
  state.busy = true
  try {
    let token = ''
    if (enable) {
      const result = await authApi.post(previewEndpoint)
      if (version !== revision) return
      if (result?.owner !== owner || typeof result.token !== 'string' || !/^[a-f0-9]{64}$/.test(result.token)) {
        throw new Error('预览凭据无效')
      }
      token = result.token
    }
    await nativeRequest('chatPreview', { owner, token })
    if (version !== revision) return
    state.preview = enable
    remember(previewKey(), enable)
    if (!enable) await authApi.delete(previewEndpoint).catch(() => {
      if (version === revision) state.error = '本机已隐藏消息内容。服务器撤销失败，可联网后关闭新消息通知以撤销订阅。'
    })
  } catch {
    if (version === revision) state.error = '消息预览设置失败，请稍后重试。'
  } finally {
    if (version === revision) state.busy = wasBusy
  }
}

async function updateVendor(version) {
  const status = await nativeRequest('chatStatus', { owner })
  if (version !== revision) return
  readBackground(status)
  state.vendorAvailable = Boolean(serverKey && status.pushKey === serverKey)
  state.vendorEnabled = Boolean(status.pushEnabled)
  state.vendorBound = false
  if (!state.vendorEnabled || !state.vendorAvailable || !status.registration) return
  try {
    binding = binding.catch(() => {}).then(() => {
      if (version === revision) return authApi.post(pushEndpoint, status.registration)
    })
    await binding
    if (version === revision) state.vendorBound = true
  } catch {
    if (version === revision) state.error = '备用推送注册失败，仍使用云门户消息服务。'
  }
}

export async function changeVendor() {
  if (!owner || !state.enabled || state.busy || !(state.vendorAvailable || state.vendorEnabled)) return
  const version = ++revision
  const enabled = !state.vendorEnabled
  state.busy = true
  state.error = ''
  try {
    await nativeRequest('chatVendor', { owner, enabled }, 120000)
    if (version !== revision) return
    if (!enabled) {
      state.vendorEnabled = state.vendorBound = false
      await binding.catch(() => {})
      if (version !== revision) return
      await authApi.delete(pushEndpoint).catch(() => {
        if (version === revision) state.error = '本机已关闭，服务器解绑失败。请联网后关闭新消息通知以撤销订阅。'
      })
    } else await updateVendor(version)
  } catch {
    if (version === revision) state.error = '备用推送设置失败，请稍后重试。'
  } finally {
    if (version === revision) state.busy = false
  }
}

export function backgroundSettings() {
  nativeRequest('chatBackground', { owner }).catch(() => { state.error = '请在系统应用管理中查看云门户的电池设置。' })
}

export function changeNotifications() {
  return setNotifications(!state.wanted)
}

async function setNotifications(enable) {
  if (!owner || state.busy) return
  const version = ++revision
  state.busy = true
  state.error = ''
  try {
    if (!enable) {
      await nativeRequest('chatDisable')
      if (version !== revision) return
      remember(previewKey(), false)
      remember(notificationKey(), false)
      state.wanted = state.blocked = state.showConflict = false
      state.enabled = false
      state.backgroundReport = ''
      state.preview = false
      state.vendorEnabled = state.vendorBound = false
      await authApi.delete(endpoint).catch(() => {
        if (version === revision) state.error = '本机已关闭，服务器订阅将在登录过期时失效。'
      })
    } else {
      const permission = await nativeRequest('chatPermission', { owner }, 120000)
      if (version !== revision) return
      state.blocked = !permission.allowed
      if (permission.allowed) await register(version)
    }
  } catch (error) {
    if (version === revision) state.error = error.message || '设置失败，请重试'
  } finally {
    if (version === revision) state.busy = false
  }
}

export function notificationSettings() {
  nativeRequest('chatSettings', { owner }).catch(() => { state.error = '请在系统设置中打开云门户的通知权限。' })
}

export function messageSettings() {
  state.showConflict = false
  nativeRequest('chatMessageSettings', { owner }).catch(notificationSettings)
}

export function useMobileNotifications(auth, im) {
  if (!inApp) return
  const router = useRouter()
  let disposed = false
  let offered = false
  // 同一次使用期间，即使重新加载页面也不重复打扰。重新登录或权限恢复后重新检查。
  let reminded = ''
  const reminderKey = 'lxq-chat-notifications:reminded'
  try { reminded = sessionStorage.getItem(reminderKey) || '' } catch { /* 仅在当前页面去重 */ }
  function markReminder(account) {
    reminded = account
    try {
      if (account) sessionStorage.setItem(reminderKey, account)
      else sessionStorage.removeItem(reminderKey)
    } catch { /* 仅在当前页面去重 */ }
  }
  function checkConflict() {
    if (!state.wanted || !state.blocked) {
      state.showConflict = false
      if (reminded) markReminder('')
    } else if (reminded !== owner && !document.hidden) {
      state.showConflict = true
      markReminder(owner)
    }
  }
  function onVisible() {
    if (!document.hidden && state.blocked && state.wanted) checkConflict()
  }
  const chatList = () => {
    const { path, query } = router.currentRoute.value
    return path === '/chat' && !query.conversationId && !query.groupId && !query.user && !query.userId && !query.panel && query.view !== 'search' && !im.currentConversation
  }
  async function offerNotifications() {
    if (disposed || offered || !state.guide || !owner || state.busy || state.blocked || !chatList() || document.hidden) return
    offered = true
    const account = owner
    const { accepted } = await nativeRequest('chatGuide', { owner }, 120000).catch(() => ({}))
    if (!accepted || disposed || owner !== account || state.wanted || state.busy) return
    await changeNotifications()
    if (disposed || owner !== account) return
    if (state.blocked) feedback.info('通知未开启，可在「我的 → 消息通知」中重新设置。')
    else if (state.error) feedback.warning(state.error)
  }
  watch(chatList, visible => { if (visible) offerNotifications() }, { flush: 'post' })
  async function openChat() {
    if (!owner || !state.supported) return
    const account = owner
    const { chat } = await nativeRequest('chatTarget', { owner }).catch(() => ({}))
    if (disposed || account !== owner || !validChat.test(chat)) return
    const query = chat.startsWith('g') ? { groupId: chat.slice(1) } : { conversationId: chat }
    await router.push({ path: '/chat', query })
  }
  async function refresh() {
    if (!state.supported || state.busy || disposed) return
    const version = ++revision
    if (!owner) {
      if (!auth.token) await nativeRequest('chatDisable').catch(() => {})
      return
    }
    try {
      const status = await nativeRequest('chatStatus', { owner })
      if (disposed || version !== revision) return
      // 兼容更新前已经开启通知的设备。系统未授权时不自动申请权限。
      const wanted = remembered(notificationKey())
      state.wanted = Boolean(status.enabled || wanted)
      if (status.enabled && !wanted) remember(notificationKey(), true)
      state.enabled = status.enabled && status.allowed
      readBackground(status)
      if (state.preview && !remembered(previewKey())) remember(previewKey(), true)
      state.blocked = !status.allowed && (state.wanted || state.blocked)
      state.channelBlocked = state.blocked && status.channelBlocked === true
      checkConflict()
      if (state.blocked) return
      await openChat()
      if (version !== revision) return
      // 旧订阅已清理时，需先让原生端确认当前账号的权限，再用新会话取凭据。
      if (!state.enabled && state.wanted && status.allowed) return setNotifications(true)
      if (state.enabled) await register(version)
      if (version === revision) offerNotifications()
    } catch {
      if (version === revision) state.error = '消息服务连接暂时不可用，请联网后重试。'
    }
  }
  watch([() => auth.sessionIdentity, () => auth.userInfo?.userId], ([token, id], previous) => {
    revision++
    owner = token && id ? String(id) : ''
    if (reminded && (!token || (previous?.[0] && previous[0] !== token))) markReminder('')
    serverKey = ''
    Object.assign(state, defaults)
    if (state.supported && token && previous?.[0] && previous[0] !== token) nativeRequest('chatDisable').catch(() => {})
    refresh()
  }, { immediate: true })
  watch(() => state.wanted, wanted => { if (!wanted && reminded) markReminder('') })
  watch(() => im.chatVisible && !im.currentHasNewer ? im.currentConversationId : '', id => {
    activeChat = validChat.test(id) ? String(id) : ''
    syncReading()
  }, { immediate: true })
  let pendingRegistration = false
  function pushRegistered() {
    if (state.busy) {
      pendingRegistration = true
      return
    }
    if (owner && state.enabled && !state.busy && state.background) {
      updateVendor(revision).catch(() => {})
    }
  }
  watch(() => state.busy, busy => {
    if (busy || !pendingRegistration) return
    pendingRegistration = false
    if (state.vendorEnabled && !state.vendorBound) pushRegistered()
  })
  onMounted(async () => {
    if (!await supports('chatNotifications') || disposed) return
    state.background = await supports('chatBackground')
    state.guide = await supports('chatGuide')
    state.previewSupported = await supports('chatPreview')
    if (disposed) return
    state.supported = true
    window.addEventListener('yunmenhu:chatOpen', openChat)
    window.addEventListener('yunmenhu:pushRegistered', pushRegistered)
    window.addEventListener('yunmenhu:resume', refresh)
    document.addEventListener('visibilitychange', onVisible)
    refresh()
  })
  onBeforeUnmount(() => {
    disposed = true
    revision++
    activeChat = ''
    syncReading()
    window.removeEventListener('yunmenhu:chatOpen', openChat)
    window.removeEventListener('yunmenhu:pushRegistered', pushRegistered)
    window.removeEventListener('yunmenhu:resume', refresh)
    document.removeEventListener('visibilitychange', onVisible)
  })
}
