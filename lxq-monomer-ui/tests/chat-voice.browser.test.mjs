import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { setTimeout as delay } from 'node:timers/promises'
import { startBrowserTestServer } from './browser-test-server.mjs'

const conversation = { conversationId: 101, peerUserId: 701, peerNickName: '林清' }
const user = { userId: 501, userName: 'fixture', nickName: '测试账号', emailVerified: '1' }
const COMPOSER_VOICE_KEY = 'lxq-chat-composer-voice:v1'
const EARPIECE_KEY = 'lxq-chat-voice-earpiece:v1'
const HELD = '.chat-window__hold-to-talk'

/** 2 秒 440Hz 正弦波：足够长，能在中途插入"点另一条"的断言。 */
function wav(seconds = 2) {
  const rate = 8000
  const samples = rate * seconds
  const buffer = Buffer.alloc(44 + samples * 2)
  buffer.write('RIFF', 0)
  buffer.writeUInt32LE(36 + samples * 2, 4)
  buffer.write('WAVE', 8)
  buffer.write('fmt ', 12)
  buffer.writeUInt32LE(16, 16)
  buffer.writeUInt16LE(1, 20)
  buffer.writeUInt16LE(1, 22)
  buffer.writeUInt32LE(rate, 24)
  buffer.writeUInt32LE(rate * 2, 28)
  buffer.writeUInt16LE(2, 32)
  buffer.writeUInt16LE(16, 34)
  buffer.write('data', 36)
  buffer.writeUInt32LE(samples * 2, 40)
  for (let index = 0; index < samples; index += 1) {
    buffer.writeInt16LE(Math.round(Math.sin(2 * Math.PI * 440 * index / rate) * 8000), 44 + index * 2)
  }
  return buffer
}
const audio = wav()
const future = Date.now() + 3600_000
const voice = (msgId, minutesLater = 0) => ({
  msgId, conversationId: 101, senderId: 701, chatType: 'single', msgType: 3,
  content: JSON.stringify({ url: '/statics/voice/tone.wav', duration: 2 }),
  status: 0, sendTime: new Date(future + minutesLater * 60_000).toISOString()
})
const text = (msgId) => ({
  msgId, conversationId: 101, senderId: 701, chatType: 'single', msgType: 1, content: '中间隔了一条文字',
  status: 0, sendTime: new Date(future + 90_000).toISOString()
})

let run
before(async () => {
  run = await startBrowserTestServer('chat-voice', {
    args: ['--use-fake-device-for-media-stream', '--use-fake-ui-for-media-stream']
  })
})
after(async () => {
  await run?.browser.close()
  await run?.server.close()
})

async function openChat(t, { mobile = false, records = [], initScript } = {}) {
  const context = await run.browser.newContext({
    viewport: mobile ? { width: 390, height: 844 } : { width: 1440, height: 900 },
    isMobile: mobile, hasTouch: mobile, reducedMotion: 'reduce'
  })
  t.after(() => context.close())
  await context.addCookies([{ name: 'Admin-Token', value: 'voice-fixture', url: run.baseUrl }])
  const page = await context.newPage()
  await page.addInitScript(() => {
    const media = navigator.mediaDevices
    const capture = media.getUserMedia.bind(media)
    window.mediaTracks = []
    media.getUserMedia = async (options) => {
      const stream = await capture(options)
      window.mediaTracks.push(...stream.getTracks())
      return stream
    }
    // 记录页面里建过的每一条 WebRTC 连接，用来确认听筒回环是否真的连通。
    const PeerConnection = window.RTCPeerConnection
    window.peerConnections = []
    window.RTCPeerConnection = function (...args) {
      const pc = new PeerConnection(...args)
      window.peerConnections.push(pc)
      return pc
    }
    window.RTCPeerConnection.prototype = PeerConnection.prototype
  })
  if (initScript) await page.addInitScript(initScript)
  await context.route('https://fonts.googleapis.com/**', (route) =>
    route.fulfill({ contentType: 'text/css', body: '' }))
  const frames = []
  await page.routeWebSocket('**/ws/chat', (socket) => {
    socket.send(JSON.stringify({ type: 'ready', data: { userId: user.userId } }))
    socket.onMessage((raw) => {
      const frame = JSON.parse(String(raw))
      if (frame.type !== 'message') return
      frames.push(frame.data)
      socket.send(JSON.stringify({
        type: 'message_ack',
        data: { ...frame.data, msgId: 1000 + frames.length, conversationId: 101, senderId: user.userId, status: 0,
          sendTime: new Date().toISOString() }
      }))
    })
  })
  await page.routeWebSocket('**/ws/game', () => {})
  await context.route(/\/(?:screen-api|dev-api)\//, (route) => {
    const { pathname } = new URL(route.request().url())
    const reply = (data) => route.fulfill({ json: { code: 200, data } })
    if (pathname.endsWith('/getInfo')) return reply({ user, roles: ['common'], permissions: [] })
    if (pathname.endsWith('/api/im/conversations')) return reply([conversation])
    if (pathname.endsWith('/api/im/messages')) return reply({ records, hasMore: false })
    if (pathname.endsWith('/file/upload')) return reply({ url: '/statics/voice/sent.webm' })
    return reply([])
  })
  // 后注册的路由先匹配：语音文件要当成音频返回，不能落进上面的通用 JSON。
  await context.route('**/statics/voice/tone.wav', (route) =>
    route.fulfill({ contentType: 'audio/wav', body: audio }))
  await page.goto(`${run.baseUrl}/chat?conversationId=${conversation.conversationId}`)
  return { page, frames }
}

