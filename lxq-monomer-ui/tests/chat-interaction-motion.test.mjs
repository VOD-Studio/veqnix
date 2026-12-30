import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'

const user = { userId: 501, userName: 'fixture', nickName: '测试账号', emailVerified: '1' }
const contact = { conversationId: 101, peerUserId: 701, peerNickName: '林清', peerUserName: 'lin' }
const group = { groupId: 18, groupName: '协作测试群', memberCount: 3, myRole: 1 }
const members = [
  { userId: 501, nickName: '测试账号', role: 1, status: '0' },
  { userId: 701, nickName: '林清', role: 3, status: '0' },
  { userId: 702, nickName: '叶蓝', role: 3, status: '0' },
]
const at = (n) => new Date(Date.UTC(2026, 10, 23, 9, 0, n)).toISOString()
const message = (id, others = {}) => ({
  msgId: id, conversationId: 101, senderId: 701, receiverId: user.userId, msgType: 1, status: 1,
  content: `浏览器消息 ${id}`, sendTime: at(id), ...others,
})

let run
before(async () => { run = await startBrowserTestServer('chat-interaction-motion') })
after(async () => {
  await run?.browser.close()
  await run?.server.close()
})

function installProbe(theme) {
  localStorage.setItem('lxq-portal-appearance:v2', JSON.stringify({ theme, appearance: 'system' }))
  localStorage.setItem('im-desktop-notify-dismissed', '1')
  const state = window.chatProbe = { scrolls: [], frames: 0, animated: [], peak: 0 }
  const scrollTo = Element.prototype.scrollTo
  Element.prototype.scrollTo = function (options, ...args) {
    if (this.classList.contains('chat-window__messages')) state.scrolls.push(options?.behavior)
    return scrollTo.call(this, options, ...args)
  }
  const raf = window.requestAnimationFrame.bind(window)
  window.requestAnimationFrame = function (callback) {
    if (callback.name === 'flushChatScroll') return raf((time) => { state.frames++; callback(time) })
    return raf(callback)
  }

  document.addEventListener('animationstart', (event) => {
    const row = event.target.closest('[data-animate-in]')
    if (!row || !row.closest('.chat-window')) return
    const animation = event.target.getAnimations().find((motion) => motion.animationName === event.animationName)
    if (!animation) return
    state.animated.push({
      id: row.getAttribute('data-msg-id'), duration: animation.effect.getTiming().duration,
      keyframes: animation.effect.getKeyframes(),
    })
    state.peak = Math.max(state.peak, document.querySelectorAll('.chat-window [data-animate-in]').length)
  }, true)
}

function send(socket, type, data) {
  socket.send(JSON.stringify({ type, data }))
}

