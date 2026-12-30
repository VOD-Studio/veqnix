import assert from 'node:assert/strict'
import { EventEmitter, once } from 'node:events'
import { test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'

const account = { userId: 501, userName: 'fixture', nickName: '本地用户', emailVerified: '1' }
const teammate = { userId: 502, nickName: '本地群友', status: '0', role: 3 }
const remote = { userId: 8000000000000001, nickName: '远端用户', federationId: 'alice@peer.example', status: '0', role: 3 }
const formerMember = { userId: 8000000000000002, nickName: '已退群的远端用户', federationId: 'bob@peer.example', status: '1', role: 3 }
const group = {
  groupId: 18, groupName: '联邦试点群', memberCount: 3, myRole: 1,
  federation: { available: true, role: 'owner', archived: false, federationId: 'room@lxq.example' }
}
const fixturePng = Buffer.from(
  'iVBORw0KGgoAAAANSUhEUgAAABgAAAAYCAQAAABKfvVzAAAAFElEQVR42mNk+M9QzwAEjDAGNzYAAIoaB/5v5b1mAAAAAElFTkSuQmCC', 'base64')

test('联邦消息支持编辑、回应、提及和拍一拍', { timeout: 90_000 }, async (t) => {
  const { browser, server, baseUrl } = await startBrowserTestServer('chat-federation-actions', {
    channel: process.env.LXQ_BROWSER_CHANNEL || 'msedge'
  })
  t.after(async () => {
    await browser.close()
    await server.close()
  })
  const page = await browser.newPage({ viewport: { width: 1280, height: 850 }, reducedMotion: 'reduce' })
  await page.context().addCookies([{ name: 'Admin-Token', value: 'chat-federation-actions-fixture', url: baseUrl }])
  await page.addInitScript(() => localStorage.setItem('im-desktop-notify-dismissed', '1'))
  await page.route('https://fonts.googleapis.com/**', (route) => route.fulfill({ contentType: 'text/css', body: '' }))
  await page.routeWebSocket('**/ws/game', () => {})
  const outgoing = new EventEmitter()
  let chatSocket
  await page.routeWebSocket('**/ws/chat', (socket) => {
    chatSocket = socket
    socket.send(JSON.stringify({ type: 'ready', data: { userId: account.userId } }))
    socket.onMessage((raw) => {
      const frame = JSON.parse(String(raw))
      if (frame.type === 'heartbeat') socket.send(JSON.stringify({ type: 'heartbeat_ack', data: {} }))
      if (frame.type === 'group_message') outgoing.emit('message', frame.data)
    })
  })

  const common = { groupId: 18, sendTime: '2026-12-11T12:00:00Z', federationStatus: 'confirmed', msgType: 1 }
  let mine = { ...common, msgId: 21, senderId: account.userId, content: '我的消息',
    federationId: '21@lxq.example', federationSeq: 1 }
  let peer = { ...common, msgId: 22, senderId: remote.userId, content: '远端消息',
    federationId: '22@peer.example', senderFederationId: remote.federationId, federationSeq: 2 }
  const oldMessage = { ...common, msgId: 23, senderId: formerMember.userId, content: '已退群成员的历史消息',
    federationId: '23@peer.example', senderFederationId: formerMember.federationId, federationSeq: 3 }
  const edits = []
  const reactions = []
  const pats = []
  let galleryUploads = 0
  const stickerUrl = '/file/statics/stickers/cheer.png'
  const stickerKey = 'lxq-image-cheer'
  await page.route(/\/(?:screen-api|dev-api)\//, (route) => {
    const request = route.request()
    const path = new URL(request.url()).pathname.replace(/^\/(?:screen-api|dev-api)/, '')
    const reply = (data) => route.fulfill({ json: { code: 200, data } })
    if (path.endsWith('/getInfo')) return reply({ user: account, roles: ['common'], permissions: [] })
    if (path.endsWith('/groups/conversations') || path.endsWith('/groups/contacts')) return reply([group])
    if (path === '/api/im/groups/18' || path === '/api/im/groups/18/conversation') return reply(group)
    if (path.endsWith('/groups/18/members')) return reply([{ ...account, status: '0', role: 1 }, teammate, remote, formerMember])
    if (path.endsWith('/groups/18/messages')) return reply({ records: [mine, peer, oldMessage], pageNum: 1, hasMore: false })
    if (path === '/api/im/stickers') return reply([{ name: '加油', url: stickerUrl }])
    if (path === stickerUrl) return route.fulfill({ contentType: 'image/png', body: fixturePng })
    if (path === '/file/upload' && request.method() === 'POST') {
      galleryUploads += 1
      if (galleryUploads === 2) return route.fulfill({ json: { code: 500, msg: '第二张暂时上传失败' } })
      return reply({ url: `/statics/kizuna/gallery-${galleryUploads}.png` })
    }
    if (path.startsWith('/file/statics/kizuna/gallery-') || path.startsWith('/file/thumb/kizuna/gallery-')) return route.fulfill({ contentType: 'image/png', body: fixturePng })
    if (path.endsWith('/federation/rooms/18/messages/21') && request.method() === 'PATCH') {
      edits.push(request.postDataJSON())
      if (edits.length === 1) return route.fulfill({ json: { code: 500, msg: '暂时无法保存修改' } })
      mine = { ...mine, content: edits.at(-1).text, edited: true }
      return reply(mine)
    }
    if (path.endsWith('/federation/rooms/18/messages/22/reactions') && request.method() === 'PUT') {
      reactions.push(request.postDataJSON())
      const { emoji, active, media } = reactions.at(-1)
      const item = { emoji: media ? stickerKey : emoji, userIds: [String(account.userId)] }
      if (media) item.media = { ...media, mimeType: 'image/png' }
      peer = { ...peer, reactions: active ? [item] : [] }
      return reply(peer)
    }
    if (path.endsWith(`/api/im/users/${remote.userId}/pat`) && request.method() === 'POST') {
      pats.push(new URL(request.url()).searchParams.get('groupId'))
      return reply({ groupId: 18, actorUserId: account.userId, actorNickName: account.nickName,
        targetUserId: remote.userId, targetNickName: remote.nickName, clientMsgId: 'native-pat-fixture', suffix: '' })
    }
    return reply([])
  })

  await page.goto(`${baseUrl}/chat?groupId=18`, { waitUntil: 'commit' })
  const menu = page.getByRole('group', { name: '消息操作', exact: true })
  const ownMessage = page.getByText('我的消息', { exact: true })
  await ownMessage.waitFor({ timeout: 45_000 })
  await ownMessage.click({ button: 'right' })
  await menu.getByRole('button', { name: '编辑消息', exact: true }).click()
  const editor = page.getByRole('dialog', { name: '编辑消息', exact: true })
  const text = editor.getByRole('textbox', { name: '消息内容', exact: true })
  assert.equal(await text.inputValue(), '我的消息')
  await text.fill('改过的消息')
  const save = editor.getByRole('button', { name: '保存修改', exact: true })
  await save.click()
  await editor.getByRole('alert').getByText('暂时无法保存修改').waitFor()
  assert.equal(await text.inputValue(), '改过的消息')
  await save.click()
  await editor.waitFor({ state: 'hidden' })
  const edited = page.locator('.message-row').filter({ hasText: '改过的消息' })
  await edited.getByText('已编辑', { exact: true }).waitFor()
  assert.deepEqual(edits, [{ text: '改过的消息' }, { text: '改过的消息' }])

  await page.getByText('远端消息', { exact: true }).click({ button: 'right' })
  assert.equal(await menu.getByRole('button', { name: '编辑消息', exact: true }).count(), 0)
  await menu.getByRole('button', { name: '添加回应', exact: true }).click()
  const picker = page.getByRole('dialog', { name: '添加回应', exact: true })
  await picker.getByRole('button', { name: '回应 👍', exact: true }).first().click()
  await picker.waitFor({ state: 'hidden' })
  const chip = page.getByRole('button', { name: '👍 1 人回应', exact: true })
  await chip.waitFor()
  assert.equal(await chip.getAttribute('aria-pressed'), 'true')
  await chip.click()
  await chip.waitFor({ state: 'detached' })
  assert.deepEqual(reactions, [{ emoji: '👍', active: true }, { emoji: '👍', active: false }])

  await page.getByText('远端消息', { exact: true }).click({ button: 'right' })
  await menu.getByRole('button', { name: '添加回应', exact: true }).click()
  await picker.getByRole('tab', { name: '大表情', exact: true }).click()
  await picker.getByRole('button', { name: '回应表情 加油', exact: true }).click()
  await picker.waitFor({ state: 'hidden' })
  const imageChip = page.getByRole('button', { name: '加油 1 人回应', exact: true })
  await imageChip.locator('img').waitFor()
  assert.equal(await imageChip.getAttribute('aria-pressed'), 'true')
  await imageChip.click()
  await imageChip.waitFor({ state: 'detached' })
  assert.deepEqual(reactions.slice(2), [
    { emoji: '加油', active: true, media: { url: stickerUrl, alt: '加油' } },
    { emoji: stickerKey, active: false }
  ])

  chatSocket.send(JSON.stringify({ type: 'group_event', data: { groupId: 18, action: 'message_updated',
    updatedMessage: { ...peer, edited: true, content: '远端修改后的消息', reactions: [{ emoji: '🎉', userIds: [String(remote.userId)] }] }
  } }))
  const peerUpdated = page.locator('.message-row').filter({ hasText: '远端修改后的消息' })
  await peerUpdated.getByText('已编辑', { exact: true }).waitFor()
  assert.equal(await peerUpdated.getByRole('button', { name: '🎉 1 人回应', exact: true }).getAttribute('aria-pressed'), 'false')
  await peerUpdated.getByRole('button', { name: '远端用户的操作', exact: true }).press('Enter')
  await page.getByRole('group', { name: '头像操作', exact: true }).getByRole('button', { name: '拍一拍' }).click()
  await page.getByText('你拍了拍远端用户', { exact: true }).waitFor()
  assert.deepEqual(pats, ['18'])

  chatSocket.send(JSON.stringify({ type: 'group_message', data: {
    ...common, msgId: 24, senderId: teammate.userId, content: '@远端用户 有空来看看', federationId: '24@lxq.example',
    federationSeq: 4, mentionList: [{ userId: remote.userId, nickName: remote.nickName }]
  } }))
  await page.locator('.message-row').filter({ hasText: '有空来看看' })
    .locator('.message-row__mention').getByText('@远端用户', { exact: true }).waitFor()

  const composer = page.getByRole('textbox', { name: '消息内容', exact: true })
  await composer.fill('@')
  const mentions = page.getByRole('dialog', { name: '选择要提醒的成员' })
  await mentions.waitFor()
  assert.equal(await mentions.getByRole('option', { name: /已退群的远端用户/ }).count(), 0)
  await composer.fill(`@${remote.federationId}`)
  await mentions.getByRole('option', { name: /远端用户/ }).click()
  assert.equal(await composer.inputValue(), '@远端用户 ')
  const send = page.getByRole('button', { name: '发送消息', exact: true })
  const [pickerMessage] = await Promise.all([
    once(outgoing, 'message', { signal: AbortSignal.timeout(5_000) }).then(([message]) => message),
    send.click()
  ])
  assert.deepEqual(pickerMessage.mentionUserIds, [remote.userId])
  assert.equal(pickerMessage.content, '@远端用户')

  await page.setViewportSize({ width: 390, height: 844 })
  const oldRow = page.locator('.message-row').filter({ hasText: oldMessage.content })
  await oldRow.waitFor()
  assert.equal(await oldRow.getByRole('button', { name: '已退群的远端用户的操作' }).count(), 0)
  await peerUpdated.getByRole('button', { name: '远端用户的操作', exact: true }).click()
  await page.getByRole('group', { name: '头像操作', exact: true }).getByRole('button', { name: '@ 远端用户', exact: true }).click()
  assert.equal(await composer.inputValue(), '@远端用户 ')
  const [avatarMessage] = await Promise.all([
    once(outgoing, 'message', { signal: AbortSignal.timeout(5_000) }).then(([message]) => message),
    send.click()
  ])
  assert.deepEqual(avatarMessage.mentionUserIds, [remote.userId])
  assert.equal(avatarMessage.content, '@远端用户')

  await page.setViewportSize({ width: 1280, height: 850 })
  await page.locator('input[type="file"][accept^="image/"]').setInputFiles([
    { name: 'first.png', mimeType: 'image/png', buffer: fixturePng },
    { name: 'second.png', mimeType: 'image/png', buffer: fixturePng }
  ])
  const separate = page.getByRole('radio', { name: '逐张发送', exact: true })
  await separate.waitFor()
  assert.equal(await separate.getAttribute('aria-checked'), 'true')
  const sent = []
  const collectSent = data => sent.push(data)
  outgoing.on('message', collectSent)
  await composer.fill('图集配文')
  await send.click()
  const retry = page.getByRole('button', { name: '重发', exact: true })
  await retry.waitFor()
  assert.deepEqual(sent.map(frame => frame.msgType), [1, 2])
  assert.equal(sent[0].content, '图集配文')
  await Promise.all([once(outgoing, 'message', { signal: AbortSignal.timeout(5_000) }), retry.click()])
  outgoing.off('message', collectSent)
  assert.equal(galleryUploads, 3, '重发只补传失败的图片')
  assert.deepEqual(sent.map(frame => frame.msgType), [1, 2, 2])
  assert.equal(new Set(sent.map(frame => frame.clientMsgId)).size, 3)
  assert.deepEqual(sent.slice(1).map(frame => JSON.parse(frame.content)), [
    { url: '/file/statics/kizuna/gallery-1.png' }, { url: '/file/statics/kizuna/gallery-3.png' }
  ])
  sent.forEach((frame, index) => chatSocket.send(JSON.stringify({ type: 'group_message_ack', data: {
    ...common, ...frame, msgId: 25 + index, senderId: account.userId, federationId: `${25 + index}@lxq.example`, federationSeq: 5 + index
  } })))
  await page.locator('.message-row[data-msg-id="25"]').getByText('图集配文', { exact: true }).waitFor()
  await page.locator('.message-row[data-msg-id="26"] img[alt="图片消息"]').waitFor()
  await page.locator('.message-row[data-msg-id="27"] img[alt="图片消息"]').click({ button: 'right' })
  await menu.getByRole('button', { name: '引用', exact: true }).click()
  assert.match(await page.locator('.chat-window__quote-thumb').getAttribute('src'), /gallery-3/)
  await page.getByRole('button', { name: '取消引用' }).click()

  await page.setViewportSize({ width: 390, height: 844 })
  await page.locator('input[accept="image/*,video/*"]').setInputFiles([
    { name: 'one.png', mimeType: 'image/png', buffer: fixturePng },
    { name: 'clip.mp4', mimeType: 'video/mp4', buffer: Buffer.from('fixture') },
    { name: 'two.png', mimeType: 'image/png', buffer: fixturePng }
  ])
  const album = page.getByRole('dialog', { name: '选择照片和视频' })
  assert.equal(await album.getByRole('checkbox', { name: '原图' }).count(), 0)
  await album.getByLabel('发送后合并展示').check()
  await album.getByLabel('按类型分组').check()
  const mixed = []
  const collect = data => mixed.push(data)
  outgoing.on('message', collect)
  await album.getByRole('button', { name: '发送 (3)' }).click()
  for (let i = 0; i < 80 && mixed.length < 2; i++) await new Promise(resolve => setTimeout(resolve, 100))
  outgoing.off('message', collect)
  // 对端看不到本站的批次标记，跨站合并的图片必须在同一条消息里。
  assert.deepEqual(mixed.map(frame => frame.msgType), [2, 6])
  assert.deepEqual(JSON.parse(mixed[0].content), {
    url: '/file/statics/kizuna/gallery-4.png',
    images: [{ url: '/file/statics/kizuna/gallery-4.png' }, { url: '/file/statics/kizuna/gallery-5.png' }]
  })
  assert.equal(JSON.parse(mixed[1].content).batch, undefined)
  await page.setViewportSize({ width: 1280, height: 850 })
  await page.getByRole('button', { name: '切换为小窗', exact: true }).click()
  const remoteAvatar = '[data-mode="pip"] button[aria-label="远端用户的操作"]'
  await page.waitForFunction((selector) => globalThis.documentPictureInPicture?.window?.document.querySelector(selector),
    remoteAvatar, { polling: 100 })
  await page.evaluate((selector) => documentPictureInPicture.window.document.querySelector(selector).click(), remoteAvatar)
  const compactMention = await page.waitForFunction(() => [...documentPictureInPicture.window.document
    .querySelectorAll('[aria-label="头像操作"] button')].find((button) => button.textContent.trim() === '@ 远端用户'),
    undefined, { polling: 100 })
  await compactMention.evaluate((button) => button.click())
  assert.equal(await page.evaluate(() => documentPictureInPicture.window.document
    .querySelector('textarea[aria-label="消息内容"]').value), '@远端用户 ')
  await page.evaluate(() => documentPictureInPicture.window.close())
})