const liveTracks = (page) => page.evaluate(() => window.mediaTracks.map(({ readyState }) => readyState))
const stored = (page, key) => page.evaluate((name) => localStorage.getItem(name), key)
/** 页面提示按 role 查找：按纯文本找会先命中别处的隐藏节点。错误提示是 alert，其余是 status。 */
const notice = (page, message, role = 'alert') => page.getByRole(role).filter({ hasText: message })
const playingIds = (page) => page.locator('.message-row__voice.is-playing')
  .evaluateAll((elements) => elements.map((element) => element.closest('[data-msg-id]').dataset.msgId))

async function waitForPlaying(page, msgId) {
  await page.waitForFunction((id) => [...document.querySelectorAll('.message-row__voice.is-playing')]
    .some((element) => element.closest('[data-msg-id]')?.dataset.msgId === String(id)), msgId)
}

async function waitForIdle(page) {
  await page.waitForFunction(() => !document.querySelector('.message-row__voice.is-playing'))
}

/** 鼠标按住「按住 说话」：返回松手函数。move 为负表示上滑。 */
async function hold(page, { move = 0, holdMs = 0 } = {}) {
  const box = await page.locator(HELD).boundingBox()
  const x = box.x + box.width / 2
  const y = box.y + box.height / 2
  await page.mouse.move(x, y)
  await page.mouse.down()
  if (move) await page.mouse.move(x, y + move, { steps: 4 })
  if (holdMs) await delay(holdMs)
  return () => page.mouse.up()
}

async function enterVoiceMode(page) {
  await page.getByRole('button', { name: '切换到语音' }).click()
  await page.getByRole('button', { name: '按住 说话' }).waitFor()
}

