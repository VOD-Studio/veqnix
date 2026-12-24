import assert from 'node:assert/strict'
import { test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'

test('多标签修改麦克风不覆盖通知隐私，读写受限和撤销时不泄露消息', { timeout: 60_000 }, async t => {
  const { browser, server, baseUrl } = await startBrowserTestServer('chat-privacy', {
    channel: process.env.LXQ_BROWSER_CHANNEL || 'msedge'
  })
  t.after(async () => {
    await browser.close()
    await server.close()
  })
  const context = await browser.newContext()
  await context.route('**/privacy.html', route => route.fulfill({ contentType: 'text/html', body: '<title>门户</title>' }))
  const a = await context.newPage()
  const b = await context.newPage()
  for (const page of [a, b]) {
    await page.goto(baseUrl + '/privacy.html')
    await page.evaluate(async () => {
      const { default: pinia } = await import('/src/store/index.js')
      const { useSitePreferencesStore, SITE_PREFERENCES_KEY } = await import('/src/screen/app/store/sitePreferences.js')
      window.prefs = useSitePreferencesStore(pinia)
      window.prefKey = SITE_PREFERENCES_KEY
    })
  }
  await a.evaluate(() => prefs.setDesktopNotifyDetailMode('hidden'))
  await b.waitForFunction(() => prefs.desktopNotifyDetailMode === 'hidden')
  await b.evaluate(() => {
    prefs.desktopNotifyDetailMode = 'full' // 模拟另一页尚未处理 storage 事件
    prefs.setMicrophoneEnabled(false)
  })
  await a.waitForFunction(() => !prefs.microphoneEnabled)
  assert.equal(await a.evaluate(() => JSON.parse(localStorage.getItem(prefKey)).desktopNotifyDetailMode), 'hidden')
  const result = await a.evaluate(async () => {
    const { notifyIncomingMessage, notifyState, dismissWithUndo } = await import('/src/screen/features/im/notify.js')
    const { default: feedback } = await import('/src/utils/feedback.js')
    const desktop = []
    window.Notification = class {
      static permission = 'granted'
      constructor(title, options) { desktop.push({ title, ...options }) }
      close() { desktop.length = 0 }
    }
    Object.defineProperty(document, 'visibilityState', { configurable: true, value: 'hidden' })
    const send = () => notifyIncomingMessage({ conversations: [{ conversationId: 4, peerRemark: '秘密姓名', peerAvatar: '/secret.jpg' }] },
      { conversationId: 4, msgType: 1, content: '秘密正文' }, { mentioned: true })
    prefs.setDesktopNotifyDetailMode('full')
    send()
    dismissWithUndo(notifyState.toasts[0].id)
    const undo = notifyState.toasts[0].undo
    const setItem = Storage.prototype.setItem
    Storage.prototype.setItem = () => { throw new Error('写入受限') }
    prefs.setDesktopNotifyDetailMode('hidden')
    const unsaved = prefs.privacyUnsaved
    undo()
    const restored = JSON.stringify(notifyState.toasts)
    send()
    const failedWrite = JSON.stringify({ desktop, toasts: notifyState.toasts })
    Storage.prototype.setItem = setItem
    prefs.setDesktopNotifyDetailMode('hidden')
    const retried = !prefs.privacyUnsaved && JSON.parse(localStorage.getItem(prefKey)).desktopNotifyDetailMode === 'hidden'
    prefs.setDesktopNotifyDetailMode('full')
    send()
    Storage.prototype.getItem = () => { throw new Error('读取受限') }
    send()
    await new Promise(resolve => setTimeout(resolve, 1350))
    return { unsaved, retried, restored, failedWrite, desktop, toast: notifyState.toasts, title: document.title,
      warning: feedback.messages[0]?.message, mode: prefs.desktopNotifyDetailMode }
  })
  assert.doesNotMatch(JSON.stringify(result), /秘密|secret\.jpg/)
  assert.match(result.warning, /无法保存通知设置/)
  assert.equal(result.unsaved, true)
  assert.equal(result.retried, true)
  assert.match(result.restored, /点击查看/)
  assert.equal(result.mode, 'hidden')
  assert.equal(result.desktop[0].title, '云门户 · 新消息')
  assert.match(result.title, /你有新消息/)
})

test('桌面通知未授权时刷新会重新提示，点击后才申请权限', { timeout: 60_000 }, async (t) => {
  const { browser, server, baseUrl } = await startBrowserTestServer('chat-permissions', {
    channel: process.env.LXQ_BROWSER_CHANNEL || 'msedge'
  })
  t.after(async () => {
    await browser.close()
    await server.close()
  })

  const page = await browser.newPage({ viewport: { width: 1440, height: 900 } })
  page.setDefaultTimeout(10_000)
  await page.context().grantPermissions(['microphone'], { origin: baseUrl })
  await page.context().addCookies([{ name: 'Admin-Token', value: 'chat-permissions-fixture', url: baseUrl }])
  await page.addInitScript(() => {
    localStorage.setItem('im-desktop-notify-dismissed', '1')
    window.notificationRequests = 0
    Object.defineProperty(Notification, 'permission', {
      configurable: true,
      get: () => sessionStorage.getItem('fixture-notification-permission') || 'default'
    })
    Notification.requestPermission = async () => {
      window.notificationRequests += 1
      sessionStorage.setItem('fixture-notification-permission', 'granted')
      return 'granted'
    }
  })
  await page.context().route('https://fonts.googleapis.com/**', (route) =>
    route.fulfill({ contentType: 'text/css', body: '' }))
  await page.routeWebSocket('**/ws/chat', (socket) => {
    socket.send(JSON.stringify({ type: 'ready', data: { userId: 501 } }))
  })
  await page.routeWebSocket('**/ws/game', () => {})
  await page.context().route(/\/(?:screen-api|dev-api)\//, (route) => {
    const { pathname } = new URL(route.request().url())
    const data = pathname.endsWith('/getInfo')
      ? { user: { userId: 501, userName: 'fixture', nickName: '测试账号', emailVerified: '1' }, roles: ['common'], permissions: [] }
      : []
    return route.fulfill({ json: { code: 200, data } })
  })

  await page.goto(`${baseUrl}/chat`)
  const enable = page.getByRole('button', { name: '开启桌面通知' })
  await enable.waitFor()
  assert.equal(await page.evaluate(() => window.notificationRequests), 0)
  const dismiss = page.getByRole('button', { name: '关闭本次权限提示' })
  await dismiss.focus()
  await dismiss.press('Enter')
  await enable.waitFor({ state: 'hidden' })
  const heading = page.getByRole('heading', { name: '即时协作' })
  await page.waitForFunction(() => document.activeElement?.textContent.trim() === '即时协作')

  await page.reload()
  await enable.waitFor()
  assert.equal(await page.evaluate(() => window.notificationRequests), 0)
  await enable.focus()
  await enable.press('Enter')
  await enable.waitFor({ state: 'hidden' })
  await page.waitForFunction(() => document.activeElement?.textContent.trim() === '即时协作')
  assert.equal(await page.evaluate(() => window.notificationRequests), 1)

  await page.reload()
  await heading.waitFor()
  assert.equal(await enable.count(), 0)
  await page.evaluate(() => {
    sessionStorage.setItem('fixture-notification-permission', 'denied')
    window.dispatchEvent(new Event('focus'))
  })
  const settings = page.getByText('请在地址栏的「网站权限」中允许通知。')
  await settings.waitFor()
  await page.reload()
  await settings.waitFor()
  assert.equal(await page.evaluate(() => window.notificationRequests), 0)
})
