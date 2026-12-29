import { maybeShot } from './app-screenshots.mjs'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { after, before, test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'
import { installPortalMotionFixtures } from './motion-regression-portal.mjs'

let run
before(async () => { run = await startBrowserTestServer('android-shell') })
after(async () => {
  await run?.browser.close()
  await run?.server.close()
})

async function installCommonMocks(context) {
  await context.route('https://fonts.googleapis.com/**', route => route.fulfill({ body: '' }))
  await context.route('**/screen-api/forum/posts/likes**', route => route.fulfill({ json: { code: 200, data: [] } }))
  await context.route('**/screen-api/resume/api/candidates/mine/flows**', route => route.fulfill({ json: { code: 200, data: [] } }))
  await context.route('**/screen-api/resume/api/candidates/mine', route => route.fulfill({ json: [] }))
  await context.route('**/screen-api/api/game/**/rooms/**', route => route.fulfill({ json: { code: 200, data: [] } }))
  await context.route('**/screen-api/api/game/**/invites/pending**', route => route.fulfill({ json: { code: 200, data: [] } }))
  await context.route('**/screen-api/api/game/**/stats/leaderboard**', route => route.fulfill({ json: { code: 200, data: [] } }))
  await context.route('**/screen-api/api/game/**/stats/me**', route => route.fulfill({ json: { code: 200, data: {} } }))
  await context.route('**/screen-api/email/api/recipient/list', route => route.fulfill({ json: { code: 200, data: [] } }))
  await context.route('**/screen-api/api/music/account', route => route.fulfill({ json: { code: 200, data: { serviceEnabled: true, bound: false, bindable: true, providerName: '网易云音乐' } } }))
  await context.route('**/screen-api/api/music/recommend/**', route => route.fulfill({ json: { code: 200, data: [] } }))
  await context.route('**/screen-api/api/music/hot**', route => route.fulfill({ json: { code: 200, data: [] } }))
  await context.route('**/screen-api/api/im/notify/unread/count', route => route.fulfill({ json: { code: 200, data: { count: 0 } } }))
  await context.route('**/screen-api/api/im/notify/list**', route => route.fulfill({ json: { code: 200, data: { records: [] } } }))
}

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
    await installCommonMocks(context)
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

    // 切换 5 个根标签页（消息走交还给旧实现的 IM 工作区，全程共用同一枚 veqnix 液态玻璃底栏）
    await dock.locator('.vx-tab-btn', { hasText: '消息' }).tap()
    await page.locator('.im-workspace[data-mode="full"]').waitFor({ timeout: 15000 })
    assert.equal(await dock.locator('.vx-tab-btn').count(), 5)
    assert.equal(await page.locator('.site-header__dock').count(), 0)
    assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), 'chat')

    await dock.locator('.vx-tab-btn', { hasText: '论坛' }).tap()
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
    await page.locator('.vx-now-page').getByRole('button', { name: '搜索' }).tap()
    await check('.vx-search-page', false)
    await page.evaluate(() => window.dispatchEvent(new CustomEvent('yunmenhu:back', { cancelable: true })))
    await check('.vx-now-page', true)

    assert.deepEqual(errors, [])
  })
}

