import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { mkdir, writeFile } from 'node:fs/promises'
import { join } from 'node:path'
import { startBrowserTestServer } from './browser-test-server.mjs'
import { installPortalMotionFixtures, portalRoutes } from './motion-regression-portal.mjs'
import { adminRoutes, installAdminMotionFixtures } from './motion-regression-admin.mjs'

let run
const output = process.env.LXQ_MOBILE_SCREENSHOTS
const phone = { width: 360, height: 640 }
const paths = ['/', '/chat', '/forum', '/assistant', '/me']
const tabs = ':is(.site-header__dock, .vx-tabbar-wrap)'
before(async () => {
  if (output) await mkdir(output, { recursive: true })
  run = await startBrowserTestServer('mobile-portal')
})
after(async () => {
  await run?.browser.close()
  await run?.server.close()
})

async function fixture(t, { viewport = phone, guest = false, userAgent } = {}) {
  const mobile = viewport.width < 768
  const context = await run.browser.newContext({ viewport, hasTouch: mobile, isMobile: mobile, reducedMotion: 'reduce', userAgent })
  t.after(() => context.close())
  await installPortalMotionFixtures(context, { baseUrl: run.baseUrl, guest, richForumPost: true })
  await context.route('https://fonts.googleapis.com/**', route => route.fulfill({ contentType: 'text/css', body: '' }))
  const page = await context.newPage()
  return page
}

async function visit(page, path, ready) {
  await page.goto(run.baseUrl + path, { waitUntil: 'commit' })
  await page.locator(ready).first().waitFor({ timeout: 45000 })
  await page.locator('#lxq-boot').waitFor({ state: 'detached' })
}

async function screenshot(page, name) {
  if (output) await page.screenshot({ path: join(output, name + '.png'), animations: 'disabled' })
}

test('云朵首页的常用服务、继续上次和最近消息在各个宽度下可见，长标题不挤占操作区', async t => {
  const page = await fixture(t)
  await page.route('**/ai/assistant/v1/sessions', route => route.fulfill({ json: { code: 200, data: [
    { id: 42, messageCount: 1, sessionName: '长会话标题'.repeat(10) }
  ] } }))
  await page.route('**/api/im/unread/count', route => route.fulfill({ json: {
    code: 200, data: { total: 3, conversations: {}, groups: {} }
  } }))
  await visit(page, '/', '.cloud-home .actions a.item')
  await page.locator('.cloud-home .messages a.item').first().waitFor()
  assert.equal(await page.locator('.cloud-home .summary a[href="/chat"] b').textContent(), '3')
  for (const width of [320, 390, 640, 641, 767, 768, 940, 941, 1024, 1119, 1120, 1440]) {
    const { overflow, clipped, hit } = await dimensions(page, width, 844)
    assert.ok(overflow <= 0 && !clipped && hit, String(width))
    const rows = await page.locator('.cloud-home :is(.services nav > *, .actions a.item, .messages a.item)')
      .evaluateAll(links => links.map(el => {
        const box = el.getBoundingClientRect()
        return { left: box.left, top: box.top, right: box.right, bottom: box.bottom,
          width: box.width, height: box.height, overflow: el.scrollWidth - el.clientWidth }
      }))
    assert.equal(rows.length, 8)
    assert.equal(rows.filter(r => r.top === rows[0].top).length, width <= 640 ? 3 : 6)
    for (const [i, item] of rows.entries()) {
      assert.ok(item.width >= 44 && item.height >= 44 && item.overflow <= 0 && item.left >= 0 && item.right <= width, JSON.stringify({ width, item }))
      for (const prev of rows.slice(0, i)) {
        assert.ok(Math.max(item.left - prev.right, prev.left - item.right, item.top - prev.bottom, prev.top - item.bottom) >= -0.5,
          JSON.stringify({ width, item, prev }))
      }
    }
  }
})

test('手机五个固定入口显示完整文字，更多服务复用登录回跳', async t => {
  const page = await fixture(t, { guest: true })
  await visit(page, '/', '#home-title')
  const links = page.locator(tabs + ' a')
  assert.deepEqual(await links.evaluateAll(a => a.map(el => el.pathname)), paths)
  assert.deepEqual(await links.allInnerTexts(), ['首页', '聊天', '论坛', '智能助手', '我的'])
  await page.getByRole('button', { name: '更多服务', exact: true }).tap()
  const panel = page.locator('#site-more-services')
  for (const path of ['/jobs', '/progress', '/subscribe', '/my-resumes', '/game', '/music', '/download']) {
    assert.equal(await panel.locator('a[href="' + path + '"]').isVisible(), true, path)
  }
  await panel.locator('a[href="/my-resumes"]').tap()
  await page.locator('#login-username').waitFor()
  assert.equal(new URL(page.url()).searchParams.get('redirect'), '/my-resumes')
})

async function back(page) {
  assert.equal(await page.evaluate(() => window.dispatchEvent(new CustomEvent('yunmenhu:back', { cancelable: true }))), false)
}

test('我的可直接检查客户端更新，显示已安装版本，网页不显示此项', async t => {
  const page = await fixture(t, { userAgent: 'Android YunmenhuApp/1.4.0', viewport: { width: 320, height: 640 } })
  await page.addInitScript(() => {
    window.checks = 0
    window.Yunmenhu = {
      postMessage(raw) {
        const { id, type } = JSON.parse(raw)
        if (type === 'checkUpdate') window.checks++
        const reply = { id, type, ok: true, protocol: 1, capabilities: ['ready', 'checkUpdate'], versionName: '1.4.0' }
        queueMicrotask(() => this.onmessage({ data: JSON.stringify(reply) }))
      }
    }
  })
  await visit(page, '/me', '.profile-tabs')
  const action = page.getByRole('button', { name: /检查更新/ })
  assert.ok(await action.isVisible())
  await action.getByText('v1.4.0').waitFor()
  await screenshot(page, 'profile-update')
  await action.tap()
  assert.equal(await page.evaluate(() => window.checks), 1)
  assert.equal(new URL(page.url()).search, '')
  const web = await fixture(t)
  await visit(web, '/me', '.profile-tabs')
  assert.equal(await web.getByRole('button', { name: /检查更新/ }).count(), 0)
})

test('旧版安卓客户端未声明通知能力时，不显示系统通知入口', async t => {
  const page = await fixture(t, { userAgent: 'Android YunmenhuApp/1.0.0' })
  await visit(page, '/me?tab=notifications', '.profile-tabs')
  assert.equal(await page.getByRole('switch', { name: '新消息通知' }).count(), 0)
  assert.equal(await page.getByText('消息通知', { exact: true }).count(), 0)
})

test('安卓通知拒绝权限不订阅，授权仅交接受限凭据，点击回会话，关闭撤销订阅', async t => {
  const page = await fixture(t, { userAgent: 'Android YunmenhuApp/1.1.0' })
  const methods = []
  const grant = 'b'.repeat(64)
  await page.route('**/api/im/device/subscription', route => {
    methods.push(route.request().method())
    return route.fulfill({ json: { code: 200, data: { owner: '501', grant } } })
  })
  await page.addInitScript(() => {
    window.calls = []
    window.allowed = false
    window.Yunmenhu = {
      postMessage(raw) {
        const request = JSON.parse(raw)
        window.calls.push(request)
        const { id, type } = request
        const reply = { id, type, ok: true }
        if (type === 'hello') Object.assign(reply, { protocol: 1, capabilities: ['ready', 'chatNotifications'] })
        if (type === 'chatStatus' || type === 'chatPermission') reply.allowed = window.allowed
        if (type === 'chatStatus') reply.enabled = sessionStorage.enabled === 'yes'
        if (type === 'chatEnable') sessionStorage.enabled = 'yes'
        if (type === 'chatDisable') sessionStorage.enabled = 'no'
        if (type === 'chatTarget') {
          reply.chat = window.targetChat
          window.targetChat = ''
        }
        queueMicrotask(() => this.onmessage({ data: JSON.stringify(reply) }))
      }
    }
  })
  await visit(page, '/me?tab=notifications', '.chat-settings')
  const toggle = page.getByRole('switch', { name: '新消息通知' })
  assert.equal(await page.getByText('后台运行设置').count(), 0)
  assert.equal(await page.getByRole('switch', { name: '备用推送' }).count(), 0)
  await toggle.tap()
  await page.getByText(/系统未允许通知/).waitFor()
  assert.deepEqual(methods, [])
  await page.evaluate(() => { window.allowed = true })
  await toggle.tap()
  await page.locator('[role=switch][aria-checked=true]:enabled').waitFor()
  const track = await toggle.locator('span').boundingBox()
  const button = await toggle.boundingBox()
  assert.equal(track.width, 50)
  assert.equal(track.height, 30)
  assert.ok(track.x >= button.x && track.x + track.width <= button.x + button.width)
  assert.deepEqual(methods, ['POST'])
  assert.equal(await page.getByRole('switch', { name: '消息预览' }).count(), 0)
  const calls = await page.evaluate(() => window.calls)
  const enable = calls.find(call => call.type === 'chatEnable')
  assert.deepEqual(enable, { id: enable.id, type: 'chatEnable', owner: '501', grant })
  assert.ok(!JSON.stringify(calls).includes('portal-motion-fixture'))
  await page.evaluate(() => {
    window.targetChat = '101'
    window.Yunmenhu.onmessage({ data: JSON.stringify({ type: 'chatOpen' }) })
  })
  await page.locator('.chat-window__input textarea').waitFor()
  assert.equal(new URL(page.url()).searchParams.get('conversationId'), '101')
  await page.waitForFunction(() => window.calls.some(c => c.type === 'chatReading' && c.chat === '101'))
  await page.goBack()
  await page.locator('[role=switch][aria-checked=true]:enabled').waitFor()
  await toggle.tap()
  await page.locator('[role=switch][aria-checked=false]:enabled').waitFor()
  assert.equal(await page.evaluate(() => sessionStorage.enabled), 'no')
  assert.equal(methods.at(-1), 'DELETE')
})