test('跨站小表情保持常规气泡尺寸，跨站 @我 触发专门提醒与高亮', { timeout: 90_000 }, async (t) => {
  const { browser, server, baseUrl } = await startBrowserTestServer('chat-federation-emoji-mention', {
    channel: process.env.LXQ_BROWSER_CHANNEL || 'msedge'
  })
  t.after(async () => {
    await browser.close()
    await server.close()
  })
  const page = await browser.newPage({ viewport: { width: 1280, height: 850 }, reducedMotion: 'reduce' })
  await page.context().addCookies([{ name: 'Admin-Token', value: 'chat-federation-emoji-mention-fixture', url: baseUrl }])
  await page.addInitScript(() => localStorage.setItem('im-desktop-notify-dismissed', '1'))
  await page.route('https://fonts.googleapis.com/**', (route) => route.fulfill({ contentType: 'text/css', body: '' }))
  await page.routeWebSocket('**/ws/game', () => {})

  let chatSocket
  await page.routeWebSocket('**/ws/chat', (socket) => {
    chatSocket = socket
    socket.send(JSON.stringify({ type: 'ready', data: { userId: account.userId } }))
    socket.onMessage((raw) => {
      const frame = JSON.parse(String(raw))
      if (frame.type === 'heartbeat') socket.send(JSON.stringify({ type: 'heartbeat_ack', data: {} }))
    })
  })

  const secondGroup = {
    groupId: 28, groupName: '远端提醒群', memberCount: 2, myRole: 3, mentionUnread: false,
    federation: { available: true, role: 'mirror', archived: false, federationId: 'room2@peer.example' }
  }
  const dogeUrl = '/file/statics/kizuna/doge.png'
  const smileUrl = '/file/statics/kizuna/smile.png'
  const photoUrl = '/file/statics/kizuna/photo.png'
  const videoUrl = '/file/statics/kizuna-video/central-test-token'
  // 32×32 VP9 WebM，包含三帧，使用固定字节避免浏览器录制时序影响验证。
  const videoBytes = Buffer.from(
    'GkXfo59ChoEBQveBAULygQRC84EIQoKEd2VibUKHgQJChYECGFOAZwH/////////EU2bdKtNu4tTq4QVSalmU6yBoU27i1OrhBZUrmtTrIHLTbuMU6uEElTDZ1OsggEc7AEAAAAAAABoAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAVSalmpSrXsYMPQkBNgIxMYXZmNjEuMS4xMDBXQYxMYXZmNjEuMS4xMDAWVK5rzK4BAAAAAAAAQ9eBAXPFiGmQb07QJt6enIEAIrWcg3VuZIiBAIaFVl9WUDmDgQEj44OEBfXhAOCUsIEguoEgmoECVbCIVbeBAlW4gQISVMNn2nNzn2PAgGfImUWjh0VOQ09ERVJEh4xMYXZmNjEuMS4xMDBzc7VjwItjxYhpkG9O0CbenmfIpEWjh0VOQ09ERVJEh5dMYXZjNjEuMy4xMDAgbGlidnB4LXZwOR9DtnVAveeBAKNAjYEAAICCSYNCAAHwAfYAOCQcGEoAAPB8sXEeMfrLth0Z3prwAAB+lxcML/D1P6gBrbzKlv/ns5m1w7wLM7EwlSomUCRuVHOxh8dpuEII1TPlqijuzqP5bToNSBJHPQCRdkTpdT2JH1nPcuikJL5z+S1rCwj9kw3dnMty5Z4/5QQhXurdfSQgnu9LBUHAAKOTgQBkAIYAQJKcAFAAAAMgAABDQKOTgQDIAIYAQJKcAE7gAAMgAABDQA==', 'base64')
  const existingEmojiId = 'emoji-d232fe05-7cd0-4af4-8899-cc8bbeeb8d38'
  const inlineDoge = {
    url: dogeUrl, mediaId: `${existingEmojiId}@peer.example`, alt: 'doge', width: 256, height: 256, emoji: true
  }
  const videoItem = { url: videoUrl, mimeType: 'video/webm' }
  const common = { groupId: 18, sendTime: '2026-12-12T10:37:00Z', federationStatus: 'confirmed' }
  const initialMessages = [
    { ...common, msgId: 30, msgType: 1, senderId: account.userId, content: '😀', federationId: '30@lxq.example', federationSeq: 1 },
    { ...common, msgId: 31, msgType: 1, senderId: remote.userId, senderDisplayName: remote.nickName,
      senderFederationId: remote.federationId, content: '🐶🐶', federationId: '31@peer.example', federationSeq: 2 },
    { ...common, msgId: 32, msgType: 2, senderId: remote.userId, senderDisplayName: remote.nickName,
      senderFederationId: remote.federationId, federationId: '32@peer.example', federationSeq: 3,
      content: JSON.stringify({
        url: dogeUrl, width: 24, height: 24, alt: '[doge]',
        images: Array.from({ length: 7 }, () => ({ url: dogeUrl, alt: '[doge]', width: 24, height: 24 }))
      }) },
    { ...common, msgId: 33, msgType: 2, senderId: remote.userId, senderDisplayName: remote.nickName,
      senderFederationId: remote.federationId, federationId: '33@peer.example', federationSeq: 4,
      content: JSON.stringify({ url: '/file/statics/kizuna/wave.gif', width: 24, height: 24, alt: '[doge]', sticker: true }) },
    { ...common, msgId: 34, msgType: 2, senderId: remote.userId, senderDisplayName: remote.nickName,
      senderFederationId: remote.federationId, federationId: '34@peer.example', federationSeq: 5,
      content: JSON.stringify({
        url: dogeUrl, width: 256, height: 256,
        images: Array.from({ length: 7 }, () => ({ url: dogeUrl, width: 256, height: 256 }))
      }) },
    // Violet 单张小表情：media_id 以 emoji- 开头，alt 无方括号，原图 256x256
    { ...common, msgId: 35, msgType: 2, senderId: remote.userId, senderDisplayName: remote.nickName,
      senderFederationId: remote.federationId, federationId: '35@peer.example', federationSeq: 6,
      content: JSON.stringify({ url: dogeUrl, alt: 'doge', width: 256, height: 256, emoji: true }) },
    // Violet 多个不同小表情：alt 无方括号，URL 不同，全部带 emoji: true
    { ...common, msgId: 36, msgType: 2, senderId: remote.userId, senderDisplayName: remote.nickName,
      senderFederationId: remote.federationId, federationId: '36@peer.example', federationSeq: 7,
      content: JSON.stringify({
        url: dogeUrl, emoji: true,
        images: [
          { url: dogeUrl, alt: 'doge', width: 256, height: 256, emoji: true },
          { url: smileUrl, alt: 'smile', width: 256, height: 256, emoji: true }
        ]
      }) },
    // Violet 文字 + @提及 + 小表情混排：caption 含 :doge:，同时 mentionList 含 @本地用户
    { ...common, msgId: 37, msgType: 2, senderId: remote.userId, senderDisplayName: remote.nickName,
      senderFederationId: remote.federationId, federationId: '37@peer.example', federationSeq: 8,
      mentionList: [{ userId: account.userId, nickName: account.nickName }],
      content: JSON.stringify({
        url: dogeUrl, alt: 'doge', width: 256, height: 256, emoji: true,
        caption: '@本地用户 修多少了 :doge::doge:'
      }) },
    // Violet 真图片 + caption 行内小表情混排：图片走图片框，小表情内联到配文中
    { ...common, msgId: 38, msgType: 2, senderId: remote.userId, senderDisplayName: remote.nickName,
      senderFederationId: remote.federationId, federationId: '38@peer.example', federationSeq: 9,
      content: JSON.stringify({
        url: photoUrl, caption: '看截图 :doge:',
        images: [
          { url: photoUrl, width: 800, height: 600 },
          { url: dogeUrl, alt: 'doge', width: 256, height: 256, emoji: true }
        ]
      }) },
    { ...common, msgId: 39, msgType: 6, senderId: remote.userId, senderDisplayName: remote.nickName,
      senderFederationId: remote.federationId, federationId: '39@peer.example', federationSeq: 10,
      content: JSON.stringify({
        url: videoUrl, duration: 2, caption: `视频配文 :doge: :violet.${existingEmojiId}: :missing:`,
        items: [videoItem, inlineDoge, { ...inlineDoge, mediaId: undefined, url: smileUrl, alt: 'smile' }]
      }) },
    { ...common, msgId: 41, msgType: 2, senderId: remote.userId, senderDisplayName: remote.nickName,
      senderFederationId: remote.federationId, federationId: '41@peer.example', federationSeq: 11,
      content: JSON.stringify({
        url: photoUrl, caption: '多媒体配文 :doge:', items: [
          { url: photoUrl, mimeType: 'image/png', alt: '附件图片' }, videoItem, inlineDoge
        ]
      }) },
    { ...common, msgId: 42, msgType: 1, senderId: remote.userId, senderDisplayName: remote.nickName,
      senderFederationId: remote.federationId, federationId: '42@peer.example', federationSeq: 12,
      content: '普通文字 :doge: [小丑]' }
  ]
  const secondGroupMessages = []

  await page.route(/\/(?:screen-api|dev-api)\//, (route) => {
    const path = new URL(route.request().url()).pathname.replace(/^\/(?:screen-api|dev-api)/, '')
    const reply = (data) => route.fulfill({ json: { code: 200, data } })
    if (path.endsWith('/getInfo')) return reply({ user: account, roles: ['common'], permissions: [] })
    if (path === '/api/im/users/remarks') return reply([{ userId: teammate.userId, remark: '队友备注' }])
    if (path.endsWith('/groups/conversations') || path.endsWith('/groups/contacts')) return reply([group, secondGroup])
    if (path === '/api/im/groups/18' || path === '/api/im/groups/18/conversation') return reply(group)
    if (path === '/api/im/groups/28' || path === '/api/im/groups/28/conversation') return reply(secondGroup)
    if (path.endsWith('/groups/18/members') || path.endsWith('/groups/28/members')) {
      return reply([{ ...account, status: '0', role: 1 }, remote])
    }
    if (path.endsWith('/groups/18/messages')) return reply({ records: initialMessages, pageNum: 1, hasMore: false })
    if (path.endsWith('/groups/28/messages')) return reply({ records: secondGroupMessages, pageNum: 1, hasMore: false })
    if (path === '/file/statics/kizuna/wave.gif' || path === dogeUrl || path === smileUrl || path === photoUrl || path.startsWith('/file/thumb/kizuna/')) {
      return route.fulfill({ contentType: 'image/png', body: fixturePng })
    }
    if (path === videoUrl) {
      const range = route.request().headers().range
      if (!range) return route.fulfill({ contentType: 'video/webm', body: videoBytes })
      const start = Number(/^bytes=(\d+)-/.exec(range)?.[1] || 0)
      return route.fulfill({
        status: 206,
        headers: {
          'content-type': 'video/webm',
          'content-range': `bytes ${start}-${videoBytes.length - 1}/${videoBytes.length}`,
          'accept-ranges': 'bytes'
        },
        body: videoBytes.subarray(start)
      })
    }
    return reply([])
  })

  await page.goto(`${baseUrl}/chat?groupId=18`, { waitUntil: 'commit' })
  const localEmojiRow = page.locator('.message-row[data-msg-id="30"]')
  await localEmojiRow.waitFor({ timeout: 45_000 })
  assert.equal(await localEmojiRow.locator('.message-row__bubble.is-big-emoji').count(), 1)

  const remoteUnicodeRow = page.locator('.message-row[data-msg-id="31"]')
  await remoteUnicodeRow.waitFor()
  assert.equal(await remoteUnicodeRow.locator('.message-row__bubble.is-big-emoji').count(), 0)

  const multiDogeRow = page.locator('.message-row[data-msg-id="32"]')
  await multiDogeRow.waitFor()
  assert.equal(await multiDogeRow.locator('.message-row__gallery').count(), 0)
  assert.equal(await multiDogeRow.locator('.message-row__bubble--emoji-strip img').count(), 7)
  assert.equal(await multiDogeRow.locator('img').first().getAttribute('src'), '/screen-api/file/thumb/kizuna/doge.png?size=s&v=2')
  const firstDogeBox = await multiDogeRow.locator('.message-row__bubble--emoji-strip img').first().boundingBox()
  assert.ok(firstDogeBox && firstDogeBox.width <= 32 && firstDogeBox.height <= 32,
    `expected compact inline emoji, got ${JSON.stringify(firstDogeBox)}`)

  const singleDogeRow = page.locator('.message-row[data-msg-id="33"]')
  await singleDogeRow.waitFor()
  assert.equal(await singleDogeRow.locator('.message-row__inline-emoji img').getAttribute('src'), '/screen-api/file/statics/kizuna/wave.gif')
  assert.equal(await singleDogeRow.locator('.message-row__imagewrap.is-sticker').count(), 0)
  const singleDogeBox = await singleDogeRow.locator('.message-row__bubble--emoji-strip img').boundingBox()
  assert.ok(singleDogeBox && singleDogeBox.width <= 32 && singleDogeBox.height <= 32,
    `expected compact single emoji, got ${JSON.stringify(singleDogeBox)}`)

  const hiDogeRow = page.locator('.message-row[data-msg-id="34"]')
  await hiDogeRow.waitFor()
  assert.equal(await hiDogeRow.locator('.message-row__gallery').count(), 0)
  assert.equal(await hiDogeRow.locator('.message-row__bubble--emoji-strip img').count(), 7)
  const hiDogeBox = await hiDogeRow.locator('.message-row__bubble--emoji-strip img').first().boundingBox()
  assert.ok(hiDogeBox && hiDogeBox.width <= 32 && hiDogeBox.height <= 32,
    `expected compact hi-dpi inline emoji, got ${JSON.stringify(hiDogeBox)}`)

  const violetSingleRow = page.locator('.message-row[data-msg-id="35"]')
  await violetSingleRow.waitFor()
  assert.equal(await violetSingleRow.locator('.message-row__imagewrap').count(), 0)
  const violetSingleBox = await violetSingleRow.locator('.message-row__bubble--emoji-strip img').boundingBox()
  assert.ok(violetSingleBox && violetSingleBox.width <= 28 && violetSingleBox.height <= 28,
    `expected compact Violet single emoji, got ${JSON.stringify(violetSingleBox)}`)

  const violetMultiRow = page.locator('.message-row[data-msg-id="36"]')
  await violetMultiRow.waitFor()
  assert.equal(await violetMultiRow.locator('.message-row__gallery').count(), 0)
  assert.equal(await violetMultiRow.locator('.message-row__bubble--emoji-strip img').count(), 2)

  const violetMixedRow = page.locator('.message-row[data-msg-id="37"]')
  await violetMixedRow.waitFor()
  assert.equal(await violetMixedRow.locator('.message-row__bubble--emoji-mixed img').count(), 2)
  await violetMixedRow.locator('.message-row__mention.is-me').getByText('@本地用户', { exact: true }).waitFor()
  const mixedText = await violetMixedRow.locator('.message-row__bubble--emoji-mixed').textContent()
  assert.ok(mixedText && mixedText.includes('修多少了') && !mixedText.includes(':doge:'),
    `expected :doge: tokens replaced by inline images, got ${JSON.stringify(mixedText)}`)

  const violetPhotoAndEmojiRow = page.locator('.message-row[data-msg-id="38"]')
  await violetPhotoAndEmojiRow.waitFor()
  assert.equal(await violetPhotoAndEmojiRow.locator('.message-row__gallery').count(), 0)
  assert.equal(await violetPhotoAndEmojiRow.locator('.message-row__imagewrap').count(), 1)
  assert.equal(await violetPhotoAndEmojiRow.locator('.message-row__image-caption img').count(), 1)

  const videoRow = page.locator('.message-row[data-msg-id="39"]')
  await videoRow.locator('video[playsinline]').waitFor()
  assert.equal(await videoRow.locator('video[controls]').count(), 0, '封面不显示原生播放条')
  const play = videoRow.getByRole('button', { name: /播放视频/ })
  await play.getByText('0:02').waitFor()
  assert.equal(await videoRow.locator('.message-row__gallery').count(), 0)
  const inlineImage = videoRow.locator('.message-row__image-caption img')
  assert.equal(await inlineImage.count(), 2)
  await videoRow.getByText(/视频配文.*:missing:/).waitFor()
  await page.waitForFunction(() => document.querySelector('[data-msg-id="39"] video')?.videoWidth === 32)
  await videoRow.locator('video').evaluate(video => {
    video.playbackRate = 0.25
    video.addEventListener('playing', () => { video.dataset.playedWithControls = String(video.controls) })
  })
  await play.click()
  await page.locator('[data-msg-id="39"] video[data-played-with-controls="true"]').waitFor()
  await play.waitFor()
  await videoRow.getByRole('button', { name: 'doge', exact: true }).last().click()
  await page.getByRole('button', { name: '关闭图片预览' }).click()

  const mixedMedia = page.locator('.message-row[data-msg-id="41"]')
  const mediaList = mixedMedia.locator('.message-row__media-list > div')
  assert.equal(await mediaList.count(), 2)
  await mediaList.first().getByAltText('附件图片').waitFor()
  await mediaList.last().locator('video').waitFor()
  assert.equal(await mixedMedia.locator('.message-row__image-caption img').count(), 1)
  await page.setViewportSize({ width: 390, height: 844 })
  // 视口刚缩小时桌面双栏也可能小于 220px，等紧凑布局生效再量取媒体。
  await page.locator('.chat-page.is-compact.is-chat-open [data-msg-id="41"] video').waitFor()
  // 缩窄时会先测到双栏剩余宽度。等视频达到手机布局的 52vw，再与其他预览逐项比对。
  await page.waitForFunction(() => document.querySelector('[data-msg-id="41"] video')?.clientWidth
    === Math.round(window.innerWidth * 0.52))
  if (process.env.LXQ_MOBILE_SCREENSHOTS) {
    await videoRow.scrollIntoViewIfNeeded()
    await page.screenshot({ path: `${process.env.LXQ_MOBILE_SCREENSHOTS}/chat-media.png` })
  }
  const mobileVideoBox = await mixedMedia.locator('video').boundingBox()
  assert.ok(mobileVideoBox && mobileVideoBox.x >= 0 && mobileVideoBox.x + mobileVideoBox.width <= 390)
  // 配文中的表情不改变单图布局。800 × 600 横图按原比例展示，混合媒体列表仍和视频对齐。
  const photo = violetPhotoAndEmojiRow.locator('.message-row__image img')
  const photoBox = await photo.boundingBox()
  assert.equal(photoBox.width, 260)
  assert.equal(photoBox.height, 195)
  assert.ok(photoBox.x >= 0 && photoBox.x + photoBox.width <= 390)
  assert.equal(await photo.evaluate(el => getComputedStyle(el).objectFit), 'contain')
  for (const preview of [mediaList.first().getByAltText('附件图片'), videoRow.locator('video')]) {
    const box = await preview.boundingBox()
    assert.equal(box.width, mobileVideoBox.width)
    assert.equal(box.height, mobileVideoBox.height)
  }
  const plainText = page.locator('.message-row[data-msg-id="42"]')
  await plainText.getByText('普通文字 :doge: [小丑]', { exact: true }).waitFor()
  assert.equal(await plainText.locator('.message-row__inline-emoji').count(), 0)
  await page.setViewportSize({ width: 1280, height: 850 })

  // 恢复桌面布局后，等媒体查询的 change 事件启用桌面提醒再推送消息。
  await page.locator('.chat-page:not(.is-compact)').waitFor()
  const incomingMention = {
    groupId: 28, msgId: 40, msgType: 1, senderId: remote.userId, senderDisplayName: remote.nickName,
    senderFederationId: remote.federationId, content: '@本地用户 @本地群友 来看下这个问题',
    mentionList: [{ userId: account.userId, nickName: account.nickName }, { userId: teammate.userId, nickName: teammate.nickName }],
    sendTime: '2026-12-12T10:38:00Z', federationStatus: 'confirmed', federationId: '40@peer.example', federationSeq: 1
  }
  secondGroup.mentionUnread = true
  secondGroupMessages.push(incomingMention)
  chatSocket.send(JSON.stringify({ type: 'group_message', data: incomingMention }))

  const mentionToast = page.locator('.im-toast[data-mentioned="true"]')
  await mentionToast.waitFor()
  await mentionToast.getByText('有人@我', { exact: true }).waitFor()
  await mentionToast.getByText(/远端用户：@本地用户 @队友备注 来看下这个问题/).waitFor()

  const secondConversation = page.locator('[data-conversation-id="g28"]')
  await secondConversation.locator('.conversation-item__at-me').waitFor()
  await secondConversation.click()
  const highlighted = page.locator('.message-row[data-msg-id="40"] .message-row__mention.is-me')
  await highlighted.getByText('@本地用户', { exact: true }).waitFor()
})

