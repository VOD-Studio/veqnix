import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { IM_BUBBLE_THEMES } from '../src/screen/entities/im/appearance.js'
import { startBrowserTestServer } from './browser-test-server.mjs'

const user = { userId: 501, userName: 'fixture', nickName: '我', avatar: '/statics/pinner.svg', emailVerified: '1' }
const peer = { userId: 702, userName: 'lin', nickName: '林清', avatar: '/statics/sender.svg' }
const group = { groupId: 18, groupName: '线路小组', memberCount: 2 }
const direct = { conversationId: 77, peerUserId: peer.userId, peerNickName: peer.nickName }
const at = (id) => `2026-11-06 08:00:00.${String(id).padStart(3, '0')}`
const groupMessage = (msgId, extra = {}) => ({ groupId: group.groupId, msgId, msgType: 1,
  senderId: peer.userId, sendTime: at(msgId), content: `群消息 ${msgId}`, ...extra })
const pin = (id, extra = {}) => ({ id, groupId: group.groupId, messageId: id, msgType: 1,
  senderId: peer.userId, senderNickName: peer.nickName, senderAvatar: peer.avatar, content: groupMessage(id).content,
  sendTime: at(id), pinnedAt: at(id), pinnedBy: user.userId, pinnedByName: user.nickName, pinnedByAvatar: user.avatar,
  revoked: false, ...extra })
const favorite = (id, content, extra = {}) => ({ id, content, msgType: 1, sourceType: 2,
  groupId: group.groupId, messageId: id, senderId: peer.userId, senderName: peer.nickName,
  senderAvatar: peer.avatar, conversationName: group.groupName, sendTime: at(id), createTime: at(id), ...extra })

let run
before(async () => { run = await startBrowserTestServer('chat-highlights') })
after(async () => {
  await run?.browser.close()
  await run?.server.close()
})

function gate() {
  let open
  const wait = new Promise((resolve) => { open = resolve })
  return { open, wait }
}

async function openChat(t, { width = 1280, theme = 'ink', colorScheme = 'light', role = 3,
  pins = [], favorites = [], groupCount = 12, missingHistory = false, unreadTotal = 0, socketReady = true } = {}) {
  const page = await run.browser.newPage({ viewport: { width, height: 840 }, colorScheme, reducedMotion: 'reduce',
    isMobile: width < 768, hasTouch: width < 768 })
  t.after(() => page.close())
  await page.addInitScript((theme) => localStorage.setItem('lxq-portal-appearance:v2', JSON.stringify({ theme, appearance: 'system' })), theme)
  await page.context().addCookies([{ name: 'Admin-Token', value: 'chat-highlights-fixture', url: run.baseUrl }])
  await page.route('https://fonts.googleapis.com/**', (route) => route.fulfill({ contentType: 'text/css', body: '' }))
  let socket
  const send = (type, data) => socket.send(JSON.stringify({ type, data }))
  await page.routeWebSocket('**/ws/chat', (connection) => {
    socket = connection
    if (socketReady) send('ready', { userId: user.userId })
    socket.onMessage((raw) => {
      const frame = JSON.parse(String(raw))
      if (frame.type === 'heartbeat') send('heartbeat_ack', {})
      if (frame.type === 'group_message') state.sent.push(frame.data)
    })
  })
  await page.routeWebSocket('**/ws/game', () => {})
  const state = {
    announcement: { groupId: group.groupId, content: '施工提示\n第二行', updatedAt: at(1), updatedBy: peer.userId,
      updatedByName: peer.nickName, unread: true, canEdit: role < 3 },
    pins: [...pins], favorites: [...favorites], readVersions: [], saves: [], favoriteWrites: [], deletes: [], olderPages: [], anchors: [],
    pinWrites: [], groupOpen: 0, directOpen: 0, listRequests: 0, failAnnouncement: false, failAnnouncementWrite: false,
    failRead: false, failDelete: false,
    privateOpened: false, groupVisible: true, waitPins: null, groupCount,
    members: [{ ...user, role, status: '0' }, { ...peer, role: 1, status: '0' }],
    groupMessages: {}, task: null, vote: null, taskRequests: 0, failFirstTaskRead: true, waitTask: null,
    remarks: [], collaborationWrites: [], appearances: {}, identityWrites: [], header: {}, sent: []
  }
  const groupSummary = () => ({ ...group, ...state.header, myRole: role, unreadCount: unreadTotal,
    announcementPreview: state.announcement.content.replaceAll('\n', ' '),
    announcementUpdatedAt: state.announcement.updatedAt, announcementUnread: state.announcement.unread })
  await page.route(/\/(?:screen-api|dev-api)\//, async (route) => {
    const request = route.request()
    const { pathname, searchParams } = new URL(request.url())
    const path = pathname.replace(/^\/(?:screen-api|dev-api)/, '')
    const method = request.method()
    const reply = (data) => route.fulfill({ json: { code: 200, data } })
    const fail = (msg) => route.fulfill({ json: { code: 500, msg } })
    if (path.startsWith('/file/statics/') || path.startsWith('/file/thumb/')) {
      return route.fulfill({ contentType: 'image/svg+xml', body: '<svg xmlns="http://www.w3.org/2000/svg" width="24" height="24"><rect width="24" height="24"/></svg>' })
    }
    if (path.endsWith('/getInfo')) return reply({ user, roles: ['common'], permissions: [] })
    if (path === '/api/im/users/remarks') return reply(state.remarks)
    if (path === '/api/im/appearances') return reply(Object.fromEntries(
      (searchParams.get('userIds') || '').split(',').filter(Boolean).map((id) => [id, state.appearances[id] || {}])))
    if (path === '/api/im/conversations') return reply(state.privateOpened ? [direct] : [])
    if (path === '/api/im/conversation') {
      state.directOpen += 1
      state.privateOpened = true
      return reply(direct)
    }
    if (path === '/api/im/unread/count') return reply({ total: unreadTotal, conversations: {}, groups: { 18: unreadTotal } })
    if (path === '/api/im/groups/conversations' || path === '/api/im/groups/contacts') {
      state.listRequests += 1
      return reply(state.groupVisible || path.endsWith('/contacts') ? [groupSummary()] : [])
    }
    if (path === '/api/im/groups/18/conversation/header' && method === 'PUT') {
      Object.assign(state.header, request.postDataJSON())
      return reply(null)
    }
    if (path === '/api/im/groups/18/conversation') {
      state.groupOpen += 1
      state.groupVisible = true
      return reply(groupSummary())
    }
    if (path === '/api/im/groups/18') return reply({ ...groupSummary(), announcement: state.announcement.content })
    if (path === '/api/im/groups/18/members') return reply(state.members)
    if (path === '/api/im/groups/18/identity' && method === 'PUT') {
      const identity = request.postDataJSON()
      state.identityWrites.push(identity)
      state.members[0] = { ...state.members[0], groupNickname: identity.groupNickname }
      return reply(state.members[0])
    }
    if (path === '/api/im/groups/18/tasks/17') {
      state.taskRequests += 1
      if (state.failFirstTaskRead && state.taskRequests === 1) return fail('临时错误')
      const snapshot = state.task
      if (state.waitTask) await state.waitTask.wait
      return reply(snapshot)
    }
    if (path === '/api/im/groups/18/votes/22') return reply(state.vote)
    if (method === 'POST' && path === '/api/im/groups/18/tasks/17/confirm') {
      state.collaborationWrites.push({ action: 'confirm' })
      state.task = { ...state.task, myConfirmed: true, confirmedCount: 1, pendingCount: 1 }
      return reply(state.task)
    }
    if (method === 'POST' && path === '/api/im/groups/18/tasks/17/finish') {
      const cancel = searchParams.get('cancel') === 'true'
      state.collaborationWrites.push({ action: 'finish', cancel })
      state.task = { ...state.task, status: cancel ? 2 : 1 }
      return reply(state.task)
    }
    if (method === 'POST' && path === '/api/im/groups/18/votes/22/ballots') {
      const { optionIds } = request.postDataJSON()
      state.collaborationWrites.push({ action: 'cast', optionIds })
      state.vote = { ...state.vote, totalVoters: 1, myOptionIds: optionIds,
        options: state.vote.options.map((option) => ({
          ...option, ballotCount: Number(optionIds.includes(option.optionId))
        })) }
      return reply(state.vote)
    }
    if (method === 'POST' && path === '/api/im/groups/18/votes/22/close') {
      state.collaborationWrites.push({ action: 'close' })
      state.vote = { ...state.vote, status: 1 }
      return reply(state.vote)
    }
    if (path === '/api/im/groups/18/announcement/read') {
      if (state.failRead) return fail('确认失败')
      state.readVersions.push(searchParams.get('updatedAt'))
      if (searchParams.get('updatedAt') === state.announcement.updatedAt) state.announcement.unread = false
      return reply(null)
    }
    if (path === '/api/im/groups/18/announcement') {
      if (method === 'PUT') {
        const body = request.postDataJSON()
        state.saves.push(body)
        if (state.failAnnouncementWrite) return fail('公告删除失败')
        state.announcement = { ...state.announcement, content: body.content, updatedAt: at(20 + state.saves.length),
          updatedBy: user.userId, updatedByName: user.nickName, unread: false }
      } else if (state.failAnnouncement) return fail('公告加载失败')
      return reply(state.announcement)
    }
    if (path === '/api/im/groups/18/pins') {
      if (method === 'POST') {
        const { messageId } = request.postDataJSON()
        const result = pin(messageId)
        state.pinWrites.push(messageId)
        state.pins.unshift(result)
        return reply(result)
      }
      const snapshot = [...state.pins]
      if (state.waitPins) await state.waitPins.wait
      return reply(snapshot)
    }
    if (path.startsWith('/api/im/groups/18/pins/') && method === 'DELETE') {
      state.pins = state.pins.filter((item) => String(item.messageId) !== path.split('/').at(-1))
      return reply(null)
    }
    if (path === '/api/im/groups/18/messages/search') {
      const records = Object.entries(state.groupMessages).map(([id, message]) => groupMessage(Number(id), message))
      return reply({ pageNum: 1, records, total: records.length, hasMore: false })
    }
    if (path === '/api/im/groups/18/messages') {
      const pageNum = Number(searchParams.get('pageNum'))
      const cursor = searchParams.get('cursor')
      const anchor = Number(searchParams.get('anchorId'))
      if (cursor === 'around') state.anchors.push(anchor)
      if (state.waitForCursor?.cursor === cursor) {
        state.waitForCursor.started.open()
        await state.waitForCursor.response.wait
      }
      if (cursor && cursor !== 'latest') {
        const start = cursor === 'after' ? anchor + 1 : Math.max(1, anchor - (cursor === 'around' ? 29 : 30))
        const last = Math.min(state.groupCount, cursor === 'before' ? anchor - 1 : anchor + 30)
        return reply({ records: Array.from({ length: last - start + 1 }, (_, i) => groupMessage(i + start)),
          hasMore: start > 1, hasNewer: last < state.groupCount })
      }
      if (pageNum > 1) state.olderPages.push(pageNum)
      const end = Math.max(0, state.groupCount - 30 * (pageNum - 1))
      const size = Math.min(end, 30)
      return reply({ records: Array.from({ length: size }, (_, index) => {
        const id = end - size + index + 1
        return groupMessage(id, state.groupMessages[id])
      }),
        pageNum, hasMore: end > 30 || missingHistory })
    }
    if (path === '/api/im/messages') return reply({ pageNum: 1, hasMore: false, records: [{
      ...groupMessage(5), groupId: undefined, conversationId: direct.conversationId, receiverId: user.userId, content: '私聊原文'
    }] })
    if (path === '/api/im/favorites') {
      if (method === 'POST') {
        const body = request.postDataJSON()
        state.favoriteWrites.push(body)
        const existing = state.favorites.find((item) => item.messageId === body.messageId && item.sourceType === body.sourceType)
        if (existing) return reply(existing)
        const added = favorite(800, groupMessage(body.messageId).content, body)
        state.favorites.unshift(added)
        return reply(added)
      }
      const type = Number(searchParams.get('sourceType'))
      const keyword = searchParams.get('keyword') || ''
      const matching = state.favorites.filter((item) => (!type || type === item.sourceType) &&
        [item.content, item.senderName, item.conversationName].some((value) => value.includes(keyword)))
      const pageNum = Number(searchParams.get('pageNum'))
      const pageSize = Number(searchParams.get('pageSize'))
      return reply({ records: matching.slice((pageNum - 1) * pageSize, pageNum * pageSize), total: matching.length,
        pageNum, pageSize, hasMore: pageNum * pageSize < matching.length })
    }
    if (path.startsWith('/api/im/favorites/') && method === 'DELETE') {
      const id = Number(path.split('/').at(-1))
      state.deletes.push(id)
      if (state.failDelete) return fail('删除失败，请重试')
      state.favorites = state.favorites.filter((item) => item.id !== id)
      return reply(null)
    }
    return reply([])
  })
  const begin = async () => {
    await page.goto(`${run.baseUrl}/chat?groupId=18`, { waitUntil: 'commit' })
    await page.getByRole('textbox', { name: '消息内容' }).waitFor({ timeout: 45000 })
    if (socketReady) await page.locator('.chat-window__connection.is-connected').waitFor()
    await page.locator(`[data-msg-id="${state.groupCount}"]`).waitFor()
  }
  return { page, state, send, begin }
}

