import { maybeShot } from './app-screenshots.mjs'
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'
import { installPortalMotionFixtures } from './motion-regression-portal.mjs'

const games = ['gomoku', 'ddz', 'nms', 'mahjong', 'werewolf']

test('鹈鹕狂飙从网页与 App 进入、操作、暂停并返回，不调用多人接口', async t => {
  const { server, browser, baseUrl } = await startBrowserTestServer('pelican', { args: ['--enable-unsafe-swiftshader'] })
  t.after(async () => { await browser.close(); await server.close() })

  for (const mobile of [false, true]) {
    await t.test(mobile ? 'App 触屏' : '网页键盘', async t => {
      const context = await browser.newContext({
        reducedMotion: 'reduce',
        viewport: mobile ? { width: 390, height: 844 } : { width: 1366, height: 820 },
        ...(mobile ? { userAgent: 'Android YunmenhuApp/1.5.2', hasTouch: true, isMobile: true } : {})
      })
      t.after(() => context.close())
      await installPortalMotionFixtures(context, { baseUrl })
      await context.route('**/screen-api/api/game/types', route => route.fulfill({
        json: { code: 200, data: games.map(typeCode => ({ typeCode })) }
      }))

      const page = await context.newPage()
      const errors = []
      page.on('pageerror', error => errors.push(error.message))
      page.on('request', request => {
        if (request.url().includes('/api/game/pelican')) errors.push(request.url())
      })
      await page.goto(baseUrl + '/game')
      const shelf = page.locator(mobile ? '.vx-game-grid' : '.game-shelf')
      const card = shelf.locator('[data-game="pelican"]')
      await card.waitFor()
      const art = await shelf.locator('img').evaluateAll(async images => {
        await Promise.all(images.map(img => img.decode()))
        return images.map(img => new URL(img.src).pathname)
      })
      const expected = [...games, 'pelican'].map(code => '/images/games/' + code + (mobile ? '' : '-scene') + '.webp')
      assert.deepEqual(art.sort(), expected.sort())
      if (mobile) {
        assert.equal(await page.locator('.vx-lb-chips').getByText('鹈鹕狂飙').count(), 0)
        await card.tap()
      } else {
        await card.hover()
        await page.getByRole('link', { name: '开始骑行' }).click()
      }
      await page.waitForURL('**/game/pelican')
      const frame = page.frameLocator('iframe[title="鹈鹕狂飙"]')
      await frame.locator('#loading[hidden]').waitFor({ state: 'attached' })
      assert.equal(await frame.locator('#scene').isVisible(), true)
      if (mobile) await maybeShot(page,'gm-pelican')
      if (mobile) {
        const ride = frame.locator('#feet [data-key="ride"]')
        const { x, y, width, height } = await ride.boundingBox()
        const client = await context.newCDPSession(page)
        await client.send('Input.dispatchTouchEvent', {
          type: 'touchStart', touchPoints: [{ x: x + width / 2, y: y + height / 2 }]
        })
        await frame.locator('#speed').filter({ hasText: /[1-9]/ }).waitFor()
        await client.send('Input.dispatchTouchEvent', { type: 'touchEnd', touchPoints: [] })
        await frame.locator('#pause').tap()
      } else {
        await page.keyboard.down('w')
        await frame.locator('#speed').filter({ hasText: /[1-9]/ }).waitFor()
        await page.keyboard.up('w')
        await page.keyboard.press('Escape')
      }
      await frame.getByText('已暂停', { exact: true }).waitFor()
      await frame.locator('#controls').click()
      const sound = frame.locator('#sfx')
      const initial = await sound.getAttribute('aria-pressed')
      await sound.click()
      assert.notEqual(await sound.getAttribute('aria-pressed'), initial)
      await sound.click()
      await frame.locator('#backToPause').click()
      assert.equal(await sound.isVisible(), false)
      await frame.locator('#reset').click()
      await frame.locator('#overlay').waitFor({ state: 'hidden' })
      await frame.locator('#pause').click()
      await frame.locator('#exit').click()
      await page.waitForURL('**/game')
      await card.waitFor()
      assert.equal(await page.locator('.pelican-game').count(), 0)
      assert.deepEqual(errors, [])
    })
  }
})