test('系统设置权限与双主题、群历史动态、跨站用户头像去聊天与全局备注及自动恢复会话', { timeout: 90_000 }, async (t) => {
  const { browser, server, baseUrl } = await startBrowserTestServer('chat-settings-activities-federation', {
    viewport: { width: 1280, height: 850 }
  })
  t.after(async () => {
    await browser.close()
    await server.close()
  })
  const page = await browser.newPage({ viewport: { width: 1280, height: 850 }, reducedMotion: 'reduce' })
  await page.context().addCookies([{ name: 'Admin-Token', value: 'chat-settings-activities-fixture', url: baseUrl }])
  await page.addInitScript(() => {
    localStorage.setItem('lxq_floating_ai_pos_v1', JSON.stringify({ x: 12, y: 740, side: 'left' }))
  })
  await page.route('https://fonts.googleapis.com/**', (route) => route.fulfill({ contentType: 'text/css', body: '' }))
  await page.routeWebSocket('**/ws/game', () => {})

  let chatSocket
  await page.routeWebSocket('**/ws/chat', (socket) => {
    chatSocket = socket
    socket.send(JSON.stringify({ type: 'ready', data: { userId: account.userId } }))
    socket.onMessage((raw) => {
      const frame = JSON.parse(String(raw))
      if (frame.type === 'heartbeat') socket.send(JSON.stringify({ type: 'heartbeat_ack', data: {} }))
    })
  })

  let remoteRemark = remote.nickName
  const remarkWrites = []
  const directOpens = []
  const groupConversation = {
    ...group,
    groupId: 18,
    federation: { ...group.federation, available: true, role: 'owner', archived: false }
  }
  const restoredDirect = {
    chatType: 'group', groupId: 99, groupName: remote.nickName, groupAvatar: '', memberCount: 2, myRole: 1,
    directPeerUserId: remote.userId, directPeerFederationId: remote.federationId,
    federation: { available: true, role: 'owner', archived: false, kind: 'direct', federationId: 'dm99@lxq.example' },
    lastMessageId: 901, lastSenderId: remote.userId, lastSenderNickName: remote.nickName,
    lastMessageType: 1, lastMessageContent: '删了会话也能找回我', lastMessageTime: '2026-12-13T00:30:00Z', unreadCount: 1
  }
  let directRestoredOnServer = false

  const activities = [
    {
      groupId: 18, msgId: 702, msgType: 12, senderId: account.userId, sendTime: '2026-12-13T00:25:00Z',
      content: JSON.stringify({ action: 'announcement_updated', actorId: account.userId, actorName: account.nickName, detail: '新版本上线' })
    },
    {
      groupId: 18, msgId: 701, msgType: 12, senderId: remote.userId, sendTime: '2026-12-13T00:20:00Z',
      content: JSON.stringify({ action: 'member_joined', actorId: account.userId, actorName: account.nickName, targetId: remote.userId, targetName: remote.nickName })
    }
  ]

  const initialMessages = [
    {
      groupId: 18, msgId: 700, msgType: 1, senderId: account.userId, sendTime: '2026-12-13T00:19:00Z',
      content: '@远端用户 之前的消息', mentionList: [{ userId: remote.userId, nickName: remote.nickName }]
    },
    {
      groupId: 18, msgId: 701, msgType: 12, senderId: remote.userId, sendTime: '2026-12-13T00:20:00Z',
      content: activities[1].content
    },
    {
      groupId: 18, msgId: 702, msgType: 12, senderId: account.userId, sendTime: '2026-12-13T00:25:00Z',
      content: activities[0].content
    },
    {
      groupId: 18, msgId: 703, msgType: 1, senderId: remote.userId, senderDisplayName: remote.nickName,
      senderFederationId: remote.federationId, content: '群里打个招呼', sendTime: '2026-12-13T00:26:00Z',
      federationStatus: 'confirmed', federationId: '703@peer.example', federationSeq: 1
    }
  ]

  await page.route(/\/(?:screen-api|dev-api)\//, (route) => {
    const request = route.request()
    const url = new URL(request.url())
    const path = url.pathname.replace(/^\/(?:screen-api|dev-api)/, '')
    const reply = (data) => route.fulfill({ json: { code: 200, data } })
    if (path.endsWith('/getInfo')) return reply({ user: account, roles: ['common'], permissions: [] })
    if (path === '/api/im/users/remarks') {
      return reply(remoteRemark !== remote.nickName ? [{ userId: remote.userId, remark: remoteRemark }] : [])
    }
    if (path === `/api/im/users/${remote.userId}/profile`) {
      return reply({
        userId: remote.userId, userName: remote.federationId, nickName: remote.nickName,
        remark: remoteRemark, avatar: '', federationId: remote.federationId, online: false
      })
    }
    if (path === `/api/im/users/${remote.userId}/remark` && request.method() === 'PUT') {
      const body = request.postDataJSON()
      remarkWrites.push(body)
      remoteRemark = body.remark || remote.nickName
      return reply({
        userId: remote.userId, userName: remote.federationId, nickName: remote.nickName,
        remark: remoteRemark, avatar: '', federationId: remote.federationId, online: false
      })
    }
    if (path === '/api/im/federation/direct-messages' && request.method() === 'POST') {
      directOpens.push(request.postDataJSON())
      directRestoredOnServer = true
      return reply({ ...restoredDirect, groupName: remoteRemark })
    }
    if (path.endsWith('/groups/conversations') || path.endsWith('/groups/contacts')) {
      return reply(directRestoredOnServer ? [groupConversation, { ...restoredDirect, groupName: remoteRemark }] : [groupConversation])
    }
    if (path === '/api/im/groups/18' || path === '/api/im/groups/18/conversation') return reply(groupConversation)
    if (path === '/api/im/groups/99' || path === '/api/im/groups/99/conversation') return reply({ ...restoredDirect, groupName: remoteRemark })
    if (path.endsWith('/groups/18/members')) {
      return reply([{ ...account, status: '0', role: 1 }, { ...remote, remark: remoteRemark }])
    }
    if (path.endsWith('/groups/99/members')) {
      return reply([{ ...account, status: '0', role: 1 }, { ...remote, remark: remoteRemark }])
    }
    if (path.endsWith('/groups/18/messages')) return reply({ records: initialMessages, pageNum: 1, hasMore: false })
    if (path.endsWith('/groups/99/messages')) return reply({ records: [], pageNum: 1, hasMore: false })
    if (path.endsWith('/groups/18/activities')) {
      const category = url.searchParams.get('category') || 'all'
      const filtered = category === 'member' ? [activities[1]] : category === 'manage' ? [activities[0]] : activities
      return reply({ records: filtered, pageNum: 1, hasMore: false })
    }
    return reply([])
  })

  await page.goto(`${baseUrl}/chat?groupId=18`, { waitUntil: 'commit' })

  // 1. 系统设置抽屉：切换两套页面风格（水墨 ↔ 科技）并关闭通知与录音权限
  const accountMenu = page.getByRole('button', { name: /本地用户.*用户账户菜单/ })
  await accountMenu.waitFor({ timeout: 45_000 })
  await accountMenu.click()
  await page.getByRole('button', { name: '系统设置', exact: true }).click()
  const settings = page.getByRole('dialog', { name: '系统设置', exact: true })
  await settings.waitFor()
  await settings.getByRole('radio', { name: /轻白简约/ }).click()
  await page.waitForFunction(() => document.documentElement.dataset.portalTheme === 'porcelain')
  await settings.getByRole('radio', { name: /科技终端/ }).click()
  await page.waitForFunction(() => document.documentElement.dataset.portalTheme === 'tech')
  await settings.getByRole('radio', { name: /水墨宣纸/ }).click()
  await page.waitForFunction(() => !document.documentElement.hasAttribute('data-portal-theme'))
  await settings.getByRole('radio', { name: /轻白简约/ }).click()
  await page.waitForFunction(() => document.documentElement.dataset.portalTheme === 'porcelain')

  const notifySwitch = settings.getByRole('switch', { name: '允许浏览器桌面通知', exact: true })
  const micSwitch = settings.getByRole('switch', { name: '允许录音（麦克风）', exact: true })
  assert.equal(await notifySwitch.getAttribute('aria-checked'), 'true')
  assert.equal(await micSwitch.getAttribute('aria-checked'), 'true')
  await notifySwitch.click()
  await micSwitch.click()
  assert.equal(await notifySwitch.getAttribute('aria-checked'), 'false')
  assert.equal(await micSwitch.getAttribute('aria-checked'), 'false')
  await settings.getByRole('button', { name: '关闭系统设置', exact: true }).click()
  await settings.waitFor({ state: 'hidden' })

  // 录音开关关闭后，点击录音按钮给出提示而不报错
  await page.getByRole('button', { name: '录制语音', exact: true }).click()
  await page.getByText(/语音录制已关闭，请在「聊天设置」或「系统设置」中开启/).waitFor()

  // 2. 群动态在聊天流中展示 + 群管理抽屉内「历史动态」入口与分类筛选
  await page.getByText('你 邀请 远端用户 加入了群聊', { exact: true }).waitFor()
  await page.getByText('你 修改了群公告：新版本上线', { exact: true }).waitFor()
  await page.getByRole('button', { name: '群管理', exact: true }).click()
  const drawer = page.getByRole('dialog', { name: '群管理', exact: true })
  await drawer.getByRole('button', { name: /历史动态/ }).click()
  const activitiesPanel = drawer.getByRole('region', { name: '群历史动态', exact: true })
  await activitiesPanel.getByText('你 修改了群公告：新版本上线', { exact: true }).waitFor()
  await activitiesPanel.getByRole('tab', { name: '成员变动', exact: true }).click()
  await activitiesPanel.getByText('你 修改了群公告：新版本上线', { exact: true }).waitFor({ state: 'hidden' })
  await activitiesPanel.getByText('你 邀请 远端用户 加入了群聊', { exact: true }).waitFor()
  await activitiesPanel.getByRole('button', { name: '返回', exact: true }).click()
  await drawer.getByRole('button', { name: '关闭', exact: true }).click()
  await drawer.waitFor({ state: 'hidden' })

  // 3. 群聊点击跨站用户头像：弹出「去聊天」与「查看资料 / 备注」，设置备注后全局生效
  const remoteMsgRow = page.locator('.message-row[data-msg-id="703"]')
  const oldMention = page.locator('[data-msg-id="700"] .message-row__mention')
  assert.equal(await oldMention.innerText(), '@远端用户')
  await remoteMsgRow.getByRole('button', { name: '远端用户的操作', exact: true }).click()
  const avatarMenu = page.getByRole('group', { name: '头像操作', exact: true })
  await avatarMenu.getByRole('button', { name: '去聊天', exact: true }).waitFor()
  await avatarMenu.getByRole('button', { name: '查看资料 / 备注', exact: true }).click()

  const profileCard = page.getByRole('region', { name: '用户资料', exact: true })
  await profileCard.getByText(remote.federationId, { exact: true }).waitFor()
  const remarkInput = profileCard.getByRole('textbox')
  await remarkInput.fill('跨站老朋友')
  await remarkInput.press('Enter')
  await profileCard.getByText('已保存', { exact: true }).waitFor()
  assert.deepEqual(remarkWrites, [{ remark: '跨站老朋友' }])
  await profileCard.getByRole('button', { name: '关闭资料卡片', exact: true }).click()

  // 全局备注立即生效于消息气泡发送者名与群动态文案
  await remoteMsgRow.getByText('跨站老朋友', { exact: true }).waitFor()
  assert.equal(await oldMention.innerText(), '@跨站老朋友')
  await page.getByText('你 邀请 跨站老朋友 加入了群聊', { exact: true }).waitFor()

  const composer = page.getByRole('textbox', { name: '消息内容' })
  await composer.fill('@跨站老朋友')
  const remoteOption = page.getByRole('option', { name: /跨站老朋友.*远端用户/ })
  assert.doesNotMatch(await remoteOption.innerText(), /alice@/)
  await remoteOption.click()
  assert.equal(await composer.inputValue(), '@跨站老朋友 ')
  await composer.fill('')
  chatSocket.send(JSON.stringify({ type: 'group_message', data: {
    groupId: 18, msgId: 704, msgType: 1, senderId: account.userId, sendTime: '2026-12-13T00:28:00Z',
    content: '@远端用户 你好', mentionList: [{ userId: remote.userId, nickName: remote.nickName, start: 0, end: 5 }]
  } }))
  assert.equal(await page.locator('[data-msg-id="704"] .message-row__mention').innerText(), '@跨站老朋友')

  // 4. 跨站用户（本地已删/不存在会话）发来私聊消息时自动创建并恢复会话
  directRestoredOnServer = true
  chatSocket.send(JSON.stringify({
    type: 'group_message',
    data: {
      groupId: 99, msgId: 901, msgType: 1, senderId: remote.userId,
      senderDisplayName: remote.nickName, senderFederationId: remote.federationId,
      content: '删了会话也能找回我', sendTime: '2026-12-13T00:30:00Z',
      federationStatus: 'confirmed', federationId: 'dm901@peer.example', federationSeq: 1
    }
  }))
  const restoredItem = page.locator('[data-conversation-id="g99"]')
  await restoredItem.waitFor()
  await restoredItem.getByText('跨站老朋友', { exact: true }).waitFor()
  await restoredItem.getByText('删了会话也能找回我', { exact: true }).waitFor()
})
