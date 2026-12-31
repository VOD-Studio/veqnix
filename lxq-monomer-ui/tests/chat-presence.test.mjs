import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'

const account = { userId: 501, userName: 'tester', nickName: '测试账号', emailVerified: '1' }
const at = (minute) => `2026-12-06 09:${String(minute).padStart(2, '0')}:00.000`
const group = {
  groupId: 18, groupName: '测试项目群', memberCount: 3,
  lastMessageTime: at(40), unreadCount: 1, mentionUnread: true, online: false
}
const makeFriend = (id, name, online, minute, unreadCount = 0) => ({
  conversationId: id, peerUserId: id + 600, peerNickName: name, peerUserName: `contact${id}`,
  online, lastMessageTime: at(minute), unreadCount, lastMessageContent: '沟通一下发布进度'
})

let run
before(async () => {
  run = await startBrowserTestServer('chat-presence', {
    channel: process.env.LXQ_BROWSER_CHANNEL || 'msedge'
  })
})
after(async () => {
  await run?.browser.close()
  await run?.server.close()
})

async function openChat(t, groups = [group], extraFriends = []) {
  const page = await run.browser.newPage({ viewport: { width: 1440, height: 900 }, reducedMotion: 'reduce' })
  t.after(() => page.close())
  await page.context().addCookies([{ name: 'Admin-Token', value: 'chat-presence-fixture', url: run.baseUrl }])
  await page.addInitScript(() => {
    localStorage.setItem('lxq-portal-appearance:v2', JSON.stringify({ theme: 'ink', appearance: 'system' }))
    localStorage.setItem('im-desktop-notify-dismissed', '1')
  })
  await page.route('https://fonts.googleapis.com/**', (route) => route.fulfill({ contentType: 'text/css', body: '' }))
  const friends = [
    makeFriend(103, '测试许晴', false, 50, 2),
    { ...makeFriend(102, '测试周澄', true, 10), lastMessageTime: null, createTime: at(10) },
    makeFriend(104, '测试莫云', false, 20),
    makeFriend(101, '测试林清', true, 30),
    ...extraFriends,
  ]
  const unread = { total: 3, conversations: { 103: 2 }, groups: { 18: 1 } }
  await page.route(/\/(?:screen-api|dev-api)\//, (route) => {
    const { pathname } = new URL(route.request().url())
    const reply = (data) => route.fulfill({ json: { code: 200, data } })
    if (pathname.endsWith('/getInfo')) return reply({ user: account, roles: ['common'], permissions: [] })
    if (pathname.endsWith('/api/im/conversations')) return reply(friends)
    if (pathname.endsWith('/api/im/groups/conversations')) return reply(groups)
    if (pathname.endsWith('/api/im/unread/count')) return reply(unread)
    if (pathname.endsWith('/api/im/users')) return reply({ records: friends.map((friend) => ({
      userId: friend.peerUserId, nickName: friend.peerNickName, userName: friend.peerUserName, online: friend.online
    })) })
    if (pathname.endsWith('/api/im/messages')) return reply({ records: [], pageNum: 1, hasMore: false })
    return reply([])
  })
  let socketReady
  const socketPromise = new Promise((resolve) => { socketReady = resolve })
  await page.routeWebSocket('**/ws/chat', (socket) => {
    socket.send(JSON.stringify({ type: 'ready', data: { userId: account.userId } }))
    socketReady(socket)
  })
  await page.routeWebSocket('**/ws/game', () => {})
  await page.goto(`${run.baseUrl}/chat?conversationId=101`, { waitUntil: 'commit' })
  await page.getByRole('textbox', { name: '消息内容' }).waitFor({ timeout: 45_000 })
  const socket = await socketPromise
  const send = (type, data) => socket.send(JSON.stringify({ type, data }))
  return { page, friends, send }
}