test('聊天相册、头像和加载失败的单图只请求缩略图，灯箱只取主动查看的当前原图', async t => {
  const { page, state, begin } = await openChat(t)
  const images = [{ url: '/file/statics/first.png' }, { url: '/file/statics/second.png' }]
  state.members[1].avatar = '/statics/peer.png'
  state.groupMessages[11] = { msgType: 2, content: JSON.stringify({ url: '/file/statics/broken.png' }) }
  state.groupMessages[12] = { msgType: 2, content: JSON.stringify({ url: images[0].url, images }) }
  const requests = []
  page.on('request', request => {
    if (request.url().includes('.png') && request.url().includes('/file/')) requests.push(request.url().split('/file/')[1])
  })
  await page.route(/\/(first|second)\.png/, route => route.fulfill({ contentType: 'image/svg+xml', body: '<svg xmlns="http://www.w3.org/2000/svg" width="480" height="320"/>' }))
  await page.route('**/file/thumb/broken.png*', route => route.fulfill({ status: 404 }))
  await begin()
  await page.getByRole('button', { name: '展开 2' }).click()
  const second = page.getByRole('button', { name: '查看第 2 项图片' })
  await second.waitFor()
  await page.getByText('图片加载失败', { exact: true }).waitFor()
  for (const url of ['thumb/first.png?size=m&v=2', 'thumb/second.png?size=m&v=2', 'thumb/peer.png?size=s&v=2']) {
    assert.ok(requests.includes(url), requests.join(', '))
  }
  const originals = () => requests.filter(path => path.startsWith('statics/'))
  assert.deepEqual(originals(), [])
  const slow = gate()
  t.after(slow.open)
  await page.route('**/file/statics/second.png', async route => {
    await slow.wait
    return route.fallback()
  })
  await second.click()
  const dialog = page.getByRole('dialog', { name: '图片预览' })
  await dialog.locator('img[src$="/statics/second.png"]').waitFor({ state: 'attached' })
  const pending = dialog.getByRole('status')
  try {
    await pending.waitFor({ timeout: 2500 })
    assert.match(await pending.evaluate(el => getComputedStyle(el).backgroundImage), /thumb\/second\.png\?size=m&v=2/)
  } finally { slow.open() }
  await pending.waitFor({ state: 'hidden' })
  assert.deepEqual(originals(), ['statics/second.png'])
  await dialog.getByRole('button', { name: '上一张' }).click()
  await dialog.locator('img[src$="/statics/first.png"]').waitFor()
  assert.deepEqual(originals(), ['statics/second.png', 'statics/first.png'])
})

test('群置顶图片显示缩略图并保留原文定位', async (t) => {
  const image = { msgType: 2, content: JSON.stringify({ url: '/file/statics/pinned.png' }) }
  const { page, state, begin } = await openChat(t, { pins: [pin(10, image)] })
  state.groupMessages[10] = image
  await begin()
  await pinToggle(page).locator('img[src*="/file/thumb/pinned.png"]').waitFor()
  await pinToggle(page).click()
  const jump = page.locator('.group-pin-list__jump')
  await jump.waitFor()
  const thumb = jump.locator('img[src*="pinned"]')
  assert.equal(await thumb.count(), 1)
  await page.waitForFunction(img => img.naturalWidth > 0, await thumb.elementHandle())
  await thumb.click()
  await page.locator('[data-msg-id="10"].is-jump-flash').waitFor()
})

test('手机群置顶相册保留配文，缩略图失败不请求原图，撤回后移除图片', async (t) => {
  const images = [{ url: '/file/statics/first.png' }, { url: '/file/statics/second.png' }]
  const album = pin(10, { msgType: 2, content: JSON.stringify({ url: images[0].url, images, caption: '两张照片' }) })
  const { page, begin, send } = await openChat(t, { width: 390, pins: [album, pin(8)] })
  const requests = []
  page.on('request', request => {
    if (/\/(first|second)\.png/.test(request.url())) requests.push(request.url())
  })
  await page.route('**/file/thumb/second.png*', route => route.fulfill({ status: 404 }))
  await begin()
  await pinToggle(page).click()
  const list = page.getByRole('list', { name: '置顶消息' })
  await list.getByText('两张照片', { exact: true }).waitFor()
  await list.locator('img[src*="second.png"]').waitFor({ state: 'detached' })
  assert.ok(requests.some(url => url.endsWith('/file/thumb/second.png?size=s&v=2')), requests.join(', '))
  assert.ok(requests.every(url => !url.includes('/statics/')), requests.join(', '))
  assert.equal(await list.locator('img[src*="/file/thumb/first.png"]').count(), 1)
  assert.ok(await list.evaluate(el => el.scrollWidth <= el.clientWidth))
  send('group_message', groupMessage(10, { msgType: 4, content: '' }))
  await list.getByText('消息已撤回').waitFor()
  assert.equal(await list.locator('img[src*="first.png"], img[src*="second.png"]').count(), 0)
})

test('悬停消息显示精确发送时间且气泡不位移', async (t) => {
  const { page, state, begin } = await openChat(t)
  state.groupMessages[12] = { senderId: user.userId, sendTime: '2026-12-21 10:29:40.000' }
  await begin()
  for (const [id, time] of [[12, '12-21 10:29:40'], [11, '11-06 08:00:00']]) {
    const row = page.locator(`[data-msg-id="${id}"]`)
    const bubble = row.locator('.message-row__bubble')
    const stamp = row.getByText(time, { exact: true })
    const before = await bubble.boundingBox()
    assert.equal(await stamp.isVisible(), false)
    await bubble.hover()
    assert.equal(await stamp.isVisible(), true)
    const bounds = await stamp.boundingBox()
    assert.ok(bounds.y + bounds.height <= before.y)
    assert.ok(Math.abs(id === 12 ? bounds.x + bounds.width - before.x - before.width : bounds.x - before.x) < 1)
    assert.deepEqual(await bubble.boundingBox(), before)
    await page.mouse.move(0, 0)
    await stamp.waitFor({ state: 'hidden' })
  }
})

test('群消息撤回后仅本人能重编，保留引用和提及，手动发送才会发出', { timeout: 55_000 }, async (t) => {
  const { page, state, send, begin } = await openChat(t)
  state.remarks = [{ userId: peer.userId, remark: '好友备注' }]
  const quote = { quoteId: 80, quoteSender: peer.nickName, quoteText: '跨页原文', text: '@林清 看看' }
  state.groupMessages[12] = { senderId: user.userId, msgType: 5, quoteSenderId: peer.userId, content: JSON.stringify(quote),
    mentionList: [{ userId: peer.userId, nickName: peer.nickName, start: 0, end: 3 }] }
  await begin()
  send('group_message', groupMessage(11, { msgType: 4, content: '' }))
  const recalled = groupMessage(12, { senderId: user.userId, msgType: 4, content: '' })
  send('group_message', recalled)
  send('group_message', recalled)
  const composer = page.getByRole('textbox', { name: '消息内容' })
  await composer.fill('😀')
  await page.getByRole('button', { name: '重新编辑' }).click()
  await page.getByRole('button', { name: '取消引用' }).waitFor()
  assert.match(await page.locator('.chat-window__quote-bar').innerText(), /好友备注：跨页原文/)
  assert.equal(await composer.inputValue(), '😀\n@好友备注 看看')
  assert.deepEqual(state.sent, [])
  await page.keyboard.insertText('！')
  await page.getByRole('button', { name: '发送消息', exact: true }).click()
  await page.locator('.message-row__quote-text').filter({ hasText: '看看！' }).waitFor()
  assert.deepEqual(JSON.parse(state.sent[0].content), { ...quote, text: '😀\n@林清 看看！' })
  assert.deepEqual(state.sent[0].mentionRanges, [{ userId: peer.userId, start: 3, end: 6 }])
})

test('普通成员可独立隐藏公告和置顶，刷新后可恢复，不影响原内容和已读', { timeout: 55_000 }, async (t) => {
  const { page, state, begin } = await openChat(t, { width: 390, pins: [pin(8)] })
  await begin()
  const announcement = page.locator('.group-announcement-bar')
  const pins = page.locator('.group-pin-bar')
  await announcement.waitFor()
  await pins.waitFor()
  const manage = page.getByRole('button', { name: '群管理', exact: true })
  await manage.click()
  const drawer = page.getByRole('dialog', { name: '群管理' })
  const toggle = (name) => drawer.getByRole('switch', { name, exact: true })
  await toggle('聊天顶部显示群公告').click()
  await announcement.waitFor({ state: 'detached' })
  assert.equal(await pins.count(), 1)
  assert.deepEqual(state.header, { announcementHidden: true })
  await toggle('聊天顶部显示群置顶').click()
  await pins.waitFor({ state: 'detached' })
  await page.reload()
  await manage.click()
  assert.equal(await announcement.count(), 0)
  assert.equal(await pins.count(), 0)
  await toggle('聊天顶部显示群置顶').click()
  await pins.waitFor()
  await toggle('聊天顶部显示群公告').click()
  await announcement.waitFor()
  assert.deepEqual(state.readVersions, [])
  assert.deepEqual(state.pinWrites, [])
  assert.deepEqual(state.saves, [])
})

