import assert from 'node:assert/strict'
import test from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'
import { installPortalMotionFixtures } from './motion-regression-portal.mjs'

const users = ['林清', '明月', '陈小雨', '云海'].map((nickName, index) => ({
  userId: 701 + index, userName: ['linqing', 'mingyue', 'chen_xiaoyu_2026', 'yunhai'][index],
  nickName, online: false, qqBound: true
}))

test('QQ 邀请在网页优先调用系统分享，取消时静默，不支持时可复制或网页分享', async t => {
  const { browser, server, baseUrl } = await startBrowserTestServer('qq-invite')
  t.after(async () => { await browser.close(); await server.close() })
  const context = await browser.newContext({ viewport: { width: 1300, height: 780 }, reducedMotion: 'reduce' })
  await installPortalMotionFixtures(context, { baseUrl })
  const ok = (route, data) => route.fulfill({ json: { code: 200, data } })
  await context.route('**/screen-api/api/im/users?*', route => ok(route, { records: users, total: 4, hasMore: false }))
  const targetUrl = baseUrl + '/app/qq-invite?user=501'
  await context.route('**/screen-api/api/im/users/701/qq-invite', route => ok(route, {
    title: '邀请', summary: '一起聊天', targetUrl, imageUrl: baseUrl + '/apple-touch-icon.png', appName: '云门户',
    targetOpenid: 'unexpected', userOpenid: 'unexpected'
  }))
  const page = await context.newPage()
  await page.goto(baseUrl + '/chat')
  await page.getByRole('button', { name: '联系人', exact: true }).first().click()
  const button = page.locator('.contact-row__invite').first()
  await button.waitFor()
  await page.evaluate(() => {
    Object.defineProperty(navigator, 'share', { configurable: true, value: async data => {
      window.shared = data
      if (window.cancel) throw new DOMException('cancelled', 'AbortError')
    } })
  })
  await button.click()
  await page.waitForFunction(() => window.shared)
  assert.deepEqual(await page.evaluate(() => window.shared), { title: '邀请', text: '一起聊天', url: targetUrl })
  await page.evaluate(() => { window.cancel = true })
  await button.click()
  await page.waitForFunction(() => !document.querySelector('.contact-row__invite').disabled)
  assert.equal(await page.getByText('复制邀请链接').count(), 0)
  assert.equal(context.pages().length, 1)
  await page.evaluate(() => Object.defineProperty(navigator, 'share', { value: undefined }))
  await button.click()
  await page.getByText('复制邀请链接').waitFor()
  const url = new URL(await page.getByText('QQ 网页分享').getAttribute('href'))
  assert.equal(url.searchParams.get('url'), targetUrl)
  assert.equal(url.href.includes('unexpected'), false)
})