async function expectOrder(page, ids) {
  await page.waitForFunction((expected) => {
    const actual = [...document.querySelectorAll('.conversation-item[data-conversation-id]')]
      .map((row) => row.dataset.conversationId)
    return actual.join(',') === expected.join(',')
  }, ids)
}

async function expectPresence(area, state) {
  const filter = state === 'online' ? 'none' : 'grayscale(1)'
  const text = state === 'online' ? '在线' : '离线'
  const badge = area.locator(`.im-presence[data-presence="${state}"]`)
  await badge.waitFor()
  assert.equal((await badge.textContent()).trim(), text)
  const avatar = await area.locator('.app-avatar').elementHandle()
  await area.page().waitForFunction(({ avatar, filter }) => getComputedStyle(avatar).filter === filter, { avatar, filter })
}

test('跨站私聊与本地私聊一起按在线状态和消息时间排序', async (t) => {
  const direct = { groupId: 19, groupName: '测试远端', directPeerUserId: 801, memberCount: 2,
    federation: { kind: 'direct', role: 'owner' }, online: false, lastMessageTime: at(55) }
  const { page, send } = await openChat(t, [group, direct])
  const row = page.locator('[data-conversation-id="g19"]')
  await expectPresence(row, 'offline')
  await expectOrder(page, ['g18', 101, 102, 'g19', 103, 104])
  const presence = active => send('group_event', { action: 'federation_presence', groupId: 19, memberUserId: 801, active })
  presence(true)
  await expectOrder(page, ['g19', 'g18', 101, 102, 103, 104])
  await expectPresence(row, 'online')
  presence(false)
  await expectOrder(page, ['g18', 101, 102, 'g19', 103, 104])
})

test('置顶优先，群聊与在线好友按最近消息混排，AI 可用状态不影响排序', async t => {
  const { page, send } = await openChat(t, [{ ...group, online: true }], [
    { ...makeFriend(105, '置顶好友', false, 5), pinnedAt: at(15) },
    { ...makeFriend(106, '智能助手', true, 55), peerBot: true }
  ])
  await expectOrder(page, [105, 'g18', 101, 102, 106, 103, 104])
  send('presence', { userId: 703, online: true })
  await expectOrder(page, [105, 103, 'g18', 101, 102, 106, 104])
  await page.getByRole('searchbox', { name: '搜索昵称或账号' }).fill('测试')
  await expectOrder(page, [103, 'g18', 101, 102, 104])
})

test('较早的群聊排在两位在线好友之间，收到新群消息后移到最前', async t => {
  const earlierGroup = { ...group, lastMessageTime: at(25) }
  const { page, send } = await openChat(t, [earlierGroup])
  await expectOrder(page, [101, 'g18', 102, 103, 104])
  earlierGroup.lastMessageTime = at(45)
  send('group_message', { groupId: 18, msgId: 991, senderId: 702,
    sendTime: earlierGroup.lastMessageTime, msgType: 1, content: '群聊最新消息' })
  await expectOrder(page, ['g18', 101, 102, 103, 104])
})