async function fixture(t, {
  theme = 'ink', groupChat = false, reducedMotion = 'no-preference', history = 30,
  fetchOlder, onOutgoing, clock = false, conversations = [contact],
} = {}) {
  const page = await run.browser.newPage({ viewport: { width: 1440, height: 900 }, reducedMotion })
  const frames = []
  const groupState = { ...group }
  let connect
  const live = new Promise((resolve) => { connect = resolve })
  t.after(() => page.close())
  if (clock) await page.clock.install()
  await page.addInitScript(installProbe, theme)
  await page.context().addCookies([{ name: 'Admin-Token', value: 'chat-interaction-fixture', url: run.baseUrl }])
  await page.route('https://fonts.googleapis.com/**', (route) => route.fulfill({ contentType: 'text/css', body: '' }))
  await page.routeWebSocket('**/ws/chat', (socket) => {
    send(socket, 'ready', { userId: user.userId })
    connect(socket)
    socket.onMessage((raw) => {
      const frame = JSON.parse(String(raw))
      if (frame.type === 'heartbeat') return send(socket, 'heartbeat_ack', {})
      if (['message', 'group_message'].includes(frame.type)) {
        frames.push(frame)
        onOutgoing?.(socket, frame, frames.length)
      }
    })
  })
  await page.routeWebSocket('**/ws/game', () => {})
  await page.route(/\/(?:screen-api|dev-api)\//, async (route) => {
    const { pathname, searchParams } = new URL(route.request().url())
    const reply = (data) => route.fulfill({ json: { code: 200, data } })
    if (pathname.endsWith('/getInfo')) return reply({ user, roles: ['common'], permissions: [] })
    if (pathname.endsWith('/api/im/conversations')) return reply(conversations)
    if (pathname.endsWith('/api/im/groups/conversations')) return reply([groupState])
    if (pathname.endsWith('/api/im/groups/18/members')) return reply(members)
    if (pathname.endsWith('/api/im/unread/count')) return reply({ total: 0, conversations: {}, groups: {} })
    if (pathname.endsWith('/messages')) {
      const pageNum = Number(searchParams.get('pageNum')) || 1
      if (pageNum > 1) return reply({ records: await fetchOlder?.() ?? [], pageNum, hasMore: false })
      const groupMessage = pathname.includes('/groups/') ? { groupId: group.groupId } : {}
      const records = Array.from({ length: history }, (_, i) => message(i + 31, groupMessage))
      return reply({ records, pageNum, hasMore: Boolean(fetchOlder) })
    }
    return reply([])
  })
  await page.goto(`${run.baseUrl}/chat?${groupChat ? `groupId=${group.groupId}` : 'conversationId=101'}`, { waitUntil: 'commit' })
  const log = page.getByRole('log', { name: '会话记录' })
  const scroller = page.getByRole('region', { name: '聊天消息' })
  const input = page.getByRole('textbox', { name: '消息内容' })
  await input.waitFor({ timeout: 45_000 })
  if (history) await log.getByText(`浏览器消息 ${30 + history}`, { exact: true }).waitFor()
  await page.locator('.chat-window__connection.is-connected').waitFor()
  await atEnd(scroller)
  return { page, live, log, scroller, input, groupState, frames }
}

async function atEnd(scroller) {
  return scroller.page().waitForFunction((element) => element.scrollHeight - element.scrollTop - element.clientHeight <= 1,
    await scroller.elementHandle())
}

async function frames(page, count = 4) {
  await page.evaluate((count) => new Promise((resolve) => {
    function frame() {
      if (--count) requestAnimationFrame(frame)
      else resolve()
    }
    requestAnimationFrame(frame)
  }), count)
}

async function visibility(page, hidden) {
  await page.evaluate((hidden) => {
    if (hidden) {
      Object.defineProperties(document, {
        hidden: { configurable: true, value: true }, visibilityState: { configurable: true, value: 'hidden' },
      })
    } else {
      delete document.hidden
      delete document.visibilityState
    }
    document.dispatchEvent(new Event('visibilitychange', { bubbles: true }))
  }, hidden)
  await frames(page)
}

