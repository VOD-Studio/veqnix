import assert from 'node:assert/strict'
import test from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'
import { installPortalMotionFixtures } from './motion-regression-portal.mjs'

async function fixture(t, capabilities = ['oauth', 'cookiesChanged'], missFirstHello = false) {
  const { browser, server, baseUrl } = await startBrowserTestServer('app-login')
  t.after(async () => { await browser.close(); await server.close() })
  const context = await browser.newContext({ userAgent: capabilities ? 'Android YunmenhuApp/1.0' : 'Browser',
    viewport: { width: 360, height: 640 }, reducedMotion: 'reduce' })
  await installPortalMotionFixtures(context, { baseUrl, guest: true })
  await context.addInitScript(({ features, missFirstHello }) => {
    window.operations = []
    if (!features) return
    window.Yunmenhu = {
      postMessage(raw) {
        const data = JSON.parse(raw)
        operations.push({ type: data.type, keys: Object.keys(data).sort(), ...(data.type === 'qqShare' ? { inviteeId: data.inviteeId } : {}) })
        if (missFirstHello && data.type === 'hello') {
          missFirstHello = false
          return
        }
        const response = { id: data.id, type: data.type, ok: true, protocol: 1, capabilities: features }
        if (data.type === 'qqShare') response.status = 'sent'
        if (data.type === 'oauthStart') response.challenge = 'E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM'
        queueMicrotask(() => this.onmessage({ data: JSON.stringify(response) }))
      }
    }
  }, { features: capabilities, missFirstHello })
  const page = await context.newPage()
  const cookie = async () => (await context.cookies()).find(item => item.name === 'Admin-Token')
  return { page, context, baseUrl, cookie }
}

test('冷启动首次握手未响应时自动恢复，授权操作仅执行一次', async t => {
  const { context, page, baseUrl } = await fixture(t, ['ready', 'oauth'], true)
  await context.route('**/screen-api/auth/social/**', route => {
    const data = route.request().url().endsWith('/providers')
      ? [{ id: 'qq', name: 'QQ', available: true }] : { transaction: 'c'.repeat(64) }
    return route.fulfill({ json: { code: 200, data } })
  })
  await page.goto(baseUrl + '/login')
  await page.getByRole('button', { name: 'QQ 网页登录' }).click()
  await page.waitForFunction(() => operations.some(m => m.type === 'oauthOpen'))
  const calls = await page.evaluate(() => operations.map(m => m.type))
  for (const type of ['hello', 'ready', 'oauthStart', 'oauthOpen']) {
    assert.equal(calls.filter(name => name === type).length, type === 'hello' ? 2 : 1, type)
  }
})

test('App password login uses the server minute lifetime, flushes only a signal and sends authenticated logout', { timeout: 90000 }, async t => {
  const { page, context, baseUrl, cookie } = await fixture(t)
  let authenticated = false
  await context.route('**/screen-api/auth/login', route => route.fulfill({ json: {
    code: 200, data: { access_token: 'fixture-local', expires_in: 17 }
  } }))
  await context.route('**/screen-api/auth/logout', route => {
    authenticated = Boolean(route.request().headers().authorization)
    return route.fulfill({ json: { code: 200 } })
  })
  await page.goto(baseUrl + '/login?redirect=/me')
  await page.fill('#login-username', 'isolated')
  await page.fill('#login-password', 'fixture-only')
  await page.locator('.login-form__submit').click()
  await page.waitForURL(url => url.pathname === '/me')
  const current = await cookie()
  assert.ok(Math.abs(current.expires - Date.now() / 1000 - 1020) < 30)
  assert.equal(current.sameSite, 'Lax')
  assert.equal(current.secure, true)
  assert.equal(current.path, '/')
  assert.deepEqual(await page.evaluate(() => operations.find(m => m.type === 'cookiesChanged')?.keys), ['id', 'type'])
  await page.reload()
  await page.locator('[data-profile-tab="profile"]').click()
  await page.locator('.profile-page .profile-form').waitFor()
  await page.getByRole('button', { name: '返回我的' }).click()
  await page.getByRole('button', { name: '退出登录', exact: true }).filter({ visible: true }).first().click()
  await page.locator('dialog[open] .app-modal__sheet').evaluate(el => Promise.all(el.getAnimations().map(a => a.finished)))
  if (process.env.PORTAL_SHOTS) await page.screenshot({ path: process.env.PORTAL_SHOTS + '/logout.png' })
  const sheet = await page.locator('dialog[open] .app-modal__sheet').boundingBox()
  assert.ok(Math.abs(sheet.y + sheet.height - 640) <= 1, JSON.stringify(sheet))
  const actions = await page.locator('dialog[open] .app-modal__footer button').evaluateAll(list => list.map(b => [b.offsetWidth, b.offsetHeight]))
  assert.equal(actions[0][0], actions[1][0])
  assert.ok(actions[0][1] >= 46)
    await page.getByRole('button', { name: '退出', exact: true }).click()
  await page.waitForURL(url => url.pathname === '/login')
  assert.ok(authenticated)
  assert.ok(!await cookie())
})

