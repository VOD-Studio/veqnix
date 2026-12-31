import feedback from '../../utils/feedback.js'

// UA 只用于展示，调用权限由主框架的 AndroidX WebMessageListener 和协议握手决定。
export const inApp = /\bYunmenhuApp\b/.test(globalThis.navigator?.userAgent || '')
export const appVersion = globalThis.navigator?.userAgent?.match(/\bYunmenhuApp\/(\d+\.\d+\.\d+)\b/)?.[1] || ''
const host = inApp && window.top === window && window.Yunmenhu
const pending = new Map()
const operations = {
  chatSave: 'chatSave', mediaFullscreen: 'mediaFullscreen', statusBar: 'statusBar',
  ready: 'ready', theme: 'theme', checkUpdate: 'checkUpdate', cookiesChanged: 'cookiesChanged',
  chatStatus: 'chatNotifications', chatPermission: 'chatNotifications', chatEnable: 'chatNotifications',
  chatDisable: 'chatNotifications', chatReading: 'chatNotifications', chatSettings: 'chatNotifications',
  chatTarget: 'chatNotifications', chatBackground: 'chatBackground', chatVendor: 'chatBackground',
  chatGuide: 'chatGuide', chatMessageSettings: 'chatGuide', chatPreview: 'chatPreview',
  oauthStart: 'oauth', oauthOpen: 'oauth', oauthCancel: 'oauth',
  micStatus: 'microphone', micRequest: 'microphone', micSettings: 'microphone',
  qqShare: 'qqShare', albumResult: 'chatAlbum', albumLimit: 'albumLimit', clipBegin: 'copyImage',
  saveBegin: 'saveFile', saveChunk: 'saveFile', saveEnd: 'saveFile', saveCancel: 'saveFile'
}
let nextId = 0
let handshake
let features = new Set()

// 模块加载即挂接原生消息回调，避免首次 supports() 之前到达的原生事件被丢弃（非 App 下 host 为 falsy，零影响）
if (host && typeof host.postMessage === 'function') {
  host.onmessage = receive
}

function receive({ data }) {
  let message
  try { message = JSON.parse(data) } catch { return }
  if (!message || typeof message.type !== 'string') return
  const { type, id, ok } = message
  const request = pending.get(id)
  if (request && typeof ok === 'boolean' && request.type === type) {
    request.finish(ok ? message : null, message.error)
    return
  }
  if (type === 'statusBar' && features.has('statusBar')) {
    window.dispatchEvent(new CustomEvent('yunmenhu:statusBar', { detail: message }))
  } else if (type === 'back' && features.has('back') && typeof id === 'string') {
    const handled = !window.dispatchEvent(new CustomEvent('yunmenhu:back', { cancelable: true }))
    host.postMessage(JSON.stringify({ type: 'backResult', id, handled }))
  } else if (type === 'resume' || type === 'verifyEmailOpen' || type === 'qqInviteOpen' || (type === 'chatOpen' && features.has('chatNotifications'))
    || (type === 'pushRegistered' && features.has('chatBackground'))
    || (type === 'keyboard' && typeof message.visible === 'boolean')
    || (type === 'oauthCallback' && features.has('oauth'))) {
    window.dispatchEvent(new CustomEvent('yunmenhu:' + type, { detail: message }))
  }
}

function send(type, payload, timeout) {
  const id = String(++nextId)
  return new Promise((resolve, reject) => {
    const timer = window.setTimeout(() => finish(null, '客户端响应超时，请重试'), timeout)
    function finish(reply, error) {
      window.clearTimeout(timer)
      pending.delete(id)
      if (reply) resolve(reply)
      else reject(new Error(typeof error === 'string' ? error : '客户端操作失败'))
    }
    pending.set(id, { type, finish })
    try { host.postMessage(JSON.stringify({ ...payload, type, id })) }
    catch { finish(null, '无法连接客户端') }
  })
}

