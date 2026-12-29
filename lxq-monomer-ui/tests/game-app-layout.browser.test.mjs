import assert from 'node:assert/strict'
import test from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'
import { installPortalMotionFixtures } from './motion-regression-portal.mjs'

test('五款游戏的邀请面板不透底，长房号不裁切且可完整复制', { timeout: 120000 }, async t => {
  const { browser, server, baseUrl } = await startBrowserTestServer('game-app-layout')
  t.after(async () => { await browser.close(); await server.close() })
  const context = await browser.newContext({
    viewport: { width: 360, height: 800 }, hasTouch: true, isMobile: true,
    reducedMotion: 'reduce', userAgent: 'Android YunmenhuApp/1.5.0'
  })
  await installPortalMotionFixtures(context, { baseUrl })
  await context.route('https://fonts.googleapis.com/**', r => r.abort())
  await context.addInitScript(() => {
    Object.defineProperty(navigator, 'clipboard', { value: { writeText: t => { window.copied = t } } })
  })
  const roomNo = 'W261228110725A6R8'
  await context.route('**/screen-api/api/game/**', r => r.fulfill({ json: {
    code: 200, data: r.request().url().includes('rooms/43')
      ? { roomId: 43, roomNo, status: 'WAITING', ownerId: 502, mySeat: 1, seats: [] } : []
  } }))
  const page = await context.newPage()
  page.setDefaultTimeout(10000)
  for (const game of ['werewolf', 'mahjong', 'ddz', 'gomoku', 'nms']) {
    const url = baseUrl + '/game/' + game
    for (const mode of ['light', 'dark']) {
      await page.emulateMedia({ colorScheme: mode })
      await page.goto(url, { waitUntil: 'domcontentloaded' })
      await page.getByText('搜索更多好友').click()
      const dialog = page.locator('.opponent-picker')
      const bg = await dialog.evaluate(e => getComputedStyle(e).backgroundColor)
      assert.match(bg, /^rgb\(/, game + mode + bg)
      // 邀请面板使用整套主题的不透明卡片色，浅色是淡蓝白。
      assert.equal(bg, mode === 'light' ? 'rgb(246, 249, 255)' : 'rgb(25, 36, 73)', game + mode)
      await dialog.locator('.opponent-picker__user').first().click()
      assert.equal(await dialog.locator('.opponent-picker__submit').isEnabled(), true)
      await dialog.locator('.opponent-picker__cancel').click()
    }
    await page.goto(url + '/room/43', { waitUntil: 'domcontentloaded' })
    const number = page.locator('.vx-room-no')
    assert.equal(await number.innerText(), roomNo)
    for (const width of [320, 360, 390, 430]) {
      await page.setViewportSize({ width, height: 800 })
      assert.ok(await number.evaluate(e => e.scrollWidth <= e.clientWidth &&
        e.getBoundingClientRect().right <= innerWidth && e.clientHeight <= Math.ceil(parseFloat(getComputedStyle(e).lineHeight))), game + width)
    }
    await number.click()
    assert.equal(await page.evaluate(() => window.copied), roomNo)
  }
})
