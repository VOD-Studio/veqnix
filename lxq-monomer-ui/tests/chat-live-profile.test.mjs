import assert from 'node:assert/strict'
import { test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'

test('实时更新单聊双方的气泡头衔、对方资料和在线状态', { timeout: 45_000 }, async (t) => {
  const { browser, server, baseUrl } = await startBrowserTestServer('chat-live-profile')
  t.after(async () => {
    await browser.close()
    await server.close()
  })

  const self = { userId: 501, userName: 'tester', nickName: '测试账号', emailVerified: '1' }
  const peerId = '701'
  const peer = { userId: peerId, userName: 'lin', nickName: '初始昵称', remark: '好友备注', signature: '初始签名', online: true }
  const changed = { ...peer, nickName: '更新后的昵称', avatar: '/statics/updated-avatar.png', signature: '更新后的签名' }
  const title = { titleCode: 'team', titleName: '协作达人', colorKey: 'gold', iconKey: 'star' }
  const myTitle = { ...title, titleCode: 'writer', titleName: '创作搭档' }
  let profile = peer
  let appearance = { avatarFrameId: 'cat', bubbleThemeId: 'cat', titles: [title] }
  let myAppearance = { avatarFrameId: '', bubbleThemeId: '', titleCodes: [myTitle.titleCode], titles: [myTitle], revision: 1 }
  const profileRequests = []
  const context = await browser.newContext({ viewport: { width: 1440, height: 900 }, reducedMotion: 'reduce' })
  await context.addCookies([{ name: 'Admin-Token', value: 'live-profile-fixture', url: baseUrl }])
  const page = await context.newPage()
  let send
  await page.routeWebSocket('**/ws/chat', (socket) => {
    send = (type, data) => socket.send(JSON.stringify({ type, data }))
    send('ready', { userId: self.userId })
  })
  await page.routeWebSocket('**/ws/game', () => {})
  await context.route('https://fonts.googleapis.com/**', (route) => route.fulfill({ contentType: 'text/css', body: '' }))
  await page.route(/\/(?:screen-api|dev-api)\//, (route) => {
    const { pathname } = new URL(route.request().url())
    const reply = (data) => route.fulfill({ json: { code: 200, data } })
    if (pathname.endsWith('/thumb/updated-avatar.png')) return route.fulfill({
      contentType: 'image/svg+xml', body: '<svg xmlns="http://www.w3.org/2000/svg" width="16" height="16"><circle cx="8" cy="8" r="8" fill="#472"/></svg>'
    })
    if (pathname.endsWith('/getInfo')) return reply({ user: self, roles: ['common'], permissions: [] })
    if (pathname.endsWith('/api/im/conversations')) return reply([{
      conversationId: 101, peerUserId: peerId, peerUserName: peer.userName, peerNickName: peer.nickName,
      peerRemark: peer.remark, online: true
    }])
    if (pathname.endsWith('/api/im/messages')) return reply({ records: [
      { msgId: 201, senderId: peerId, receiverId: self.userId, conversationId: 101, msgType: 1,
        content: '正在查看的消息', sendTime: '2026-12-09 10:00:00', status: 2 },
      { msgId: 202, senderId: self.userId, receiverId: peerId, conversationId: 101, msgType: 1,
        content: '我发出的消息', sendTime: '2026-12-09 10:00:01', status: 2 }
    ], pageNum: 1, hasMore: false })
    if (pathname.endsWith('/api/im/appearance/me')) return reply(myAppearance)
    if (pathname.endsWith('/api/im/appearances')) return reply({ [peerId]: appearance })
    const profilePath = pathname.match(/\/api\/im\/users\/(\d+)\/profile$/)
    if (profilePath) {
      profileRequests.push(profilePath[1])
      return reply(profile)
    }
    return reply([])
  })

  await page.goto(`${baseUrl}/chat?conversationId=101`)
  const message = page.locator('.message-row').filter({ hasText: '正在查看的消息' })
  const own = page.locator('.message-row').filter({ hasText: '我发出的消息' })
  const labels = (row) => row.locator('.message-row__sender')
  await message.locator('.chat-bubble[data-bubble-theme="cat"]').waitFor()
  await labels(own).getByText(myTitle.titleName, { exact: true }).waitFor({ timeout: 5000 })
  await labels(message).getByText(title.titleName, { exact: true }).waitFor({ timeout: 5000 })
  assert.equal(await page.locator('.message-row__sender-name, .message-row__role').count(), 0)
  await page.getByRole('button', { name: '查看对方资料' }).click()
  const card = page.locator('.profile-card')
  await card.getByText('初始签名', { exact: true }).waitFor()
  await card.getByText(title.titleName, { exact: true }).waitFor()

  profile = changed
  appearance = { avatarFrameId: 'dog', bubbleThemeId: 'dog', titles: [] }
  send('profile_changed', { userId: '777' })
  send('profile_changed', { userId: peerId })
  send('appearance_changed', { userId: peerId })
  await card.getByText('更新后的签名', { exact: true }).waitFor({ timeout: 5000 })
  await card.getByText('昵称 更新后的昵称', { exact: true }).waitFor()
  await card.locator('img[src$="/thumb/updated-avatar.png?size=s&v=2"]').waitFor()
  await message.locator('.chat-bubble[data-bubble-theme="dog"]').waitFor()
  await message.locator('.pendant-avatar--dog img[src$="/thumb/updated-avatar.png?size=s&v=2"]').waitFor()
  assert.equal(await card.getByText(title.titleName, { exact: true }).count(), 0)
  assert.equal(await labels(message).count(), 0)
  assert.equal(profileRequests.includes('777'), false)

  appearance = { ...appearance, titles: [{ ...title, titleName: '最新头衔' }] }
  send('appearance_changed', { userId: peerId })
  await card.getByText('最新头衔', { exact: true }).waitFor()
  appearance = { ...appearance, titles: [{ ...title, titleName: '管理员改名后的头衔' }] }
  send('appearance_changed', { catalog: true })
  await card.getByText('管理员改名后的头衔', { exact: true }).waitFor()
  const editedTitle = appearance.titles[0]
  appearance = { ...appearance, titles: [] }
  send('appearance_changed', { catalog: true })
  await card.getByText(editedTitle.titleName, { exact: true }).waitFor({ state: 'hidden' })
  appearance = { ...appearance, titles: [editedTitle] }
  send('appearance_changed', { catalog: true })
  await card.getByText(editedTitle.titleName, { exact: true }).waitFor()

  send('presence', { userId: peerId, online: false })
  await card.getByText('离线', { exact: true }).waitFor()
  await page.getByRole('button', { name: '关闭资料卡片' }).click()
  await page.setViewportSize({ width: 390, height: 844 })
  for (const row of [message, own]) {
    const badge = labels(row).locator('.im-title')
    await badge.waitFor()
    const badgeBox = await badge.boundingBox()
    const bubbleBox = await row.locator('.chat-bubble').boundingBox()
    assert.ok(badgeBox && bubbleBox && badgeBox.y + badgeBox.height <= bubbleBox.y &&
      badgeBox.x >= 0 && badgeBox.x + badgeBox.width <= 390)
  }
  myAppearance = { ...myAppearance, titleCodes: [], titles: [], revision: 2 }
  send('appearance_changed', { userId: String(self.userId) })
  await labels(own).waitFor({ state: 'hidden' })
  assert.equal(page.url(), `${baseUrl}/chat?conversationId=101`)
})