test('App Link browser fallback drops all callback parameters and never offers to exchange', { timeout: 90000 }, async t => {
  const { page, baseUrl } = await fixture(t, null)
  await page.goto(baseUrl + '/app/oauth/callback?stale=1#code=stub&transaction=stub')
  assert.ok(!new URL(page.url()).hash && !new URL(page.url()).search)
  await page.getByRole('heading', { name: '请返回云门户' }).waitFor()
  assert.equal(await page.locator('a, form, iframe').count(), 0)
})

test('Old app cannot start embedded authorization, normal web keeps its provider link and session cookie', { timeout: 90000 }, async t => {
  for (const capabilities of [[], null]) {
    const { page, context, baseUrl, cookie } = await fixture(t, capabilities)
    await context.route('**/screen-api/auth/social/providers', route => route.fulfill({ json: {
      code: 200, data: [{ id: 'google', name: 'Google', available: true }]
    } }))
    await page.goto(baseUrl + '/login')
    if (capabilities) {
      await page.getByRole('button', { name: 'Google 登录' }).click()
      await page.getByText(/请升级云门户/).waitFor()
      assert.equal(await page.getByRole('link', { name: 'Google 登录' }).count(), 0)
    } else {
      assert.ok((await page.getByRole('link', { name: 'Google 登录' }).getAttribute('href')).startsWith('/screen-api/auth/social/google/start'))
    }
    await page.fill('#login-username', 'fixture')
    await page.fill('#login-password', 'fixture')
    await page.locator('.login-form__submit').click()
    await page.waitForURL(url => url.pathname === '/')
    assert.equal((await cookie()).expires, -1)
    await context.close()
  }
})

test('App cancel ignores a late callback and allows another browser attempt', { timeout: 90000 }, async t => {
  const { page, context, baseUrl, cookie } = await fixture(t)
  let exchanges = 0
  await context.route('**/screen-api/auth/social/**', route => {
    const path = new URL(route.request().url()).pathname
    if (path.endsWith('/exchange')) exchanges++
    const data = path.endsWith('/providers') ? [{ id: 'qq', name: 'QQ', available: true }] : { transaction: 'a'.repeat(64) }
    return route.fulfill({ json: { code: 200, data } })
  })
  await page.goto(baseUrl + '/login')
  const option = page.getByRole('button', { name: 'QQ 网页登录' })
  await option.click()
  await page.waitForFunction(() => operations.some(m => m.type === 'oauthOpen'))
  await page.getByRole('button', { name: '取消授权' }).click()
  await page.waitForFunction(() => operations.some(m => m.type === 'oauthCancel'))
  await page.evaluate(() => Yunmenhu.onmessage({ data: JSON.stringify({
    type: 'oauthCallback', transaction: 'a'.repeat(64), mode: 'login', provider: 'qq',
    code: 'b'.repeat(64), verifier: 'x'.repeat(43)
  }) }))
  await option.click()
  await page.waitForFunction(() => operations.filter(m => m.type === 'oauthOpen').length === 2)
  assert.equal(exchanges, 0)
  assert.ok(!await cookie())
})

