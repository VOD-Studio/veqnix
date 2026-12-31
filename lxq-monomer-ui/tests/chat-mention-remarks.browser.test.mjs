import assert from 'node:assert/strict'
import { test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'

const viewers = [
  { userId: 501, userName: 'sender', nickName: '发送者', remark: '私人备注A' },
  { userId: 502, userName: 'recipient', nickName: '收件人', remark: '私人备注B' },
  { userId: 503, userName: 'observer', nickName: '旁观者' }
]
const group = { groupId: 18, groupName: '备注验收群', memberCount: 4, myRole: 3 }
const messageLog = (page) => page.getByRole('log', { name: '会话记录' })

function outgoingMessage(msgId, content, extra = {}) {
  return { groupId: group.groupId, msgId, msgType: 1, senderId: viewers[0].userId, content, status: 0,
    sendTime: new Date().toISOString(), ...extra }
}

async function openViewer(t, { browser, baseUrl }, viewer, socketOpened, receiveFrame, history, target, extras = []) {
  const conversation = target.federationId
    ? { ...group, federation: { available: true, role: 'owner', federationId: 'room@lxq.example' } }
    : group
  const page = await browser.newPage({ viewport: { width: 1200, height: 800 }, reducedMotion: 'reduce' })
  t.after(() => page.close())
  await page.context().addCookies([{ name: 'Admin-Token', value: `mention-fixture-${viewer.userId}`, url: baseUrl }])
  await page.addInitScript(() => localStorage.setItem('im-desktop-notify-dismissed', '1'))
  await page.route('https://fonts.googleapis.com/**', (route) => route.fulfill({ contentType: 'text/css', body: '' }))
  await page.routeWebSocket('**/ws/game', () => {})
  await page.routeWebSocket('**/ws/chat', (socket) => {
    const send = (type, data) => socket.send(JSON.stringify({ type, data }))
    socketOpened(viewer.userId, send)
    send('ready', { userId: viewer.userId })
    socket.onMessage((raw) => {
      const frame = JSON.parse(String(raw))
      if (frame.type === 'heartbeat') send('heartbeat_ack', {})
      if (frame.type === 'group_message') receiveFrame(frame.data)
    })
  })
  await page.route(/\/(?:screen-api|dev-api)\//, (route) => {
    const { pathname } = new URL(route.request().url())
    const path = pathname.replace(/^\/(?:screen-api|dev-api)/, '')
    const reply = (data) => route.fulfill({ json: { code: 200, data } })
    if (path.endsWith('/getInfo')) return reply({
      user: { userId: viewer.userId, userName: viewer.userName, nickName: viewer.nickName, emailVerified: '1' },
      roles: ['common'], permissions: []
    })
    if (path === '/api/im/users/remarks') return reply(viewer.remark ? [{ userId: target.userId, remark: viewer.remark }] : [])
    if (path === '/api/im/groups/conversations') {
      const lastMessage = history.at(-1)
      return reply([{
        ...conversation,
        lastMessageType: lastMessage.msgType,
        lastMessageContent: lastMessage.content,
        lastMessageMentionList: lastMessage.mentionList
      }])
    }
    if (path === '/api/im/groups/contacts') return reply([conversation])
    if (path === '/api/im/groups/18' || path === '/api/im/groups/18/conversation') return reply(conversation)
    if (path === '/api/im/groups/18/members') return reply([
      ...extras,
      ...viewers.map(({ userId, userName, nickName }) => ({ userId, userName, nickName, status: '0', role: 3 })),
      { ...target, status: '0', role: 3, remark: viewer.remark || target.nickName }
    ])
    if (path === '/api/im/groups/18/messages') return reply({ records: history, hasMore: false })
    return reply([])
  })
  await page.goto(`${baseUrl}/chat?groupId=18`, { waitUntil: 'domcontentloaded' })
  await messageLog(page).waitFor()
  await page.locator('.chat-window__connection.is-connected').waitFor()
  return page
}

const local = { userId: 701, userName: 'friend', nickName: '个人昵称', groupNickname: '公开群名片C' }
const remote = { userId: 8000000000000001, federationId: 'friend@peer.example', nickName: '远端昵称' }
for (const target of [local, { ...remote, groupNickname: '跨站群名片' }, remote]) {
  test(`群提及只共享公开名称，按各自备注显示，无备注显示${target.groupNickname || target.nickName}`,
    { timeout: 60_000 }, (t) => checkMentionViews(t, target))
}

