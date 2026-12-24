import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'

const user = { userId: 501, userName: 'fixture', nickName: '测试账号', emailVerified: '1' }
const conversation = { conversationId: 101, peerUserId: 701, peerNickName: '林清' }
const message = (msgId) => ({
  msgId, conversationId: conversation.conversationId, senderId: user.userId,
  receiverId: conversation.peerUserId, msgType: 1, content: `历史消息 ${msgId}`,
  sendTime: new Date(Date.UTC(2026, 10, 24, 8, 0, msgId)).toISOString(), status: 2
})

let run
before(async () => { run = await startBrowserTestServer('chat-visibility-store') })
after(async () => {
  await run?.browser.close()
  await run?.server.close()
})

async function openChat(t, routes) {
  const { browser, baseUrl } = run
  const context = await browser.newContext({ viewport: { width: 1440, height: 900 }, reducedMotion: 'reduce' })
  t.after(() => context.close())
  await context.addCookies([{ name: 'Admin-Token', value: 'chat-visibility-fixture', url: baseUrl }])
  const page = await context.newPage()
  let socket
  const send = (type, data) => socket.send(JSON.stringify({ type, data }))
  await page.routeWebSocket('**/ws/chat', (connection) => {
    socket = connection
    send('ready', { userId: user.userId })
  })
  await page.routeWebSocket('**/ws/game', () => {})
  await context.route('https://fonts.googleapis.com/**', (route) => route.fulfill({ contentType: 'text/css', body: '' }))
  await page.route(/\/(?:screen-api|dev-api)\//, (route) => {
    const request = route.request()
    const url = new URL(request.url())
    const reply = (data) => route.fulfill({ json: { code: 200, data } })
    if (url.pathname.endsWith('/getInfo')) return reply({ user, roles: ['common'], permissions: [] })
    return routes({ url, method: request.method(), reply })
  })
  await page.goto(`${baseUrl}/chat?conversationId=101`)
  return { page, send }
}

function gate() {
  let open
  const wait = new Promise((resolve) => { open = resolve })
  return { open, wait }
}

test('同账号的消息删除跨标签页生效，较早历史加载时不会漏掉消息', { timeout: 45_000 }, async (t) => {
  const messages = Array.from({ length: 35 }, (_, index) => message(index + 1))
  let hiddenMessageId
  const olderHistoryStarted = gate()
  const olderHistoryReleased = gate()
  const { page, send } = await openChat(t, async ({ url: { pathname, searchParams }, reply }) => {
    const visible = messages.filter((item) => item.msgId !== hiddenMessageId)
    if (pathname.endsWith('/api/im/conversations')) {
      const latest = visible.at(-1)
      return reply([{ ...conversation, lastMessageId: latest.msgId, lastMessageType: latest.msgType,
        lastMessageContent: latest.content, lastMessageTime: latest.sendTime }])
    }
    if (pathname.endsWith('/api/im/messages')) {
      const pageNum = Number(searchParams.get('pageNum'))
      const pageSize = Number(searchParams.get('pageSize'))
      if (pageNum === 2 && hiddenMessageId == null) {
        olderHistoryStarted.open()
        await olderHistoryReleased.wait
      }
      const end = visible.length - (pageNum - 1) * pageSize
      return reply({ records: visible.slice(Math.max(0, end - pageSize), end), pageNum, hasMore: end > pageSize })
    }
    return reply([])
  })
  const latest = page.locator('[data-msg-id="35"]')
  await latest.waitFor()

  const earlier = page.evaluate(async () => {
    const { useImStore } = await import('/src/screen/app/store/im.js')
    return useImStore().loadOlder()
  })
  try {
    await olderHistoryStarted.wait
    hiddenMessageId = 35
    send('visibility_changed', { conversationId: 101, messageId: hiddenMessageId, hidden: true })
    await latest.waitFor({ state: 'detached' })
    send('message_ack', messages.at(-1))
  } finally {
    olderHistoryReleased.open()
  }
  await earlier
  const result = await page.evaluate(async () => {
    const { useImStore } = await import('/src/screen/app/store/im.js')
    const im = useImStore()
    await im.loadOlder()
    await im.loadOlder()
    return { ids: im.currentMessages.map((item) => item.msgId), latest: im.currentConversation.lastMessageId }
  })
  assert.deepEqual(result.ids, messages.slice(0, -1).map((item) => item.msgId))
  assert.equal(result.latest, 34)
})