test('chat sidebar slides one hover background between rows and preserves the current conversation', async (t) => {
  const conversations = Array.from({ length: 15 }, (_, index) => ({
    conversationId: contact.conversationId + index, peerUserId: contact.peerUserId + index,
    peerNickName: `会话 ${index + 1}`, lastMessageTime: at(40 - index),
  }))
  const { page } = await fixture(t, { conversations })
  const list = page.locator('.chat-sidebar__content')
  const row = (index) => list.locator(`[data-conversation-id="${conversations[index].conversationId}"]`)
  const listHandle = await list.elementHandle()
  const matchesRow = (index, pseudo = '::after') => page.waitForFunction(({ list, id, pseudo }) => {
    const target = list.querySelector(`[data-conversation-id="${id}"]`).closest('.conversation-entry')
    const highlight = getComputedStyle(list, pseudo)
    const y = new DOMMatrixReadOnly(highlight.transform).m42
    return Math.abs(y - target.offsetTop) < 1 && Number(highlight.opacity) > .99
  }, { list: listHandle, id: conversations[index].conversationId, pseudo })

  await matchesRow(0, '::before')
  await row(1).hover()
  await matchesRow(1)
  const moving = page.waitForFunction(({ list, first, next }) => {
    const position = (id) => list.querySelector(`[data-conversation-id="${id}"]`).closest('.conversation-entry').offsetTop
    const y = new DOMMatrixReadOnly(getComputedStyle(list, '::after').transform).m42
    return y > position(first) + 2 && y < position(next) - 2
  }, { list: listHandle, first: conversations[1].conversationId, next: conversations[3].conversationId })
  await row(3).hover()
  await moving
  await matchesRow(3)
  await matchesRow(0, '::before')
  assert.equal(await row(0).getAttribute('aria-current'), 'true')
  assert.equal(await row(3).getAttribute('aria-current'), null)

  const selectionMoving = page.waitForFunction(({ list, first, next }) => {
    const position = (id) => list.querySelector(`[data-conversation-id="${id}"]`).closest('.conversation-entry').offsetTop
    const y = new DOMMatrixReadOnly(getComputedStyle(list, '::before').transform).m42
    return y > position(first) + 2 && y < position(next) - 2
  }, { list: listHandle, first: conversations[0].conversationId, next: conversations[3].conversationId })
  await row(3).click()
  await selectionMoving
  await matchesRow(3, '::before')
  assert.equal(await row(3).getAttribute('aria-current'), 'true')

  // 滚动时鼠标留在原地，底板应对准滚到鼠标下方的行。
  await list.evaluate((element) => { element.scrollTop += element.querySelector('.conversation-entry').offsetHeight })
  await matchesRow(4)
  await page.mouse.move(4, 4)
  await page.waitForFunction((element) => Number(getComputedStyle(element, '::after').opacity) === 0, listHandle)
  await matchesRow(3, '::before')

  await row(4).focus()
  await page.keyboard.press('Tab')
  await matchesRow(5)
  assert.equal(await row(5).evaluate((element) => element.matches(':focus-visible')), true)

  await page.emulateMedia({ reducedMotion: 'reduce' })
  await row(6).hover()
  await matchesRow(6)
  assert.equal(await list.evaluate((element) => getComputedStyle(element, '::after').transitionProperty), 'none')
  await row(6).click()
  await matchesRow(6, '::before')
  assert.equal(await list.evaluate((element) => getComputedStyle(element, '::before').transitionProperty), 'none')

  await page.emulateMedia({ reducedMotion: 'no-preference' })
  await row(14).hover()
  await matchesRow(14)
  await page.getByRole('searchbox', { name: '搜索昵称或账号' }).fill('会话 2')
  await row(14).waitFor({ state: 'detached' })
  await page.waitForFunction((element) => element.scrollHeight <= element.clientHeight + 1, listHandle)
})

