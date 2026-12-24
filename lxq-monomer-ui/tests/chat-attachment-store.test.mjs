import assert from 'node:assert/strict'
import { test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'

test('切换会话后仍将文件重发至原聊天，已上传文件不重复上传', { timeout: 45_000 }, async (t) => {
  const { browser, server, baseUrl } = await startBrowserTestServer('chat-attachment-store')
  t.after(async () => {
    await browser.close()
    await server.close()
  })

  const user = { userId: 501, userName: 'tester', nickName: '测试账号', emailVerified: '1' }
  const original = { conversationId: 101, peerUserId: 701, peerNickName: '林清' }
  const other = { conversationId: 102, peerUserId: 702, peerNickName: '司思' }
  const attachment = {
    attachmentId: '16a831f8-5599-4be6-99f9-f0549682cb75', name: '会议.md', size: 5, mediaType: 'text/markdown'
  }
  const context = await browser.newContext({ viewport: { width: 1440, height: 900 }, reducedMotion: 'reduce' })
  await context.addCookies([{ name: 'Admin-Token', value: 'chat-attachment-store-fixture', url: baseUrl }])
  const page = await context.newPage()
  const frames = []
  let uploadCount = 0
  let reportUpload
  let finishUpload
  let receiveFrame
  const uploadStarted = new Promise((resolve) => { reportUpload = resolve })
  const uploadReleased = new Promise((resolve) => { finishUpload = resolve })
  const firstFrame = new Promise((resolve) => { receiveFrame = resolve })

  await page.routeWebSocket('**/ws/chat', (socket) => {
    socket.send(JSON.stringify({ type: 'ready', data: { userId: user.userId } }))
    socket.onMessage((raw) => {
      const frame = JSON.parse(String(raw))
      if (frame.type === 'message') {
        frames.push(frame.data)
        receiveFrame()
      }
    })
  })
  await page.routeWebSocket('**/ws/game', () => {})
  await context.route('https://fonts.googleapis.com/**', (route) => route.fulfill({ contentType: 'text/css', body: '' }))
  await page.route(/\/(?:screen-api|dev-api)\//, async (route) => {
    const { pathname } = new URL(route.request().url())
    const reply = (data) => route.fulfill({ json: { code: 200, data } })
    if (pathname.endsWith('/getInfo')) return reply({ user, roles: ['common'], permissions: [] })
    if (pathname.endsWith('/api/im/conversations')) return reply([original, other])
    if (pathname.endsWith('/api/im/messages')) return reply({ records: [], pageNum: 1, hasMore: false })
    if (pathname.endsWith('/api/im/attachments')) {
      uploadCount += 1
      reportUpload()
      await uploadReleased
      return reply(attachment)
    }
    return reply([])
  })

  await page.goto(`${baseUrl}/chat?conversationId=101`)
  await page.getByRole('textbox', { name: '消息内容' }).waitFor()
  await page.waitForFunction(async () => {
    const { useImStore } = await import('/src/screen/app/store/im.js')
    const im = useImStore()
    return im.socketState === 'connected' && String(im.currentConversationId) === '101'
  })
  const transfer = await page.evaluate(async () => {
    const { authApi } = await import('/src/screen/shared/api/request.js')
    const { uploadImAttachment } = await import('/src/screen/entities/im/api.js')
    const { IM_CHUNK_SIZE, validateAttachmentFile } = await import('/src/screen/entities/im/attachmentFiles.js')
    const file = new File([new Uint8Array(IM_CHUNK_SIZE + 23)], '备份.7z')
    const offsets = []
    const original = authApi.post
    let saved = 0
    let dropped = false
    const send = () => uploadImAttachment(file, 'test-key-123')
    try {
      authApi.post = async (url, data) => {
        if (!url.endsWith('/chunks') || data.get('name') !== file.name) throw new Error('错误的上传请求')
        const offset = +data.get('offset')
        offsets.push(offset)
        if (offset === -1) return { offset: saved }
        if (offset !== saved) throw new Error('偏移异常')
        if (offset === file.size) return { offset, attachment: { name: file.name } }
        saved += data.get('file').size
        if (!dropped) { dropped = true; throw new Error('模拟分片响应丢失') }
        return { offset: saved }
      }
      try { await send() } catch (error) { if (!error.message.startsWith('模拟')) throw error }
      const result = await send()
      const limit = 500 * 1024 * 1024
      return { result, offsets, valid: validateAttachmentFile({ name: 'a.bin', size: limit }),
        invalid: validateAttachmentFile({ name: 'b.bin', size: limit + 1 }) }
    } finally { authApi.post = original }
  })
  assert.deepEqual(transfer.offsets, [-1, 0, -1, 4194304, 4194327])
  assert.equal(transfer.result.name, '备份.7z')
  assert.equal(transfer.valid, '')
  assert.match(transfer.invalid, /500 MB/)
  const send = page.evaluate(async () => {
    const { useImStore } = await import('/src/screen/app/store/im.js')
    try {
      await useImStore().sendAttachmentMessage(new File(['hello'], '会议.md', { type: 'text/markdown' }))
      return null
    } catch (error) {
      return error.message
    }
  })
  try {
    await uploadStarted
    await page.evaluate(async () => {
      const { useImStore } = await import('/src/screen/app/store/im.js')
      const im = useImStore()
      await im.selectConversation(102)
      im.socketState = 'disconnected'
    })
  } finally {
    finishUpload()
  }
  assert.match(await send, /实时连接已断开/)

  const retried = await page.evaluate(async () => {
    const { useImStore } = await import('/src/screen/app/store/im.js')
    const im = useImStore()
    const message = im.messagesByConversation[101][0]
    im.socketState = 'connected'
    await im.retryOutgoingMessage(message.clientMsgId)
    return { clientMsgId: message.clientMsgId, currentConversationId: im.currentConversationId }
  })

  await firstFrame
  assert.equal(Number(retried.currentConversationId), 102)
  assert.equal(uploadCount, 1)
  assert.deepEqual(frames, [{
    clientMsgId: retried.clientMsgId,
    receiverId: original.peerUserId,
    content: JSON.stringify({ attachmentId: attachment.attachmentId }),
    msgType: 9
  }])
})