test('App Google signup only exchanges the original transaction and QQ binding preserves that account', { timeout: 90000 }, async t => {
  const { context, page, cookie, baseUrl } = await fixture(t)
  let bound = false
  const calls = []
  await context.route('**/screen-api/auth/social/**', route => {
    const req = route.request()
    const path = new URL(req.url()).pathname.split('/auth/social/')[1]
    const ok = data => route.fulfill({ json: { code: 200, data } })
    if (path === 'providers') return ok([{ id: 'google', name: 'Google', available: true }])
    if (path === 'methods') return ok({ hasPassword: false, qqAvailable: true, qqBound: bound })
    const body = req.postDataJSON()
    calls.push([path, body.provider, Boolean(req.headers().authorization), Boolean(body.verifier), Boolean(body.challenge)])
    if (path.endsWith('/exchange')) {
      if (path.includes('/bind/')) {
        bound = true
        return ok({ status: 'bound' })
      }
      return ok({ access_token: 'app-fixture', expires_in: 720, firstLogin: true, userId: '501' })
    }
    return ok({ transaction: 'a'.repeat(64) })
  })
  async function complete(provider, mode, count) {
    await page.waitForFunction(n => operations.filter(m => m.type === 'oauthOpen').length === n, count, { timeout: 10000 })
    await page.evaluate(({ provider, mode }) => {
      for (const id of ['b', 'a', 'a']) {
        Yunmenhu.onmessage({ data: JSON.stringify({
          type: 'oauthCallback', provider, mode, transaction: id.repeat(64), code: 'c'.repeat(64),
          verifier: 'dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk'
        }) })
      }
    }, { provider, mode })
  }
  await page.goto(baseUrl + '/login')
  await page.getByRole('button', { name: 'Google 登录' }).click({ timeout: 15000 })
  await complete('google', 'login', 1)
  await page.getByRole('link', { name: '前往个人空间' }).waitFor()
  assert.ok((await cookie()).expires > Date.now() / 1000 + 43000)
  await page.goto(baseUrl + '/me?tab=security')
  await page.getByRole('button', { name: '绑定 QQ', exact: true }).click()
  await page.getByRole('button', { name: '前往 QQ 授权' }).click()
  await complete('qq', 'bind', 1)
  await page.getByRole('button', { name: '解绑 QQ', exact: true }).waitFor()
  assert.deepEqual(calls, [
    ['app/login', 'google', false, false, true],
    ['app/login/exchange', 'google', false, true, false],
    ['app/bind', 'qq', true, false, true],
    ['app/bind/exchange', 'qq', true, true, false]
  ])
  assert.ok(await page.evaluate(() => operations.every(m => !m.keys.some(k => /password|cookie|token|verifier/i.test(k)))))
})

test('App refresh updates the cookie, a network failure keeps it, server 401 clears it', { timeout: 90000 }, async t => {
  const { page, context, baseUrl, cookie } = await fixture(t)
  await context.addCookies([{ url: baseUrl, name: 'Admin-Token', value: 'test-only' }])
  let state = 'renew'
  await context.route('**/screen-api/system/user/getInfo', route => {
    if (state === 'offline') return route.abort()
    if (state === 'revoked') return route.fulfill({ json: { code: 401 } })
    return route.fulfill({ headers: { 'X-LXQ-Session-Minutes': '720' },
      json: { code: 200, data: { user: { userId: 501, userName: 'test' } } } })
  })
  await page.goto(baseUrl + '/me')
  await page.locator('[data-profile-tab="profile"]').click()
  await page.locator('.profile-page .profile-form').waitFor()
  assert.ok(Math.abs((await cookie()).expires - Date.now() / 1000 - 43200) < 30)
  state = 'offline'
  await page.reload()
  await page.locator('.profile-page').waitFor()
  assert.ok(await cookie())
  state = 'revoked'
  await page.reload()
  await page.waitForURL(url => url.pathname === '/login')
  assert.ok(!await cookie())
})

