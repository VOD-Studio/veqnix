import assert from 'node:assert/strict'
import { test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'

const account = { userId: 1, userName: 'admin', nickName: '站长', emailVerified: '1' }
const bot = { userId: 8000000000000001, nickName: '远端机器人', federationId: 'helper-bot@peer.example', status: '0', role: 3 }
const group = {
  groupId: 18, groupName: '跨站群', memberCount: 2, myRole: 1,
  federation: { available: true, role: 'owner', archived: false, federationId: 'room@lxq.example', myAddress: '1@lxq.example' }
}
const content = {
  version: 1, kind: 'grant', title: '申请管理这个群', requested_by: 'alice@peer.example', expires_at: '2099-01-01T00:00:00Z',
  answerers: { site_admin: 'lxq.example' },
  blocks: [{ type: 'checks', id: 'functions', label: '功能', options: [{ id: 'member.mute', text: '禁言成员' }], value: ['member.mute'] }],
  actions: [{ id: 'reject', text: '拒绝' }, { id: 'approve', text: '同意', style: 'primary' }]
}

test('站长可以在卡片上答复机器人的申请', { timeout: 90_000 }, async (t) => {
  const { browser, server, baseUrl } = await startBrowserTestServer('chat-federation-card', {
    channel: process.env.LXQ_BROWSER_CHANNEL || undefined
  })
  t.after(async () => { await browser.close(); await server.close() })
  const page = await browser.newPage({ viewport: { width: 390, height: 844 }, reducedMotion: 'reduce' })
  await page.context().addCookies([{ name: 'Admin-Token', value: 'chat-federation-card-fixture', url: baseUrl }])
  await page.addInitScript(() => localStorage.setItem('im-desktop-notify-dismissed', '1'))
  await page.route('https://fonts.googleapis.com/**', (route) => route.fulfill({ contentType: 'text/css', body: '' }))
  await page.routeWebSocket('**/ws/game', () => {})
  await page.routeWebSocket('**/ws/chat', (socket) => socket.send(JSON.stringify({ type: 'ready', data: { userId: 1 } })))
  const answers = []
  const message = {
    groupId: 18, msgId: 31, senderId: bot.userId, senderBot: true, senderFederationId: bot.federationId, msgType: 1,
    content: '[卡片] 申请管理这个群', sendTime: '2026-12-27T00:00:00Z', federationStatus: 'confirmed',
    federationId: '31@lxq.example', federationSeq: 1,
    federationCard: { content, bot: bot.federationId, fallback: '远端机器人申请管理这个群',
      people: { [bot.federationId]: { name: '远端机器人' }, 'alice@peer.example': { name: '爱丽丝' } } }
  }
  await page.route(/\/(?:screen-api|dev-api)\//, (route) => {
    const request = route.request()
    const path = new URL(request.url()).pathname.replace(/^\/(?:screen-api|dev-api)/, '')
    const reply = (data) => route.fulfill({ json: { code: 200, data } })
    if (path.endsWith('/getInfo')) return reply({ user: account, roles: ['admin'], permissions: [] })
    if (path.endsWith('/groups/conversations') || path.endsWith('/groups/contacts')) return reply([group])
    if (path === '/api/im/groups/18' || path === '/api/im/groups/18/conversation') return reply(group)
    if (path.endsWith('/groups/18/members')) return reply([{ ...account, status: '0', role: 1 }, bot])
    if (path.endsWith('/groups/18/messages')) return reply({ records: [message], pageNum: 1, hasMore: false })
    if (path.endsWith('/federation/rooms/18/messages/31/card/answer')) {
      answers.push(request.postDataJSON())
      return answers.length === 1 ? route.fulfill({ json: { code: 500, msg: '这张卡片不归你处理' } }) : reply(null)
    }
    return reply([])
  })
  await page.goto(`${baseUrl}/chat?groupId=18`, { waitUntil: 'commit' })
  const card = page.locator('kizuna-card')
  await card.getByText('申请管理这个群').waitFor({ timeout: 45_000 })
  const approve = card.getByRole('button', { name: '同意', exact: true })
  await approve.click()
  await card.getByText('这张卡片不归你处理').waitFor()
  await approve.click()
  while (answers.length < 2) await page.waitForTimeout(50)
  assert.deepEqual(answers[1], { action: 'approve', values: { functions: ['member.mute'] } })
  if (process.env.CARD_SHOT) await page.screenshot({ path: process.env.CARD_SHOT })
  assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth))
})
