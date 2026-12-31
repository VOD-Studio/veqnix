import assert from 'node:assert/strict'
import { maybeShot } from './app-screenshots.mjs'
import { after, before, test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'
import { installPortalMotionFixtures } from './motion-regression-portal.mjs'

let run
before(async () => {
  run = await startBrowserTestServer('veqnix-app')
})
after(async () => {
  await run?.browser.close()
  await run?.server.close()
})

async function installExtraVeqnixFixtures(context) {
  const ok = (route, data) => route.fulfill({ json: { code: 200, data } })
  await context.route('**/screen-api/api/game/types**', (r) => ok(r,
    ['mahjong', 'ddz', 'nms', 'gomoku', 'werewolf'].map(typeCode => ({ typeCode }))))
  await context.route('**/screen-api/forum/posts/likes**', (r) => ok(r, []))
  await context.route('**/screen-api/api/im/music/shares**', (r) => ok(r, [
    { trackId: '1001', title: '夜航', artist: '苗苗', duration: '3:34', sharerName: '苗苗', msgId: 1 }
  ]))
  await context.route('**/screen-api/api/im/messages/search/global**', (r) => ok(r, []))
  await context.route('**/screen-api/email/api/weather/tomorrow**', (r) => ok(r, {
    province: '云南', city: '大理', date: '2026-12-25', text: '多云转晴', icon: '101', tempMax: 14, tempMin: 3
  }))
  await context.route('**/screen-api/resume/api/candidates/mine/flows**', (r) => ok(r, [
    { flowId: 'flow-demo-1', targetPosition: '产品设计师', status: 'WAITING_HUMAN', currentNode: 'writtenExam', createdAt: '2026-12-21T10:00:00' }
  ]))
  await context.route('**/screen-api/resume/api/positions/favorites**', (r) => ok(r, []))
  await context.route('**/screen-api/auth/sessions**', (r) => ok(r, [
    { id: 'sess-1', deviceName: 'Android veqnix', app: true, current: true, signInTime: '2026-12-25T08:00:00', ip: '127.0.0.1' }
  ]))
  await context.route('**/screen-api/auth/social/methods**', (r) => ok(r, {
    email: 'yihe@example.com', emailVerified: true, hasPassword: true,
    qqAvailable: true, qqBound: true, canUnbindQq: true,
    googleAvailable: true, googleBound: false, canUnbindGoogle: true
  }))
  await context.route('**/screen-api/auth/social/providers**', (r) => ok(r, [
    { id: 'qq', name: 'QQ', available: true },
    { id: 'google', name: 'Google', available: true }
  ]))
  await context.route('**/screen-api/api/game/**/stats/leaderboard**', (r) => ok(r, [
    { userId: 101, nickName: '林澈', winGames: 14, totalGames: 20, winRate: 0.7 }
  ]))
  await context.route('**/screen-api/api/game/**/history**', (r) => ok(r, {
    total: 2,
    records: [
      { roomId: 901, roomNo: '882014', myWinner: true, myScoreDelta: 24, ruleSummary: '自摸', settledAt: '2026-12-24T19:20:00' },
      { roomId: 902, roomNo: '774210', myWinner: false, myScoreDelta: -8, ruleSummary: '点炮', settledAt: '2026-12-23T21:10:00' }
    ]
  }))
  await context.route('**/screen-api/api/game/**/rooms/open**', (r) => ok(r, [
    { roomId: 801, roomNo: '619420', seatedCount: 3, ruleSummary: '红中麻将 · 8 局' }
  ]))
  await context.route('**/screen-api/api/game/**/rooms/active**', (r) => ok(r, []))
  await context.route('**/screen-api/api/game/**/invites/pending**', (r) => ok(r, []))
  await context.route('**/screen-api/api/im/federation/me**', (r) => ok(r, { discoverable: true }))
}

test('APP 透明状态栏下壁纸铺满，群聊标题避开挖孔，键盘缩高不重复扣减', { timeout: 60000 }, async t => {
  const context = await run.browser.newContext({
    viewport: { width: 390, height: 844 }, deviceScaleFactor: 3, isMobile: true, hasTouch: true,
    userAgent: 'Android YunmenhuApp/1.8.1', reducedMotion: 'reduce'
  })
  t.after(() => context.close())
  await installPortalMotionFixtures(context, { baseUrl: run.baseUrl })
  await installExtraVeqnixFixtures(context)
  await context.addInitScript(() => {
    window.Yunmenhu = {
      postMessage(raw) {
        const { type, id, immersive } = JSON.parse(raw)
        const reply = { type, id, ok: true }
        if (type === 'hello') Object.assign(reply, { protocol: 1, capabilities: ['statusBar', 'ready'] })
        if (type === 'statusBar' && immersive) reply.topPx = 126
        queueMicrotask(() => this.onmessage?.({ data: JSON.stringify(reply) }))
      }
    }
  })
  const group = { groupId: 18, groupName: '项目群', memberCount: 14, myRole: 1, lastMessageId: 900 }
  const records = Array.from({ length: 20 }, (_, i) => ({
    msgId: 881 + i, groupId: 18, senderId: 602, msgType: 1, status: 1, content: '测试消息 ' + i,
    mentionList: [], sendTime: '2026-12-25 11:56:00.000'
  }))
  await context.route('**/api/im/groups/conversations**', r => r.fulfill({ json: { code: 200, data: [group] } }))
  await context.route('**/api/im/groups/18/messages**', r => r.fulfill({ json: { code: 200, data: { records, pageNum: 1, hasMore: false } } }))
  const page = await context.newPage()
  page.setDefaultTimeout(15000)
  await page.goto(run.baseUrl + '/chat?groupId=18', { waitUntil: 'domcontentloaded' })
  await page.locator('.chat-window').getByText('测试消息 19').waitFor()
  const box = selector => page.locator(selector).first().boundingBox()
  async function check(top, height) {
    const wash = await box('.vx-wash')
    assert.equal(wash.y, 0)
    assert.equal(wash.height, height)
    const header = await box('.chat-window__header')
    assert.equal(header.y, top)
    const composer = await box('.chat-window__composer')
    assert.ok(Math.abs(composer.y + composer.height - height) <= 1, JSON.stringify(composer))
  }
  await maybeShot(page, 'immersive-chat')
  await check(42, 844)
  assert.equal(await page.locator('.chat-window__header').evaluate(el => getComputedStyle(el, '::before').content), 'none')
  assert.equal(await page.locator('.chat-window__header').evaluate(el => getComputedStyle(el).backdropFilter), 'none')
  assert.match(await page.locator('.chat-window__messages').evaluate(el => getComputedStyle(el).maskImage), /linear-gradient/)
  await page.setViewportSize({ width: 390, height: 520 })
  await page.evaluate(() => window.Yunmenhu.onmessage({ data: JSON.stringify({ type: 'statusBar', topPx: 90 }) }))
  await page.waitForFunction(() => document.querySelector('.chat-window__composer')?.getBoundingClientRect().bottom <= 521)
  await check(30, 520)
  await page.goto(run.baseUrl + '/', { waitUntil: 'domcontentloaded' })
  await page.locator('.vx-tab-top-actions').waitFor()
  assert.ok((await box('.vx-tab-top-actions')).y >= 42)
  assert.equal((await box('.vx-wash')).y, 0)
})

test('PC 桌面端完全隔离不受 veqnix APP 改造影响', { timeout: 60000 }, async (t) => {
  const context = await run.browser.newContext({
    viewport: { width: 1280, height: 800 },
    reducedMotion: 'reduce',
    userAgent: 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/130.0.0.0 Safari/537.36'
  })
  t.after(() => context.close())
  await installPortalMotionFixtures(context, { baseUrl: run.baseUrl })
  await context.route('https://fonts.googleapis.com/**', (r) => r.fulfill({ body: '' }))
  const page = await context.newPage()
  const errors = []
  page.on('pageerror', (e) => errors.push(e.message))

  await page.goto(run.baseUrl + '/', { waitUntil: 'domcontentloaded' })
  await page.locator('.site-header').first().waitFor({ timeout: 15000 })
  assert.equal(await page.evaluate(() => Boolean(document.documentElement.dataset.veqnixApp)), false)
  assert.equal(await page.locator('.vx-shell').count(), 0)
  assert.deepEqual(errors, [])
})

test('veqnix APP 5 个主标签页、外观调色、深浅切换与全部业务二级页无报错无溢出', { timeout: 90000 }, async (t) => {
  const context = await run.browser.newContext({
    viewport: { width: 390, height: 844 },
    hasTouch: true,
    isMobile: true,
    reducedMotion: 'reduce',
    userAgent: 'Android YunmenhuApp/1.5.0'
  })
  t.after(() => context.close())
  await installPortalMotionFixtures(context, { baseUrl: run.baseUrl, richForumPost: true })
  await installExtraVeqnixFixtures(context)
  await context.addInitScript(() => {
    window.Yunmenhu = {
      postMessage(raw) {
        const { id, type } = JSON.parse(raw)
        const reply = { id, type, ok: true }
        if (type === 'hello') Object.assign(reply, { protocol: 1, capabilities: ['ready', 'chatNotifications', 'chatPreview'] })
        if (type === 'chatStatus') Object.assign(reply, { allowed: true, enabled: false, preview: false })
        queueMicrotask(() => this.onmessage?.({ data: JSON.stringify(reply) }))
      }
    }
  })
  await context.route('https://fonts.googleapis.com/**', (r) => r.fulfill({ body: '' }))

  const page = await context.newPage()
  const errors = []
  page.on('pageerror', (e) => errors.push(e.message))

  const assertClean = async (label) => {
    const overflow = await page.evaluate(() => document.documentElement.scrollWidth > window.innerWidth)
    assert.equal(overflow, false, `横向溢出: ${label}`)
    assert.equal(await page.evaluate(() => document.documentElement.dataset.veqnixApp), '1', `缺少 data-veqnix-app: ${label}`)
  }

  // 1. 首页「此刻」 + 5 枚悬浮小岛底栏
  await page.goto(run.baseUrl + '/', { waitUntil: 'domcontentloaded' })
  await page.locator('.vx-shell').waitFor({ timeout: 15000 })
  await page.locator('.vx-tabbar-wrap').waitFor({ timeout: 15000 })
  assert.equal(await page.locator('.vx-tabbar-wrap .vx-tab-btn').count(), 5)
  assert.equal(await page.locator('.site-header__dock').count(), 0)
  await assertClean('now')
  await maybeShot(page, '01-now-light')

  // 2. 切换其余 4 个主标签：消息（交还旧 IM 工作区）/ 论坛 / 游戏 / 我的（全程共享同一枚悬浮小岛底栏）
  await page.locator('.vx-tabbar-wrap .vx-tab-btn', { hasText: '消息' }).click()
  await page.locator('.im-workspace[data-mode="full"]').waitFor({ timeout: 15000 })
  assert.equal(await page.locator('.vx-tabbar-wrap .vx-tab-btn').count(), 5, '消息页应共享 5 枚统一液态玻璃底栏')
  assert.equal(await page.locator('.site-header__dock').count(), 0, '消息页不应渲染旧版底栏')
  assert.equal(await page.evaluate(() => document.documentElement.scrollWidth > window.innerWidth), false, '横向溢出: 消息')
  await maybeShot(page, '02-inbox-light')

  // 从统一底栏切回新壳层论坛/游戏/我的
  await page.locator('.vx-tabbar-wrap .vx-tab-btn', { hasText: '论坛' }).click()
  await page.locator('.vx-forum-page').waitFor({ timeout: 15000 })
  await assertClean('论坛')
  await maybeShot(page, '03-forum-light')

  for (const [label, selector, shot] of [
    ['游戏', '.vx-games-page', '04-games-light'],
    ['我的', '.vx-me-page', '05-me-light']
  ]) {
    await page.locator('.vx-tabbar-wrap .vx-tab-btn', { hasText: label }).click()
    await page.locator(selector).waitFor({ timeout: 15000 })
    await assertClean(label)
    await maybeShot(page, shot)
  }

  // 3. 外观设置：6 预设 + 自定义十六进制色 + 深色模式切换与持久化
  await page.goto(run.baseUrl + '/me?tab=theme', { waitUntil: 'domcontentloaded' })
  await page.locator('.vx-theme-page').waitFor({ timeout: 15000 })
  assert.equal(await page.locator('.vx-preset-btn').count(), 6)
  await maybeShot(page, '06-theme-light')

  // 切换到深色 + 自定义紫罗兰色
  await page.locator('.vx-mode-btn', { hasText: '深色' }).click()
  const hexField = page.locator('.vx-hex-card input')
  await hexField.fill('#7C3AED')
  await page.waitForFunction(() => document.documentElement.dataset.veqnixMode === 'dark')
  const savedTheme = await page.evaluate(() => JSON.parse(localStorage.getItem('veqnix-theme:v1') || '{}'))
  assert.equal(savedTheme.mode, 'dark')
  assert.equal(savedTheme.seed, '#7C3AED')
  assert.equal(await page.evaluate(() => localStorage.getItem('lxq-portal-appearance:v1')), null)
  await assertClean('theme-dark')
  await maybeShot(page, '07-theme-dark')

  // 切回浅色清透蓝继续检查业务页
  await page.locator('.vx-mode-btn', { hasText: '浅色' }).click()
  await page.locator('.vx-preset-btn').first().click()

  // 4. 遍历保留在新壳层的业务二级页（确认无崩溃、无横向溢出、顶栏返回键可用）
  const innerRoutes = [
    ['/jobs', '.vx-jobs-page', '08-jobs'],
    ['/progress', '.vx-apply-page', '09-progress'],
    ['/music', '.vx-music-page', '11-music'],
    ['/subscribe', '.vx-sub-page', '12-subscribe'],
    ['/apply/success/flow-demo-1', '.vx-done-card', 'application-done'],
    ...['gomoku','ddz','nms','werewolf'].map(game => ['/game/' + game, '.vx-lobby-page', 'gm-lobby-' + game]),
    ['/game/mahjong', '.vx-lobby-page', '14-lobby'],
    ['/me?tab=profile', '.vx-profile-page', '16-profile'],
    ['/me?tab=notice', '.vx-notice-page', '17-notice'],
    ['/me?tab=settings', '.vx-settings-page', '18-settings'],
    ['/me?tab=security', '.vx-security-page', '19-security'],
    ['/me?tab=updates', '.vx-legal-page', 'more-versions']
  ]
  for (const [url, selector, shot] of innerRoutes) {
    await page.goto(run.baseUrl + url, { waitUntil: 'domcontentloaded' })
    await page.locator(selector).waitFor({ timeout: 15000 })
    assert.equal(await page.locator('.vx-tabbar-wrap').count(), 0, `二级页不应显示底栏: ${url}`)
    await assertClean(url)
    if (shot) await maybeShot(page, shot)
  }

  // 4b. 游戏房间和战绩统一由新壳层承接，聊天/简历/智能助手仍保留旧实现
  const legacyRoutes = [
    ['/my-resumes', '.site-layout .empty-state, .site-layout .resume-list'],
    ['/assistant', '.site-layout .assistant-page']
  ]
  for (const [url, selector] of legacyRoutes) {
    await page.goto(run.baseUrl + url, { waitUntil: 'domcontentloaded' })
    await page.locator(selector).first().waitFor({ timeout: 15000 })
    assert.equal(await page.evaluate(() => document.documentElement.dataset.veqnixLegacy), '1', `缺少 data-veqnix-legacy: ${url}`)
    if (url === '/assistant') await maybeShot(page,'assistant')
    assert.equal(await page.locator('.vx-shell').count(), 0, `旧路由不应挂载新壳层: ${url}`)
  }

  for (const url of ['/game/mahjong/history', '/game/ddz/history', '/game/gomoku/history', '/game/nms/history', '/game/werewolf/history']) {
    await page.goto(run.baseUrl + url, { waitUntil: 'domcontentloaded' })
    await page.locator('.vx-record-page').waitFor({ timeout: 15000 })
    await maybeShot(page,'gm-history-' + url.split('/')[2])
    assert.equal(await page.evaluate(() => document.documentElement.dataset.veqnixLegacy || ''), '')
  }

  // 切回新壳层后应清除旧主题属性并恢复 data-veqnix-app
  await page.goto(run.baseUrl + '/me?tab=security', { waitUntil: 'domcontentloaded' })
  await page.locator('.vx-security-page').waitFor({ timeout: 15000 })
  assert.equal(await page.evaluate(() => ({
    app: document.documentElement.dataset.veqnixApp,
    legacy: document.documentElement.dataset.veqnixLegacy,
    portalTheme: document.documentElement.dataset.portalTheme,
    gameShell: document.documentElement.dataset.gameShell
  })).then((r) => JSON.stringify(r)), JSON.stringify({ app: '1' }))

  // 5. 账户安全页确认不含微信绑定入口，包含 QQ、Google 与登录设备
  const secText = await page.locator('.vx-security-page').textContent().catch(() => '')
  if (!secText) {
    await page.goto(run.baseUrl + '/me?tab=security', { waitUntil: 'domcontentloaded' })
    await page.locator('.vx-security-page').waitFor({ timeout: 15000 })
  }
  const securityBody = await page.locator('.vx-security-page').innerText()
  assert.ok(securityBody.includes('QQ'))
  assert.ok(securityBody.includes('Google'))
  assert.ok(securityBody.includes('登录设备'))
  assert.equal(securityBody.includes('微信'), false, '安全页不应包含微信')
  await page.waitForFunction(() => {
    const imgs = [...document.querySelectorAll('.vx-security-page .vx-m-ic.is-brand img.vx-brand-logo')]
    return imgs.length === 2 && imgs.every((img) => img.complete && img.naturalWidth > 0)
  }, { timeout: 10000 })
  const secBrandLogos = await page.locator('.vx-security-page .vx-m-ic.is-brand img.vx-brand-logo').evaluateAll(
    (imgs) => imgs.map((img) => ({ src: img.getAttribute('src') || '', complete: img.complete, w: img.naturalWidth }))
  )
  assert.equal(secBrandLogos.length, 2, '账户安全页应展示 QQ 与 Google 第三方官方 Logo')
  for (const logo of secBrandLogos) {
    assert.ok(logo.src && logo.complete && logo.w > 0, `第三方 Logo 应加载成功: ${JSON.stringify(logo)}`)
  }

  assert.deepEqual(errors, [])
})

test('veqnix APP 进入群聊后清除未读并上报已读，离开后重新累计', { timeout: 60000 }, async (t) => {
  const context = await run.browser.newContext({
    viewport: { width: 390, height: 844 },
    hasTouch: true,
    isMobile: true,
    reducedMotion: 'reduce',
    userAgent: 'Android YunmenhuApp/1.5.0'
  })
  t.after(() => context.close())
  await installPortalMotionFixtures(context, { baseUrl: run.baseUrl })
  await installExtraVeqnixFixtures(context)
  await context.route('https://fonts.googleapis.com/**', (r) => r.fulfill({ body: '' }))
  const group = { groupId: 18, groupName: '项目群', memberCount: 3, myRole: 3, unreadCount: 2, lastMessageId: 900, lastMessageTime: '2026-12-25 11:55:00.000' }
  const message = (msgId, content) => ({ msgId, groupId: 18, senderId: 602, msgType: 1, status: 1, content, mentionList: [], sendTime: '2026-12-25 11:56:00.000' })
  await context.route('**/api/im/groups/conversations**', (r) => r.fulfill({ json: { code: 200, data: [group] } }))
  await context.route('**/api/im/groups/18/messages**', (r) => r.fulfill({ json: { code: 200, data: { records: [message(900, '看一下这条')], pageNum: 1, hasMore: false } } }))
  const reads = []
  let chatSocket
  await context.route('**/api/im/groups/18/read', (r) => {
    reads.push('http')
    return r.fulfill({ json: { code: 200, data: {} } })
  })
  await context.routeWebSocket('**/ws/chat', (socket) => {
    chatSocket = socket
    socket.onMessage((raw) => { if (JSON.parse(raw).type === 'group_read') reads.push('socket') })
    socket.send(JSON.stringify({ type: 'ready', data: { userId: 101 } }))
  })
  const waitReads = async (count) => {
    for (let i = 0; i < 100 && reads.length < count; i++) await new Promise((resolve) => setTimeout(resolve, 50))
    assert.equal(reads.length, count)
  }

  const page = await context.newPage()
  await page.goto(run.baseUrl + '/chat', { waitUntil: 'domcontentloaded' })
  const row = page.locator('.chat-sidebar').getByText('项目群').last()
  await row.waitFor({ timeout: 15000 })
  await row.click()
  await page.locator('.chat-window').getByText('看一下这条').waitFor({ timeout: 15000 })
  await waitReads(1)

  chatSocket.send(JSON.stringify({ type: 'group_message', data: message(901, '正在看时收到') }))
  await page.locator('.chat-window').getByText('正在看时收到').waitFor()
  await waitReads(2)

  await page.locator('.chat-window__back').click()
  await page.locator('.vx-tabbar-wrap .vx-tab-btn', { hasText: '此刻' }).click()
  await page.locator('.vx-tabbar-wrap').waitFor()
  assert.equal(await page.locator('.vx-tab-badge').count(), 0)
  chatSocket.send(JSON.stringify({ type: 'group_message', data: message(902, '离开后收到') }))
  await page.locator('.vx-tab-badge').waitFor()
  assert.equal(reads.length, 2)
})

test('veqnix APP 登录页品牌为 veqnix，仅含 QQ 登录与 Google 登录（不含微信）', { timeout: 60000 }, async (t) => {
  const context = await run.browser.newContext({
    viewport: { width: 390, height: 844 },
    hasTouch: true,
    isMobile: true,
    reducedMotion: 'reduce',
    userAgent: 'Android YunmenhuApp/1.5.0'
  })
  t.after(() => context.close())
  await installPortalMotionFixtures(context, { baseUrl: run.baseUrl, guest: true })
  await installExtraVeqnixFixtures(context)
  await context.route('https://fonts.googleapis.com/**', (r) => r.fulfill({ body: '' }))

  const page = await context.newPage()
  const errors = []
  page.on('pageerror', (e) => errors.push(e.message))

  await page.goto(run.baseUrl + '/login', { waitUntil: 'domcontentloaded' })
  await page.locator('.vx-login').waitFor({ timeout: 15000 })
  const text = await page.locator('.vx-login').innerText()
  assert.ok(text.includes('veqnix'))
  assert.match(text, /QQ (?:网页)?登录/)
  assert.ok(text.includes('Google 登录'))
  assert.equal(text.includes('微信'), false, '登录页不应包含微信登录')
  await page.waitForFunction(() => {
    const imgs = [...document.querySelectorAll('.vx-login-social img.vx-brand-logo')]
    return imgs.length === 2 && imgs.every((img) => img.complete && img.naturalWidth > 0)
  }, { timeout: 10000 })
  const loginBrandLogos = await page.locator('.vx-login-social img.vx-brand-logo').evaluateAll(
    (imgs) => imgs.map((img) => ({ src: img.getAttribute('src') || '', complete: img.complete, w: img.naturalWidth }))
  )
  assert.equal(loginBrandLogos.length, 2, '登录页应保留 QQ 与 Google 第三方官方 Logo')
  for (const logo of loginBrandLogos) {
    assert.ok(logo.src && logo.complete && logo.w > 0, `登录页第三方 Logo 应加载成功: ${JSON.stringify(logo)}`)
  }
  await maybeShot(page, '00-login-light')
  assert.deepEqual(errors, [])
})

test('veqnix APP 壳层基础设施：路由懒加载隔离、无滚动重渲染、无旧视图转场、返回键浮层栈、搜索覆盖保活与 SVG 唯一 ID', { timeout: 90000 }, async (t) => {
  const context = await run.browser.newContext({
    viewport: { width: 390, height: 844 },
    hasTouch: true,
    isMobile: true,
    reducedMotion: 'no-preference',
    userAgent: 'Android YunmenhuApp/1.5.0'
  })
  t.after(() => context.close())
  await installPortalMotionFixtures(context, { baseUrl: run.baseUrl, richForumPost: true })
  await installExtraVeqnixFixtures(context)
  await context.addInitScript(() => {
    window.Yunmenhu = {
      postMessage(raw) {
        const { id, type } = JSON.parse(raw)
        const reply = { id, type, ok: true }
        if (type === 'hello') Object.assign(reply, { protocol: 1, capabilities: ['ready', 'chatNotifications', 'chatPreview'] })
        if (type === 'chatStatus') Object.assign(reply, { allowed: true, enabled: false, preview: false })
        queueMicrotask(() => this.onmessage?.({ data: JSON.stringify(reply) }))
      }
    }
  })
  await context.route('https://fonts.googleapis.com/**', (r) => r.fulfill({ body: '' }))

  const page = await context.newPage()
  const errors = []
  const loadedUrls = []
  page.on('pageerror', (e) => errors.push(e.message))
  page.on('request', (req) => loadedUrls.push(new URL(req.url()).pathname))

  await page.goto(run.baseUrl + '/', { waitUntil: 'domcontentloaded' })
  await page.locator('.vx-now-page').waitFor({ timeout: 15000 })

  // 1.15 检查所有 VxGlassIcon 的 clipPath id 全局唯一
  const dupIds = await page.evaluate(() => {
    const ids = [...document.querySelectorAll('.vx-glass-icon clipPath[id]')].map((el) => el.id)
    return ids.length - new Set(ids).size
  })
  assert.equal(dupIds, 0, 'VxGlassIcon clipPath id 不应重复')

  // 1.1 & 1.4 路由导航不触发旧视图转场，不请求旧页面分包（未交还旧实现的路由）
  let sawPortalTransition = false
  await page.evaluate(() => {
    window.__sawPortalTransition = false
    const mo = new MutationObserver(() => {
      if (document.documentElement.dataset.portalRouteTransition) window.__sawPortalTransition = true
    })
    mo.observe(document.documentElement, { attributes: true, attributeFilter: ['data-portal-route-transition'] })
  })

  for (const [label, sel] of [
    ['论坛', '.vx-forum-page'],
    ['游戏', '.vx-games-page'],
    ['我的', '.vx-me-page'],
    ['此刻', '.vx-now-page']
  ]) {
    await page.locator('.vx-tabbar-wrap .vx-tab-btn', { hasText: label }).click()
    await page.locator(sel).waitFor({ timeout: 15000 })
  }

  sawPortalTransition = await page.evaluate(() => Boolean(window.__sawPortalTransition))
  assert.equal(sawPortalTransition, false, 'App 内不应激活旧 document.startViewTransition')

  // 确认未加载任何非交还的旧页面模块（ForumListPage / GameCenterPage / UserCenter / PositionList）
  const leakedLegacyPages = loadedUrls.filter((u) => /\/src\/screen\/pages\/(?:candidate\/HomePage|candidate\/PositionList|forum\/ForumListPage|forum\/PostDetailPage|game\/GameCenterPage|UserCenter)\.vue/.test(u))
  assert.deepEqual(leakedLegacyPages, [], `不应下载旧门户页面分包: ${leakedLegacyPages.join(', ')}`)

  // 1.8 打开 VxSheet 弹层后按返回键只关弹层，URL 不退回上一页
  await page.locator('.vx-tabbar-wrap .vx-tab-btn', { hasText: '游戏' }).click()
  await page.locator('.vx-games-page').waitFor({ timeout: 15000 })
  await page.getByRole('button', { name: '输入房间号加入' }).click()
  await page.locator('.vx-sheet-panel').waitFor({ timeout: 5000 })
  const prevented = await page.evaluate(() => !window.dispatchEvent(new CustomEvent('yunmenhu:back', { cancelable: true })))
  assert.equal(prevented, true, '弹层应拦截返回键')
  await page.locator('.vx-sheet-panel').waitFor({ state: 'hidden', timeout: 5000 })
  assert.equal(new URL(page.url()).pathname, '/game', '关闭弹层后不应退回上一页')

  // 1.9 搜索作为覆盖层，打开并关闭后底层页面保持挂载不重建
  await page.locator('.vx-tabbar-wrap .vx-tab-btn', { hasText: '此刻' }).click()
  await page.locator('.vx-now-page').waitFor({ timeout: 15000 })
  await page.evaluate(() => { document.querySelector('.vx-now-page').dataset.vxKeepMarker = 'alive' })
  await page.getByRole('button', { name: '搜索' }).click()
  await page.locator('.vx-search-page').waitFor({ timeout: 5000 })
  await page.evaluate(() => window.dispatchEvent(new CustomEvent('yunmenhu:back', { cancelable: true })))
  await page.locator('.vx-search-page').waitFor({ state: 'hidden', timeout: 5000 })
  assert.equal(await page.evaluate(() => document.querySelector('.vx-now-page')?.dataset.vxKeepMarker), 'alive', '关闭搜索后原页面不应重建')

  // 1.2 滚动不透传 scroll-top / online 属性，不触发多余重渲染
  await page.goto(run.baseUrl + '/jobs', { waitUntil: 'domcontentloaded' })
  await page.locator('.vx-jobs-page').waitFor({ timeout: 15000 })
  const scrollCheck = await page.evaluate(async () => {
    const scroller = document.querySelector('.vx-scroller')
    const pageEl = document.querySelector('.vx-jobs-page')
    let attrMutations = 0
    const mo = new MutationObserver(() => { attrMutations++ })
    mo.observe(pageEl, { attributes: true })
    for (let i = 1; i <= 40; i++) {
      scroller.scrollTop = 100 + i * 5
      scroller.dispatchEvent(new Event('scroll'))
    }
    await new Promise((r) => requestAnimationFrame(() => requestAnimationFrame(r)))
    mo.disconnect()
    return {
      hasScrollTopAttr: pageEl.hasAttribute('scroll-top'),
      hasOnlineAttr: pageEl.hasAttribute('online'),
      attrMutations
    }
  })
  assert.equal(scrollCheck.hasScrollTopAttr, false, '.vx-page 不应出现透传的 scroll-top 属性')
  assert.equal(scrollCheck.hasOnlineAttr, false, '.vx-page 不应出现透传的 online 属性')
  assert.equal(scrollCheck.attrMutations, 0, '滚动不应修改页面根元素属性')

  assert.deepEqual(errors, [])
})

test('veqnix APP 全局搜索字段映射、离线错误态、职位缓存、账号隔离与消息定位', { timeout: 60000 }, async (t) => {
  const context = await run.browser.newContext({
    viewport: { width: 390, height: 844 },
    hasTouch: true,
    isMobile: true,
    reducedMotion: 'reduce',
    userAgent: 'Android YunmenhuApp/1.5.0'
  })
  t.after(() => context.close())
  await installPortalMotionFixtures(context, { baseUrl: run.baseUrl, richForumPost: true })
  await installExtraVeqnixFixtures(context)
  await context.addInitScript(() => {
    window.Yunmenhu = {
      postMessage(raw) {
        const { id, type } = JSON.parse(raw)
        const reply = { id, type, ok: true }
        if (type === 'hello') Object.assign(reply, { protocol: 1, capabilities: ['ready', 'chatNotifications', 'chatPreview'] })
        if (type === 'chatStatus') Object.assign(reply, { allowed: true, enabled: false, preview: false })
        queueMicrotask(() => this.onmessage?.({ data: JSON.stringify(reply) }))
      }
    }
  })
  await context.route('https://fonts.googleapis.com/**', (r) => r.fulfill({ body: '' }))

  let posCalls = 0
  await context.route('**/screen-api/resume/api/positions/enabled**', (route) => {
    const url = new URL(route.request().url())
    if (!url.searchParams.has('limit')) posCalls++
    return route.fulfill({ json: { code: 200, data: [{ id: 41, name: '交互设计师', company: '云门户', city: '上海', category: '设计', salaryRange: '20-30K' }] } })
  })
  await context.route('**/screen-api/api/im/messages/search/global**', (route) => route.fulfill({
    json: {
      code: 200,
      data: {
        items: [{
          msgId: 9001,
          conversationId: '101',
          conversationName: '林雾',
          senderName: '林雾',
          matchedText: JSON.stringify({ text: '今晚九点一起开黑吗' }),
          sendTime: '2026-12-25T10:30:00'
        }]
      }
    }
  }))

  const page = await context.newPage()
  const errors = []
  page.on('pageerror', (e) => errors.push(e.message))

  await page.goto(run.baseUrl + '/', { waitUntil: 'domcontentloaded' })
  await page.locator('.vx-now-page').waitFor({ timeout: 15000 })
  await page.getByRole('button', { name: '搜索' }).click()
  const input = page.getByRole('searchbox', { name: '全局搜索' })
  await input.waitFor({ timeout: 5000 })

  // 第一次搜索：验证 ImSearchHitVO 字段渲染且引用 JSON 不原样显示
  await input.fill('开黑')
  await input.press('Enter')
  await page.locator('.vx-chat-hits .vx-hit-row').first().waitFor({ timeout: 10000 })
  const hitText = await page.locator('.vx-chat-hits .vx-hit-row').first().innerText()
  assert.ok(hitText.includes('林雾'), `应显示会话/发送者名称, actual: ${JSON.stringify(hitText)}`)
  assert.ok(hitText.includes('今晚九点一起开黑吗'), '引用 JSON 应提取为纯文本摘要')
  assert.equal(hitText.includes('{"text"'), false, '不应原样显示 JSON')
  assert.ok(/\d{2}:\d{2}|昨天|\d+\/\d+/.test(hitText), '应显示 sendTime 时间')

  // 验证账号隔离的最近搜索键（包含 userId 而不是无账号全局键）
  const recentKeys = await page.evaluate(() => Object.keys(localStorage).filter((k) => k.startsWith('veqnix-recent-search:v1:')))
  assert.ok(recentKeys.length >= 1, '最近搜索应按账号 userId 隔离存储')
  assert.equal(await page.evaluate(() => localStorage.getItem('veqnix-recent-search:v1')), null)

  // 第二次搜索不应重复拉取全量职位列表
  await input.fill('设计')
  await input.press('Enter')
  await page.locator('.vx-job-hits .vx-job-hit').first().waitFor({ timeout: 10000 })
  assert.equal(posCalls, 1, '职位列表应被缓存，不应每次搜索重拉')

  assert.deepEqual(errors, [])
})

test('veqnix APP 论坛/发帖/详情/动态：真实作者昵称、删帖删评二次确认、发帖返回防丢稿、灯箱返回键、状态保持与动态分页', { timeout: 90000 }, async (t) => {
  const context = await run.browser.newContext({
    viewport: { width: 390, height: 844 },
    hasTouch: true,
    isMobile: true,
    reducedMotion: 'reduce',
    userAgent: 'Android YunmenhuApp/1.5.0'
  })
  t.after(() => context.close())
  await installPortalMotionFixtures(context, { baseUrl: run.baseUrl, richForumPost: true })
  await installExtraVeqnixFixtures(context)
  await context.addInitScript(() => {
    window.Yunmenhu = {
      postMessage(raw) {
        const { id, type } = JSON.parse(raw)
        const reply = { id, type, ok: true }
        if (type === 'hello') Object.assign(reply, { protocol: 1, capabilities: ['ready', 'chatNotifications', 'chatPreview'] })
        if (type === 'chatStatus') Object.assign(reply, { allowed: true, enabled: false, preview: false })
        queueMicrotask(() => this.onmessage?.({ data: JSON.stringify(reply) }))
      }
    }
  })
  await context.route('https://fonts.googleapis.com/**', (r) => r.fulfill({ body: '' }))

  let deletedPostCalled = 0
  let deletedCommentCalled = 0
  const ownPost = {
    postId: 91,
    userId: 501,
    nickName: '林清',
    userName: 'linqing',
    avatar: '',
    title: '周末一起去爬山',
    content: '## 路线说明\n\n从山脚出发两小时登顶。',
    commentCount: 2,
    likeCount: 5,
    createTime: '2026-12-24T12:00:00',
    attachments: [
      { kind: 'image', url: '/images/forum-cover.svg', name: '1.svg' },
      { kind: 'image', url: '/images/forum-cover.svg', name: '2.svg' }
    ]
  }
  const commentsData = [
    {
      commentId: 301,
      userId: 501,
      nickName: '林清',
      floor: 1,
      content: '准备好了吗',
      createTime: '2026-12-24T12:30:00',
      replies: [
        { commentId: 302, userId: 701, nickName: '小满', rootCommentId: 301, content: '已就绪', createTime: '2026-12-24T12:35:00' }
      ]
    }
  ]

  await context.route('**/screen-api/forum/browse/posts/91', (route) => route.fulfill({ json: { code: 200, data: ownPost } }))
  await context.route('**/screen-api/forum/browse/posts/91/comments**', (route) => route.fulfill({
    json: { code: 200, data: { records: commentsData, total: 1 } }
  }))
  await context.route('**/screen-api/forum/posts/91', (route) => {
    if (route.request().method() === 'DELETE') {
      deletedPostCalled++
      return route.fulfill({ json: { code: 200, data: null } })
    }
    return route.fallback()
  })
  await context.route('**/screen-api/forum/posts/91/comments/301', (route) => {
    if (route.request().method() === 'DELETE') {
      deletedCommentCalled++
      return route.fulfill({ json: { code: 200, data: null } })
    }
    return route.fallback()
  })

  // 25 条动态用于测试分页加载更多
  const manyMoments = Array.from({ length: 25 }, (_, i) => ({
    postId: 500 + i,
    userId: 501,
    nickName: '林清',
    title: `动态记录 #${i + 1}`,
    content: '日常碎片',
    commentCount: i,
    likeCount: 1,
    createTime: '2026-12-24T10:00:00',
    attachments: []
  }))
  await context.route('**/screen-api/forum/browse/posts?**', (route) => {
    const u = new URL(route.request().url())
    if (u.searchParams.get('userId') === '501') {
      const pageNum = Number(u.searchParams.get('pageNum') || 1)
      const pageSize = Number(u.searchParams.get('pageSize') || 20)
      const start = (pageNum - 1) * pageSize
      return route.fulfill({ json: { code: 200, data: { records: manyMoments.slice(start, start + pageSize), total: manyMoments.length } } })
    }
    return route.fallback()
  })

  const page = await context.newPage()
  const errors = []
  page.on('pageerror', (e) => errors.push(e.message))

  // 1. 首页「大家在聊」与论坛列表均显示真实昵称而非「站友」
  await page.goto(run.baseUrl + '/', { waitUntil: 'domcontentloaded' })
  await page.locator('.vx-now-page').waitFor({ timeout: 15000 })
  await page.locator('.vx-hero-post').waitFor({ timeout: 10000 })
  const nowText = await page.locator('.vx-now-page').innerText()
  assert.equal(nowText.includes('站友'), false, '首页热帖不应把真实作者显示为「站友」')

  await page.locator('.vx-tabbar-wrap .vx-tab-btn', { hasText: '论坛' }).click()
  await page.locator('.vx-forum-page').waitFor({ timeout: 15000 })
  await page.locator('.vx-forum-hero').waitFor({ timeout: 10000 })
  const forumText = await page.locator('.vx-forum-page').innerText()
  assert.equal(forumText.includes('站友'), false, '论坛列表不应把真实作者显示为「站友」')

  // 切到「最新」，进入帖子再返回应保持在「最新」tab
  await page.locator('.vx-forum-seg button', { hasText: '最新' }).click()
  await page.waitForURL(/scope=latest/)
  await page.locator('.vx-forum-hero').waitFor({ timeout: 10000 })
  await page.locator('.vx-forum-hero').click()
  await page.locator('.vx-post-title').waitFor({ timeout: 15000 })

  // 2. 详情页解析 ## 为标题锚点
  assert.equal(await page.locator('#post-section-1').textContent().then((s) => s?.trim()), '路线说明')

  // 3. 删评论先弹确认（含级联回复数），取消后不发 DELETE
  await page.locator('.vx-comment-floor .vx-text-op.is-danger').first().click()
  const sheet = page.locator('.vx-sheet-panel')
  await sheet.waitFor({ timeout: 5000 })
  assert.ok((await sheet.innerText()).includes('1 条回复'), '删楼层确认应提示级联删除回复数')
  await sheet.getByRole('button', { name: '取消' }).click()
  await sheet.waitFor({ state: 'hidden', timeout: 5000 })
  assert.equal(deletedCommentCalled, 0, '取消删评论不应调用删除接口')

  // 删帖先弹确认，取消后不发 DELETE
  await page.getByRole('button', { name: '更多操作' }).click()
  await sheet.getByRole('button', { name: '删除这篇帖子' }).click()
  await page.locator('.vx-sheet-panel', { hasText: '删除这篇帖子？' }).waitFor({ timeout: 5000 })
  await page.locator('.vx-sheet-panel').getByRole('button', { name: '取消' }).click()
  await page.locator('.vx-sheet-panel').waitFor({ state: 'hidden', timeout: 5000 })
  assert.equal(deletedPostCalled, 0, '取消删帖不应调用删除接口')

  await page.locator('.vx-post-hero').scrollIntoViewIfNeeded()
  await maybeShot(page, 'more-article')
  // 4. 打开 ImageLightbox 灯箱，按返回键只关灯箱不离页
  await page.locator('.vx-post-hero').click()
  await page.locator('dialog.image-lightbox[open]').waitFor({ timeout: 5000 })
  await page.evaluate(() => window.dispatchEvent(new CustomEvent('yunmenhu:back', { cancelable: true })))
  await page.locator('dialog.image-lightbox[open]').waitFor({ state: 'hidden', timeout: 5000 })
  assert.equal(new URL(page.url()).pathname, '/forum/91', '关闭灯箱后应留在帖子详情页')

  // 返回论坛保持「最新」分段
  await page.getByRole('button', { name: '返回论坛' }).click()
  await page.locator('.vx-forum-page').waitFor({ timeout: 15000 })
  assert.equal(await page.locator('.vx-forum-seg button[aria-selected="true"]').textContent().then((s) => s?.trim()), '最新')

  // 5. 发帖页输入内容后按返回键先弹「放弃编辑？」
  await page.getByRole('button', { name: '发帖' }).click()
  await page.locator('.vx-compose-page').waitFor({ timeout: 15000 })
  await page.getByLabel('帖子标题').fill('测试防丢稿标题')
  await page.evaluate(() => window.dispatchEvent(new CustomEvent('yunmenhu:back', { cancelable: true })))
  await page.locator('.vx-sheet-panel', { hasText: '放弃编辑？' }).waitFor({ timeout: 5000 })
  await page.locator('.vx-sheet-panel').getByRole('button', { name: '继续编辑' }).click()
  await page.locator('.vx-sheet-panel').waitFor({ state: 'hidden', timeout: 5000 })
  assert.equal(await page.getByLabel('帖子标题').inputValue(), '测试防丢稿标题', '取消放弃后草稿应保留')
  await page.evaluate(() => window.dispatchEvent(new CustomEvent('yunmenhu:back', { cancelable: true })))
  await page.locator('.vx-sheet-panel').getByRole('button', { name: '放弃并离开' }).click()
  await page.locator('.vx-forum-page').waitFor({ timeout: 10000 })

  // 6. 个人动态超过 20 条可加载更多
  await page.goto(run.baseUrl + '/moments/501', { waitUntil: 'domcontentloaded' })
  await page.locator('.vx-moments').waitFor({ timeout: 15000 })
  assert.ok((await page.locator('.vx-mo-count').innerText()).includes('25'))
  assert.equal(await page.locator('.vx-tl-item').count(), 20)
  await maybeShot(page, 'more-moments')
  await page.getByRole('button', { name: '加载更早动态' }).click()
  await page.waitForFunction(() => document.querySelectorAll('.vx-tl-item').length === 25)

  assert.deepEqual(errors, [])
})

test('veqnix APP 游戏中心、大厅切游戏防串台、规则补齐与牌桌/战绩统一新实现', { timeout: 90000 }, async (t) => {
  const context = await run.browser.newContext({
    viewport: { width: 390, height: 844 },
    hasTouch: true,
    isMobile: true,
    reducedMotion: 'reduce',
    userAgent: 'Android YunmenhuApp/1.5.0'
  })
  t.after(() => context.close())
  await installPortalMotionFixtures(context, { baseUrl: run.baseUrl })
  await installExtraVeqnixFixtures(context)
  await context.route('https://fonts.googleapis.com/**', (r) => r.fulfill({ body: '' }))

  // 模拟五子棋活跃房延迟返回，测试快速从五子棋切麻将时不会串台
  let releaseSlowGomoku
  const slowGomoku = new Promise((resolve) => { releaseSlowGomoku = resolve })
  await context.route('**/screen-api/api/game/rooms/active**', async (route) => {
    await slowGomoku
    return route.fulfill({ json: { code: 200, data: [{ roomId: 777, roomNo: 'GO-777' }] } })
  })
  await context.route('**/screen-api/api/game/mahjong/rooms/open**', (route) => route.fulfill({
    json: {
      code: 200,
      data: [{
        roomId: 801,
        roomNo: 'MJ-801',
        seats: [
          { seatNo: 0, userId: 101, nickName: '阿哲', owner: true },
          { seatNo: 1, userId: 102, nickName: '小满' },
          { seatNo: 2, userId: 103, nickName: '林雾' }
        ]
      }]
    }
  }))
  let responding = false
  let nmsActionPayload = null
  let resolveNmsAction
  const nmsActionReady = new Promise((resolve) => { resolveNmsAction = resolve })
  await context.routeWebSocket('**/ws/game**', (ws) => {
    ws.onMessage((raw) => {
      try {
        const msg = JSON.parse(String(raw))
        if (msg?.type === 'nms_action') {
          nmsActionPayload = msg.data || msg
          resolveNmsAction?.(nmsActionPayload)
        }
      } catch { /* ignore */ }
    })
  })
  await context.route('**/screen-api/api/game/rooms/41', (route) => route.fulfill({
    json: {
      code: 200,
      data: {
        roomId: 41, roomNo: 'GO41', status: 'PLAYING', blackPlayerId: 501, whitePlayerId: 502, myColor: 1, currentTurn: 1, moveCount: 0,
        board: Array.from({ length: 15 }, () => Array(15).fill(0))
      }
    }
  }))
  await context.route('**/screen-api/api/game/mahjong/rooms/42', (route) => route.fulfill({
    json: {
      code: 200,
      data: {
        roomId: 42, roomNo: 'MJ42', status: 'PLAYING', phase: 'PLAY', mySeat: 0, myTurn: true, poolSize: 112, rule: { includeHonors: false },
        seats: [0, 1, 2, 3].map((i) => ({ seatNo: i, userId: 501 + i, nickName: `雀友${i}`, discards: [], melds: [], handCount: 13 })),
        myHand: ['1m', '2m', '3m', 'zhong']
      }
    }
  }))
  await context.route('**/screen-api/api/game/werewolf/rooms/43', (route) => route.fulfill({
    json: {
      code: 200,
      data: {
        roomId: 43, roomNo: 'WF43', status: 'PLAYING', phase: 'NIGHT_WOLF', phaseName: '狼人行动', day: 1, aliveCount: 6, mySeat: 0, myRole: 'VILLAGER',
        rule: { playerCount: 6 },
        seats: [0, 1, 2, 3, 4, 5].map((i) => ({ seatNo: i, userId: 501 + i, nickName: `玩家${i}`, alive: true }))
      }
    }
  }))
  await context.route('**/screen-api/api/game/ddz/rooms/44', (route) => route.fulfill({
    json: {
      code: 200,
      data: {
        roomId: 44, roomNo: 'DDZ44', status: 'PLAYING', mySeat: 0, currentTurn: 0, playerMode: 3, landlordSeat: 0,
        seats: [{ seatNo: 0, userId: 501, nickName: '我', cardCount: 4 }, { seatNo: 1, userId: 502, nickName: '甲', cardCount: 5 }, { seatNo: 2, userId: 503, nickName: '乙', cardCount: 5 }],
        myHand: [0, 1, 2, 3] // 0=♦3(红), 1=♣3(黑), 2=♥3(红), 3=♠3(黑)
      }
    }
  }))
  await context.route('**/screen-api/api/game/nms/rooms/45', (route) => route.fulfill({
    json: {
      code: 200,
      data: {
        roomId: 45, roomNo: 'NMS45', status: 'PLAYING', playerMode: 4, round: 1, phase: 'PLAY', mySeat: 0, myTurn: true,
        myRole: 'EMPLOYEE', myHp: 3, myMoney: 2000,
        seats: [0, 1, 2, 3].map((i) => ({ seatNo: i, userId: 501 + i, nickName: `同事${i}`, alive: true, hp: 3, maxHp: 3, handCount: 4 })),
        myHand: [{ uid: 101, code: 'MO_YU', name: '摸鱼', category: 'BASIC', suit: 'HEARTS', rank: 'A' }],
        prompt: responding ? { kind: 'DODGE', seatNo: 0, playableCards: [101] } : { kind: 'PLAY', seatNo: 0, playableCardUids: [101], targetsByCard: { 101: [] } }
      }
    }
  }))
  await context.route('**/screen-api/api/game/nms/rooms/45/action', async (route) => {
    nmsActionPayload = route.request().postDataJSON()
    resolveNmsAction?.(nmsActionPayload)
    return route.fulfill({
      json: {
        code: 200,
        data: {
          roomId: 45, roomNo: 'NMS45', status: 'PLAYING', playerMode: 4, round: 1, phase: 'PLAY', mySeat: 0, myTurn: true,
          myRole: 'EMPLOYEE', myHp: 3, myMoney: 2000,
          seats: [0, 1, 2, 3].map((i) => ({ seatNo: i, userId: 501 + i, nickName: `同事${i}`, alive: true, hp: 3, maxHp: 3, handCount: 3 })),
          myHand: [], prompt: { kind: 'PLAY', seatNo: 0, playableCardUids: [], targetsByCard: {} }
        }
      }
    })
  })

  const page = await context.newPage()
  const errors = []
  page.on('pageerror', (e) => errors.push(e.message))

  // 1. 游戏中心：等人的房间按 seats 显示真实人数与房主名；战绩入口随所选榜单游戏走
  await page.goto(run.baseUrl + '/game', { waitUntil: 'domcontentloaded' })
  await page.locator('.vx-games-page').waitFor({ timeout: 15000 })
  await page.locator('.vx-open-room').first().waitFor({ timeout: 10000 })
  const openRoomText = await page.locator('.vx-open-room').first().innerText()
  assert.ok(openRoomText.includes('3/4 人'), `应根据 seats 计算真实人数, got: ${openRoomText}`)
  assert.ok(openRoomText.includes('阿哲'), `应显示真实房主昵称而非朋友, got: ${openRoomText}`)

  await page.locator('.vx-lb-chips button', { hasText: '斗地主' }).click()
  await page.locator('.vx-history-link').click()
  await page.waitForURL(/\/game\/ddz\/history/)
  await page.locator('.vx-record-page').waitFor({ timeout: 15000 })

  // 2. 大厅：快速从五子棋切到麻将，URL 同步且慢返回的五子棋房间不会串入麻将列表
  await page.goto(run.baseUrl + '/game/gomoku', { waitUntil: 'domcontentloaded' })
  await page.locator('.vx-lobby-page').waitFor({ timeout: 15000 })
  await page.locator('.vx-game-switcher button[aria-label="红中麻将"]').click()
  await page.waitForURL(/\/game\/mahjong/)
  releaseSlowGomoku()
  await page.locator('.vx-room-card', { hasText: 'MJ-801' }).waitFor({ timeout: 10000 })
  assert.equal(await page.locator('.vx-room-card', { hasText: 'GO-777' }).count(), 0, '旧游戏的慢请求不应污染新游戏的房间列表')

  // 3. 切到牛马杀：确认 5 人与 7 人模式可选
  await page.locator('.vx-game-switcher button[aria-label="牛马杀"]').click()
  await page.waitForURL(/\/game\/nms/)
  assert.equal(await page.locator('.vx-seg-pill', { hasText: '5 人' }).count(), 1)
  assert.equal(await page.locator('.vx-seg-pill', { hasText: '7 人' }).count(), 1)

  // 4. 斗地主牌桌在 App 内走新实现，牌面可见，对局中按返回键先出确认
  await page.goto(run.baseUrl + '/game/ddz/room/44', { waitUntil: 'domcontentloaded' })
  await page.locator('.vx-table-root.is-ddz .vx-pcard').first().waitFor({ timeout: 15000 })
  assert.equal(await page.evaluate(() => document.documentElement.dataset.veqnixLegacy || ''), '')
  assert.equal(await page.locator('.vx-table-root.is-ddz .vx-pcard').count(), 4)
  // 对局中触发安卓返回键：应拦截并弹出离桌确认框，不直接离开房间
  const backPrevented = await page.evaluate(() => !window.dispatchEvent(new CustomEvent('yunmenhu:back', { cancelable: true })))
  assert.equal(backPrevented, true, '对局中按系统返回键应拦截并弹出离桌确认')
  const leaveSheet = page.getByRole('dialog', { name: '离开当前牌桌？' })
  await leaveSheet.waitFor({ timeout: 5000 })
  await leaveSheet.getByRole('button', { name: '继续对局' }).click()
  assert.match(page.url(), /\/game\/ddz\/room\/44/)

  // 5. 牛马杀出牌走 play_card 且 cardUids 为数组
  await page.goto(run.baseUrl + '/game/nms/room/45', { waitUntil: 'domcontentloaded' })
  await page.locator('.vx-nms-hand').waitFor({ timeout: 15000 })
  await page.locator('.vx-nms-hand .vx-nms-card').first().click()
  await page.getByRole('button', { name: /打出/ }).click()
  await Promise.race([nmsActionReady, new Promise((_, reject) => setTimeout(() => reject(new Error('timeout waiting nms_action')), 5000))])
  assert.equal(nmsActionPayload?.action, 'play_card')
  assert.deepEqual(nmsActionPayload?.cardUids, [101])

  responding = true
  const reply = new Promise(resolve => { resolveNmsAction = resolve })
  await page.reload({ waitUntil: 'domcontentloaded' })
  const accept = page.getByRole('button', {name:'是',exact:true})
  await accept.waitFor({timeout:10000})
  assert.ok(await accept.isDisabled())
  await page.locator('.vx-nms-hand .vx-nms-card').first().click()
  await accept.click()
  const answer = await Promise.race([reply, new Promise((_, reject) => setTimeout(() => reject(new Error('timeout waiting nms reply')), 5000))])
  assert.equal(answer.kind, 'reply')
  assert.equal(answer.choice, 'yes')
  assert.deepEqual(answer.cardUids, [101])

  // 6. 其余 3 个牌桌与其余 4 个战绩页均在 App 内走新实现且无 pageerror
  for (const [path, sel] of [
    ['/game/gomoku/room/41', '.vx-table-root.is-gomoku'],
    ['/game/mahjong/room/42', '.vx-table-root.is-mahjong'],
    ['/game/werewolf/room/43', '.vx-table-root.is-werewolf'],
    ['/game/gomoku/history', '.vx-record-page'],
    ['/game/mahjong/history', '.vx-record-page'],
    ['/game/werewolf/history', '.vx-record-page'],
    ['/game/nms/history', '.vx-record-page']
  ]) {
    await page.goto(run.baseUrl + path, { waitUntil: 'domcontentloaded' })
    await page.locator(sel).waitFor({ timeout: 15000 })
  }

  // 返回游戏中心后应清掉 data-game-shell 并恢复新壳层
  await page.goto(run.baseUrl + '/game', { waitUntil: 'domcontentloaded' })
  await page.locator('.vx-games-page').waitFor({ timeout: 15000 })
  assert.equal(await page.evaluate(() => document.documentElement.dataset.gameShell || ''), '')

  assert.deepEqual(errors, [])
})

test('veqnix APP 注册/找回密码载荷对齐、游客服务入口、站内通知铃铛与版本札记', { timeout: 90000 }, async (t) => {
  // 1. 游客态：注册、找回密码、从首页进机会刊和全部服务→进度查询
  const guestCtx = await run.browser.newContext({
    viewport: { width: 390, height: 844 },
    hasTouch: true,
    isMobile: true,
    reducedMotion: 'reduce',
    userAgent: 'Android YunmenhuApp/1.5.0'
  })
  t.after(() => guestCtx.close())
  await installPortalMotionFixtures(guestCtx, { baseUrl: run.baseUrl, guest: true })
  await installExtraVeqnixFixtures(guestCtx)
  await guestCtx.route('https://fonts.googleapis.com/**', (r) => r.fulfill({ body: '' }))

  let registerBody = null
  let resetBody = null
  await guestCtx.route('**/screen-api/auth/register/availability', (r) => r.fulfill({ json: { code: 200, data: { username: true } } }))
  await guestCtx.route('**/screen-api/auth/email/code', (r) => r.fulfill({ json: { code: 200, data: true } }))
  await guestCtx.route('**/screen-api/auth/register', (r) => {
    registerBody = r.request().postDataJSON()
    return r.fulfill({ json: { code: 200, data: {} } })
  })
  await guestCtx.route('**/screen-api/auth/password/reset', (r) => {
    resetBody = r.request().postDataJSON()
    return r.fulfill({ json: { code: 200, data: true } })
  })

  const gPage = await guestCtx.newPage()
  const gErrors = []
  gPage.on('pageerror', (e) => gErrors.push(e.message))

  // 游客从首页直接点常用服务「机会刊」与「全部」→「进度查询」
  await gPage.goto(run.baseUrl + '/', { waitUntil: 'domcontentloaded' })
  await gPage.locator('.vx-home-services').waitFor({ timeout: 15000 })
  const homeIcons = gPage.locator('.vx-hs-grid .vx-glass-icon')
  assert.equal(await homeIcons.count(), 5)
  await gPage.getByRole('button', { name: '编辑常用服务' }).click()
  const editor = gPage.getByRole('dialog', { name: '编辑常用服务' })
  await editor.locator('.vx-ed-slot .vx-glass-icon').first().waitFor()
  const shapes = icons => icons.evaluateAll(nodes => nodes.map(svg => svg.querySelector('clipPath path').getAttribute('d')))
  assert.deepEqual((await shapes(homeIcons)).slice(0, 4), await shapes(editor.locator('.vx-ed-slot .vx-glass-icon')))
  await editor.getByRole('button', { name: '完成' }).click()
  await gPage.locator('.vx-home-services a[href="/jobs"]').click()
  await gPage.locator('.vx-jobs-page').waitFor({ timeout: 15000 })
  await gPage.goto(run.baseUrl + '/', { waitUntil: 'domcontentloaded' })
  await gPage.getByRole('button', { name: '更多服务' }).click()
  await gPage.getByRole('dialog', { name: '全部服务' }).getByRole('button', { name: '进度查询' }).click()
  await gPage.locator('.vx-apply-page').waitFor({ timeout: 15000 })

  // 注册 3 步：第 2 步系统返回先退回第 1 步，最终提交载荷包含 realName/phone/confirmPassword/code
  await gPage.goto(run.baseUrl + '/register', { waitUntil: 'domcontentloaded' })
  await gPage.getByLabel('用户名').fill('newuser99')
  await maybeShot(gPage, 'signup')
  await gPage.getByLabel('真实姓名').fill('林清')
  await gPage.getByLabel('手机号码').fill('13800138000')
  await gPage.getByLabel('邮箱').fill('newuser99@example.com')
  await gPage.getByRole('button', { name: '下一步' }).click()
  await gPage.getByLabel('第 1 位验证码').waitFor({ timeout: 10000 })
  await gPage.evaluate(() => window.dispatchEvent(new CustomEvent('yunmenhu:back', { cancelable: true })))
  await gPage.getByLabel('真实姓名').waitFor({ timeout: 5000 })
  await gPage.getByRole('button', { name: '下一步' }).click()
  await gPage.getByLabel('第 1 位验证码').waitFor({ timeout: 10000 })
  for (let i = 0; i < 6; i++) {
    await gPage.getByLabel(`第 ${i + 1} 位验证码`).fill(String(i + 1))
  }
  await gPage.getByLabel('确认密码').waitFor({ timeout: 10000 })
  await gPage.getByLabel('密码', { exact: true }).fill('Pass12345')
  await gPage.getByLabel('确认密码').fill('Pass12345')
  await gPage.getByRole('button', { name: '完成注册' }).click()
  await gPage.waitForURL(/\/login\?registered=1/, { timeout: 10000 })
  assert.equal(registerBody?.realName, '林清')
  assert.equal(registerBody?.phone, '13800138000')
  assert.equal(registerBody?.confirmPassword, 'Pass12345')
  assert.equal(registerBody?.code, '123456')

  // 找回密码：包含 confirmPassword 与 code
  await gPage.goto(run.baseUrl + '/forgot-password', { waitUntil: 'domcontentloaded' })
  await gPage.getByLabel('绑定邮箱').fill('newuser99@example.com')
  await maybeShot(gPage, 'forgot-password')
  await gPage.getByRole('button', { name: '发验证码' }).click()
  await gPage.getByLabel('邮箱验证码').fill('654321')
  await gPage.getByLabel('新密码', { exact: true }).fill('NewPass123')
  await gPage.getByLabel('确认新密码').fill('NewPass123')
  await gPage.getByRole('button', { name: '重置密码' }).click()
  await gPage.waitForURL(/\/login\?reset=1/, { timeout: 10000 })
  await gPage.getByText('新密码已生效').waitFor()
  await gPage.getByRole('button', { name:'返回登录', exact:true }).click()
  await gPage.waitForURL(/\/login$/)
  assert.equal(resetBody?.confirmPassword, 'NewPass123')
  assert.equal(resetBody?.code, '654321')
  assert.deepEqual(gErrors, [])

  // 2. 登录态：通知铃铛打开、查看变更明细、全部已读；版本札记渲染 releasedAt 与 sections
  const authCtx = await run.browser.newContext({
    viewport: { width: 390, height: 844 },
    hasTouch: true,
    isMobile: true,
    reducedMotion: 'reduce',
    userAgent: 'Android YunmenhuApp/1.5.0'
  })
  t.after(() => authCtx.close())
  await installPortalMotionFixtures(authCtx, { baseUrl: run.baseUrl })
  await installExtraVeqnixFixtures(authCtx)
  await authCtx.route('https://fonts.googleapis.com/**', (r) => r.fulfill({ body: '' }))

  let readAllCalled = 0
  await authCtx.route('**/screen-api/api/im/notify/unread/count', (r) => r.fulfill({ json: { code: 200, data: { total: readAllCalled ? 0 : 2 } } }))
  await authCtx.route('**/screen-api/api/im/notify/list**', (r) => r.fulfill({
    json: {
      code: 200,
      data: {
        pageNum: 1, hasMore: false,
        records: [{
          id: 901, title: '资料已更新', content: '管理员更新了你的部门', read: Boolean(readAllCalled),
          createTime: '2026-12-25T10:00:00',
          changes: [{ label: '部门', oldValue: '研发一组', newValue: '平台架构组' }]
        }]
      }
    }
  }))
  await authCtx.route('**/screen-api/api/im/notify/read-all', (r) => {
    readAllCalled++
    return r.fulfill({ json: { code: 200, data: true } })
  })
  await authCtx.route('**/screen-api/system/release/notes', (r) => r.fulfill({
    json: {
      code: 200,
      data: {
        currentVersion: '1.21.0',
        latestVersion: '1.21.0',
        unreadCount: 0,
        notes: [{
          version: '1.21.0',
          releasedAt: '2026-12-25',
          title: 'veqnix 体验升级',
          summary: '全面优化交互与稳定性',
          read: true,
          sections: [{ type: 'feature', title: '新增', items: ['站内通知铃铛面板'] }]
        }]
      }
    }
  }))

  const aPage = await authCtx.newPage()
  const aErrors = []
  aPage.on('pageerror', (e) => aErrors.push(e.message))

  await aPage.goto(run.baseUrl + '/', { waitUntil: 'domcontentloaded' })
  await aPage.getByRole('button', { name: /站内通知/ }).waitFor({ timeout: 15000 })
  await aPage.getByRole('button', { name: /站内通知/ }).click()
  const notifyDialog = aPage.getByRole('dialog', { name: '站内通知' })
  await notifyDialog.waitFor({ timeout: 5000 })
  await notifyDialog.getByText('资料已更新').click()
  await notifyDialog.getByText('平台架构组').waitFor({ timeout: 5000 })
  await notifyDialog.getByRole('button', { name: '全部已读' }).click()
  await aPage.waitForFunction(() => true)
  assert.equal(readAllCalled, 1)

  await aPage.goto(run.baseUrl + '/me?tab=updates', { waitUntil: 'domcontentloaded' })
  await aPage.locator('.vx-legal-page .vx-note-card time').first().waitFor({ timeout: 15000 })
  const notesText = await aPage.locator('.vx-legal-page').innerText()
  assert.ok(notesText.includes('2026-12-25'), '版本札记应渲染 releasedAt 日期')
  assert.ok(notesText.includes('站内通知铃铛面板'), '版本札记应通过 ReleaseNoteBody 渲染 sections 正文')

  assert.deepEqual(aErrors, [])
})

test('veqnix APP 机会刊/订阅/云音乐修复与筛选流程、简历原生保存、智能助手回挂', { timeout: 90000 }, async (t) => {
  const context = await run.browser.newContext({
    viewport: { width: 390, height: 844 },
    hasTouch: true,
    isMobile: true,
    reducedMotion: 'reduce',
    userAgent: 'Android YunmenhuApp/1.5.0'
  })
  t.after(() => context.close())
  await installPortalMotionFixtures(context, { baseUrl: run.baseUrl })
  await installExtraVeqnixFixtures(context)
  await context.route('https://fonts.googleapis.com/**', (r) => r.fulfill({ body: '' }))

  await context.addInitScript(() => {
    window.nativeSaves = []
    window.Yunmenhu = {
      postMessage(raw) {
        const msg = JSON.parse(raw)
        if (msg.type?.startsWith('save')) window.nativeSaves.push(msg.type)
        const reply = { id: msg.id, type: msg.type, ok: true }
        if (msg.type === 'hello') Object.assign(reply, { protocol: 1, capabilities: ['ready', 'saveFile'] })
        if (msg.type === 'saveBegin') reply.handle = 'h-1'
        queueMicrotask(() => this.onmessage?.({ data: JSON.stringify(reply) }))
      }
    }
    const origPlay = HTMLMediaElement.prototype.play
    HTMLMediaElement.prototype.play = function () {
      window.__lastAudioSrc = this.src
      return origPlay.apply(this).catch(() => {})
    }
  })

  // 构造最小可用 WAV 响应，确保 <audio> 播放成功
  const wav = Buffer.alloc(44 + 8000)
  wav.write('RIFF', 0); wav.writeUInt32LE(wav.length - 8, 4); wav.write('WAVEfmt ', 8)
  wav.writeUInt32LE(16, 16); wav.writeUInt16LE(1, 20); wav.writeUInt16LE(1, 22)
  wav.writeUInt32LE(8000, 24); wav.writeUInt32LE(16000, 28); wav.writeUInt16LE(2, 32)
  wav.writeUInt16LE(16, 34); wav.write('data', 36); wav.writeUInt32LE(8000, 40)

  let subscribeBody = null
  await context.route('**/screen-api/resume/api/positions/enabled**', (r) => {
    const p = new URL(r.request().url()).pathname
    if (p.endsWith('/41')) {
      return r.fulfill({ json: { id: 41, name: '前端架构师', company: 'veqnix', city: '上海', salaryRange: '30-45K', requirements: '负责性能优化与工程架构' } })
    }
    return r.fulfill({ json: [{ id: 41, name: '前端架构师', company: 'veqnix', city: '上海', salaryRange: '30-45K', requirements: '负责性能优化与工程架构' }] })
  })
  await context.route('**/screen-api/resume/api/positions/popular', (r) => r.fulfill({ json: [{ id: 41, name: '前端架构师', applicationCount: 12, salaryRange: '30-45K' }] }))
  await context.route('**/screen-api/email/api/recipient/list', (r) => r.fulfill({ json: { code: 200, data: [] } }))
  await context.route('**/screen-api/email/api/recipient/add', (r) => {
    subscribeBody = r.request().postDataJSON()
    return r.fulfill({ json: { code: 200, data: { id: 9 } } })
  })
  await context.route('**/screen-api/api/music/account', (r) => r.fulfill({ json: { code: 200, data: { serviceEnabled: true, bound: false, bindable: true, providerName: '网易云音乐' } } }))
  await context.route('**/screen-api/api/music/recommend/new-songs**', (r) => r.fulfill({
    json: {
      code: 200,
      data: [{
        id: '777', title: '晴天测试曲', artists: [{ id: 'a1', name: '测试乐队' }],
        album: { id: 'al1', name: '晴朗专辑', cover: '/statics/motion-fixture-cover.svg' },
        playable: true, access: 'free', durationMs: 20000
      }]
    }
  }))
  await context.route('**/screen-api/api/music/player/tracks/777**', (r) => r.fulfill({
    json: {
      code: 200,
      data: {
        id: '777', title: '晴天测试曲', artists: [{ id: 'a1', name: '测试乐队' }],
        album: { id: 'al1', name: '晴朗专辑', cover: '/statics/motion-fixture-cover.svg' },
        playable: true, access: 'free', durationMs: 20000,
        stream: '/api/music/stream/777?sign=ok'
      }
    }
  }))
  await context.route('**/screen-api/api/music/player/tracks/777/lyrics**', (r) => r.fulfill({
    json: {
      code: 200,
      data: { lines: [{ time: 0, text: '第一句测试歌词' }, { time: 5000, text: '第二句测试歌词' }], chorus: [], instrumental: false }
    }
  }))
  await context.route('**/screen-api/api/music/stream/777**', (r) => r.fulfill({ body: wav, contentType: 'audio/wav' }))
  await context.route('**/screen-api/resume/api/flow/flow-demo-1', (r) => r.fulfill({
    json: {
      flow: { flowId: 'flow-demo-1', status: 'RUNNING', currentNode: 'resumeExtract', createdAt: '2026-12-25T08:00:00' },
      candidate: { name: '林清', targetPosition: '前端架构师' },
      nodes: []
    }
  }))
  await context.route('**/screen-api/resume/api/candidates/mine', (r) => r.fulfill({
    json: [{ id: 88, name: '林清', targetPosition: '前端架构师', fileName: 'resume.pdf', hasResume: true }]
  }))
  await context.route('**/screen-api/resume/api/candidates/88/resume', (r) => r.fulfill({
    status: 200,
    headers: { 'content-type': 'application/pdf', 'content-disposition': 'attachment; filename="resume.pdf"' },
    body: Buffer.from('%PDF-1.4 fixture')
  }))

  const page = await context.newPage()
  const errors = []
  page.on('pageerror', (e) => errors.push(e.message))

  // 1. 机会刊点职位进入 /job/41（不再进 404 /jobs/41），仍在壳层内
  await page.goto(run.baseUrl + '/jobs', { waitUntil: 'domcontentloaded' })
  await page.locator('.vx-job-row[data-job-id="41"]').waitFor({ timeout: 15000 })
  await page.locator('.vx-job-row[data-job-id="41"]').click()
  await page.waitForURL(/\/job\/41/, { timeout: 10000 })
  await page.locator('.vx-job-detail-page .vx-jd-title').waitFor({ timeout: 10000 })
  await maybeShot(page, 'job-detail')
  assert.equal(await page.evaluate(() => document.documentElement.dataset.veqnixApp), '1')

  // 2. 订阅非本人邮箱请求体字段为 verifyCode（J3）
  await page.goto(run.baseUrl + '/subscribe', { waitUntil: 'domcontentloaded' })
  await page.getByRole('button', { name: '添加第一座城市' }).click()
  await page.getByLabel('省份', { exact: true }).selectOption('上海')
  await page.getByLabel('城市', { exact: true }).selectOption('上海')
  await page.getByPlaceholder('接收早安天气的邮箱').fill('friend-other@example.com')
  await page.getByLabel('邮箱验证码').fill('123456')
  await page.getByRole('button', { name: '确认订阅' }).click()
  await page.getByRole('button', { name: '确认添加' }).click()
  await page.waitForFunction(() => true)
  assert.equal(subscribeBody?.verifyCode, '123456')
  assert.equal(subscribeBody?.code, undefined)

  // 3. 云音乐曲目正确展示 title / album.name，点击播放拿到绝对地址并渲染 MusicLyricsVO 歌词
  await page.goto(run.baseUrl + '/music', { waitUntil: 'domcontentloaded' })
  const row = page.locator('.vx-track-row', { hasText: '晴天测试曲' }).first()
  await row.waitFor({ timeout: 15000 })
  const rowText = await row.innerText()
  assert.ok(rowText.includes('晴朗专辑'), `副标题应显示 album.name, got: ${rowText}`)
  assert.equal(rowText.includes('[object Object]'), false)
  await row.locator('.vx-track-main').click()
  await page.waitForURL(/\/music\?player=1/, { timeout: 10000 })
  await page.getByText('第一句测试歌词').waitFor({ timeout: 10000 })
  const audioSrc = await page.evaluate(() => window.__lastAudioSrc || '')
  assert.match(audioSrc, /^https?:\/\/.+\/api\/music\/stream\/777/, `audio.src 应为绝对地址, got: ${audioSrc}`)

  // 4. 退出登录后音乐自动停止且队列清空（J8）
  await page.goto(run.baseUrl + '/me', { waitUntil: 'domcontentloaded' })
  await page.locator('.vx-me-logout').click()
  await page.getByRole('button', { name: '退出', exact: true }).click()
  await page.waitForURL(/\/login/, { timeout: 10000 })
  assert.equal(await page.locator('.site-music-dock').count(), 0)

  // 5. /flow/flow-demo-1、/my-resumes（含原生附件保存）、/assistant 渲染旧实现且无 pageerror
  await context.addCookies([{ name: 'Admin-Token', value: 'portal-motion-fixture', url: run.baseUrl }])
  await page.goto(run.baseUrl + '/flow/flow-demo-1', { waitUntil: 'domcontentloaded' })
  await page.locator('.site-layout').first().waitFor({ timeout: 15000 })
  await maybeShot(page, 'screening-flow')
  await page.goto(run.baseUrl + '/my-resumes', { waitUntil: 'domcontentloaded' })
  await page.locator('.site-layout .resume-card').first().waitFor({ timeout: 15000 })
  await maybeShot(page, 'resumes')
  await page.locator('.resume-card__btns button', { hasText: '附件' }).click()
  await page.waitForFunction(() => (window.nativeSaves || []).includes('saveEnd'), { timeout: 10000 })
  const saves = await page.evaluate(() => window.nativeSaves)
  assert.ok(saves.includes('saveBegin') && saves.includes('saveChunk') && saves.includes('saveEnd'), `简历下载应走原生文件保存, got: ${saves}`)
  await page.goto(run.baseUrl + '/assistant', { waitUntil: 'domcontentloaded' })
  await page.locator('.site-layout .assistant-page').first().waitFor({ timeout: 15000 })

  assert.deepEqual(errors, [])
})

test('veqnix APP 视觉与交互回归：铃铛可见、音乐可收起隐藏、论坛/聊天底栏不互换、聊天室液态玻璃、相册滑动多选', { timeout: 90000 }, async (t) => {
  const context = await run.browser.newContext({
    viewport: { width: 390, height: 844 },
    hasTouch: true,
    isMobile: true,
    reducedMotion: 'no-preference',
    userAgent: 'Android YunmenhuApp/1.5.0'
  })
  t.after(() => context.close())
  await installPortalMotionFixtures(context, { baseUrl: run.baseUrl, richForumPost: true })
  await installExtraVeqnixFixtures(context)
  await context.route('https://fonts.googleapis.com/**', (r) => r.fulfill({ body: '' }))
  await context.addInitScript(() => {
    window.Yunmenhu = {
      postMessage(raw) {
        const msg = JSON.parse(raw)
        const reply = { id: msg.id, type: msg.type, ok: true }
        if (msg.type === 'hello') Object.assign(reply, { protocol: 1, capabilities: ['ready'] })
        queueMicrotask(() => this.onmessage?.({ data: JSON.stringify(reply) }))
      }
    }
    const origPlay = HTMLMediaElement.prototype.play
    HTMLMediaElement.prototype.play = function () {
      return origPlay.apply(this).catch(() => {})
    }
  })

  const wav = Buffer.alloc(44 + 8000)
  wav.write('RIFF', 0); wav.writeUInt32LE(wav.length - 8, 4); wav.write('WAVEfmt ', 8)
  wav.writeUInt32LE(16, 16); wav.writeUInt16LE(1, 20); wav.writeUInt16LE(1, 22)
  wav.writeUInt32LE(8000, 24); wav.writeUInt32LE(16000, 28); wav.writeUInt16LE(2, 32)
  wav.writeUInt16LE(16, 34); wav.write('data', 36); wav.writeUInt32LE(8000, 40)

  await context.route('**/screen-api/api/music/recommend/new-songs**', (r) => r.fulfill({
    json: {
      code: 200,
      data: [{
        id: '888', title: '成全', artists: [{ id: 'a1', name: '江辰' }],
        album: { id: 'al1', name: '单曲', cover: '/statics/motion-fixture-cover.svg' },
        playable: true, access: 'free', durationMs: 78000
      }]
    }
  }))
  await context.route('**/screen-api/api/music/player/tracks/888**', (r) => r.fulfill({
    json: {
      code: 200,
      data: {
        id: '888', title: '成全', artists: [{ id: 'a1', name: '江辰' }],
        album: { id: 'al1', name: '单曲', cover: '/statics/motion-fixture-cover.svg' },
        playable: true, access: 'free', durationMs: 78000,
        stream: '/api/music/stream/888?sign=ok'
      }
    }
  }))
  await context.route('**/screen-api/api/music/player/tracks/888/lyrics**', (r) => r.fulfill({ json: { code: 200, data: { lines: [] } } }))
  await context.route('**/screen-api/api/music/stream/888**', (r) => r.fulfill({ body: wav, contentType: 'audio/wav' }))

  const group = { groupId: 28, groupName: '永无止境', memberCount: 13, myRole: 3, unreadCount: 0, lastMessageId: 501, lastMessageTime: '2026-12-25 16:23:00.000', announcementPreview: '周六 7:40 北山站 B 口集合' }
  const msgs = [
    { msgId: 500, groupId: 28, senderId: 701, msgType: 1, status: 1, content: '下午风大，多带件外套', mentionList: [], sendTime: '2026-12-25 16:20:00.000' },
    { msgId: 501, groupId: 28, senderId: 501, msgType: 1, status: 1, content: '不用了，我给你加了', mentionList: [], sendTime: '2026-12-25 16:22:00.000' }
  ]
  await context.route('**/api/im/groups/conversations**', (r) => r.fulfill({ json: { code: 200, data: [group] } }))
  await context.route('**/api/im/groups/28/messages**', (r) => r.fulfill({ json: { code: 200, data: { records: msgs, pageNum: 1, hasMore: false } } }))
  await context.route('**/api/im/groups/28/read', (r) => r.fulfill({ json: { code: 200, data: {} } }))
  await context.routeWebSocket('**/ws/chat', (socket) => {
    socket.send(JSON.stringify({ type: 'ready', data: { userId: 501 } }))
  })

  const page = await context.newPage()
  const errors = []
  page.on('pageerror', (e) => errors.push(e.message))

  // 1. 论坛页通知铃铛图标完整渲染且清晰可见
  await page.goto(run.baseUrl + '/forum', { waitUntil: 'domcontentloaded' })
  await page.locator('.vx-forum-page').waitFor({ timeout: 15000 })
  const bellInfo = await page.locator('.vx-bell-btn').evaluate((el) => {
    const svg = el.querySelector('svg')
    const paths = svg ? svg.querySelectorAll('path').length : 0
    const rect = svg ? svg.getBoundingClientRect() : null
    return { paths, width: rect?.width || 0, height: rect?.height || 0 }
  })
  assert.ok(bellInfo.paths >= 1 && bellInfo.width >= 16 && bellInfo.height >= 16, `铃铛图标应完整渲染, got: ${JSON.stringify(bellInfo)}`)

  // 2. 论坛 <-> 消息 切换保持同一个底栏 DOM 节点与完全一致的 5 项顺序，且滑块产生位移
  const forumState = await page.evaluate(() => {
    const wrap = document.querySelector('.vx-tabbar-wrap')
    window.__persistentTabbar = wrap
    const labels = [...wrap.querySelectorAll('.vx-tab-label')].map((el) => el.textContent.trim())
    const lensTransform = wrap.querySelector('.vx-tabbar-lens')?.style.transform || ''
    return { labels, lensTransform }
  })
  assert.deepEqual(forumState.labels, ['此刻', '消息', '论坛', '游戏', '我的'])

  await page.locator('.vx-tabbar-wrap .vx-tab-btn', { hasText: '消息' }).click()
  await page.locator('.im-workspace[data-mode="full"]').waitFor({ timeout: 15000 })
  const chatState = await page.evaluate(() => {
    const wrap = document.querySelector('.vx-tabbar-wrap')
    const labels = [...wrap.querySelectorAll('.vx-tab-label')].map((el) => el.textContent.trim())
    const lensTransform = wrap.querySelector('.vx-tabbar-lens')?.style.transform || ''
    const legacyDocks = document.querySelectorAll('.site-header__dock').length
    return { sameNode: wrap === window.__persistentTabbar, labels, lensTransform, legacyDocks }
  })
  assert.equal(chatState.sameNode, true, '切到消息页时底栏必须是同一个常驻节点，不应重建')
  assert.deepEqual(chatState.labels, ['此刻', '消息', '论坛', '游戏', '我的'], '底栏顺序不应互换')
  assert.equal(chatState.legacyDocks, 0, '消息页不应渲染旧版底栏')
  assert.notEqual(chatState.lensTransform, forumState.lensTransform, '切到消息页后液态玻璃透镜滑块应发生位移')

  // 3. 聊天室液态玻璃顶栏 / 悬浮公告 / 语音与输入框一体化玻璃胶囊 / 气泡与无横向溢出
  await page.locator('.chat-sidebar').getByText('永无止境').last().click()
  await page.locator('.chat-window').getByText('不用了，我给你加了').waitFor({ timeout: 15000 })
  const chatGlass = await page.evaluate(() => {
    const titlePill = document.querySelector('.chat-window__title-pill')
    const actionsPill = document.querySelector('.chat-window__header-actions')
    const inputBox = document.querySelector('.chat-window__input-box')
    const textarea = document.querySelector('.chat-window__input-box textarea')
    const voiceBtn = document.querySelector('.chat-window__voice-toggle')
    const getBlur = (el) => el ? (getComputedStyle(el).backdropFilter || getComputedStyle(el).webkitBackdropFilter || '') : ''
    return {
      overflow: document.documentElement.scrollWidth > window.innerWidth,
      titleBlur: getBlur(titlePill),
      actionsBlur: getBlur(actionsPill),
      inputBlur: getBlur(inputBox),
      voiceInsideInputBox: Boolean(inputBox && voiceBtn && inputBox.contains(voiceBtn)),
      placeholder: textarea?.getAttribute('placeholder'),
      fontSize: textarea ? parseFloat(getComputedStyle(textarea).fontSize) : 0
    }
  })
  assert.equal(chatGlass.overflow, false, '聊天室不应横向溢出')
  assert.match(chatGlass.titleBlur, /blur/, `聊天室标题胶囊应有液态玻璃模糊, got: ${chatGlass.titleBlur}`)
  assert.match(chatGlass.actionsBlur, /blur/, `聊天室右侧操作胶囊应有液态玻璃模糊, got: ${chatGlass.actionsBlur}`)
  assert.match(chatGlass.inputBlur, /blur/, `聊天室输入胶囊应有液态玻璃模糊, got: ${chatGlass.inputBlur}`)
  assert.equal(chatGlass.voiceInsideInputBox, true, '语音切换按钮必须与输入框连在一起，不应拆开')
  assert.equal(chatGlass.placeholder, '发消息')
  assert.ok(chatGlass.fontSize >= 16, `输入框字号应 >= 16px, got: ${chatGlass.fontSize}`)
  await maybeShot(page, '90-chat-room-light')

  // 打开液态玻璃工具抽屉并截图校验
  await page.locator('.chat-window__more').click()
  await page.locator('.chat-window__tools').waitFor({ state: 'visible', timeout: 10000 })
  await page.waitForTimeout(260)
  await maybeShot(page, '91-chat-room-tools-light')
  await page.locator('.chat-window__more').click()

  // 切换深色模式验证深色液态玻璃聊天室
  await page.evaluate(() => {
    localStorage.setItem('veqnix-theme:v1', JSON.stringify({ seed: '#1E6FE8', mode: 'dark', solidGlass: false }))
  })
  await page.reload({ waitUntil: 'domcontentloaded' })
  await page.locator('.chat-window').getByText('不用了，我给你加了').waitFor({ timeout: 15000 })
  assert.equal(await page.evaluate(() => document.documentElement.scrollWidth > window.innerWidth), false, '深色聊天室不应横向溢出')
  await maybeShot(page, '92-chat-room-dark')
  // 切回浅色模式
  await page.evaluate(() => {
    localStorage.setItem('veqnix-theme:v1', JSON.stringify({ seed: '#1E6FE8', mode: 'light', solidGlass: false }))
  })
  await page.reload({ waitUntil: 'domcontentloaded' })
  await page.locator('.chat-window').getByText('不用了，我给你加了').waitFor({ timeout: 15000 })

  // 4. Web 相册兜底面板支持横滑多选与反向取消
  const png = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==', 'base64')
  await page.locator('input[accept="image/*,video/*"]').setInputFiles([
    { name: 'a.png', mimeType: 'image/png', buffer: png },
    { name: 'b.png', mimeType: 'image/png', buffer: png },
    { name: 'c.png', mimeType: 'image/png', buffer: png },
    { name: 'd.png', mimeType: 'image/png', buffer: png }
  ])
  const albumDialog = page.getByRole('dialog', { name: '选择照片和视频' })
  await albumDialog.waitFor({ timeout: 10000 })
  // 先点选取消全部（picked 默认全选导入的文件），再从第 1 格横滑到第 3 格测试滑动多选
  const marks = albumDialog.locator('.album__tile .album__mark')
  for (let i = 0; i < 4; i++) await marks.nth(i).click()
  assert.equal(await albumDialog.locator('.album__mark[aria-pressed="true"]').count(), 0)
  const tileBoxes = await albumDialog.locator('.album__tile').evaluateAll((els) => els.map((el) => {
    const r = el.getBoundingClientRect()
    return { x: r.left + r.width / 2, y: r.top + r.height / 2 }
  }))
  await page.mouse.move(tileBoxes[0].x, tileBoxes[0].y)
  await page.mouse.down()
  await page.mouse.move(tileBoxes[1].x, tileBoxes[1].y, { steps: 6 })
  await page.mouse.move(tileBoxes[2].x, tileBoxes[2].y, { steps: 6 })
  assert.equal(await albumDialog.locator('.album__mark[aria-pressed="true"]').count(), 3, '横滑 0->2 应连续选中 3 项')
  // 回滑到第 2 格应可反悔退选第 3 格
  await page.mouse.move(tileBoxes[1].x, tileBoxes[1].y, { steps: 6 })
  await page.mouse.up()
  assert.equal(await albumDialog.locator('.album__mark[aria-pressed="true"]').count(), 2, '回滑到 1 应反悔保留 2 项')
  assert.equal(await albumDialog.locator('.album__preview').count(), 0, '滑动松手不应误触打开大图预览')
  await albumDialog.getByRole('button', { name: '返回' }).click()

  // 5. 迷你音乐播放器支持收起为侧边小圆钮，暂停时可彻底隐藏
  await page.locator('.chat-window__back').click()
  await page.locator('.vx-tabbar-wrap .vx-tab-btn', { hasText: '此刻' }).click()
  await page.locator('.vx-now-page').waitFor({ timeout: 15000 })
  await page.locator('.vx-hs-grid a', { hasText: '云音乐' }).click()
  const track = page.locator('.vx-track-row', { hasText: '成全' }).first()
  await track.waitFor({ timeout: 15000 })
  await track.locator('.vx-track-main').click()
  await page.waitForURL(/\/music\?player=1/, { timeout: 10000 })
  // 通过顶栏返回按钮离开播放器和云音乐回到首页，再切到论坛页保持音乐播放态
  await page.getByRole('button', { name: '返回' }).first().click()
  await page.locator('.vx-music-page').waitFor({ timeout: 10000 })
  await page.getByRole('button', { name: '返回' }).first().click()
  await page.locator('.vx-now-page').waitFor({ timeout: 10000 })
  await page.locator('.vx-tabbar-wrap .vx-tab-btn', { hasText: '论坛' }).click()
  await page.locator('.vx-forum-page').waitFor({ timeout: 15000 })
  await page.locator('.vx-mini-dock .vx-mini-bar').waitFor({ timeout: 15000 })
  await maybeShot(page, '93-forum-miniplayer-bar')
  // 若正在播放，点收起变为侧边悬浮小唱片；若已自动暂停，先点播放再验证收起态
  const playBtn = page.locator('.vx-mini-dock .vx-mini-hit').first()
  if ((await playBtn.getAttribute('aria-label')) === '播放') await playBtn.click()
  await page.locator('.vx-mini-dock .is-dismiss').click()
  await page.locator('.vx-mini-orb-wrap .vx-mini-orb').waitFor({ timeout: 10000 })
  await page.locator('.vx-mini-dock .vx-mini-bar').waitFor({ state: 'detached', timeout: 5000 })
  await maybeShot(page, '94-forum-miniplayer-orb')
  assert.equal(await page.locator('.vx-mini-dock .vx-mini-bar').count(), 0, '收起后底部横条应消失')
  // 点击悬浮球展开回横条
  await page.locator('.vx-mini-orb-wrap .vx-mini-orb').click()
  await page.locator('.vx-mini-dock .vx-mini-bar').waitFor({ timeout: 10000 })
  // 暂停后再点隐藏彻底关闭播放器
  if ((await playBtn.getAttribute('aria-label')) === '暂停') await playBtn.click()
  await page.locator('.vx-mini-dock .is-dismiss[aria-label="隐藏播放器"]').click()
  await page.locator('.vx-mini-dock').waitFor({ state: 'detached', timeout: 10000 })
  assert.equal(await page.locator('.vx-mini-orb-wrap').count(), 0, '隐藏后侧边悬浮球也不应残留')

  assert.deepEqual(errors, [])
})

test('veqnix APP 首页顺序、狼人杀专属牌桌与已在房直进、圆形音乐头像全屏拖动与导航滑页', { timeout: 90000 }, async (t) => {
  const context = await run.browser.newContext({
    viewport: { width: 390, height: 844 },
    hasTouch: true,
    isMobile: true,
    reducedMotion: 'no-preference',
    userAgent: 'Android YunmenhuApp/1.5.0'
  })
  t.after(() => context.close())
  await installPortalMotionFixtures(context, { baseUrl: run.baseUrl })
  await installExtraVeqnixFixtures(context)
  await context.route('https://fonts.googleapis.com/**', (r) => r.fulfill({ body: '' }))

  // 预载公开歌单，验证音乐悬浮球直接显示圆形歌曲封面头像
  await context.route('**/screen-api/api/music/public/config**', (r) => r.fulfill({
    json: { code: 200, data: { enabled: true, playlists: ['11'], quality: 'exhigh' } }
  }))
  await context.route('**/screen-api/api/music/player/playlists/11**', (r) => r.fulfill({
    json: {
      code: 200,
      data: {
        id: '11',
        name: '精选歌单',
        tracks: [{
          id: '991',
          title: '两难',
          artists: [{ id: 'a9', name: '加木' }],
          album: { id: 'al9', name: '两难', cover: '/statics/motion-fixture-cover.svg' },
          playable: true,
          access: 'free',
          durationMs: 180000,
          stream: '/api/music/stream/991'
        }]
      }
    }
  }))

  // 构造用户 501 已在房内的狼人杀房间，验证不显示麻将桌且点击直接进房不调 join
  let wolfJoinCalls = 0
  const wolfRoom = {
    roomId: 909,
    roomNo: 'W261225162408K47I',
    ownerId: 701,
    ownerName: '张强',
    maxPlayers: 6,
    playerCount: 2,
    seats: [
      { seatNo: 0, userId: 701, nickName: '张强', owner: true },
      { seatNo: 1, userId: 501, nickName: '我为超管' }
    ]
  }
  await context.route('**/screen-api/api/game/werewolf/rooms/open**', (r) => r.fulfill({ json: { code: 200, data: [wolfRoom] } }))
  await context.route('**/screen-api/api/game/werewolf/rooms/active**', (r) => r.fulfill({ json: { code: 200, data: [wolfRoom] } }))
  await context.route('**/screen-api/api/game/werewolf/rooms/*/join**', (r) => {
    wolfJoinCalls++
    return r.fulfill({ json: { code: 500, msg: '你已在该房间内' } })
  })
  await context.route('**/screen-api/api/game/werewolf/rooms/909**', (r) => r.fulfill({
    json: { code: 200, data: { ...wolfRoom, status: 'WAITING', mySeat: 1, phase: 'LOBBY' } }
  }))

  const page = await context.newPage()
  const errors = []
  page.on('pageerror', (e) => errors.push(e.message))

  // 1. 首页：大家在聊位于精选职位上方 + 圆形专辑头像音乐悬浮球支持全屏 2D 拖动
  await page.goto(run.baseUrl + '/', { waitUntil: 'domcontentloaded' })
  await page.locator('.vx-now-page').waitFor({ timeout: 15000 })
  await page.locator('.vx-sec-head', { hasText: '大家在聊' }).waitFor({ timeout: 10000 })
  await page.locator('.vx-sec-head', { hasText: '精选职位' }).waitFor({ timeout: 10000 })
  const orderInfo = await page.evaluate(() => {
    const heads = [...document.querySelectorAll('.vx-now-page .vx-sec-head h2')]
    const chatH = heads.find((h) => h.textContent.trim() === '大家在聊')
    const jobsH = heads.find((h) => h.textContent.trim() === '精选职位')
    return {
      chatTop: chatH?.getBoundingClientRect().top ?? 99999,
      jobsTop: jobsH?.getBoundingClientRect().top ?? -1
    }
  })
  assert.ok(orderInfo.chatTop < orderInfo.jobsTop, `首页「大家在聊」应在「精选职位」上方, got: ${JSON.stringify(orderInfo)}`)
  await maybeShot(page, '95-now-swapped-music-orb')

  // 验证悬浮球显示圆形专辑封面头像 + 进度环，且支持全屏 X+Y 拖动
  const orbWrap = page.locator('.vx-mini-orb-wrap')
  await orbWrap.waitFor({ state: 'visible', timeout: 10000 })
  await orbWrap.locator('img.vx-orb-cov').waitFor({ state: 'visible', timeout: 10000 })
  await page.waitForTimeout(350)
  assert.equal(await orbWrap.locator('svg.vx-orb-ring').count(), 1, '悬浮头像应带圆形进度环')
  const beforeDrag = await orbWrap.boundingBox()
  await page.mouse.move(beforeDrag.x + beforeDrag.width / 2, beforeDrag.y + beforeDrag.height / 2)
  await page.mouse.down()
  await page.mouse.move(84, 240, { steps: 10 })
  await page.mouse.up()
  await page.waitForTimeout(160)
  const afterDrag = await orbWrap.boundingBox()
  assert.ok(afterDrag.x < 140 && Math.abs(afterDrag.x - beforeDrag.x) > 120, `悬浮球应支持横向全屏拖动: before=${beforeDrag.x}, after=${afterDrag.x}`)
  assert.ok(afterDrag.y < 300 && Math.abs(afterDrag.y - beforeDrag.y) > 120, `悬浮球应支持纵向全屏拖动: before=${beforeDrag.y}, after=${afterDrag.y}`)
  assert.equal(await page.locator('.vx-mini-dock .vx-mini-bar').count(), 0, '拖动悬浮球松手不应误触展开播放条')

  // 2. 切到游戏页：验证滑页无溢出、狼人杀专属夜幕牌桌（绝不出现麻将牌/南）、已在房直接进入
  await page.locator('.vx-tabbar-wrap .vx-tab-btn', { hasText: '游戏' }).click()
  await page.waitForTimeout(100)
  await maybeShot(page, '96a-tab-slide-mid')
  await page.locator('.vx-games-page').waitFor({ timeout: 15000 })
  await page.locator('.vx-game-hero[data-hero-game="werewolf"] .vx-wolf-board').waitFor({ timeout: 10000 })
  await page.waitForTimeout(360)
  const heroAudit = await page.evaluate(() => {
    const hero = document.querySelector('.vx-game-hero')
    return {
      wolfBoard: hero?.querySelectorAll('.vx-wolf-board').length || 0,
      mahjongTiles: hero?.querySelectorAll('.vx-mj-tile').length || 0,
      text: hero?.innerText || '',
      overflow: document.documentElement.scrollWidth > window.innerWidth
    }
  })
  assert.equal(heroAudit.wolfBoard, 1, '狼人杀房主卡必须渲染狼人杀专属夜幕桌')
  assert.equal(heroAudit.mahjongTiles, 0, '狼人杀房主卡绝不能渲染麻将牌桌')
  assert.equal(heroAudit.text.includes('南'), false, '狼人杀座位占位不应出现麻将「南」')
  assert.ok(heroAudit.text.includes('回到房间'), `已在房内主按钮应显示「回到房间」, got: ${heroAudit.text}`)
  assert.equal(heroAudit.overflow, false, '游戏页不应横向溢出')
  await maybeShot(page, '96-games-werewolf-hero')

  // 点击「回到房间」直接进入狼人杀房间，不调用 join 接口也不弹出「你已在该房间内」
  await page.locator('.vx-game-cta').click()
  await page.waitForURL(/\/game\/werewolf\/room\/909/, { timeout: 15000 })
  assert.equal(wolfJoinCalls, 0, '已在房间内点击进入不应重复调用 join 接口')

  assert.deepEqual(errors, [])
})

test('veqnix APP 发帖底部工具栏不换行、游戏页底部排行榜默认加载总榜并支持切换重试、聊天底栏克制统一', { timeout: 90000 }, async (t) => {
  const context = await run.browser.newContext({
    viewport: { width: 390, height: 844 },
    hasTouch: true,
    isMobile: true,
    reducedMotion: 'reduce',
    userAgent: 'Android YunmenhuApp/1.5.2'
  })
  t.after(() => context.close())
  await installPortalMotionFixtures(context, { baseUrl: run.baseUrl, richForumPost: true })
  await installExtraVeqnixFixtures(context)
  await context.route('https://fonts.googleapis.com/**', (r) => r.fulfill({ body: '' }))

  const boardRequests = []
  let failMahjongAllOnce = false
  await context.route('**/screen-api/api/game/**/stats/leaderboard**', (route) => {
    const url = new URL(route.request().url())
    const period = url.searchParams.get('period') || 'all'
    const match = url.pathname.match(/\/api\/game\/([^/]+)\/stats\/leaderboard/)
    const game = match ? match[1] : 'unknown'
    boardRequests.push({ game, period })
    if (game === 'mahjong' && period === 'all' && failMahjongAllOnce) {
      failMahjongAllOnce = false
      return route.fulfill({ json: { code: 500, msg: '模拟排行榜短暂超时' } })
    }
    if (period === 'week') {
      return route.fulfill({ json: { code: 200, data: [] } })
    }
    return route.fulfill({
      json: {
        code: 200,
        data: [
          { userId: 101, nickName: '林澈', winGames: 14, totalGames: 20, winRate: 0.7 },
          { userId: 102, userName: 'chenxi', winGames: 9, totalGames: 15, winRate: 60 }
        ]
      }
    })
  })

  const group = { groupId: 18, groupName: '项目群', memberCount: 3, myRole: 3, unreadCount: 0, lastMessageId: 900, lastMessageTime: '2026-12-25 11:55:00.000' }
  const msg = { msgId: 900, groupId: 18, senderId: 602, msgType: 1, status: 1, content: '晚上吃点啥', mentionList: [], sendTime: '2026-12-25 11:56:00.000' }
  await context.route('**/api/im/groups/conversations**', (r) => r.fulfill({ json: { code: 200, data: [group] } }))
  await context.route('**/api/im/groups/18/messages**', (r) => r.fulfill({ json: { code: 200, data: { records: [msg], pageNum: 1, hasMore: false } } }))
  await context.route('**/api/im/groups/18/read', (r) => r.fulfill({ json: { code: 200, data: {} } }))
  await context.routeWebSocket('**/ws/chat', (socket) => {
    socket.send(JSON.stringify({ type: 'ready', data: { userId: 501 } }))
  })

  const page = await context.newPage()
  const errors = []
  page.on('pageerror', (e) => errors.push(e.message))

  // 1. 手机发帖页：底部工具栏四项水平排布且文字绝不竖排折行
  await page.goto(run.baseUrl + '/forum?compose=1', { waitUntil: 'domcontentloaded' })
  await page.locator('.vx-compose-toolbar-inner').waitFor({ timeout: 15000 })
  const toolbarMetrics = await page.evaluate(() => {
    const bar = document.querySelector('.vx-compose-toolbar')?.getBoundingClientRect()
    const btns = [...document.querySelectorAll('.vx-compose-toolbar-inner .vx-tool-item')]
    return {
      barWidth: bar ? Math.round(bar.width) : 0,
      viewportWidth: window.innerWidth,
      count: btns.length,
      items: btns.map((b) => {
        const r = b.getBoundingClientRect()
        const label = b.querySelector('span')
        const lr = label?.getBoundingClientRect()
        return {
          text: label?.textContent?.trim() || '',
          top: Math.round(r.top),
          width: Math.round(r.width),
          height: Math.round(r.height),
          labelHeight: lr ? Math.round(lr.height) : 0
        }
      })
    }
  })
  assert.equal(toolbarMetrics.count, 4, '发帖工具栏应包含 4 枚工具按钮')
  assert.ok(toolbarMetrics.barWidth >= toolbarMetrics.viewportWidth - 40, `工具栏应铺满视口宽度: ${JSON.stringify(toolbarMetrics)}`)
  const firstTop = toolbarMetrics.items[0].top
  for (const item of toolbarMetrics.items) {
    assert.ok(Math.abs(item.top - firstTop) <= 2, `按钮应在同一直线排布: ${JSON.stringify(toolbarMetrics.items)}`)
    assert.ok(item.width >= 64, `按钮宽度应充足避免挤压: ${JSON.stringify(item)}`)
    assert.ok(item.labelHeight <= 24, `按钮文字不得竖排折行: ${JSON.stringify(item)}`)
  }
  await maybeShot(page, '97-compose-toolbar-light')
  await page.locator('.vx-compose-toolbar-inner .vx-tool-item', { hasText: '表情' }).click()
  await page.locator('.vx-compose-emojis').waitFor({ timeout: 5000 })
  await maybeShot(page, '97b-compose-emojis-light')

  // 2. 游戏页底部排行榜：默认加载总榜，显示 nickName 与 userName 回退，切换本周后可一键回切总榜，失败可点重试
  await page.goto(run.baseUrl + '/game', { waitUntil: 'domcontentloaded' })
  await page.locator('.vx-games-page').waitFor({ timeout: 15000 })
  await page.locator('.vx-lb-row').first().waitFor({ timeout: 15000 })
  assert.equal(boardRequests[0]?.period, 'all', `默认应拉取总榜 (all)，实际: ${JSON.stringify(boardRequests)}`)
  const boardText = await page.locator('.vx-lb-section').innerText()
  assert.ok(boardText.includes('林澈'), `排行榜应显示首名玩家: ${boardText}`)
  assert.ok(boardText.includes('chenxi'), `缺少 nickName 时应回退显示 userName: ${boardText}`)
  assert.ok(boardText.includes('70%') && boardText.includes('60%'), `胜率百分比格式应正确: ${boardText}`)
  await page.locator('.vx-lb-section').scrollIntoViewIfNeeded()
  await maybeShot(page, '98-games-leaderboard')

  await page.locator('.vx-lb-period button', { hasText: '本周' }).click()
  await page.locator('.vx-lb-empty').waitFor({ timeout: 10000 })
  await page.locator('.vx-lb-empty button', { hasText: '查看总榜' }).click()
  await page.locator('.vx-lb-row').first().waitFor({ timeout: 10000 })

  failMahjongAllOnce = true
  await page.locator('.vx-lb-chips button', { hasText: '斗地主' }).click()
  await page.locator('.vx-lb-row').first().waitFor({ timeout: 10000 })
  await page.locator('.vx-lb-chips button', { hasText: '红中麻将' }).click()
  await page.locator('.vx-lb-empty button', { hasText: '重新加载' }).waitFor({ timeout: 10000 })
  await page.locator('.vx-lb-empty button', { hasText: '重新加载' }).click()
  await page.locator('.vx-lb-row').first().waitFor({ timeout: 10000 })

  // 3. APP 聊天底部输入条：+ 按钮与发送胶囊不再高亮刺眼，与语音/表情按钮体量统一
  await page.goto(run.baseUrl + '/chat', { waitUntil: 'domcontentloaded' })
  const groupRow = page.locator('.chat-sidebar').getByText('项目群').last()
  await groupRow.waitFor({ timeout: 15000 })
  await groupRow.click()
  await page.locator('.chat-window__input-box').waitFor({ timeout: 15000 })
  const composerBefore = await page.evaluate(() => {
    const more = document.querySelector('.chat-window__more')
    const voice = document.querySelector('.chat-window__voice-toggle')
    const emoji = document.querySelector('.chat-window__emoji-btn')
    const csMore = more ? getComputedStyle(more) : null
    const csVoice = voice ? getComputedStyle(voice) : null
    return {
      moreShadow: csMore?.boxShadow || '',
      moreWidth: more ? Math.round(more.getBoundingClientRect().width) : 0,
      voiceWidth: voice ? Math.round(voice.getBoundingClientRect().width) : 0,
      emojiWidth: emoji ? Math.round(emoji.getBoundingClientRect().width) : 0,
      moreBg: csMore?.backgroundColor || '',
      voiceColor: csVoice?.color || ''
    }
  })
  assert.equal(composerBefore.moreShadow, 'none', `聊天 + 按钮不应再带刺眼色晕阴影: ${JSON.stringify(composerBefore)}`)
  assert.ok(Math.abs(composerBefore.moreWidth - composerBefore.voiceWidth) <= 2, `按钮尺寸应统一: ${JSON.stringify(composerBefore)}`)
  await maybeShot(page, '99a-chat-composer-idle')

  const chatInput = page.locator('.chat-window__input-box textarea').first()
  await chatInput.fill('风格统一测试')
  await page.locator('.chat-window__send span').waitFor({ timeout: 5000 })
  const sendStyle = await page.evaluate(() => {
    const el = document.querySelector('.chat-window__send span')
    const cs = el ? getComputedStyle(el) : null
    return { shadow: cs?.boxShadow || '', bg: cs?.backgroundColor || '', color: cs?.color || '' }
  })
  assert.equal(sendStyle.shadow, 'none', `发送按钮不应再带高饱和悬浮阴影: ${JSON.stringify(sendStyle)}`)
  await maybeShot(page, '99b-chat-composer-typing')

  assert.deepEqual(errors, [])
})

for (const app of [false, true]) {
  test((app ? 'APP' : 'Web') + ' 群管理卡片仅发起人能确认或取消，头像打开 AI 资料', { timeout: 45000 }, async (t) => {
    const context = await run.browser.newContext({
      viewport: { width: app ? 390 : 1440, height: 844 },
      hasTouch: app,
      isMobile: app,
      reducedMotion: 'reduce',
      userAgent: app ? 'Android YunmenhuApp/1.6.0' : undefined
    })
    t.after(() => context.close())
    await installPortalMotionFixtures(context, { baseUrl: run.baseUrl })
    await installExtraVeqnixFixtures(context)
    await context.route('https://fonts.googleapis.com/**', (r) => r.fulfill({ body: '' }))
    const group = { groupId: 18, groupName: '项目群', memberCount: 3, myRole: 1, unreadCount: 2, lastMessageId: 900, lastMessageTime: '2026-12-25 11:55:00.000' }
    const message = (msgId, content) => ({ msgId, groupId: 18, senderId: 602, msgType: 1, status: 1, content, mentionList: [], sendTime: '2026-12-25 11:56:00.000' })
    await context.route('**/api/im/groups/conversations**', (r) => r.fulfill({ json: { code: 200, data: [group] } }))
    await context.route('**/api/im/groups/18/messages**', (r) => r.fulfill({ json: { code: 200, data: { records: [message(900, '看一下这条')], pageNum: 1, hasMore: false } } }))
    const outgoing = []
    let chatSocket
    await context.routeWebSocket('**/ws/chat', socket => {
      chatSocket = socket
      socket.onMessage(raw => {
        const msg = JSON.parse(raw)
        if (msg.type === 'group_message') outgoing.push(msg.data.content)
      })
      socket.send(JSON.stringify({ type: 'ready', data: { userId: 501 } }))
    })
    const page = await context.newPage()
    page.setDefaultTimeout(10000)
    await page.goto(run.baseUrl + '/chat?groupId=18', { waitUntil: 'domcontentloaded' })
    await page.locator('.chat-window').getByText('看一下这条').waitFor()
    const dialog = page.locator('dialog[open]').filter({ hasText: '确认执行' })
    await context.route('**/api/im/global-bot/info', route => route.fulfill({ json: { code: 200, data: {
      botName: '本站小爱', signature: '群聊助手', welcomeMessage: '欢迎提问', enabled: true,
      privateChatEnabled: true, botUserId: 9001
    } } }))
    function card(id, action, initiatorId, token) {
      const title = action === 'mute' ? '确认禁言' : '确认移出群聊'
      const content = JSON.stringify({ action, title, targetId: '602', targetName: '林清', targetAvatar: '/apple-touch-icon.png', initiatorId, groupId: '18', token, expiresAtMs: Date.now() + 180000 })
      chatSocket.send(JSON.stringify({ type: 'group_message', data: { ...message(id, content), senderBot: true, senderId: -2, msgType: 13 } }))
    }
    card(901, 'mute', '701', '11111111')
    await page.locator('.chat-window').getByText('确认禁言').first().waitFor()
    assert.equal(await dialog.count(), 0)
    card(902, 'mute', '501', '1234abef')
    const cards = page.getByRole('group', { name: '机器人操作确认' })
    await cards.nth(1).getByText('操作对象').waitFor()
    assert.equal(await dialog.count(), 0)
    assert.equal(await cards.first().getByRole('button').count(), 0)
    await page.locator('.message-row.is-bot .message-row__avatar').last().click()
    const profile = page.getByRole('dialog', { name: 'AI 资料' })
    await profile.getByText('本站小爱').waitFor()
    await profile.getByText('欢迎提问').waitFor()
    await profile.getByRole('button', { name: '关闭 AI 资料' }).click()
    await cards.nth(1).getByRole('button', { name: '取消', exact: true }).click()
    card(903, 'remove', '501', '7654abcd')
    await cards.nth(2).getByText('确认执行').click()
    assert.equal(await dialog.count(), 0)
    await cards.nth(2).getByText('已提交').waitFor()
    assert.deepEqual(outgoing, ['取消 1234abef', '确认 7654abcd'])
  })
}

test('液态主题范围、光纹、恢复，音乐收藏和本机记录，天气区县联动', { timeout: 90000 }, async t => {
  const context = await run.browser.newContext({
    viewport: { width: 360, height: 740 }, isMobile: true, hasTouch: true,
    userAgent: 'Android YunmenhuApp/1.5.0', reducedMotion: 'reduce'
  })
  t.after(() => context.close())
  await installPortalMotionFixtures(context, { baseUrl: run.baseUrl })
  await installExtraVeqnixFixtures(context)
  const page = await context.newPage()
  page.setDefaultTimeout(10000)
  const errors = []
  page.on('pageerror', err => errors.push(err.message))
  const visit = path => page.goto(run.baseUrl + path, {waitUntil:'domcontentloaded'})
  const tap = name => page.getByRole('button', {name, exact: typeof name === 'string'}).tap()
  const stored = () => page.evaluate(() => JSON.parse(localStorage.getItem('veqnix-theme:v1')))
  await visit('/me?tab=theme')
  const field = page.getByLabel('颜色值')
  await field.fill('#zzz')
  await page.getByRole('alert').filter({hasText:'请输入 6 位色号'}).waitFor()
  await field.fill('#167E64')
  assert.equal((await stored()).seed, '#167E64')
  const action = () => page.evaluate(() => getComputedStyle(document.documentElement).getPropertyValue('--lg-action'))
  const full = await action()
  await tap(/^应用范围/)
  await tap(/^仅背景/)
  assert.equal((await stored()).scope,'wall')
  assert.notEqual(await action(),full)
  await tap('应用到所有页面')
  await tap(/^背景光纹/)
  await page.locator('input[type=range]').fill('35')
  await tap('关闭')
  await visit('/forum')
  await page.locator('.vx-forum-page').waitFor()
  assert.equal(await page.locator('html').getAttribute('data-liquid'),'wall')
  assert.equal((await stored()).texture,35)
  await tap('收藏的帖子')
  await page.getByText(/本机收藏/).waitFor()
  await visit('/me?tab=theme')
  await visit('/non-existent-top-404-path')
  await tap('回到首页')
  await tap('编辑常用服务')
  const slots = page.locator('.vx-ed-slot')
  const before = await slots.allTextContents()
  await page.locator('.vx-ed-choice').last().tap()
  const changed = await slots.allTextContents()
  assert.notDeepEqual(changed,before)
  await tap('恢复默认')
  await tap('撤销')
  assert.deepEqual(await slots.allTextContents(),changed)
  await visit('/me?tab=theme')
  await tap('恢复默认设置')
  await tap('恢复默认')
  const defaults = await stored()
  assert.deepEqual([defaults.scope,defaults.texture,defaults.seed],['all',100,'#5A68F8'])
  await page.evaluate(() => localStorage.setItem('veqnix:recentTracks:v1:501',JSON.stringify([{id:'1',title:'雨后'}])))
  await visit('/music')
  await page.getByRole('button',{name:/雨天书房/}).first().tap()
  await tap('收藏歌单')
  await page.getByRole('button',{name:'已收藏',exact:true}).waitFor()
  await tap('关闭')
  await page.getByRole('tab',{name:'我的',exact:true}).tap()
  await tap('收藏歌单')
  await page.getByRole('dialog').getByText(/雨天书房/).waitFor()
  await tap('关闭')
  await tap('最近播放')
  await tap('清空记录')
  await tap('确认清空')
  await page.getByText('暂无最近播放记录').waitFor()
  await visit('/subscribe')
  await tap('天气操作')
  await page.getByRole('dialog').getByRole('button',{name:'添加订阅'}).tap()
  await page.getByLabel('省份',{exact:true}).selectOption('浙江')
  await page.getByLabel('城市',{exact:true}).selectOption('杭州')
  const district = page.getByLabel('区县',{exact:true})
  await district.selectOption('西湖区')
  await page.getByLabel('城市',{exact:true}).selectOption('宁波')
  assert.equal(await district.inputValue(),'')
  assert.deepEqual(errors,[])
})

test('回答反馈校验及群协作的任务、投票和清单负责人', {timeout: 70000}, async t => {
  const context = await run.browser.newContext({
    viewport:{width:390,height:844}, isMobile:true, hasTouch:true,
    userAgent:'Android YunmenhuApp/1.7.0', reducedMotion:'reduce'
  })
  t.after(() => context.close())
  await installPortalMotionFixtures(context, {baseUrl:run.baseUrl})
  await installExtraVeqnixFixtures(context)
  const stub = (url, data) => context.route('**/screen-api/' + url, r => r.fulfill({json:{code:200,data}}))
  const page = await context.newPage()
  const errors = []
  page.on('pageerror', err => errors.push(err.message))
  page.setDefaultTimeout(9000)
  const button = name => page.getByRole('button',{name,exact: typeof name === 'string'})
  const visit = path => page.goto(run.baseUrl + path,{waitUntil:'domcontentloaded'})
  let feedback
  await stub('ai/assistant/v1/sessions', [{id:42,sessionName:'工作周报',messageCount:2}])
  await stub('ai/assistant/v1/sessions/42/generations', {
    messages:[{id:1,role:'user',content:'整理周报'},{id:2,role:'assistant',content:'周报内容'}],actions:[],generations:[]
  })
  await context.route('**/ai/assistant/v1/messages/2/feedback', r => {
    feedback = r.request().postDataJSON()
    return r.fulfill({json:{code:200}})
  })
  await visit('/assistant?sessionId=42')
  await button('回答反馈').tap()
  assert.equal(await button('提交反馈').isDisabled(),true)
  await button('遗漏了内容').tap()
  await page.getByLabel('补充说明',{exact:true}).fill('请补充日期')
  await maybeShot(page, '101-feedback')
  await button('提交反馈').tap()
  await button('已收到你的反馈').waitFor()
  assert.deepEqual(feedback,{reason:'遗漏了内容',detail:'请补充日期'})
  const group = {groupId:18,groupName:'项目群',memberCount:2,myRole:1,unreadCount:0,lastMessageId:900}
  await stub('api/im/groups/conversations**',[group])
  await stub('api/im/groups/18',group)
  await stub('api/im/groups/18/members**', [
    {userId:501,nickName:'动效验收',role:1,status:0},{userId:701,nickName:'林清',role:3,status:0}
  ])
  await stub('api/im/groups/18/messages**',{records:[],pageNum:1,hasMore:false})
  await stub('api/im/groups/18/messages/search**',{records:[
    {msgType:10, content:JSON.stringify({taskId:31})},{msgType:11,content:JSON.stringify({voteId:32})}
  ],hasMore:false})
  await stub('api/im/groups/18/tasks/31',{taskId:31,groupId:18,title:'准备资料',status:0,confirmedCount:1,total:2})
  await stub('api/im/groups/18/votes/32',{voteId:32,groupId:18,title:'选择日期',status:1,totalVoters:2})
  await visit('/chat?groupId=18')
  await button('查看群资料').first().tap()
  await button(/任务与投票/).first().tap()
  await page.getByText('准备资料',{exact:true}).waitFor()
  await maybeShot(page, '102-group')
  await button('已结束').tap()
  await page.getByText('选择日期',{exact:true}).waitFor()
  await button('发起任务').tap()
  await button('＋ 添加').tap()
  await page.getByLabel('清单项 1',{exact:true}).fill('资料清单')
  await button('负责人 1').tap()
  await button(/林清.*群成员/).tap()
  await page.locator('.app-modal__dialog[open]').filter({hasText:'选择负责人'}).getByRole('button',{name:'完成'}).tap()
  await page.getByLabel('负责人 1',{exact:true}).filter({hasText:'林清'}).waitFor()
  await maybeShot(page, '103-list')
  assert.deepEqual(errors,[])
})

test('音乐分享在确认后通过当前账号发送到所选好友，快捷操作可返回', {timeout:50000}, async t => {
  const context = await run.browser.newContext({
    viewport:{width:390,height:844}, isMobile:true, hasTouch:true,
    userAgent:'Android YunmenhuApp/1.7.0', reducedMotion:'reduce'
  })
  t.after(() => context.close())
  await installPortalMotionFixtures(context, {baseUrl:run.baseUrl})
  await installExtraVeqnixFixtures(context)
  const payloads = []
  await context.routeWebSocket('**/ws/chat', socket => {
    socket.send(JSON.stringify({type:'ready',data:{userId:501}}))
    socket.onMessage(raw => {
      const frame = JSON.parse(String(raw))
      if (frame.type === 'message') payloads.push(frame.data)
    })
  })
  await context.route('**/api/im/conversation', r => r.fulfill({json:{code:200,data:{
    peerUserId:r.request().postDataJSON().userId,conversationId:101,peerNickName:'林清'
  }}}))
  const page = await context.newPage()
  page.setDefaultTimeout(8500)
  const tap = name => page.getByRole('button',{name,exact:typeof name === 'string'}).tap()
  await page.goto(run.baseUrl + '/music',{waitUntil:'domcontentloaded'})
  await tap('雨后更多操作')
  await tap('分享给好友')
  await tap(/林清.*lin/)
  await maybeShot(page,'104-share')
  assert.equal(payloads.length,0)
  await tap('确认发送')
  await page.getByRole('dialog',{name:'分享给好友'}).waitFor({state:'hidden'})
  assert.equal(payloads.length,1)
  assert.equal(String(payloads[0].receiverId),'701')
  assert.ok(payloads[0].content.includes('雨后'))
  await page.goto(run.baseUrl + '/chat',{waitUntil:'domcontentloaded'})
  await tap('快捷操作')
  await page.getByRole('dialog',{name:'快捷操作'}).waitFor()
  await maybeShot(page,'105-quick')
  await tap('发起私聊')
  await page.getByRole('button',{name:'好友',exact:true}).waitFor()
  await tap('快捷操作')
  await tap('跨站私聊')
  await page.getByRole('dialog',{name:'跨站私聊'}).waitFor()
  let attempts = 0
  await page.route('**/api/im/federation/direct-messages', r => {
    attempts++
    return r.fulfill({ json: { code: 403, msg:'暂未开放跨站私聊' } })
  })
  const direct = page.getByRole('dialog',{name:'跨站私聊'})
  await direct.getByLabel('跨站地址').fill('1024@example.org')
  await direct.getByRole('button',{name:'发起私聊'}).tap()
  await direct.getByRole('alert').waitFor({timeout:5000})
  assert.equal(await direct.getByLabel('跨站地址').inputValue(), '1024@example.org')
  await direct.getByRole('button',{name:'重试'}).tap()
  await direct.getByRole('alert').waitFor({timeout:5000})
  assert.equal(attempts, 2)
  await page.keyboard.press('Escape')
  await page.getByRole('dialog',{name:'跨站私聊'}).waitFor({state:'hidden'})
})

test('邮箱换绑须经服务端确认，验证结果隐藏完整地址且原生返回恢复账户安全', async t => {
  const context = await run.browser.newContext({
    viewport: { width: 390, height: 844 }, isMobile: true, hasTouch: true,
    userAgent: 'Android YunmenhuApp/1.7.0', reducedMotion: 'reduce'
  })
  t.after(() => context.close())
  await installPortalMotionFixtures(context, { baseUrl: run.baseUrl })
  await installExtraVeqnixFixtures(context)
  let request
  await context.route('**/system/user/profile/email', r => {
    request = r.request().postDataJSON()
    return r.fulfill({ json: { code: 200 } })
  })
  const page = await context.newPage()
  page.setDefaultTimeout(10000)
  await page.goto(run.baseUrl + '/me?tab=security', { waitUntil: 'domcontentloaded' })
  await page.getByRole('button', { name: '更换邮箱' }).tap({timeout: 35000})
  await page.getByLabel('邮箱地址').fill('testuser@example.com')
  await page.evaluate(() => window.dispatchEvent(new CustomEvent('yunmenhu:verifyEmailOpen')))
  await page.waitForURL(/method=email/)
  assert.equal(await page.getByLabel('邮箱地址').inputValue(), 'testuser@example.com')
  assert.equal(request, undefined)
  await page.getByLabel('邮箱验证码').fill('345671')
  await page.getByRole('button', { name: '验证并换绑' }).tap()
  await page.getByText('邮箱已验证', { exact: true }).waitFor()
  assert.deepEqual(request, { email: 'testuser@example.com', emailCode: '345671' })
  assert.ok(!(await page.locator('.vx-email-receipt').innerText()).includes('testuser@'))
  await maybeShot(page, 'done-email')
  await page.evaluate(() => window.dispatchEvent(new CustomEvent('yunmenhu:back', { cancelable: true })))
  await page.locator('.vx-security-page').waitFor()

  // A fresh email link is navigation only. It cannot pre-fill a code or manufacture a receipt.
  request = undefined
  await page.goto(run.baseUrl + '/app/verify-email?code=123456', { waitUntil: 'domcontentloaded' })
  await page.getByLabel('邮箱验证码').waitFor({timeout:30000})
  assert.equal(await page.getByLabel('邮箱验证码').inputValue(), '')
  assert.equal(await page.locator('.vx-email-receipt').count(), 0)
  assert.ok(!page.url().includes('123456'))
  assert.equal(request, undefined)
})

async function glassScenario(t, width = 390) {
  const context = await run.browser.newContext({
    viewport: { width, height: 844 }, isMobile: true, hasTouch: true,
    userAgent: 'Android YunmenhuApp/1.7.0', reducedMotion: 'reduce'
  })
  t.after(() => context.close())
  await installPortalMotionFixtures(context, { baseUrl: run.baseUrl })
  await installExtraVeqnixFixtures(context)
  const page = await context.newPage()
  const errors = []
  page.on('pageerror', error => errors.push(error.message))
  t.after(() => assert.deepEqual(errors, []))
  page.setDefaultTimeout(12000)
  const visit = url => page.goto(run.baseUrl + url, { waitUntil:'domcontentloaded' })
  const button = name => page.getByRole('button', { name, exact:typeof name === 'string' })
  const ok = (r, data) => r.fulfill({ json:{ code:200, data } })
  return { context, page, visit, button, ok }
}

test('设备下线取消不提交，逐台退出与退出其他设备使用不同请求', async t => {
  const { context, page, visit, button, ok } = await glassScenario(t, 320)
  const calls = []
  const devices = [{id:'current',current:true,deviceName:'当前手机'},{id:'laptop',deviceName:'电脑'},{id:'tablet',deviceName:'平板'}]
  await context.route('**/screen-api/auth/sessions**', r => {
    if (r.request().method() === 'DELETE') {
      const id = new URL(r.request().url()).pathname.split('/').at(-1)
      calls.push(id)
      devices.splice(1, id === 'sessions' ? 2 : 1)
      return ok(r)
    }
    return ok(r, devices)
  })
  await visit('/me?tab=security')
  const single = page.locator('.vx-dev-row').filter({hasText:'电脑'}).getByRole('button')
  await single.tap()
  await button('取消').tap()
  assert.deepEqual(calls, [])
  await single.tap()
  await button('确认退出').tap()
  await single.waitFor({state:'hidden'})
  assert.deepEqual(calls, ['laptop'])
  await button('退出其他设备').tap()
  await button('取消').tap()
  assert.equal(calls.length, 1)
  await button('退出其他设备').tap()
  await button('确认退出').tap()
  await page.locator('.vx-dev-row').filter({hasText:'平板'}).waitFor({state:'hidden'})
  assert.deepEqual(calls, ['laptop','sessions'])
  assert.equal(await page.locator('.vx-dev-row').count(), 1)
})

test('笔试保存失败可以重试，取消交卷保留答案，确认后仅提交一次', async t => {
  const { context, page, visit, button } = await glassScenario(t)
  const drafts = [], submissions = []
  const path = '**/screen-api/resume/api/flow/flow-demo-1'
  await context.route(path, r => r.fulfill({ json: {
    flow:{flowId:'flow-demo-1',status:'WAITING_HUMAN',currentNode:'writtenExam'}, nodes:[],
    candidate:{name:'林清'}, questions:[{id:1,type:'CASE',content:'怎么验证需求？'}]
  }}))
  await context.route(path+'/exam/draft', r => {
    drafts.push(r.request().postDataJSON())
    return drafts.length === 1 ? r.abort() : r.fulfill({ json:{} })
  })
  await context.route(path+'/exam/answers', r => {
    submissions.push(r.request().postDataJSON())
    return r.fulfill({ json:{} })
  })
  await visit('/flow/flow-demo-1')
  await page.locator('#answer-1').fill('通过访谈验证')
  await button('重试保存').tap()
  await page.getByText('草稿已保存').waitFor()
  assert.equal(drafts.length, 2)
  assert.deepEqual(drafts[1], drafts[0])
  await button('完成对话并提交').tap()
  await button('继续检查').tap()
  assert.equal(submissions.length, 0)
  assert.equal(await page.locator('#answer-1').inputValue(), '通过访谈验证')
  await button('完成对话并提交').tap()
  await button('确认交卷').tap()
  await page.getByText('笔试答案已提交').waitFor()
  assert.deepEqual(submissions, [{ answers:[{questionId:1,answer:'通过访谈验证'}] }])
})

test('群管理取消头像预览与禁言不会写入，确认禁言传递时长和原因', async t => {
  const { context, page, visit, button, ok } = await glassScenario(t)
  const group = {groupId:18,groupName:'项目群',memberCount:2,myRole:1,unreadCount:0,lastMessageId:900}
  const calls = []
  const base = '**/screen-api/api/im/groups/'
  await context.route(base+'conversations**', r => ok(r,[group]))
  await context.route(base+'18', r => ok(r,group))
  await context.route(base+'18/members**', r => ok(r,[
    {userId:501,nickName:'群主',role:1,status:'0'},{userId:701,nickName:'林清',role:3,status:'0',muted:calls.length>0}
  ]))
  await context.route(base+'18/messages**', r => ok(r,{records:[],pageNum:1,hasMore:false}))
  await context.route(base+'18/mute/701', r => {
    calls.push(r.request().postDataJSON())
    return ok(r)
  })
  const writes = []
  page.on('request', r => { if (r.method() !== 'GET' && /upload|groups\/18$/.test(r.url())) writes.push(r.url()) })
  await visit('/chat?groupId=18')
  await button('查看群资料').first().tap()
  await page.getByRole('dialog',{ name:'群资料' }).getByRole('button',{name:'群管理'}).tap()
  await page.locator('.group-drawer__avatar ~ input[type=file]').first().setInputFiles('public/images/liquid/A1.jpg')
  await page.getByAltText('新群头像预览').waitFor()
  await button('取消').tap()
  assert.deepEqual(writes, [])
  await page.locator('.group-drawer__member-btn').filter({hasText:'林清'}).first().tap()
  await button('禁言').tap()
  await button('取消').tap()
  assert.deepEqual(calls, [])
  await button('禁言').tap()
  await button('1 小时').tap()
  await page.getByLabel('禁言原因').fill('重复发送')
  await button('确认禁言').tap()
  await button('解除禁言').waitFor()
  assert.deepEqual(calls, [{minutes:60, reason:'重复发送'}])
})

test('APP 回应名单按表情筛选，仅本人可撤销自己的回应', async t => {
  const {context,page,visit,button,ok} = await glassScenario(t)
  const message = {
    msgId:900, conversationId:101, senderId:701, receiverId:501,
    content:'周末一起出发', msgType:1, sendTime:'2026-12-24 12:00:00.000',
    reactions:[{emoji:'👍',userIds:['501','701']},{emoji:'🎉',userIds:['701']}]
  }
  const calls = []
  await context.route('**/screen-api/api/im/messages?**', r => ok(r,{records:[message],pageNum:1,hasMore:false}))
  await context.route('**/screen-api/api/im/messages/900/reactions',r => {
    calls.push(r.request().postDataJSON())
    return ok(r,{...message,reactions:[{emoji:'👍',userIds:['701']},{emoji:'🎉',userIds:['701']}]})
  })
  await visit('/chat?conversationId=101')
  await page.getByText('周末一起出发', {exact:true}).waitFor({timeout:30000})
  await button('查看回应成员').tap()
  const dialog = page.getByRole('dialog',{name:'回应这条消息'})
  await dialog.getByRole('button',{name:'🎉 1'}).tap()
  assert.equal(await dialog.getByRole('button',{name:'取消回应'}).count(),0)
  await dialog.getByRole('button',{name:'👍 2'}).tap()
  await dialog.getByRole('button',{name:'取消回应'}).tap()
  await dialog.waitFor({state:'hidden'})
  assert.deepEqual(calls,[{emoji:'👍',active:false}])
})

test('个人动态页同名备注保存后可重新编辑和清空', async t => {
  const { context, page, visit, button, ok } = await glassScenario(t)
  const profile = { userId: 702, userName: 'lin', nickName: '林清', remark: '林清', customRemark: false }
  const writes = []
  await context.route('**/api/im/users/702/*', route => {
    if (route.request().method() === 'PUT') {
      const { remark } = route.request().postDataJSON()
      writes.push(remark)
      Object.assign(profile, { remark: remark || profile.nickName, customRemark: Boolean(remark) })
    }
    return ok(route, profile)
  })
  await visit('/moments/702')
  await page.locator('.vx-mo-name').filter({ hasText: '林清' }).waitFor()
  const input = page.getByPlaceholder(/未设置好友备注/)
  for (const [before, after] of [['', '林清'], ['林清', '']]) {
    await button('修改备注').tap()
    assert.equal(await input.inputValue(), before)
    await input.fill(after)
    await button('保存备注').tap()
    await input.waitFor({ state: 'hidden' })
  }
  assert.deepEqual(writes, ['林清', ''])
})

test('好友资料的封面、备注、免打扰和聊天记录使用当前会话', async t => {
  const { context, page, visit, button, ok } = await glassScenario(t)
  const updates = []
  await context.route('**/screen-api/api/im/conversations/101/notify', route => {
    updates.push(route.request().postDataJSON())
    return ok(route, { notifyMuted:true })
  })
  await visit('/chat?conversationId=101')
  await button('查看对方资料').first().tap()
  const card = page.locator('.im-overlay.profile-card')
  await card.getByText('好友资料', { exact:true }).waitFor()
  assert.match(await card.locator('.profile-card__head').evaluate(e => getComputedStyle(e).backgroundImage), /sea\.jpg/)
  await button('修改备注').tap()
  assert.ok(await card.locator('.profile-card__remark-row input').evaluate(e => e.matches(':focus')))
  await card.getByRole('switch', { name:'消息免打扰' }).tap()
  await card.locator('[role=switch][aria-checked=true]').waitFor()
  assert.deepEqual(updates, [{ muted:true }])
  await card.getByText('查找聊天记录').tap()
  await page.getByText(/与.*林清.*的聊天记录/).first().waitFor()
})

test('音乐登录过期时可以重新扫码、刷新状态或取消解绑', async t => {
  const { context, page, visit, button, ok } = await glassScenario(t)
  await context.route('**/screen-api/api/music/account', route => ok(route, {
    providerName:'音乐平台', nickname:'林屿', bound:true, status:'2', bindable:true, serviceEnabled:true
  }))
  await visit('/music')
  await page.getByRole('tab', { name:'我的', exact:true }).tap()
  await page.locator('.vx-acct-card', { hasText:'登录已失效' }).tap()
  assert.ok(await button('重新扫码').isEnabled())
  assert.ok(await button('刷新登录状态').isEnabled())
  await button('解除绑定').tap()
  await page.getByText('解除音乐账号绑定？', { exact:true }).waitFor()
  await button('取消').last().tap()
  await button('重新扫码').waitFor()
})

test('歌曲不可用时重试同一首，下一首按请求时的列表切换', async t => {
  const { context, page, visit, button, ok } = await glassScenario(t)
  const requested = []
  await context.route('**/screen-api/api/music/recommend/new-songs**', route => ok(route, [
    { id:951, title:'海边来信', artist:'南屿' }, { id:952, title:'夜航', artist:'星海' }
  ]))
  await context.route('**/screen-api/api/music/player/tracks/**', route => {
    const endpoint = new URL(route.request().url()).pathname.split('/').at(-1)
    if (endpoint === 'lyrics') return ok(route, {})
    requested.push(endpoint)
    return ok(route, { playable:false, playbackIssue:{ message:'音频加载失败' } })
  })
  await visit('/music')
  await page.locator('.vx-track-main', { hasText:'海边来信' }).first().tap()
  const alert = page.locator('.vx-playback-error')
  await alert.getByText('海边来信').waitFor()
  await button('重试').tap()
  await alert.getByText('音频加载失败').waitFor()
  await alert.getByText('下一首').tap()
  await alert.getByText('夜航').waitFor()
  await alert.getByRole('button', { name:'上一首' }).tap()
  await alert.getByText('海边来信').waitFor()
  assert.deepEqual(requested, ['951', '951', '952', '951'])
})

test('再来一局显示本桌确认状态，等待时不能反复发送', async t => {
  const { context, page, visit, ok } = await glassScenario(t)
  let requests = 0
  await context.route('**/screen-api/api/game/ddz/rooms/18**', route => {
    const path = new URL(route.request().url()).pathname
    if (path.endsWith('/rematch')) {
      requests++
      return ok(route, {})
    }
    if (path.endsWith('/messages')) return ok(route, { records:[] })
    return ok(route, {
      roomId:18, roomNo:'D308', status:'SETTLED', mySeat:0,
      seats:['我','小乔','林清'].map((nickName, seatNo) => ({
        nickName, seatNo, rematch: requests && seatNo < 2 ? 1 : 0
      }))
    })
  })
  await visit('/game/ddz/room/18')
  await page.locator('.vx-rematch-btn').tap()
  await page.getByText('等待牌友确认').waitFor()
  await page.getByText('等待回应').waitFor()
  assert.equal(await page.getByText('已确认', { exact:true }).count(), 2)
  assert.equal(await page.locator('.vx-rematch-btn').count(), 0)
  assert.equal(requests, 1)
})

test('普通成员从群资料直接查看置顶、编辑昵称和取消退出群聊', async t => {
  const { context, page, visit, button, ok } = await glassScenario(t)
  const group = { groupId:18, groupName:'周末小组', memberCount:3, myRole:3, ownerUserId:701, unreadCount:0 }
  let writes = 0
  await context.route('**/screen-api/api/im/groups/**', route => {
    const path = new URL(route.request().url()).pathname
    if (route.request().method() !== 'GET' && /leave|dissolve/.test(path)) writes++
    if (path.endsWith('/conversations')) return ok(route, [group])
    if (path.endsWith('/bot')) return ok(route, { botName:'小云', enabled:true, canEdit:false })
    if (path.endsWith('/bot/personal')) return ok(route, { sources:[], preference:'简短回答' })
    if (path.endsWith('/members')) return ok(route, [
      { userId:501, nickName:'林屿', role:3, status:'0' }, { userId:701, nickName:'苏晴', role:1, status:'0' },
      { userId:-2, nickName:'小云', role:4, bot:true, status:'0' }
    ])
    if (path.endsWith('/messages')) return ok(route, { records:[], pageNum:1, hasMore:false })
    return ok(route, path.endsWith('/18') ? group : [])
  })
  for (const action of ['发起群任务', '发起群投票']) {
    await visit('/chat?groupId=18')
    await button('更多聊天功能').tap()
    const tools = page.getByRole('group', { name: '聊天工具' })
    assert.equal(await tools.getByRole('button').count(), 6)
    await button(action).tap()
    await page.getByRole('dialog').getByText(action, { exact: true }).first().waitFor()
  }
  for (const action of ['群置顶', '我的群昵称', '我的回复偏好', '退出群聊']) {
    await visit('/chat?groupId=18')
    await button('查看群资料').first().tap()
    const card = page.locator('.group-profile-card')
    assert.equal(await card.getByText('群管理', { exact:true }).count(), 0)
    await card.getByRole('button', { name:new RegExp('^' + action) }).tap()
    if (action === '群置顶') await page.locator('.group-drawer .empty-pins').waitFor()
    if (action === '我的回复偏好') assert.equal(await page.getByRole('textbox', { name: action }).inputValue(), '简短回答')
    if (action === '我的群昵称') await page.getByRole('textbox', { name:action }).waitFor()
    if (action === '退出群聊') {
      await button('确认退出').waitFor()
      await button('取消').last().tap()
    }
  }
  assert.equal(writes, 0)
})

test('窄屏会话菜单能关闭并进入聊天记录，私聊工具不包含群操作', async t => {
  const { page, visit, button } = await glassScenario(t, 320)
  await visit('/chat?conversationId=101')
  const toggle = button('更多会话操作')
  await toggle.tap()
  const search = button('查找聊天记录')
  await search.waitFor()
  await page.keyboard.press('Escape')
  await search.waitFor({ state: 'hidden' })
  assert.equal(await toggle.getAttribute('aria-expanded'), 'false')
  await button('更多聊天功能').tap()
  const tools = page.getByRole('group', { name: '聊天工具' })
  await tools.waitFor()
  assert.equal(await tools.getByRole('button').count(), 4)
  await toggle.tap()
  await search.tap()
  await page.getByText(/与.*林清.*的聊天记录/).first().waitFor()
})

test('窄屏开房规则支持放弃和保存，切换游戏后显示对应规则', async t => {
  const { page, visit, button } = await glassScenario(t, 320)
  await visit('/game/mahjong')
  const details = page.locator('.vx-lobby-page > .vx-rule-card .vx-rule-details')
  await details.tap()
  const rules = page.getByRole('dialog', { name: '牌局规则' })
  const score = rules.getByLabel('底分', { exact: true })
  await score.fill('5')
  await rules.getByRole('button', { name: /番数表/ }).tap()
  const fans = page.getByRole('dialog', { name: '番数表' })
  await fans.getByText('本局底分 5 分').waitFor()
  assert.equal(await fans.locator('.vx-fan-row').count(), 6)
  await button('返回牌局规则').tap()
  await score.waitFor()
  assert.equal(await score.inputValue(), '5')
  await rules.getByRole('button', { name: '关闭' }).tap()
  await rules.waitFor({ state: 'hidden' })
  await details.tap()
  assert.equal(await score.inputValue(), '1')
  await score.fill('5')
  await button('保存规则').tap()
  await rules.waitFor({ state: 'hidden' })
  assert.match(await details.innerText(), /底分\s*5/)
  await page.getByRole('tab', { name: '狼人杀' }).tap()
  await details.filter({ hasText: '角色与时限' }).waitFor()
  await details.tap()
  await page.getByRole('dialog', { name: '角色与时限' }).waitFor()
  assert.equal(await page.evaluate(() => document.documentElement.scrollWidth), 320)
})

test('五子棋等待页保留房主座位，选人后只邀请所选好友，满员后隐藏入口', async t => {
  const { context, page, visit, button, ok } = await glassScenario(t, 320)
  const room = { status: 'WAITING', roomId: 19, roomNo: 'AB123', ownerId: 501, blackPlayerId: 501, blackNickName: '林屿' }
  const sent = []
  await context.route('**/screen-api/api/game/rooms/19**', route => {
    const path = new URL(route.request().url()).pathname
    if (path.endsWith('/invite')) {
      sent.push(route.request().postDataJSON())
      return ok(route, { id: 91 })
    }
    return ok(route, path.endsWith('/19') ? room : [])
  })
  await context.route('**/screen-api/api/im/users?**', route =>
    ok(route, { records: [{ userId: 702, nickName: '小乔', userName: 'qiao' }], pageNum: 1, hasMore: false }))
  await visit('/game/gomoku/room/19')
  await page.getByText('1 / 2 人').waitFor()
  await button('解散房间').tap()
  const confirm = page.getByRole('dialog', { name: '确定解散房间？' })
  await confirm.getByText(/AB123/).waitFor()
  await confirm.getByRole('button', { name: '保留房间' }).tap()
  await confirm.waitFor({ state: 'hidden' })
  await button('邀请好友入座').tap()
  await page.locator('.opponent-picker__user').filter({ hasText: '小乔' }).tap()
  const invited = page.waitForResponse(r => r.url().endsWith('/game/rooms/19/invite'))
  await button('发送邀请').tap()
  await invited
  assert.deepEqual(sent, [{ inviteeId: 702 }])
  Object.assign(room, { whitePlayerId: 702, whiteNickName: '小乔' })
  await page.reload()
  await page.getByText('2 / 2 人').waitFor()
  assert.equal(await page.getByRole('button', { name: /邀请好友/ }).count(), 0)
})

test('APP 旧布局共用服务抽屉、外观偏好和原生返回，跨站开关沿用主题', async t => {
  const { context, page, visit, ok } = await glassScenario(t, 320)
  await context.route('**/screen-api/api/im/federation/me', r =>
    ok(r, { available: true, myAddress: '501@lxq.example', allowFederatedDm: true }))
  await context.addInitScript(() => {
    if (!localStorage.getItem('veqnix-theme:v1')) {
      localStorage.setItem('veqnix-theme:v1', JSON.stringify({ mode: 'dark', seed: '#1FA97A', solidGlass: true }))
    }
  })
  await visit('/my-resumes')
  const trigger = page.locator('.site-header__menu-button')
  await trigger.tap()
  const services = page.getByRole('dialog', { name: '全部服务' })
  await services.getByText('薄荷绿').waitFor()
  await services.getByRole('searchbox').fill('无匹配服务')
  await services.getByText('没有找到匹配的服务').waitFor()
  await services.getByText('清除搜索').tap()
  const back = () => page.evaluate(() => !window.dispatchEvent(new CustomEvent('yunmenhu:back', { cancelable: true })))
  assert.equal(await back(), true)
  await services.waitFor({ state: 'hidden' })
  for (const action of ['暂停背景动效', '切换主题']) {
    await page.locator('.yun-note-trigger').tap()
    await page.locator('.yun-note__input').fill(action)
    await page.locator('.yun-note__option[id^=yun-note-option-toggle-]').filter({ hasText: action }).tap()
    await page.locator('.yun-note[open]').waitFor({ state: 'hidden' })
  }
  const prefs = await page.evaluate(() => JSON.parse(localStorage.getItem('veqnix-theme:v1')))
  assert.equal(prefs.ambientPaused, true)
  assert.equal(prefs.mode, 'light')
  assert.equal(await page.locator('html').getAttribute('data-veqnix-app'), null)
  assert.equal(await page.evaluate(() => localStorage.getItem('lxq-portal-appearance:v1')), null)
  await trigger.tap()
  await services.getByText('系统设置').tap()
  await page.locator('.mic-settings').waitFor()
  const toggle = page.getByRole('switch', { name: '允许跨站私聊' })
  await toggle.waitFor()
  assert.equal(await toggle.getAttribute('aria-checked'), 'true')
  assert.equal(await page.locator('html').getAttribute('data-veqnix-mode'), 'light')
  assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), true)
})

test('APP 游客阅读协议共用目录与深色外观，关闭后保留登录输入', async t => {
  const { context, page, visit } = await glassScenario(t)
  await context.clearCookies()
  await context.addInitScript(() => {
    localStorage.setItem('veqnix-theme:v1', JSON.stringify({ mode: 'dark', seed: '#5A68F8' }))
  })
  await visit('/login')
  const account = page.getByLabel('登录账号、邮箱或手机号')
  await account.fill('review')
  for (const path of ['/privacy', '/terms']) {
    await page.locator('a[href="' + path + '"]').first().tap()
    const reader = page.locator('.vx-sheet-panel .vx-policy-card')
    await reader.getByText('章节目录').tap()
    await reader.locator('.chapters button').first().tap()
    assert.equal(await reader.locator('h2').first().evaluate(el => el === document.activeElement), true)
    assert.equal(await reader.locator('.vx-policy-p').first().evaluate(el => getComputedStyle(el).color),
      'rgb(196, 205, 234)')
    await page.locator('.vx-sheet-panel .vx-sheet-close').tap()
    await reader.waitFor({ state: 'hidden' })
  }
  assert.equal(await account.inputValue(), 'review')
})
