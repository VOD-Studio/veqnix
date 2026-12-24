import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'

const account = { userId: 501, userName: 'fixture', nickName: '本地用户', emailVerified: '1' }
const member = (userId, nickName, extra = {}) => ({ userId, nickName, status: '0', role: 3, ...extra })
const members = [
  { ...account, status: '0', role: 1 },
  member(502, '张三'), member(503, '李四'),
  member(702, '远端用户', { federationId: 'alice@peer.example' })
]
const group = {
  groupId: 18, groupName: '联邦试点群', memberCount: members.length, myRole: 1,
  federation: { available: true, role: 'owner', archived: false, canManage: true, myAddress: '501@lxq.example' }
}
const typing = (memberUserId, active) => ({
  groupId: 18, memberUserId, active, ttlMs: 8000, action: 'federation_typing'
})

let run
before(async () => {
  run = await startBrowserTestServer('chat-group-typing', {
    channel: process.env.LXQ_BROWSER_CHANNEL || 'msedge'
  })
})
after(async () => {
  await run?.browser.close()
  await run?.server.close()
})

test('群输入提示点名到成员：多人按序列出，停手或发出消息只清自己', { timeout: 90_000 }, async (t) => {
  const page = await run.browser.newPage({ viewport: { width: 1280, height: 850 }, reducedMotion: 'reduce' })
  t.after(() => page.close())
  page.setDefaultTimeout(15_000)
  await page.context().addCookies([{ name: 'Admin-Token', value: 'chat-group-typing-fixture', url: run.baseUrl }])
  await page.addInitScript(() => localStorage.setItem('im-desktop-notify-dismissed', '1'))
  await page.route('https://fonts.googleapis.com/**', (route) => route.fulfill({ contentType: 'text/css', body: '' }))
  await page.routeWebSocket('**/ws/game', () => {})
  let socket
  const send = (type, data) => socket.send(JSON.stringify({ type, data }))
  await page.routeWebSocket('**/ws/chat', (connection) => {
    socket = connection
    send('ready', { userId: account.userId })
    connection.onMessage((raw) => {
      if (JSON.parse(String(raw)).type === 'heartbeat') send('heartbeat_ack', {})
    })
  })
  await page.route(/\/(?:screen-api|dev-api)\//, (route) => {
    const path = new URL(route.request().url()).pathname.replace(/^\/(?:screen-api|dev-api)/, '')
    const reply = (data) => route.fulfill({ json: { code: 200, data } })
    if (path.endsWith('/getInfo')) return reply({ user: account, roles: ['common'], permissions: [] })
    if (path === '/api/im/groups/conversations' || path === '/api/im/groups/contacts') return reply([group])
    if (path === '/api/im/groups/18' || path === '/api/im/groups/18/conversation') return reply(group)
    if (path === '/api/im/groups/18/members') return reply(members)
    if (path === '/api/im/groups/18/messages') return reply({ records: [], pageNum: 1, hasMore: false })
    return reply([])
  })

  await page.goto(`${run.baseUrl}/chat?groupId=18`, { waitUntil: 'commit' })
  const header = page.locator('.chat-window__header')
  // 成员名录到位后再发输入事件，称呼才有据可查。
  const count = header.getByText(`共 ${members.length} 人`)
  await count.waitFor()
  const indicator = header.locator('.chat-window__typing')
  assert.equal(await indicator.count(), 0)

  send('group_event', typing(702, true))
  await page.getByText('远端用户正在输入', { exact: true }).waitFor()
  send('group_event', typing(502, true))
  await page.getByText('张三、远端用户正在输入', { exact: true }).waitFor()
  send('group_event', typing(503, true))
  await page.getByText('张三、李四等 3 人正在输入', { exact: true }).waitFor()
  // 宽屏下人数说明与点名并存。
  assert.equal(await count.isVisible(), true)

  // 张三把消息发出来：只清张三，还在输入的李四和远端用户照常显示。
  send('group_message', { groupId: 18, msgId: 31, senderId: 502, msgType: 1, content: '我先发了', sendTime: '2026-12-24 10:00:00' })
  await page.getByRole('log', { name: '会话记录' }).getByText('我先发了', { exact: true }).waitFor()
  await page.getByText('李四、远端用户正在输入', { exact: true }).waitFor()
  send('group_event', typing(503, false))
  await page.getByText('远端用户正在输入', { exact: true }).waitFor()

  // 名录里查不到的成员不显示 ID：能点名的人照常列出，人数照算；都查不到才退回「有人 / 多人」。
  send('group_event', typing(999, true))
  await page.getByText('远端用户等 2 人正在输入', { exact: true }).waitFor()
  send('group_event', typing(702, false))
  await page.getByText('有人正在输入', { exact: true }).waitFor()
  send('group_event', typing(998, true))
  await page.getByText('多人正在输入', { exact: true }).waitFor()
  send('group_event', typing(998, false))
  send('group_event', typing(999, false))
  await indicator.waitFor({ state: 'hidden' })

  // 窄屏副行放不下两段：点名顶替人数说明并占满整行，停手后人数说明恢复；副行不横向溢出。
  await page.setViewportSize({ width: 375, height: 812 })
  for (const id of [502, 503, 702]) send('group_event', typing(id, true))
  await page.getByText('张三、李四等 3 人正在输入', { exact: true }).waitFor()
  await count.waitFor({ state: 'hidden' })
  assert.ok(await indicator.evaluate((element) => {
    const row = element.parentElement
    return row.scrollWidth <= row.clientWidth && element.clientWidth >= row.clientWidth - 1
  }))
  for (const id of [502, 503, 702]) send('group_event', typing(id, false))
  await indicator.waitFor({ state: 'hidden' })
  await count.waitFor()
})