test('An old password response cannot replace a newer login after leaving the form', { timeout: 90000 }, async t => {
  const { context, page, baseUrl, cookie } = await fixture(t)
  let pending
  const release = new Promise(resolve => { pending = resolve })
  let attempts = 0
  await context.route('**/screen-api/auth/login', async route => {
    const attempt = ++attempts
    if (attempt < 3) await release
    if (attempt === 2) return route.fulfill({ json: { code: 401, msg: 'expired attempt' } })
    return route.fulfill({ json: { code: 200, data: {
      access_token: 'account-fixture-' + attempt, expires_in: attempt === 1 ? 15 : 60
    } } })
  })
  await page.goto(baseUrl + '/login')
  async function submit(name) {
    await page.fill('#login-username', name)
    await page.fill('#login-password', 'test-only')
    await page.locator('.login-form__submit').click()
  }
  const request = page.waitForRequest('**/screen-api/auth/login')
  await submit('first')
  const stale = await request
  await page.getByRole('link', { name: '忘记密码？', exact: true }).first().click()
  await page.waitForURL(url => url.pathname === '/forgot-password')
  await page.goBack()
  const staleFailure = page.waitForRequest('**/screen-api/auth/login')
  await submit('discarded')
  await staleFailure
  await page.getByRole('link', { name: '忘记密码？', exact: true }).first().click()
  await page.waitForURL(url => url.pathname === '/forgot-password')
  await page.goBack()
  await submit('second')
  await page.waitForURL(url => url.pathname === '/')
  const done = page.waitForResponse(response => response.request() === stale)
  const denied = await staleFailure
  const unauthorized = page.waitForResponse(response => response.request() === denied)
  const revoked = page.waitForRequest('**/screen-api/auth/logout')
  pending()
  await (await done).finished()
  await (await unauthorized).finished()
  assert.ok((await revoked).headers().authorization === 'Bearer account-fixture-1')
  await page.evaluate(() => new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve))))
  assert.ok(Math.abs((await cookie())?.expires - Date.now() / 1000 - 3600) < 30)
})

test('App auth failures mask raw responses, cancelling an in-flight exchange revokes its unused session', { timeout: 90000 }, async t => {
  const { context, page, baseUrl, cookie } = await fixture(t)
  let release
  const wait = new Promise(resolve => { release = resolve })
  let attempts = 0
  await context.route('**/screen-api/auth/social/**', async route => {
    const path = new URL(route.request().url()).pathname
    if (path.endsWith('/providers')) {
      return route.fulfill({ json: { code: 200, data: [{ id: 'qq', name: 'QQ', available: true }] } })
    }
    if (path.endsWith('/exchange')) {
      await wait
      return route.fulfill({ json: { code: 200, data: { access_token: 'cancelled-fixture', expires_in: 720 } } })
    }
    if (++attempts === 1) return route.fulfill({ json: { code: 500, msg: 'fixture-internal-detail' } })
    return route.fulfill({ json: { code: 200, data: { transaction: 'a'.repeat(64) } } })
  })
  await page.goto(baseUrl + '/login')
  const option = page.getByRole('button', { name: 'QQ 网页登录' })
  await option.click()
  const notice = await page.locator('.social-sign-in [role=alert]').innerText()
  assert.ok(!notice.includes('fixture-internal-detail'))
  await option.click()
  await page.waitForFunction(() => operations.some(m => m.type === 'oauthOpen'))
  const sent = page.waitForRequest('**/screen-api/auth/social/app/login/exchange')
  await page.evaluate(() => Yunmenhu.onmessage({ data: JSON.stringify({
    type: 'oauthCallback', transaction: 'a'.repeat(64), provider: 'qq', mode: 'login',
    code: 'b'.repeat(64), verifier: 'x'.repeat(43)
  }) }))
  await sent
  await page.getByRole('button', { name: '取消授权' }).click()
  const revoke = page.waitForRequest('**/screen-api/auth/logout')
  release()
  assert.ok((await revoke).headers().authorization === 'Bearer cancelled-fixture')
  assert.ok(!await cookie())
})