async function notificationSession(t, { existingPreview = false } = {}) {
  const page = await fixture(t, { userAgent: 'Android YunmenhuApp/1.4.1' })
  const subscriptions = []
  const previews = []
  let account = 501
  let session = 0
  await page.route('**/auth/login', route => route.fulfill({ json: {
    code: 200, data: { access_token: `session-${++session}`, expires_in: 30 }
  } }))
  await page.route('**/system/user/getInfo', route => route.fulfill({ json: {
    code: 200, data: { user: { userId: account, userName: 'fixture' }, roles: ['common'], permissions: [] }
  } }))
  await page.route('**/api/im/device/subscription', route => {
    const request = route.request()
    subscriptions.push([request.method(), request.headers().authorization])
    const grant = (session ? 'b' : 'a').repeat(64)
    return route.fulfill({ json: { code: 200, data: { owner: String(account), grant } } })
  })
  await page.route('**/api/im/device/details', route => {
    const request = route.request()
    previews.push([request.method(), request.headers().authorization])
    const token = (session ? 'd' : 'c').repeat(64)
    return route.fulfill({ json: { code: 200, data: { owner: String(account), token } } })
  })
  await page.addInitScript(existingPreview => {
    let consent
    if (existingPreview) {
      window.activeGrant = 'a'.repeat(64)
      window.previewToken = 'c'.repeat(64)
    }
    window.allowed = true
    window.permissions = []
    window.Yunmenhu = {
      postMessage(raw) {
        const { id, type, owner, grant, token } = JSON.parse(raw)
        const reply = { id, type, ok: true }
        if (type === 'hello') Object.assign(reply, { protocol: 1, capabilities: ['ready', 'chatNotifications', 'chatBackground', 'chatPreview'] })
        if (type === 'chatStatus') Object.assign(reply, { allowed: window.allowed, enabled: !!window.activeGrant, preview: !!window.previewToken })
        if (type === 'chatPermission') {
          window.permissions.push(owner)
          reply.allowed = window.allowed
          if (reply.allowed) consent = owner
        }
        if (type === 'chatEnable') {
          reply.ok = window.allowed && (consent === owner || !!window.activeGrant)
          if (reply.ok && window.activeGrant !== grant) {
            window.activeGrant = grant
            window.previewToken = null
          }
          consent = null
        }
        if (type === 'chatPreview') {
          reply.ok = !!window.activeGrant
          if (reply.ok) window.previewToken = token
        }
        if (type === 'chatDisable') window.previewToken = window.activeGrant = consent = null
        queueMicrotask(() => this.onmessage({ data: JSON.stringify(reply) }))
      }
    }
  }, existingPreview)
  const toggle = page.getByRole('switch', { name: '新消息通知' })
  async function relogin(id, { reload = false, blocked = false } = {}) {
    await page.getByRole('button', { name: '返回我的' }).tap()
    await page.locator('.profile-hero__logout').tap()
    await page.getByRole('button', { name: '退出', exact: true }).tap()
    await page.waitForURL(url => url.pathname === '/login')
    assert.equal(await page.evaluate(() => window.activeGrant), null)
    assert.equal(await page.evaluate(() => window.previewToken), null)
    if (reload) await page.reload()
    account = id
    await page.fill('#login-username', `fixture${id}`)
    await page.fill('#login-password', 'fixture-only')
    await page.locator('.login-form__submit').tap()
    if (blocked) {
      const dialog = page.getByRole('dialog', { name: '系统通知已关闭' })
      await dialog.waitFor()
      await screenshot(page, 'notification-conflict')
      await dialog.getByRole('button', { name: '稍后再说' }).tap()
    }
    await page.locator(tabs + ' a[href="/me"]').tap()
    await page.locator('[data-profile-tab="notifications"]').tap()
    await toggle.waitFor()
  }
  await visit(page, '/me?tab=notifications', '.chat-settings')
  if (!existingPreview) await toggle.tap()
  await page.locator('[aria-label="新消息通知"][aria-checked=true]:enabled').waitFor()
  assert.equal(await page.evaluate(() => window.activeGrant), 'a'.repeat(64))
  const preview = page.getByRole('switch', { name: '消息预览' })
  if (!existingPreview) await preview.tap()
  await page.locator('[aria-label="消息预览"][aria-checked=true]:enabled').waitFor()
  assert.equal(await page.evaluate(() => window.previewToken), 'c'.repeat(64))
  assert.equal(await page.evaluate(() => JSON.stringify(localStorage).includes(window.previewToken)), false)
  return { page, subscriptions, previews, toggle, preview, relogin }
}

test('退出停止通知和预览，同账号重登使用新凭据，单独关闭预览后重登只恢复通知', async t => {
  const { page, previews, preview, relogin } = await notificationSession(t)
  await relogin(501)
  await page.locator('[aria-label="新消息通知"][aria-checked=true]:enabled').waitFor()
  assert.equal(await preview.getAttribute('aria-checked'), 'true')
  assert.equal(await page.evaluate(() => window.previewToken), 'd'.repeat(64))
  assert.deepEqual(previews.at(-1), ['POST', 'Bearer session-1'])
  await preview.tap()
  await page.locator('[aria-label="消息预览"][aria-checked=false]:enabled').waitFor()
  await relogin(501)
  await page.locator('[aria-label="新消息通知"][aria-checked=true]:enabled').waitFor()
  assert.equal(await preview.getAttribute('aria-checked'), 'false')
  assert.deepEqual(previews.map(([method]) => method), ['POST', 'POST', 'DELETE'])
})

test('消息预览按账号隔离，系统禁用不申请凭据，手动关闭主通知后不再恢复预览', async t => {
  const { page, subscriptions, previews, toggle, preview, relogin } = await notificationSession(t)
  await relogin(502)
  assert.equal(await toggle.getAttribute('aria-checked'), 'false')
  await toggle.tap()
  await page.locator('[aria-label="新消息通知"][aria-checked=true]:enabled').waitFor()
  assert.equal(await preview.getAttribute('aria-checked'), 'false')
  await page.evaluate(() => { window.allowed = false })
  await relogin(501, { blocked: true })
  assert.equal(await toggle.getAttribute('aria-checked'), 'true')
  await page.getByText('系统通知已关闭，暂时收不到提醒').waitFor()
  assert.deepEqual(await page.evaluate(() => window.permissions), ['501', '502'])
  assert.equal(subscriptions.length, 2)
  assert.equal(previews.length, 1)
  await page.evaluate(() => { window.allowed = true })
  await relogin(501, { reload: true })
  await page.locator('[aria-label="新消息通知"][aria-checked=true]:enabled').waitFor({ timeout: 5000 })
  assert.equal(await page.evaluate(() => window.activeGrant), 'b'.repeat(64))
  assert.deepEqual(subscriptions.at(-1), ['POST', 'Bearer session-3'])
  assert.equal(await preview.getAttribute('aria-checked'), 'true')
  assert.equal(await page.evaluate(() => window.previewToken), 'd'.repeat(64))
  assert.deepEqual(previews.at(-1), ['POST', 'Bearer session-3'])
  await toggle.tap()
  await page.locator('[aria-label="新消息通知"][aria-checked=false]:enabled').waitFor()
  await relogin(501)
  assert.equal(await toggle.getAttribute('aria-checked'), 'false')
  assert.deepEqual(subscriptions.map(([method]) => method), ['POST', 'POST', 'POST', 'DELETE'])
  await toggle.tap()
  await page.locator('[aria-label="新消息通知"][aria-checked=true]:enabled').waitFor()
  assert.equal(await preview.getAttribute('aria-checked'), 'false')
  assert.equal(previews.length, 2)
})

test('沿用升级前已开启的消息预览，订阅换发时拒绝错号凭据且保留普通通知', async t => {
  const { page, previews, toggle, preview, relogin } = await notificationSession(t, { existingPreview: true })
  assert.equal(previews.length, 0)
  await relogin(501)
  await page.locator('[aria-label="消息预览"][aria-checked=true]:enabled').waitFor()
  assert.deepEqual(previews, [['POST', 'Bearer session-1']])
  await page.route('**/api/im/device/details', route => route.fulfill({
    json: { code: 200, data: { owner: '502', token: 'e'.repeat(64) } }
  }))
  await page.evaluate(() => {
    window.activeGrant = 'a'.repeat(64)
    window.dispatchEvent(new Event('yunmenhu:resume'))
  })
  await page.getByText(/消息预览设置失败/).waitFor()
  assert.equal(await page.evaluate(() => window.previewToken), null)
  assert.equal(await preview.getAttribute('aria-checked'), 'false')
  assert.equal(await toggle.getAttribute('aria-checked'), 'true')
})

test('本机存储受限时提示通知设置无法保存，重登不擅自开启预览', async t => {
  const { page, preview, previews, relogin } = await notificationSession(t)
  await preview.tap()
  await page.locator('[aria-label="消息预览"][aria-checked=false]:enabled').waitFor()
  await page.evaluate(() => {
    const save = Storage.prototype.setItem
    Storage.prototype.setItem = function (key, value) {
      if (key.startsWith('lxq-chat-notifications:')) throw new Error('storage unavailable')
      return save.call(this, key, value)
    }
  })
  await preview.tap()
  await page.getByText(/本机无法保存通知设置/).waitFor()
  assert.equal(await preview.getAttribute('aria-checked'), 'true')
  await relogin(501)
  await page.locator('[aria-label="消息预览"][aria-checked=false]:enabled').waitFor()
  assert.deepEqual(previews.map(([method]) => method), ['POST', 'DELETE', 'POST'])
})

test('系统拦截时只提醒一次，返回前台复查，恢复后重新订阅，再次关闭可取消账号提醒', async t => {
  const page = await fixture(t, { userAgent: 'Android YunmenhuApp/1.4.1', viewport: { width: 320, height: 568 } })
  const methods = []
  await page.route('**/api/im/device/subscription', route => {
    methods.push(route.request().method())
    return route.fulfill({ json: { code: 200, data: { owner: '501', grant: 'd'.repeat(64) } } })
  })
  await page.addInitScript(() => {
    window.allowed = true
    window.active = true
    window.calls = []
    window.Yunmenhu = {
      postMessage(raw) {
        const { id, type } = JSON.parse(raw)
        window.calls.push(type)
        const reply = { id, type, ok: true }
        if (type === 'hello') Object.assign(reply, { protocol: 1, capabilities: ['chatNotifications', 'chatGuide'] })
        if (type === 'chatStatus') Object.assign(reply, {
          allowed: window.allowed, enabled: window.active, channelBlocked: window.channelBlocked
        })
        if (type === 'chatPermission') reply.allowed = window.allowed
        if (type === 'chatEnable') window.active = true
        queueMicrotask(() => this.onmessage({ data: JSON.stringify(reply) }))
      }
    }
  })
  async function resume(allowed) {
    await page.evaluate(value => {
      window.allowed = value
      if (!value) window.active = false
      window.Yunmenhu.onmessage({ data: JSON.stringify({ type: 'resume' }) })
    }, allowed)
  }
  await visit(page, '/me?tab=notifications', '.chat-settings')
  await page.waitForFunction(() => window.calls.includes('chatEnable'))
  const dialog = page.getByRole('dialog', { name: '系统通知已关闭' })
  await resume(false)
  await dialog.waitFor()
  await screenshot(page, 'notification-conflict-small')
  await dialog.getByRole('button', { name: '去系统设置' }).tap()
  await page.waitForFunction(() => window.calls.includes('chatMessageSettings'))
  await resume(false)
  await page.waitForFunction(() => window.calls.filter(t => t === 'chatStatus').length >= 3)
  assert.equal(await dialog.count(), 0)
  assert.deepEqual(methods, ['POST'])
  await resume(true)
  await page.waitForFunction(() => window.active)
  await page.locator('.chat-settings__blocked').waitFor({ state: 'detached' })
  assert.deepEqual(methods, ['POST', 'POST'])
  await page.evaluate(() => { window.channelBlocked = true })
  await resume(false)
  await page.getByRole('dialog', { name: '聊天消息提醒已关闭' }).waitFor()
  await back(page)
  await page.getByRole('switch', { name: '新消息通知' }).tap()
  await page.locator('[aria-label="新消息通知"][aria-checked=false]:enabled').waitFor()
  await resume(true)
  assert.deepEqual(methods, ['POST', 'POST', 'DELETE'])
  assert.equal(await page.evaluate(() => window.active), false)
})

