import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'
import { installPortalMotionFixtures } from './motion-regression-portal.mjs'

let run
before(async () => { run = await startBrowserTestServer('android-shell') })
after(async () => {
  await run?.browser.close()
  await run?.server.close()
})

for (const width of [320, 412]) {
  test(`Android ${width} veqnix 壳层五标签切换、返回路径与无溢出`, async t => {
    const context = await run.browser.newContext({
      viewport: { width, height: 720 },
      hasTouch: true,
      isMobile: true,
      reducedMotion: 'reduce',
      userAgent: 'Android YunmenhuApp/1.5.0'
    })
    t.after(() => context.close())
    await installPortalMotionFixtures(context, { baseUrl: run.baseUrl, richForumPost: true })
    await context.route('https://fonts.googleapis.com/**', route => route.fulfill({ body: '' }))
    await context.route('**/screen-api/forum/posts/likes**', route => route.fulfill({ json: { code: 200, data: [] } }))
    await context.route('**/screen-api/resume/api/candidates/mine/flows**', route => route.fulfill({ json: { code: 200, data: [] } }))
    await context.route('**/screen-api/api/game/**/rooms/**', route => route.fulfill({ json: { code: 200, data: [] } }))
    await context.route('**/screen-api/api/game/**/invites/pending**', route => route.fulfill({ json: { code: 200, data: [] } }))
    await context.route('**/screen-api/api/game/**/stats/leaderboard**', route => route.fulfill({ json: { code: 200, data: [] } }))
    if (width === 412) {
      await context.addInitScript(() => {
        localStorage.setItem('veqnix-theme:v1', JSON.stringify({ seed: '#1E6FE8', mode: 'dark', solidGlass: false }))
      })
    }
    const page = await context.newPage()
    const errors = []
    page.on('pageerror', e => errors.push(e.message))

    await page.goto(run.baseUrl, { waitUntil: 'domcontentloaded' })
    const dock = page.locator('.vx-tabbar-wrap')

    async function check(selector, root = true) {
      await page.locator(selector).first().waitFor({ timeout: 15000 })
      assert.equal(await dock.isVisible(), root, selector)
      assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), selector)
    }

    await check('.vx-now-page')
    assert.equal(await dock.locator('.vx-tab-btn').count(), 5)
    assert.equal(await page.locator('.site-header__dock').count(), 0)
    if (width === 412) {
      assert.equal(await page.evaluate(() => document.documentElement.dataset.veqnixMode), 'dark')
    }

    // 切换 5 个根标签页（消息走交还给旧实现的 IM 工作区，其余 4 个走 veqnix 新壳层）
    await dock.locator('.vx-tab-btn', { hasText: '消息' }).tap()
    await page.locator('.im-workspace[data-mode="full"]').waitFor({ timeout: 15000 })
    assert.equal(await page.locator('.site-header__dock a').count(), 5)
    assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), 'chat')

    await page.locator('.site-header__dock a[href="/forum"]').tap()
    await check('.vx-forum-page')

    await dock.locator('.vx-tab-btn', { hasText: '游戏' }).tap()
    await check('.vx-games-page')

    await dock.locator('.vx-tab-btn', { hasText: '我的' }).tap()
    await check('.vx-me-page')

    // 二级页隐藏底栏，原生返回键回退
    await page.locator('.vx-me-page button', { hasText: '外观设置' }).tap()
    await check('.vx-theme-page', false)
    await page.evaluate(() => window.dispatchEvent(new CustomEvent('yunmenhu:back', { cancelable: true })))
    await check('.vx-me-page', true)

    // 键盘弹出时收起底栏
    await page.evaluate(() => window.dispatchEvent(new CustomEvent('yunmenhu:keyboard', { detail: { visible: true } })))
    await dock.waitFor({ state: 'hidden' })
    await page.evaluate(() => window.dispatchEvent(new CustomEvent('yunmenhu:keyboard', { detail: { visible: false } })))
    await dock.waitFor({ state: 'visible' })

    // 回到首页并进入搜索再返回
    await dock.locator('.vx-tab-btn', { hasText: '此刻' }).tap()
    await check('.vx-now-page')
    await page.getByRole('button', { name: '搜索' }).tap()
    await check('.vx-search-page', false)
    await page.evaluate(() => window.dispatchEvent(new CustomEvent('yunmenhu:back', { cancelable: true })))
    await check('.vx-now-page', true)

    assert.deepEqual(errors, [])
  })
}
