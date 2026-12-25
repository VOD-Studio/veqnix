import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'

const account = { userId: 501, userName: 'fixture', nickName: '本地用户', emailVerified: '1' }
const BOT = 8000000000000702
const members = [
  { ...account, status: '0', role: 1 },
  { userId: BOT, nickName: 'Mofu', status: '0', role: 3, bot: true, federationId: 'mofu@peer.example' }
]
const group = {
  groupId: 18, groupName: '联邦试点群', memberCount: 2, myRole: 1,
  federation: { available: true, role: 'owner', archived: false, canManage: true, myAddress: '501@lxq.example' }
}
const draft = (rev, content, extra = {}) => ({
  groupId: 18, memberUserId: BOT, action: 'federation_draft', active: true, ttlMs: 60000,
  draft: { txnId: 'reply-1', rev, content }, ...extra
})
const message = (msgId, content, extra = {}) => ({
  groupId: 18, msgId, senderId: BOT, senderBot: true, senderFederationId: 'mofu@peer.example', senderDisplayName: 'Mofu',
  msgType: 1, content, sendTime: '2026-12-25 10:00:00', federationStatus: 'confirmed', ...extra
})

let run
before(async () => {
  run = await startBrowserTestServer('chat-bot-draft', { channel: process.env.LXQ_BROWSER_CHANNEL || 'msedge' })
})
after(async () => {
  await run?.browser.close()
  await run?.server.close()
})

async function openChat(t, options = {}) {
  const page = await run.browser.newPage({ viewport: { width: 1280, height: 850 }, reducedMotion: options.reducedMotion || 'no-preference' })
  t.after(() => page.close())
  await page.context().addCookies([{ name: 'Admin-Token', value: 'chat-bot-draft-fixture', url: run.baseUrl }])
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
    if (path === '/api/im/groups/18/messages') {
      return reply({ records: [message(20, '更早的一条回复')], pageNum: 1, hasMore: false })
    }
    return reply([])
  })
  await page.goto(`${run.baseUrl}/chat?groupId=18`, { waitUntil: 'commit' })
  const log = page.getByRole('log', { name: '会话记录' })
  await log.getByText('更早的一条回复', { exact: true }).waitFor()
  return { page, log, send }
}

test('其他站点机器人的回复边生成边显示，正式消息原位接替', { timeout: 90_000 }, async (t) => {
  const { log, send } = await openChat(t)
  const rows = log.locator('.message-row')
  assert.equal(await rows.count(), 1)

  send('group_event', { groupId: 18, memberUserId: BOT, active: true, ttlMs: 8000, action: 'federation_typing' })
  send('group_event', draft(1, '可以，'))
  await log.getByText('可以，', { exact: true }).waitFor()
  const bubble = rows.last()
  assert.equal(await bubble.getAttribute('aria-busy'), 'true')
  assert.equal(await bubble.getAttribute('data-msg-id'), null)
  assert.match(await bubble.innerText(), /Mofu[\s\S]*peer\.example[\s\S]*AI 机器人/)
  await bubble.evaluate((element) => { element.dataset.kept = 'yes' })

  // 乱序到达的旧版本不会让正文倒退。
  send('group_event', draft(3, '可以，绿萝很耐阴，'))
  send('group_event', draft(2, '可以，绿萝'))
  await log.getByText('可以，绿萝很耐阴，', { exact: true }).waitFor()

  const full = '可以，绿萝很耐阴，放在没有窗的房间也能活，每周浇一次水就够。'
  send('group_message', message(31, full, { federationTxnId: 'reply-1' }))
  await log.getByText(full, { exact: true }).waitFor()
  assert.equal(await rows.count(), 2)
  assert.equal(await rows.last().getAttribute('data-kept'), 'yes')
  assert.equal(await rows.last().getAttribute('data-msg-id'), '31')
  assert.equal(await rows.last().getAttribute('aria-busy'), null)

  // 迟到的草稿不会再冒出第二个气泡。
  send('group_event', draft(4, '可以，绿萝很耐阴，放在'))
  // 对方中途取消时气泡收起。
  send('group_event', { ...draft(1, '写到一半'), draft: { txnId: 'reply-2', rev: 1, content: '写到一半' } })
  await log.getByText('写到一半', { exact: true }).waitFor()
  send('group_event', { ...draft(2, ''), active: false, draft: { txnId: 'reply-2', rev: 2, content: '' } })
  await log.getByText('写到一半', { exact: true }).waitFor({ state: 'detached' })
  assert.equal(await rows.count(), 2)
})

test('没有草稿的机器人短回复也逐字写出，减少动态效果时直接显示', { timeout: 90_000 }, async (t) => {
  const reply = '这是一条整条到达的回复，长度足够看出逐字写出的过程，写完之前正文是它的前半截。'
  const { page, log, send } = await openChat(t)
  await page.evaluate(() => {
    window.seen = []
    new MutationObserver(() => {
      const rows = document.querySelectorAll('.message-row .message-row__bubble')
      if (rows.length > 1) window.seen.push(rows[rows.length - 1].textContent)
    }).observe(document.body, { subtree: true, childList: true, characterData: true })
  })
  send('group_message', message(31, reply))
  await log.getByText(reply, { exact: true }).waitFor()
  const partial = await page.evaluate((text) => new Set(window.seen.filter((item) => item && item !== text && text.startsWith(item))).size, reply)
  assert.ok(partial >= 3, `只看到 ${partial} 个中间状态`)

  const reduced = await openChat(t, { reducedMotion: 'reduce' })
  reduced.send('group_message', message(32, reply))
  await reduced.log.getByText(reply, { exact: true }).waitFor()
})