for (const action of ['跳过', '拒绝', '允许']) {
  test(`首次进入聊天引导${action}后不重复请求，只有授权后订阅`, async t => {
    const page = await fixture(t, { userAgent: 'Android YunmenhuApp/1.2.1' })
    let subscriptions = 0
    await page.route('**/api/im/device/subscription', route => {
      subscriptions++
      return route.fulfill({ json: { code: 200, data: { owner: '501', grant: 'd'.repeat(64) } } })
    })
    await page.addInitScript(action => {
      let enabled = false
      window.calls = []
      window.Yunmenhu = {
        postMessage(raw) {
          const { id, type } = JSON.parse(raw)
          window.calls.push(type)
          const reply = { id, type, ok: true }
          if (type === 'hello') Object.assign(reply, { protocol: 1, capabilities: ['ready', 'chatNotifications', 'chatGuide'] })
          if (type === 'chatStatus') Object.assign(reply, { enabled, allowed: enabled })
          if (type === 'chatGuide') reply.accepted = action !== '跳过'
          if (type === 'chatPermission') reply.allowed = action === '允许'
          if (type === 'chatEnable') enabled = true
          queueMicrotask(() => this.onmessage({ data: JSON.stringify(reply) }))
        }
      }
    }, action)
    await visit(page, '/', '#home-title')
    await page.waitForFunction(() => window.calls.includes('chatStatus'))
    assert.ok(!await page.evaluate(() => window.calls.includes('chatGuide')))
    await page.locator(tabs + ' a[href="/chat"]').tap()
    await page.waitForFunction(() => window.calls.includes('chatGuide'))
    if (action === '允许') await page.waitForFunction(() => window.calls.includes('chatEnable'))
    await page.locator(tabs + ' a[href="/me"]').tap()
    await page.getByText('消息通知', { exact: true }).first().tap()
    await page.locator('.chat-settings').waitFor()
    const toggle = page.getByRole('switch', { name: '新消息通知' })
    assert.equal(await toggle.getAttribute('aria-checked'), String(action === '允许'))
    assert.equal(subscriptions, action === '允许' ? 1 : 0)
    if (action !== '跳过') {
      await page.getByRole('button', { name: '锁屏与声音设置' }).tap()
      await page.waitForFunction(() => window.calls.includes('chatMessageSettings'))
    }
    await page.evaluate(() => window.dispatchEvent(new Event('yunmenhu:resume')))
    assert.equal(await page.locator(tabs).isVisible(), false)
    await page.getByRole('button', { name: '返回我的' }).tap()
    await page.locator(tabs + ' a[href="/chat"]').tap()
    await page.locator('[data-conversation-id="101"]').waitFor()
    const calls = await page.evaluate(() => window.calls)
    assert.equal(calls.filter(call => call === 'chatGuide').length, 1)
    assert.equal(calls.filter(call => call === 'chatPermission').length, action === '跳过' ? 0 : 1)
  })
}

test('安卓消息预览需单独开启，恢复前台不重复授权，关闭先隐藏再撤销', async t => {
  const page = await fixture(t, { userAgent: 'Android YunmenhuApp/1.3.0', viewport: { width: 360, height: 568 } })
  const methods = []
  let owner = '502'
  await page.route('**/api/im/device/subscription', route => route.fulfill({
    json: { code: 200, data: { owner: '501', grant: 'a'.repeat(64) } }
  }))
  await page.route('**/api/im/device/details', async route => {
    methods.push([route.request().method(), await page.evaluate(() => window.preview)])
    return route.fulfill({ json: { code: 200, data: { owner, token: 'c'.repeat(64) } } })
  })
  await page.addInitScript(() => {
    window.preview = false
    window.registrations = 0
    window.Yunmenhu = {
      postMessage(raw) {
        const { id, type, owner, token } = JSON.parse(raw)
        const reply = { id, type, ok: true }
        if (type === 'hello') Object.assign(reply, { protocol: 1, capabilities: ['ready', 'chatNotifications', 'chatPreview', 'chatBackground', 'chatGuide'] })
        if (type === 'chatStatus') Object.assign(reply, { enabled: true, allowed: true, preview: window.preview,
          backgroundReport: '17:45:05  进入后台\n17:45:18  已提交通知' })
        if (type === 'chatEnable') window.registrations++
        if (type === 'chatPreview') {
          reply.ok = owner === '501' && (token === 'c'.repeat(64) || token === '')
          if (reply.ok) window.preview = !!token
        }
        if (type === 'chatSettings') window.settingsOpened = true
        queueMicrotask(() => this.onmessage({ data: JSON.stringify(reply) }))
      }
    }
  })
  await visit(page, '/me?tab=notifications', '.chat-settings')
  const toggle = page.getByRole('switch', { name: '消息预览' })
  await page.waitForFunction(() => window.registrations === 1)
  assert.equal(await toggle.getAttribute('aria-checked'), 'false')
  assert.deepEqual(methods, [])
  await toggle.tap()
  await page.getByText(/消息预览设置失败/).waitFor()
  assert.equal(await page.evaluate(() => window.preview), false)
  owner = '501'
  await toggle.tap()
  await page.locator('[aria-label="消息预览"][aria-checked=true]:enabled').waitFor()
  await page.evaluate(() => window.dispatchEvent(new Event('yunmenhu:resume')))
  await page.waitForFunction(() => window.registrations === 2)
  assert.equal(await toggle.getAttribute('aria-checked'), 'true')
  await toggle.tap()
  await page.locator('[aria-label="消息预览"][aria-checked=false]:enabled').waitFor()
  assert.deepEqual(methods, [['POST', false], ['POST', false], ['DELETE', false]])
  await page.getByText('上次后台接收记录').tap()
  await page.getByText(/17:45:18.*已提交通知/).waitFor()
  await page.getByRole('button', { name: '系统通知设置' }).tap()
  await page.waitForFunction(() => window.settingsOpened)

  // 同一份 App 通知状态也可从消息列表管理，移动端不显示浏览器通知。
  await visit(page, '/chat', '.chat-sidebar__header')
  const entry = page.getByRole('button', { name: '聊天设置' })
  const drawer = page.getByRole('dialog', { name: '聊天设置' })
  for (const width of [320, 360, 390]) {
    await page.setViewportSize({ width, height: 640 })
    const header = page.locator('.chat-sidebar__header')
    assert.ok(await header.evaluate(el => {
      const buttons = [...el.querySelectorAll('button')].map(b => b.getBoundingClientRect())
      return buttons.length === 2 && buttons.every(r => r.width >= 44 && r.height >= 44 &&
        r.right <= el.getBoundingClientRect().right && r.top === buttons[0].top)
    }), String(width))
  }
  await page.getByRole('button', {name:'快捷操作'}).tap()
  await entry.tap()
  await drawer.getByRole('switch', { name: '新消息通知' }).waitFor()
  assert.equal(await drawer.getByText('浏览器桌面通知').count(), 0)
  assert.equal(await drawer.getByRole('switch', { name: '消息预览' }).getAttribute('aria-checked'), 'false')
  await drawer.getByRole('switch', { name: '允许录音（麦克风）' }).scrollIntoViewIfNeeded()
  await drawer.getByRole('button', { name: '关闭', exact: true }).tap()
  await drawer.waitFor({ state: 'hidden' })
})

test('安卓备用推送仅在配置匹配并单独同意后注册，关闭时解绑且保留本机通知', async t => {
  const page = await fixture(t, { userAgent: 'Android YunmenhuApp/1.2.0', viewport: { width: 360, height: 568 } })
  const calls = []
  const registration = { appKey: 'a'.repeat(24), rid: 'demo-registration', instance: '64daaf40-c7dc-4733-8d18-509abd055451' }
  let pushKey = 'c'.repeat(24)
  await page.route('**/api/im/device/subscription', route => route.fulfill({
    json: { code: 200, data: { owner: '501', grant: 'b'.repeat(64), pushKey } }
  }))
  await page.route('**/api/im/device/push', route => {
    const request = route.request()
    calls.push([request.method(), request.postDataJSON()])
    return route.fulfill({ json: { code: 200 } })
  })
  await page.addInitScript(registration => {
    let enabled = false
    window.Yunmenhu = {
      postMessage(raw) {
        const { id, type, enabled: requested } = JSON.parse(raw)
        const reply = { id, type, ok: true }
        if (type === 'hello') Object.assign(reply, { protocol: 1, capabilities: ['ready', 'chatNotifications', 'chatBackground'] })
        if (type === 'chatBackground') window.settingsOpened = true
        if (type === 'chatVendor') enabled = requested && Boolean(window.accepted)
        if (type === 'chatStatus') Object.assign(reply, {
          enabled: true, allowed: true, restricted: true, pushKey: registration.appKey, pushEnabled: enabled,
          registration: enabled && window.registered ? registration : undefined
        })
        queueMicrotask(() => this.onmessage({ data: JSON.stringify(reply) }))
      }
    }
  }, registration)
  await visit(page, '/me?tab=notifications', '.chat-settings')
  await page.getByText(/系统已限制云门户后台运行/).waitFor()
  const system = await page.getByRole('button', { name: '系统通知设置' }).boundingBox()
  assert.equal(await page.locator(tabs).isVisible(), false)
  assert.ok(system.y + system.height <= page.viewportSize().height)
  await page.getByRole('button', { name: '后台运行设置' }).tap()
  await page.waitForFunction(() => window.settingsOpened)
  const toggle = page.getByRole('switch', { name: '备用推送' })
  assert.equal(await toggle.count(), 0)
  pushKey = registration.appKey
  await page.evaluate(() => window.dispatchEvent(new Event('yunmenhu:resume')))
  await toggle.tap()
  await page.locator('[aria-label="备用推送"][aria-checked=false]:enabled').waitFor()
  assert.deepEqual(calls, [])
  await page.evaluate(() => { window.accepted = true })
  await toggle.tap()
  await page.getByText(/正在等待设备注册/).waitFor()
  assert.deepEqual(calls, [])
  await page.evaluate(() => {
    window.registered = true
    window.Yunmenhu.onmessage({ data: JSON.stringify({ type: 'pushRegistered' }) })
  })
  await page.getByText(/本机已注册/).waitFor()
  assert.deepEqual(calls, [['POST', registration]])
  await toggle.tap()
  await page.locator('[aria-label="备用推送"][aria-checked=false]:enabled').waitFor()
  assert.equal(calls.at(-1)[0], 'DELETE')
  assert.equal(await page.getByRole('switch', { name: '新消息通知' }).getAttribute('aria-checked'), 'true')
})

