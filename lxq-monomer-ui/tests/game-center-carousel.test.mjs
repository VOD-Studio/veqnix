import assert from 'node:assert/strict'
import { test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'

test('游戏轮播读取已开放的游戏、真实对局数和大厅地址', async (t) => {
  const { server, baseUrl, browser } = await startBrowserTestServer('game-center-carousel')
  t.after(async () => {
    await browser.close()
    await server.close()
  })

  const page = await browser.newPage({ reducedMotion: 'reduce', viewport: { width: 390, height: 844 } })
  await page.context().addCookies([{ name: 'Admin-Token', value: 'game-carousel-fixture', url: baseUrl }])
  await page.route('https://fonts.googleapis.com/**', (route) => route.abort())
  await page.routeWebSocket('**/ws/**', () => {})

  let enabled = ['gomoku', 'ddz', 'nms']
  const historyRequests = new Set()
  await page.route('**/screen-api/**', (route) => {
    const pathname = new URL(route.request().url()).pathname
    const reply = (data) => route.fulfill({ json: { code: 200, data } })
    if (pathname === '/screen-api/system/user/getInfo') {
      return reply({ user: { userId: 7, nickName: '轮播回归', emailVerified: '1' }, roles: ['common'], permissions: [] })
    }
    if (pathname === '/screen-api/api/game/types') {
      return reply([...enabled, 'unknown'].map((typeCode) => ({ typeCode })))
    }
    const stats = pathname.match(/\/api\/game\/(gomoku|ddz|nms)\/stats\/me$/)
    if (stats) {
      historyRequests.add(stats[1])
      return reply(({ gomoku: { totalGames: 0 }, ddz: { totalGames: 4 }, nms: {} })[stats[1]])
    }
    return reply([])
  })

  await page.goto(`${baseUrl}/game`)
  const carousel = page.locator('#game-center-featured')
  const lobby = carousel.getByRole('link', { name: /进入大厅/ })
  const active = carousel.locator('[data-active="true"]')
  await lobby.waitFor()
  const [headingPosition, carouselPosition, demoPosition] = await Promise.all([
    page.getByRole('heading', { name: '游戏中心', exact: true }).boundingBox(),
    carousel.boundingBox(),
    page.locator('.gomoku-demo').boundingBox(),
  ])
  assert.ok(headingPosition.y < carouselPosition.y && carouselPosition.y < demoPosition.y)
  assert.ok(Math.abs(headingPosition.x - carouselPosition.x) < 2)
  assert.equal(await lobby.getAttribute('href'), '/game/gomoku')
  await carousel.getByText(/历史对局\s*0\s*局/).waitFor()

  await page.emulateMedia({ reducedMotion: 'no-preference' })
  assert.deepEqual(await page.locator('.game-center').evaluate(node => node.getAnimations({ subtree: true })
    .filter(animation => animation.effect.getTiming().iterations === Infinity).map(animation => animation.animationName)), [])
  await page.emulateMedia({ reducedMotion: 'reduce' })
  await page.getByRole('button', { name: '演示落子' }).click()
  await page.getByText('黑子连成一线', { exact: true }).waitFor()

  await active.press('ArrowRight')
  assert.equal(await lobby.getAttribute('href'), '/game/ddz')
  await carousel.getByText(/历史对局\s*4\s*局/).waitFor()

  await active.press('ArrowRight')
  assert.equal(await lobby.getAttribute('href'), '/game/nms')
  const currentCopy = carousel.locator('.featured-carousel__copy:not([inert])')
  assert.equal(await currentCopy.getByText('历史对局', { exact: false }).count(), 0)
  assert.deepEqual([...historyRequests].sort(), ['ddz', 'gomoku', 'nms'])

  for (const game of enabled) {
    const response = await page.request.get(`${baseUrl}/images/games/${game}.webp`)
    assert.equal(response.status(), 200)
    assert.match(response.headers()['content-type'], /^image\/webp/)
  }

  enabled = ['nms']
  historyRequests.clear()
  const nmsStats = page.waitForResponse((response) => new URL(response.url()).pathname === '/screen-api/api/game/nms/stats/me')
  await page.reload()
  await nmsStats
  await lobby.waitFor()
  assert.equal(await lobby.getAttribute('href'), '/game/nms')
  assert.equal(await carousel.getByText(/五子棋|斗地主/).count(), 0)
  assert.deepEqual([...historyRequests], ['nms'])
  await lobby.click()
  await page.waitForURL((url) => url.pathname === '/game/nms')
})