test('打开群任务和投票时校验详情并恢复已投选项', { timeout: 55_000 }, async (t) => {
  const { page, state, send, begin } = await openChat(t)
  state.groupMessages[11] = { msgType: 10, content: JSON.stringify({ taskId: 17, title: '材料验收' }) }
  state.groupMessages[12] = { msgType: 11, content: JSON.stringify({ voteId: 22, title: '例会时间', mode: 2 }) }
  state.task = { taskId: 17, groupId: group.groupId, title: '材料验收', status: 0,
    total: 2, confirmedCount: 0, pendingCount: 2, myConfirmed: false,
    confirms: [user, peer].map((member) => ({ userId: member.userId, confirmed: false })) }
  const remote = { userId: '8000000000000001', displayName: '远端昵称', avatar: '/statics/remote.svg', federated: true }
  state.remarks = [{ userId: peer.userId, remark: '林工' }, { userId: remote.userId, remark: '小周' }]
  state.vote = { voteId: 22, groupId: group.groupId, title: '例会时间', mode: 2, status: 0,
    creatorId: peer.userId, creatorName: peer.nickName, federated: true,
    totalVoters: 2, myOptionIds: [501], options: [{ optionId: 501, content: '周四', ballotCount: 2,
      voters: [{ userId: peer.userId, displayName: peer.nickName }, remote] },
      { optionId: 502, content: '周五', ballotCount: 1, voters: [] }] }
  await Promise.all([begin(), page.waitForResponse(
    (response) => response.url().endsWith('/api/im/groups/18/tasks/17'), { timeout: 45_000 }
  )])

  await page.getByRole('group', { name: '群任务卡片' }).getByText('材料验收').click()
  const task = page.getByRole('dialog', { name: '群任务详情' })
  await task.getByRole('heading', { name: '材料验收' }).waitFor()
  assert.equal(state.taskRequests, 2)
  const confirm = (userId, confirmedCount) => send('collab_event', { groupId: group.groupId, taskId: 17,
    event: 'task_confirmed', data: { userId, confirmedCount, pendingCount: 2 - confirmedCount } })
  confirm(peer.userId, 2)
  confirm(user.userId, 1)
  await task.getByText('我已确认', { exact: true }).waitFor()
  await task.getByRole('img', { name: '已确认 2 人，共 2 人' }).waitFor()
  await task.getByRole('tab', { name: '已确认（2）' }).waitFor()
  await task.getByRole('button', { name: '关闭' }).click()
  state.task = { ...state.task, status: 1, confirmedCount: 2, pendingCount: 0, myConfirmed: true,
    confirms: state.task.confirms.map((member) => ({ ...member, confirmed: true })) }
  await page.getByRole('group', { name: '群任务卡片' }).getByRole('button', { name: '查看名单' }).click()
  await task.getByText('已完结', { exact: true }).waitFor()
  assert.equal(state.taskRequests, 3)
  await task.getByRole('button', { name: '关闭' }).click()

  const openVote = page.getByRole('group', { name: '群投票卡片' }).getByRole('button', { name: '改票' })
  await openVote.click()
  const vote = page.getByRole('dialog', { name: '群投票详情' })
  await vote.getByRole('button', { name: /周四/, pressed: true }).waitFor()
  const voters = vote.getByRole('list', { name: '投票人名单' })
  await voters.getByText('林工', { exact: true }).waitFor()
  const visitor = voters.getByRole('listitem').filter({ hasText: '小周' })
  await visitor.getByText('跨站', { exact: true }).waitFor()
  await visitor.locator('img[src*="remote.svg"].is-resource-loaded').waitFor()
  await vote.getByText('1 票暂无投票人信息').waitFor()
  assert.equal(await vote.getByText(/名单仅显示本站投票人/).count(), 0)
  await voters.locator('img[src*="sender.svg"].is-resource-loaded').waitFor()
  await vote.getByText('林工 发起').waitFor()
  await vote.getByRole('button', { name: '关闭' }).click()
  state.vote = { ...state.vote, myOptionIds: [502] }
  await openVote.click()
  await vote.getByRole('button', { name: /周五/, pressed: true }).waitFor()
  await vote.getByRole('button', { name: /周四/, pressed: false }).waitFor()
  state.vote = { ...state.vote, status: 1, options: [
    { optionId: 501, content: '周四', ballotCount: 1, voters: [{ userId: peer.userId, displayName: peer.nickName }] },
    { optionId: 502, content: '周五', ballotCount: 1, voters: [remote] }
  ] }
  send('collab_event', { groupId: group.groupId, voteId: 22, event: 'vote_closed', data: { status: 1 } })
  await vote.getByText('投票已截止，以上为最终结果').waitFor()
  await vote.locator('.vote-detail__options > li').last().getByText('小周').waitFor()
  assert.equal(await vote.getByText('小周').count(), 1)
  assert.equal(await vote.getByText(/暂无投票人信息/).count(), 0)
})

test('手机群任务卡片可完整显示四个操作和长标题，聊天记录不横向滚动', async t => {
  const { page, state, begin } = await openChat(t, { width: 320, role: 1 })
  const title = '资料检查与确认'.repeat(10)
  state.groupMessages[12] = { senderId: user.userId, msgType: 10, content: JSON.stringify({ taskId: 17, title }) }
  state.task = { taskId: 17, creatorId: user.userId, title, status: 0, description: 'A'.repeat(400),
    total: 2, confirmedCount: 0, pendingCount: 2, myConfirmed: false, confirms: [] }
  await begin()
  const card = page.getByRole('group', { name: '群任务卡片' })
  await card.getByRole('button', { name: '我确认' }).waitFor()
  for (const width of [320, 360, 420]) {
    await page.setViewportSize({ width, height: 780 })
    const sizes = await card.evaluate(el => {
      const list = el.closest('.chat-window__messages')
      const { left, right } = el.getBoundingClientRect()
      return { overflow: list.scrollWidth - list.clientWidth, left, right,
        visible: [...el.querySelectorAll('footer button')].filter(button => {
          const box = button.getBoundingClientRect()
          return box.width > 0 && box.left >= left && box.right <= right && button.scrollWidth <= button.clientWidth
        }).length }
    })
    assert.ok(sizes.overflow <= 0 && sizes.left >= 0 && sizes.right <= width && sizes.visible === 4, JSON.stringify(sizes))
  }
})

test('任务发起人能在详情确认和取消，投票发起人能投票、改票和截止', { timeout: 55_000 }, async (t) => {
  const { page, state, begin } = await openChat(t, { role: 1 })
  state.groupMessages[11] = { senderId: user.userId, msgType: 10, content: JSON.stringify({ taskId: 17, title: '验收资料' }) }
  state.groupMessages[12] = { senderId: user.userId, msgType: 11, content: JSON.stringify({ voteId: 22, title: '安排例会' }) }
  state.task = { taskId: 17, creatorId: user.userId, title: '验收资料', status: 0,
    total: 2, confirmedCount: 0, pendingCount: 2, myConfirmed: false, confirms: [] }
  state.vote = { voteId: 22, creatorId: user.userId, title: '安排例会', mode: 1, status: 0,
    totalVoters: 0, myOptionIds: [], options: [{ optionId: 501, content: '周四', ballotCount: 0 },
      { optionId: 502, content: '周五', ballotCount: 0 }] }
  await begin()

  const taskCard = page.getByRole('group', { name: '群任务卡片' })
  await taskCard.getByRole('button', { name: '我确认' }).waitFor()
  await taskCard.getByRole('button', { name: '查看名单' }).click()
  const taskDialog = page.getByRole('dialog', { name: '群任务详情' })
  await taskDialog.getByRole('button', { name: '我确认' }).click()
  await taskDialog.getByText('我已确认', { exact: true }).waitFor()
  await taskDialog.getByRole('button', { name: '取消任务' }).click()
  await taskDialog.getByText('已取消', { exact: true }).waitFor()
  await taskDialog.getByRole('button', { name: '关闭', exact: true }).click()

  const voteCard = page.getByRole('group', { name: '群投票卡片' })
  await voteCard.getByRole('button', { name: '参与投票' }).click()
  const voteDialog = page.getByRole('dialog', { name: '群投票详情' })
  await voteDialog.getByRole('button', { name: /周四/ }).click()
  await voteDialog.getByRole('button', { name: '投票', exact: true }).click()
  await voteDialog.getByRole('button', { name: /周五/ }).click()
  await voteDialog.getByRole('button', { name: '改票' }).click()
  await voteDialog.getByRole('button', { name: '截止投票' }).click()
  const confirmation = page.getByRole('dialog', {name:'提前截止投票？'})
  await confirmation.getByRole('button', {name:'取消', exact:true}).click()
  await confirmation.waitFor({state:'hidden'})
  assert.equal(state.collaborationWrites.some(write => write.action === 'close'), false)
  await voteDialog.getByRole('button', { name: '截止投票' }).click()
  await confirmation.getByRole('button', {name:'确认截止', exact:true}).click()
  await voteDialog.getByText('投票已截止，以上为最终结果').waitFor()
  assert.deepEqual(state.collaborationWrites, [
    { action: 'confirm' }, { action: 'finish', cancel: true }, { action: 'cast', optionIds: [501] },
    { action: 'cast', optionIds: [502] }, { action: 'close' }
  ])
})

test('群任务详情刷新完成前不显示缓存中的操作', { timeout: 55_000 }, async (t) => {
  const { page, state, begin } = await openChat(t, { role: 1 })
  state.failFirstTaskRead = false
  state.groupMessages[12] = {
    senderId: user.userId, msgType: 10, content: JSON.stringify({ taskId: 17, title: '验收资料' })
  }
  state.task = { taskId: 17, groupId: group.groupId, creatorId: user.userId, title: '验收资料', status: 0,
    total: 2, confirmedCount: 0, pendingCount: 2, myConfirmed: false, confirms: [] }
  await begin()

  const card = page.getByRole('group', { name: '群任务卡片' })
  const openDetail = card.getByRole('button', { name: '查看名单' })
  const detail = page.getByRole('dialog', { name: '群任务详情' })
  const actions = detail.getByRole('button', { name: /^(我确认|取消任务|完结任务)$/ })
  await card.getByRole('button', { name: '我确认', exact: true }).waitFor()
  await openDetail.click()
  await detail.getByRole('button', { name: '我确认', exact: true }).waitFor()
  await detail.getByRole('button', { name: '关闭' }).click()
  await detail.waitFor({ state: 'hidden' })

  const taskPath = '**/api/im/groups/18/tasks/17'
  const refresh = gate()
  t.after(refresh.open)
  await page.route(taskPath, async (route) => {
    await refresh.wait
    await route.fulfill({ json: { code: 500, msg: '任务刷新失败' } })
  }, { times: 1 })
  await openDetail.click()
  await detail.getByText('任务详情加载中…', { exact: true }).waitFor()
  assert.equal(await actions.count(), 0, '刷新期间不显示缓存中的任务操作')
  refresh.open()
  await detail.getByRole('alert').waitFor()
  assert.match(await detail.getByRole('alert').innerText(), /任务刷新失败/)
  assert.equal(await actions.count(), 0, '刷新失败后不显示缓存中的任务操作')

  await detail.getByRole('button', { name: '关闭' }).click()
  await detail.waitFor({ state: 'hidden' })
  await openDetail.click()
  await detail.getByRole('button', { name: '我确认', exact: true }).waitFor()
  assert.equal(await actions.count(), 3)
})

test('窄屏群协作能从弹窗选择提醒和截止时间并提交', { timeout: 55_000 }, async (t) => {
  const { page, begin } = await openChat(t, { width: 375, theme: 'tech', colorScheme: 'dark' })
  await page.setViewportSize({ width: 375, height: 667 })
  const localTime = await page.evaluate(() => new Date(2030, 11, 10, 8, 30).getTime())
  // 固定日历起点但让时间继续前进，避免 Vue 把工具栏冒泡事件当作绑定前的旧事件。
  await page.clock.install({ time: localTime })
  const writes = []
  for (const [path, id] of [['tasks', { taskId: 17 }], ['votes', { voteId: 22 }]]) {
    await page.route(`**/api/im/groups/18/${path}`, async (route) => {
      assert.equal(route.request().method(), 'POST')
      const payload = route.request().postDataJSON()
      writes.push(payload)
      await route.fulfill({ json: { code: 200, data: { ...id, ...payload } } })
    })
  }
  await begin()

  async function openDialog(name) {
    await page.getByRole('button', { name: '更多聊天功能' }).tap()
    await page.getByRole('button', { name: '群协作菜单' }).tap()
    await page.getByRole('group', { name: '聊天工具' }).waitFor({ state: 'hidden' })
    await page.getByRole('menuitem', { name: new RegExp(name) }).tap()
    return page.getByRole('dialog', { name, exact: true })
  }

  async function checkDisabledDateTheme(dialog, title, placeholder) {
    assert.equal(await dialog.getByPlaceholder(placeholder).isDisabled(), true)
    const titleBackground = await dialog.getByRole('textbox', { name: title })
      .evaluate((element) => getComputedStyle(element).backgroundColor)
    const dateBackground = await dialog.locator('.collab-date-editor .el-input__wrapper')
      .evaluate((element) => getComputedStyle(element).backgroundColor)
    assert.equal(dateBackground, titleBackground)
  }

  async function chooseDateTime(dialog, placeholder, time) {
    const input = dialog.getByPlaceholder(placeholder)
    await input.click()
    const popup = dialog.locator('.collab-date-popper:visible')
    await popup.locator('.el-date-table td.disabled').filter({ hasText: /^9$/ }).waitFor()
    await popup.getByRole('button', { name: '下个月' }).click()
    await popup.getByText('15', { exact: true }).click()
    const timeInput = popup.getByPlaceholder('选择时间')
    await timeInput.click()
    await popup.locator('.el-time-panel:visible').waitFor()
    await timeInput.fill(time)
    await timeInput.press('Tab')
    await popup.locator('.el-picker-panel__footer').getByRole('button', { name: '确定', exact: true }).click()
    await popup.waitFor({ state: 'hidden' })
    assert.equal(await input.inputValue(), `2031-01-15 ${time}`)
  }

  const task = await openDialog('发起群任务')
  await task.getByRole('textbox', { name: '任务标题' }).fill('验收资料')
  await checkDisabledDateTheme(task, '任务标题', '选择提醒时间')
  await task.getByRole('checkbox', { name: /启用提醒/ }).check()
  await chooseDateTime(task, '选择提醒时间', '13:42')
  await task.getByRole('button', { name: '发布任务' }).click()
  await task.waitFor({ state: 'hidden' })

  const vote = await openDialog('发起群投票')
  await vote.getByRole('textbox', { name: '投票标题' }).fill('活动日')
  await checkDisabledDateTheme(vote, '投票标题', '选择截止时间')
  await vote.getByPlaceholder('选项 1').fill('周五')
  await vote.getByPlaceholder('选项 2').fill('周六')
  await vote.getByRole('checkbox', { name: /启用截止时间/ }).check()
  await chooseDateTime(vote, '选择截止时间', '16:25')
  await vote.getByRole('button', { name: '发起投票', exact: true }).click()
  await vote.waitFor({ state: 'hidden' })
  assert.deepEqual(writes, [
    { title: '验收资料', description: '', remindTime: '2031-01-15T13:42' },
    { title: '活动日', mode: 1, options: ['周五', '周六'], endTime: '2031-01-15T16:25' }
  ])
})

