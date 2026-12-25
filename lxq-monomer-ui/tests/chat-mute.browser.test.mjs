import assert from 'node:assert/strict'
import { test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'

const account = { userId: 501, userName: 'fixture', nickName: '本地用户', emailVerified: '1' }
const friend = (id, name) => ({
  conversationId: id, peerUserId: id + 500, peerNickName: name, peerUserName: `user${id}`, unreadCount: 0, online: true,
  notifyMuted: false, lastMessageId: id, lastMessageTime: '2026-12-24 12:00:00.000'
})
const open = friend(101, '测试林清')
const quiet = friend(102, '测试周澄')
const group = { groupId: 18, groupName: '项目群', memberCount: 3, myRole: 3, unreadCount: 0, notifyMuted: true }

test('免打扰的会话不再弹出提醒，被 @ 时仍会提醒', { timeout: 90_000 }, async (t) => {
  const { browser, server, baseUrl } = await startBrowserTestServer('chat-mute')
  t.after(async () => {
    await browser.close()
    await server.close()
  })
  const page = await browser.newPage({ viewport: { width: 1280, height: 850 }, reducedMotion: 'reduce' })
  page.setDefaultTimeout(8_000)
  await page.context().addCookies([{ name: 'Admin-Token', value: 'chat-mute-fixture', url: baseUrl }])
  await page.addInitScript(() => localStorage.setItem('im-desktop-notify-dismissed', '1'))
  await page.route('https://fonts.googleapis.com/**', (route) => route.fulfill({ contentType: 'text/css', body: '' }))
  await page.routeWebSocket('**/ws/game', () => {})
  let chatSocket
  await page.routeWebSocket('**/ws/chat', (socket) => {
    chatSocket = socket
    socket.send(JSON.stringify({ type: 'ready', data: { userId: account.userId } }))
  })
  const requests = []
  await page.route(/\/(?:screen-api|dev-api)\//, (route) => {
    const request = route.request()
    const path = new URL(request.url()).pathname.replace(/^\/(?:screen-api|dev-api)/, '')
    const reply = (data) => route.fulfill({ json: { code: 200, data } })
    if (path.endsWith('/getInfo')) return reply({ user: account, roles: ['common'], permissions: [] })
    if (path.endsWith('/notify') && request.method() === 'PUT') {
      const { muted } = request.postDataJSON()
      requests.push([path, muted])
      quiet.notifyMuted = muted
      return reply(quiet)
    }
    if (path === '/api/im/conversations') return reply([open, quiet])
    if (path.endsWith('/groups/conversations') || path.endsWith('/groups/contacts')) return reply([group])
    if (path.endsWith('/groups/18/members')) return reply([{ ...account, status: '0', role: 3 }])
    if (path === '/api/im/messages') return reply({ records: [], pageNum: 1, hasMore: false })
    return reply([])
  })

  await page.goto(`${baseUrl}/chat?conversationId=101`, { waitUntil: 'commit' })
  const row = (id) => page.locator(`.conversation-item[data-conversation-id="${id}"]`)
  const mutedIcon = (id) => row(id).getByRole('img', { name: '已开启免打扰' })
  const toast = (text) => page.locator('.im-toast').filter({ hasText: text })
  await row(102).waitFor({ timeout: 45_000 })
  await mutedIcon('g18').waitFor()
  assert.equal(await mutedIcon(102).count(), 0)

  await row(102).click({ button: 'right' })
  await page.locator('.conversation-menu').getByRole('menuitem', { name: '消息免打扰', exact: true }).click()
  await mutedIcon(102).waitFor()
  assert.deepEqual(requests, [['/api/im/conversations/102/notify', true]])

  let nextId = 900
  const direct = (content) => chatSocket.send(JSON.stringify({ type: 'message', data: {
    msgId: nextId++, conversationId: 102, senderId: 602, receiverId: 501, msgType: 1, status: 1, content, sendTime: '2026-12-24 12:01:00.000'
  } }))
  const inGroup = (content, mentionList = []) => chatSocket.send(JSON.stringify({ type: 'group_message', data: {
    msgId: nextId++, groupId: 18, senderId: 602, msgType: 1, content, mentionList, sendTime: '2026-12-24 12:01:00.000'
  } }))

  direct('安静的私聊')
  inGroup('安静的群聊')
  // 未读照常累计；同一批消息里 @我 的那条仍会提醒
  inGroup('@本地用户 看一下', [{ userId: 501, nickName: '本地用户' }])
  await toast('看一下').waitFor()
  await row(102).getByLabel('1 条未读').waitFor()
  await row('g18').getByLabel('2 条未读').waitFor()
  assert.equal(await toast('安静的私聊').count(), 0)
  assert.equal(await toast('安静的群聊').count(), 0)

  // 在手机上关闭免打扰后，网页随即恢复提醒
  quiet.notifyMuted = false
  chatSocket.send(JSON.stringify({ type: 'conversation_notify', data: { conversationId: 102, groupId: null, muted: false } }))
  await mutedIcon(102).waitFor({ state: 'detached' })
  direct('恢复提醒的私聊')
  await toast('恢复提醒的私聊').waitFor()
})
