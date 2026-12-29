import assert from 'node:assert/strict'
import { test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'

test('首个路由等待和出错时保留可操作反馈', async (t) => {
  const { server, baseUrl, browser } = await startBrowserTestServer('initial-route')
  t.after(async () => {
    await browser.close()
    await server.close()
  })

  const portalUser = { user: { userId: 501, nickName: '测试账号', emailVerified: '1' }, roles: ['admin'], permissions: ['*:*:*'] }
  const adminUser = { user: portalUser.user, roles: portalUser.roles, permissions: portalUser.permissions }

  async function fixture({ token = true, getPortalUser = () => portalUser, getAdminMenu = () => ({ code: 200, data: [] }) } = {}) {
    const page = await browser.newPage({ reducedMotion: 'reduce' })
    if (token) await page.context().addCookies([{ url: baseUrl, name: 'Admin-Token', value: 'initial-route-fixture' }])
    await page.route('https://fonts.googleapis.com/**', (route) => route.abort())
    await page.routeWebSocket('**/ws/**', (socket) => socket.close())
    await page.route(/\/(?:screen-api|dev-api|prod-api)\//, async (route) => {
      const { pathname } = new URL(route.request().url())
      if (pathname === '/screen-api/system/user/getInfo') {
        return route.fulfill({ json: { code: 200, data: await getPortalUser() } })
      }
      if (pathname === '/dev-api/system/user/getInfo') return route.fulfill({ json: { code: 200, ...adminUser } })
      if (pathname === '/dev-api/system/menu/getRouters') {
        const json = getAdminMenu()
        return route.fulfill({ status: json.code, json })
      }
      return route.fulfill({ json: { code: 200, data: [] } })
    })
    return page
  }

  await t.test('首个会话请求耗时时显示状态，成功后自动进入目标页面', async () => {
    let finishSession
    const session = new Promise((resolve) => { finishSession = () => resolve(portalUser) })
    const page = await fixture({ getPortalUser: () => session })
    try {
      await page.goto(`${baseUrl}/jobs`, { waitUntil: 'commit' })
      const status = page.getByText('正在连接云门户…', { exact: true })
      await status.waitFor({ timeout: 12_000 })
      await page.getByRole('button', { name: '重新加载', exact: true }).waitFor({ timeout: 8_000 })
      assert.equal(await page.getByRole('searchbox', { name: '搜索职位或技能关键词' }).count(), 0)
      finishSession()
      await page.getByRole('searchbox', { name: '搜索职位或技能关键词' }).waitFor()
      assert.equal(await page.getByRole('button', { name: '重新加载', exact: true }).count(), 0)
    } finally {
      finishSession()
      await page.close()
    }
  })

  await t.test('后台菜单错误有明确重试，保留已验证的登录态', async () => {
    let menuCalls = 0
    const page = await fixture({ getAdminMenu: () => ++menuCalls === 1
      ? { code: 503, msg: '测试：菜单暂不可用' }
      : { code: 200, data: [] } })
    try {
      await page.goto(`${baseUrl}/admin/index`, { waitUntil: 'commit' })
      await page.getByText('页面暂时无法打开。', { exact: true }).waitFor({ timeout: 12_000 })
      const cookies = await page.context().cookies(baseUrl)
      assert.equal(cookies.some((cookie) => cookie.name === 'Admin-Token' && cookie.value === 'initial-route-fixture'), true)
      await page.getByRole('button', { name: '重新加载', exact: true }).click()
      await page.getByRole('heading', { name: '概览', exact: true }).waitFor()
      assert.equal(menuCalls, 2)
    } finally {
      await page.close()
    }
  })

  await t.test('游客需要登录，未绑定邮箱的账号可以进入聊天', async () => {
    const guest = await fixture({ token: false })
    const noEmail = await fixture({ getPortalUser: () => ({ ...portalUser, user: { ...portalUser.user, emailVerified: '0' } }) })
    try {
      await guest.goto(`${baseUrl}/chat`)
      await guest.waitForURL((url) => url.pathname === '/login' && url.searchParams.get('redirect') === '/chat')
      await noEmail.goto(`${baseUrl}/chat`)
      await noEmail.locator('.im-workspace[data-mode="full"]').waitFor()
      assert.equal(new URL(noEmail.url()).pathname, '/chat')
    } finally {
      await guest.close()
      await noEmail.close()
    }
  })

  await t.test('首个懒加载页面的脚本不可用时可重试', async () => {
    const page = await fixture({ token: false })
    const loginModule = /\/src\/screen\/pages\/UserLogin\.vue(?:\?|$)/
    try {
      await page.route(loginModule, (route) => route.abort())
      await page.goto(`${baseUrl}/login`, { waitUntil: 'commit' })
      await page.getByText('页面暂时无法打开。', { exact: true }).waitFor({ timeout: 12_000 })
      await page.unroute(loginModule)
      await page.getByRole('button', { name: '重新加载', exact: true }).click()
      await page.getByRole('heading', { name: '登录', exact: true }).waitFor()
    } finally {
      await page.close()
    }
  })

  await t.test('后台和门户共用云朵、轻白、水墨与科技，切换时保留页面实例', async () => {
    const page = await fixture({ getAdminMenu: () => ({
      code: 200,
      data: [{
        name: 'System', path: '/system', component: 'Layout', meta: { title: '系统管理' }, children: [
          { name: 'User', path: 'user', component: 'system/user/index', meta: { title: '用户管理' } }
        ]
      }]
    }) })
    try {
      await page.emulateMedia({ colorScheme: 'dark' })
      await page.addInitScript(() => {
        localStorage.setItem('vueuse-color-scheme', 'dark')
        localStorage.setItem('layout-setting', JSON.stringify({ theme: '#409eff', sideTheme: 'theme-dark', tagsView: true }))
      })

      const html = page.locator('html')
      const layout = page.locator('.admin-editorial')
      await page.goto(`${baseUrl}/`, { waitUntil: 'commit' })
      const selectInk = page.getByRole('button', { name: '切换为水墨主题' })
      const selectTech = page.getByRole('button', { name: '切换为科技主题' })
      const selectPorcelain = page.getByRole('button', { name: '切换为轻白主题' })
      const selectCloud = page.getByRole('button', { name: '切换为云朵主题' })
      const nav = page.getByRole('navigation', { name: '主导航', exact: true })
      await nav.waitFor()
      assert.equal(await html.getAttribute('data-portal-theme'), 'cloud')
      assert.equal(await nav.locator('[aria-current="page"]').getAttribute('href'), '/')
      const more = page.getByRole('button', { name: '更多服务', exact: true })
      const menu = page.locator('#site-more-services')
      for (const width of [768, 1280]) {
        await page.setViewportSize({ width, height: 800 })
        await more.press('Enter')
        await menu.waitFor()
        const [trigger, panel] = await Promise.all([more.boundingBox(), menu.boundingBox()])
        assert.ok(Math.abs(trigger.x + trigger.width / 2 - panel.x - panel.width / 2) < 2)
        const links = await menu.getByRole('link').evaluateAll(items => items.map(item => item.getAttribute('href')))
        for (const href of ['/chat', '/forum', '/assistant', '/music', '/game', '/jobs', '/my-resumes', '/progress', '/subscribe', '/admin', '/hr']) {
          assert.ok(links.includes(href), href)
        }
        await page.keyboard.press('Escape')
        await menu.waitFor({ state: 'hidden' })
        assert.ok(await more.evaluate(el => document.activeElement === el))
      }
      await more.click()
      await menu.getByRole('button', { name: '系统设置' }).click()
      await page.locator('.site-settings__swatch--porcelain').click()
      await page.keyboard.press('Escape')
      await selectInk.waitFor()
      assert.equal(await html.getAttribute('data-portal-theme'), 'porcelain')
      assert.equal(await html.getAttribute('data-resolved-appearance'), 'light')
      await selectInk.click()
      assert.equal(await html.getAttribute('data-portal-theme'), null)
      await selectTech.click()
      assert.equal(await html.getAttribute('data-portal-theme'), 'tech')
      await page.locator('footer').getByRole('link', { name: '平台管理后台' }).click()
      await layout.waitFor()
      assert.equal(await html.getAttribute('data-portal-theme'), 'tech')
      const previousLayout = await layout.elementHandle()
      await selectCloud.click()
      assert.equal(await html.getAttribute('data-portal-theme'), 'cloud')
      assert.equal(await previousLayout.evaluate(element => element.isConnected), true)
      await selectPorcelain.click()
      assert.equal(await html.getAttribute('data-portal-theme'), 'porcelain')
      assert.equal(await previousLayout.evaluate(element => element.isConnected), true)
      await page.getByRole('button', { name: '账号菜单', exact: true }).click()
      await page.getByRole('menuitem', { name: '打开门户', exact: true }).click()
      await selectInk.waitFor()
      assert.equal(await html.evaluate(el => el.classList.contains('admin-editorial-shell')), false)

      await page.goto(`${baseUrl}/admin/system/user`, { waitUntil: 'commit' })
      await selectInk.click()
      assert.equal(await html.getAttribute('data-portal-theme'), null)
      await selectTech.click()
      await page.reload({ waitUntil: 'commit' })
      await selectCloud.waitFor()
      assert.deepEqual(await html.evaluate(el => ({
        preference: localStorage.getItem('lxq-portal-theme'),
        appearance: JSON.parse(localStorage.getItem('lxq-portal-appearance:v1')),
        theme: el.dataset.portalTheme,
        legacyDark: el.classList.contains('dark'),
        inlinePrimary: el.style.getPropertyValue('--el-color-primary')
      })), { preference: 'tech', appearance: { theme: 'tech', appearance: 'light' }, theme: 'tech', legacyDark: false, inlinePrimary: '' })
    } finally {
      await page.close()
    }
  })
})