test('WebSocket 尚未就绪时发起人仍能从卡片取消已恢复加载的任务', { timeout: 55_000 }, async (t) => {
  const { page, state, begin } = await openChat(t, { role: 1, socketReady: false })
  state.groupMessages[12] = { senderId: user.userId, msgType: 10, content: JSON.stringify({ taskId: 17, title: '验收资料' }) }
  state.task = { taskId: 17, creatorId: user.userId, groupId: group.groupId, title: '验收资料', status: 0,
    total: 2, confirmedCount: 0, pendingCount: 2, myConfirmed: false, confirms: [] }
  await begin()
  const taskCard = page.getByRole('group', { name: '群任务卡片' })
  await taskCard.getByRole('button', { name: '取消', exact: true }).click()
  await taskCard.getByText('已取消', { exact: true }).waitFor()
  assert.equal(state.taskRequests, 2)
  assert.deepEqual(state.collaborationWrites, [{ action: 'finish', cancel: true }])
})

test('任务取消事件先到时旧详情不会把冷缓存里的卡片恢复为进行中', { timeout: 55_000 }, async (t) => {
  const { page, state, send, begin } = await openChat(t)
  const pause = gate()
  t.after(() => pause.open())
  state.failFirstTaskRead = false
  state.waitTask = pause
  state.groupMessages[12] = { msgType: 10, content: JSON.stringify({ taskId: 17, title: '等待验收' }) }
  state.task = { taskId: 17, creatorId: peer.userId, groupId: group.groupId, title: '等待验收', status: 0,
    total: 2, confirmedCount: 0, pendingCount: 2, myConfirmed: false, confirms: [] }
  const taskPath = '/api/im/groups/18/tasks/17'
  await Promise.all([begin(), page.waitForRequest((request) => request.url().endsWith(taskPath), { timeout: 45_000 })])
  send('collab_event', { groupId: group.groupId, taskId: 17, event: 'task_finished', data: { status: 2 } })
  send('group_event', { groupId: group.groupId, action: 'renamed', groupName: '更名后的小组' })
  await page.getByText('更名后的小组', { exact: true }).first().waitFor()
  const response = page.waitForResponse((item) => item.url().endsWith(taskPath))
  pause.open()
  await response
  const taskCard = page.getByRole('group', { name: '群任务卡片' })
  await taskCard.getByText('已取消', { exact: true }).waitFor()
  assert.equal(await taskCard.getByRole('button', { name: '我确认' }).count(), 0)
})

test('全局备注缺项时使用群名录的真实备注，改名与清空同步到引用、动态、拍一拍和置顶', async (t) => {
  const { page, state, send, begin } = await openChat(t, { pins: [pin(12, {
    content: '@旧名 提醒', mentionList: [{ userId: peer.userId, nickName: '旧名' }]
  })] })
  const member = state.members[1]
  Object.assign(member, { remark: '我的备注', customRemark: true, groupNickname: '本群昵称' })
  Object.assign(state.header, { lastSenderId: peer.userId, lastSenderNickName: '旧名',
    lastMessageType: 1, lastMessageContent: '最后一条' })
  state.groupMessages[9] = { msgType: 5, quoteSenderId: peer.userId,
    content: JSON.stringify({ quoteId: 999, quoteSender: '旧名', quoteText: '跨页原文', text: '回复' }) }
  state.groupMessages[10] = { msgType: 12, content: JSON.stringify({
    action: 'member_joined', targetId: peer.userId, targetName: '旧名' }) }
  state.groupMessages[11] = { msgType: 8, content: JSON.stringify({
    actorId: peer.userId, actorNickName: '旧名', targetId: user.userId, targetNickName: user.nickName }) }
  await page.route('**/api/im/users/702/*', route => {
    if (route.request().method() === 'PUT') {
      const { remark } = route.request().postDataJSON()
      Object.assign(member, { remark: remark || peer.nickName, customRemark: Boolean(remark) })
    }
    const { remark, customRemark } = member
    return route.fulfill({ json: { code: 200, data: { ...peer, remark, customRemark } } })
  })
  await begin()
  const latest = page.locator('[data-msg-id="12"]')
  async function check(name) {
    await latest.getByText(name, { exact: true }).first().waitFor()
    assert.equal(await page.locator('.message-row__quoted b').innerText(), name)
    assert.equal(await page.locator('.message-row__notice').innerText(), name + ' 加入了群聊')
    assert.equal(await page.locator('.message-row__pat').innerText(), name + '拍了拍你')
    assert.equal(await page.locator('.group-pin-bar__summary').textContent(), name + '：@' + name + ' 提醒')
    assert.equal(await page.locator('.conversation-item__bottom small').innerText(), name + '：最后一条')
  }
  await check('我的备注')
  await latest.locator('.message-row__avatar').click()
  const input = page.locator('.profile-card__remark-row input')
  await input.fill('新备注')
  await input.press('Enter')
  await check('新备注')
  await input.fill('')
  await input.press('Enter')
  await check('本群昵称')
  assert.equal(await input.inputValue(), '')
  assert.equal(await page.locator('.profile-card__title strong').innerText(), '本群昵称')
  await input.fill(peer.nickName)
  await input.press('Enter')
  await check(peer.nickName)
  assert.equal(member.customRemark, true)
  assert.equal(await page.locator('.profile-card__title strong').innerText(), peer.nickName)
  await page.getByRole('button', { name: '恢复昵称' }).click()
  await check('本群昵称')
  assert.equal(member.customRemark, false)
  assert.equal(await input.inputValue(), '')
  member.groupNickname = ''
  send('group_event', { groupId: group.groupId, action: 'member_identity_updated', memberUserId: peer.userId })
  await check(peer.nickName)
})

test('同名备注保存后刷新仍覆盖群名片和已读人员的公开名称', async (t) => {
  const { page, state, begin } = await openChat(t)
  const member = state.members[1]
  Object.assign(member, { remark: peer.nickName, customRemark: false, groupNickname: '本群昵称' })
  state.groupMessages[11] = { senderId: user.userId }
  const reply = (route, data) => route.fulfill({ json: { code: 200, data } })
  const writes = []
  await page.route('**/api/im/users/702/*', route => {
    if (route.request().method() === 'PUT') {
      const { remark } = route.request().postDataJSON()
      writes.push(remark)
      state.remarks = remark ? [{ userId: peer.userId, remark }] : []
      Object.assign(member, { remark: remark || peer.nickName, customRemark: Boolean(remark) })
    }
    return reply(route, member)
  })
  await page.route('**/groups/18/messages/read-receipts?*', route =>
    reply(route, [{ msgId: 11, readCount: 1, recipientCount: 1 }]))
  await page.route('**/groups/18/messages/11/readers', route =>
    reply(route, [{ userId: peer.userId, displayName: '本群昵称' }]))
  await begin()
  const latest = page.locator('[data-msg-id="12"]')
  await latest.locator('.message-row__avatar').click()
  const input = page.locator('.profile-card__remark-row input')
  assert.equal(await input.inputValue(), '')
  await input.focus()
  await input.blur()
  assert.deepEqual(writes, [])
  await input.fill('  ' + peer.nickName + '  ')
  await input.press('Enter')
  await page.locator('.profile-card__remark-status').filter({ hasText: '已保存' }).waitFor()
  assert.deepEqual(writes, [peer.nickName])
  await page.reload()
  await latest.getByText(peer.nickName, { exact: true }).waitFor()
  await page.getByRole('button', { name: /查看已读人员/ }).click()
  await page.locator('.chat-readers__list').getByText(peer.nickName, { exact: true }).waitFor()
})

test('手机恢复前台后同步其他设备修改和清空的备注，同名备注也优先于群昵称', async (t) => {
  const { page, state, begin } = await openChat(t, { width: 375 })
  state.remarks = [{ userId: peer.userId, remark: '原备注' }]
  Object.assign(state.members[1], { groupNickname: '本群昵称', customRemark: true, remark: '原备注' })
  await page.route('**/api/im/users/702/profile', route => route.fulfill({ json: {
    code: 200, data: { ...peer, remark: peer.nickName, customRemark: Boolean(state.remarks.length) }
  } }))
  await begin()
  const latest = page.locator('[data-msg-id="12"] .message-row__sender-name')
  await latest.filter({ hasText: '原备注' }).waitFor()
  state.remarks = [{ userId: peer.userId, remark: peer.nickName }]
  await page.evaluate(() => window.dispatchEvent(new Event('yunmenhu:resume')))
  await latest.filter({ hasText: peer.nickName }).waitFor()
  state.remarks = []
  await page.evaluate(() => window.dispatchEvent(new Event('yunmenhu:resume')))
  await latest.filter({ hasText: '本群昵称' }).waitFor()
})

test('群昵称实时更新后仍优先显示备注，聊天和成员选择使用个人头像框', { timeout: 55_000 }, async (t) => {
  const { page, state, send, begin } = await openChat(t)
  state.remarks = [{ userId: peer.userId, remark: '好友备注' }]
  state.appearances[peer.userId] = { avatarFrameId: 'cat' }
  state.groupMessages[11] = { senderId: user.userId, content: `@${peer.nickName} 记录已同步`,
    mentionList: [{ userId: peer.userId, nickName: peer.nickName }] }
  await begin()
  const latest = page.locator('[data-msg-id="12"]')
  await latest.getByRole('button', { name: '查看好友备注资料' }).locator('.pendant-avatar--cat').waitFor()
  await page.locator('[data-msg-id="11"] .message-row__mention').filter({ hasText: /^@好友备注$/ }).waitFor()

  state.members[1] = { ...state.members[1], groupNickname: '新昵称', avatarFrame: 'sakura' }
  send('group_event', { groupId: group.groupId, action: 'member_identity_updated', memberUserId: peer.userId })
  send('group_message', groupMessage(13, { senderId: user.userId, content: '@曾用群名 请验收',
    mentionList: [{ userId: peer.userId, nickName: '曾用群名' }] }))
  await page.locator('[data-msg-id="13"] .message-row__mention').filter({ hasText: /^@好友备注$/ }).waitFor()

  const composer = page.getByRole('textbox', { name: '消息内容' })
  await composer.fill('@新昵称')
  const mention = page.getByRole('option', { name: /好友备注/ })
  await mention.locator('.pendant-avatar--cat').waitFor()
  await latest.getByRole('button', { name: '查看好友备注资料' }).locator('.pendant-avatar--cat').waitFor()
  assert.equal(await latest.locator('.pendant-avatar--sakura').count(), 0)
  await mention.click()
  assert.equal(await composer.inputValue(), '@好友备注 ')

  await page.getByRole('button', { name: '群管理', exact: true }).click()
  const drawer = page.getByRole('dialog', { name: '群管理', exact: true })
  await drawer.getByRole('button', { name: /好友备注/ }).locator('.pendant-avatar--cat').waitFor()
  assert.equal(await drawer.getByRole('radiogroup').count(), 0)
  await drawer.getByRole('button', { name: '我的群昵称' }).click()
  await drawer.getByRole('textbox', { name: '我的群昵称' }).fill('我在群里的新昵称')
  await drawer.getByRole('button', { name: '保存昵称' }).click()
  await drawer.getByRole('button', { name: /我在群里的新昵称/ }).waitFor()
  assert.deepEqual(state.identityWrites, [{ groupNickname: '我在群里的新昵称' }])
})