test('手机 QQ 通过腾讯 SDK 请求系统浏览器，仅传递邀请人，未响应时保留手动打开指引', async t => {
  const { browser, server, baseUrl } = await startBrowserTestServer('qq-external')
  t.after(async () => { await browser.close(); await server.close() })
  const context = await browser.newContext({
    userAgent: 'Mozilla/5.0 (Linux; Android 15; wv) AppleWebKit/537.36 Mobile V1_AND_SQ_9.3.9_111 QQ/9.3.90 Mobile Safari/537.36',
    viewport: { width: 360, height: 740 }, isMobile: true, hasTouch: true
  })
  await installPortalMotionFixtures(context, { baseUrl, guest: true })
  const page = await context.newPage()
  const url = baseUrl + '/app/qq-invite?user=701'
  const open = page.getByRole('button', { name: '通过浏览器打开 App' })
  const guide = page.getByText(/点 QQ 右上角/)
  const copy = page.getByRole('button', { name: '复制邀请链接' })
  const launches = []
  const cdp = await context.newCDPSession(page)
  await cdp.send('Page.enable')
  cdp.on('Page.frameRequestedNavigation', ({ url }) => {
    if (/^(intent|jsbridge|com\.lxq\.yunmenhu(?:\.debug)?):/.test(url)) launches.push(url)
  })
  await page.goto(url + '&from=qq&next=https://example.org/#manual', { waitUntil: 'domcontentloaded' })
  await open.waitFor()
  await page.evaluate(() => {
    Object.defineProperty(navigator, 'clipboard', { value: { writeText: t => { window.copied = t } } })
  })
  const diagnostics = page.locator('.diagnostics')
  const toggle = diagnostics.locator('summary')
  assert.equal(await diagnostics.locator('dl').count(), 0)
  await toggle.tap()
  await diagnostics.getByText('等待点击').waitFor()
  await page.waitForTimeout(500)
  assert.deepEqual(launches, [])
  await open.tap()
  await page.getByText('正在打开浏览器…').waitFor()
  await page.getByText('浏览器没有打开？').waitFor()
  // 观察实际 SDK 发出的原生导航，不替换 invokeClient。
  assert.equal(launches.length, 1)
  assert.equal(launches[0].split('#')[0], 'jsbridge://publicAccount/openInExternalBrowser?p=' + encodeURIComponent(url))
  assert.deepEqual(await diagnostics.locator('dl').first().locator('dd').allTextContents(),
    ['AndroidQQ', '顶层页面', '已调用 openUrl', '已生成', '仍在前台'])
  assert.doesNotMatch(await diagnostics.innerText(), /701|https?:|example\.org|Mozilla/)
  await page.evaluate(() => window.dispatchEvent(new Event('pagehide')))
  await diagnostics.getByText('已切到后台').waitFor()
  await toggle.tap()
  await diagnostics.locator('dl').first().waitFor({ state: 'detached' })
  await toggle.tap()
  await diagnostics.getByText('等待点击').waitFor()
  await guide.waitFor()
  await copy.tap()
  assert.equal(await page.evaluate(() => window.copied), url)
  await page.evaluate(() => { window.mqq.ui.openUrl = () => { throw Error('denied') } })
  await open.tap()
  await open.waitFor({ state: 'hidden' })
  await guide.waitFor()
  await diagnostics.getByText('调用异常').waitFor()
  assert.equal(launches.length, 1)
  await page.route('**/static/qqapi-*.js', route => route.abort())
  await page.goto('about:blank')
  const blocked = page.waitForEvent('requestfailed', request => request.url().includes('/static/qqapi-'))
  await page.goto(url, { waitUntil: 'domcontentloaded' })
  await blocked
  await guide.waitFor()
  assert.equal(await open.count(), 0)
  await toggle.tap()
  await diagnostics.getByText('加载失败').waitFor()
  assert.equal(await diagnostics.getByRole('button', { name: '开始检测' }).isDisabled(), true)
  await copy.waitFor()
  await page.getByRole('link', { name: '继续使用网页版' }).click()
  await page.waitForURL(url => url.pathname === '/login', { waitUntil: 'domcontentloaded' })
  assert.equal(new URL(page.url()).searchParams.get('redirect'), '/chat?user=701')
})