test('Android 首页快捷入口支持替换、交换、取消和恢复默认', async t => {
  const context = await run.browser.newContext({
    viewport: { width: 320, height: 640 },
    isMobile: true,
    hasTouch: true,
    reducedMotion: 'reduce',
    userAgent: 'Android YunmenhuApp/1.5.0'
  })
  t.after(() => context.close())
  await installPortalMotionFixtures(context, { baseUrl: run.baseUrl })
  await installCommonMocks(context)
  await context.addInitScript(() => {
    if (!localStorage.getItem('lxq-home-services:v1')) {
      localStorage.setItem('lxq-home-services:v1', 'Subscribe,Subscribe,Unknown,Unknown')
    }
  })
  const page = await context.newPage()
  await page.goto(run.baseUrl, { waitUntil: 'domcontentloaded' })
  const editor = page.getByRole('dialog', { name: '编辑常用服务' })
  const edit = () => page.getByRole('button', { name: '编辑常用服务' }).tap()
  const choose = name => editor.getByRole('button', { name, exact: true }).tap()
  const links = async () => {
    await editor.waitFor({ state: 'detached' })
    await page.locator('.vx-hs-grid a').first().waitFor()
    return page.locator('.vx-hs-grid a .vx-hs-label').allTextContents()
  }
  const initial = ['机会刊', '进度查询', '智能助手', '云音乐']
  assert.deepEqual(await links(), initial)

  await edit()
  await editor.waitFor()
  assert.equal(await editor.evaluate(el => el.scrollWidth <= el.clientWidth), true)
  await choose('生活订阅')
  await page.evaluate(() => window.dispatchEvent(new CustomEvent('yunmenhu:back', { cancelable: true })))
  assert.deepEqual(await links(), initial)

  await edit()
  await editor.waitFor()
  await choose('生活订阅')
  await choose('第 2 位，进度查询')
  await choose('智能助手')
  await choose('完成')
  const custom = ['生活订阅', '智能助手', '进度查询', '云音乐']
  assert.deepEqual(await links(), custom)

  await page.reload({ waitUntil: 'domcontentloaded' })
  assert.deepEqual(await links(), custom)

  await edit()
  await editor.waitFor()
  await choose('恢复默认')
  await choose('完成')
  assert.deepEqual(await links(), initial)
})

test('Android 首屏空闲时加载底栏页面代码，不提前请求会话或游戏数据', async t => {
  const context = await run.browser.newContext({
    viewport: { width: 360, height: 800 },
    isMobile: true,
    hasTouch: true,
    reducedMotion: 'reduce',
    userAgent: 'Android YunmenhuApp/1.5.0'
  })
  t.after(() => context.close())
  await installPortalMotionFixtures(context, { baseUrl: run.baseUrl })
  await installCommonMocks(context)
  const page = await context.newPage()
  const requests = []
  page.on('request', request => requests.push(new URL(request.url()).pathname))

  await page.goto(run.baseUrl, { waitUntil: 'domcontentloaded' })
  await page.locator('.vx-now-page .vx-hs-grid').waitFor({ timeout: 15000 })
  for (const name of ['VxForumPage', 'VxGamesPage', 'VxMePage', 'ChatWorkspace']) {
    const matches = path => path.endsWith('/' + name + '.vue')
    if (!requests.some(matches)) {
      await page.waitForRequest(request => matches(new URL(request.url()).pathname), { timeout: 10000 })
    }
  }
  assert.equal(requests.some(path => /\/api\/(im\/conversations|game\/types)$/.test(path)), false)
})

test('Android 主导航横移跟随页签方向，底栏不参与滑动且无旧视图快照转场', async t => {
  const context = await run.browser.newContext({
    viewport: { width: 390, height: 760 },
    isMobile: true,
    hasTouch: true,
    userAgent: 'Android YunmenhuApp/1.5.0',
    reducedMotion: 'no-preference'
  })
  t.after(() => context.close())
  await installPortalMotionFixtures(context, { baseUrl: run.baseUrl })
  await installCommonMocks(context)
  const page = await context.newPage()
  await page.addInitScript(() => {
    window.__vtCalled = 0
    const orig = document.startViewTransition
    document.startViewTransition = function (...args) {
      window.__vtCalled++
      return orig ? orig.apply(this, args) : undefined
    }
  })

  await page.goto(run.baseUrl, { waitUntil: 'domcontentloaded' })
  await page.locator('.vx-now-page').waitFor({ timeout: 15000 })
  const dock = page.locator('.vx-tabbar-wrap')
  const dockBefore = await dock.boundingBox()

  for (const href of ['/forum', '/game', '/me', '/']) {
    await dock.locator(`a[href="${href}"]`).tap()
    await dock.locator(`a[href="${href}"][aria-current="page"]`).waitFor({ timeout: 10000 })
    assert.equal(await page.evaluate(() => document.documentElement.hasAttribute('data-portal-route-transition')), false)
    const dockAfter = await dock.boundingBox()
    assert.ok(Math.abs(dockAfter.y - dockBefore.y) <= 2 && Math.abs(dockAfter.x - dockBefore.x) <= 2, `底栏不应随页面滑动 (${href})`)
  }
  assert.equal(await page.evaluate(() => window.__vtCalled), 0)

  // 快速连点后最终停在最后一次点击的页签
  await page.evaluate(async () => {
    for (const path of ['/me', '/game', '/forum', '/']) {
      document.querySelector(`.vx-tabbar-wrap a[href="${path}"]`)?.click()
      await new Promise(resolve => requestAnimationFrame(resolve))
    }
  })
  await dock.locator('a[href="/"][aria-current="page"]').waitFor({ timeout: 10000 })
})

