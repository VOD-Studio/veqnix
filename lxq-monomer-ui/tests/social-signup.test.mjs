import assert from 'node:assert/strict'
import test from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'
import { installPortalMotionFixtures } from './motion-regression-portal.mjs'

test('QQ-only signup enters the portal and keeps profile, account setup, and email recovery optional', { timeout: 90_000 }, async () => {
  const { browser, server, baseUrl } = await startBrowserTestServer('social-signup')
  try {
    const context = await browser.newContext({ viewport: { width: 390, height: 820 }, reducedMotion: 'reduce' })
    await installPortalMotionFixtures(context, { baseUrl, guest: true })
    let exchanges = 0
    const unexpectedSetupRequests = []
    await context.route('**/screen-api/system/user/getInfo', (route) => route.fulfill({ json: {
      code: 200,
      data: {
        user: { userId: 501, userName: 'qq-fixture', nickName: '新朋友', email: '', emailVerified: '0' },
        hasPassword: false,
        roles: ['common'],
        permissions: []
      }
    } }))

    await context.route('**/screen-api/auth/social/**', async (route) => {
      const request = route.request()
      const url = new URL(request.url())
      const ok = (data) => route.fulfill({ json: { code: 200, data } })
      switch (url.pathname) {
        case '/screen-api/auth/social/providers':
          return ok([
            { id: 'qq', name: 'QQ', available: true, demo: true },
            { id: 'wechat', name: '微信', available: true }
          ])
        case '/screen-api/auth/social/qq/start':
          return route.fulfill({ status: 302, headers: { location: '/social/callback?complete=1' } })
        case '/screen-api/auth/social/session':
          return ok({ status: 'complete', provider: 'qq', nickname: '新朋友', demo: true })
        case '/screen-api/auth/social/exchange':
          exchanges++
          return ok({ access_token: 'social-fixture', firstLogin: true, userId: '501', redirect: '/me?tab=security' })
        case '/screen-api/auth/social/methods':
          return ok({ hasPassword: false, email: '', emailVerified: false, qqBound: true, qqAvailable: true })
        case '/screen-api/auth/social/email-code':
        case '/screen-api/auth/social/complete':
          unexpectedSetupRequests.push(url.pathname)
          return route.fulfill({ status: 404 })
        default:
          return route.fallback()
      }
    })

    const page = await context.newPage()
    await page.goto(baseUrl + '/wechat/callback?ticket=stale', { waitUntil: 'domcontentloaded' })
    const qq = page.getByRole('link', { name: 'QQ 登录演示' })
    await qq.waitFor()
    assert.equal(new URL(page.url()).pathname + new URL(page.url()).search, '/login')
    assert.equal(await page.getByRole('link', { name: /微信/ }).count(), 0)
    await qq.click()
    await page.waitForURL(url => url.pathname === '/')
    assert.equal(exchanges, 1)
    assert.equal((await context.cookies()).some(cookie => cookie.name === 'Admin-Token'), true)
    assert.deepEqual(unexpectedSetupRequests, [])

    const profile = page.getByRole('link', { name: '前往个人空间' })
    await profile.click()
    await page.getByRole('button', { name: '开始编辑' }).click()
    assert.equal(await page.getByLabel('姓名或昵称').evaluate(input => document.activeElement === input), true)
    await page.getByRole('button', { name: '去账户安全' }).click()
    await page.waitForURL(url => url.pathname === '/me' && url.searchParams.get('tab') === 'security')
    await page.getByText('补充登录方式', { exact: true }).waitFor()
    await page.getByRole('button', { name: '我知道了' }).click()
    await page.reload({ waitUntil: 'domcontentloaded' })
    await page.getByRole('heading', { name: '登录方式' }).waitFor()
    assert.equal(await page.getByText('补充登录方式', { exact: true }).count(), 0)

    await page.goto(baseUrl + '/my-resumes')
    const historyLink = page.getByRole('link', { name: '绑定当时使用的邮箱' })
    await historyLink.waitFor()
    await page.getByRole('button', { name: '新建简历', exact: true }).waitFor()
    assert.match(await historyLink.getAttribute('href'), /^\/me\?tab=security&method=email$/)

    await page.goto(baseUrl + '/forgot-password')
    const recoveryLink = page.getByRole('link', { name: '前往账户安全绑定邮箱' })
    await recoveryLink.click()
    await page.waitForURL(url => url.pathname === '/me' && url.searchParams.get('method') === 'email')
  } finally {
    await browser.close()
    await server.close()
  }
})

test('the QQ option appears below the main login and registration actions on desktop and mobile', { timeout: 90_000 }, async () => {
  const { browser, server, baseUrl } = await startBrowserTestServer('social-placement')
  try {
    for (const width of [1440, 390]) {
      const context = await browser.newContext({ viewport: { width, height: 844 }, reducedMotion: 'reduce' })
      try {
        await installPortalMotionFixtures(context, { baseUrl, guest: true })
        let qqAvailable = true
        await context.route('**/screen-api/auth/social/providers', (route) => route.fulfill({ json: {
          code: 200,
          data: [
            { id: 'qq', name: 'QQ', available: qqAvailable },
            { id: 'wechat', name: '微信', available: true }
          ]
        } }))

        const page = await context.newPage()
        for (const [path, submitLabel, redirect] of [
          ['/login?redirect=/jobs', '登录', '/jobs'],
          ['/register', '注册账号', '/']
        ]) {
          await page.goto(baseUrl + path, { waitUntil: 'domcontentloaded' })
          const submit = page.getByRole('button', { name: submitLabel, exact: true })
          const methods = page.getByRole('navigation', { name: '其他登录方式', exact: true })
          const qq = methods.getByRole('link', { name: 'QQ 登录', exact: true })
          await qq.waitFor()
          const submitBox = await submit.boundingBox()
          const qqBox = await qq.boundingBox()
          assert.ok(qqBox.y >= submitBox.y + submitBox.height, 'QQ appears after the main action')
          assert.ok(qqBox.x >= 0 && qqBox.x + qqBox.width <= width, 'QQ fits the available width')
          await methods.getByText('其他登录方式', { exact: true }).waitFor()
          assert.equal(await page.getByRole('link', { name: /微信/ }).count(), 0)
          const href = new URL(await qq.getAttribute('href'), baseUrl)
          assert.equal(href.pathname, '/screen-api/auth/social/qq/start')
          assert.equal(href.searchParams.get('redirect'), redirect)
          assert.deepEqual(await qq.locator('img').evaluate(async (image) => {
            await image.decode()
            return [image.naturalWidth, image.naturalHeight, image.width, image.height]
          }), [16, 16, 16, 16])
        }

        qqAvailable = false
        const providers = page.waitForResponse('**/screen-api/auth/social/providers')
        await page.reload({ waitUntil: 'domcontentloaded' })
        assert.equal((await providers).status(), 200)
        assert.equal(await page.getByRole('link', { name: /QQ 登录|微信/ }).count(), 0)
        assert.equal(await page.getByRole('navigation', { name: '其他登录方式', exact: true }).count(), 0)
      } finally {
        await context.close()
      }
    }
  } finally {
    await browser.close()
    await server.close()
  }
})