test('会话列表保留底栏，键盘调整视口时可继续输入，返回恢复草稿', async t => {
  const page = await fixture(t)
  await visit(page, '/chat', '[data-conversation-id="101"]')
  assert.equal(await page.locator(tabs).isVisible(), true)
  await page.locator('[data-conversation-id="101"]').tap()
  await page.locator(tabs).waitFor({ state: 'hidden' })
  const field = page.locator('.chat-window__input textarea')
  await field.fill('会话草稿')
  await page.setViewportSize({ width: 360, height: 320 })
  await page.evaluate(() => window.dispatchEvent(new CustomEvent('yunmenhu:keyboard', { detail: { visible: true } })))
  const send = page.getByRole('button', { name: '发送消息', exact: true })
  await send.click({ trial: true })
  const rect = await send.boundingBox()
  assert.ok(rect.y + rect.height <= 320)
  await page.evaluate(() => window.dispatchEvent(new CustomEvent('yunmenhu:keyboard', { detail: { visible: false } })))
  await page.setViewportSize(phone)
  await field.blur()
  await back(page)
  await page.locator(tabs).waitFor()
  await page.locator('[data-conversation-id="101"]').tap()
  await field.waitFor()
  assert.equal(await field.inputValue(), '会话草稿')
})

for (const kind of ['全部会话', '好友', '群聊']) {
  test(`App 消息列表能用手指滑到「${kind}」最后一行`, async t => {
    const page = await fixture(t, { userAgent: 'Android YunmenhuApp/1.4.1' })
    const conversations = Array.from({ length: 8 }, (_, i) => ({
      conversationId: 101 + i, peerUserId: 701 + i, peerNickName: `会话 ${i + 1}`, lastMessageContent: '你好'
    }))
    const records = conversations.map(item => ({ userId: item.peerUserId, nickName: item.peerNickName }))
    const groups = conversations.map(item => ({ groupId: item.conversationId, groupName: item.peerNickName }))
    const reply = data => route => route.fulfill({ json: { code: 200, data } })
    await page.route('**/api/im/conversations', reply(conversations))
    await page.route('**/api/im/conversation', route => {
      const { userId } = route.request().postDataJSON()
      return reply(conversations.find(item => item.peerUserId === userId))(route)
    })
    await page.route('**/api/im/users?*', reply({ records, hasMore: false }))
    await page.route('**/api/im/groups/contacts', reply(groups))
    await page.route('**/api/im/groups/108/conversation', reply(groups.at(-1)))
    await visit(page, '/chat', '[data-conversation-id="101"]')
    const list = page.locator('.chat-sidebar__content')
    if (kind !== '全部会话') await page.locator('.chat-sidebar__tabs').getByText('联系人').tap()
    if (kind === '群聊') await list.getByText('群聊', { exact: true }).tap()
    const last = list.locator(kind === '全部会话' ? '.conversation-item' : '.contact-item').filter({ hasText: '会话 8' })
    await last.waitFor()
    const { x, y, width, height } = await list.boundingBox()
    assert.ok((await last.boundingBox()).y > y + height)

    // overflow:hidden 仍允许脚本改 scrollTop，必须用触摸滑动验证。
    const session = await page.context().newCDPSession(page)
    for (let n = 0; n < 2; n++) {
      for (let i = 0; i <= 8; i++) {
        await session.send('Input.dispatchTouchEvent', { type: i ? 'touchMove' : 'touchStart',
          touchPoints: [{ x: x + width / 2, y: y + height * (.9 - i / 10) }] })
      }
      // 手指停稳再松开，避免下一次点击只停止惯性滚动。
      await page.waitForTimeout(120)
      await session.send('Input.dispatchTouchEvent', { type: 'touchEnd', touchPoints: [] })
    }
    await page.waitForFunction(el => el.scrollTop + el.clientHeight >= el.scrollHeight - 1,
      await list.elementHandle(), { timeout: 2000 })
    const row = await last.boundingBox()
    assert.ok(row.y + row.height <= y + height + 1)
    await page.touchscreen.tap(row.x + row.width / 2, row.y + row.height / 2)
    await page.waitForURL(kind === '群聊' ? /groupId=108/ : /conversationId=108/)
    await page.locator('.chat-window__input textarea').waitFor()
  })
}

test('App 输入草稿后返回会话列表不残留焦点框、悬停底色或滚动条，键盘导航仍可见', async t => {
  const page = await fixture(t, { userAgent: 'Android YunmenhuApp/1.4.1' })
  const data = Array.from({ length: 12 }, (_, i) => ({
    conversationId: 101 + i, peerUserId: 701 + i, peerNickName: `会话 ${i + 1}`, lastMessageContent: '你好'
  }))
  await page.route('**/api/im/conversations*', route => route.fulfill({ json: { code: 200, data } }))
  const selector = '[data-conversation-id="101"]'
  const row = page.locator(selector)
  await visit(page, '/chat', selector)
  await row.tap()
  await page.locator('.chat-window__input textarea').tap()
  await page.keyboard.type('draft')
  await back(page)
  await row.waitFor()
  await dimensions(page, phone.width, phone.height)
  await screenshot(page, 'app-inbox-return')
  assert.deepEqual(await row.evaluate(el => {
    const list = el.closest('.chat-sidebar__content')
    return {
      restored: document.activeElement === el,
      outline: getComputedStyle(el).outlineStyle,
      highlight: list.hasAttribute('data-sliding-highlight-visible'),
      scrollbar: getComputedStyle(list).scrollbarWidth,
      webkit: getComputedStyle(list, '::-webkit-scrollbar').display,
      fullWidth: list.offsetWidth === list.clientWidth
    }
  }), { restored: true, outline: 'none', highlight: false, scrollbar: 'none', webkit: 'none', fullWidth: true })

  await page.keyboard.press('Tab')
  const next = page.locator('[data-conversation-id="102"]')
  assert.ok(await next.evaluate(el => document.activeElement === el && getComputedStyle(el).outlineStyle === 'solid'))
  await page.locator('.chat-sidebar__content[data-sliding-highlight-visible]').waitFor()
  await row.tap()
  const field = page.locator('.chat-window__input textarea')
  await field.waitFor()
  assert.equal(await field.inputValue(), 'draft')
  await field.tap()
  await page.keyboard.press('ArrowLeft')
  await back(page)
  await row.waitFor()
  assert.equal(await row.evaluate(el => getComputedStyle(el).outlineStyle), 'none')
  const list = page.locator('.chat-sidebar__content')
  await list.evaluate(el => { el.scrollTop = 140 })
  assert.equal(await list.evaluate(el => el.scrollTop), 140)
})

test('安卓横屏和折叠屏展开后仍可混选照片与视频，网页提醒不会重新出现', async t => {
  const page = await fixture(t, { userAgent: 'Android YunmenhuApp/1.4.0' })
  await visit(page, '/chat', '[data-conversation-id="101"]')
  await page.locator('[data-conversation-id="101"]').tap()
  await page.getByLabel('消息内容', { exact: true }).waitFor()
  for (const viewport of [{ width: 844, height: 390 }, { width: 1024, height: 820 }]) {
    await page.setViewportSize(viewport)
    if (viewport.height === 390) await page.getByRole('button', { name: '更多聊天功能' }).tap()
    await page.getByRole('button', { name: '相册，选择图片和视频' }).click({ trial: true })
    assert.equal(await page.locator('.im-toast-stack').count(), 0)
    assert.equal(await page.evaluate(() => document.documentElement.scrollWidth > innerWidth), false)
  }
})

test('手机单层会话栏、加号工具与输入法互斥，面板返回不丢草稿', async t => {
  const page = await fixture(t, { userAgent: 'Android YunmenhuApp/1.0.0' })
  await visit(page, '/chat', '[data-conversation-id="101"]')
  await screenshot(page, 'app-inbox')
  await page.locator('[data-conversation-id="101"]').tap()
  const field = page.getByLabel('消息内容', { exact: true })
  await field.waitFor()
  assert.equal(await page.locator('.site-header__bar').isVisible(), false)
  const tools = page.getByRole('button', { name: '更多聊天功能' })
  const panel = page.locator('.chat-window__tools')
  assert.equal(await panel.isVisible(), false)
  assert.equal(await page.locator('.chat-window__send').isVisible(), false)
  const bar = await page.locator('.chat-window__composer').boundingBox()
  assert.ok(bar.height <= 52 && Math.abs(bar.y + bar.height - 640) <= 1, JSON.stringify(bar))
  await screenshot(page, 'app-chat')
  await tools.tap()
  for (const name of ['相册，选择图片和视频', '拍照', '添加文件', '分享音乐']) {
    await page.getByRole('button', { name, exact: true }).click({ trial: true })
  }
  await screenshot(page, 'app-tools')
  await back(page)
  assert.equal(await panel.isVisible(), false)
  await tools.tap()
  await page.getByRole('button', { name: '选择表情' }).tap()
  await page.locator('.chat-window__emoji').waitFor()
  assert.equal(await panel.isVisible(), false)
  await back(page)
  await tools.tap()
  await field.tap()
  assert.equal(await panel.isVisible(), false)
  const send = page.getByRole('button', { name: '发送消息', exact: true })
  await field.fill('   ')
  assert.equal(await tools.isVisible(), true)
  assert.equal(await send.isVisible(), false)
  const blank = await field.boundingBox()
  const toolBox = await tools.boundingBox()
  await field.fill('文字草稿')
  assert.equal(await tools.count(), 0)
  assert.equal(await send.innerText(), '发送')
  assert.equal(await send.locator('svg').count(), 0)
  // Android 的 legacyBridge.css 将按钮固定为 40px，不套用云朵网页的工具栏。
  assert.equal(await page.locator('html').getAttribute('data-portal-theme'), 'porcelain')
  const sendBox = await send.boundingBox()
  assert.equal(sendBox.height, 40)
  const filled = await field.boundingBox()
  assert.equal(filled.height, blank.height)
  assert.equal(filled.x, blank.x)
  assert.equal(blank.width - filled.width, sendBox.width - toolBox.width)
  await screenshot(page, 'app-draft')
  await page.getByRole('button', { name: '选择表情' }).tap()
  await page.getByRole('button', { name: '工具', exact: true }).tap()
  await panel.waitFor()
  await back(page)
  assert.equal(await panel.isVisible(), false)
  assert.equal(await field.inputValue(), '文字草稿')
  await page.setViewportSize({ width: 320, height: 320 })
  await page.getByLabel('发送消息', { exact: true }).click({ trial: true })
  await screenshot(page, 'app-keyboard')
  await field.fill('多行内容\n'.repeat(10))
  assert.ok((await field.boundingBox()).height <= 80)
  await page.setViewportSize(phone)
  await page.getByRole('button', { name: '选择表情' }).tap()
  await page.getByRole('button', { name: '工具', exact: true }).tap()
  const [chooser] = await Promise.all([
    page.waitForEvent('filechooser'), page.getByRole('button', { name: '添加文件' }).tap()
  ])
  await chooser.setFiles({ name: 'sample.txt', mimeType: 'text/plain', buffer: Buffer.from('sample') })
  await page.getByLabel('移除文件 sample.txt').waitFor()
  assert.equal(await panel.isVisible(), false)
  assert.equal(await field.inputValue(), '多行内容\n'.repeat(10))
  await field.fill('')
  assert.equal(await tools.count(), 0)
  assert.equal(await send.isEnabled(), true)
  await page.getByLabel('移除文件 sample.txt').tap()
  assert.equal(await tools.isVisible(), true)
  assert.equal(await send.count(), 0)
})

