import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { setTimeout as delay } from 'node:timers/promises'
import { startBrowserTestServer } from './browser-test-server.mjs'

const user = { userId: 501, userName: 'fixture', nickName: '测试账号', emailVerified: '1' }
const conversation = { conversationId: 101, peerUserId: 701, peerUserName: 'lin', peerNickName: '林清' }
const photo = {
  name: 'photo.png',
  mimeType: 'image/png',
  buffer: Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==', 'base64')
}

let run
before(async () => {
  run = await startBrowserTestServer('chat-pip-media', {
    channel: process.env.LXQ_BROWSER_CHANNEL || 'msedge',
    args: ['--use-fake-device-for-media-stream', '--use-fake-ui-for-media-stream']
  })
})
after(async () => {
  await run?.browser.close()
  await run?.server.close()
})

async function openPip(t, initScript) {
  const context = await run.browser.newContext({ viewport: { width: 1440, height: 900 }, reducedMotion: 'reduce' })
  t.after(() => context.close())
  await context.addCookies([{ name: 'Admin-Token', value: 'pip-media-fixture', url: run.baseUrl }])
  const page = await context.newPage()
  if (initScript) await page.addInitScript(initScript)
  await page.addInitScript(() => localStorage.setItem('im-desktop-notify-dismissed', '1'))
  await context.route('https://fonts.googleapis.com/**', (route) =>
    route.fulfill({ contentType: 'text/css', body: '' }))

  const frames = []
  const uploads = []
  await page.routeWebSocket('**/ws/chat', (socket) => {
    socket.send(JSON.stringify({ type: 'ready', data: { userId: user.userId } }))
    socket.onMessage((raw) => {
      const frame = JSON.parse(String(raw))
      if (frame.type !== 'message') return
      frames.push(frame.data)
      socket.send(JSON.stringify({
        type: 'message_ack',
        data: {
          ...frame.data,
          msgId: frames.length,
          conversationId: conversation.conversationId,
          senderId: user.userId,
          status: 0,
          sendTime: new Date().toISOString()
        }
      }))
    })
  })
  await page.routeWebSocket('**/ws/game', () => {})
  await context.route(/\/(?:screen-api|dev-api)\//, (route) => {
    const request = route.request()
    const { pathname } = new URL(request.url())
    const reply = (data) => route.fulfill({ json: { code: 200, data } })
    if (pathname.endsWith('/getInfo')) return reply({ user, roles: ['common'], permissions: [] })
    if (pathname.endsWith('/api/im/conversations')) return reply([conversation])
    if (pathname.endsWith('/api/im/messages')) return reply({ records: [], hasMore: false })
    if (pathname.endsWith('/file/upload')) {
      const name = /filename="([^"]+)"/.exec(request.postData())?.[1]
      uploads.push(name)
      return reply({ url: `/statics/pip/${name}` })
    }
    return reply([])
  })

  await page.goto(`${run.baseUrl}/chat?conversationId=${conversation.conversationId}`, { waitUntil: 'commit' })
  const open = page.getByRole('button', { name: '切换为小窗' })
  await open.waitFor()
  const [pip] = await Promise.all([context.waitForEvent('page'), open.click()])
  await pip.getByRole('textbox', { name: '消息内容' }).waitFor()
  return { page, pip, frames, uploads }
}

async function chooseFile(pip, label, file) {
  const [chooser] = await Promise.all([
    pip.waitForEvent('filechooser', { timeout: 5000 }),
    pip.getByRole('button', { name: label }).click({ timeout: 5000 })
  ])
  await chooser.setFiles(file)
}

async function sentFrame(frames, type) {
  const deadline = Date.now() + 8000
  while (Date.now() < deadline) {
    const frame = frames.find((item) => item.msgType === type)
    if (frame) return JSON.parse(frame.content)
    await delay(50)
  }
  assert.fail(`未收到消息类型 ${type}`)
}