test('群资料卡打开后实时展示新的群名与群头像', { timeout: 55_000 }, async (t) => {
  const { page, send, begin } = await openChat(t)
  await begin()
  const groupDetail = page.waitForResponse((response) => response.url().endsWith('/api/im/groups/18'))
  await page.getByRole('button', { name: '查看群资料', exact: true }).click()
  await groupDetail
  const card = page.getByRole('dialog', { name: '群资料', exact: true })
  await card.locator('.group-profile-card__sync').waitFor({ state: 'hidden' })
  await card.getByText(group.groupName, { exact: true }).waitFor()

  send('group_event', { groupId: group.groupId, action: 'renamed', groupName: '群资料实时改名' })
  await card.getByText('群资料实时改名', { exact: true }).waitFor()
  send('group_event', { groupId: group.groupId, action: 'avatar_updated', groupAvatar: '/statics/new-group-avatar.svg' })
  await card.locator('.group-avatar--single img[src$="new-group-avatar.svg"]').waitFor()
})

const announcementTrigger = (page) => page.locator('.group-announcement-bar')
const favoritesTrigger = (page) => page.getByRole('button', { name: '消息收藏', exact: true })
const pinToggle = (page) => page.locator('.group-pin-bar__toggle')
const favoritesDialog = (page) => page.getByRole('dialog', { name: /^消息收藏/ })
const announcementDialog = (page) => page.getByRole('dialog', { name: '群公告', exact: true })

async function focused(locator) {
  const element = await locator.elementHandle()
  await locator.page().waitForFunction((element) => element.ownerDocument.activeElement === element, element)
}

async function loadedAvatar(locator, path) {
  const image = await locator.locator(`img[src$="${path}"]`).elementHandle()
  await locator.page().waitForFunction((element) => element.naturalWidth > 0, image)
}

async function fitsDialog(page, dialog, width, placement) {
  const rect = await dialog.locator('.app-modal__sheet').boundingBox()
  assert.ok(rect.x >= -1 && rect.x + rect.width <= width + 1)
  assert.ok(rect.y >= -1 && rect.y + rect.height <= page.viewportSize().height + 1)
  if (width === 375) {
    assert.ok(Math.abs(rect.width - width) <= 1)
    assert.ok(Math.abs(rect.y + rect.height - page.viewportSize().height) <= 1)
  } else if (placement === 'drawer') {
    assert.ok(Math.abs(rect.x + rect.width - width) <= 1)
    assert.ok(rect.width <= 440)
  } else assert.ok(Math.abs(rect.x + rect.width / 2 - width / 2) <= 1)
  assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), true)
  assert.ok(await dialog.evaluate((element) => element.contains(document.activeElement)))
}

for (const [width, theme, colorScheme] of [[375, 'ink', 'dark'], [768, 'tech', 'light'], [1280, 'ink', 'light']]) {
  test(`公告阅读和收藏确认在 ${width}px 正确布局，关闭归还焦点`, { timeout: 55000 }, async (t) => {
    const { page, state, begin } = await openChat(t, { width, theme, colorScheme, unreadTotal: 36,
      favorites: [favorite(700, '到货记录')] })
    state.announcement.content += `\n${'按计划提交材料、等待验收结果。\n'.repeat(30)}公告末尾`
    await begin()
    const trigger = announcementTrigger(page)
    await trigger.getByText('查看', { exact: true }).waitFor()
    await trigger.getByText('新', { exact: true }).waitFor()
    if (width !== 375) await page.getByRole('img', { name: '有新公告' }).waitFor()
    if (theme === 'tech') assert.equal(await page.locator('html').getAttribute('data-portal-theme'), 'tech')
    if (colorScheme === 'dark') assert.equal(await page.locator('html').getAttribute('data-resolved-appearance'), 'dark')
    await trigger.click()
    const dialog = announcementDialog(page)
    await dialog.getByText('第二行', { exact: false }).waitFor()
    assert.equal(await dialog.getByRole('button', { name: '编辑公告' }).count(), 0)
    assert.equal(await dialog.getByRole('button', { name: '删除公告' }).count(), 0)
    await fitsDialog(page, dialog, width, 'center')
    const text = dialog.locator('.group-announcement-dialog__body')
    const regular = await dialog.locator('.app-modal__sheet').boundingBox()
    const fontSize = () => text.evaluate((el) => parseFloat(getComputedStyle(el).fontSize))
    const regularFont = await fontSize()
    await dialog.getByRole('button', { name: '全屏阅读' }).click()
    const restoreSize = dialog.getByRole('button', { name: '退出全屏' })
    await restoreSize.waitFor()
    const enlarged = await dialog.locator('.app-modal__sheet').boundingBox()
    assert.ok(Math.abs(enlarged.width - width) <= 1 && Math.abs(enlarged.height - page.viewportSize().height) <= 1)
    if (width !== 375) assert.ok(enlarged.width > regular.width)
    assert.ok(await fontSize() > regularFont)
    await fitsDialog(page, dialog, width, 'center')
    await dialog.getByRole('article', { name: '公告正文' }).focus()
    await page.keyboard.press('End')
    await page.waitForFunction(() => {
      const body = document.querySelector('dialog[open] .app-modal__body')
      return body?.scrollTop > 0 && body.scrollTop + body.clientHeight >= body.scrollHeight - 2
    })
    await restoreSize.click()
    await dialog.getByRole('button', { name: '全屏阅读' }).waitFor()
    assert.equal(await fontSize(), regularFont)
    await page.keyboard.press('Escape')
    await dialog.waitFor({ state: 'hidden' })
    await focused(trigger)
    await trigger.getByText('新', { exact: true }).waitFor({ state: 'hidden' })
    assert.deepEqual(state.readVersions, [at(1)])
    assert.equal(await page.getByRole('img', { name: '有新公告' }).count(), 0)
    const bookmark = favoritesTrigger(page)
    await bookmark.click()
    const drawer = favoritesDialog(page)
    const favoriteRow = drawer.getByRole('listitem').filter({ hasText: '到货记录' })
    await loadedAvatar(favoriteRow, peer.avatar)
    await fitsDialog(page, drawer, width, 'drawer')
    const trash = favoriteRow.getByRole('button', { name: '删除收藏' })
    await favoriteRow.hover()
    await trash.click()
    const removal = drawer.getByRole('group', { name: '删除这条收藏？' })
    const cancel = removal.getByRole('button', { name: '取消' })
    await focused(cancel)
    const card = await removal.boundingBox()
    assert.ok(card.width <= 316 && card.y >= 0 && card.y + card.height <= page.viewportSize().height + 1)
    await removal.getByText('仅移除此条收藏，原聊天消息不受影响。').waitFor()
    await cancel.click()
    await focused(trash)
    assert.deepEqual(state.deletes, [])
    await page.mouse.click(4, 4)
    await drawer.waitFor({ state: 'hidden' })
    await focused(bookmark)
    if (width === 1280) {
      await begin()
      await announcementTrigger(page).getByText(/^施工提示 第二行/).waitFor()
      assert.equal(await page.getByRole('img', { name: '有新公告' }).count(), 0)
    }
  })
}

test('公告实时到达，读失败保留红点，管理员清空前确认且可保留草稿', { timeout: 55000 }, async (t) => {
  const { page, state, send, begin } = await openChat(t, { width: 375, role: 2 })
  await begin()
  state.announcement = { ...state.announcement, content: '<em>新公告</em>\n请阅读', updatedAt: at(2) }
  const listRequests = state.listRequests
  send('group_event', { groupId: 18, action: 'announcement_updated', actorUserId: peer.userId,
    actorNickName: peer.nickName, announcement: state.announcement.content, announcementUpdatedAt: at(2) })
  const trigger = announcementTrigger(page)
  await trigger.getByText('<em>新公告</em> 请阅读').waitFor()
  assert.equal(state.listRequests, listRequests)
  state.failAnnouncement = true
  await trigger.click()
  const dialog = announcementDialog(page)
  await dialog.getByText('公告加载失败', { exact: true }).waitFor()
  assert.deepEqual(state.readVersions, [])
  state.failAnnouncement = false
  state.failRead = true
  await dialog.getByRole('button', { name: '重新加载' }).click()
  await dialog.getByText('<em>新公告</em>', { exact: false }).waitFor()
  assert.equal(await dialog.locator('em').count(), 0)
  await page.keyboard.press('Escape')
  await dialog.waitFor({ state: 'hidden' })
  await trigger.getByText('新', { exact: true }).waitFor()
  state.failRead = false
  const manageTrigger = page.getByRole('button', { name: '群管理', exact: true })
  await manageTrigger.click()
  const manage = page.getByRole('dialog', { name: '群管理' })
  const actions = manage.getByRole('group', { name: '公告操作' })
  await actions.getByRole('button', { name: '查看群公告', exact: true }).click()
  await manage.waitFor({ state: 'hidden' })
  await dialog.getByText('<em>新公告</em>', { exact: false }).waitFor()
  await dialog.getByRole('button', { name: '我知道了' }).click()
  await dialog.waitFor({ state: 'hidden' })
  await focused(manageTrigger)
  await manageTrigger.click()
  await actions.getByRole('button', { name: '编辑群公告', exact: true }).click()
  await manage.waitFor({ state: 'hidden' })
  const editor = dialog.getByRole('textbox', { name: '公告内容' })
  await focused(editor)
  await page.setViewportSize({ width: 375, height: 420 })
  // 视口变更在浏览器布局帧生效，等待表单实际回到可视区域。
  await page.waitForFunction(() => {
    const viewport = window.visualViewport
    const sheet = document.querySelector('dialog[open] .app-modal__sheet')
    const bottom = (viewport?.offsetTop ?? 0) + (viewport?.height ?? window.innerHeight)
    return bottom <= 421 && sheet?.getBoundingClientRect().bottom <= bottom + 1
  })
  await fitsDialog(page, dialog, 375, 'center')
  await editor.fill('未保存草稿')
  await page.keyboard.press('Escape')
  await dialog.getByRole('button', { name: '保持编辑' }).click()
  assert.equal(await editor.inputValue(), '未保存草稿')
  await editor.fill('')
  await dialog.getByRole('button', { name: '保存', exact: true }).click()
  await dialog.getByText('清空后所有成员将看不到公告').waitFor()
  assert.deepEqual(state.saves, [])
  await dialog.getByRole('button', { name: '确认清空' }).click()
  await dialog.waitFor({ state: 'hidden' })
  await trigger.waitFor({ state: 'hidden' })
  assert.deepEqual(state.saves, [{ content: '' }])
  await focused(page.getByRole('button', { name: '群管理', exact: true }))
})

test('群主从公告阅读页确认删除，取消和删除失败均保留公告', { timeout: 55000 }, async (t) => {
  const { page, state, begin } = await openChat(t, { width: 320, role: 1 })
  await begin()
  const trigger = announcementTrigger(page)
  await trigger.click()
  const dialog = announcementDialog(page)
  const remove = dialog.getByRole('button', { name: '删除公告' })
  await remove.click()
  await dialog.getByText('删除后所有成员将看不到公告').waitFor()
  await focused(dialog.getByRole('button', { name: '取消', exact: true }))
  await page.keyboard.press('Escape')
  await focused(remove)
  await fitsDialog(page, dialog, 320, 'center')
  assert.deepEqual(state.saves, [])

  state.failAnnouncementWrite = true
  await remove.click()
  const confirm = dialog.getByRole('button', { name: '确认删除' })
  await confirm.click()
  await dialog.getByRole('alert').getByText('公告删除失败', { exact: true }).waitFor()
  assert.ok(await dialog.getByRole('article', { name: '公告正文' }).isVisible())
  assert.deepEqual(state.saves, [{ content: '' }])

  state.failAnnouncementWrite = false
  await confirm.click()
  await dialog.waitFor({ state: 'hidden' })
  await trigger.waitFor({ state: 'hidden' })
  assert.deepEqual(state.saves, [{ content: '' }, { content: '' }])
})

