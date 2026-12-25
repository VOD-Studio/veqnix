import assert from 'node:assert/strict'
import { test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'

const account = { userId: 501, userName: 'fixture', nickName: '本地用户', emailVerified: '1' }
const group = { groupId: 18, groupName: '露营群', memberCount: 3, myRole: 3, unreadCount: 0 }
const person = (userId, displayName) => ({ userId, displayName, confirmed: false })
const task = {
  taskId: 77, groupId: 18, creatorId: 602, creatorName: '测试林清', title: '出发前要带齐', status: 0,
  total: 2, confirmedCount: 0, pendingCount: 2, myConfirmed: false, itemDoneCount: 0,
  confirms: [person(501, '本地用户'), person(602, '测试林清')],
  items: [
    { itemId: 1, content: '炉子', assigneeId: 501, assigneeName: '本地用户', done: false },
    { itemId: 2, content: '帐篷', assigneeId: 602, assigneeName: '测试林清', done: false },
    { itemId: 3, content: '饮用水', assigneeId: null, done: false }
  ]
}

test('群任务清单只能勾选自己负责或无人负责的项，他人勾选后实时更新', { timeout: 90_000 }, async (t) => {
  const { browser, server, baseUrl } = await startBrowserTestServer('chat-task-items')
  t.after(async () => {
    await browser.close()
    await server.close()
  })
  const page = await browser.newPage({ viewport: { width: 1280, height: 850 }, reducedMotion: 'reduce' })
  page.setDefaultTimeout(8_000)
  await page.context().addCookies([{ name: 'Admin-Token', value: 'chat-task-items-fixture', url: baseUrl }])
  await page.addInitScript(() => localStorage.setItem('im-desktop-notify-dismissed', '1'))
  await page.route('https://fonts.googleapis.com/**', (route) => route.fulfill({ contentType: 'text/css', body: '' }))
  await page.routeWebSocket('**/ws/game', () => {})
  let chatSocket
  await page.routeWebSocket('**/ws/chat', (socket) => {
    chatSocket = socket
    socket.send(JSON.stringify({ type: 'ready', data: { userId: account.userId } }))
  })
  const updates = []
  await page.route(/\/(?:screen-api|dev-api)\//, (route) => {
    const request = route.request()
    const path = new URL(request.url()).pathname.replace(/^\/(?:screen-api|dev-api)/, '')
    const reply = (data) => route.fulfill({ json: { code: 200, data } })
    if (path.endsWith('/getInfo')) return reply({ user: account, roles: ['common'], permissions: [] })
    if (path.endsWith('/tasks/77/items/1') && request.method() === 'PUT') {
      updates.push(request.postDataJSON())
      Object.assign(task.items[0], { done: true, doneBy: 501, doneByName: '本地用户' })
      task.itemDoneCount = 1
      return reply(task)
    }
    if (path.endsWith('/groups/18/tasks/77')) return reply(task)
    if (path.endsWith('/groups/conversations') || path.endsWith('/groups/contacts')) return reply([group])
    if (path.endsWith('/groups/18/members')) return reply([{ ...account, status: '0', role: 3 }])
    if (path.endsWith('/groups/18/messages')) {
      return reply({
        records: [{ msgId: 900, groupId: 18, senderId: 602, msgType: 10, senderName: '测试林清',
          content: JSON.stringify({ type: 'task', taskId: 77, title: task.title }), sendTime: '2026-12-24 12:01:00.000' }],
        pageNum: 1, hasMore: false
      })
    }
    return reply([])
  })

  await page.goto(`${baseUrl}/chat?groupId=18`, { waitUntil: 'commit' })
  const card = page.getByRole('group', { name: '群任务卡片' })
  await card.waitFor({ timeout: 45_000 })
  await card.getByText(task.title).click()
  const dialog = page.getByRole('dialog', { name: '群任务详情' })
  const item = (name) => dialog.getByRole('checkbox', { name })
  await dialog.getByRole('heading', { name: '清单 0/3' }).waitFor()
  assert.equal(await item('帐篷').isDisabled(), true)
  assert.equal(await item('饮用水').isDisabled(), false)

  await item('炉子').click()
  await dialog.getByRole('heading', { name: '清单 1/3' }).waitFor()
  assert.equal(await item('炉子').isChecked(), true)
  assert.deepEqual(updates, [{ done: true }])

  chatSocket.send(JSON.stringify({ type: 'collab_event', data: {
    groupId: 18, event: 'task_item_changed', taskId: 77, actorUserId: 602,
    data: { item: { ...task.items[1], done: true, doneBy: 602, doneByName: '测试林清' }, itemDoneCount: 2, itemTotal: 3 }
  } }))
  await dialog.getByRole('heading', { name: '清单 2/3' }).waitFor()
  assert.equal(await item('帐篷').isChecked(), true)
})
