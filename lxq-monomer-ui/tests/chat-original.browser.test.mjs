import test from 'node:test'
import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import { startBrowserTestServer } from './browser-test-server.mjs'
import { installPortalMotionFixtures } from './motion-regression-portal.mjs'

test('聊天复制原文件、收藏与粘贴重发保留动画', async (t) => {
  const { browser, server, baseUrl } = await startBrowserTestServer('original-clipboard')
  t.after(async () => {
    await browser.close()
    await server.close()
  })
  const fake = (route, data) => route.fulfill({ json: { code: 200, data } })
  for (const gif of [true, false]) {
    const src = await readFile(gif ? 'src/assets/401_images/401.gif' : 'public/images/liquid/mountain.jpg')
    const imgUrl = gif ? '/file/statics/test/animation.gif' : '/file/statics/test/photo.jpg'
    const mime = gif ? 'image/gif' : 'image/jpeg'
    const ctx = await browser.newContext({ viewport: { width: 1440, height: 900 }, reducedMotion: 'reduce' })
    await ctx.route('**/*', (route) =>
      route.request().url().startsWith(baseUrl) ? route.continue() : route.abort(),
    )
    await installPortalMotionFixtures(ctx, { baseUrl })
    const p = await ctx.newPage()
    await ctx.addInitScript(() =>
      Object.defineProperty(navigator, 'clipboard', {
        value: {
          async write([item]) {
            window.saved = await item.getType(item.types.find((type) => type.startsWith('web image/')))
            window.marker = await (await item.getType('text/html')).text()
          },
        },
      }),
    )
    const mockFavorites = [],
      frames = [],
      uploads = []
    await ctx.routeWebSocket('**/ws/chat', (ws) => {
      const send = (type, data) => ws.send(JSON.stringify({ type, data }))
      send('ready', { userId: 501 })
      ws.onMessage((raw) => {
        const { type, data } = JSON.parse(String(raw))
        if (type === 'heartbeat') return send('heartbeat_ack', {})
        if (type === 'message') {
          const m = {
            ...data,
            msgId: 303 + frames.length,
            senderId: 501,
            conversationId: 101,
            status: 0,
            sendTime: new Date().toISOString(),
          }
          frames.push(m)
          send('message_ack', m)
        }
      })
    })
    await ctx.route('**/api/im/messages?**', (r) =>
      fake(r, {
        records: [
          {
            msgId: 301,
            conversationId: 101,
            senderId: 701,
            receiverId: 501,
            msgType: 2,
            sendTime: '2026-12-10T03:00:00Z',
            status: 0,
            content: JSON.stringify({ url: imgUrl }),
          },
          ...frames,
        ],
        hasMore: false,
      }),
    )
    await ctx.route('**' + imgUrl, (r) => r.fulfill({ contentType: mime, body: src }))
    await ctx.route('**/file/thumb/**', (r) =>
      r.fulfill({
        contentType: 'image/svg+xml',
        body: '<svg xmlns="http://www.w3.org/2000/svg" width="160" height="120"><rect width="160" height="120" fill="#367"/></svg>',
      }),
    )
    await ctx.route('**/api/im/stickers/favorites*', (r) => {
      if (r.request().method() === 'POST') mockFavorites.push(r.request().postDataJSON())
      return fake(r, mockFavorites)
    })
    await ctx.route('**/file/upload*', (r) => {
      const data = r.request().postDataBuffer()
      uploads.push({
        original: data.includes(src),
        type: data.toString('latin1').match(/Content-Type: (image\/\w+)/i)?.[1],
      })
      return r.fulfill({ json: { code: 200, url: imgUrl.slice(5), data: { url: imgUrl.slice(5) } } })
    })
    await p.goto(baseUrl + '/chat?conversationId=101', { waitUntil: 'domcontentloaded' })
    const img = p.locator('[data-msg-id="301"] .message-row__image img').first()
    await img.waitFor()

    if (gif) assert.equal(await img.getAttribute('src'), '/screen-api' + imgUrl)
    const action = async (name) => {
      await img.click({ button: 'right' })
      await p.getByRole('button', { name, exact: true }).last().click()
    }
    await action('复制图片')

    await p.waitForFunction(() => window.marker)
    assert.equal(await p.getByRole('button', { name: '粘贴原图', exact: true }).count(), 0)
    assert.ok(
      src.equals(
        Buffer.from(await p.evaluate(async () => Array.from(new Uint8Array(await window.saved.arrayBuffer())))),
      ),
    )
    if (gif) {
      assert.ok(
        await p.evaluate(async () => {
          const decoder = new ImageDecoder({ data: await window.saved.arrayBuffer(), type: 'image/gif' })
          await decoder.tracks.ready
          return decoder.tracks.selectedTrack.frameCount > 1
        }),
      )
      await action('收藏表情')
      await p.locator('button[aria-label="选择表情"]').first().click()
      await p.locator('.emoji-picker').getByText('收藏', { exact: true }).first().click()
      const custom = p.getByRole('button', { name: '发送收藏表情 1' })
      assert.equal(await custom.locator('img').getAttribute('src'), '/screen-api' + imgUrl)
      await custom.click()
      await p.locator('[data-msg-id="303"] img[src$="animation.gif"]').first().waitFor()
      assert.equal(JSON.parse(frames[0].content).url, imgUrl)
    }
    const input = p.getByRole('textbox', { name: '消息内容' }).first()
    await input.evaluate((el) => {
      const dt = new DataTransfer()
      dt.setData('text/html', window.marker)
      dt.items.add(new File(['flattened'], 'pasted.png', { type: 'image/png' }))
      el.dispatchEvent(new ClipboardEvent('paste', { clipboardData: dt, bubbles: true, cancelable: true }))
    })
    const upload = p.waitForRequest('**/file/upload*')
    await input.press('Enter')
    await upload
    await p
      .locator('[data-msg-id="' + (gif ? 304 : 303) + '"]')
      .first()
      .waitFor()
    assert.deepEqual(uploads, [{ original: true, type: mime }])
    assert.equal(JSON.parse(frames.at(-1).content).url, imgUrl)
    await ctx.close()
  }
})