test('a teleported chat list measures hover in its new document', async (t) => {
  const page = await run.browser.newPage()
  t.after(() => page.close())
  await page.route('**/highlight-document-fixture', (route) => route.fulfill({
    contentType: 'text/html', body: '<!doctype html><iframe title="聊天小窗" style="margin:80px"></iframe>',
  }))
  await page.goto(`${run.baseUrl}/highlight-document-fixture`)
  await page.evaluate(async () => {
    const { vSlidingHighlight } = await import('/src/shared/motion/slidingHighlight.js')
    const { default: css } = await import('/src/shared/motion/slidingHighlight.css?inline')
    const list = document.createElement('div')
    list.innerHTML = '<button style="display:block">会话一</button><button style="display:block">会话二</button>'
    document.body.append(list)
    vSlidingHighlight.mounted(list, { value: { items: 'button' } })
    const doc = document.querySelector('iframe').contentDocument
    const style = doc.createElement('style')
    style.textContent = css
    doc.head.append(style)
    doc.body.append(list)
  })
  await page.frameLocator('iframe').getByRole('button', { name: '会话二' }).hover()
  await page.waitForFunction(() => {
    const view = document.querySelector('iframe').contentWindow
    const list = view.document.querySelector('[data-sliding-highlight-visible]')
    return list && parseFloat(view.getComputedStyle(list, '::after').top) === 0
      && parseFloat(list.style.getPropertyValue('--sliding-highlight-y')) === list.lastElementChild.offsetTop
  })

  const hiddenFrames = await page.evaluate(async () => {
    const view = document.querySelector('iframe').contentWindow
    const doc = view.document
    const list = doc.querySelector('[data-sliding-highlight]')
    const raf = view.requestAnimationFrame.bind(view)
    let scheduled = 0
    Object.defineProperty(doc, 'hidden', { configurable: true, value: true })
    view.requestAnimationFrame = (callback) => {
      if (doc.hidden) scheduled += 1
      return raf(callback)
    }
    try {
      doc.dispatchEvent(new view.Event('visibilitychange'))
      list.dispatchEvent(new view.Event('scroll'))
      await new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve)))
      return scheduled
    } finally {
      delete doc.hidden
      view.requestAnimationFrame = raf
      doc.dispatchEvent(new view.Event('visibilitychange'))
    }
  })
  assert.equal(hiddenFrames, 0)
})

test('group read count opens the reader list and updates to all read without reloading', async (t) => {
  const { page, live, log } = await fixture(t, { groupChat: true })
  const socket = await live
  const reply = (route, data) => route.fulfill({ json: { code: 200, data } })
  let readers = [{ userId: 701, displayName: '林清' }]
  await page.route('**/groups/18/messages/read-receipts?*', (route) =>
    reply(route, [{ msgId: 61, readCount: readers.length, recipientCount: 2 }]))
  await page.route('**/groups/18/messages/61/readers', (route) => reply(route, readers))

  send(socket, 'group_message', message(61, { groupId: group.groupId, senderId: user.userId }))
  const partial = log.getByRole('button', { name: '1 人已读，查看已读人员', exact: true })
  await partial.click()
  const details = page.getByRole('dialog', { name: '已读人员' })
  await details.getByText('林清', { exact: true }).waitFor()
  assert.equal(await details.getByText('叶蓝', { exact: true }).count(), 0)

  readers = [...readers, { userId: 702, displayName: '叶蓝' }]
  send(socket, 'group_event', { groupId: group.groupId, action: 'messages_read' })
  await details.getByText('叶蓝', { exact: true }).waitFor()
  await details.getByRole('button', { name: '关闭' }).click()
  const allRead = log.getByRole('button', { name: '全部已读，2 人已读，查看已读人员', exact: true })
  await allRead.waitFor()
  assert.equal(await allRead.locator('svg').count(), 1)
})

test('a live message follows the bottom, leaves a reader in place above it, and resumes through the keyboard button', async (t) => {
  const { page, live, log, scroller } = await fixture(t)
  const socket = await live
  const latest = page.getByRole('button', { name: '回到最新' })
  assert.equal(await latest.isVisible(), false)
  assert.deepEqual(await page.evaluate(() => window.chatProbe.animated), [])
  send(socket, 'typing', { conversationId: 101, senderId: 701 })
  await page.getByText('对方正在输入', { exact: true }).waitFor()
  send(socket, 'message', message(61))
  await log.getByText('浏览器消息 61', { exact: true }).waitFor()
  await atEnd(scroller)
  await page.getByText('对方正在输入', { exact: true }).waitFor({ state: 'hidden' })
  assert.equal(await latest.isVisible(), false)

  const distance = (element) => element.scrollHeight - element.scrollTop - element.clientHeight
  await scroller.evaluate((element) => element.scrollTo({ top: element.scrollTop - 430, behavior: 'instant' }))
  await latest.waitFor()
  const oldTop = await scroller.evaluate((element) => element.scrollTop)
  assert.ok(await scroller.evaluate(distance) >= 96)
  send(socket, 'message', message(62))
  send(socket, 'message', message(63))
  await log.getByText('浏览器消息 63', { exact: true }).waitFor({ state: 'attached' })
  await frames(page)
  assert.equal(await scroller.evaluate((element) => element.scrollTop), oldTop)
  assert.ok(await scroller.evaluate(distance) > 430)
  assert.deepEqual(await page.evaluate(() => window.chatProbe.animated.filter(({ id }) => ['62', '63'].includes(id))), [])
  await page.evaluate(() => { window.chatProbe.scrolls = [] })
  await latest.press('Enter')
  await atEnd(scroller)
  await latest.waitFor({ state: 'detached' })
  assert.ok((await page.evaluate(() => window.chatProbe.scrolls)).includes('smooth'))
  assert.equal(await scroller.evaluate((element) => element === document.activeElement), true)
  assert.deepEqual(await scroller.evaluate((element) => {
    const style = getComputedStyle(element)
    return [style.scrollBehavior, style.filter, style.backdropFilter]
  }), ['auto', 'none', 'none'])
})