async function checkMentionViews(t, target) {
  const snapshot = { userId: target.userId, nickName: target.groupNickname || target.nickName }
  const run = await startBrowserTestServer('chat-mention-remarks', { channel: process.env.LXQ_BROWSER_CHANNEL || 'msedge' })
  t.after(async () => {
    await run.browser.close()
    await run.server.close()
  })
  const sockets = new Map()
  let receiveFrame
  const outgoing = new Promise((resolve) => { receiveFrame = resolve })
  const approval = outgoingMessage(199, JSON.stringify({
    targetId: String(target.userId), targetName: target.nickName, targetFederationId: target.federationId,
    targetAvatar: '/apple-touch-icon.png', initiatorId: '501', groupId: '18', token: '11aa22bb',
    action: 'mute', title: '确认禁言', expiresAtMs: Date.now() + 180000
  }), { msgType: 13, senderBot: true, senderId: -2 })
  const history = [approval, outgoingMessage(201, `旧消息 @${snapshot.nickName} 请核对`, { mentionList: [snapshot] })]
  const pages = await Promise.all(viewers.map((viewer) => openViewer(t, run, viewer,
    (id, send) => sockets.set(id, send), receiveFrame, history, target)))

  const displayName = (viewer) => viewer.remark || snapshot.nickName
  for (const [index, page] of pages.entries()) {
    const card = page.getByRole('group', { name: '机器人操作确认' })
    await card.locator('.target').getByText(displayName(viewers[index]), { exact: true }).waitFor({ timeout: 6000 })
    assert.equal(await card.locator('.target img').count(), 1)
    assert.equal(await card.getByText('确认执行').count(), index === 0 ? 1 : 0)
  }
  const row = (page, id) => messageLog(page).locator(`[data-msg-id="${id}"]`)
  const expectName = async (page, id, viewer) => {
    const message = row(page, id)
    const mention = message.locator('.message-row__mention')
    await mention.filter({ hasText: new RegExp(`^@${displayName(viewer)}$`) }).waitFor()
    assert.equal(await mention.count(), 1)
    if (viewer.userId !== viewers[0].userId) assert.doesNotMatch(await message.innerText(), /私人备注A/)
  }
  const expectPreview = async (page, viewer, text) => {
    const preview = page.locator('.conversation-item').filter({ hasText: group.groupName })
      .locator('.conversation-item__bottom small')
    await preview.getByText(text.replace(`@${snapshot.nickName}`, `@${displayName(viewer)}`), { exact: false }).waitFor()
  }

  const sender = pages[0]
  const input = sender.getByRole('textbox', { name: '消息内容' })
  const prefix = '😀 请 '
  const literal = `保留字面文本 @${snapshot.nickName}`
  await input.fill(prefix + '@')
  await sender.getByRole('option', { name: new RegExp(viewers[0].remark) }).click()
  assert.equal(await input.inputValue(), `${prefix}@${viewers[0].remark} `)
  await sender.keyboard.insertText(literal)
  await sender.getByRole('button', { name: '发送消息', exact: true }).click()
  const frame = await outgoing
  const publicToken = `@${snapshot.nickName}`
  const range = { userId: target.userId, start: prefix.length, end: prefix.length + publicToken.length }
  assert.equal(frame.content, `${prefix}${publicToken} ${literal}`)
  assert.doesNotMatch(JSON.stringify(frame), /私人备注A/)
  assert.deepEqual(frame.mentionRanges, [range])
  await messageLog(sender).locator('.message-row').filter({ hasText: literal }).locator('.message-row__mention')
    .filter({ hasText: /^@私人备注A$/ }).waitFor()

  const settled = outgoingMessage(202, frame.content, { clientMsgId: frame.clientMsgId,
    mentionList: [{ ...range, nickName: snapshot.nickName }] })
  history.push(settled)
  for (const viewer of viewers) {
    sockets.get(viewer.userId)(viewer.userId === viewers[0].userId ? 'group_message_ack' : 'group_message', settled)
  }
  await Promise.all(pages.map(async (page, index) => {
    const viewer = viewers[index]
    await expectName(page, 202, viewer)
    await row(page, 202).getByText(literal, { exact: false }).waitFor()
    await expectName(page, 201, viewer)
    await expectPreview(page, viewer, settled.content)
    await page.reload({ waitUntil: 'domcontentloaded' })
    await expectName(page, 202, viewer)
    await expectPreview(page, viewer, settled.content)
  }))
}