test('统一绑定仅在互通后拉起手机 QQ，审核期间走网页授权', async t => {
  const { page, context, baseUrl } = await fixture(t, ['oauth', 'qqandroid'])
  let enabled = false
  const requests = []
  await context.route('**/screen-api/auth/social/**', route => {
    const req = route.request()
    const ok = data => route.fulfill({ json: { code: 200, data } })
    if (req.url().endsWith('/methods')) return ok({ qqAvailable: true, qqandroidAvailable: true, qqUnionEnabled: enabled })
    if (req.url().endsWith('/providers')) return ok([])
    requests.push(req.postDataJSON().provider)
    return ok({ transaction: 'b'.repeat(64), appId: '12345678' })
  })
  await page.goto(baseUrl + '/login')
  await page.fill('#login-username', 'fixture')
  await page.fill('#login-password', 'fixture')
  await page.locator('.login-form__submit').click()
  await page.waitForURL(url => url.pathname === '/')
  for (const value of [false, true]) {
    enabled = value
    await page.goto(baseUrl + '/me?tab=security')
    await page.getByRole('button', { name: '绑定 QQ', exact: true }).click()
    assert.equal(await page.getByRole('heading', { name: /QQ 绑定/ }).count(), 1)
    await page.getByRole('button', { name: '前往 QQ 授权' }).click()
    await page.waitForFunction(() => operations.some(m => m.type === 'oauthOpen'))
    assert.equal(await page.evaluate(() => operations.find(m => m.type === 'oauthOpen').keys.includes('appId')), enabled)
    await page.getByRole('button', { name: '取消授权' }).click()
  }
  assert.deepEqual(requests, ['qq', 'qqandroid'])
})

test('手机 QQ 可用时优先调用客户端，未绑定保留网页登录，回调失败可重试', async t => {
  const { page, context, baseUrl, cookie } = await fixture(t, ['oauth', 'qqandroid'])
  const requests = []
  await context.route('**/screen-api/auth/social/**', route => {
    const path = new URL(route.request().url()).pathname
    const ok = data => route.fulfill({ json: { code: 200, data } })
    if (path.endsWith('/providers')) return ok([{ id: 'qq', name: 'QQ', available: true },
      { id: 'qqandroid', name: '手机 QQ', available: true }])
    const body = route.request().postDataJSON()
    requests.push(body.provider)
    if (path.endsWith('/exchange')) return ok({ error: 'unbound' })
    return ok({ transaction: 'b'.repeat(64), appId: '12345678' })
  })
  await page.goto(baseUrl + '/login')
  await page.getByRole('button', { name: 'QQ 登录', exact: true }).click()
  assert.equal(await page.getByRole('button', { name: 'QQ 网页登录' }).count(), 0)
  await page.waitForFunction(() => operations.some(m => m.type === 'oauthOpen' && m.keys.includes('appId')))
  await page.getByText('请在手机 QQ 中确认授权').waitFor()
  await page.evaluate(() => Yunmenhu.onmessage({ data: JSON.stringify({ type: 'oauthCallback', transaction: 'b'.repeat(64),
    provider: 'qqandroid', mode: 'login', code: 'c'.repeat(64), verifier: 'd'.repeat(43) }) }))
  await page.getByText(/尚未绑定.*QQ 网页登录.*账号密码.*绑定/).waitFor()
  assert.ok(!await cookie())
  await page.getByRole('button', { name: 'QQ 网页登录' }).click()
  await page.waitForFunction(() => operations.filter(m => m.type === 'oauthOpen').length === 2)
  assert.deepEqual(requests, ['qqandroid', 'qqandroid', 'qq'])
})