test('手机表情键盘可连续插入，点发送只产生一条消息，恢复输入区', async t => {
  const page = await fixture(t)
  const outgoing = []
  await page.routeWebSocket('**/ws/chat', socket => {
    socket.send(JSON.stringify({ type: 'ready', data: { userId: 501 } }))
    socket.onMessage(raw => {
      const frame = JSON.parse(raw)
      if (frame.type !== 'message') return
      outgoing.push(frame.data.content)
      socket.send(JSON.stringify({ type: 'message_ack', data: {
        ...frame.data, msgId: 944 + outgoing.length, conversationId: 101, senderId: 501, status: 1, sendTime: new Date().toISOString()
      } }))
    })
  })
  await visit(page, '/chat?conversationId=101', '.chat-window__input textarea')
  const field = page.locator('.chat-window__input textarea')
  await page.getByRole('button', { name: '选择表情' }).tap()
  const picker = page.locator('.chat-window__emoji')
  const smile = picker.getByRole('button', { name: '插入 😀', exact: true }).first()
  await smile.tap()
  assert.equal(await page.getByRole('button', { name: '更多聊天功能' }).count(), 0)
  await page.getByRole('button', { name: '切换到键盘' }).tap()
  assert.equal(await field.evaluate(el => document.activeElement === el && el.selectionStart === el.value.length), true)
  assert.equal(await picker.isVisible(), false)
  await field.fill('你好')
  await page.getByRole('button', { name: '选择表情' }).tap()
  await smile.tap()
  await smile.tap()
  assert.equal(await field.inputValue(), '你好😀😀')
  assert.ok((await picker.boundingBox()).y >= (await field.boundingBox()).y + 40)
  await page.getByRole('button', { name: '发送消息', exact: true }).tap()
  await page.locator('[data-msg-id="945"]').waitFor()
  assert.deepEqual(outgoing, ['你好😀😀'])
  assert.equal(await field.inputValue(), '')
  assert.equal(await picker.isVisible(), false)
  // 云朵网页的工具栏常驻，空草稿下发送键留在原位并禁用。
  const send = page.getByRole('button', { name: '发送消息', exact: true })
  assert.equal(await send.isVisible(), true)
  assert.ok((await send.boundingBox()).height >= 44)
  assert.equal(await send.isDisabled(), true)
  assert.equal(await page.getByRole('group', { name: '聊天工具' }).isVisible(), true)
  await field.tap()
  const ime = await page.context().newCDPSession(page)
  await ime.send('Input.imeSetComposition', { text: '继续输入', selectionStart: 4, selectionEnd: 4 })
  await field.dispatchEvent('keydown', { key: 'Enter', isComposing: true })
  assert.equal(await page.locator('.chat-window__more').count(), 0)
  assert.equal(outgoing.length, 1)
  await page.getByRole('button', { name: '发送消息', exact: true }).tap()
  await page.locator('[data-msg-id="946"]').waitFor()
  assert.equal(await send.isDisabled(), true)
  assert.equal(await field.inputValue(), '')
  assert.equal(await field.evaluate(el => document.activeElement === el), true)
  assert.deepEqual(outgoing, ['你好😀😀', '继续输入'])
})

for (const theme of ['cloud', 'porcelain']) test(`${theme} 手机和桌面论坛正文留白、卡片样式与热帖独立切换`, async t => {
  const page = await fixture(t)
  await page.addInitScript(value => localStorage.setItem('lxq-portal-appearance:v2', JSON.stringify({ theme: value, appearance: 'system' })), theme)
  await visit(page, '/forum', '[data-forum-post="91"]')
  await page.getByRole('button', { name: '热帖', exact: true }).tap()
  await page.waitForURL('**/forum?scope=hot')
  await page.locator('[data-forum-post="91"]').waitFor()
  await page.getByRole('button', { name: '最新', exact: true }).tap()
  await page.waitForURL('**/forum')
  for (const width of [360, 1440]) {
    await page.setViewportSize({ width, height: 820 })
    const row = page.locator('[data-forum-post]').nth(1)
    await row.hover()
    await row.evaluate(el => el.scrollIntoView({ block: 'center' }))
    const style = await row.evaluate(el => {
      const css = getComputedStyle(el)
      return [css.boxShadow, css.borderRadius, parseFloat(css.paddingInlineStart), css.borderLeftWidth]
    })
    assert.ok(style[2] >= 16, JSON.stringify(style))
    if (theme === 'cloud') {
      assert.notEqual(style[0], 'none')
      assert.ok(parseFloat(style[1]) >= 16 && parseFloat(style[3]) >= 1, JSON.stringify(style))
    } else {
      assert.deepEqual(style.slice(0, 2), ['none', '0px'])
      assert.equal(style[3], '0px')
    }
    await screenshot(page, width + '-' + theme + '-feed')
  }
})

test('手机我的按层进入资料，历史返回恢复菜单，直接进入安全页也能回到我的', async t => {
  const page = await fixture(t, { userAgent: 'Android YunmenhuApp/1.0.0' })
  await visit(page, '/me', '.profile-tabs')
  const profile = page.getByRole('button', { name: '个人资料', exact: true })
  await profile.tap()
  await page.locator('.profile-form').waitFor()
  assert.equal(await page.locator('.site-header__bar').isVisible(), false)
  await page.goBack()
  await profile.waitFor()
  await visit(page, '/me?tab=security', '#account-security-title')
  await page.getByRole('button', { name: '返回我的' }).tap()
  await profile.waitFor()
  assert.equal(await page.locator('.profile-form').isVisible(), false)
})

test('手机发帖使用全屏编辑，原生返回需确认放弃未提交内容', async t => {
  const page = await fixture(t)
  await visit(page, '/forum', '[data-forum-post="91"]')
  await page.getByRole('button', { name: '发布新帖' }).tap()
  const field = page.getByLabel('帖子标题')
  await field.fill('草稿不能丢')
  await field.blur()
  const modal = page.getByRole('dialog', { name: '发布新帖' })
  assert.equal((await modal.boundingBox()).width, 360)
  await back(page)
  await page.getByRole('button', { name: '取消', exact: true }).tap()
  assert.equal(await field.inputValue(), '草稿不能丢')
  await modal.getByRole('button', { name: '关闭', exact: true }).tap()
  await page.getByRole('button', { name: '放弃编辑', exact: true }).tap()
  await modal.waitFor({ state: 'hidden' })
  assert.equal(await page.locator(tabs).isVisible(), true)
})

test('App 隐藏浏览器授权、后台和重复下载，手机发起群聊支持返回且恢复焦点', async t => {
  const page = await fixture(t, { userAgent: 'Android YunmenhuApp/1', viewport: { width: 320, height: 568 } })
  await visit(page, '/chat', '[data-conversation-id="101"]')
  const trigger = page.getByRole('button', { name:'快捷操作', exact:true })
  await trigger.tap()
  const actions = page.getByRole('dialog', {name:'快捷操作'})
  assert.equal(await actions.locator('.quick-list button').count(), 6)
  await actions.getByRole('button', { name: '发起群聊', exact: true }).tap()
  const modal = page.getByRole('dialog', { name: '发起群聊' })
  await modal.waitFor()
  assert.ok((await modal.boundingBox()).width <= 320)
  assert.equal(await modal.evaluate(el => getComputedStyle(el).scrollbarWidth), 'none')
  await modal.locator('input[type="search"]').tap()
  await page.keyboard.type('abc')
  await back(page)
  await modal.waitFor({ state: 'hidden' })
  assert.ok(await trigger.evaluate(el => el === document.activeElement))
  assert.equal(await trigger.evaluate(el => getComputedStyle(el).outlineStyle), 'none')
  await page.locator('[data-conversation-id="101"]').tap()
  await page.locator('.chat-window__input textarea').focus()
  assert.equal(await page.locator('.chat-page__permission-banner').count(), 0)
  assert.equal(await page.locator('.site-header a[href="/download"]').count(), 0)
  await back(page)
  await trigger.tap()
  await page.getByRole('button', { name: '打开导航', exact: true }).first().tap()
  const menu = page.locator('#site-more-services')
  await menu.getByText(/关于云门户.*检查更新/).waitFor()
  assert.equal(await menu.locator('a[href="/download"], a[href^="/hr"], a[href^="/admin"]').count(), 0)
  await menu.getByRole('button', { name: '小云悬浮助手' }).tap()
  const panel = page.getByRole('dialog', { name: '小云悬浮助手' })
  await panel.getByRole('button', { name: '历史对话' }).tap()
  await back(page)
  assert.equal(await panel.isVisible(), true)
  await back(page)
  await panel.waitFor({ state: 'hidden' })
})