test('在途置顶 GET 不复活已移除项，展开保留锚点并定位更早消息', { timeout: 55000 }, async (t) => {
  const { page, state, send, begin } = await openChat(t, { pins: [pin(32), pin(1)], groupCount: 55 })
  state.waitPins = gate()
  t.after(() => state.waitPins.open())
  await begin()
  const listRequests = state.listRequests
  send('group_event', { action: 'pin_removed', groupId: 18, messageId: 32 })
  for (let i = 0; i < 2; i += 1) send('group_event', { action: 'pin_added', groupId: 18, pinnedMessage: pin(51) })
  const toggle = pinToggle(page)
  state.waitPins.open()
  await toggle.getByLabel('2 条置顶消息').waitFor()
  assert.equal(state.listRequests, listRequests)
  const scroller = page.getByRole('region', { name: '聊天消息' })
  const anchor = (element) => {
    const top = element.getBoundingClientRect().top
    const row = [...element.querySelectorAll('[data-msg-id]')].find((item) => item.getBoundingClientRect().bottom > top)
    return { id: row?.dataset.msgId, offset: row?.getBoundingClientRect().top - top }
  }
  await scroller.evaluate((element) => { element.scrollTop = 230 })
  const before = await scroller.evaluate(anchor)
  const historyBounds = await scroller.boundingBox()
  const toggleBounds = await toggle.boundingBox()
  await toggle.click()
  const pins = page.getByRole('list', { name: '置顶消息' })
  await pins.getByText('群消息 1', { exact: true }).waitFor()
  assert.deepEqual(await scroller.boundingBox(), historyBounds)
  assert.deepEqual(await toggle.boundingBox(), toggleBounds)
  await toggle.getByText('收起', { exact: true }).waitFor()
  assert.equal(await toggle.getByText(/群消息|林清/).count(), 0)
  assert.equal(await toggle.locator('img').count(), 0)
  const originalPin = pins.getByRole('listitem').filter({ has: page.getByText('群消息 1', { exact: true }) })
  await originalPin.getByText('置顶者', { exact: true }).waitFor()
  await originalPin.getByText(user.nickName, { exact: true }).waitFor()
  await loadedAvatar(originalPin, peer.avatar)
  await loadedAvatar(originalPin, user.avatar)
  assert.equal(await pins.getByText('群消息 32').count(), 0)
  assert.equal(await pins.getByText('群消息 51', { exact: true }).count(), 1)
  const expanded = await scroller.evaluate(anchor)
  assert.equal(expanded.id, before.id)
  assert.ok(Math.abs(expanded.offset - before.offset) <= 2)
  await page.keyboard.press('Escape')
  await pins.waitFor({ state: 'hidden' })
  await focused(toggle)
  await toggle.getByText('展开', { exact: true }).waitFor()
  assert.deepEqual(await scroller.boundingBox(), historyBounds)
  assert.deepEqual(await scroller.evaluate(anchor), before)
  await toggle.click()
  await page.locator('[data-msg-id="55"] .message-row__bubble').click({ button: 'right' })
  assert.equal(await page.getByRole('button', { name: '置顶到群' }).count(), 0)
  await page.keyboard.press('Escape')
  await originalPin.getByRole('button', { name: /群消息 1\b/ }).click()
  await page.locator('[data-msg-id="1"].is-jump-flash').waitFor()
  await pins.waitFor({ state: 'hidden' })
  assert.deepEqual(state.anchors, [1])
  send('group_message', groupMessage(51, { msgType: 4, content: '' }))
  send('group_event', { action: 'pin_added', groupId: 18, pinnedMessage: pin(51) })
  send('visibility_changed', { groupId: 18, messageId: 51, hidden: true })
  await toggle.getByLabel('1 条置顶消息').waitFor()
  await toggle.getByText('林清：群消息 1', { exact: true }).waitFor()
  await loadedAvatar(toggle, peer.avatar)
})

test('群主可置顶和取消已撤回的消息，找不到的原文只定位一次', { timeout: 55000 }, async (t) => {
  const { page, state, send, begin } = await openChat(t, { width: 375, role: 1,
    pins: [pin(999, { senderAvatar: null, pinnedByAvatar: null })], missingHistory: true })
  await begin()
  const bubble = page.locator('[data-msg-id="12"] .message-row__bubble')
  await bubble.click({ button: 'right' })
  await page.getByRole('button', { name: '置顶到群', exact: true }).click()
  await page.getByText('已置顶', { exact: true }).waitFor()
  assert.deepEqual(state.pinWrites, [12])
  send('group_message', groupMessage(12, { msgType: 4, content: '' }))
  await page.setViewportSize({ width: 375, height: 420 })
  const scroller = page.getByRole('region', { name: '聊天消息' })
  const history = await scroller.boundingBox()
  await pinToggle(page).click()
  assert.ok((await pinToggle(page).boundingBox()).height >= 40)
  const pins = page.getByRole('list', { name: '置顶消息' })
  const pinPanel = await page.locator('.group-pin-bar__list').boundingBox()
  assert.ok(pinPanel.y >= 0 && pinPanel.y + pinPanel.height <= history.y + history.height + 1)
  assert.deepEqual(await scroller.boundingBox(), history)
  assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), true)
  const revoked = pins.getByRole('listitem').filter({ hasText: '消息已撤回' })
  const unpin = revoked.getByRole('button', { name: '取消置顶', exact: true })
  assert.equal(await unpin.innerText(), '取消置顶')
  const firstActionOffset = await distanceFromPinner(revoked, unpin)
  assert.ok(firstActionOffset > 0 && firstActionOffset <= 128)
  await unpin.click()
  await revoked.getByRole('button', { name: '确认取消置顶' }).click()
  await revoked.waitFor({ state: 'detached' })
  assert.deepEqual(state.pins.map((item) => item.messageId), [999])
  await page.setViewportSize({ width: 375, height: 840 })
  await pins.getByRole('button', { name: /群消息 999\b/ }).click()
  await page.getByText('消息已删除或不在可见范围').waitFor()
  assert.deepEqual(state.anchors, [999])
  await page.getByRole('button', { name: '群管理', exact: true }).click()
  const manage = page.getByRole('dialog', { name: '群管理' })
  await manage.getByRole('button', { name: /群置顶/ }).click()
  const savedPin = manage.getByRole('listitem').filter({ hasText: '群消息 999' })
  await savedPin.getByText('置顶者', { exact: true }).waitFor()
  assert.deepEqual(await savedPin.locator('.app-avatar').allTextContents(), ['林', '我'])
  const drawerUnpin = savedPin.getByRole('button', { name: '取消置顶', exact: true })
  const drawerActionOffset = await distanceFromPinner(savedPin, drawerUnpin)
  assert.ok(drawerActionOffset > 0 && drawerActionOffset <= 128)
  await drawerUnpin.click()
  const keep = savedPin.getByRole('button', { name: '保留', exact: true })
  await focused(keep)
  await keep.click()
  await focused(drawerUnpin)
  assert.deepEqual(state.pins.map((item) => item.messageId), [999])
})

async function distanceFromPinner(row, action) {
  const attribution = await row.getByText('置顶者', { exact: true }).boundingBox()
  const control = await action.boundingBox()
  assert.ok(control.y <= attribution.y && control.y + control.height >= attribution.y + attribution.height)
  return control.x - attribution.x
}

test('收藏工作流保留快照、支持分页和媒体预览，重开原会话后定位', { timeout: 55000 }, async (t) => {
  const entries = [favorite(700, '找不到的原消息'), favorite(701, '私聊快照', { sourceType: 1, peerUserId: peer.userId,
    conversationId: direct.conversationId, messageId: 5, conversationName: peer.nickName }),
  favorite(702, JSON.stringify({ url: '/file/statics/fixture.png' }), { msgType: 2 }),
  ...Array.from({ length: 20 }, (_, i) => favorite(i + 100, `备忘 ${i + 1}`))]
  const { page, state, send, begin } = await openChat(t, { favorites: entries })
  await begin()
  const bubble = page.locator('[data-msg-id="12"] .message-row__bubble')
  for (let i = 0; i < 2; i += 1) {
    await bubble.click({ button: 'right' })
    await Promise.all([
      page.waitForResponse((response) => response.url().endsWith('/api/im/favorites')
        && response.request().method() === 'POST'),
      page.getByRole('button', { name: '收藏', exact: true }).click()
    ])
    await page.getByText('已收藏，可在消息收藏中查看').waitFor()
  }
  assert.deepEqual(state.favoriteWrites, Array.from({ length: 2 }, () => ({ sourceType: 2, groupId: 18, messageId: 12 })))
  const bookmark = favoritesTrigger(page)
  await bookmark.click()
  const drawer = favoritesDialog(page)
  await drawer.getByRole('button', { name: '加载更多' }).click()
  await drawer.getByText('备忘 20', { exact: true }).waitFor()
  assert.equal(await drawer.getByRole('button', { name: '预览图片' }).locator('img').getAttribute('src'), '/screen-api/file/thumb/fixture.png?size=s&v=2')
  await drawer.getByRole('button', { name: '预览图片' }).click()
  await drawer.getByRole('img', { name: '收藏的图片' }).waitFor()
  assert.equal(state.groupOpen, 0)
  await page.keyboard.press('Escape')
  await focused(drawer.getByRole('button', { name: '预览图片' }))
  const missing = drawer.getByRole('listitem').filter({ hasText: '找不到的原消息' })
  await missing.getByRole('button', { name: /找不到的原消息/ }).click()
  await drawer.getByRole('alert').getByText('原会话或原消息不可用，已为你保留收藏内容').waitFor()
  const trash = missing.getByRole('button', { name: '删除收藏' })
  await missing.hover()
  await trash.click()
  const removal = drawer.getByRole('group', { name: '删除这条收藏？' })
  await removal.getByText('找不到的原消息', { exact: true }).waitFor()
  await page.keyboard.press('Escape')
  await removal.waitFor({ state: 'hidden' })
  await focused(trash)
  assert.deepEqual(state.deletes, [])
  await trash.click()
  state.failDelete = true
  const deleteButton = removal.getByRole('button', { name: '删除收藏' })
  await deleteButton.click()
  await page.getByRole('region', { name: '操作提示' }).getByText('删除失败，请重试').waitFor()
  assert.equal(await removal.isVisible(), true)
  state.failDelete = false
  await deleteButton.click()
  await missing.waitFor({ state: 'detached' })
  assert.deepEqual(state.deletes, [700, 700])
  await focused(drawer.getByRole('searchbox', { name: '搜索收藏' }))
  await drawer.getByRole('searchbox', { name: '搜索收藏' }).fill('备忘 20')
  await drawer.getByText('备忘 20', { exact: true }).waitFor()
  await drawer.getByText('私聊快照').waitFor({ state: 'hidden' })
  await drawer.getByRole('searchbox', { name: '搜索收藏' }).fill('')
  await drawer.getByRole('button', { name: '单聊', exact: true }).click()
  await drawer.getByRole('button', { name: /私聊快照/ }).click()
  await drawer.waitFor({ state: 'hidden' })
  assert.equal(state.directOpen, 1)
  assert.match(page.url(), /conversationId=77/)
  await page.locator('[data-msg-id="5"].is-jump-flash').waitFor()
  await focused(bookmark)

  state.groupVisible = false
  send('visibility_changed', { groupId: 18, hidden: true })
  await page.locator('[data-conversation-id="g18"]').waitFor({ state: 'detached' })
  await bookmark.click()
  await drawer.getByRole('button', { name: /群消息 12$/ }).click()
  await drawer.waitFor({ state: 'hidden' })
  assert.equal(state.groupOpen, 2)
  assert.match(page.url(), /groupId=18/)
  await page.locator('[data-msg-id="12"].is-jump-flash').waitFor()
})

