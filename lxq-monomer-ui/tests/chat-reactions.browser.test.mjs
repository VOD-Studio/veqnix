import assert from 'node:assert/strict'
import { test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'

const account = { userId: 501, userName: 'fixture', nickName: '本地用户', emailVerified: '1' }
const friend = {
  conversationId: 101, peerUserId: 502, peerNickName: '测试林清', peerUserName: 'linqing', chatType: 'direct',
  unreadCount: 0, online: true, lastMessageId: 11, lastMessageTime: '2026-12-24 12:00:00.000'
}
const group = { groupId: 18, groupName: '本站小群', memberCount: 2, myRole: 3 }

test('本站单聊和普通群的消息可以用 Emoji 回应', { timeout: 90_000 }, async (t) => {
  const { browser, server, baseUrl } = await startBrowserTestServer('chat-reactions')
  t.after(async () => {
    await browser.close()
    await server.close()
  })
  const page = await browser.newPage({ viewport: { width: 1280, height: 850 }, reducedMotion: 'reduce' })
  page.setDefaultTimeout(8_000)
  await page.context().addCookies([{ name: 'Admin-Token', value: 'chat-reactions-fixture', url: baseUrl }])
  await page.addInitScript(() => localStorage.setItem('im-desktop-notify-dismissed', '1'))
  await page.route('https://fonts.googleapis.com/**', (route) => route.fulfill({ contentType: 'text/css', body: '' }))
  await page.routeWebSocket('**/ws/game', () => {})
  let chatSocket
  await page.routeWebSocket('**/ws/chat', (socket) => {
    chatSocket = socket
    socket.send(JSON.stringify({ type: 'ready', data: { userId: account.userId } }))
  })

  const direct = { msgId: 11, conversationId: 101, senderId: 502, receiverId: 501, content: '单聊消息', msgType: 1,
    status: 2, sendTime: '2026-12-24 12:00:00.000', reactions: [] }
  const revoked = { ...direct, msgId: 12, msgType: 4, content: '', reactions: undefined }
  const inGroup = { msgId: 21, groupId: 18, senderId: 502, content: '群消息', msgType: 1, mentionList: [],
    sendTime: '2026-12-24 12:00:00.000', reactions: [{ emoji: '🎉', userIds: ['502'] }] }
  const requests = []
  let failNext = false
  await page.route(/\/(?:screen-api|dev-api)\//, (route) => {
    const request = route.request()
    const path = new URL(request.url()).pathname.replace(/^\/(?:screen-api|dev-api)/, '')
    const reply = (data) => route.fulfill({ json: { code: 200, data } })
    if (path.endsWith('/getInfo')) return reply({ user: account, roles: ['common'], permissions: [] })
    if (path === '/api/im/conversations') return reply([friend])
    if (path.endsWith('/groups/conversations') || path.endsWith('/groups/contacts')) return reply([group])
    if (path === '/api/im/groups/18' || path === '/api/im/groups/18/conversation') return reply(group)
    if (path.endsWith('/groups/18/members')) return reply([{ ...account, status: '0', role: 3 }, { userId: 502, nickName: '测试林清', status: '0', role: 1 }])
    if (path.endsWith('/reactions') && request.method() === 'PUT') {
      const { emoji, active } = request.postDataJSON()
      requests.push([path, emoji, active])
      if (failNext) {
        failNext = false
        return route.fulfill({ json: { code: 500, msg: '你已被禁言，无法回应消息' } })
      }
      const source = path.includes('/groups/') ? inGroup : direct
      const others = (source.reactions || []).filter((item) => item.emoji !== emoji)
      return reply({ ...source, reactions: active ? [...others, { emoji, userIds: ['501'] }] : others })
    }
    if (path === '/api/im/groups/18/messages') return reply({ records: [inGroup], pageNum: 1, hasMore: false })
    if (path === '/api/im/messages') return reply({ records: [direct, revoked], pageNum: 1, hasMore: false })
    return reply([])
  })

  await page.goto(`${baseUrl}/chat?conversationId=101`, { waitUntil: 'commit' })
  const menu = page.getByRole('group', { name: '消息操作', exact: true })
  const picker = page.getByRole('dialog', { name: '添加回应', exact: true })
  await page.getByText('单聊消息', { exact: true }).click({ button: 'right', timeout: 45_000 })
  await menu.getByRole('button', { name: '添加回应', exact: true }).click()
  // 图片表情只有跨站消息可用
  assert.equal(await picker.getByRole('tab', { name: '大表情', exact: true }).count(), 0)
  await picker.getByRole('button', { name: '回应 👍', exact: true }).first().click()
  await picker.waitFor({ state: 'hidden' })
  const chip = page.getByRole('button', { name: '👍 1 人回应', exact: true })
  assert.equal(await chip.getAttribute('aria-pressed'), 'true')

  // 对方也回应后数量实时更新；空列表清掉回应，且不影响未读
  const push = (data) => chatSocket.send(JSON.stringify({ type: 'message_updated', data }))
  push({ ...direct, reactions: [{ emoji: '👍', userIds: ['501', '502'] }] })
  const both = page.getByRole('button', { name: '👍 2 人回应', exact: true })
  await both.waitFor()
  await both.click()
  assert.deepEqual(requests, [['/api/im/messages/11/reactions', '👍', true], ['/api/im/messages/11/reactions', '👍', false]])
  push({ ...direct, reactions: [] })
  await both.waitFor({ state: 'detached' })
  // 已撤回的消息收到迟到的更新也不恢复
  push({ ...direct, msgId: 12, content: '迟到的更新', reactions: [{ emoji: '👍', userIds: ['502'] }] })
  await page.waitForTimeout(200)
  assert.equal(await page.getByText('迟到的更新').count(), 0)

  requests.length = 0
  await page.goto(`${baseUrl}/chat?groupId=18`, { waitUntil: 'commit' })
  const party = page.getByRole('button', { name: '🎉 1 人回应', exact: true })
  await party.waitFor({ timeout: 45_000 })
  assert.equal(await party.getAttribute('aria-pressed'), 'false')
  failNext = true
  await party.click()
  await page.getByText('你已被禁言，无法回应消息', { exact: true }).first().waitFor()
  assert.equal(await party.getAttribute('aria-pressed'), 'false')
  assert.deepEqual(requests, [['/api/im/groups/18/messages/21/reactions', '🎉', true]])
})