test('手机 QQ 回执字段无效时立即退出等待，保留网页登录入口且不换票', async t => {
  const { page, context, baseUrl } = await fixture(t, ['oauth', 'qqandroid'])
  const transaction = 'a'.repeat(64)
  const requests = []
  await context.route('**/screen-api/auth/social/**', route => {
    const path = new URL(route.request().url()).pathname
    requests.push(path)
    const data = path.endsWith('/providers')
      ? [{ id: 'qq', name: 'QQ', available: true }, { id: 'qqandroid', name: '手机 QQ', available: true }]
      : { transaction, appId: '12345678' }
    return route.fulfill({ json: { code: 200, data } })
  })
  await page.goto(baseUrl + '/login')
  await page.getByRole('button', { name: 'QQ 登录', exact: true }).click()
  await page.waitForFunction(() => operations.some(m => m.type === 'oauthOpen'))
  await page.evaluate(transaction => Yunmenhu.onmessage({ data: JSON.stringify({
    type: 'oauthCallback', transaction, provider: 'qqandroid', mode: 'login', code: 'bad'
  }) }), transaction)
  await page.getByRole('button', { name: 'QQ 网页登录' }).waitFor({ timeout: 2500 })
  assert.equal(await page.getByText('请在手机 QQ 中确认授权').count(), 0)
  assert.equal(requests.some(path => path.endsWith('/exchange')), false)
})

test('浏览器授权落地页仅为完整临时回执提供主动返回，立即擦除地址栏参数', async t => {
  const { page, baseUrl } = await fixture(t, null)
  await page.goto(`${baseUrl}/app/oauth/callback#code=${'a'.repeat(64)}&transaction=${'b'.repeat(64)}`)
  assert.equal(new URL(page.url()).hash, '')
  await page.getByRole('button', { name: '返回云门户' }).waitFor()
  assert.equal(await page.locator('a, form, iframe').count(), 0)
  await page.reload()
  assert.equal(await page.getByRole('button', { name: '返回云门户' }).count(), 0)
})

test('登录、注册和找回密码在小屏铺满并保留顶部', async t => {
  const { page, baseUrl } = await fixture(t)
  for (const path of ['/login', '/register', '/forgot-password']) {
    await page.goto(baseUrl + path)
    const form = page.locator('.auth-frame__body')
    await form.waitFor()
    if (process.env.PORTAL_SHOTS) await page.screenshot({ path: process.env.PORTAL_SHOTS + path + '.png', fullPage:true })
    const box = await form.boundingBox()
    assert.ok(box.width >= 359 && box.x < 1 && box.y >= 0, path + JSON.stringify(box))
    assert.equal(await page.locator('.auth-frame__replay').isVisible(), false)
    assert.equal(await page.evaluate(() => document.documentElement.scrollWidth), 360)
  }
})