test('手机长按文字可以引用，滑动不会误触', async (t) => {
  const { page, state, begin } = await openChat(t, { width: 375, theme: 'porcelain' })
  state.remarks = [{ userId: peer.userId, remark: '好友备注' }]
  state.members[1].groupNickname = '群内称呼'
  await begin()
  const bubble = page.locator('[data-msg-id="12"] .message-row__bubble')
  const { x, y } = await bubble.boundingBox()
  const client = await page.context().newCDPSession(page)
  const touch = (type, dy = 0) => client.send('Input.dispatchTouchEvent', { type,
    touchPoints: type === 'touchEnd' ? [] : [{ x: x + 10, y: y + 12 + dy }] })
  await touch('touchStart')
  await touch('touchMove', -40)
  await page.waitForTimeout(550)
  await touch('touchEnd')
  const quote = page.getByRole('button', { name: '引用', exact: true })
  assert.equal(await quote.count(), 0)
  await touch('touchStart')
  await page.waitForTimeout(600)
  await touch('touchEnd')
  assert.ok(await quote.isVisible(), '长按后应显示引用')
  await quote.tap()
  await page.locator('.chat-window__quote-bar').filter({ hasText: '好友备注' }).waitFor()
  const input = page.getByRole('textbox', { name: '消息内容' })
  await input.fill('@')
  await page.getByRole('option', { name: /好友备注/ }).tap()
  assert.equal(await input.inputValue(), '@好友备注 ')
  await page.getByRole('button', { name: '发送消息', exact: true }).tap()
  await page.locator('.message-row__quote-text .message-row__mention').filter({ hasText: '@好友备注' }).waitFor()
  assert.equal(await page.locator('.message-row__quoted b').innerText(), '好友备注')
  assert.doesNotMatch(JSON.stringify(state.sent[0]), /好友备注/)
  assert.equal(JSON.parse(state.sent[0].content).quoteSender, '群内称呼')
  assert.equal(JSON.parse(state.sent[0].content).text, '@群内称呼')
})

// 覆盖松手后才开始的点击动效。只取按住时或动效结束后的矩形会漏掉中途的缩放。
async function clickAndMeasureMotion(locator) {
  await locator.hover()
  await locator.evaluate((el) => {
    const before = el.getBoundingClientRect()
    el.motionSample = new Promise(resolve => {
      el.addEventListener('click', () => {
        const start = performance.now()
        let drift = 0
        function sample() {
          const now = el.getBoundingClientRect()
          for (const edge of ['left', 'right', 'top', 'bottom']) {
            drift = Math.max(drift, Math.abs(now[edge] - before[edge]))
          }
          if (performance.now() - start < 420) requestAnimationFrame(sample)
          else resolve(Math.round(drift * 10) / 10)
        }
        requestAnimationFrame(sample)
      }, { once: true })
    })
  })
  await locator.click()
  return locator.evaluate(el => el.motionSample)
}

for (const theme of ['ink', 'tech']) {
  test(`${theme} 松手后置顶、公告和会话行边缘保持原位`, async (t) => {
    const { page, state, begin } = await openChat(t, { theme, pins: [pin(5)] })
    state.privateOpened = true
    await page.emulateMedia({ reducedMotion: 'no-preference' })
    await begin()
    const movement = {}
    movement.pin = await clickAndMeasureMotion(pinToggle(page))
    await page.locator('.group-pin-list__jump').waitFor()
    await page.keyboard.press('Escape')
    movement.notice = await clickAndMeasureMotion(announcementTrigger(page))
    await announcementDialog(page).waitFor()
    await page.keyboard.press('Escape')
    await announcementDialog(page).waitFor({ state: 'hidden' })
    for (const id of ['77', 'g18']) {
      const entry = page.locator(`[data-conversation-id="${id}"]`)
      movement[id] = await clickAndMeasureMotion(entry)
      assert.equal(await entry.getAttribute('aria-current'), 'true')
    }
    assert.deepEqual(movement, { pin: 0, notice: 0, 77: 0, g18: 0 })
  })
}

test('群聊短昵称和短消息不会把第三枚头衔挤到隐藏行', async (t) => {
  const { page, state, begin } = await openChat(t, { theme: 'porcelain' })
  state.members[1].role = 3
  state.groupMessages[state.groupCount] = { content: '换了' }
  state.appearances[peer.userId] = { titles: [
    { titleCode: 'core', titleName: '核心成员', colorKey: 'violet', iconKey: 'sparkles' },
    { titleCode: 'game', titleName: '游戏搭子', colorKey: 'violet', iconKey: 'gamepad' },
    { titleCode: 'night', titleName: '夜猫子', colorKey: 'slate', iconKey: 'moon' }
  ] }
  await begin()
  const strip = page.locator(`[data-msg-id="${state.groupCount}"] .message-row__sender .im-title-strip`)
  await strip.getByText('夜猫子').waitFor()
  for (const width of [1280, 390]) {
    await page.setViewportSize({ width, height: 840 })
    await strip.waitFor()
    const visible = await strip.evaluate(el => {
      const bounds = el.getBoundingClientRect()
      return [...el.children].filter(badge => {
        const rect = badge.getBoundingClientRect()
        return rect.top >= bounds.top && rect.bottom <= bounds.bottom && rect.right <= bounds.right
      }).map(badge => badge.innerText.trim())
    })
    assert.deepEqual(visible, ['核心成员', '游戏搭子', '夜猫子'], `${width}px`)
  }
})

test('窄屏群消息的昵称、群主、站点标签与三枚头衔完整换行', async t => {
  const { page, state, begin } = await openChat(t, { width: 360, role: 1 })
  const labels = [{ label: '超管', tone: 'accent' }, { label: '管理员', tone: 'neutral' }]
  Object.assign(state.members[0], { groupNickname: '卧龙先生', siteBadges: labels })
  Object.assign(state.members[1], { groupNickname: '春天里的一只猫', siteBadges: labels })
  state.groupMessages[11] = { senderId: user.userId, content: '好' }
  state.appearances[peer.userId] = { titles: [
    { titleCode: 'core', titleName: '核心成员', colorKey: 'violet', iconKey: 'sparkles' },
    { titleCode: 'game', titleName: '游戏搭子', colorKey: 'violet', iconKey: 'gamepad' },
    { titleCode: 'night', titleName: '夜猫子', colorKey: 'slate', iconKey: 'moon' }
  ] }
  await begin()
  for (const width of [320, 360, 390, 430]) {
    await page.setViewportSize({ width, height: 840 })
    for (const [id, name] of [[11, '卧龙先生'], [12, '春天里的一只猫']]) {
      const row = page.locator(`[data-msg-id="${id}"] .message-row__sender`)
      await row.getByText(name, { exact: true }).waitFor()
      await row.getByText('超管').waitFor()
      if (id === 12) await row.getByText('夜猫子').waitFor()
      const fits = await row.evaluate(el => {
        const box = el.getBoundingClientRect()
        return [...el.querySelectorAll('span')].every(item => {
          const r = item.getBoundingClientRect()
          return item.scrollWidth <= item.clientWidth + 1 && item.scrollHeight <= item.clientHeight + 1
            && r.left >= box.left - 1 && r.right <= box.right + 1 && r.bottom <= box.bottom + 1
        })
      })
      assert.ok(fits, `${width}px ${name}`)
    }
  }
})

test('聊天外观气泡选项显示各自的底色和纹理，双方预览跟随选择', async (t) => {
  const { page, state, begin } = await openChat(t, { theme: 'porcelain' })
  state.groupMessages[state.groupCount] = { senderId: user.userId }
  await begin()
  await page.getByRole('button', { name: '聊天外观' }).click()
  const options = page.locator('.appearance-option__bubble')
  await options.first().waitFor()
  const samples = await options.evaluateAll(nodes => nodes.map(node => {
    const style = getComputedStyle(node)
    return [style.backgroundColor, style.backgroundImage]
  }))
  assert.ok(samples.every(([color]) => color !== 'rgba(0, 0, 0, 0)'))
  assert.equal(new Set(samples.map(sample => sample.join(' '))).size, IM_BUBBLE_THEMES.length)
  const background = node => getComputedStyle(node).backgroundColor
  const mine = page.locator('.appearance-preview__bubble[data-chat-side="self"]')
  assert.equal(await mine.evaluate(background),
    await page.locator('.message-row__bubble[data-chat-side="self"]').evaluate(background))

  const cat = page.locator('.appearance-option__bubble[data-bubble-theme="cat"]')
  assert.notEqual(await cat.evaluate(node => getComputedStyle(node).backgroundImage), 'none')
  await cat.click()
  const preview = page.locator('.appearance-preview__bubble[data-bubble-theme="cat"]')
  await preview.nth(1).waitFor()
  assert.ok(await preview.evaluateAll(nodes => nodes.every(node => getComputedStyle(node).backgroundImage !== 'none')))
})

test('往返已有会话复用装扮，实时更新后仍能看到新样式', async (t) => {
  const { page, state, send, begin } = await openChat(t)
  state.privateOpened = true
  state.appearances[peer.userId] = { bubbleThemeId: 'cat' }
  await begin()
  const bubble = (theme) => page.locator(`.chat-bubble[data-bubble-theme="${theme}"]`).first()
  await bubble('cat').waitFor()
  const requests = []
  page.on('request', (request) => {
    const path = new URL(request.url()).pathname
    if (/\/api\/im\/(appearances|appearance\/me)$/.test(path)) requests.push(path)
  })
  await page.locator('[data-conversation-id="77"]').click()
  await page.locator('.chat-window__identity').getByText(peer.nickName, { exact: true }).waitFor()
  await page.locator('[data-conversation-id="g18"]').click()
  await page.locator('.chat-window__identity').getByText(group.groupName, { exact: true }).waitFor()
  await bubble('cat').waitFor()
  await page.waitForTimeout(450)
  assert.deepEqual(requests, [])
  state.appearances[peer.userId] = { bubbleThemeId: 'dog' }
  send('appearance_changed', { userId: peer.userId })
  await bubble('dog').waitFor()
})

test('科技主题离开聊天后暂停循环动画，返回时恢复且保留草稿', async (t) => {
  const { page, begin } = await openChat(t, { theme: 'tech' })
  await page.emulateMedia({ reducedMotion: 'no-preference' })
  await begin()
  const input = page.getByRole('textbox', { name: '消息内容' })
  await input.fill('第一行\n第二行\n第三行')
  assert.ok((await input.boundingBox()).height > 44)
  const loops = () => page.locator('.im-workspace').evaluate(root =>
    root.getAnimations({ subtree: true }).filter(animation => animation.playState === 'running' &&
      animation.effect?.getTiming().iterations === Infinity).map(animation => animation.animationName))
  assert.ok((await loops()).length > 0)
  await page.locator('a[href="/jobs"]').first().click()
  await page.locator('.im-workspace[data-mode="hidden"]').waitFor({ state: 'attached' })
  assert.deepEqual(await loops(), [])
  await page.goBack()
  await input.waitFor()
  assert.equal(await input.inputValue(), '第一行\n第二行\n第三行')
  assert.ok((await loops()).length > 0)
  await input.fill('单行')
  assert.equal((await input.boundingBox()).height, 44)
})