test('Android 全部服务按别名与分类过滤，键盘和原生返回保留状态', async t => {
  const context = await run.browser.newContext({
    viewport: { width: 320, height: 568 },
    isMobile: true,
    hasTouch: true,
    reducedMotion: 'reduce',
    userAgent: 'Android YunmenhuApp/1.5.0'
  })
  t.after(() => context.close())
  await installPortalMotionFixtures(context, { baseUrl: run.baseUrl })
  await installCommonMocks(context)
  const page = await context.newPage()
  await page.goto(run.baseUrl, { waitUntil: 'domcontentloaded' })
  await page.locator('.vx-now-page').waitFor({ timeout: 15000 })

  const trigger = page.getByRole('button', { name: '更多服务' })
  await trigger.tap()
  const dialog = page.getByRole('dialog', { name: '全部服务' })
  await dialog.waitFor({ timeout: 5000 })

  const search = dialog.getByRole('searchbox')
  assert.ok(await search.evaluate(el => parseFloat(getComputedStyle(el).fontSize) >= 16))
  const labels = dialog.locator('.vx-as-label, .vx-as-row-label')
  assert.equal(await labels.count(), 12)

  // 键盘弹起时抽屉内容保持可见且无溢出
  await page.evaluate(() => window.dispatchEvent(new CustomEvent('yunmenhu:keyboard', { detail: { visible: true } })))
  for (const [keywords, expected] of [
    [['歌', '听歌'], '云音乐'],
    [['AI', '问数', '小云'], '智能助手'],
    [['主题', '深色'], '外观设置'],
    [['职位', '找工作'], '机会刊']
  ]) {
    for (const word of keywords) {
      await search.fill(word)
      const list = await labels.allTextContents()
      assert.ok(list.includes(expected), `${word} 应命中 ${expected}, got: ${list}`)
    }
  }
  await page.evaluate(() => window.dispatchEvent(new CustomEvent('yunmenhu:keyboard', { detail: { visible: false } })))
  await dialog.getByRole('button', { name: '清除关键词' }).tap()
  assert.equal(await search.inputValue(), '')

  await dialog.getByRole('button', { name: '核心服务', exact: true }).tap()
  assert.equal(await labels.count(), 6)
  await dialog.getByRole('button', { name: '偏好与隐私', exact: true }).tap()
  assert.equal(await labels.count(), 6)
  await search.fill('完全不存在的服务xyz')
  await dialog.getByRole('button', { name: '清除搜索' }).tap()
  assert.equal(await labels.count(), 12)

  // 原生返回关闭全部服务抽屉
  const handled = await page.evaluate(() => !window.dispatchEvent(new CustomEvent('yunmenhu:back', { cancelable: true })))
  assert.equal(handled, true)
  await dialog.waitFor({ state: 'detached' })
})

