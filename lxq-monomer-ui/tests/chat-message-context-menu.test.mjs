import assert from 'node:assert/strict'
import { test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'

test('自己的消息可以撤回，收发消息都可以从个人记录删除', { timeout: 35_000 }, async (t) => {
  const { browser, server, baseUrl } = await startBrowserTestServer('chat-message-context-menu')
  t.after(async () => {
    await browser.close()
    await server.close()
  })
  const page = await browser.newPage({ viewport: { width: 1280, height: 800 }, reducedMotion: 'reduce' })
  const user = { userId: 501, userName: 'tester', nickName: '测试账号', emailVerified: '1' }
  const conversation = { conversationId: 101, peerUserId: 701, peerNickName: '林清' }
  const group = { groupId: 18, groupName: '项目组', memberCount: 2, myRole: 3 }
  const sendTime = new Date(Date.now() - 5_000).toISOString()
  const messages = [
    { msgId: 1, senderId: 701, msgType: 1, content: '对方的消息' },
    { msgId: 2, senderId: user.userId, msgType: 1, content: '自己的消息' },
    { msgId: 3, senderId: user.userId, msgType: 4, content: '' }
  ].map((message) => ({ ...message, conversationId: conversation.conversationId, status: 2, sendTime }))
  const receivedInGroup = { msgId: 4, senderId: 701, msgType: 1, content: '对方的群消息', groupId: group.groupId, sendTime }
  const hidden = new Set()
  await page.context().addCookies([{ name: 'Admin-Token', value: 'chat-message-menu-fixture', url: baseUrl }])
  await page.addInitScript(() => localStorage.setItem('im-desktop-notify-dismissed', '1'))
  await page.route('https://fonts.googleapis.com/**', (route) => route.fulfill({ contentType: 'text/css', body: '' }))
  await page.routeWebSocket('**/ws/chat', (socket) => {
    socket.send(JSON.stringify({ type: 'ready', data: { userId: user.userId } }))
  })
  await page.routeWebSocket('**/ws/game', () => {})
  await page.route(/\/(?:screen-api|dev-api)\//, (route) => {
    const { pathname } = new URL(route.request().url())
    const reply = (data) => route.fulfill({ json: { code: 200, data } })
    if (pathname.endsWith('/getInfo')) return reply({ user, roles: ['common'], permissions: [] })
    if (pathname.endsWith('/api/im/conversations')) return reply([conversation])
    if (pathname.endsWith('/api/im/message/revoke')) {
      return reply({ ...messages[1], msgType: 4, content: '' })
    }
    if (pathname.endsWith('/api/im/groups/conversations')) return reply([group])
    if (pathname.endsWith('/api/im/messages')) {
      return reply({ records: messages.filter((message) => !hidden.has(message.msgId)), pageNum: 1, hasMore: false })
    }
    if (pathname.endsWith('/api/im/messages/1') && route.request().method() === 'DELETE') {
      hidden.add(1)
      return reply(null)
    }
    if (pathname.endsWith('/api/im/groups/18/messages')) {
      return reply({ records: hidden.has(4) ? [] : [receivedInGroup], pageNum: 1, hasMore: false })
    }
    if (pathname.endsWith('/api/im/groups/18/messages/4') && route.request().method() === 'DELETE') {
      hidden.add(4)
      return reply(null)
    }
    return reply([])
  })

  await page.goto(`${baseUrl}/chat?conversationId=${conversation.conversationId}`)
  const avatar = (id) => page.locator(`[data-msg-id="${id}"] .message-row__avatar`)
  const menu = page.locator('.message-menu')
  const isFocused = (locator) => locator.evaluate((element) => element.ownerDocument.activeElement === element)
  await avatar(2).click({ button: 'right' })
  const quote = menu.getByRole('button', { name: '引用', exact: true })
  const remove = menu.getByRole('button', { name: '删除', exact: true })
  await quote.waitFor({ timeout: 4_000 })
  assert.equal(await menu.getByRole('button', { name: '撤回', exact: true }).count(), 1)
  assert.equal(await remove.count(), 1)
  assert.equal(await page.locator('.message-row__delete').count(), 0)
  await quote.press('Escape')
  await menu.waitFor({ state: 'detached' })
  assert.equal(await isFocused(avatar(2)), true)

  await avatar(2).press('Shift+F10')
  assert.equal(await isFocused(quote), true)
  await quote.press('Tab')
  await menu.waitFor({ state: 'detached' })
  assert.equal(await isFocused(avatar(2)), false)

  await avatar(2).press('Shift+F10')
  await quote.press('End')
  assert.equal(await isFocused(remove), true)
  await page.getByRole('textbox', { name: '消息内容' }).click()
  await menu.waitFor({ state: 'detached' })

  await avatar(1).click({ button: 'right' })
  await menu.getByRole('button', { name: '拍一拍' }).waitFor()
  assert.equal(await remove.count(), 1)
  await page.keyboard.press('Escape')
  await menu.waitFor({ state: 'detached' })
  await page.getByText('对方的消息', { exact: true }).click({ button: 'right' })
  await menu.getByRole('button', { name: '引用', exact: true }).waitFor()
  assert.equal(await menu.getByRole('button', { name: '撤回', exact: true }).count(), 0)
  await remove.click()
  await page.getByRole('dialog', { name: '仅为我删除消息' })
    .getByRole('button', { name: '删除', exact: true }).click()
  await avatar(1).waitFor({ state: 'detached' })
  assert.deepEqual([...hidden], [1])

  await page.reload()
  await avatar(2).waitFor()
  assert.equal(await avatar(1).count(), 0)
  await page.locator('[data-msg-id="3"]').getByText('你撤回了一条消息').click({ button: 'right' })
  assert.deepEqual(await menu.getByRole('button').allTextContents(), ['删除'])
  await page.keyboard.press('Escape')
  await menu.waitFor({ state: 'detached' })

  const input = await page.context().newCDPSession(page)
  await input.send('Emulation.setTouchEmulationEnabled', { enabled: true, maxTouchPoints: 1 })
  const box = await avatar(2).boundingBox()
  await input.send('Input.dispatchTouchEvent', {
    type: 'touchStart', touchPoints: [{ x: box.x + box.width / 2, y: box.y + box.height / 2 }]
  })
  await quote.waitFor()
  await input.send('Input.dispatchTouchEvent', { type: 'touchEnd', touchPoints: [] })
  await quote.waitFor()
  assert.equal(await page.locator('.profile-card').count(), 0)
  await input.detach()

  const composer = page.getByRole('textbox', { name: '消息内容' })
  await composer.fill('未发草稿')
  await avatar(2).click({ button: 'right' })
  await menu.getByRole('button', { name: '撤回', exact: true }).click()
  const reedit = page.getByRole('button', { name: '重新编辑' })
  await reedit.waitFor({ timeout: 4000 })
  assert.equal(await reedit.count(), 1)
  assert.equal(await composer.inputValue(), '未发草稿')
  await reedit.click()
  assert.equal(await composer.inputValue(), '未发草稿\n自己的消息')
  assert.ok(await isFocused(composer))
  assert.equal(await reedit.count(), 0)

  await page.locator('[data-conversation-id="g18"]').click()
  await avatar(4).click({ button: 'right' })
  await remove.click()
  await page.getByRole('dialog', { name: '仅为我删除消息' })
    .getByRole('button', { name: '删除', exact: true }).click()
  await avatar(4).waitFor({ state: 'detached' })
  assert.deepEqual([...hidden], [1, 4])
})