test('loading the earlier history preserves the exact visible message rather than replaying its entrance', async (t) => {
  let release
  const older = new Promise((resolve) => { release = resolve })
  const { page, live, log, scroller } = await fixture(t, {
    async fetchOlder() {
      await older
      return Array.from({ length: 30 }, (_, index) => message(index + 1))
    },
  })
  try {
    await scroller.evaluate((element) => element.scrollTo({ top: 0, behavior: 'instant' }))
    await page.getByRole('button', { name: '历史消息同步中…' }).waitFor()
    const anchor = log.locator('[data-msg-id="31"]')
    const offset = () => anchor.evaluate((element) => element.getBoundingClientRect().top -
      element.closest('.chat-window__messages').getBoundingClientRect().top)
    const before = await offset()
    send(await live, 'message', message(61))
    await log.getByText('浏览器消息 61', { exact: true }).waitFor({ state: 'attached' })
    release()
    await log.getByText('浏览器消息 1', { exact: true }).waitFor({ state: 'attached' })
    await frames(page, 7)
    const after = await offset()
    assert.ok(Math.abs(after - before) <= 2, `viewport anchor moved ${before} → ${after}`)
    assert.equal(await log.getByText('浏览器消息 61', { exact: true }).count(), 1)
    assert.deepEqual(await page.evaluate(() => window.chatProbe.animated), [])
  } finally {
    release()
  }
})

for (const [theme, reducedMotion] of [['ink', 'no-preference'], ['tech', 'reduce']]) {
  test(`${theme} chat clips entrance to visible new messages and ignores system lines and hidden tabs`, async (t) => {
    const { page, live, log, scroller } = await fixture(t, { theme, reducedMotion })
    const socket = await live
    assert.deepEqual(await page.evaluate(() => window.chatProbe.animated), [])
    send(socket, 'message', message(61))
    await page.waitForFunction(() => window.chatProbe.animated.some(({ id }) => id === '61'))
    const animation = await page.evaluate(() => window.chatProbe.animated.find(({ id }) => id === '61'))
    assert.equal(animation.duration, reducedMotion === 'reduce' ? 100 : 200)
    const positions = await page.evaluate((keyframes) => keyframes.map(({ transform, translate }) => {
      if (translate && translate !== 'none') return Number.parseFloat(translate.split(' ')[1]) || 0
      return transform && transform !== 'none' ? new DOMMatrix(transform).m42 : 0
    }), animation.keyframes)
    assert.equal(Math.max(...positions.map(Math.abs)), reducedMotion === 'reduce' ? 0 : 4)
    assert.ok(animation.keyframes.some(({ opacity }) => opacity != null && Number(opacity) < 1))
    await atEnd(scroller)

    for (let id = 62; id <= 66; id++) send(socket, 'message', message(id))
    await log.getByText('浏览器消息 66', { exact: true }).waitFor({ state: 'attached' })
    await atEnd(scroller)
    assert.ok(await page.evaluate(() => window.chatProbe.peak <= 3))
    send(socket, 'pat', { conversationId: 101, actorUserId: 701, actorNickName: '林清', targetUserId: user.userId, time: at(67) })
    const pat = log.getByText('林清拍了拍你', { exact: true })
    await pat.waitFor()
    assert.equal(await pat.evaluate((element) => Boolean(element.closest('[data-animate-in]'))), false)

    await visibility(page, true)
    const start = await page.evaluate(() => window.chatProbe.frames)
    assert.ok(start > 0, 'visible chat scrolling scheduled a frame')
    send(socket, 'message', message(68))
    const hidden = log.locator('[data-msg-id="68"]')
    await hidden.waitFor({ state: 'attached' })
    await frames(page, 8)
    assert.equal(await page.evaluate(() => window.chatProbe.frames), start)
    assert.equal(await hidden.getAttribute('data-animate-in'), null)
    await visibility(page, false)
    assert.equal(await hidden.getAttribute('data-animate-in'), null)
  })
}