test('手机 QQ 邀请卡片在首次授权后定位发起人会话，离线好友可唤起原生分享', async t => {
  const { context, page, baseUrl } = await fixture(t, ['oauth', 'qqShare', 'qqandroid'])
  const peer = { peerUserId: 701, conversationId: 101, peerNickName: '林清', online: false, qqBound: true }
  const ok = (route, data) => route.fulfill({ json: { code: 200, data } })
  await context.route('**/screen-api/auth/social/**', route => {
    const path = new URL(route.request().url()).pathname
    if (path.endsWith('/providers')) return ok(route, [{ id:'qqandroid', name:'手机 QQ', available:true }, { id:'qq', name:'QQ', available:true }])
    if (path.endsWith('/exchange')) return ok(route, { access_token:'app-fixture', expires_in:720, firstLogin:true, userId:'501', redirect:'/chat?user=701' })
    return ok(route, { transaction:'b'.repeat(64), appId:'12345678' })
  })
  await context.route('**/screen-api/api/im/conversations', route => ok(route, [peer]))
  let target
  await context.route('**/screen-api/api/im/conversation', route => {
    target = route.request().postDataJSON().userId
    return ok(route, peer)
  })
  await context.route('**/screen-api/api/im/users/701/qq-invite', route => ok(route, {
    title:'邀请', summary:'一起聊天', targetUrl:'https://example.org/app/qq-invite?user=501', appName:'云门户', imageUrl:'https://example.org/apple-touch-icon.png',
    targetOpenid:'target-openid', userOpenid:'user-openid'
  }))
  await page.goto(baseUrl + '/app/qq-invite?user=701')
  await page.getByRole('button', { name:'QQ 登录', exact:true }).click()
  assert.equal(new URL(page.url()).searchParams.get('redirect'), '/chat?user=701')
  await page.waitForFunction(() => operations.some(m => m.type === 'oauthOpen'))
  await page.evaluate(() => Yunmenhu.onmessage({ data:JSON.stringify({
    type:'oauthCallback', provider:'qqandroid', mode:'login', transaction:'b'.repeat(64), code:'a'.repeat(64),
    verifier:'dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk'
  }) }))
  await page.waitForURL(url => url.searchParams.get('conversationId') === '101')
  assert.equal(String(target), '701')
  await page.locator('.chat-window__invite').click()
  await page.getByRole('button', { name:'取消', exact:true }).click()
  assert.equal(await page.evaluate(() => operations.some(m => m.type === 'qqShare')), false)
  await page.locator('.chat-window__invite').click()
  await page.getByRole('button', { name:'前往 QQ 分享' }).click()
  await page.getByText('已通过 QQ 发送邀请').waitFor()
  const shared = await page.evaluate(() => operations.find(m => m.type === 'qqShare')?.keys)
  assert.ok(shared.includes('targetUrl'))
  assert.ok(!shared.includes('targetOpenid') && !shared.includes('userOpenid'))
  assert.equal(await page.evaluate(() => operations.find(m => m.type === 'qqShare').inviteeId), '701')
  const warm = page.waitForRequest(req => req.url().endsWith('/api/im/conversation') && String(req.postDataJSON()?.userId) === '702')
  await page.evaluate(() => Yunmenhu.onmessage({ data: JSON.stringify({ type: 'qqInviteOpen', user: '702' }) }))
  await warm
})

test('设备登录在隔月冷启动前自动续签，弱网保留设备，撤销后清理', { timeout: 90000 }, async t => {
  const { page, context, baseUrl, cookie } = await fixture(t)
  const device = '00000000-0000-4000-8000-000000000001'
  const token = exp => 'test.' + Buffer.from(JSON.stringify({ device, exp })).toString('base64url') + '.fixture'
  const old = token(Math.floor(Date.now() / 1000) - 31 * 86400)
  const fresh = token(Math.floor(Date.now() / 1000) + 43200)
  let attempts = 0
  let mode = 'ok'
  await context.route('**/screen-api/auth/device/renew', route => {
    attempts++
    const headers = route.request().headers()
    assert.equal(headers['x-lxq-session-id'], device)
    assert.equal(headers['x-lxq-device-session'], 'v1')
    if (mode === 'offline') return route.abort()
    if (mode === 'revoked') return route.fulfill({ status: 401 })
    return route.fulfill({ json: { access_token: fresh, expires_in: 720 } })
  })
  await context.addCookies([{ name: 'Admin-Token', value: old, url: baseUrl, secure: true }])
  await page.goto(baseUrl + '/')
  await page.waitForFunction(() => document.querySelector('#app')?.children.length)
  assert.equal(attempts, 1)
  assert.equal((await cookie()).value, fresh)
  assert.ok((await cookie()).expires > Date.now() / 1000 + 179 * 86400)
  const renew = () => page.evaluate(async () => {
    const { ensureDeviceAccess } = await import('/src/screen/shared/api/token.js')
    await Promise.allSettled([ensureDeviceAccess(undefined, { force: true }), ensureDeviceAccess(undefined, { force: true })])
  })
  mode = 'offline'
  await renew()
  assert.equal(attempts, 2)
  assert.equal((await cookie()).value, fresh)
  mode = 'revoked'
  await renew()
  assert.equal(attempts, 3)
  assert.equal(await cookie(), undefined)
})