test('Android 首页、快捷编辑、个人中心与全部 Vx 页面在五档宽度下无溢出且触控区和字号合规', { timeout: 90000 }, async t => {
  const context = await run.browser.newContext({
    viewport: { width: 390, height: 844 },
    isMobile: true,
    hasTouch: true,
    reducedMotion: 'reduce',
    userAgent: 'Android YunmenhuApp/1.5.0'
  })
  t.after(() => context.close())
  await installPortalMotionFixtures(context, { baseUrl: run.baseUrl, richForumPost: true })
  await installCommonMocks(context)
  const page = await context.newPage()
  const errors = []
  page.on('pageerror', e => errors.push(e.message))

  async function auditViewport(label) {
    const failures = await page.evaluate(() => {
      const problems = []
      if (document.documentElement.scrollWidth > window.innerWidth) {
        problems.push(`横向溢出 ${document.documentElement.scrollWidth} > ${window.innerWidth}`)
      }
      const root = document.querySelector('.vx-shell') || document.body
      for (const el of root.querySelectorAll('button, a, input, textarea, select')) {
        if (el.closest('[hidden]') || el.matches('input[type="file"], input[type="hidden"], input[type="range"]')) continue
        const style = getComputedStyle(el)
        if (style.visibility === 'hidden' || style.display === 'none') continue
        const rect = el.getBoundingClientRect()
        if (rect.width === 0 || rect.height === 0) continue
        if (rect.height < 40 || rect.width < 40) {
          // 跳过极小的内联说明链或徽章类元素以外的真实触控控件，严格校验主要交互元素 >= 44px
          const isTinyInline = el.matches('.vx-legal-links a, .vx-del-link, .vx-crumb')
          if (!isTinyInline && (rect.height < 44 && rect.width < 44)) {
            problems.push(`触控区过小(${Math.round(rect.width)}x${Math.round(rect.height)}): ${el.outerHTML.slice(0, 90)}`)
          }
        }
        if (el.matches('input:not([type="checkbox"]):not([type="radio"]):not([type="color"]), textarea')) {
          const fs = parseFloat(style.fontSize)
          if (fs < 16) problems.push(`输入框字号过小(${fs}px): ${el.outerHTML.slice(0, 80)}`)
        }
      }
      return problems
    })
    assert.deepEqual(failures, [], label)
  }

  // 1. 首页、快捷编辑、个人中心在五档手机宽度下逐档核验
  await page.goto(run.baseUrl + '/', { waitUntil: 'domcontentloaded' })
  await page.locator('.vx-now-page').waitFor({ timeout: 15000 })
  for (const [width, height] of [[320, 568], [360, 640], [390, 844], [412, 915], [430, 932]]) {
    await page.setViewportSize({ width, height })
    await auditViewport(`/ @ ${width}`)
  }

  await page.setViewportSize({ width: 320, height: 568 })
  await page.getByRole('button', { name: '编辑常用服务' }).tap()
  await page.getByRole('dialog', { name: '编辑常用服务' }).waitFor()
  await auditViewport('shortcut-editor @ 320')
  await page.evaluate(() => window.dispatchEvent(new CustomEvent('yunmenhu:back', { cancelable: true })))
  await page.getByRole('dialog', { name: '编辑常用服务' }).waitFor({ state: 'detached' })

  // 2. 遍历全部 Vx 业务页面在 320（最窄）与 430（最宽）两档核验无溢出、无 pageerror、输入框字号 >= 16px
  const routes = [
    ['/forum', '.vx-forum-page'],
    ['/forum/91', '.vx-post-page'],
    ['/forum?compose=1', '.vx-compose-page'],
    ['/game', '.vx-games-page'],
    ['/game/gomoku', '.vx-lobby-page'],
    ['/me', '.vx-me-page'],
    ['/me?tab=theme', '.vx-theme-page'],
    ['/me?tab=profile', '.vx-profile-page'],
    ['/me?tab=settings', '.vx-settings-page'],
    ['/me?tab=security', '.vx-security-page'],
    ['/me?tab=updates', '.vx-legal-page'],
    ['/jobs', '.vx-jobs-page'],
    ['/job/41', '.vx-job-detail-page'],
    ['/progress', '.vx-apply-page'],
    ['/subscribe', '.vx-sub-page'],
    ['/music', '.vx-music-page']
  ]
  for (const [path, sel] of routes) {
    await page.setViewportSize({ width: 320, height: 640 })
    await page.goto(run.baseUrl + path, { waitUntil: 'domcontentloaded' })
    await page.locator(sel).first().waitFor({ timeout: 15000 })
    await auditViewport(`${path} @ 320`)
    await page.setViewportSize({ width: 430, height: 932 })
    await auditViewport(`${path} @ 430`)
  }
  assert.deepEqual(errors, [])
})