test('手机端切到语音模式即预热麦克风，按住说话松手进入试听，确认后才发送，麦克风保持待命', async (t) => {
  const { page, frames } = await openChat(t, { mobile: true })
  await page.getByRole('button', { name: '切换到语音' }).waitFor()
  assert.equal(await page.getByRole('button', { name: '切换到语音' }).count(), 1)
  assert.equal(await page.getByRole('button', { name: '录制语音' }).count(), 0, '手机端不再有点按录音入口')
  assert.deepEqual(await liveTracks(page), [], '键盘模式下不占用麦克风')

  await enterVoiceMode(page)
  // 还没按下去，麦克风就已经打开。
  await page.waitForFunction(() => window.mediaTracks.some(({ readyState }) => readyState === 'live'))
  assert.equal(await stored(page, COMPOSER_VOICE_KEY), '1')

  const release = await hold(page, { holdMs: 400 })
  // 用的是预热的那一路：没有第二次申请，按下即开始计时。
  assert.equal((await page.locator('.chat-window__hold-card strong').textContent()).trim(), '0:00')
  assert.equal(await page.locator('.chat-window__hold-panel').getAttribute('class'), 'chat-window__hold-panel')
  assert.equal(await page.getByRole('button', { name: '结束录音' }).count(), 0, '按住期间不显示桌面端点按结束按钮')
  await delay(1000)
  await release()
  await page.locator('.chat-window__hold-panel').waitFor({ state: 'hidden' })

  // 松手后先进入试听条，不能直接发送。
  await page.locator('.chat-window__voice-preview').waitFor({ state: 'visible' })
  await delay(300)
  assert.equal(frames.filter((frame) => frame.msgType === 3).length, 0, '松手后应先试听，不应直接发送')

  // 支持试听并暂停试听，以及取消丢弃录音。
  const previewBtn = page.getByRole('button', { name: '试听录音' })
  await previewBtn.click()
  await page.locator('.chat-window__voice-play.is-playing').waitFor()
  await page.getByRole('button', { name: '暂停试听' }).click()
  await page.locator('.chat-window__voice-preview .chat-window__voice-cancel').click()
  await page.locator('.chat-window__voice-preview').waitFor({ state: 'hidden' })
  assert.equal(frames.filter((frame) => frame.msgType === 3).length, 0, '取消试听不应发送语音')

  // 再录一段并点击发送。
  const release2 = await hold(page, { holdMs: 1200 })
  await release2()
  await page.locator('.chat-window__voice-preview').waitFor({ state: 'visible' })
  await page.locator('.chat-window__voice-preview .chat-window__voice-send').click()

  const deadline = Date.now() + 8000
  let sent
  while (Date.now() < deadline && !sent) {
    sent = frames.find((frame) => frame.msgType === 3)
    if (!sent) await delay(50)
  }
  assert.ok(sent, '确认发送后应发出语音')
  const content = JSON.parse(sent.content)
  assert.equal(content.url, '/file/statics/voice/sent.webm')
  assert.ok(content.duration >= 1, `录音时长 ${content.duration}`)
  assert.equal(await page.locator('.chat-window__voice-preview').count(), 0)
  // 发完之后麦克风仍留给下一次按住说话。
  assert.deepEqual(await liveTracks(page), ['live'])

  await page.getByRole('button', { name: '切换到键盘' }).click()
  await page.getByRole('textbox', { name: '消息内容' }).waitFor()
  assert.deepEqual(await liveTracks(page), ['ended'])
  assert.equal(await stored(page, COMPOSER_VOICE_KEY), '0')
})

test('上滑取消不发送；说话太短有提示；语音模式会被记住', async (t) => {
  const { page, frames } = await openChat(t, { mobile: true })
  await enterVoiceMode(page)

  const cancel = await hold(page, { move: -90, holdMs: 1300 })
  assert.equal((await page.locator('.chat-window__hold-cancel').textContent()).trim(), '松开手指，取消录音')
  assert.equal((await page.locator('.chat-window__hold-card strong').textContent()).trim(), '取消录音')
  assert.equal((await page.locator(HELD).textContent()).trim(), '松开手指，取消录音')
  await cancel()
  await delay(600)
  assert.equal(frames.filter((frame) => frame.msgType === 3).length, 0, '上滑松手不应发送')
  assert.equal(await notice(page, '说话时间太短').count(), 0, '主动取消不算太短')

  const quick = await hold(page)
  await delay(150)
  await quick()
  await notice(page, '说话时间太短').first().waitFor()
  await delay(400)
  assert.equal(frames.filter((frame) => frame.msgType === 3).length, 0, '太短不应发送')

  // 刷新后仍是语音模式，并且重新预热麦克风。
  await page.reload()
  await page.getByRole('button', { name: '按住 说话' }).waitFor()
  assert.equal(await page.getByRole('textbox', { name: '消息内容' }).count(), 0)
  await page.waitForFunction(() => window.mediaTracks.some(({ readyState }) => readyState === 'live'))
})

