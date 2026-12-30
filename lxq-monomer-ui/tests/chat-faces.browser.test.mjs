import { test } from 'node:test'
import assert from 'node:assert/strict'
import { startBrowserTestServer } from './browser-test-server.mjs'
import { installPortalMotionFixtures } from './motion-regression-portal.mjs'

test('动态表情在电脑、手机和 App 的文字消息、历史与特效中可用', { timeout: 150000 }, async t => {
  const { browser, server, baseUrl } = await startBrowserTestServer('chat-faces')
  t.after(async () => { await browser.close(); await server.close() })
  for (const platform of ['desktop', 'phone', 'app']) {
    const mobile = platform !== 'desktop'
    const context = await browser.newContext({
      viewport: mobile ? { width: 390, height: 844 } : { width: 1366, height: 800 },
      isMobile: mobile, hasTouch: mobile,
      ...(platform === 'app' ? { userAgent: 'Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Mobile YunmenhuApp/1.8.1' } : {})
    })
    await context.route('**/*', route => route.request().url().startsWith(baseUrl) ? route.continue() : route.abort())
    await installPortalMotionFixtures(context, { baseUrl })
    await context.addInitScript(() => localStorage.setItem('im-desktop-notify-dismissed', '1'))
    const page = await context.newPage()
    const errors = []
    page.on('pageerror', error => errors.push(error.message))
    page.setDefaultTimeout(7500)
    const sent = []
    const initial = { msgType: 1, msgId: 111, senderId: 701, receiverId: 501, status: 1,
      content: '**你好** [表情·狗头] [表情·未定义]', sendTime: '2026-12-10T03:00:00Z', conversationId: 101 }
    await page.route('**/api/im/messages?**', route => route.fulfill({ json: {
      code: 200, data: { records: [initial, ...sent], hasMore: false }
    } }))
    await page.routeWebSocket('**/ws/chat', socket => {
      const push = (type, data) => socket.send(JSON.stringify({ type, data }))
      push('ready', { userId: 501 })
      socket.onMessage(raw => {
        const { type, data } = JSON.parse(String(raw))
        if (type === 'heartbeat') push('heartbeat_ack', {})
        if (type !== 'message') return
        const message = { ...data, msgId: 200 + sent.length, senderId: 501, receiverId: 701,
          status: 0, conversationId: 101, sendTime: new Date().toISOString() }
        sent.push(message)
        push('message_ack', message)
      })
    })
    const button = name => page.getByRole('button', { name, exact: true }).first()
    const click = async name => mobile ? button(name).tap() : button(name).click()
    const input = page.getByRole('textbox', { name: '消息内容' }).first()
    await page.goto(baseUrl + '/chat?conversationId=101', { waitUntil: 'domcontentloaded' })
    const first = page.locator('[data-msg-id="111"]')
    await first.locator('.im-face').waitFor({ timeout: 30000 })
    assert.match(await first.innerText(), /未定义/)
    assert.equal(await first.locator('.is-playing').count(), 0)
    await input.fill('前后')
    await input.press('ArrowLeft')
    await click('选择表情')
    assert.equal(await page.locator('.face-grid button').count(), 80)
    if (process.env.LXQ_FACE_SCREENSHOTS) await page.screenshot({ path: process.env.LXQ_FACE_SCREENSHOTS + '/' + platform + '.png' })
    if (mobile) {
      const blocked = await page.locator('.face-scroll').evaluate(scroller => {
        const { top, bottom } = scroller.getBoundingClientRect()
        return Array.from(scroller.querySelectorAll('button')).filter(button => {
          const rect = button.getBoundingClientRect()
          const y = rect.y + rect.height / 2
          return y > top && y < bottom && !button.contains(document.elementFromPoint(rect.x + rect.width / 2, y))
        }).map(button => button.title)
      })
      assert.deepEqual(blocked, [])
    }
    await click('搜索表情')
    await page.getByRole('searchbox', { name: '搜索动态表情' }).fill('狗头')
    await click('插入[表情·狗头]')
    assert.equal(await input.inputValue(), '前[表情·狗头]后')
    await click('发送消息')
    await page.locator('[data-msg-id="200"] .im-face.is-playing').waitFor()
    assert.equal(sent[0].content, '前[表情·狗头]后')
    if (!mobile) await input.press('Escape')
    await input.fill('保留草稿')
    await click('选择表情')
    await click('橘猫')
    await click('放大预览')
    await click('发送[橘猫·好耶]')
    await click('收藏到本机')
    await page.locator('.face-modal .actions button:last-child').click()
    await page.locator('[data-msg-id="201"] .is-big-emoji .im-face').waitFor()
    assert.equal(sent[1].content, '[橘猫·好耶]')
    assert.equal(await input.inputValue(), '保留草稿')
    await click('选择表情')
    await click('日常')
    await click('发送[特效·烟花]')
    await page.locator('[data-msg-id="202"] .lp-rocket').waitFor()
    await page.locator('.chat-window__history-area > canvas').waitFor()
    if (process.env.LXQ_FACE_SCREENSHOTS) await page.screenshot({ path: process.env.LXQ_FACE_SCREENSHOTS + '/' + platform + '-chat.png' })
    await click('选择表情')
    await click('云朵')
    await click('发送[云朵·摇摆]')
    await page.locator('[data-msg-id="203"] .im-face').waitFor()
    await page.reload({ waitUntil: 'domcontentloaded' })
    await page.locator('[data-msg-id="203"] .im-face').waitFor()
    await click('重播摇摆')
    await page.locator('.chat-window__history-area > canvas').waitFor()
    await click('选择表情')
    await page.getByRole('tab', { name: '收藏', exact: true }).click()
    await button('发送[橘猫·好耶]').waitFor()
    await button('发送[橘猫·好耶]').click({ button: 'right' })
    await click('关闭预览')
    await page.getByRole('tab', { name: '小表情', exact: true }).click()
    await click('动效开')
    await button('动效关').waitFor()
    await input.fill('你好[表情·捂脸]')
    await input.press('Backspace')
    assert.equal(await input.inputValue(), '你好')
    await page.reload({ waitUntil: 'domcontentloaded' })
    await click('重播摇摆')
    assert.equal(await page.locator('.chat-window__history-area .is-playing').count(), 0)
    assert.equal(sent.length, 4)
    assert.deepEqual(errors, [])
    await context.close()
  }
})