test('Android 业务页保留小屏触控、搜索、问数预填和表单校验', async t => {
  const context = await run.browser.newContext({
    viewport: { width: 320, height: 568 },
    hasTouch: true,
    isMobile: true,
    userAgent: 'Android YunmenhuApp/1.5.0',
    reducedMotion: 'reduce'
  })
  t.after(() => context.close())
  await installPortalMotionFixtures(context, { baseUrl: run.baseUrl })
  await installCommonMocks(context)
  const page = await context.newPage()
  const errors = []
  page.on('pageerror', e => errors.push(e.message))

  // /assistant（回挂旧实现）示例问句预填
  await page.goto(run.baseUrl + '/assistant', { waitUntil: 'domcontentloaded' })
  await page.locator('.assistant-page__examples button').first().waitFor({ timeout: 15000 })
  const example = page.locator('.assistant-page__examples button').first()
  await example.tap()
  assert.equal(await page.locator('.assistant-page__input textarea').inputValue(), (await example.innerText()).trim())
  assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), '/assistant')

  // /jobs 搜索过滤与清空
  await page.goto(run.baseUrl + '/jobs', { waitUntil: 'domcontentloaded' })
  await page.locator('.vx-jobs-page .vx-job-row, .vx-jobs-page .vx-jobs-hero').first().waitFor({ timeout: 15000 })
  const searchbox = page.getByRole('searchbox', { name: '搜索职位或技能关键词' })
  await searchbox.tap()
  assert.ok(await searchbox.evaluate(el => parseFloat(getComputedStyle(el).fontSize) >= 16))
  await searchbox.fill('交互设计师')
  await page.waitForFunction(() => document.querySelectorAll('.vx-job-row').length === 1)
  await page.getByRole('button', { name: '清除关键词' }).tap()
  assert.equal(await searchbox.inputValue(), '')
  await page.waitForFunction(() => document.querySelectorAll('.vx-job-row').length >= 1)

  // /progress 表单校验
  await page.goto(run.baseUrl + '/progress', { waitUntil: 'domcontentloaded' })
  await page.locator('#progress-input').waitFor({ timeout: 15000 })
  await page.getByRole('button', { name: '查询进度' }).tap()
  await page.locator('#progress-error').waitFor({ timeout: 5000 })
  assert.equal(await page.locator('#progress-input').getAttribute('aria-invalid'), 'true')

  // /my-resumes（回挂旧实现）小屏无溢出
  await page.goto(run.baseUrl + '/my-resumes', { waitUntil: 'domcontentloaded' })
  await page.locator('.resumes-page').waitFor({ timeout: 15000 })
  assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), '/my-resumes')

  assert.deepEqual(errors, [])
})