test('小窗使用原生选择器上传图片和视频', async (t) => {
  const { page, pip, frames, uploads } = await openPip(t)
  const otherTab = await page.context().newPage()
  await otherTab.bringToFront()

  await chooseFile(pip, '发送图片', photo)
  await pip.getByAltText('待发送图片').waitFor()
  assert.deepEqual(uploads, [], '图片确认前应只暂存')
  await pip.getByRole('button', { name: '发送消息' }).click()
  assert.equal((await sentFrame(frames, 2)).url, '/file/statics/pip/photo.png')

  // 固定的可解码 VP9 视频。后台小窗的 canvas.captureStream 可能只产出容器头。
  const bytes = Array.from(Buffer.from('GkXfo59ChoEBQveBAULygQRC84EIQoKEd2VibUKHgQJChYECGFOAZwH/////////EU2bdKtNu4tTq4QVSalmU6yBoU27i1OrhBZUrmtTrIHLTbuMU6uEElTDZ1OsggEc7AEAAAAAAABoAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAVSalmpSrXsYMPQkBNgIxMYXZmNjEuMS4xMDBXQYxMYXZmNjEuMS4xMDAWVK5rzK4BAAAAAAAAQ9eBAXPFiGmQb07QJt6enIEAIrWcg3VuZIiBAIaFVl9WUDmDgQEj44OEBfXhAOCUsIEguoEgmoECVbCIVbeBAlW4gQISVMNn2nNzn2PAgGfImUWjh0VOQ09ERVJEh4xMYXZmNjEuMS4xMDBzc7VjwItjxYhpkG9O0CbenmfIpEWjh0VOQ09ERVJEh5dMYXZjNjEuMy4xMDAgbGlidnB4LXZwOR9DtnVAveeBAKNAjYEAAICCSYNCAAHwAfYAOCQcGEoAAPB8sXEeMfrLth0Z3prwAAB+lxcML/D1P6gBrbzKlv/ns5m1w7wLM7EwlSomUCRuVHOxh8dpuEII1TPlqijuzqP5bToNSBJHPQCRdkTpdT2JH1nPcuikJL5z+S1rCwj9kw3dnMty5Z4/5QQhXurdfSQgnu9LBUHAAKOTgQBkAIYAQJKcAFAAAAMgAABDQKOTgQDIAIYAQJKcAE7gAAMgAABDQA==', 'base64'))
  await chooseFile(pip, '发送视频', { name: 'clip.webm', mimeType: 'video/webm', buffer: Buffer.from(bytes) })
  assert.equal((await sentFrame(frames, 6)).url, '/file/statics/pip/clip.webm')
  assert.deepEqual(uploads, ['photo.png', 'clip.webm'])
  await pip.getByRole('textbox', { name: '消息内容' }).evaluate((el, data) => {
    const clipboardData = new DataTransfer()
    clipboardData.items.add(new File([Uint8Array.from(data)], 'paste.webm', {type:'video/webm'}))
    el.dispatchEvent(new ClipboardEvent('paste', { clipboardData, bubbles:true, cancelable:true }))
  }, bytes)
  await pip.getByRole('button', { name: '预览 paste.webm' }).click()
  await pip.locator('dialog.file-view').waitFor({ timeout: 3000 })
  await pip.waitForFunction(() => document.querySelector('dialog.file-view video')?.readyState > 0 || document.querySelector('dialog.file-view p')?.textContent.includes('无法'), null, { timeout: 5000 })
  assert.equal(await pip.locator('dialog.file-view video').count(), 1, await pip.locator('dialog.file-view').innerText())
  assert.deepEqual(uploads, ['photo.png', 'clip.webm'])
  await pip.getByRole('button', { name: '关闭预览' }).click()
  await pip.getByRole('button', { name: '发送消息' }).click()
  for (let n = 0; n < 100 && frames.filter(item => item.msgType === 6).length < 2; n++) await delay(50)
  assert.equal(JSON.parse(frames.filter(item => item.msgType === 6).at(-1).content).url, '/file/statics/pip/paste.webm')
})

