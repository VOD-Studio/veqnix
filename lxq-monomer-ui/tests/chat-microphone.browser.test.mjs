import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'

const httpHost = 'chat-permissions.test'
const conversation = { conversationId: 101, peerUserId: 701, peerNickName: '林清' }
const user = { userId: 501, userName: 'fixture', nickName: '测试账号', emailVerified: '1' }

let run
before(async () => {
  run = await startBrowserTestServer('chat-microphone', {
    args: [
      '--use-fake-device-for-media-stream',
      '--use-fake-ui-for-media-stream'
    ]
  })
})
after(async () => {
  await run?.browser.close()
  await run?.server.close()
})

async function openChat(t, origin, initScript) {
  const context = await run.browser.newContext({ viewport: { width: 1440, height: 900 }, reducedMotion: 'reduce' })
  t.after(async () => {
    // A non-loopback page can still be proxying lazy module imports when the last assertion finishes.
    await context.unrouteAll({ behavior: 'wait' })
    await context.close()
  })
  await context.addCookies([{ name: 'Admin-Token', value: 'microphone-fixture', url: origin }])
  if (origin !== run.baseUrl) {
    // Serve the actual app through a non-loopback HTTP origin without DNS or LAN dependencies.
    await context.route(`${origin}/**`, async (route) => {
      const url = route.request().url().replace(origin, run.baseUrl)
      await route.fulfill({ response: await route.fetch({ url }) })
    })
  }
  await context.route('https://fonts.googleapis.com/**', (route) =>
    route.fulfill({ contentType: 'text/css', body: '' }))
  const page = await context.newPage()
  if (initScript) await page.addInitScript(initScript)
  await page.routeWebSocket('**/ws/chat', (socket) => {
    socket.send(JSON.stringify({ type: 'ready', data: { userId: user.userId } }))
  })
  await page.routeWebSocket('**/ws/game', () => {})
  await context.route(/\/(?:screen-api|dev-api)\//, (route) => {
    const { pathname } = new URL(route.request().url())
    const reply = (data) => route.fulfill({ json: { code: 200, data } })
    if (pathname.endsWith('/getInfo')) return reply({ user, roles: ['common'], permissions: [] })
    if (pathname.endsWith('/api/im/conversations')) return reply([conversation])
    if (pathname.endsWith('/api/im/messages')) return reply({ records: [], hasMore: false })
    return reply([])
  })
  await page.goto(`${origin}/chat?conversationId=${conversation.conversationId}`)
  return page
}

test('普通 HTTP 环境点击录音时说明需要使用 HTTPS', async (t) => {
  const origin = run.baseUrl.replace('127.0.0.1', httpHost)
  const page = await openChat(t, origin)
  assert.deepEqual(await page.evaluate(() => [isSecureContext, typeof navigator.mediaDevices]), [false, 'undefined'])
  await page.getByRole('button', { name: '录制语音' }).click()
  const notice = page.getByText(/请通过 HTTPS 打开本站后使用麦克风|当前浏览器不支持录音/).first()
  assert.equal((await notice.textContent()).trim(), '请通过 HTTPS 打开本站后使用麦克风')
})

test('授权入口由用户点击触发，授权后关闭临时麦克风并能正常录音', async (t) => {
  const page = await openChat(t, run.baseUrl, () => {
    const media = navigator.mediaDevices
    const capture = media.getUserMedia.bind(media)
    const query = navigator.permissions.query.bind(navigator.permissions)
    const status = Object.assign(new EventTarget(), { state: 'prompt' })
    navigator.permissions.query = (descriptor) => descriptor.name === 'microphone'
      ? Promise.resolve(status)
      : query(descriptor)
    window.microphoneRequests = 0
    window.mediaTracks = []
    media.getUserMedia = async (options) => {
      window.microphoneRequests += 1
      const stream = await capture(options)
      window.mediaTracks.push(...stream.getTracks())
      status.state = 'granted'
      status.dispatchEvent(new Event('change'))
      return stream
    }
  })
  assert.equal(await page.evaluate(() => isSecureContext), true)
  const permission = page.getByRole('button', { name: '允许麦克风' })
  await permission.waitFor()
  assert.equal(await page.evaluate(() => window.microphoneRequests), 0)
  await permission.click()
  await permission.waitFor({ state: 'hidden' })
  assert.deepEqual(await page.evaluate(() => window.mediaTracks.map(({ readyState }) => readyState)), ['ended'])

  await page.getByRole('button', { name: '录制语音' }).click()
  await page.getByText(/^[1-9]\d* 秒$/).waitFor()
  await page.getByRole('button', { name: '结束录音' }).click()
  await page.getByRole('button', { name: '试听录音' }).waitFor()
  assert.deepEqual(await page.evaluate(() => window.mediaTracks.map(({ readyState }) => readyState)), ['ended', 'ended'])
})