test('a timed-out optimistic send stays available for retry with the same ID and merges ACK plus delivery only once', { timeout: 45_000 }, async (t) => {
  let observeSend
  const sent = new Promise((resolve) => { observeSend = resolve })
  const { page, live, log, input, frames: outgoing } = await fixture(t, {
    history: 2, clock: true,
    onOutgoing(socket, frame, attempt) {
      if (attempt === 1) return observeSend()
      if (attempt !== 2) return
      const received = message(901, { ...frame.data, senderId: user.userId, receiverId: contact.peerUserId, status: 1,
        sendTime: new Date().toISOString(), conversationId: contact.conversationId })
      send(socket, 'message_ack', received)
      send(socket, 'message', received)
    },
  })
  await page.clock.pauseAt(await page.evaluate(() => Date.now() + 1000))
  await input.fill('需要成功重试的消息')
  await input.press('Enter')
  const row = log.locator('.message-row').filter({ hasText: '需要成功重试的消息' })
  await row.getByText('等待送达', { exact: true }).waitFor()
  await sent
  assert.equal(await row.count(), 1)
  assert.equal(await row.getAttribute('data-msg-id'), null)
  assert.equal(outgoing.length, 1)
  assert.ok(outgoing[0].data.clientMsgId)
  await input.fill('写到一半的下一条草稿')
  await page.clock.runFor(30_050)
  const retry = row.getByRole('button', { name: '重试', exact: true })
  await retry.waitFor()
  assert.match(await row.innerText(), /发送超时/)
  assert.equal(await input.inputValue(), '写到一半的下一条草稿')
  await page.clock.resume()
  await retry.click()
  await log.locator('[data-msg-id="901"]').getByText('已送达', { exact: true }).waitFor()
  await frames(page)
  assert.deepEqual(outgoing.map(({ data }) => [data.clientMsgId, data.content]), Array(2).fill([
    outgoing[0].data.clientMsgId, '需要成功重试的消息',
  ]))
  assert.equal(await row.count(), 1)
  assert.equal(await row.getByRole('button', { name: '重试', exact: true }).count(), 0)
  assert.equal(await input.inputValue(), '写到一半的下一条草稿')
  send(await live, 'receipt', { conversationId: 101, messageId: 901, status: 2 })
  await row.getByText('已读', { exact: true }).waitFor()
})

async function assertFocus(locator) {
  await locator.page().waitForFunction((element) => document.activeElement === element, await locator.elementHandle())
}