const sizes = [[320, 568], [360, 640], [390, 844], [412, 915], [430, 932], [768, 1024], [1440, 900]]
const routes = [
  ...portalRoutes.filter(r => !['/moments/701', '/game/ddz', '/game/nms'].includes(r.path)),
  { path: '/forgot-password', ready: '.auth-form', guest: true },
  { path: '/progress', ready: '#progress-input' },
  { path: '/my-resumes', ready: '.resume-card' },
  { path: '/subscribe', ready: '#sub-name' },
  { path: '/download', ready: '.download-page .app-release', guest: true },
  { path: '/game/gomoku/room/43', ready: '.gomoku-board' },
]

const candidate = { id: 61, candidateId: 61, name: '林清', targetPosition: '交互设计师', email: 'qa@example.test',
  phone: '13800000000', education: '本科', updatedAt: '2026-12-01T09:10:00+08:00' }
const game = {
  roomId: 43, roomNo: 'G261218603', status: 'PLAYING', myColor: 1, currentTurn: 1,
  blackPlayerId: 501, whitePlayerId: 701, ownerId: 501, blackNickName: '小满', whiteNickName: '林清',
  board: Array.from({ length: 15 }, (_, y) => Array.from({ length: 15 }, (_, x) =>
    y === 7 && x === 7 ? 1 : y === 6 && x === 7 ? 2 : 0)), moveCount: 2, boardSize: 15,
}

async function examples(page) {
  await page.route('**/screen-api/api/game/rooms/43', r => r.fulfill({ json: { code: 200, data: game } }))
  await page.route('**/screen-api/resume/api/candidates/mine', r => r.fulfill({
    json: r.request().method() === 'GET' ? [candidate] : { candidateId: 61, flowId: 'S61001' }
  }))
  await page.route('**/downloads/latest.json', r => r.fulfill({ json: {
    versionName: '1.0.0', versionCode: 1, minSdk: 24, minAndroid: 'Android 7.0', minWebView: 113,
    publishedAt: '2026-12-01T09:00:00Z', size: 1234567, sha256: '1'.repeat(64),
    apkUrl: 'https://example.com/downloads/yunmenhu-android-v1.0.0-1.apk', changelog: ['隔离测试示例'],
  } }))
  await page.route('**/downloads/*.apk', r => r.fulfill({ status: 200, headers: {
    'content-type': 'application/vnd.android.package-archive', 'content-length': '1234567',
  } }))
}

async function dimensions(page, width, height) {
  await page.setViewportSize({ width, height })
  return page.evaluate(async () => {
    await new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve)))
    // 跨断点时间距、圆角等会从旧值过渡，等过渡结束再测量
    await Promise.allSettled(document.getAnimations()
      .filter(animation => animation instanceof CSSTransition && animation.playState === 'running')
      .map(animation => animation.finished))
    const root = document.documentElement
    const header = document.querySelector('.site-header__inner, .cloud-auth__nav')
    const sections = [...header.children].map(el => el.getBoundingClientRect())
    const clipped = sections.some((box, i) => box.left < -1 || box.right > innerWidth + 1 ||
      (i && box.left < sections[i - 1].right - 1))
    const hit = el => {
      if (!el) return true
      const b = el.getBoundingClientRect()
      return b.height >= 44 && b.width >= 44 && el.contains(document.elementFromPoint(b.x + b.width / 2, b.y + b.height / 2))
    }
    return { overflow: root.scrollWidth - root.clientWidth, clipped,
      hit: [...document.querySelectorAll('.site-header__dock a, .site-header .download-entry')].every(hit),
      tabs: document.querySelectorAll('.site-header__dock a').length,
      inputSizes: [...document.querySelectorAll('#portal-main input:not([type=file],[type=checkbox],[type=radio]), #portal-main textarea')]
        .filter(input => input.getClientRects().length).map(el => parseFloat(getComputedStyle(el).fontSize)) }
  })
}

test('矩阵逐页验证业务内容、七种视口、底栏、导航命中和页面宽度', async t => {
  const reports = []
  const issues = []
  for (const guest of [false, true]) {
    const page = await fixture(t, { guest })
    await examples(page)
    page.on('pageerror', e => issues.push([new URL(page.url()).pathname, e.message]))
    page.on('console', msg => { if (msg.type() === 'error') issues.push([new URL(page.url()).pathname, msg.text().slice(0, 160)]) })
    for (const { path, ready } of routes.filter(route => Boolean(route.guest) === guest)) {
      await page.setViewportSize(phone)
      await visit(page, path, path === '/me' ? '.profile-tabs' : ready)
      if (path === '/me') {
        await page.getByRole('button', { name: '个人资料', exact: true }).tap()
        await page.locator(ready).waitFor()
        await page.getByRole('button', { name: '返回我的' }).tap()
        await page.locator('.profile-tabs').waitFor()
      }
      assert.equal(new URL(page.url()).pathname, path)
      if (path === '/job/41') await page.locator('.job-detail__apply #apply-file').waitFor({ state: 'attached' })
      for (const [width, height] of sizes) {
        const metrics = await dimensions(page, width, height)
        const dock = width < 768 && !['/assistant', '/login', '/register', '/forgot-password', '/game/gomoku/room/43'].includes(path)
        const row = { path, width, height, ...metrics }
        reports.push(row)
        if (metrics.overflow > 0 || metrics.clipped || !metrics.hit || metrics.tabs !== (dock ? 5 : 0) ||
          (width < 768 && metrics.inputSizes.some(s => s < 16))) issues.push(row)
        if ([320, 360, 1440].includes(width)) await screenshot(page, width + '-' + (path.slice(1).replaceAll('/', '-') || 'home'))
      }
      if (path === '/chat') {
        await page.setViewportSize(phone)
        await page.locator('[data-conversation-id="101"]').tap()
        await page.getByLabel('消息内容', { exact: true }).fill('你好')
        await page.getByLabel('发送消息', { exact: true }).waitFor()
        await screenshot(page, '360-chat-open')
      }
      if (path === '/game/gomoku/room/43') {
        const metrics = await dimensions(page, 640, 360)
        assert.ok(metrics.overflow <= 0)
        await screenshot(page, '640-game-landscape')
      }
    }
    await page.close()
  }
  if (output) await writeFile(join(output, 'matrix.json'), JSON.stringify({ reports, issues }, null, 2))
  t.diagnostic(reports.length + ' 个视口与路由组合')
  assert.deepEqual(issues, [])
})

test('关键页面使用四种主题和两种明暗偏好，科技主题遵循固定深色约定', async t => {
  const results = []
  const keyPages = ['/', '/login', '/chat', '/assistant', '/download', '/game/gomoku/room/43']
  for (const guest of [true, false]) {
    const page = await fixture(t, { guest })
    await examples(page)
    for (const theme of ['cloud', 'porcelain', 'ink', 'tech']) {
      for (const appearance of ['light', 'dark']) {
        const pref = { theme, appearance }
        if (page.url() === 'about:blank') await visit(page, '/', '#home-title')
        await page.evaluate(value => localStorage.setItem('lxq-portal-appearance:v2', JSON.stringify(value)), pref)
        for (const { path, ready } of routes.filter(r => Boolean(r.guest) === guest && keyPages.includes(r.path))) {
          await visit(page, path, ready)
          const resolved = await page.evaluate(() => {
            const html = document.documentElement
            return [html.dataset.portalTheme || 'ink', html.dataset.appearance, html.dataset.resolvedAppearance]
          })
          assert.deepEqual(resolved, [theme, appearance, theme === 'tech' ? 'dark' : appearance])
          const metrics = await dimensions(page, phone.width, phone.height)
          assert.ok(metrics.overflow <= 0 && !metrics.clipped && metrics.hit, path + JSON.stringify(pref))
          results.push({ path, ...pref, resolved: resolved[2] })
          await screenshot(page, 'theme-' + theme + '-' + appearance + '-' + (path.slice(1).replaceAll('/', '-') || 'home'))
        }
      }
    }
    await page.close()
  }
  if (output) await writeFile(join(output, 'themes.json'), JSON.stringify(results, null, 2))
  assert.equal(results.length, keyPages.length * 4 * 2)
})

test('桌面和手机直达及从门户进入管理端、工作台，顶栏菜单可用且还原 viewport', async t => {
  for (const viewport of [phone, { width: 1440, height: 900 }]) {
    const page = await fixture(t, { viewport })
    await installAdminMotionFixtures(page.context())
    for (const [path, ready] of [['/hr', '.workbench'], ['/admin', adminRoutes[0].ready]]) {
      for (const direct of [true, false]) {
        if (direct) await visit(page, path, ready)
        else {
          await visit(page, '/', '#home-title')
          assert.match(await page.locator('meta[name=viewport]').getAttribute('content'), /viewport-fit=cover/)
          await page.locator('.site-footer a[href="' + path + '"]').click()
          await page.locator(ready).first().waitFor()
        }
        assert.equal(await page.locator('.portal-shell, .site-header, .download-entry, a[href="/download"]').count(), 0)
        assert.doesNotMatch(await page.locator('meta[name=viewport]').getAttribute('content'), /viewport-fit/)
        assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= document.documentElement.clientWidth))
        const name = viewport.width + '-' + path.slice(1)
        await screenshot(page, name + (direct ? '' : '-from-home'))
        if (path === '/hr') {
          await page.locator('.hr-layout__switcher-btn').click()
          await page.locator('#hr-workspaces').waitFor()
          await page.keyboard.press('Escape')
        } else {
          await page.locator('.navbar').waitFor()
          const rail = page.getByRole('navigation', { name: '后台分区' })
          await rail.getByRole('button', { name: '系统管理', exact: true }).press('Enter')
          const directory = page.getByRole('navigation', { name: '系统管理栏目' })
          await directory.getByRole('link', { name: '用户管理', exact: true }).waitFor()
          if (viewport.width < 768) await page.keyboard.press('Escape')
          else await page.getByRole('button', { name: '收起侧边导航' }).click()
          await directory.waitFor({ state: 'hidden' })
          await page.getByRole('button', { name: '账号菜单', exact: true }).click()
          await page.getByRole('menuitem', { name: '布局设置', exact: true }).click()
          await page.getByRole('dialog', { name: '布局设置' }).waitFor()
          await page.keyboard.press('Escape')
        }
      }
    }
    const guest = await fixture(t, { viewport, guest: true })
    for (const [path, ready] of [['/hr', '.hr-login'], ['/admin', '#login-username']]) {
      await visit(guest, path, ready)
      assert.equal(await guest.locator('.download-entry, a[href="/download"]').count(), 0)
      await screenshot(guest, viewport.width + '-' + path.slice(1) + '-guest')
    }
  }
})