test('无法查询授权状态的浏览器在拒绝后提示开启方式，刷新后重新提供入口', async (t) => {
  const page = await openChat(t, run.baseUrl, () => {
    const query = navigator.permissions.query.bind(navigator.permissions)
    navigator.permissions.query = (descriptor) => descriptor.name === 'microphone'
      ? Promise.reject(new TypeError('Cannot query microphone permission'))
      : query(descriptor)
    window.microphoneRequests = 0
    navigator.mediaDevices.getUserMedia = async () => {
      window.microphoneRequests += 1
      throw new DOMException('Access denied', 'NotAllowedError')
    }
  })
  await page.setViewportSize({ width: 390, height: 844 })
  const banner = page.getByRole('region', { name: '浏览器权限' })
  const permission = banner.getByRole('button', { name: '允许麦克风' })
  await permission.waitFor()
  await permission.click()
  await banner.getByText(/网站权限.*允许麦克风/).waitFor()
  assert.equal(await page.evaluate(() => window.microphoneRequests), 1)
  assert.equal(await permission.isVisible(), false)

  await page.reload()
  await permission.waitFor()
  assert.equal(await page.evaluate(() => window.microphoneRequests), 0)
  const bounds = await banner.boundingBox()
  assert.ok(bounds.x >= 0 && bounds.x + bounds.width <= 390)
})

test('App 先通过系统授权。拒绝时不采集、不报错，设置返回后可直接录音', async t => {
  const page = await openChat(t, run.baseUrl, () => {
    Object.defineProperty(navigator, 'userAgent', { value: 'Android YunmenhuApp/1.5.0' })
    window.mic = { calls: [], granted: false, permanentlyDenied: false }
    window.Yunmenhu = {
      postMessage(raw) {
        const { type, id } = JSON.parse(raw)
        if (type.startsWith('mic')) mic.calls.push(type)
        if (type === 'micRequest') mic.permanentlyDenied = true
        const response = { type, id, ok: true, protocol: 1, capabilities: ['ready', 'microphone'],
          granted: mic.granted, permanentlyDenied: mic.permanentlyDenied }
        queueMicrotask(() => this.onmessage({ data: JSON.stringify(response) }))
      }
    }
    const capture = navigator.mediaDevices.getUserMedia.bind(navigator.mediaDevices)
    navigator.mediaDevices.getUserMedia = async options => {
      mic.calls.push('capture')
      if (!mic.granted) throw new DOMException('denied', 'NotAllowedError')
      return capture(options)
    }
    const query = navigator.permissions.query.bind(navigator.permissions)
    navigator.permissions.query = descriptor => descriptor.name === 'microphone'
      ? Promise.resolve(Object.assign(new EventTarget(), { state: 'denied' })) : query(descriptor)
  })
  const record = page.getByRole('button', { name: '录制语音' })
  await record.click()
  await page.waitForFunction(() => mic.calls.includes('micRequest') || mic.calls.includes('capture'))
  assert.deepEqual(await page.evaluate(() => mic.calls.slice(-2)), ['micStatus', 'micRequest'])
  assert.equal(await page.getByRole('alert').count(), 0)
  await page.getByRole('button', { name: /用户账户菜单/ }).click()
  await page.getByRole('button', { name: '系统设置', exact: true }).click()
  const drawer = page.getByRole('dialog', { name: '系统设置' })
  await drawer.getByRole('button', { name: '打开系统权限设置' }).click()
  assert.equal(await drawer.getByText(/地址栏.*麦克风/).count(), 0)
  assert.ok(await page.evaluate(() => mic.calls.includes('micSettings')))
  await page.evaluate(() => {
    mic.granted = true
    mic.permanentlyDenied = false
    Yunmenhu.onmessage({ data: JSON.stringify({ type: 'resume' }) })
  })
  await drawer.getByText('已授权', { exact: true }).waitFor()
  await drawer.getByRole('button', { name: '关闭系统设置' }).click()
  await record.click()
  await page.getByRole('button', { name: '结束录音' }).waitFor()
  assert.deepEqual(await page.evaluate(() => mic.calls.slice(-2)), ['micStatus', 'capture'])
})
