import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'

let browser
let server
let baseUrl

const messages = (first, count) =>
  Array.from({ length: count }, (_, index) => {
    const msgId = first + index
    return {
      msgId,
      conversationId: 101,
      senderId: msgId % 2 === 0 ? 501 : 701,
      receiverId: msgId % 2 === 0 ? 701 : 501,
      msgType: 1,
      content: `回归消息 ${msgId}`,
      sendTime: new Date(Date.UTC(2026, 10, 23, 9, msgId)).toISOString()
    }
  })

before(async () => {
  ({ browser, server, baseUrl } = await startBrowserTestServer('chat-scroll'))
})

after(async () => {
  await browser?.close()
  await server?.close()
})

async function openConversation(page, theme, onMessage) {
  await page.context().addCookies([{ url: baseUrl, name: 'Admin-Token', value: 'chat-scroll-fixture' }])
  await page.route('https://fonts.googleapis.com/**', (route) => route.fulfill({ contentType: 'text/css', body: '' }))
  await page.addInitScript((currentTheme) => {
    localStorage.setItem('lxq-portal-theme', currentTheme)
    localStorage.setItem('im-desktop-notify-dismissed', '1')
  }, theme)
  await page.route(/\/(?:screen-api|dev-api|statics)\//, (route) => {
    const url = new URL(route.request().url())
    const reply = (data) => route.fulfill({ json: { code: 200, data } })
    switch (url.pathname) {
      case '/screen-api/system/user/getInfo':
        return reply({ user: { userId: 501, nickName: '测试账号', emailVerified: '1' }, roles: ['common'], permissions: [] })
      case '/screen-api/api/im/conversations':
        return reply([{ conversationId: 101, peerUserId: 701, peerNickName: '林清', peerUserName: 'lin' }])
      case '/screen-api/api/im/messages': {
        const pageNum = Number(url.searchParams.get('pageNum'))
        return reply({
          records: pageNum === 1 ? messages(31, 30) : messages(1, 30),
          pageNum,
          hasMore: pageNum === 1
        })
      }
      default:
        return reply([])
    }
  })
  let chatSocket
  await page.routeWebSocket('**/ws/chat', (socket) => {
    chatSocket = socket
    socket.send(JSON.stringify({ type: 'ready', data: { userId: 501 } }))
    if (onMessage) socket.onMessage((frame) => onMessage(JSON.parse(String(frame))))
  })
  await page.routeWebSocket('**/ws/game', () => {})
  await page.goto(`${baseUrl}/chat?conversationId=101`)
  await page.getByText('回归消息 60', { exact: true }).waitFor()
  return chatSocket
}

function horizontalLayout(page) {
  return page.evaluate(() => {
    const horizontalBounds = (selector) => {
      const { x, width } = document.querySelector(selector).getBoundingClientRect()
      return { x, width }
    }
    return {
      scroller: horizontalBounds('.chat-window__messages'),
      column: horizontalBounds('.chat-window__messages [role="log"]'),
      composer: horizontalBounds('.chat-window__composer')
    }
  })
}

const cases = [
  { width: 1440, theme: 'porcelain', reducedMotion: 'no-preference', touch: false },
  { width: 390, theme: 'porcelain', reducedMotion: 'no-preference', touch: true },
  { width: 2560, theme: 'ink', reducedMotion: 'no-preference', touch: false },
  { width: 1440, theme: 'ink', reducedMotion: 'no-preference', touch: false },
  { width: 1440, theme: 'tech', reducedMotion: 'no-preference', touch: false },
  { width: 768, theme: 'ink', reducedMotion: 'reduce', touch: false },
  { width: 768, theme: 'tech', reducedMotion: 'no-preference', touch: false },
  { width: 390, theme: 'ink', reducedMotion: 'no-preference', touch: true },
  { width: 390, theme: 'tech', reducedMotion: 'no-preference', touch: true }
]