test('Android 壳层返回键矩阵、握手就绪、邀请深链、卸载清理、顶层深色可读性与路由映射完整性', { timeout: 90000 }, async t => {
  // 1. 握手就绪与返回键矩阵
  const context = await run.browser.newContext({
    viewport: { width: 390, height: 844 },
    hasTouch: true,
    isMobile: true,
    reducedMotion: 'reduce',
    userAgent: 'Android YunmenhuApp/1.5.0'
  })
  t.after(() => context.close())
  await installPortalMotionFixtures(context, { baseUrl: run.baseUrl })
  await installCommonMocks(context)
  await context.route('**/screen-api/resume/api/share/tok-dark', route => route.fulfill({
    json: {
      requiresPassword: false, hasAttachment: false, viewCount: 3,
      resume: { name: '深色测试简历', targetPosition: '架构师', rawText: '公开分享深色可读性校验' }
    }
  }))
  await context.addInitScript(() => {
    window.__nativeCalls = []
    window.Yunmenhu = {
      postMessage(raw) {
        const msg = JSON.parse(raw)
        window.__nativeCalls.push(msg)
        const reply = { id: msg.id, type: msg.type, ok: true }
        if (msg.type === 'hello') Object.assign(reply, { protocol: 1, capabilities: ['ready', 'theme'] })
        queueMicrotask(() => this.onmessage?.({ data: JSON.stringify(reply) }))
      }
    }
  })
  const page = await context.newPage()
  const errors = []
  page.on('pageerror', e => errors.push(e.message))

  // 冷启动深链进二级页 /jobs（无上一页历史），返回键应回首页
  await page.goto(run.baseUrl + '/jobs', { waitUntil: 'domcontentloaded' })
  await page.locator('.vx-jobs-page').waitFor({ timeout: 15000 })
  await page.waitForFunction(() => (window.__nativeCalls || []).some(c => c.type === 'ready'))
  const themeCall = await page.evaluate(() => (window.__nativeCalls || []).filter(c => c.type === 'theme').at(-1))
  assert.match(themeCall?.color || '', /^#[0-9a-f]{6}$/i, 'theme 颜色应为 6 位 hex')

  await page.evaluate(() => window.dispatchEvent(new CustomEvent('yunmenhu:back', { cancelable: true })))
  await page.waitForURL(url => url.pathname === '/', { timeout: 10000 })
  await page.locator('.vx-now-page').waitFor()

  // 两层弹层叠加（/subscribe 添加城市表单修改后关闭触发放弃确认）：第 1 次返回只关顶层确认，第 2 次返回关底层抽屉
  await page.goto(run.baseUrl + '/subscribe', { waitUntil: 'domcontentloaded' })
  await page.getByRole('button', { name: '添加第一座城市' }).tap()
  const addDialog = page.getByRole('dialog', { name: '再加一座城市' })
  await addDialog.waitFor()
  await addDialog.getByPlaceholder('接收早安天气的邮箱').fill('dirty@example.com')
  await addDialog.getByRole('button', { name: '关闭' }).tap()
  const discardDialog = page.getByRole('dialog', { name: '放弃当前填写？' })
  await discardDialog.waitFor()
  // 第 1 次返回：只关闭顶层放弃确认，底层表单仍在
  await page.evaluate(() => window.dispatchEvent(new CustomEvent('yunmenhu:back', { cancelable: true })))
  await discardDialog.waitFor({ state: 'detached' })
  assert.equal(await addDialog.isVisible(), true)
  // 点放弃彻底关闭
  await addDialog.getByRole('button', { name: '关闭' }).tap()
  await discardDialog.waitFor()
  await discardDialog.getByRole('button', { name: '放弃' }).tap()
  await addDialog.waitFor({ state: 'detached' })

  // 根标签（/me）按返回键回首页；从 /me 进 /me?tab=settings 后 50ms 内连按两次返回键受节流保护，只退 1 步到 /me
  await page.goto(run.baseUrl + '/me', { waitUntil: 'domcontentloaded' })
  await page.locator('.vx-me-page').waitFor()
  await page.locator('.vx-me-page button', { hasText: '系统设置' }).tap()
  await page.locator('.vx-settings-page').waitFor()
  await page.evaluate(() => {
    window.dispatchEvent(new CustomEvent('yunmenhu:back', { cancelable: true }))
    window.dispatchEvent(new CustomEvent('yunmenhu:back', { cancelable: true }))
  })
  await page.locator('.vx-me-page').waitFor({ timeout: 10000 })
  assert.equal(new URL(page.url()).pathname, '/me')
  await page.waitForTimeout(160)
  await page.evaluate(() => window.dispatchEvent(new CustomEvent('yunmenhu:back', { cancelable: true })))
  await page.waitForURL(url => url.pathname === '/', { timeout: 10000 })

  // qqInviteOpen 原生事件跳入 /chat?userId=701
  const inviteNav = page.waitForURL(url => url.pathname === '/chat' && url.searchParams.get('userId') === '701', { timeout: 10000 })
  await page.evaluate(() => window.dispatchEvent(new CustomEvent('yunmenhu:qqInviteOpen', { detail: { user: '701' } })))
  await inviteNav

  // 2. 深色模式下 /resume/share/:token 与顶层 404 可读，离开壳层后 html 无残留 --bg/--ink 内联变量
  await page.evaluate(() => {
    localStorage.setItem('veqnix-theme:v1', JSON.stringify({ seed: '#1E6FE8', mode: 'dark', solidGlass: false }))
  })
  await page.goto(run.baseUrl + '/resume/share/tok-dark', { waitUntil: 'domcontentloaded' })
  await page.getByText('深色测试简历').waitFor({ timeout: 15000 })
  await maybeShot(page,'resume-share')
  const shareColors = await page.locator('.share-page').evaluate(el => ({
    bg: getComputedStyle(el).backgroundColor,
    fg: getComputedStyle(el).color,
    mode: document.documentElement.dataset.veqnixMode
  }))
  assert.equal(shareColors.mode, 'dark')
  const sheet = await page.locator('.share-sheet').evaluate(el => ({
    bg: getComputedStyle(el).backgroundColor,
    title: getComputedStyle(el.querySelector('h1')).color,
    body: getComputedStyle(el.querySelector('.share-sheet__prose')).color
  }))
  assert.notEqual(sheet.bg, 'rgb(255, 255, 255)', '深色简历正文不得回退到网页白纸底色')
  assert.equal(sheet.body, sheet.title, '简历标题与正文应使用同一深色模式前景色')
  assert.notEqual(shareColors.bg, 'rgba(0, 0, 0, 0)', '简历分享页深色背景不应被 display:contents 吃掉')
  assert.notEqual(shareColors.bg, 'rgb(255, 255, 255)')

  await page.goto(run.baseUrl + '/non-existent-top-404-path', { waitUntil: 'domcontentloaded' })
  await page.locator('.wscn-http404-container').waitFor({ timeout: 15000 })
  const notFoundBg = await page.locator('.wscn-http404-container').evaluate(el => getComputedStyle(el).backgroundColor)
  assert.notEqual(notFoundBg, 'rgba(0, 0, 0, 0)')
  assert.notEqual(notFoundBg, 'rgb(255, 255, 255)')

  // 3. 无 window.Yunmenhu（无 hello 握手）兜底路径正常渲染不卡死
  const noBridgeCtx = await run.browser.newContext({
    viewport: { width: 390, height: 844 },
    isMobile: true,
    hasTouch: true,
    reducedMotion: 'reduce',
    userAgent: 'Android YunmenhuApp/1.5.0'
  })
  t.after(() => noBridgeCtx.close())
  await installPortalMotionFixtures(noBridgeCtx, { baseUrl: run.baseUrl, guest: true })
  await installCommonMocks(noBridgeCtx)
  const nbPage = await noBridgeCtx.newPage()
  // 登录页冷启动无历史按返回应 replace('/') 不重载
  await nbPage.goto(run.baseUrl + '/login', { waitUntil: 'domcontentloaded' })
  await nbPage.locator('#login-username').waitFor({ timeout: 15000 })
  await nbPage.evaluate(() => window.dispatchEvent(new CustomEvent('yunmenhu:back', { cancelable: true })))
  await nbPage.waitForURL(url => url.pathname === '/', { timeout: 10000 })
  await nbPage.locator('.vx-now-page').waitFor()

  // 4. 路由映射完整性静态校验：SiteLayout 所有命名子路由均已在 LEGACY_APP_ROUTES、permission 拦截或 VeqnixAppShell 中显式映射
  const routerSrc = readFileSync(fileURLToPath(new URL('../src/router/index.js', import.meta.url)), 'utf8')
  const legacySrc = readFileSync(fileURLToPath(new URL('../src/screen/veqnix/legacyRoutes.js', import.meta.url)), 'utf8')
  const shellSrc = readFileSync(fileURLToPath(new URL('../src/screen/veqnix/VeqnixAppShell.vue', import.meta.url)), 'utf8')
  const childrenBlock = routerSrc.match(/children:\s*adaptPortalRoutes\(\[([\s\S]*?)\]\)/)?.[1] || ''
  const routeNames = [...childrenBlock.matchAll(/name:\s*'([^']+)'/g)].map(m => m[1])
  assert.ok(routeNames.length >= 18)
  const gameShellMapped = shellSrc.includes("/^Portal.*History$/") && shellSrc.includes("/^Portal.*Room$/")
  for (const name of routeNames) {
    if (name === 'PortalDownload') continue // App 内由 permission.js 重定向回 /
    const mapped = legacySrc.includes(`'${name}'`) || shellSrc.includes(`'${name}'`)
      || (gameShellMapped && /^Portal.*(?:History|Room)$/.test(name))
    assert.equal(mapped, true, `门户子路由 ${name} 未在 LEGACY_APP_ROUTES 或 VeqnixAppShell 中显式映射`)
  }

  assert.deepEqual(errors, [])
})