async function verifyReopening(t, fromContacts) {
  let visible = true
  let reopened = false
  let delayNextHistory = false
  const latest = fromContacts ? message(2) : { ...message(2), senderId: conversation.peerUserId, receiverId: user.userId }
  const deleteStarted = gate()
  const deleteReleased = gate()
  const historyStarted = gate()
  const historyReleased = gate()
  const { page, send } = await openChat(t, async ({ url: { pathname }, method, reply }) => {
    if (pathname.endsWith('/api/im/conversations/101') && method === 'DELETE') {
      visible = false
      deleteStarted.open()
      await deleteReleased.wait
      return reply(null)
    }
    if (pathname.endsWith('/api/im/conversation') && method === 'POST') {
      visible = reopened = true
      return reply(conversation)
    }
    if (pathname.endsWith('/api/im/conversations')) return reply(visible ? [conversation] : [])
    if (pathname.endsWith('/api/im/messages')) {
      const records = [reopened ? latest : message(1)]
      if (delayNextHistory) {
        delayNextHistory = false
        historyStarted.open()
        await historyReleased.wait
      }
      return reply({ records, pageNum: 1, hasMore: false })
    }
    return reply([])
  })
  await page.locator('[data-msg-id="1"]').waitFor()
  delayNextHistory = true
  const oldHistory = page.evaluate(async () => {
    const { useImStore } = await import('/src/screen/app/store/im.js')
    return useImStore().loadMessages(101, true)
  })
  await historyStarted.wait
  const deleting = page.evaluate(async () => {
    const { useImStore } = await import('/src/screen/app/store/im.js')
    await useImStore().deleteConversation(101)
  })
  try {
    await deleteStarted.wait
    if (fromContacts) send('visibility_changed', { conversationId: 101, hidden: true })
    else {
      await page.evaluate(async () => {
        const { useImStore } = await import('/src/screen/app/store/im.js')
        await useImStore().loadConversations()
      })
    }
    await page.waitForURL('**/chat')
    if (!fromContacts) {
      visible = reopened = true
      send('message', latest)
      await page.locator('[data-conversation-id="101"]').waitFor()
    }
    await page.evaluate(async (fromContacts) => {
      const { useImStore } = await import('/src/screen/app/store/im.js')
      const im = useImStore()
      if (fromContacts) await im.startConversation(701)
      await im.selectConversation(101)
    }, fromContacts)
    await page.locator('[data-msg-id="2"]').waitFor()
  } finally {
    historyReleased.open()
    deleteReleased.open()
  }
  await Promise.all([oldHistory, deleting])
  const snapshot = await page.evaluate(async () => {
    const { useImStore } = await import('/src/screen/app/store/im.js')
    const im = useImStore()
    return {
      currentId: im.currentConversationId,
      listedIds: im.conversations.map((item) => item.conversationId),
      messages: im.currentMessages.map((item) => item.msgId)
    }
  })
  assert.deepEqual(snapshot, { currentId: 101, listedIds: [101], messages: [2] })
}

test('联系人重开后忽略较早的会话删除与历史响应', { timeout: 45_000 }, async (t) => {
  await verifyReopening(t, true)
})

test('新消息恢复会话后忽略较早的会话删除与历史响应', { timeout: 45_000 }, async (t) => {
  await verifyReopening(t, false)
})
