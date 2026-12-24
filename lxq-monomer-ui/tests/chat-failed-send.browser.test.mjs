import assert from 'node:assert/strict'
import { test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'

const account = { userId: 501, userName: 'fixture', nickName: '测试账号', emailVerified: '1' }
const group = {
  groupId: 18, groupName: '跨站测试群', memberCount: 2, myRole: 1,
  federation: { role: 'owner', federationId: 'room@lxq.example', available: true, archived: false }
}

test('跨站群待重发消息可逐条删除，保留其他待发消息及随后确认的消息', { timeout: 60_000 }, async (t) => {
  const { browser, server, baseUrl } = await startBrowserTestServer('chat-failed-send', {
    channel: process.env.LXQ_BROWSER_CHANNEL || 'msedge'
  })
  t.after(async () => {
    await browser.close()
    await server.close()
  })
  const page = await browser.newPage({ viewport: { width: 1280, height: 850 }, reducedMotion: 'reduce' })
  page.setDefaultTimeout(8_000)
  await page.context().addCookies([{ name: 'Admin-Token', value: 'chat-failed-send-fixture', url: baseUrl }])
  await page.addInitScript(() => {
    localStorage.setItem('im-desktop-notify-dismissed', '1')
    const deleteRecord = IDBObjectStore.prototype.delete
    IDBObjectStore.prototype.delete = function (key) {
      if (this.name === 'pendingImages' && key === 'discard-video' && sessionStorage.getItem('abort-draft-delete')) {
        sessionStorage.removeItem('abort-draft-delete')
        this.transaction.abort()
        return
      }
      return deleteRecord.call(this, key)
    }
  })
  await page.route('https://fonts.googleapis.com/**', (route) => route.fulfill({ contentType: 'text/css', body: '' }))
  await page.routeWebSocket('**/ws/game', () => {})
  const outgoing = []
  const deletionRequests = []
  let currentSocket
  let reportMessage
  const submitted = new Promise((resolve) => { reportMessage = resolve })
  await page.routeWebSocket('**/ws/chat', (socket) => {
    currentSocket = socket
    socket.send(JSON.stringify({ type: 'ready', data: { userId: account.userId } }))
    socket.onMessage((raw) => {
      const frame = JSON.parse(String(raw))
      if (frame.type === 'heartbeat') socket.send(JSON.stringify({ type: 'heartbeat_ack', data: {} }))
      if (frame.type === 'group_message') {
        outgoing.push(frame.data)
        reportMessage(frame.data)
      }
    })
  })
  await page.route(/\/(?:screen-api|dev-api)\//, (route) => {
    const request = route.request()
    const path = new URL(request.url()).pathname.replace(/^\/(?:screen-api|dev-api)/, '')
    const reply = (data) => route.fulfill({ json: { code: 200, data } })
    if (request.method() === 'DELETE') deletionRequests.push(path)
    if (path.endsWith('/getInfo')) return reply({ user: account, roles: ['common'], permissions: [] })
    if (path.endsWith('/groups/conversations') || path.endsWith('/groups/contacts')) return reply([group])
    if (path === '/api/im/groups/18' || path === '/api/im/groups/18/conversation') return reply(group)
    if (path.endsWith('/groups/18/members')) return reply([{ ...account, status: '0', role: 1 }])
    if (path.endsWith('/groups/18/messages')) return reply({ records: [], pageNum: 1, hasMore: false })
    return reply([])
  })

  await page.route('**/fixture-seed', (route) => route.fulfill({ contentType: 'text/html', body: '<!doctype html>' }))
  await page.goto(`${baseUrl}/fixture-seed`)
  await page.evaluate(async ({ ownerId }) => {
    const db = await new Promise((resolve, reject) => {
      const setup = indexedDB.open('lxq-im', 1)
      setup.onupgradeneeded = () => setup.result.createObjectStore('pendingImages', { keyPath: 'clientMsgId' })
      setup.onsuccess = () => resolve(setup.result)
      setup.onerror = () => reject(setup.error)
    })
    const transaction = db.transaction('pendingImages', 'readwrite')
    const store = transaction.objectStore('pendingImages')
    const common = { ownerId, conversationId: 'g18', groupId: 18, sendTime: '2026-12-11T12:00:00Z' }
    store.put({ ...common, clientMsgId: 'discard-video', msgType: 6, error: '发送中断，请重发' })
    store.put({ ...common, clientMsgId: 'keep-voice', msgType: 3, error: '另一条语音等待重发' })
    store.put({ ...common, clientMsgId: 'discard-stack-a', msgType: 2, error: '删除第一张失败图片',
      batch: { id: 'fixture-batch', i: 0, n: 2 } })
    store.put({ ...common, clientMsgId: 'discard-stack-b', msgType: 2, error: '保留第二张失败图片',
      batch: { id: 'fixture-batch', i: 1, n: 2 } })
    await new Promise((resolve, reject) => {
      transaction.oncomplete = resolve
      transaction.onerror = () => reject(transaction.error)
    })
    db.close()
  }, { ownerId: account.userId })

  const chatUrl = `${baseUrl}/chat?groupId=18`
  await page.clock.install()
  await page.goto(chatUrl, { waitUntil: 'commit' })
  const failedVideo = page.locator('.message-row').filter({ hasText: '视频上传失败' })
  await failedVideo.getByRole('button', { name: '重发', exact: true }).waitFor({ state: 'visible' })
  const discard = failedVideo.getByRole('button', { name: '删除失败消息', exact: true })
  await discard.click({ timeout: 3_000 })
  const dialogue = page.getByRole('dialog', { name: '删除失败消息' })
  await dialogue.getByRole('button', { name: '取消', exact: true }).click()
  await page.evaluate(() => sessionStorage.setItem('abort-draft-delete', '1'))
  await discard.click()
  await dialogue.getByRole('button', { name: '删除', exact: true }).click()
  await page.getByText('无法删除本地待重发记录，请稍后重试。', { exact: true }).waitFor({ timeout: 3_000 })
  assert.equal(await failedVideo.getByRole('button', { name: '重发', exact: true }).isEnabled(), true)
  await discard.click()
  await dialogue.getByRole('button', { name: '删除', exact: true }).click()
  await failedVideo.waitFor({ state: 'detached' })
  const otherDraft = page.locator('.message-row__status').filter({ hasText: '另一条语音等待重发' })
  await otherDraft.waitFor()

  await page.getByRole('button', { name: '展开 2', exact: true }).click()
  await page.locator('.imgstack__cell').first().getByRole('button', { name: '删除失败消息' }).click()
  await dialogue.getByRole('button', { name: '删除', exact: true }).click()
  const remainingImage = page.locator('.message-row__overlay-error').filter({ hasText: '保留第二张失败图片' })
  await remainingImage.waitFor()
  assert.deepEqual(deletionRequests, [])
  assert.deepEqual(outgoing, [])

  await page.setViewportSize({ width: 390, height: 844 })
  await page.goto(chatUrl, { waitUntil: 'commit' })
  await otherDraft.waitFor()
  await remainingImage.waitFor()
  assert.equal(await failedVideo.count(), 0)

  await page.getByRole('textbox', { name: '消息内容' }).fill('服务器随后确认的文字')
  await page.getByRole('button', { name: '发送消息' }).click()
  const pending = await submitted
  const textRow = page.locator('.message-row').filter({ hasText: '服务器随后确认的文字' })
  await page.clock.fastForward(30_500)
  await textRow.getByRole('button', { name: '删除失败消息', exact: true }).click()
  await dialogue.getByRole('button', { name: '删除', exact: true }).click()
  await textRow.waitFor({ state: 'detached' })

  currentSocket.send(JSON.stringify({ type: 'group_message_ack', data: {
    ...pending, msgId: 73, senderId: account.userId, sendTime: new Date().toISOString()
  } }))
  await textRow.waitFor({ state: 'visible' })
  assert.equal(await textRow.getByRole('button', { name: '删除失败消息', exact: true }).count(), 0)
  assert.equal(outgoing.length, 1)
  assert.deepEqual(deletionRequests, [])
})
