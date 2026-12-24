import assert from 'node:assert/strict'
import { test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'

const user = { userId: 501, userName: 'tester', nickName: '测试账号', emailVerified: '1' }
const friend = { userId: 701, userName: 'lin', nickName: '林清' }
const direct = { conversationId: 101, peerUserId: friend.userId, peerNickName: friend.nickName,
  online: true, lastMessageTime: '2026-12-06T12:00:00Z' }
const group = { groupId: 18, groupName: '项目组', memberCount: 2, myRole: 3, lastMessageTime: '2026-12-06T11:00:00Z' }

test('整页与小窗通过右键菜单置顶、删除和恢复会话', { timeout: 55_000 }, async (t) => {
  const { browser, server, baseUrl } = await startBrowserTestServer('chat-personal-deletion', {
    channel: process.env.LXQ_BROWSER_CHANNEL || 'msedge'
  })
  t.after(async () => {
    await browser.close()
    await server.close()
  })
  const page = await browser.newPage({ viewport: { width: 1440, height: 900 }, reducedMotion: 'reduce' })
  page.setDefaultTimeout(12_000)
  await page.context().addCookies([{ name: 'Admin-Token', value: 'chat-personal-deletion-fixture', url: baseUrl }])
  await page.addInitScript(() => localStorage.setItem('im-desktop-notify-dismissed', '1'))
  await page.route('https://fonts.googleapis.com/**', (route) => route.fulfill({ contentType: 'text/css', body: '' }))
  let socket
  await page.routeWebSocket('**/ws/chat', (connection) => {
    socket = connection
    socket.send(JSON.stringify({ type: 'ready', data: { userId: user.userId } }))
  })
  await page.routeWebSocket('**/ws/game', () => {})

  const messages = (baseId, identifiers) => [
    { msgId: baseId, senderId: friend.userId, content: '保留的历史消息' },
    { msgId: baseId + 1, senderId: user.userId, content: '只为我删除' }
  ].map((entry) => ({
    ...entry, ...identifiers, msgType: 1, status: 2, sendTime: new Date(2026, 11, 1, 8, entry.msgId).toISOString()
  }))
  const directMessages = messages(40, { conversationId: direct.conversationId })
  const groupMessages = messages(60, { groupId: group.groupId })
  const deletions = []
  const hiddenMessages = new Set()
  const pinChanges = []
  const pinnedAt = new Map()
  let refreshUnavailable = false
  const asConversation = (conversation, key) => ({ ...conversation, pinnedAt: pinnedAt.get(key) || null })
  let directVisible = true
  let groupVisible = true
  await page.route(/\/(?:screen-api|dev-api)\//, async (route) => {
    const request = route.request()
    const { pathname } = new URL(request.url())
    const suffix = pathname.split('/api/im')[1]
    const reply = (data) => route.fulfill({ json: { code: 200, data } })
    if (refreshUnavailable && ['/conversations', '/groups/conversations'].includes(suffix)) {
      return route.fulfill({ status: 503, json: { code: 503, msg: '会话列表暂时无法加载' } })
    }
    if (pathname.endsWith('/getInfo')) return reply({ user, roles: ['common'], permissions: [] })
    if (suffix === '/users') return reply({ records: [friend] })
    if (suffix === '/conversations') return reply(directVisible ? [asConversation(direct, '101')] : [])
    if (suffix === '/groups/conversations') return reply(groupVisible ? [asConversation(group, 'g18')] : [])
    if (suffix === '/groups/contacts') return reply([group])
    if (suffix === '/groups/18/members') return reply([{ ...user, status: '0' }, { ...friend, status: '0' }])
    if (suffix === '/messages' || suffix === '/groups/18/messages') {
      const entries = suffix === '/messages' ? directMessages : groupMessages
      return reply({ records: entries.filter((item) => !hiddenMessages.has(item.msgId)), pageNum: 1, hasMore: false })
    }
    if (suffix === '/conversation' && request.method() === 'POST') {
      directVisible = true
      return reply(asConversation(direct, '101'))
    }
    if (suffix === '/groups/18/conversation' && request.method() === 'POST') {
      groupVisible = true
      return reply(asConversation(group, 'g18'))
    }
    if (suffix?.endsWith('/pin') && request.method() === 'PUT') {
      const key = suffix === '/conversations/101/pin' ? '101' : 'g18'
      const { pinned } = request.postDataJSON()
      pinChanges.push({ key, pinned })
      pinnedAt.set(key, pinned ? new Date(Date.UTC(2026, 11, 7, 9, 0, pinChanges.length)).toISOString() : null)
      if (pinChanges.length === 1) {
        refreshUnavailable = true
        socket.send(JSON.stringify({ type: 'conversation_pin', data: { groupId: group.groupId, pinnedAt: pinnedAt.get(key) } }))
        // 服务端先广播事务结果，再返回 PUT，随后列表请求暂时失败。
        await new Promise((resolve) => setTimeout(resolve, 320))
      }
      return reply(asConversation(key === '101' ? direct : group, key))
    }
    if (request.method() === 'DELETE') {
      deletions.push(suffix)
      if (suffix === '/conversations/101') directVisible = false
      else if (suffix === '/groups/18/conversation') groupVisible = false
      else hiddenMessages.add(Number(suffix.split('/').at(-1)))
    }
    return reply([])
  })

  const message = (surface, id) => surface.locator(`[data-msg-id="${id}"]`)
  const row = (surface, id) => surface.locator(`[data-conversation-id="${id}"]`)
  const avatar = (surface, id) => message(surface, id).locator('.message-row__avatar')
  const deleteMessageOption = (surface) => surface.locator('.message-menu')
    .getByRole('button', { name: '删除', exact: true })
  const actions = (surface) => surface.locator('.conversation-menu')
  const confirm = (surface, title) => surface.getByRole('dialog', { name: title, exact: true })
  const pinned = (surface, id) => row(surface, id).getByRole('img', { name: '已置顶' })
  const firstRow = (surface, id) => surface.waitForFunction((expected) => (
    document.querySelector('.conversation-item[data-conversation-id]')?.dataset.conversationId === expected
  ), String(id))

  async function conversationAction(surface, id, name) {
    await row(surface, id).click({ button: 'right' })
    await actions(surface).getByRole('menuitem', { name, exact: true }).click()
  }

  async function deleteMessageFromAvatar(surface, id) {
    await avatar(surface, id).click({ button: 'right' })
    await deleteMessageOption(surface).click()
  }
  async function confirmDelete(surface, title) {
    const dialog = confirm(surface, title)
    await dialog.getByRole('button', { name: '删除', exact: true }).click()
    await dialog.waitFor({ state: 'hidden' })
  }

  await page.goto(`${baseUrl}/chat?conversationId=101`)
  const ownDirect = message(page, 41)
  await ownDirect.waitFor()
  assert.equal(await page.locator('.conversation-entry__delete, .message-row__delete').count(), 0)
  assert.equal(await actions(page).count(), 0)
  await firstRow(page, 101)
  await page.locator('.chat-sidebar__content[data-sliding-selected-visible]').waitFor()
  const activeBackground = () => row(page, 101).evaluate((button) =>
    getComputedStyle(button.closest('.chat-sidebar__content'), '::before').backgroundColor)
  const unpinnedBackground = await activeBackground()

  // 即使触发点很靠近窗口边缘，菜单也必须完整显示。
  await row(page, 'g18').dispatchEvent('contextmenu', { clientX: 1439, clientY: 899, button: 2 })
  await actions(page).waitFor()
  assert.equal(await actions(page).evaluate((element) => {
    const { right, bottom } = element.getBoundingClientRect()
    return right <= window.innerWidth && bottom <= window.innerHeight
  }), true)
  await actions(page).getByRole('menuitem', { name: '置顶会话' }).press('Escape')
  await actions(page).waitFor({ state: 'detached' })

  const client = await page.context().newCDPSession(page)
  const groupBox = await row(page, 'g18').boundingBox()
  await client.send('Input.dispatchTouchEvent', { type: 'touchStart', touchPoints: [
    { x: groupBox.x + groupBox.width / 2, y: groupBox.y + groupBox.height / 2 }
  ] })
  await actions(page).getByRole('menuitem', { name: '删除会话' }).waitFor()
  await client.send('Input.dispatchTouchEvent', { type: 'touchEnd', touchPoints: [] })
  await client.detach()
  assert.equal(new URL(page.url()).searchParams.get('conversationId'), '101')
  await actions(page).getByRole('menuitem', { name: '删除会话' }).press('Escape')
  await actions(page).waitFor({ state: 'detached' })

  await Promise.all([
    page.waitForResponse((response) => response.url().endsWith('/groups/18/conversation/pin')),
    conversationAction(page, 'g18', '置顶会话')
  ])
  await pinned(page, 'g18').waitFor()
  await firstRow(page, 'g18')
  refreshUnavailable = false
  await page.waitForURL('**/chat?conversationId=101')
  await row(page, 101).press('Shift+F10')
  await actions(page).getByRole('menuitem', { name: '置顶会话', exact: true }).press('Enter')
  await pinned(page, 101).waitFor()
  await firstRow(page, 101)
  assert.notEqual(await activeBackground(), unpinnedBackground)

  await page.reload()
  await pinned(page, 101).waitFor()
  await pinned(page, 'g18').waitFor()
  await firstRow(page, 101)
  await conversationAction(page, 101, '取消置顶')
  await pinned(page, 101).waitFor({ state: 'detached' })
  await firstRow(page, 'g18')
  pinnedAt.set('g18', null)
  socket.send(JSON.stringify({ type: 'conversation_pin', data: { groupId: group.groupId, pinnedAt: null } }))
  await pinned(page, 'g18').waitFor({ state: 'detached' })
  await firstRow(page, 101)

  await ownDirect.waitFor()
  assert.equal(await message(page, 40).getByRole('button', { name: '删除', exact: true }).count(), 0)
  await avatar(page, 41).click({ button: 'right' })
  await page.locator('.message-menu').getByRole('button', { name: '引用', exact: true }).waitFor()
  await deleteMessageOption(page).click()
  await confirm(page, '仅为我删除消息').getByRole('button', { name: '取消' }).click()
  await confirm(page, '仅为我删除消息').waitFor({ state: 'hidden' })
  assert.deepEqual(deletions, [])
  await deleteMessageFromAvatar(page, 41)
  await confirmDelete(page, '仅为我删除消息')
  await ownDirect.waitFor({ state: 'detached' })

  await conversationAction(page, 101, '删除会话')
  await confirmDelete(page, '删除会话')
  await row(page, 101).waitFor({ state: 'detached' })
  await page.waitForURL(`${baseUrl}/chat`)
  await page.getByRole('button', { name: '联系人', exact: true }).click()
  await page.locator('.contact-item').filter({ hasText: '林清' }).click()
  await page.waitForURL('**/chat?conversationId=101')
  await message(page, 40).waitFor()
  assert.equal(await ownDirect.count(), 0)

  const [pip] = await Promise.all([page.waitForEvent('popup'), page.getByRole('button', { name: '切换为小窗' }).click()])
  pip.setDefaultTimeout(12_000)
  await pip.getByRole('button', { name: '返回会话列表' }).click()
  await conversationAction(pip, 'g18', '置顶会话')
  await pinned(pip, 'g18').waitFor()
  await firstRow(pip, 'g18')
  await row(pip, 'g18').click()
  const ownGroup = message(pip, 61)
  const groupAvatar = avatar(pip, 61)
  await deleteMessageFromAvatar(pip, 61)
  await confirm(pip, '仅为我删除消息').waitFor()
  assert.equal(await confirm(page, '仅为我删除消息').count(), 0)
  await confirm(pip, '仅为我删除消息').getByRole('button', { name: '取消' }).press('Escape')
  await confirm(pip, '仅为我删除消息').waitFor({ state: 'hidden' })
  assert.equal(await groupAvatar.evaluate((element) => element.ownerDocument.activeElement === element), true)
  await deleteMessageFromAvatar(pip, 61)
  await confirmDelete(pip, '仅为我删除消息')
  await ownGroup.waitFor({ state: 'detached' })

  await pip.getByRole('button', { name: '返回会话列表' }).click()
  await conversationAction(pip, 'g18', '删除会话')
  await confirmDelete(pip, '删除会话')
  await row(pip, 'g18').waitFor({ state: 'detached' })
  await pip.getByRole('button', { name: '联系人', exact: true }).click()
  await pip.getByRole('button', { name: '群聊', exact: true }).click()
  const groupSearch = pip.getByRole('searchbox', { name: '搜索群聊' })
  await groupSearch.fill('其它')
  await pip.getByText('没有匹配的群聊', { exact: true }).waitFor()
  await groupSearch.fill('项目')
  await pip.locator('.contact-item').filter({ hasText: '项目组' }).click()
  await page.waitForURL('**/chat?groupId=18')
  await message(pip, 60).waitFor()
  assert.equal(await ownGroup.count(), 0)
  await pip.getByRole('button', { name: '返回会话列表' }).click()
  await pinned(pip, 'g18').waitFor()
  assert.deepEqual(deletions, ['/messages/41', '/conversations/101', '/groups/18/messages/61', '/groups/18/conversation'])
  assert.deepEqual(pinChanges, [
    { key: 'g18', pinned: true },
    { key: '101', pinned: true },
    { key: '101', pinned: false },
    { key: 'g18', pinned: true }
  ])
})