test('QQ 权限检测只查询正式包，分辨回调、超时与异常，退出后忽略迟到的结果', async t => {
  const { browser, server, baseUrl } = await startBrowserTestServer('qq-permission')
  t.after(async () => { await browser.close(); await server.close() })
  const context = await browser.newContext({
    userAgent: 'Mozilla/5.0 (Linux; Android 15; wv) Mobile V1_AND_SQ_9.3.9_111 QQ/9.3.90',
    viewport: { width: 320, height: 700 }, isMobile: true, hasTouch: true
  })
  await installPortalMotionFixtures(context, { baseUrl, guest: true })
  const page = await context.newPage()
  const cdp = await context.newCDPSession(page)
  await cdp.send('Page.enable')
  const requests = []
  cdp.on('Page.frameRequestedNavigation', ({ url }) => {
    if (/^(jsbridge|intent|com\.lxq\.yunmenhu):/.test(url)) requests.push(url)
  })
  await page.goto(baseUrl + '/app/qq-invite?user=701&package=example.other', { waitUntil: 'domcontentloaded' })
  const main = page.locator('.open-app')
  await main.waitFor()
  const toggle = page.locator('.diagnostics summary')
  const panel = page.locator('.permission')
  const button = panel.getByRole('button')
  await toggle.tap()
  await panel.getByText('待检测').waitFor()
  assert.deepEqual(await panel.locator('dd').allTextContents(), ['9.3.90', '待检测', '—', '—'])
  assert.equal(requests.length, 0)
  const query = async () => {
    const count = requests.length
    await button.tap()
    await panel.getByText('等待回调').waitFor()
    const frame = await page.locator('iframe[src^="jsbridge://QQApi/isAppInstalled?"]').last().getAttribute('src')
    assert.match(frame, /^jsbridge:\/\/QQApi\/isAppInstalled\?p=com\.lxq\.yunmenhu#\d+$/)
    assert.equal(requests.length, count + 1)
    return frame.split('#')[1]
  }
  // 使用实际 SDK 注册回调，只模拟 QQ 原生返回。
  const reply = (id, result) => page.evaluate(([id, result]) =>
    window.JsBridge.callback(id, { r: 0, result }), [id, result])
  const first = await query()
  assert.equal(await button.isDisabled(), true)
  assert.equal(await main.isDisabled(), true)
  assert.equal(await page.locator('.diagnostics li button:disabled').count(), 4)
  await reply(first, true)
  await panel.getByText('已识别云门户').waitFor()
  assert.deepEqual(await panel.locator('dd').allTextContents(), ['9.3.90', '已生成', '已收到回调', '已识别云门户'])
  for (const [value, label] of [[false, '未识别到云门户'], ['permission denied', '查询权限被拒绝'],
    ['no such method', 'QQ 不支持此接口'], ['private-701', '返回值无法识别']]) {
    await reply(await query(), value)
    await panel.getByText(label, { exact: true }).waitFor()
  }
  assert.doesNotMatch(await panel.innerText(), /private|701|Mozilla|example\.other/)
  const late = await query()
  await panel.getByText('3 秒内无回调').waitFor()
  const retry = await query()
  await reply(late, true)
  await reply(retry, false)
  await panel.getByText('未识别到云门户', { exact: true }).waitFor()
  const hidden = await query()
  await page.evaluate(() => window.dispatchEvent(new Event('pagehide')))
  await reply(hidden, true)
  await panel.getByText('切到后台，已取消').waitFor()
  const closed = await query()
  await toggle.tap()
  await panel.waitFor({ state: 'detached' })
  await toggle.tap()
  await panel.getByText('待检测').waitFor()
  await reply(closed, true)
  await page.evaluate(() => { window.mqq.app.isAppInstalled = () => { throw Error('private-701') } })
  await button.tap()
  await panel.getByText('调用异常').waitFor()
  assert.deepEqual(await panel.locator('dd').allTextContents(), ['9.3.90', '调用异常', '未完成', '—'])
  assert.equal(await main.isEnabled(), true)
  assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), true)
})

test('QQ 四种手动测试逐项触发，保留各自的状态，收起即清除', async t => {
  const { browser, server, baseUrl } = await startBrowserTestServer('qq-probes')
  t.after(async () => { await browser.close(); await server.close() })
  const context = await browser.newContext({
    userAgent: 'Mozilla/5.0 (Linux; Android 15; wv) Mobile V1_AND_SQ_9.3.9_111 QQ/9.3.90',
    viewport: { width: 320, height: 700 }, isMobile: true, hasTouch: true
  })
  await installPortalMotionFixtures(context, { baseUrl, guest: true })
  const page = await context.newPage()
  const cdp = await context.newCDPSession(page)
  await cdp.send('Page.enable')
  const requests = []
  cdp.on('Page.frameRequestedNavigation', ({ url, frameId }) => {
    if (/^(jsbridge|com\.lxq\.yunmenhu):/.test(url)) requests.push({ url, frameId })
  })
  await page.goto(baseUrl + '/app/qq-invite?user=701&next=https://example.org/&from=qq', { waitUntil: 'domcontentloaded' })
  const main = page.locator('.open-app')
  await main.waitFor()
  const diag = page.locator('.diagnostics')
  const buttons = diag.locator('ol').getByRole('button')
  const toggle = diag.locator('summary')
  assert.equal(await buttons.count(), 0)
  await toggle.tap()
  await buttons.nth(3).waitFor()
  assert.equal(await buttons.count(), 4)
  assert.equal(requests.length, 0)
  const pkg = 'com.lxq.yunmenhu'
  const link = pkg + '://invite/chat?user=701'
  const hide = () => page.evaluate(() => window.dispatchEvent(new Event('pagehide')))
  await buttons.nth(0).tap()
  assert.equal(await buttons.nth(1).isDisabled(), true)
  assert.equal(await main.isDisabled(), true)
  await diag.getByText('请求已生成 · 仍在前台').waitFor()
  for (const i of [1, 2, 3]) {
    await buttons.nth(i).tap()
    await hide()
    await diag.locator('li').nth(i).getByText(/已切到后台/).waitFor()
  }
  assert.equal(requests.length, 4)
  assert.equal(requests[0].url.split('#')[0], 'jsbridge://QQApi/startAppWithPkgName?p=' + pkg)
  assert.match(requests[1].url, /^jsbridge:\/\/QQApi\/launchAppWithTokens\?/)
  assert.deepEqual(JSON.parse(new URL(requests[1].url).searchParams.get('p')), {
    appID: '1906753675', packageName: pkg, paramsStr: link, flags: 0
  })
  assert.equal(requests[2].url.split('#')[0], 'jsbridge://publicAccount/openInExternalBrowser?p=' + encodeURIComponent(baseUrl + '/download'))
  assert.equal(requests[3].url, link)
  assert.equal(requests[3].frameId, (await cdp.send('Page.getFrameTree')).frameTree.frame.id)
  assert.deepEqual(await diag.locator('li span').allTextContents(), [
    '请求已生成 · 仍在前台', '请求已生成 · 已切到后台', '请求已生成 · 已切到后台', '已尝试跳转 · 已切到后台'
  ])
  assert.doesNotMatch(await diag.innerText(), /701|https?:|example\.org|Mozilla/)
  assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), true)
  await page.evaluate(() => { window.mqq.app.launchApp = () => { throw Error('blocked') } })
  await buttons.first().tap()
  await diag.getByText('调用异常').waitFor()
  await buttons.nth(1).tap()
  await toggle.tap()
  await diag.locator('ol').waitFor({ state: 'detached' })
  await toggle.tap()
  await buttons.nth(3).waitFor()
  assert.equal(await diag.getByText('未测试').count(), 4)
  assert.equal(await main.isEnabled(), true)
})