for (const theme of ['porcelain', 'tech', 'ink']) {
  test(`${theme} 开启动效时置顶定位停留在原文，助手和公告栏不位移`, async (t) => {
    const { page, begin } = await openChat(t, { theme, pins: [pin(12)], groupCount: 36500 })
    await page.emulateMedia({ reducedMotion: 'no-preference' })
    await begin()
    await page.waitForTimeout(650)
    const drift = []
    for (const target of [pinToggle(page), announcementTrigger(page), page.locator('.floating-ai-orb')]) {
      const box = await target.boundingBox()
      assert.ok(box)
      await page.mouse.move(box.x + box.width / 2, box.y + box.height / 2)
      await page.waitForTimeout(220)
      await page.mouse.down()
      await page.waitForTimeout(155)
      const pressed = await target.boundingBox()
      drift.push(Math.round(Math.max(Math.abs(pressed.x - box.x), Math.abs(pressed.y - box.y))))
      if (await target.evaluate(el => el.classList.contains('floating-ai-orb'))) {
        await page.mouse.up()
        await page.locator('.floating-ai-panel').waitFor()
        await target.click()
      } else {
        await page.mouse.move(2, 2)
        await page.mouse.up()
      }
    }
    const toggle = pinToggle(page)
    if (await toggle.getAttribute('aria-expanded') !== 'true') await toggle.click()
    await page.locator('.group-pin-list__jump').click()
    await page.waitForTimeout(1050)
    await page.locator('[data-msg-id="11"]').evaluate(row => { row.style.paddingTop = '380px' })
    await page.waitForFunction(() => {
      const row = document.querySelector('[data-msg-id="12"]')
      const area = row.closest('[role=region]').getBoundingClientRect()
      return row.getBoundingClientRect().bottom <= area.bottom
    })
    const visible = await page.locator('[data-msg-id="12"]').evaluate(row => {
      const area = row.closest('[role=region]').getBoundingClientRect()
      const rect = row.getBoundingClientRect()
      return rect.top >= area.top && rect.bottom <= area.bottom
    })
    assert.deepEqual({ visible, drift }, { visible: true, drift: [0, 0, 0] })
  })
}

test('跨年双向翻页限制消息节点，阅读时新消息不挤走原文，可直接回到最新', async (t) => {
  const { page, state, send, begin } = await openChat(t, { groupCount: 36500 })
  await begin()
  const area = page.getByRole('region', { name: '聊天消息' })
  const initialPreviews = await page.locator('dialog.image-lightbox').count()
  for (let i = 2; i <= 7; i++) {
    await area.evaluate(el => { el.scrollTop = 0 })
    await page.locator(`[data-msg-id="${36501 - i * 30}"]`).waitFor({ state: 'attached' })
    await page.waitForFunction(() => document.querySelector('.chat-window__messages').scrollTop > 0)
    assert.ok(await area.locator('[data-msg-id]').count() <= 90)
  }
  assert.equal(await page.locator('dialog.image-lightbox').count(), initialPreviews, '翻阅纯文字记录不应累积图片预览窗口')
  state.groupCount++
  send('group_message', groupMessage(36501))
  await area.evaluate(el => { el.scrollTop = el.scrollHeight })
  await page.locator('[data-msg-id="36410"]').waitFor({ state: 'attached' })
  assert.equal(await area.locator('[data-msg-id="36501"]').count(), 0)
  await page.getByRole('button', { name: '回到最新' }).click()
  await page.locator('[data-msg-id="36501"]').waitFor()
  await page.waitForFunction(() => {
    const list = document.querySelector('.chat-window__messages')
    return list.scrollHeight - list.clientHeight - list.scrollTop <= 1
  })
})

test('定位请求期间的新消息不会成为旧窗口的翻页锚点，回到底部不漏推送', async (t) => {
  const { page, state, begin, send } = await openChat(t, { groupCount: 1000, pins: [pin(50)] })
  await begin()
  state.waitForCursor = { cursor: 'around', started: gate(), response: gate() }
  await pinToggle(page).click()
  await page.locator('.group-pin-list__jump').click()
  await state.waitForCursor.started.wait
  send('group_message', groupMessage(1001))
  await page.locator('[data-msg-id="1001"]').waitFor({ state: 'attached' })
  state.waitForCursor.response.open()
  await page.locator('[data-msg-id="50"].is-jump-flash').waitFor()
  assert.equal(await page.locator('[data-msg-id="1001"]').count(), 0)
  const area = page.locator('.chat-window__messages')
  await area.evaluate(el => { el.scrollTop = el.scrollHeight })
  await page.locator('[data-msg-id="110"]').waitFor({ state: 'attached' })
  state.waitForCursor = { cursor: 'latest', started: gate(), response: gate() }
  await page.locator('.chat-window__latest').click()
  await state.waitForCursor.started.wait
  send('group_message', groupMessage(1002))
  await page.waitForTimeout(80)
  state.waitForCursor.response.open()
  await page.locator('[data-msg-id="1002"]').waitFor()
})

test('连续推送逐条显示，合并后台会话列表核对', async (t) => {
  const { page, begin, send, state } = await openChat(t)
  await begin()
  await page.waitForTimeout(400)
  const baseline = state.listRequests
  for (let i = 0; i < 6; i++) {
    const id = ++state.groupCount
    send('group_message', groupMessage(id))
    await page.locator(`[data-msg-id="${id}"]`).waitFor({ state: 'attached' })
    await page.waitForTimeout(225)
  }
  await page.waitForTimeout(1100)
  const requests = state.listRequests - baseline
  assert.ok(requests > 0 && requests <= 3, `6 条连续消息触发了 ${requests} 次列表核对`)
  assert.equal(await page.locator('[data-msg-id]').count(), state.groupCount)
})

test('旧的列表和未读响应不会覆盖核对期间刚到的消息', { timeout: 30000 }, async (t) => {
  const { page, begin, send, state } = await openChat(t)
  state.privateOpened = true
  await begin()
  await page.locator('[data-conversation-id="77"]').click()
  await page.locator('.chat-window__identity').getByText(peer.nickName, { exact: true }).waitFor()
  const groupRow = page.locator('[data-conversation-id="g18"]')
  const release = gate()
  const pending = ['/groups/conversations', '/unread/count'].map(async (path) => {
    const pattern = `**/api/im${path}`
    await page.route(pattern, async route => {
      await release.wait
      await route.fallback()
    }, { times: 1 })
    return page.waitForResponse(pattern)
  })
  const started = ['/groups/conversations', '/unread/count'].map(path => page.waitForRequest(`**/api/im${path}`))
  try {
    send('group_message', groupMessage(13))
    await Promise.all(started)
    send('group_message', groupMessage(14))
    await groupRow.getByText(/群消息 14/).waitFor()
    await groupRow.locator('[aria-label="2 条未读"]').waitFor()
  } finally {
    release.open()
  }
  await Promise.all(pending)
  await page.waitForTimeout(120)
  assert.match(await groupRow.innerText(), /群消息 14/)
  assert.equal(await groupRow.locator('[aria-label="2 条未读"]').count(), 1)
})

test('切换会话只滚动消息区，整页阅读位置不变', async (t) => {
  const { page, begin, state } = await openChat(t)
  state.privateOpened = true
  await begin()
  // 模拟桌面缩放或外层容器造成的页面溢出。
  await page.addStyleTag({ content: 'html { min-height: calc(100vh + 64px) !important; overflow-y: auto !important }' })
  await page.evaluate(() => window.scrollTo({ top: 12, behavior: 'instant' }))
  await page.waitForFunction(() => scrollY === 12)
  await page.locator('[data-conversation-id="77"]').click()
  await page.waitForURL('**/chat?conversationId=77')
  await page.locator('.chat-window__identity').getByText(peer.nickName, { exact: true }).waitFor()
  await page.waitForTimeout(300)
  assert.equal(await page.evaluate(() => scrollY), 12)
})

test('右键引用第二张历史图片时能明确看出选中哪张', async t => {
  const { page, state, begin } = await openChat(t)
  const images = [{ url: '/file/statics/first.png', width: 640, height: 480 }, { url: '/file/statics/second.png', width: 640, height: 480 }]
  state.groupMessages[12] = { msgType: 2, content: JSON.stringify({ url: images[0].url, images, caption: '高下立判' }) }
  await begin()
  const toggle = page.getByRole('button', { name: '展开 2' })
  await toggle.click({ timeout: 20000 })
  await page.getByRole('button', { name: '查看第 2 项图片' }).click({ button: 'right' })
  const quote = page.getByRole('button', { name: '引用', exact: true })
  await quote.waitFor()
  await quote.click()
  const bar = page.locator('.chat-window__quote-bar')
  assert.match(await bar.innerText(), /第 2 张/)
  assert.match(await bar.locator('img').getAttribute('src'), /thumb\/second\.png/)
  await page.getByRole('textbox', { name: '消息内容' }).fill('第二张更清楚')
  await page.getByRole('button', { name: '发送消息', exact: true }).click()
  const preview = page.locator('.message-row__quoted')
  await preview.waitFor()
  assert.deepEqual(JSON.parse(state.sent[0].content), {
    quoteId: 12, quoteText: '[图片 第 2 张]', quoteSender: peer.nickName, text: '第二张更清楚'
  })
  assert.match(await preview.locator('img').getAttribute('src'), /thumb\/second\.png/)
  // 收起后停在第一张，点回复缩略图要切回被引用的那张
  await page.getByRole('button', { name: '收起', exact: true }).click()
  await toggle.waitFor()
  await preview.click()
  await page.locator('[data-msg-id="12"] [data-media-index="1"].is-jump-flash').waitFor()
  await page.getByText('高下立判', { exact: true }).click({ button: 'right' })
  await quote.click()
  assert.match(await bar.innerText(), /高下立判/)
  assert.equal(await bar.locator('img').count(), 0)
})

test('手机长按混合附件中的视频，引用保留视频和序号', async t => {
  const { page, state, begin } = await openChat(t, { width: 390 })
  const items = [
    { url: '/file/statics/photo.png', mimeType: 'image/png' },
    { url: '/file/statics/emoji.png', emoji: true, alt: '笑' },
    { url: '/file/statics/movie.mp4', mimeType: 'video/mp4' }
  ]
  state.groupMessages[12] = { msgType: 2, content: JSON.stringify({ url: items[0].url, items, caption: '试试 :笑:' }) }
  await begin()
  const video = page.locator('.message-row__media-list > div').last()
  await video.scrollIntoViewIfNeeded()
  const { x, y, width, height } = await video.boundingBox()
  const client = await page.context().newCDPSession(page)
  await client.send('Input.dispatchTouchEvent', { type: 'touchStart', touchPoints: [{ x: x + width / 2, y: y + height / 2 }] })
  const quote = page.getByRole('button', { name: '引用', exact: true })
  await quote.waitFor()
  await client.send('Input.dispatchTouchEvent', { type: 'touchEnd', touchPoints: [] })
  assert.equal(await page.getByRole('button', { name: '复制图片' }).count(), 0)
  await quote.tap()
  const bar = page.locator('.chat-window__quote-bar')
  assert.match(await bar.innerText(), /视频 第 2 项/)
  assert.match(await bar.locator('video').getAttribute('src'), /movie\.mp4/)
})

test('查找聊天记录列出混合消息的每个附件，选中视频后定位到该项', async t => {
  const { page, state, begin } = await openChat(t)
  const items = [
    { url: '/file/statics/one.png' }, { url: '/file/statics/two.mp4', mimeType: 'video/mp4' }
  ]
  state.groupMessages[12] = { msgType: 2, content: JSON.stringify({ url: items[0].url, items }) }
  await begin()
  await page.getByRole('button', { name: '查找聊天记录' }).click()
  await page.getByRole('tab', { name: '图片与视频' }).click()
  const tiles = page.locator('.chat-search__media-tile')
  await tiles.nth(1).waitFor()
  assert.equal(await tiles.count(), 2)
  await tiles.nth(1).click()
  await page.locator('[data-msg-id="12"] [data-media-index="1"].is-jump-flash').waitFor()
})

test('群任务、投票和游戏邀请可直接引用卡片，摘要不暴露原始数据', async t => {
  const { page, state, begin } = await openChat(t)
  state.groupMessages[10] = { msgType: 10, content: JSON.stringify({ taskId: 17, title: '校对文档' }) }
  state.groupMessages[11] = { msgType: 11, content: JSON.stringify({ voteId: 22, title: '选时间', mode: 2 }) }
  state.groupMessages[12] = { msgType: 7, content: JSON.stringify({ roomId: 3, roomNo: '291', gameType: 'gomoku' }) }
  await begin()
  for (const [id, summary] of [[10, '[群任务] 校对文档'], [11, '[群投票] 选时间'], [12, '[五子棋邀请] 房间 291']]) {
    await page.locator(`[data-msg-id="${id}"] strong`).first().click({ button: 'right' })
    await page.getByRole('button', { name: '引用', exact: true }).click()
    const bar = await page.locator('.chat-window__quote-bar').innerText()
    assert.ok(bar.includes(summary), bar)
    assert.ok(!bar.includes('{'))
    await page.getByRole('button', { name: '取消引用' }).click()
  }
})