test('筛选机会、校验、选择 PDF、投递、进度与简历分享面板贯通', async t => {
  const page = await fixture(t)
  await examples(page)
  await page.route('**/screen-api/resume/api/flow/S61001', r => r.fulfill({ json: {
    flow: { id: 'S61001', status: 'FINISHED_PASSED' }, candidate, nodes: [], scores: [], questions: [], hasResume: true
  } }))
  await page.route('**/screen-api/resume/api/flow/S61001/events', r => r.fulfill({ contentType: 'text/event-stream', body: ': ready\n\n' }))
  await visit(page, '/jobs', '[data-job-id="41"]')
  const search = page.getByLabel('搜索职位或技能关键词')
  await search.fill('交互设计师')
  await search.blur()
  await page.locator('[data-job-id="41"]').tap()
  await page.getByRole('button', { name: '立即投递' }).tap()
  const submit = page.locator('.apply-form [type=submit]')
  await submit.tap()
  await page.getByText('请上传简历附件', { exact: true }).waitFor()
  await page.locator('#apply-name').fill(candidate.name)
  await page.locator('#apply-phone').fill(candidate.phone)
  await page.locator('#apply-email').fill(candidate.email)
  await page.locator('#apply-file').setInputFiles({ name: 'resume.pdf', mimeType: 'application/pdf', buffer: Buffer.from('%PDF-1.4\n%%EOF') })
  await page.locator('#apply-email').blur()
  await submit.tap()
  await page.getByRole('dialog').getByRole('button', { name: '确认投递' }).tap()
  await page.locator('.apply-success').waitFor()
  await page.getByRole('button', { name: '立即查看进度' }).tap()
  await page.locator('.screening-flow__title').waitFor()
  await visit(page, '/progress', '#progress-input')
  await page.locator('#progress-input').fill('S61001')
  await page.getByRole('button', { name: '查询进度' }).tap()
  await page.locator('.screening-flow__title').waitFor()
  await visit(page, '/my-resumes', '.resume-card')
  await page.getByRole('button', { name: '分享', exact: true }).tap()
  await page.locator('#resume-share-form').waitFor()
  const sheet = page.locator('.app-modal__dialog[open] .app-modal__sheet')
  const bounds = await sheet.boundingBox()
  assert.ok(bounds.height <= phone.height * 0.9 && bounds.y >= 0)
  await back(page)
  await sheet.waitFor({ state: 'hidden' })
  await visit(page, '/subscribe', '#sub-name')
  const subscriber = page.locator('#sub-name')
  await subscriber.focus()
  await page.setViewportSize({ width: 360, height: 320 })
  await page.locator(tabs).waitFor({ state: 'hidden' })
  await page.waitForFunction(() => visualViewport.height < 400)
  await page.setViewportSize(phone)
  await page.locator(tabs).waitFor()
  assert.ok(await subscriber.evaluate(el => el === document.activeElement))
  await page.getByRole('button', { name: '订阅天气邮件' }).tap()
  assert.ok(await page.locator('.subscribe__error').count() > 0)
})

test('打开菜单和历史抽屉后原生返回只关闭最上层，AI 键盘收缩时发送可达', async t => {
  const page = await fixture(t)
  await visit(page, '/', '#home-title')
  const more = page.getByRole('button', { name: '更多服务', exact: true })
  await more.tap()
  await page.locator('#site-more-services').waitFor()
  await screenshot(page, '360-more')
  await back(page)
  await page.locator('#site-more-services').waitFor({ state: 'hidden' })
  assert.equal(await more.evaluate(el => document.activeElement === el), true)
  await visit(page, '/assistant', '.assistant-page__workspace textarea')
  await page.getByLabel('打开会话列表').tap()
  await page.locator('#assistant-session-drawer[open]').waitFor()
  await back(page)
  await page.locator('#assistant-session-drawer[open]').waitFor({ state: 'hidden' })
  const field = page.locator('.assistant-page__workspace textarea')
  await field.fill('汇总本周事项')
  await page.setViewportSize({ width: 360, height: 320 })
  const send = page.getByRole('button', { name: '发送消息' })
  await send.click({ trial: true })
  const box = await send.boundingBox()
  assert.ok(box.y >= 0 && box.y + box.height <= 320)
  await page.setViewportSize(phone)
  assert.equal(await field.inputValue(), '汇总本周事项')
})

test('启用音乐后登录、注册和找回密码页不显示悬浮播放器，返回首页恢复', async t => {
  const page = await fixture(t, { guest: true, userAgent: 'Android YunmenhuApp/1.4.0' })
  await page.route('**/api/music/public/config', route => route.fulfill({
    json: { code: 200, data: { enabled: true, playlists: [] } }
  }))
  await visit(page, '/', '#home-title')
  const player = page.locator('kite-player.site-music-player, .site-music-dock')
  await player.waitFor({ state: 'attached' })
  await page.locator(`${tabs} a[href="/game"]`).tap()
  await page.locator('#login-password').waitFor()
  assert.equal(await player.count(), 0)
  for (const path of ['/register', '/login', '/forgot-password']) {
    await page.locator(`main a[href^="${path}"]`).first().tap()
    await page.waitForURL(url => url.pathname === path)
    await player.waitFor({ state: 'detached' })
  }
  await page.locator('.site-header__brand[href="/"]').tap()
  await page.locator('#home-title').waitFor()
  await player.waitFor({ state: 'attached' })
})

test('迷你播放器避开导航，展开时隐藏导航，原生返回先收起面板', async t => {
  const page = await fixture(t, { guest: true })
  const ok = data => route => route.fulfill({ json: { code: 200, data } })
  await page.route('**/api/music/public/config', ok({ enabled: true, playlists: ['11'] }))
  await page.route('**/api/music/public/playlists/11', ok({ id: '11', name: '雨天书房', tracks: [{
    id: '1', title: '雨后', artists: [{ id: '10', name: '测试音乐人' }], durationMs: 20000, access: 'free', playable: true,
    album: { id: '20', name: '春日纪行', cover: '/statics/motion-fixture-cover.svg' }, lyrics: ''
  }] }))
  await visit(page, '/', '#home-title')
  const host = page.locator('kite-player.site-music-player')
  const disc = host.locator('.bar .disc')
  await disc.tap()
  const bar = host.locator('.kp[data-mode="bar"] .bar')
  await bar.waitFor()
  const rect = await bar.boundingBox()
  assert.ok(rect.y + rect.height <= (await page.locator(tabs).boundingBox()).y)
  await disc.tap()
  await host.locator('.kp[data-mode="open"]').waitFor({ state: 'attached' })
  await page.locator(tabs).waitFor({ state: 'hidden' })
  await back(page)
  await page.locator(tabs).waitFor()
})

test('窄桌面导航与下载互不挤压，末项可见且可操作', async t => {
  for (const guest of [true, false]) {
    const page = await fixture(t, { guest, viewport: { width: 1440, height: 900 } })
    if (!guest) await page.route('**/api/im/unread/count', route => route.fulfill({ json: {
      code: 200, data: { total: 132, conversations: {}, groups: {} }
    } }))
    await visit(page, '/', '#home-title')
    if (!guest) await page.locator('.cloud-nav__count').waitFor()
    const icons = page.locator('.cloud-home .services .cloud-glyph, .cloud-nav .cloud-glyph')
    assert.ok(await icons.count() >= 8)
    await icons.evaluateAll(items => Promise.all(items.map(img => img.decode())))
    const errors = []
    for (const width of [1440, 1280, 1250, 1200, 1180, 1080, 1051, 1024, 980, 979, 855, 768, 430, 360, 320]) {
      const metrics = await dimensions(page, width, 740)
      if (width >= 768) {
        const clear = await page.evaluate(() => {
          const search = document.querySelector('.yun-note-trigger')
          const label = search.querySelector('span')
          const actions = document.querySelector('.site-header__actions')
          return search.getBoundingClientRect().right <= actions.getBoundingClientRect().left &&
            label.scrollWidth <= label.clientWidth
        })
        if (!clear) errors.push({ width, guest, control: 'search' })
      }
      if (metrics.clipped || !metrics.hit || metrics.overflow > 0) errors.push({ width, ...metrics })
    }
    const last = page.locator('.site-footer a:visible').last()
    await page.evaluate(() => window.scrollTo({ top: document.body.scrollHeight, behavior: 'instant' }))
    await last.click({ trial: true })
    const box = await last.boundingBox()
    assert.ok(box.y + box.height <= 740 - 66)
    assert.deepEqual(errors, [])
  }
})

test('牛马杀横竖屏手牌可触控且没有底栏遮挡', async t => {
  const page = await fixture(t)
  const data = {
    roomId: 45, roomNo: '45', ownerId: 501, status: 'PLAYING', mySeat: 0, playerMode: 4, phase: 'PLAY', myTurn: true,
    round: 1, myHp: 4, prompt: { kind: 'PLAY' },
    seats: ['林清', '竹影', '小满', '西风'].map((nickName, seatNo) => ({
      seatNo, userId: 501 + seatNo, nickName, owner: seatNo === 0, alive: true,
    })),
    myHand: Array.from({ length: 9 }, (_, n) => ({ uid: 10 + n, name: '借刀杀人', type: 'INSTANT', suit: 'SPADE', rank: n + 1 })),
  }
  await page.route('**/screen-api/api/game/nms/rooms/45', r => r.fulfill({ json: { code: 200, data } }))
  await visit(page, '/game/nms/room/45', '.nms-room__hand .nms-cards__card')
  for (const [width, height] of [[320,568], [640,360], [844,390]]) {
    const metrics = await dimensions(page, width, height)
    assert.ok(metrics.overflow <= 0 && !metrics.tabs, JSON.stringify(metrics))
    await page.locator('.nms-room__hand .nms-cards__card').last().tap()
    const selected = page.locator('.nms-room__hand .is-selected')
    if (await selected.count()) {
      const hand = await page.locator('.nms-room__hand').boundingBox()
      assert.ok((await selected.boundingBox()).y >= hand.y)
      assert.ok(await selected.locator('.nms-cards__name').evaluate(el => el.scrollWidth <= el.clientWidth))
    }
    await page.getByRole('button', { name: '聊天', exact: true }).tap()
    const send = page.locator('.nms-room__chat-form button')
    const button = await send.boundingBox()
    const panel = await page.locator('.nms-room__chat').boundingBox()
    assert.ok(button.y + button.height <= panel.y + panel.height, '聊天按钮被裁切 ' + width)
    assert.ok(button.width >= 44 && button.height >= 44)
    await screenshot(page, width + '-nms')
    await page.getByRole('button', { name: '关闭侧栏' }).tap()
  }
})