test('SDK 将 QQ 标识识别成普通网页时，只显示菜单指引，不重复打开邀请页', async t => {
  const { browser, server, baseUrl } = await startBrowserTestServer('qq-browser-mode')
  t.after(async () => { await browser.close(); await server.close() })
  const context = await browser.newContext({
    userAgent: 'Mozilla/5.0 (Linux; Android 15; wv) AppleWebKit/537.36 MQQBrowser/6.2 TBS/046407 QQ/9.2.0.123',
    viewport: { width: 360, height: 740 }
  })
  await installPortalMotionFixtures(context, { baseUrl, guest: true })
  const page = await context.newPage()
  await page.goto(baseUrl + '/app/qq-invite?user=701', { waitUntil: 'domcontentloaded' })
  await page.getByText('查看跳转诊断').click()
  await page.getByText('普通网页', { exact: true }).waitFor()
  assert.equal(await page.locator('.open-app').count(), 0)
  assert.equal(await page.getByText('接口不可用').count(), 1)
  assert.equal(await page.locator('.diagnostics ol button:disabled').count(), 3)
  assert.equal(await page.locator('.permission button').isDisabled(), true)
  assert.equal(await page.getByRole('button', { name: /顶层 Scheme/ }).isEnabled(), true)
  assert.equal(await page.getByText('复制邀请链接', { exact: true }).count(), 1)
  assert.equal(context.pages().length, 1)
})