test('反复艾特机器人，手输和点选都发送相同的真实成员身份，重名不自动绑定', { timeout: 60_000 }, async (t) => {
  const run = await startBrowserTestServer('chat-mention-bot', { channel: process.env.LXQ_BROWSER_CHANNEL || 'msedge' })
  t.after(async () => {
    await run.browser.close()
    await run.server.close()
  })
  const target = { userId: 413, userName: 'test2', nickName: '作者甲', groupNickname: '小北' }
  const extras = [
    { userId: -2, nickName: '云小助', role: 4, bot: true, status: '0' },
    { userId: 414, nickName: '作者乙', groupNickname: '小北', status: '0', role: 3 }
  ]
  const history = [outgoingMessage(300, '开始')]
  let acknowledge
  let receive
  const page = await openViewer(t, run, viewers[0], (_, send) => { acknowledge = send },
    frame => receive(frame), history, target, extras)
  const input = page.getByRole('textbox', { name: '消息内容' })
  const ids = new Set()
  const frames = []
  for (const name of ['私人备注A', '作者甲', '作者乙', '私人备注A', '小北', '点选']) {
    const outgoing = new Promise(resolve => { receive = resolve })
    if (name === '点选') {
      await input.fill('@云小助 帮我看看 @')
      await page.getByRole('option', { name: /私人备注A/ }).click()
      await page.keyboard.insertText('最近发了什么帖子，只说标题')
    } else {
      await input.fill('@云小助 帮我看看 @' + name + ' 最近发了什么帖子，只说标题')
    }
    await page.getByRole('button', { name: '发送消息', exact: true }).click()
    const frame = await outgoing
    assert.equal(frame.content, '@云小助 帮我看看 @小北 最近发了什么帖子，只说标题')
    assert.doesNotMatch(JSON.stringify(frame), /私人备注A/)
    const expected = name === '小北' ? [-2] : [-2, name === '作者乙' ? 414 : 413]
    assert.deepEqual(frame.mentionUserIds, expected)
    assert.deepEqual(frame.mentionRanges.map(m => m.userId), expected)
    assert.equal(new Set(frame.mentionRanges.map(m => frame.content.slice(m.start, m.end))).size, expected.length)
    if (expected.length === 2) assert.equal(frame.content.slice(frame.mentionRanges[1].start, frame.mentionRanges[1].end), '@小北')
    assert.ok(!ids.has(frame.clientMsgId))
    ids.add(frame.clientMsgId)
    frames.push(frame)
    acknowledge('group_message_ack', outgoingMessage(300 + ids.size, frame.content, {
      clientMsgId: frame.clientMsgId,
      mentionList: frame.mentionRanges.map(m => ({ ...m, nickName: m.userId === -2 ? '云小助' : '小北' }))
    }))
  }
  // 供显式启用的 GroupBotLiveIT 重放这些合成数据，不写入真实聊天。
  if (process.env.LXQ_BOT_FRAME_FILE) {
    const { writeFile } = await import('node:fs/promises')
    await writeFile(process.env.LXQ_BOT_FRAME_FILE, JSON.stringify(frames), { flag: 'wx' })
  }
})

test('跨站 AI 只显示远端资料，支持从资料卡 @，不请求本站 AI', async t => {
  const run = await startBrowserTestServer('remote-bot-profile')
  t.after(async () => { await run.browser.close(); await run.server.close() })
  const bot = { userId: 8000000000000003, nickName: '远站助手', bot: true, role: 4,
    status: '0', federationId: 'assistant@peer.example' }
  const reply = outgoingMessage(201, '有什么需要帮忙的？', { senderId: bot.userId, senderBot: true, senderFederationId: bot.federationId })
  const page = await openViewer(t, run, viewers[0], () => {}, () => {}, [reply], remote, [bot])
  let requests = 0
  await page.route('**/api/im/global-bot/info', route => { requests++; return route.abort() })
  await page.getByRole('button', { name: '查看 AI 资料 · 远站助手' }).click({ timeout: 6000 })
  const profile = page.getByRole('dialog', { name: 'AI 资料' })
  await profile.getByText('跨站 AI · peer.example').waitFor({ timeout: 6000 })
  assert.equal(await profile.getByText('发消息').count(), 0)
  await profile.getByText('@ 提问').click()
  assert.match(await page.locator('.chat-window textarea').first().inputValue(), /@远站助手/)
  assert.equal(requests, 0)
})

test('跨站引用按群身份显示旧快照中的机器人和成员，不改变正文提及或普通邮箱', async t => {
  const run = await startBrowserTestServer('federated-quote-mentions')
  t.after(async () => { await run.browser.close(); await run.server.close() })
  const bot = { userId: -2, nickName: '小爱同学', bot: true, role: 4, status: '0' }
  const quote = (msgId, quoteId, quoteText) => outgoingMessage(msgId, JSON.stringify({
    quoteId, quoteSender: '发送者', quoteText, text: '@收件人 回复'
  }), { msgType: 5, senderId: remote.userId, senderFederationId: remote.federationId,
    mentionList: [{ userId: 502, nickName: '收件人', start: 0, end: 4 }] })
  const history = [
    outgoingMessage(211, '[表情·不看]看看@小爱同学'),
    quote(212, 211, '[表情·不看]看看@lxq-bot-room@lxq.example'),
    quote(213, 199, '@friend@peer.example @501@lxq.example @lxq-bot-room@lxq.example'),
    quote(214, 198, 'foo@friend@peer.example @friend@peer.example.org @lxq-bot-wrong@lxq.example')
  ]
  const page = await openViewer(t, run, viewers[1], () => {}, () => {}, history, remote, [bot])
  const preview = id => page.locator('[data-msg-id="' + id + '"] .message-row__quoted')
  await preview(212).locator('.im-face[aria-label="不看"]').waitFor({ timeout: 10000 })
  assert.match(await preview(212).innerText(), /看看@小爱同学/)
  assert.match(await preview(213).innerText(), /@私人备注B @发送者 @小爱同学/)
  assert.match(await preview(214).innerText(), /foo@friend@peer.example @friend@peer.example.org @lxq-bot-wrong@lxq.example/)
  assert.equal(await page.locator('[data-msg-id="212"] .message-row__mention.is-me').innerText(), '@收件人')
})
