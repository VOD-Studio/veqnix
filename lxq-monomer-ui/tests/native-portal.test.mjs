import test from 'node:test'
import assert from 'node:assert/strict'
import { startBrowserTestServer } from './browser-test-server.mjs'
import { installPortalMotionFixtures } from './motion-regression-portal.mjs'

test('客户端协议按能力协商，就绪、返回与旧 APK 降级', { timeout: 90000 }, async t => {
  const { browser, server, baseUrl } = await startBrowserTestServer('native-portal')
  t.after(async () => { await browser.close(); await server.close() })
  for (const protocol of [1, 0, null]) {
    const context = await browser.newContext({ userAgent: 'Android YunmenhuApp/1.0.0', viewport: { width: 360, height: 640 } })
    await installPortalMotionFixtures(context, { baseUrl, guest: true })
    await context.addInitScript(version => {
      window.outbox = []
      if (version === null) return
      window.Yunmenhu = {
        postMessage(raw) {
          const data = JSON.parse(raw)
          window.outbox.push(data)
          if (data.type === 'backResult') return
          queueMicrotask(() => this.onmessage({ data: JSON.stringify({
            ...data, ok: true, protocol: version, capabilities: ['ready', 'back', 'theme']
          }) }))
        }
      }
    }, protocol)
    const page = await context.newPage()
    await page.goto(baseUrl + '/', { waitUntil: 'domcontentloaded' })
    await page.locator('#home-title').waitFor()
    const result = await page.evaluate(async () => {
      const { supports } = await import('/src/screen/shared/native.js')
      return [await supports('ready'), await supports('oauth')]
    })
    assert.deepEqual(result, [protocol === 1, false])
    if (protocol === 1) {
      await page.waitForFunction(() => outbox.some(m => m.type === 'ready'))
      assert.ok(await page.evaluate(() => outbox.some(m => m.type === 'theme' && /^#[0-9a-f]{6}$/i.test(m.color))))
      await page.getByRole('button', { name: '更多服务', exact: true }).click()
      await page.locator('#site-more-services').waitFor()
      await page.evaluate(() => Yunmenhu.onmessage({ data: JSON.stringify({ type: 'back', id: 'n1' }) }))
      await page.locator('#site-more-services').waitFor({ state: 'hidden', timeout: 3000 })
      assert.deepEqual(await page.evaluate(() => outbox.filter(m => m.type === 'backResult')),
        [{ type: 'backResult', id: 'n1', handled: true }])
    }
    await context.close()
  }
})
