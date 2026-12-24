import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import { test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'

const account = { userId: 501, userName: 'fixture', nickName: '测试账号', emailVerified: '1' }
const contact = { conversationId: 101, peerUserId: 701, peerNickName: '林清' }
const group = { groupId: 18, groupName: '协作项目组', memberCount: 2, myRole: 1 }
const bytes = Buffer.from('会议纪要\n用附件同步最新结论。\n')
const markdown = { name: '会议纪要.md', mimeType: 'text/markdown', buffer: bytes }

test('整页和置顶小窗都能筛选、暂存、发送并下载聊天文件', { timeout: 60_000 }, async (t) => {
  const { browser, server, baseUrl } = await startBrowserTestServer('chat-attachments', {
    channel: process.env.LXQ_BROWSER_CHANNEL || 'msedge'
  })
  t.after(async () => {
    await browser.close()
    await server.close()
  })

  const page = await browser.newPage({ viewport: { width: 1440, height: 900 }, reducedMotion: 'reduce' })
  page.setDefaultTimeout(12_000)
  await page.context().addCookies([{ name: 'Admin-Token', value: 'chat-file-fixture', url: baseUrl }])
  await page.addInitScript(() => localStorage.setItem('im-desktop-notify-dismissed', '1'))
  await page.context().route('https://fonts.googleapis.com/**', (route) =>
    route.fulfill({ contentType: 'text/css', body: '' }))

  const descriptors = new Map()
  const uploaded = []
  const downloaded = []
  const frames = []
  let socket
  await page.routeWebSocket('**/ws/chat', (connection) => {
    socket = connection
    socket.send(JSON.stringify({ type: 'ready', data: { userId: account.userId } }))
    socket.onMessage((raw) => {
      const frame = JSON.parse(String(raw))
      if (frame.type === 'heartbeat') return socket.send(JSON.stringify({ type: 'heartbeat_ack', data: {} }))
      if (!['message', 'group_message'].includes(frame.type)) return
      frames.push(frame)
      const descriptor = descriptors.get(JSON.parse(frame.data.content).attachmentId)
      socket.send(JSON.stringify({
        type: `${frame.type}_ack`,
        data: {
          ...frame.data,
          msgId: frames.length,
          conversationId: frame.type === 'message' ? contact.conversationId : undefined,
          senderId: account.userId,
          sendTime: new Date().toISOString(),
          status: 0,
          content: JSON.stringify(descriptor)
        }
      }))
    })
  })
  await page.routeWebSocket('**/ws/game', () => {})
  await page.context().route(/\/(?:screen-api|dev-api)\//, (route) => {
    const request = route.request()
    const { pathname } = new URL(request.url())
    const reply = (data) => route.fulfill({ json: { code: 200, data } })
    if (pathname.endsWith('/getInfo')) return reply({ user: account, roles: ['common'], permissions: [] })
    if (pathname.endsWith('/api/im/conversations')) return reply([contact])
    if (pathname.endsWith('/api/im/groups/conversations')) return reply([group])
    if (pathname.endsWith('/api/im/groups/18/members')) return reply([{ ...account, status: '0', role: 1 }])
    if (pathname.endsWith('/messages')) return reply({ records: [], pageNum: 1, hasMore: false })
    if (pathname.endsWith('/api/im/attachments') && request.method() === 'POST') {
      const body = request.postDataBuffer()
      assert.ok(body.includes(bytes))
      const attachmentId = `8a6ffb12-6b83-4d5a-ae53-${String(uploaded.length + 1).padStart(12, '0')}`
      const descriptor = { attachmentId, name: body.includes(Buffer.from('package.exe')) ? 'package.exe' : markdown.name, size: bytes.length, mediaType: markdown.mimeType }
      descriptors.set(attachmentId, descriptor)
      uploaded.push(descriptor)
      return reply(descriptor)
    }
    if (pathname.includes('/api/im/attachments/')) {
      assert.equal(request.headers().authorization, 'Bearer chat-file-fixture')
      downloaded.push(pathname.split('/').at(-1))
      return route.fulfill({ contentType: 'application/octet-stream', body: bytes })
    }
    return reply([])
  })

  async function pickFiles(surface, files) {
    const [chooser] = await Promise.all([
      surface.waitForEvent('filechooser'),
      surface.getByRole('button', { name: '添加文件' }).click()
    ])
    await chooser.setFiles(files)
  }

  async function downloadFile(surface) {
    const [download] = await Promise.all([
      surface.waitForEvent('download', { timeout: 8_000 }),
      surface.getByRole('button', { name: `下载 ${markdown.name}` }).click()
    ])
    assert.equal(download.suggestedFilename(), markdown.name)
    assert.deepEqual(await readFile(await download.path()), bytes)
  }

  await page.goto(`${baseUrl}/chat?conversationId=101`)
  const attachments = page.getByRole('list', { name: '待发送文件' })
  const sending = page.getByRole('button', { name: '发送消息' })
  await pickFiles(page, { name: '程序.exe', mimeType: 'application/octet-stream', buffer: Buffer.from('MZ') })
  await attachments.getByRole('button', { name: '移除文件 程序.exe' }).click()
  assert.equal(await sending.isDisabled(), true)

  const input = page.getByRole('textbox', { name: '消息内容' })
  await input.evaluate(el => {
    const data = new DataTransfer()
    data.items.add(new File(['<script>alert(1)</script>'], '页面.html', { type: 'text/html' }))
    data.items.add(new File(['video'], '短片.mp4', { type: 'video/mp4' }))
    data.items.add(new File(['zip'], '资料.zip'))
    data.items.add(new File([Uint8Array.from(atob('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+kKqwAAAAASUVORK5CYII='), c => c.charCodeAt(0))], '截图.png', {type:'image/png'}))
    el.dispatchEvent(new ClipboardEvent('paste', { clipboardData: data, bubbles: true, cancelable: true }))
  })
  await page.locator('.chat-window__staging-item').waitFor()
  assert.equal(await attachments.locator('li').count(), 3)
  await attachments.getByRole('button', { name: '预览 页面.html' }).click()
  await page.locator('dialog pre').getByText('<script>alert(1)</script>').waitFor()
  await page.keyboard.press('Escape')
  await attachments.getByRole('button', { name: '预览 短片.mp4' }).click()
  await page.getByRole('dialog').waitFor()
  await page.getByRole('button', { name: '关闭预览' }).click()
  for (const name of ['页面.html', '短片.mp4', '资料.zip']) {
    await attachments.getByRole('button', { name: '移除文件 ' + name }).click()
  }
  await page.locator('.chat-window__staging-item button').click()
  assert.equal(await sending.isDisabled(), true)
  assert.deepEqual(uploaded, [])

  await pickFiles(page, [markdown, { ...markdown, name: '不发送.md' }])
  await attachments.getByText(markdown.name).waitFor()
  await attachments.getByRole('button', { name: '移除文件 不发送.md' }).click()
  assert.deepEqual(uploaded, [])
  await sending.click()
  await page.getByRole('button', { name: '预览 ' + markdown.name }).click()
  await page.locator('dialog pre').getByText('用附件同步最新结论。').waitFor()
  await page.keyboard.press('Escape')
  assert.equal(downloaded.pop(), uploaded[0].attachmentId)
  await downloadFile(page)
  assert.deepEqual(uploaded.map((item) => item.name), [markdown.name])
  assert.equal(frames[0].data.msgType, 9)
  assert.deepEqual(JSON.parse(frames[0].data.content), { attachmentId: uploaded[0].attachmentId })

  const [pip] = await Promise.all([page.waitForEvent('popup'), page.getByRole('button', { name: '切换为小窗' }).click()])
  pip.setDefaultTimeout(12_000)
  await pip.getByRole('button', { name: '返回会话列表' }).click()
  await pip.locator('[data-conversation-id="g18"]').click()
  await pickFiles(pip, markdown)
  await pip.getByRole('list', { name: '待发送文件' }).getByText(markdown.name).waitFor()
  await pip.getByRole('button', { name: '发送消息' }).click()
  await downloadFile(pip)
  assert.equal(frames[1].type, 'group_message')
  assert.equal(String(frames[1].data.groupId), '18')
  assert.deepEqual(JSON.parse(frames[1].data.content), { attachmentId: uploaded[1].attachmentId })
  assert.deepEqual(downloaded, uploaded.map((item) => item.attachmentId))
  await pip.getByRole('textbox', { name: '消息内容' }).evaluate((el, contents) => {
    const clipboardData = new DataTransfer()
    clipboardData.items.add(new File([contents], 'package.exe', { type: 'application/octet-stream' }))
    el.dispatchEvent(new ClipboardEvent('paste', { clipboardData, bubbles:true, cancelable:true }))
  }, bytes.toString())
  await pip.getByRole('button', { name: '发送消息' }).click()
  await pip.getByRole('button', { name: '下载 package.exe' }).click()
  await pip.getByRole('button', { name: '取消', exact: true }).click()
  assert.equal(downloaded.length, 2)
  await pip.getByRole('button', { name: '下载 package.exe' }).click()
  const [confirmed] = await Promise.all([
    pip.waitForEvent('download'), pip.getByRole('button', { name: '继续下载' }).click()
  ])
  assert.equal(confirmed.suggestedFilename(), 'package.exe')
  assert.deepEqual(downloaded, uploaded.map(item => item.attachmentId))
})