async function interruptibleSocket(page, channel) {
  const sockets = []
  await page.routeWebSocket('**/ws/' + channel, socket => {
    sockets.push(socket)
    socket.send(JSON.stringify({ type: 'ready', data: { userId: 501 } }))
    socket.onMessage(raw => {
      if (JSON.parse(raw).type === 'heartbeat') socket.send(JSON.stringify({ type: 'heartbeat_ack', data: {} }))
    })
  })
  return sockets
}

test('手机五子棋断线重连后读取服务端最新手数，不重复连接', async t => {
  const page = await fixture(t)
  const sockets = await interruptibleSocket(page, 'game')
  await page.route('**/screen-api/api/game/rooms/43', route => {
    const position = structuredClone(game)
    if (sockets.length > 1) {
      position.board[8][7] = 1
      position.moveCount = 3
      position.currentTurn = 2
    }
    return route.fulfill({ json: { code: 200, data: position } })
  })
  await visit(page, '/game/gomoku/room/43', '.gomoku-board')
  const moves = page.locator('.game-room__meta b')
  assert.equal(await moves.textContent(), '2')
  await sockets[0].close({ code: 1012 })
  await moves.filter({ hasText: '3' }).waitFor({ state: 'attached' })
  assert.equal(sockets.length, 2)
  assert.ok(await page.locator('.gomoku-board').isVisible())
})

test('手机聊天断线期间补回消息，实时重复推送不复制内容或覆盖草稿', async t => {
  const page = await fixture(t)
  const sockets = await interruptibleSocket(page, 'chat')
  const message = id => ({
    msgId: id, conversationId: 101, senderId: 701, receiverId: 501, msgType: 1, status: 1,
    content: '网络测试记录' + id, sendTime: '2026-12-01T09:10:0' + id + '+08:00'
  })
  await page.route('**/api/im/messages?*', route => route.fulfill({ json: {
    code: 200, data: { records: sockets.length === 1 ? [message(1)] : [message(1), message(2)], hasMore: false }
  } }))
  await visit(page, '/chat?conversationId=101', '.message-row')
  const input = page.locator('.chat-window__input textarea')
  await input.fill('未发送的草稿')
  await sockets[0].close({ code: 1012 })
  const rows = page.locator('.message-row')
  await rows.filter({ hasText: '网络测试记录2' }).waitFor()
  assert.equal(sockets.length, 2)
  for (const id of [2, 3]) sockets[1].send(JSON.stringify({ type: 'message', data: message(id) }))
  await rows.filter({ hasText: '网络测试记录3' }).waitFor()
  assert.equal(await rows.count(), 3)
  assert.equal(await input.inputValue(), '未发送的草稿')
})

test('手机长消息与展开的九宫格不撑开聊天记录，操作按钮完整可点', async t => {
  const page = await fixture(t)
  const records = Array.from({ length: 10 }, (_, i) => ({ msgId: i + 1, conversationId: 101,
    senderId: 701, receiverId: 501, status: 1, sendTime: `2026-12-01T09:10:0${i}+08:00`,
    msgType: i ? 2 : 1, content: i ? JSON.stringify({ url: '/statics/motion-fixture-cover.svg',
      batch: 'gallery', n: 9, i: i - 1 }) : '长消息' + 'a'.repeat(500) } ))
  await page.route('**/api/im/messages**', r => r.fulfill({ json: { code: 200, data: { records, hasMore: false } } }))
  await visit(page, '/chat', '[data-conversation-id="101"]')
  await page.locator('[data-conversation-id="101"]').tap()
  await page.locator('.imgstack__toggle').tap()
  await page.locator('.imgstack__grid').waitFor()
  for (const width of [320, 360, 393, 420]) {
    await page.setViewportSize({ width, height: 780 })
    const metrics = await page.locator('.chat-window__messages').evaluate(list => ({
      overflow: list.scrollWidth - list.clientWidth,
      right: list.querySelector('.imgstack__toggle').getBoundingClientRect().right
    }))
    assert.ok(metrics.overflow <= 0 && metrics.right <= width, JSON.stringify({ width, ...metrics }))
  }
})

async function openChatAlbum(page) {
  const frames = []
  const media = []
  const uploads = []
  await page.routeWebSocket('**/ws/chat', socket => {
    socket.send(JSON.stringify({ type: 'ready', data: { userId: 501 } }))
    socket.onMessage(raw => {
      const { type, data } = JSON.parse(raw)
      if (type !== 'message') return
      frames.push(data.msgType)
      media.push(JSON.parse(data.content))
      socket.send(JSON.stringify({ type: 'message_ack', data: { ...data, msgId: 500 + frames.length,
        conversationId: 101, senderId: 501, status: 0, sendTime: new Date().toISOString() } }))
    })
  })
  await page.route('**/file/upload', r => {
    const name = /filename="([^"]+)"/.exec(r.request().postData())?.[1]
    uploads.push(name)
    return r.fulfill({ json: { code: 200, data: { url: `/file/statics/test/${name}` } } })
  })
  await visit(page, '/chat', '[data-conversation-id="101"]')
  await page.locator('[data-conversation-id="101"]').tap()
  await page.getByLabel('消息内容', { exact: true }).waitFor()
  const more = page.getByRole('button', { name: '更多聊天功能' })
  if (await more.isVisible()) await more.tap()
  const [picker] = await Promise.all([page.waitForEvent('filechooser'), page.getByRole('button', { name: '相册，选择图片和视频' }).tap()])
  assert.ok(picker.isMultiple())
  const photo = { name: 'one.png', mimeType: 'image/png', buffer: Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==', 'base64') }
  const video = { name: 'two.mp4', mimeType: 'video/mp4', buffer: Buffer.from('fixture') }
  const files = [photo, video, { ...photo, name: 'three.png' }]
  await picker.setFiles(files)
  const album = page.getByRole('dialog', { name: '选择照片和视频' })
  return { album, frames, media, uploads, files }
}

test('手机相册混选，取消再选更新编号，确认后按顺序发出图片和视频', async t => {
  const page = await fixture(t)
  const { album, frames, media, uploads } = await openChatAlbum(page)
  await album.getByLabel('选择第 1 项').tap()
  assert.equal(await album.getByLabel('发送后合并展示').isChecked(), false)
  assert.equal(await album.getByLabel('选择第 2 项').innerText(), '1')
  await album.getByLabel('选择第 1 项').tap()
  await album.getByLabel('预览第 3 项').tap()
  await album.getByAltText('照片预览').waitFor()
  await back(page)
  assert.equal(await album.getByRole('checkbox', { name: '原图' }).count(), 0)
  const merge = album.getByLabel('发送后合并展示')
  assert.equal(await merge.isChecked(), false)
  await merge.check()
  assert.match(await album.locator('footer').innerText(), /原文件\(147 B\)/)
  await screenshot(page, 'chat-album')
  assert.deepEqual(uploads, [])
  await album.getByRole('button', { name: '发送 (3)' }).tap()
  await album.waitFor({ state: 'hidden' })
  for (let i = 0; i < 80 && frames.length < 3; i++) await new Promise(resolve => setTimeout(resolve, 100))
  assert.deepEqual(uploads, ['two.mp4', 'three.png', 'one.png'])
  assert.deepEqual(frames, [6, 2, 2])
  const id = media[0].batch
  assert.ok(id)
  assert.deepEqual(media.map(({ batch, i, n }) => [batch, i, n]), [[id, 0, 3], [id, 1, 3], [id, 2, 3]])
  await page.getByRole('group', { name: /合并媒体，共 3 项/ }).waitFor()
  await page.locator('.imgstack__toggle').tap()
  await page.locator('.imgstack__cell').first().tap()
  await page.locator('dialog.image-lightbox.is-video video').waitFor({ state: 'attached' })
  assert.equal(await page.locator('dialog.image-lightbox.is-video .tools').isVisible(), true)
  assert.equal(await page.locator('.message-lightbox__collect').count(), 0)
  await page.locator('.image-lightbox__nav.is-next').tap()
  await page.locator('dialog.image-lightbox .chat-original').waitFor()
})

test('安卓相册旧版多选补充确认，新版按原生选项直接发送，视频不拆散照片组', async t => {
  const page = await fixture(t, { userAgent: 'Android YunmenhuApp/1.4.0' })
  await page.addInitScript(() => {
    window.Yunmenhu = {
      postMessage(raw) {
        const { id, type } = JSON.parse(raw)
        const reply = { id, type, ok: true, protocol: 1, capabilities: ['ready', 'chatAlbum'] }
        if (type === 'albumResult') Object.assign(reply, { original: true, merge: window.mergeChoice, byType: window.byType })
        queueMicrotask(() => this.onmessage({ data: JSON.stringify(reply) }))
      }
    }
  })
  const { album, frames, media, uploads, files } = await openChatAlbum(page)
  await album.waitFor()
  assert.match(await album.locator('footer').innerText(), /原文件\(147 B\)/)
  assert.deepEqual(uploads, [])
  await album.getByLabel('发送后合并展示').uncheck()
  await album.getByRole('button', { name: '发送 (3)' }).tap()
  async function waitForFrames(count) {
    for (let i = 0; i < 80 && frames.length < count; i++) await new Promise(resolve => setTimeout(resolve, 100))
    assert.equal(frames.length, count)
  }
  await waitForFrames(3)
  assert.deepEqual(frames, [2, 6, 2])
  const picker = page.locator('input[accept="image/*,video/*"]')
  for (const merge of [true, false]) {
    await page.evaluate(value => { window.mergeChoice = value }, merge)
    await picker.setInputFiles(files)
    await waitForFrames(merge ? 6 : 9)
    assert.ok(!await album.isVisible())
  }
  assert.deepEqual(frames, [2, 6, 2, 2, 6, 2, 2, 6, 2])
  assert.deepEqual(media.map(p => !!p.batch), [false, false, false, true, true, true, false, false, false])
  assert.equal(new Set(media.slice(3, 6).map(p => p.batch)).size, 1)
  const videos = [files[1], { ...files[1], name: 'four.mp4' }]
  await page.evaluate(() => { window.mergeChoice = true })
  await picker.setInputFiles(videos)
  await waitForFrames(11)
  await picker.setInputFiles([files[0], files[2]])
  await waitForFrames(13)
  await page.evaluate(() => { window.byType = true })
  await picker.setInputFiles([...files, videos[1]])
  await waitForFrames(17)
  assert.deepEqual(frames.slice(9), [6, 6, 2, 2, 2, 2, 6, 6])
  for (const i of [9, 11, 13, 15]) {
    assert.ok(media[i].batch)
    assert.equal(media[i].batch, media[i + 1].batch)
    assert.deepEqual(media.slice(i, i + 2).map(item => [item.i, item.n]), [[0, 2], [1, 2]])
  }
  assert.equal(new Set(media.slice(9).map(item => item.batch)).size, 4)
})