test('会话列表实时优先显示在线好友和群聊，同档按最新消息排序', async (t) => {
  const { page, friends, send } = await openChat(t)
  const thread = (id) => page.locator(`.conversation-item[data-conversation-id="${id}"]`)
  const header = page.locator('.chat-window__header')
  await expectOrder(page, ['g18', 101, 102, 103, 104])
  await expectPresence(thread(101), 'online')
  await expectPresence(thread(103), 'offline')
  await expectPresence(header, 'online')
  assert.equal(await thread('g18').locator('.is-grayscale').count(), 0)

  await page.getByRole('button', { name: '未读', exact: true }).click()
  await expectOrder(page, ['g18', 103])
  await page.getByRole('button', { name: '@我', exact: true }).click()
  await expectOrder(page, ['g18'])
  await page.getByRole('button', { name: '全部会话', exact: true }).click()

  friends.find((friend) => friend.conversationId === 103).online = true
  send('presence', { userId: 703, online: true })
  await expectOrder(page, [103, 'g18', 101, 102, 104])
  await expectPresence(thread(103), 'online')

  friends.find((friend) => friend.conversationId === 101).online = false
  send('presence', { userId: 701, online: false })
  await expectOrder(page, [103, 'g18', 102, 101, 104])
  await expectPresence(thread(101), 'offline')
  await expectPresence(header, 'offline')

  const updated = friends.find((friend) => friend.conversationId === 102)
  updated.lastMessageTime = at(55)
  send('message', { msgId: 990, conversationId: 102, senderId: 702, receiverId: account.userId,
    sendTime: updated.lastMessageTime, msgType: 1, content: '测试最新消息' })
  await expectOrder(page, [102, 103, 'g18', 101, 104])

  await page.getByRole('searchbox', { name: '搜索昵称或账号' }).fill('测试')
  await expectOrder(page, [102, 103, 'g18', 101, 104])
  await expectPresence(thread(101), 'offline')
  await page.getByRole('button', { name: '清空搜索' }).click()
  await page.getByRole('button', { name: '联系人', exact: true }).click()
  const contacts = page.locator('.contact-item')
  await contacts.nth(3).waitFor()
  assert.deepEqual(await contacts.locator('strong').allTextContents(), ['测试周澄', '测试许晴', '测试林清', '测试莫云'])
  await expectPresence(contacts.nth(2), 'offline')
})

test('漏收离线事件后以新快照校准，暂离与网络未知分别展示', async t => {
  const { page, send } = await openChat(t)
  const row = page.locator('[data-conversation-id="103"]')
  send('presence', { userId: 703, online: true })
  await expectPresence(row, 'online')
  await page.evaluate(async () => {
    const { useImStore } = await import('/src/screen/app/store/im.js')
    await useImStore().loadConversations()
  })
  await expectPresence(row, 'offline')
  send('presence', { userId: 703, online: false, away: true })
  await row.getByText('暂离', { exact: true }).waitFor()
  await expectOrder(page, ['g18', 101, 102, 103, 104])
  await page.context().setOffline(true)
  await row.locator('.im-presence').waitFor({ state: 'hidden' })
  await expectOrder(page, [103, 'g18', 101, 104, 102])
  await page.context().setOffline(false)
  await expectPresence(row, 'offline')
  await expectOrder(page, ['g18', 101, 102, 103, 104])
})

test('置顶小窗中对方输入或离线时，在线状态和标题仍可读', async (t) => {
  const { page, send } = await openChat(t)
  const [pip] = await Promise.all([
    page.context().waitForEvent('page'),
    page.getByRole('button', { name: '切换为小窗' }).click()
  ])
  const header = pip.locator('.chat-window__header')
  await expectPresence(header, 'online')
  send('typing', { conversationId: 101, senderId: 701 })
  await header.getByText('对方正在输入').waitFor()
  await expectPresence(header, 'online')
  send('presence', { userId: 701, online: false })
  await expectPresence(header, 'offline')
  await header.getByText('对方正在输入').waitFor({ state: 'hidden' })
  assert.ok(await header.evaluate((element) => element.scrollWidth <= element.clientWidth))
})

test('正在加载的旧会话快照不会覆盖新到达的状态', async t => {
  const { page, send } = await openChat(t)
  const row = page.locator('[data-conversation-id="103"]')
  let release
  const wait = new Promise(resolve => { release = resolve })
  await page.route('**/screen-api/api/im/conversations**', async route => {
    await wait
    await route.fallback()
  })
  const started = page.waitForRequest('**/screen-api/api/im/conversations**')
  const loading = page.evaluate(async () => {
    const { useImStore } = await import('/src/screen/app/store/im.js')
    await useImStore().loadConversations()
  })
  await started
  send('presence', { userId: 703, online: true })
  await expectPresence(row, 'online')
  release()
  await loading
  await expectPresence(row, 'online')
  await expectOrder(page, [103, 'g18', 101, 102, 104])
})
