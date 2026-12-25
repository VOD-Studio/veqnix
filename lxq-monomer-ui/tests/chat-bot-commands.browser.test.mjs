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
const commands = [
  { name: '点歌', aliases: ['song'], description: '唱一首', source: '音乐', requiresMention: true },
  { name: 'help', aliases: [], description: '看看能做什么', requiresMention: false }
]

let run
before(async () => {
  run = await startBrowserTestServer('chat-bot-commands', { channel: process.env.LXQ_BROWSER_CHANNEL || 'msedge' })
})
after(async () => {
  await run?.browser.close()
  await run?.server.close()
})

test('键入 / 列出其他站点机器人的命令并补全', { timeout: 90_000 }, async (t) => {
  const page = await run.browser.newPage({ viewport: { width: 1280, height: 850 }, reducedMotion: 'reduce' })
  t.after(() => page.close())
  await page.context().addCookies([{ name: 'Admin-Token', value: 'chat-bot-commands-fixture', url: run.baseUrl }])
  await page.addInitScript(() => localStorage.setItem('im-desktop-notify-dismissed', '1'))
  await page.route('https://fonts.googleapis.com/**', (route) => route.fulfill({ contentType: 'text/css', body: '' }))
  await page.routeWebSocket('**/ws/game', () => {})
  const sent = []
  await page.routeWebSocket('**/ws/chat', (connection) => {
    connection.send(JSON.stringify({ type: 'ready', data: { userId: account.userId } }))
    connection.onMessage((raw) => {
      const frame = JSON.parse(String(raw))
      if (frame.type === 'heartbeat') connection.send(JSON.stringify({ type: 'heartbeat_ack', data: {} }))
      if (frame.type === 'group_chat') sent.push(frame.data || frame)
    })
  })
  let lookups = 0
  await page.route(/\/(?:screen-api|dev-api)\//, (route) => {
    const path = new URL(route.request().url()).pathname.replace(/^\/(?:screen-api|dev-api)/, '')
    const reply = (data) => route.fulfill({ json: { code: 200, data } })
    if (path.endsWith('/getInfo')) return reply({ user: account, roles: ['common'], permissions: [] })
    if (path === '/api/im/groups/conversations' || path === '/api/im/groups/contacts') return reply([group])
    if (path === '/api/im/groups/18' || path === '/api/im/groups/18/conversation') return reply(group)
    if (path === '/api/im/groups/18/members') return reply(members)
    if (path === '/api/im/groups/18/messages') return reply({ records: [], pageNum: 1, hasMore: false })
    if (path === '/api/im/groups/18/federation/bot-commands') {
      lookups += 1
      return reply([{ userId: BOT, commands }])
    }
    return reply([])
  })
  await page.goto(`${run.baseUrl}/chat?groupId=18`, { waitUntil: 'commit' })
  const input = page.getByRole('textbox', { name: '消息内容' })
  await input.click()
  await page.waitForTimeout(300)
  assert.equal(lookups, 0)

  await input.pressSequentially('/')
  const menu = page.getByRole('listbox', { name: '机器人命令' })
  await menu.waitFor()
  assert.deepEqual(await menu.getByRole('option').evaluateAll((items) => items.map((item) => item.innerText.split('\n')[0])), ['/点歌', '/help'])
  const first = await menu.getByRole('option').first().getAttribute('id')
  assert.equal(await input.getAttribute('aria-activedescendant'), first)
  assert.equal(await input.evaluate((element) => element === document.activeElement), true)
  if (process.env.LXQ_SCREENSHOT) await page.screenshot({ path: process.env.LXQ_SCREENSHOT })

  // 不要求 @ 的命令只补全名称。
  await input.press('ArrowDown')
  await input.press('Enter')
  assert.equal(await input.inputValue(), '/help ')
  await menu.waitFor({ state: 'detached' })

  // 要求 @ 的命令补上提及，回车不会误发。
  await input.fill('')
  await input.pressSequentially('/so')
  await menu.getByRole('option').first().click()
  assert.equal(await input.inputValue(), '@Mofu /点歌 ')
  assert.equal(sent.length, 0)

  // 已经 @ 过时不重复添加；Esc 关闭后继续输入不再弹出。
  await input.fill('')
  await input.pressSequentially('@Mofu /点')
  await input.press('Enter')
  assert.equal(await input.inputValue(), '@Mofu /点歌 ')
  await input.fill('')
  await input.pressSequentially('/')
  await menu.waitFor()
  await input.press('Escape')
  await menu.waitFor({ state: 'detached' })
  await input.pressSequentially('h')
  assert.equal(await menu.count(), 0)
  assert.equal(await input.inputValue(), '/h')

  // 句中的斜杠不触发。
  await input.fill('')
  await input.pressSequentially('2026/1')
  assert.equal(await menu.count(), 0)
  assert.equal(lookups, 1)
})