test('仅握手成功的 App 在登录与授权兑换时启用设备续签', async t => {
  const { page, context, baseUrl } = await fixture(t)
  const headers = []
  await context.route(/\/screen-api\/auth\/(login|social\/app\/login\/exchange)$/, route => {
    headers.push(route.request().headers())
    return route.fulfill({ json: { code: 200, data: {} } })
  })
  await page.goto(baseUrl + '/')
  await page.evaluate(async () => {
    const { login, exchangeAppAuthorization } = await import('/src/screen/entities/auth/api.js')
    await login('test', 'fixture', '', '')
    await exchangeAppAuthorization('login', {})
  })
  assert.equal(headers.length, 2)
  for (const h of headers) {
    assert.equal(h['x-lxq-client'], 'app')
    assert.equal(h['x-lxq-device-session'], 'v1')
  }
})

test('网页密码登录保持原请求头和会话 Cookie', async t => {
  const { page, context, baseUrl, cookie } = await fixture(t, null)
  let called = false
  await context.route('**/screen-api/auth/login', route => {
    called = true
    const headers = route.request().headers()
    assert.equal(headers['x-lxq-client'], undefined)
    assert.equal(headers['x-lxq-device-session'], undefined)
    return route.fulfill({ json: { code: 200, data: { access_token: 'web-test', expires_in: 720 } } })
  })
  await page.goto(baseUrl + '/')
  await page.evaluate(async () => {
    const { login } = await import('/src/screen/entities/auth/api.js')
    const { setToken } = await import('/src/screen/shared/api/token.js')
    const result = await login('test', 'fixture', '', '')
    setToken(result.access_token, result.expires_in)
  })
  assert.ok(called)
  assert.equal((await cookie()).expires, -1)
})

test('退出时的迟到续签响应不会恢复设备登录', async t => {
  const { page, context, baseUrl, cookie } = await fixture(t)
  const device = '10000000-0000-4000-8000-000000000001'
  const exp = Math.floor(Date.now() / 1000) + 3600
  const token = 'test.' + Buffer.from(JSON.stringify({ device, exp })).toString('base64url') + '.fixture'
  let release
  const gate = new Promise(resolve => { release = resolve })
  await context.route('**/screen-api/auth/device/renew', async route => {
    await gate
    return route.fulfill({ json: { access_token: token, expires_in: 720 } })
  })
  await page.goto(baseUrl + '/')
  const started = page.waitForRequest('**/screen-api/auth/device/renew')
  await page.evaluate(async token => {
    const api = await import('/src/screen/shared/api/token.js')
    api.setToken(token, 720)
    window.renewing = api.ensureDeviceAccess(token, { force: true }).catch(() => {})
  }, token)
  await started
  await page.evaluate(async () => (await import('/src/screen/shared/api/token.js')).clearToken())
  release()
  await page.evaluate(() => window.renewing)
  assert.equal(await cookie(), undefined)
})

test('设备已远程撤销时冷启动不会进入旧账号', { timeout: 45000 }, async t => {
  const { page, context, baseUrl, cookie } = await fixture(t)
  const device = '20000000-0000-4000-8000-000000000001'
  const token = 'test.' + Buffer.from(JSON.stringify({ device, exp: 123 })).toString('base64url') + '.fixture'
  await context.route('**/screen-api/auth/device/renew', route => route.fulfill({ status: 401 }))
  await context.addCookies([{ name: 'Admin-Token', value: token, url: baseUrl, secure: true }])
  await page.goto(baseUrl + '/chat')
  await page.waitForURL(url => url.pathname === '/login')
  assert.equal(await cookie(), undefined)
})