test('group mention and emoji navigation keep the caret, send the original mention payload, and leave muting in place', async (t) => {
  const { page, live, log, input, groupState, frames: outgoing } = await fixture(t, {
    groupChat: true, history: 1,
    onOutgoing(socket, frame) {
      send(socket, 'group_message_ack', { ...frame.data, msgId: 901, senderId: user.userId,
        sendTime: new Date().toISOString(), mentionList: [{ userId: 701, nickName: '林清' }] })
    },
  })
  await input.fill('请 @')
  const mention = page.getByRole('dialog', { name: '选择要提醒的成员' })
  await mention.waitFor()
  assert.equal(await mention.getAttribute('data-side'), 'top')
  const options = mention.getByRole('listbox')
  const follower = await options.elementHandle()
  const waitForMentionHighlight = (text) => page.waitForFunction(({ list, text }) => {
    const option = [...list.querySelectorAll('[role=option]')].find((row) => row.querySelector('strong')?.textContent.trim() === text)
    const y = new DOMMatrixReadOnly(getComputedStyle(list, '::after').transform).m42
    return option && Math.abs(y - option.offsetTop) < 1 && list.hasAttribute('data-sliding-highlight-visible')
  }, { list: follower, text })
  await options.getByRole('option', { name: /叶蓝/ }).hover()
  await waitForMentionHighlight('叶蓝')
  await input.press('ArrowDown')
  await waitForMentionHighlight('林清')
  await input.press('Enter')
  await mention.waitFor({ state: 'hidden' })
  assert.equal(await input.inputValue(), '请 @林清 ')
  await assertFocus(input)
  assert.deepEqual(outgoing, [])

  const toggle = page.getByRole('button', { name: '选择表情', exact: true })
  await toggle.press('Enter')
  const picker = page.getByRole('dialog', { name: '选择表情' })
  const emojiTab = picker.getByRole('tab', { name: 'Emoji' })
  const faceTab = picker.getByRole('tab', { name: '小表情' })
  await assertFocus(faceTab)
  await faceTab.press('ArrowRight')
  await assertFocus(emojiTab)
  await emojiTab.press('ArrowRight')
  const stickerTab = picker.getByRole('tab', { name: '大表情' })
  assert.equal(await stickerTab.getAttribute('aria-selected'), 'true')
  await picker.getByRole('tabpanel', { name: '大表情' }).waitFor()
  await stickerTab.press('Home')
  await assertFocus(faceTab)
  await faceTab.press('ArrowRight')
  await assertFocus(emojiTab)
  const panel = picker.getByRole('tabpanel', { name: 'Emoji' })
  await panel.waitFor()
  await page.keyboard.press('Tab')
  await assertFocus(panel)
  await page.keyboard.press('Tab')
  await assertFocus(picker.getByRole('button', { name: '插入 😀', exact: true }).first())
  await page.keyboard.press('Enter')
  await assertFocus(input)
  assert.equal(await input.inputValue(), '请 @林清 😀')
  await input.press('Escape')
  await picker.waitFor({ state: 'hidden' })
  await assertFocus(toggle)
  await input.press('Enter')
  await log.locator('[data-msg-id="901"]').waitFor({ state: 'attached' })
  assert.equal(outgoing.length, 1)
  assert.equal(outgoing[0].type, 'group_message')
  assert.deepEqual(outgoing[0].data.mentionUserIds, [701])
  assert.equal(outgoing[0].data.content, '请 @林清 😀')

  const socket = await live
  send(socket, 'pat', {
    groupId: group.groupId, actorUserId: 701, actorNickName: '林清', targetUserId: user.userId, time: new Date().toISOString(),
  })
  await log.getByText('林清拍了拍你', { exact: true }).waitFor()

  groupState.muted = true
  send(socket, 'group_event', { action: 'member_muted', groupId: group.groupId, memberUserId: user.userId })
  await page.getByText('该群暂时禁止你发言', { exact: true }).waitFor()
  assert.equal(await input.isDisabled(), true)
  assert.equal(await toggle.isDisabled(), true)
})