for (const { width, theme, reducedMotion, touch } of cases) {
  test(`chat history preserves layout at ${width}px in ${theme}, motion ${reducedMotion}`, async () => {
    const page = await browser.newPage({
      viewport: { width, height: 900 },
      reducedMotion,
      hasTouch: touch,
      isMobile: touch
    })
    try {
      page.setDefaultTimeout(12_000)
      await openConversation(page, theme)
      const scroller = page.getByRole('region', { name: '聊天消息' })
      const latest = page.getByRole('button', { name: '回到最新' })
      const atBottom = (element) => element.scrollHeight - element.scrollTop - element.clientHeight <= 1
      await page.waitForFunction(atBottom, await scroller.elementHandle())
      await page.evaluate(() => new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve))))
      const initial = await horizontalLayout(page)

      if (touch) {
        await scroller.evaluate((element) => element.scrollBy(0, -320))
      } else {
        await scroller.hover()
        await page.mouse.wheel(0, -320)
      }
      await latest.waitFor()
      assert.deepEqual(await horizontalLayout(page), initial, 'Showing 回到最新 must not move or resize the chat scrollbar, message column, or composer')
      assert.equal(await latest.evaluate((button) => getComputedStyle(button).position), 'absolute')

      await scroller.evaluate((element) => { element.scrollTop = 0 })
      await page.getByText('回归消息 1', { exact: true }).waitFor({ state: 'attached' })
      await page.waitForFunction((element) => element.scrollTop > 0, await scroller.elementHandle())
      assert.deepEqual(await horizontalLayout(page), initial, 'Prepending a history page must keep the same horizontal layout')

      if (touch) await latest.tap()
      else await latest.press('Enter')
      await page.waitForFunction(atBottom, await scroller.elementHandle())
      await latest.waitFor({ state: 'detached' })
      assert.equal(await scroller.evaluate((element) => element === document.activeElement), true)
      assert.deepEqual(await horizontalLayout(page), initial)
    } finally {
      await page.close()
    }
  })
}

for (const mode of ['full', 'mobile']) {
  test(`chat returns to the bottom after sending a message in ${mode} mode`, { timeout: 30_000 }, async (t) => {
    const mobile = mode === 'mobile'
    const page = await browser.newPage({
      viewport: { width: mobile ? 390 : 1440, height: 900 },
      hasTouch: mobile,
      isMobile: mobile,
      reducedMotion: 'reduce'
    })
    t.after(() => page.close())
    page.setDefaultTimeout(12_000)

    let recordOutgoing
    const outgoing = new Promise((resolve) => { recordOutgoing = resolve })
    const socket = await openConversation(page, 'ink', ({ type, data }) => {
      if (type === 'message') recordOutgoing(data)
    })
    const scroller = page.getByRole('region', { name: '聊天消息' })
    const latest = page.getByRole('button', { name: '回到最新' })
    const atBottom = (element) => element.scrollHeight - element.scrollTop - element.clientHeight <= 1
    await page.waitForFunction(atBottom, await scroller.elementHandle())
    await scroller.evaluate((element) => element.scrollBy(0, -320))
    await latest.waitFor()
    const historyPosition = await scroller.evaluate((element) => element.scrollTop)

    socket.send(JSON.stringify({ type: 'message', data: messages(61, 1)[0] }))
    await scroller.getByText('回归消息 61', { exact: true }).waitFor({ state: 'attached' })
    await page.evaluate(() => new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve))))
    assert.equal(await scroller.evaluate((element) => element.scrollTop), historyPosition)

    const input = page.getByRole('textbox', { name: '消息内容' })
    await input.fill('从历史位置发送')
    if (mobile) await page.getByRole('button', { name: '发送消息' }).tap()
    else await input.press('Enter')
    await scroller.getByText('从历史位置发送', { exact: true }).waitFor({ state: 'attached' })
    await page.waitForFunction(atBottom, await scroller.elementHandle(), { timeout: 3000 })
    await latest.waitFor({ state: 'detached' })
    if (!mobile) assert.equal(await input.evaluate((element) => element === document.activeElement), true)

    const data = await outgoing
    socket.send(JSON.stringify({ type: 'message_ack', data: {
      ...data, msgId: 62, conversationId: 101, senderId: 501, sendTime: new Date().toISOString(), status: 1
    } }))
    await scroller.locator('[data-msg-id="62"]').waitFor({ state: 'attached' })
    assert.equal(await scroller.evaluate(atBottom), true)
  })
}