test('切走主标签页后在小窗录音试听并发送', async (t) => {
  const { page, pip, frames, uploads } = await openPip(t, () => {
    const controller = window.documentPictureInPicture
    const open = controller.requestWindow.bind(controller)
    controller.requestWindow = async (options) => {
      const view = await open(options)
      const query = view.navigator.permissions.query.bind(view.navigator.permissions)
      const capture = view.navigator.mediaDevices.getUserMedia.bind(view.navigator.mediaDevices)
      const status = Object.assign(new view.EventTarget(), { state: 'prompt' })
      view.navigator.permissions.query = (descriptor) => descriptor.name === 'microphone'
        ? Promise.resolve(status)
        : query(descriptor)
      view.navigator.mediaDevices.getUserMedia = async (options) => {
        const stream = await capture(options)
        status.state = 'granted'
        status.dispatchEvent(new view.Event('change'))
        return stream
      }
      return view
    }
  })
  // 主标签页无法弹出授权提示时，小窗仍可使用浏览器提供的测试麦克风。
  const trackMediaRequests = (context, block) => context.evaluate((blocked) => {
    const getUserMedia = navigator.mediaDevices.getUserMedia.bind(navigator.mediaDevices)
    window.mediaRequests = 0
    navigator.mediaDevices.getUserMedia = async (options) => {
      window.mediaRequests += 1
      if (blocked) throw new DOMException('麦克风授权需在当前窗口发起', 'NotAllowedError')
      return getUserMedia(options)
    }
  }, block)
  await trackMediaRequests(page, true)
  await trackMediaRequests(pip, false)
  const otherTab = await page.context().newPage()
  await otherTab.bringToFront()

  const permission = pip.getByRole('button', { name: '允许麦克风' })
  await permission.click({ timeout: 5_000 })
  await permission.waitFor({ state: 'hidden' })
  assert.equal(await pip.evaluate(() => window.mediaRequests), 1, '小窗应直接申请麦克风权限')
  assert.equal(await page.evaluate(() => window.mediaRequests), 0, '主窗口不应替小窗申请麦克风权限')
  await pip.getByRole('button', { name: '录制语音' }).click()
  assert.equal(await pip.evaluate(() => window.mediaRequests), 2, '小窗应直接获取录音流')
  await pip.getByText(/^[1-9]\d* 秒$/).waitFor()
  await pip.getByRole('button', { name: '结束录音' }).click()
  const play = pip.getByRole('button', { name: '试听录音' })
  await play.click()
  await pip.getByRole('button', { name: '暂停试听' }).waitFor()
  await pip.getByRole('button', { name: '发送', exact: true }).click()

  const voice = await sentFrame(frames, 3)
  assert.match(voice.url, /^\/file\/statics\/pip\/voice-\d+\.webm$/)
  assert.ok(voice.duration >= 1)
  assert.deepEqual(uploads, [voice.url.split('/').at(-1)])
})

test('录音时关闭小窗，重新打开后能开始新录音', async (t) => {
  const { page, pip, frames, uploads } = await openPip(t)
  await pip.getByRole('button', { name: '录制语音' }).click()
  await pip.getByRole('button', { name: '结束录音' }).waitFor()
  await page.evaluate(() => documentPictureInPicture.window.close())

  const [reopened] = await Promise.all([
    page.context().waitForEvent('page'),
    page.getByRole('button', { name: '重新打开置顶小窗' }).click()
  ])
  await reopened.getByRole('button', { name: '录制语音' }).click({ timeout: 5000 })
  await reopened.getByRole('button', { name: '结束录音' }).waitFor()
  await reopened.getByRole('button', { name: '取消', exact: true }).click()
  assert.deepEqual(uploads, [])
  assert.deepEqual(frames, [])
})