test('切到后台放开麦克风，回到前台已授权则静默重新打开', async (t) => {
  const { page } = await openChat(t, { mobile: true })
  await enterVoiceMode(page)
  await page.waitForFunction(() => window.mediaTracks.some(({ readyState }) => readyState === 'live'))

  const visibility = (hidden) => page.evaluate((value) => {
    Object.defineProperty(document, 'hidden', { value, configurable: true })
    document.dispatchEvent(new Event('visibilitychange'))
  }, hidden)
  await visibility(true)
  assert.deepEqual(await liveTracks(page), ['ended'])
  await visibility(false)
  await page.waitForFunction(() => window.mediaTracks.length === 2 && window.mediaTracks[1].readyState === 'live')
  assert.equal(await page.evaluate(() => window.mediaTracks.length), 2, '回到前台只重新申请一次')
})

test('语音消息同一时刻只播一条，播完自动连播紧挨着的下一条，隔了文字就停', async (t) => {
  const { page } = await openChat(t, { records: [voice(1), voice(2), text(3), voice(4)] })
  await page.locator('.message-row__voice').nth(2).waitFor()
  assert.equal(await page.locator('.message-row__voice-dot').count(), 3, '别人发来且没听过的语音带红点')

  await page.locator('[data-msg-id="1"] .message-row__voice').click()
  await waitForPlaying(page, 1)
  assert.equal(await page.locator('[data-msg-id="1"] .message-row__voice-dot').count(), 0, '开始播放即算已听')
  await waitForPlaying(page, 2)
  assert.deepEqual(await playingIds(page), ['2'], '连播时上一条必须已经停了')

  // 第二条还在放时点第四条：第二条立刻让位。
  await page.locator('[data-msg-id="4"] .message-row__voice').click()
  await waitForPlaying(page, 4)
  assert.deepEqual(await playingIds(page), ['4'])
  await waitForIdle(page)
  await delay(700)
  assert.deepEqual(await playingIds(page), [])
  assert.equal(await page.locator('.message-row__voice-dot').count(), 0)

  // 再点已在播的语音是暂停，再点从原位置续播。
  await page.locator('[data-msg-id="4"] .message-row__voice').click()
  await waitForPlaying(page, 4)
  await page.locator('[data-msg-id="4"] .message-row__voice').click()
  await waitForIdle(page)
  assert.equal(await page.locator('[data-msg-id="4"] .message-row__voice').getAttribute('aria-label'), '播放语音')

  // 已听记录留在本机：刷新后不再标红点。
  await page.reload()
  await page.locator('.message-row__voice').nth(2).waitFor()
  assert.equal(await page.locator('.message-row__voice-dot').count(), 0)
})

test('长按菜单可切到听筒播放：走同页回环，照样能播完并连播，可切回免提', async (t) => {
  const { page } = await openChat(t, { mobile: true, records: [voice(1), voice(2)] })
  const first = page.locator('[data-msg-id="1"] .message-row__voice')
  await first.waitFor()
  assert.equal(await page.evaluate(() => matchMedia('(pointer: coarse)').matches), true)

  await first.click({ button: 'right' })
  await page.getByRole('button', { name: '听筒播放' }).click()
  await notice(page, '已切换为听筒播放', 'status').first().waitFor()
  assert.equal(await stored(page, EARPIECE_KEY), '1')

  await first.click()
  await page.waitForFunction(() => window.peerConnections.length === 2 &&
    window.peerConnections.every((pc) => pc.connectionState === 'connected'))
  await waitForPlaying(page, 1)
  await waitForPlaying(page, 2)
  await waitForIdle(page)
  assert.equal(await notice(page, '当前设备无法使用听筒播放').count(), 0, '回环连通后不应退回外放')

  await page.locator('[data-msg-id="2"] .message-row__voice').click({ button: 'right' })
  await page.getByRole('button', { name: '免提播放' }).click()
  await notice(page, '已切换为免提播放', 'status').first().waitFor()
  assert.equal(await stored(page, EARPIECE_KEY), '0')
})

test('电脑端保留点按录音、试听后发送，没有按住说话', async (t) => {
  const { page } = await openChat(t)
  await page.getByRole('button', { name: '录制语音' }).waitFor()
  assert.equal(await page.getByRole('button', { name: '切换到语音' }).count(), 0)
  assert.equal(await page.locator(HELD).count(), 0)
  // 长按菜单在非触屏设备上不提供听筒选项。
  await page.locator('.message-row__voice, .chat-window__empty').first().waitFor()
  assert.equal(await page.getByRole('button', { name: '听筒播放' }).count(), 0)
})