export async function supports(name) {
  if (!host || typeof host.postMessage !== 'function') return false
  if (!handshake) {
    host.onmessage = receive
    // 冷启动时原生主线程可能忙于加载启动图。仅重试不含业务数据的能力查询。
    handshake = send('hello', {}, 1800).catch(() => send('hello', {}, 5000)).then(info => {
      if (info.protocol === 1 && Array.isArray(info.capabilities)) features = new Set(info.capabilities)
    }).catch(() => { /* 旧客户端仅使用网页能力。 */ })
  }
  await handshake
  return features.has(name)
}

export async function nativeRequest(type, payload = {}, timeoutMs = type === 'qqShare' ? 180000 : 5000) {
  if (!Object.hasOwn(operations, type) || !await supports(operations[type])) {
    throw new Error(`当前客户端不支持此操作，请更新${inApp ? ' veqnix' : '云门户'}`)
  }
  return send(type, payload, timeoutMs)
}

// Android 传入状态栏和挖孔区域合并后的物理像素。旧客户端仍在 WebView 外部留白。
export function mountImmersiveStatusBar() {
  let active = true
  const style = document.documentElement.style
  function update({ topPx }) {
    if (active && Number.isFinite(topPx) && topPx >= 0) {
      style.setProperty('--app-safe-top', `${topPx / window.devicePixelRatio}px`)
    }
  }
  const onChange = event => update(event.detail)
  window.addEventListener('yunmenhu:statusBar', onChange)
  nativeRequest('statusBar', { immersive: true }).then(update).catch(() => {})
  return () => {
    active = false
    window.removeEventListener('yunmenhu:statusBar', onChange)
    style.removeProperty('--app-safe-top')
    nativeRequest('statusBar', { immersive: false }).catch(() => {})
  }
}

// 旧版客户端只能通过 WebView 申请权限，不能用 Permissions API 的 denied 推断系统已拒绝。
export async function appMicrophonePermission(request = false) {
  if (!await supports('microphone')) return null
  let status = await nativeRequest('micStatus')
  if (request && !status.granted) status = await nativeRequest('micRequest', {}, 120000)
  return status.granted ? 'granted' : status.permanentlyDenied ? 'denied' : 'prompt'
}

export function cookiesChanged() {
  if (host) nativeRequest('cookiesChanged').catch(() => {})
}

export async function checkUpdate() {
  try { await nativeRequest('checkUpdate') }
  catch {
    feedback.warning(`当前客户端无法检查更新，请使用系统浏览器访问${inApp ? ' veqnix ' : '云门户'}下载页。`)
  }
}

// 只在门户布局挂载期间设置浏览器主题色，离开时还原其他工作台的状态。
export function mountPortalShell({ skipReady = false, preserveMeta = false } = {}) {
  const root = document.documentElement
  const existing = document.querySelector('meta[name="theme-color"]')
  const meta = existing || document.createElement('meta')
  const previous = meta.content
  if (!existing) {
    meta.name = 'theme-color'
    document.head.append(meta)
  }
  function updateTheme() {
    if (preserveMeta && root.dataset.liquid) return // APP 主题由外层统一同步
    const game = Boolean(root.dataset.gameShell)
    const color = getComputedStyle(root).getPropertyValue(game ? '--game-shell-bg' : '--portal-bg').trim()
    if (!/^#[a-f\d]{6}$/i.test(color)) return
    meta.content = color
    if (host) nativeRequest('theme', { color, dark: game || root.dataset.resolvedAppearance === 'dark' }).catch(() => {})
  }
  const observer = new MutationObserver(updateTheme)
  observer.observe(root, { attributeFilter: ['data-portal-theme', 'data-resolved-appearance', 'data-game-shell', 'data-veqnix-mode'] })
  updateTheme()
  if (host && !skipReady) nativeRequest('ready').catch(() => {})
  return () => {
    observer.disconnect()
    if (preserveMeta) {
      delete root.dataset.gameShell
      return
    }
    if (root.dataset.gameShell) {
      delete root.dataset.gameShell
      updateTheme()
    }
    if (existing) meta.content = previous
    else meta.remove()
  }
}