test('group video hides native controls on the cover and shows them during playback', async (t) => {
  const { page, live, log } = await fixture(t, { groupChat: true, history: 1 })
  const sample = await page.evaluate(() => new Promise((resolve, reject) => {
    const canvas = document.createElement('canvas')
    canvas.width = canvas.height = 32
    const context = canvas.getContext('2d')
    const stream = canvas.captureStream(12)
    const recorder = new MediaRecorder(stream, { mimeType: 'video/webm' })
    const chunks = []
    // Edge 冷启动可能先交付文件头，等编码器交付后续数据再结束录制。
    recorder.ondataavailable = ({ data }) => {
      if (data.size) chunks.push(data)
      if (chunks.length >= 2 && recorder.state === 'recording') recorder.stop()
    }
    recorder.onerror = ({ error }) => reject(error)
    recorder.onstop = async () => {
      clearTimeout(timeout)
      clearInterval(draw)
      stream.getTracks().forEach((track) => track.stop())
      resolve(Array.from(new Uint8Array(await new Blob(chunks).arrayBuffer())))
    }
    recorder.start(100)
    let frame = 0
    const draw = setInterval(() => {
      context.clearRect(0, 0, 32, 32)
      context.fillRect(frame++ % 6, 1, 24, 24)
      stream.getVideoTracks()[0].requestFrame()
    }, 80)
    const timeout = setTimeout(() => {
      if (recorder.state === 'recording') recorder.stop()
      reject(new Error('未能录制群视频测试样本'))
    }, 5000)
  }))
  const url = '/file/statics/chat-motion-fixture.webm'
  await page.route((path) => path.pathname.endsWith('/chat-motion-fixture.webm'), (route) => route.fulfill({
    contentType: 'video/webm', body: Buffer.from(sample),
  }))
  send(await live, 'group_message', {
    ...message(32), groupId: group.groupId, msgType: 6, content: JSON.stringify({ url }),
  })
  const player = log.locator('[data-msg-id="32"] video')
  await player.waitFor()
  await page.waitForFunction((video) => video.readyState >= HTMLMediaElement.HAVE_METADATA, await player.elementHandle())
  assert.deepEqual(await player.evaluate((video) => [video.controls, video.playsInline, video.videoWidth]), [false, true, 32])
  // 测试片段很短，直接记录开始播放时的状态，避免断言时已回到封面。
  await player.evaluate(video => {
    video.addEventListener('playing', () => { video.dataset.playedWithControls = String(video.controls) }, { once: true })
  })
  await log.locator('[data-msg-id="32"] .chat-video button').click()
  await log.locator('[data-msg-id="32"] video[data-played-with-controls="true"]').waitFor()
})

test('switching chat updates the link and reload keeps the selected direct or group conversation', async (t) => {
  const { page, input } = await fixture(t, { history: 1 })
  await page.goto(`${run.baseUrl}/chat`)
  const groupItem = page.locator('.conversation-item[data-conversation-id="g18"]')
  const directItem = page.locator('.conversation-item[data-conversation-id="101"]')
  assert.equal(await input.isVisible(), false)
  await groupItem.click()
  await page.waitForURL('**/chat?groupId=18')
  await page.reload()
  await input.waitFor()
  assert.equal(await groupItem.getAttribute('aria-current'), 'true')
  await directItem.click()
  await page.waitForURL('**/chat?conversationId=101')
  await page.reload()
  await input.waitFor()
  assert.equal(await directItem.getAttribute('aria-current'), 'true')
})

test('copying chat text falls back when the browser rejects clipboard writes', async (t) => {
  const { page, log } = await fixture(t, { history: 1 })
  await page.evaluate(() => {
    Object.defineProperty(navigator, 'clipboard', {
      value: { writeText: () => Promise.reject(new DOMException('Permission denied', 'NotAllowedError')) },
    })
    const nativeCopy = document.execCommand.bind(document)
    document.execCommand = (command) => {
      window.copiedChatText = document.activeElement.value
      return nativeCopy(command)
    }
  })
  await log.getByText('浏览器消息 31', { exact: true }).click({ button: 'right' })
  await page.getByRole('button', { name: '复制', exact: true }).click()
  await page.getByText('已复制', { exact: true }).waitFor()
  assert.equal(await page.evaluate(() => window.copiedChatText), '浏览器消息 31')
})
