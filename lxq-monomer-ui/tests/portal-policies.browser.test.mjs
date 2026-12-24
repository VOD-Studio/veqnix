import assert from 'node:assert/strict'
import test from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'
import { installPortalMotionFixtures } from './motion-regression-portal.mjs'

const documents = [
  ['/privacy', '隐私政策'],
  ['/terms', '用户服务协议']
]

test('visitors can find the policies and read both documents without JavaScript or a session', { timeout: 90_000 }, async t => {
  const { browser, server, baseUrl } = await startBrowserTestServer('portal-policies')
  t.after(async () => {
    await browser.close()
    await server.close()
  })
  const guest = await browser.newContext({ reducedMotion: 'reduce' })
  await installPortalMotionFixtures(guest, { baseUrl, guest: true })
  const portal = await guest.newPage()
  portal.setDefaultTimeout(10_000)
  for (const path of ['/', '/login', '/register']) {
    await portal.goto(baseUrl + path, { waitUntil: 'domcontentloaded' })
    const scope = portal.locator(path === '/' ? '.site-footer' : '.auth-frame')
    for (const [href, title] of documents) {
      const link = scope.getByRole('link', { name: title, exact: true })
      await link.waitFor()
      assert.equal(await link.getAttribute('href'), href)
    }
  }

  const context = await browser.newContext({ javaScriptEnabled: false })
  const page = await context.newPage()
  page.setDefaultTimeout(5000)
  await page.goto(baseUrl + '/')
  await page.getByRole('link', { name: '隐私政策', exact: true }).waitFor()
  for (const [path, title] of documents) {
    const response = await page.goto(baseUrl + path)
    assert.equal(response.status(), 200)
    await page.getByRole('heading', { level: 1, name: title, exact: true }).waitFor()
    assert.equal(await page.locator('a[href^="mailto:"]').count(), 1)
    for (const anchor of await page.locator('nav a[href^="#"]').all()) {
      const href = await anchor.getAttribute('href')
      assert.equal(await page.locator(href).count(), 1)
    }
    for (const width of [320, 390, 1440]) {
      await page.setViewportSize({ width, height: 844 })
      assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), true)
    }
    if (path === '/privacy') {
      await page.locator('nav a[href="#google"]').click()
      assert.equal(new URL(page.url()).hash, '#google')
      assert.match(await page.locator('#google').innerText(), /openid email profile/)
      assert.match(await page.locator('#rights').innerText(), /删除/)
    }
  }
})
