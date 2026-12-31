import test from 'node:test'
import assert from 'node:assert/strict'
import { startBrowserTestServer } from './browser-test-server.mjs'
import { installPortalMotionFixtures } from './motion-regression-portal.mjs'

test('私有附件只经登录请求保存，按序传输并拒绝错误响应；恢复前台合并补拉', { timeout: 90000 }, async t => {
  const { browser, server, baseUrl } = await startBrowserTestServer('app-files')
  t.after(async () => { await browser.close(); await server.close() })
  const context = await browser.newContext({ userAgent: 'Android YunmenhuApp/1', viewport: { width: 390, height: 844 }, reducedMotion: 'reduce' })
  await installPortalMotionFixtures(context, { baseUrl })
  await context.addInitScript(() => {
    window.saves = []
    window.Yunmenhu = { postMessage(raw) {
      const data = JSON.parse(raw)
      if (data.type === 'chatSave' || data.type.startsWith('save')) saves.push(data)
      this.onmessage({ data: JSON.stringify({ ...data, ok: true, protocol: 1, capabilities: ['saveFile', 'chatSave', 'ready'] }) })
    } }
  })
  const bytes = Buffer.alloc(320015, 97)
  const descriptor = { attachmentId: 'doc1', name: '本周记录.txt', size: bytes.length, mediaType: 'text/plain' }
  let authorized = false
  let unread = 0
  let history = 0
  await context.route('**/api/im/unread/count*', r => { unread++; return r.fallback() })
  await context.route('**/api/im/messages?*', r => {
    history++
    return r.fulfill({ json: { code: 200, data: { records: [{ msgId: 1, conversationId: 101, senderId: 701,
      receiverId: 501, msgType: 9, content: JSON.stringify(descriptor), status: 1, sendTime: '2026-12-01T09:10:00+08:00' }] } } })
  })
  await context.route('**/api/im/attachments/doc1', r => {
    authorized = Boolean(r.request().headers().authorization)
    return r.fulfill({ contentType: 'application/octet-stream', body: bytes })
  })
  const page = await context.newPage()
  await page.goto(baseUrl + '/chat?conversationId=101', { waitUntil: 'domcontentloaded' })
  await page.getByRole('button', { name: '下载 ' + descriptor.name }).click({ timeout: 15000 })
  await page.waitForFunction(() => saves.at(-1)?.type === 'saveEnd', null, { timeout: 5000 })
  assert.ok(authorized)
  const parts = await page.evaluate(() => saves)
  assert.equal(parts[0].type, 'chatSave')
  assert.equal(parts[0].name, descriptor.name)
  assert.equal(parts[0].size, bytes.length)
  const chunks = parts.slice(1, -1)
  assert.ok(chunks.length >= 3)
  assert.deepEqual(Buffer.concat(chunks.map(p => Buffer.from(p.base64, 'base64'))), bytes)
  const before = [unread, history]
  await page.evaluate(() => {
    window.dispatchEvent(new Event('online'))
    window.dispatchEvent(new Event('yunmenhu:resume'))
  })
  await page.waitForTimeout(1000)
  assert.deepEqual([unread, history], before.map(n => n + 1))
  assert.equal(await page.locator('.message-row').count(), 1)
  const invalid = await page.evaluate(async () => {
    const { savePrivateFile } = await import('/src/screen/shared/nativeFiles.js')
    const file = new Blob(['{"code":401}'], { type: 'application/octet-stream' })
    const start = saves.length
    const errors = []
    for (const pair of [['记录.txt', file.size], ['../a.md', file.size], ['a.pdf', 20], ['a.apk', file.size]]) {
      try { await savePrivateFile(file, ...pair) } catch (e) { errors.push(e.message) }
    }
    return [errors.length, saves.length - start]
  })
  assert.deepEqual(invalid, [4, 0])
})
