import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'
import { installPortalMotionFixtures } from './motion-regression-portal.mjs'
import { installAdminMotionFixtures } from './motion-regression-admin.mjs'
import { portalLogo } from '../src/screen/shared/brand.js'

let run
before(async () => { run = await startBrowserTestServer('portal-brand') })
after(async () => {
  await run?.browser.close()
  await run?.server.close()
})

async function brandImage(page, selector, size = 128) {
  const image = page.locator(selector).first()
  await image.waitFor({ timeout: 20_000 })
  const { src, width, height, filter } = await image.evaluate(async img => {
    await img.decode()
    return { src: img.getAttribute('src'), width: img.naturalWidth, height: img.naturalHeight, filter: getComputedStyle(img).filter }
  })
  assert.equal(width, size, selector)
  assert.equal(height, size, selector)
  assert.equal(filter, 'none', selector)
  if (size === 128) assert.equal(src, portalLogo, selector)
}

test('门户、静态文档和授权回调共用标签图标，手机与桌面的主页标识保持原色', async t => {
  const page = await run.browser.newPage({ reducedMotion: 'reduce' })
  t.after(() => page.close())
  await page.addInitScript(() => localStorage.setItem('lxq-portal-appearance:v2', JSON.stringify({ theme: 'tech', appearance: 'system' })))
  await installPortalMotionFixtures(page.context(), { baseUrl: run.baseUrl, guest: true })
  await page.route('https://fonts.googleapis.com/**', route => route.abort())
  for (const path of ['/', '/privacy', '/terms', '/app/oauth/callback']) {
    await page.goto(run.baseUrl + path, { waitUntil: 'domcontentloaded' })
    for (const [selector, size] of [['link[rel=icon][type="image/png"]', 32], ['link[rel=apple-touch-icon]', 180]]) {
      const dimensions = await page.locator(selector).evaluate(async link => {
        const img = new Image()
        img.src = link.href
        await img.decode()
        return [img.naturalWidth, img.naturalHeight]
      })
      assert.deepEqual(dimensions, [size, size], path)
    }
    if (path === '/') {
      await brandImage(page, '.site-header__mark')
      await brandImage(page, '.home-editorial__portrait', 640)
      await brandImage(page, '.site-footer__brand-row img')
      await page.setViewportSize({ width: 320, height: 640 })
      await brandImage(page, '.site-header__phone-title img')
      assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth))
    } else if (path !== '/app/oauth/callback') {
      await brandImage(page, '.brand img')
    }
  }
})

test('HR 工作台、后台侧栏及顶部导航共用门户标识', async t => {
  const page = await run.browser.newPage({ reducedMotion: 'reduce', viewport: { width: 1440, height: 900 } })
  t.after(() => page.close())
  await page.addInitScript(() => localStorage.setItem('lxq-portal-appearance:v2', JSON.stringify({ theme: 'tech', appearance: 'system' })))
  await installPortalMotionFixtures(page.context(), { baseUrl: run.baseUrl })
  await installAdminMotionFixtures(page.context())
  await page.route('https://fonts.googleapis.com/**', route => route.abort())
  await page.goto(run.baseUrl + '/hr', { waitUntil: 'domcontentloaded' })
  await brandImage(page, '.hr-layout__brand img')
  for (const [navType, selector] of [[2, '#admin-sidebar .sidebar-logo'], [3, '.navbar .sidebar-logo']]) {
    await page.evaluate(navType => localStorage.setItem('layout-setting', JSON.stringify({ navType, sidebarLogo: true })), navType)
    await page.goto(run.baseUrl + '/admin/index', { waitUntil: 'domcontentloaded' })
    await brandImage(page, selector)
  }
})
