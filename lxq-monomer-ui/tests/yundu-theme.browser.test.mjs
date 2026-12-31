import assert from 'node:assert/strict'
import test from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'
import { installPortalMotionFixtures } from './motion-regression-portal.mjs'

test('云渡首页不加载职位，显示本人头像并支持编辑入口和退出水墨主题', { timeout: 120000 }, async t => {
  const { browser, baseUrl, server } = await startBrowserTestServer('yundu')
  t.after(async () => { await browser.close(); await server.close() })
  for (const width of [1440, 390]) {
    const context = await browser.newContext({ viewport: { width, height: 860 }, reducedMotion: 'reduce' })
    await installPortalMotionFixtures(context, { baseUrl })
    await context.addInitScript(() => {
      localStorage.setItem('lxq-portal-appearance:v2', JSON.stringify({ theme:'ink', appearance:'light' }))
    })
    await context.route('**/screen-api/file/statics/motion-fixture-cover.svg', route => route.fulfill({
      contentType:'image/svg+xml',body:'<svg xmlns="http://www.w3.org/2000/svg" width="32" height="32"><circle cx="16" cy="16" r="16" fill="#365955"/></svg>'
    }))
    await context.route('**/system/user/getInfo', route => route.fulfill({ json: {code:200,data:{
      user:{userId:501,userName:'test',nickName:'溪亭',avatar:'/statics/motion-fixture-cover.svg'},roles:['common'],permissions:[]
    }}}))
    await context.route('https://fonts.googleapis.com/**',route=>route.fulfill({contentType:'text/css',body:''}))
    const page = await context.newPage()
    page.setDefaultTimeout(16000)
    const jobs = []
    const errors = []
    page.on('request', request => { if (request.url().includes('/resume/api/positions/')) jobs.push(request.url()) })
    page.on('pageerror', err => errors.push(err.message))
    await page.goto(baseUrl + '/', { waitUntil: 'domcontentloaded' })
    await page.locator('.yd-hello').waitFor()
    await page.locator('html[data-yundu][data-yd-paused]').waitFor({state:'attached'})
    const avatars = page.locator('.yd-hello img')
    await avatars.first().waitFor()
    await page.waitForFunction(() => document.querySelector('.yd-hello img')?.naturalWidth > 0)
    assert.match(await avatars.first().getAttribute('src'),/motion-fixture-cover/)
    assert.doesNotMatch(await page.locator('body').innerText(),/机会刊|职位|招聘工作台/)
    assert.equal(await page.locator('.yd-quick a').count(),4)
    const marks = await page.locator('.yd-quick .yundu-art').evaluateAll(items => items.map(item=>getComputedStyle(item,'::before').backgroundPosition))
    assert.equal(new Set(marks).size,4)
    await page.getByRole('button',{name:'编辑常用服务'}).click()
    await page.getByRole('button',{name:'右移云音乐'}).click()
    await page.locator('.yd-save').getByRole('button',{name:'保存'}).click()
    await page.locator('.yd-editor').waitFor({state:'hidden'})
    assert.equal(await page.locator('.yd-quick a').first().getAttribute('href'),'/game')
    await page.reload({waitUntil:'domcontentloaded'})
    await page.locator('.yd-quick a[href="/game"]:first-child').waitFor()
    assert.deepEqual(jobs,[])
    await page.locator('.site-header__menu-button').click()
    const menu = page.locator('#site-more-services')
    await menu.waitFor()
    assert.doesNotMatch(await menu.innerText(),/职位|招聘工作台|机会刊/)
    await menu.getByText('外观设置',{exact:true}).click()
    await page.locator('#site-appearance').getByText('云朵',{exact:true}).click()
    await page.locator('html[data-portal-theme=cloud]:not([data-yundu])').waitFor({state:'attached'})
    await page.locator('.yd-canvas').waitFor({state:'detached'})
    assert.equal(await page.locator('.yd-home').count(),0)
    assert.deepEqual(errors,[])
    await context.close()
  }
})