test('安卓邀请落地页提供 App 唤起和网页登录回跳，桌面端直接进入网页', async t => {
  const { browser, server, baseUrl } = await startBrowserTestServer('qq-landing')
  t.after(async () => { await browser.close(); await server.close() })
  for (const userAgent of ['Android Chrome/130', 'Desktop']) {
    const context = await browser.newContext({ userAgent, viewport: { width: 360, height: 740 }, hasTouch: true })
    await installPortalMotionFixtures(context, { baseUrl, guest: true })
    const page = await context.newPage()
    const cdp = await context.newCDPSession(page)
    await cdp.send('Page.enable')
    const launches = []
    cdp.on('Page.frameRequestedNavigation', ({ url, reason }) => {
      if (/^(intent|com\.lxq\.yunmenhu(?:\.debug)?):/.test(url)) launches.push({ url, reason })
    })
    await page.goto(baseUrl + '/app/qq-invite?user=701', { waitUntil: 'domcontentloaded' })
    if (userAgent.startsWith('Android')) {
      const open = page.getByText('打开云门户 App')
      const href = await open.getAttribute('href')
      assert.ok(href.startsWith('intent://' + new URL(baseUrl).host + '/app/qq-invite?user=701#Intent;scheme=https;'))
      assert.ok(href.includes(encodeURIComponent(baseUrl + '/chat?user=701')))
      assert.equal(await page.locator('script[src*="qqapi-"]').count(), 0)
      await page.evaluate(() => {
        Object.defineProperty(navigator, 'clipboard', { value: { writeText: t => { window.copied = t } } })
      })
      await open.tap()
      await page.getByText('正在打开云门户…').waitFor()
      await page.getByText('复制邀请链接', { exact: true }).click()
      assert.deepEqual(launches.at(-1), { url: href, reason: 'anchorClick' })
      assert.equal(await page.evaluate(() => window.copied), baseUrl + '/app/qq-invite?user=701')
      const retry = page.getByText('换一种方式打开 App')
      const scheme = await retry.getAttribute('href')
      assert.match(scheme, /^com\.lxq\.yunmenhu(\.debug)?:\/\/invite\/chat\?user=701$/)
      await retry.tap()
      await page.getByText('正在打开云门户…').waitFor()
      await page.getByText('复制邀请链接', { exact: true }).waitFor()
      assert.deepEqual(launches.at(-1), { url: scheme, reason: 'anchorClick' })
      await page.getByRole('link', { name: '继续使用网页版' }).click()
    }
    await page.waitForURL(url => url.pathname === '/login', { waitUntil: 'domcontentloaded' })
    assert.equal(new URL(page.url()).searchParams.get('redirect'), '/chat?user=701')
    await context.close()
  }
})
test('APP 邀请冷启动和唤回各打开一次会话，QQ 预选好友与落地邀请人分开传递', async t => {
  const { browser, server, baseUrl } = await startBrowserTestServer('qq-app')
  t.after(async () => { await browser.close(); await server.close() })
  const context = await browser.newContext({
    viewport: { width: 390, height: 844 }, isMobile: true, hasTouch: true,
    userAgent: 'Android YunmenhuApp/1.8.0', reducedMotion: 'reduce'
  })
  await installPortalMotionFixtures(context, { baseUrl })
  await context.addInitScript(() => {
    window.Yunmenhu = {
      postMessage(raw) {
        const { id, type } = JSON.parse(raw)
        const reply = { id, type, ok: true }
        if (type === 'qqShare') {
          window.qqCall = JSON.parse(raw)
          reply.status = 'cancelled'
        }
        if (type === 'hello') Object.assign(reply, { protocol: 1, capabilities: ['ready', 'qqShare'] })
        queueMicrotask(() => this.onmessage?.({ data: JSON.stringify(reply) }))
      }
    }
  })
  const calls = []
  const ok = (route, data) => route.fulfill({ json: { code: 200, data } })
  const targetUrl = baseUrl + '/app/qq-invite?user=501'
  await context.route('**/api/im/conversation', route => {
    calls.push(String(route.request().postDataJSON().userId))
    return ok(route, { conversationId: 101, peerUserId: 701, peerNickName: '林清' })
  })
  await context.route('**/api/im/users?*', route => ok(route, { records: [users[0]], total: 1, hasMore: false }))
  await context.route('**/api/im/users/701/qq-invite', route => ok(route, {
    title: '邀请', summary: '一起聊天', targetUrl, imageUrl: baseUrl + '/apple-touch-icon.png', appName: '云门户'
  }))
  const page = await context.newPage()
  await page.goto(baseUrl + '/chat?user=701', { waitUntil: 'domcontentloaded' })
  const composer = page.locator('.chat-window__composer').first()
  await composer.waitFor()
  assert.deepEqual(calls, ['701'])
  await page.goto(baseUrl + '/chat', { waitUntil: 'domcontentloaded' })
  await page.getByRole('button', { name: '联系人', exact: true }).first().click()
  await page.locator('.contact-row__invite').first().click()
  await page.getByRole('button', { name: '前往 QQ 分享' }).click()
  await page.waitForFunction(() => window.qqCall)
  assert.deepEqual(await page.evaluate(() => [window.qqCall.inviteeId, window.qqCall.targetUrl]), ['701', targetUrl])
  await page.locator('.vx-tab-btn[href="/forum"]').click()
  await page.locator('.vx-forum-page').waitFor()
  await page.evaluate(() => window.Yunmenhu.onmessage({ data: JSON.stringify({ type: 'qqInviteOpen', user: '701' }) }))
  await composer.waitFor()
  await page.waitForURL(url => url.searchParams.get('conversationId') === '101')
  assert.deepEqual(calls, ['701', '701'])
})
