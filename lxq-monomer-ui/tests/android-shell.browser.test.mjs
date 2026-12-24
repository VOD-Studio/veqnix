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
  test(`Android ${width} 首页、返回路径和列表切换`, async t => {
    const context = await run.browser.newContext({ viewport: { width, height: 720 }, hasTouch: true,
      isMobile: true, reducedMotion: 'reduce', userAgent: 'Android YunmenhuApp/1.4.1' })
    t.after(() => context.close())
    await installPortalMotionFixtures(context, { baseUrl: run.baseUrl, richForumPost: true })
    await context.route('https://fonts.googleapis.com/**', route => route.fulfill({ body: '' }))
    if (width === 412) await context.addInitScript(() => localStorage.setItem('lxq-portal-appearance:v1', JSON.stringify({ theme: 'porcelain', appearance: 'dark' })))
    const page = await context.newPage()
    const errors = []
    page.on('pageerror', e => errors.push(e.message))
    page.setDefaultTimeout(18000)
    await page.goto(run.baseUrl, { waitUntil: 'commit' })
    const dock = page.locator('.site-header__dock')
    async function check(selector, root = true) {
      await page.locator(selector).first().waitFor()
      assert.equal(await dock.isVisible(), root, selector)
      assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), selector)
    }
    await check('.cloud-home .thread')
    assert.equal(await page.locator('.welcome').evaluate(el => getComputedStyle(el).animationName), 'none')
    assert.equal(await dock.evaluate(el => parseFloat(getComputedStyle(el).borderRadius) >= el.offsetHeight / 2), true)
    assert.equal(await dock.locator('a').count(), 5)
    assert.equal(await page.locator('.site-header__sign-in').count(), 0)
    const fullScreen = async selector => {
      const panel = page.locator(selector)
      await panel.waitFor()
      assert.deepEqual(await panel.boundingBox(), { x: 0, y: 0, width, height: 720 })
      assert.equal(await panel.evaluate(el => el.scrollWidth <= el.clientWidth), true)
      await panel.locator('.app-page-bar button').tap()
      await panel.waitFor({ state: 'hidden' })
    }
    assert.equal(await page.locator('.cloud-home nav .service-icon').count(), 5)
    await page.locator('.cloud-home nav button').tap()
    await check('#site-more-services', false)
    await page.locator('#site-more-services').getByText('外观设置').tap()
    await fullScreen('#site-appearance')
    await fullScreen('#site-more-services')
    await dock.locator('[href="/forum"]').tap()
    await check('.forum-card')
    const session = await context.newCDPSession(page)
    const track = await page.locator('.forum-page__tabs').boundingBox()
    const y = Math.round(track.y + track.height / 2)
    for (const [type, x] of [['touchStart', 250], ['touchMove', 200], ['touchMove', 130], ['touchMove', 80], ['touchEnd', 0]]) {
      await session.send('Input.dispatchTouchEvent', { type, touchPoints: x ? [{ x, y }] : [] })
      // Spread movement across frames to model a swipe instead of a zero-duration fling.
      if (x) await page.waitForTimeout(50)
    }
    await page.waitForURL(/scope=hot/)
    await page.locator('.forum-page__tabs [aria-pressed=true]').filter({ hasText: '热帖' }).waitFor()
    await check('.forum-card')
    await dock.locator('[href="/"]').tap()
    await page.waitForURL(run.baseUrl + '/')
    await page.locator('.thread').first().tap()
    await check('.post-detail__title', false)
    await page.locator('.post-detail__back').tap()
    await check('.cloud-home .job')
    await page.locator('.cloud-home .job').first().tap()
    await check('.job-detail__name', false)
    await page.locator('.job-detail__back').tap()
    await check('.cloud-home')
    await page.locator('.cloud-home a[href="/music"]').tap()
    await check('.music-page__tabs', false)
    await page.locator('.android-back').tap()
    await check('.cloud-home')
    await dock.locator('[href="/chat"]').tap()
    await check('[data-conversation-id="101"]')
    const list = await page.locator('.chat-sidebar__content').boundingBox()
    const gap = (await dock.boundingBox()).y - list.y - list.height
    assert.ok(gap >= 16 && gap <= 22, `会话列表与底栏间距 ${gap}px`)
    assert.equal(await page.locator('#portal-main > :first-child').evaluate(el => getComputedStyle(el).animationName), 'none')
    await page.locator('.chat-sidebar [aria-label="打开导航"]').tap()
    await fullScreen('#site-more-services')
    const tabs = page.locator('.chat-sidebar__tabs button')
    assert.equal(await tabs.count(), 4)
    await tabs.last().tap()
    await tabs.first().tap()
    await page.locator('[data-conversation-id="101"]').tap()
    await check('.chat-window__input textarea', false)
    await page.locator('.chat-window__peer-avatar').tap()
    await fullScreen('.profile-card')
    await page.locator('.chat-window__back').tap()
    await check('[data-conversation-id="101"]')
    await dock.locator('[href="/game"]').tap()
    await check('.android-games a[href="/game/ddz"]')
    assert.equal(await page.locator('.android-games .game-entry').count(), 5)
    assert.equal(await page.locator('.android-games .game-entry[aria-disabled=true]').count(), 2)
    await page.locator('.android-games a[href="/game/ddz"]').tap()
    await check('.hall-back', false)
    await page.locator('.hall-back__link').tap()
    await dock.locator('[href="/me"]').tap()
    await check('.android-moments')
    await page.locator('[data-profile-tab="security"]').tap()
    await check('#account-security-title', false)
    assert.deepEqual(errors, [])
  })
}

test('Android 首页快捷入口支持替换、交换、取消和恢复默认', async t => {
  const context = await run.browser.newContext({ viewport: { width: 320, height: 640 },
    isMobile: true, hasTouch: true, userAgent: 'Android YunmenhuApp/1.4.1' })
  t.after(() => context.close())
  await installPortalMotionFixtures(context, { baseUrl: run.baseUrl })
  await context.route('https://fonts.googleapis.com/**', route => route.fulfill({ body: '' }))
  await context.addInitScript(() => {
    if (!localStorage.getItem('lxq-home-services:v1')) localStorage.setItem('lxq-home-services:v1', 'Subscribe,Subscribe,Unknown,Unknown')
  })
  const page = await context.newPage()
  await page.goto(run.baseUrl, { waitUntil: 'commit' })
  const editor = page.getByRole('dialog', { name: '编辑常用服务' })
  const edit = () => page.getByRole('button', { name: '编辑常用服务' }).tap()
  const choose = name => editor.getByRole('button', { name, exact: true }).tap()
  const links = async () => {
    await editor.waitFor({ state: 'hidden' })
    await page.locator('.cloud-home nav a').first().waitFor()
    return page.locator('.cloud-home nav a').allTextContents()
  }
  const initial = ['云音乐', '机会刊', '生活订阅', '智能助手']
  assert.deepEqual(await links(), initial)
  await edit()
  assert.equal(await editor.evaluate(el => el.scrollWidth <= el.clientWidth), true)
  await choose('进度查询')
  await page.evaluate(() => window.dispatchEvent(new CustomEvent('yunmenhu:back', { cancelable: true })))
  assert.deepEqual(await links(), initial)
  await edit()
  await choose('进度查询')
  await choose('第 2 位，机会刊')
  await choose('智能助手')
  await choose('完成')
  const custom = ['进度查询', '智能助手', '生活订阅', '机会刊']
  assert.deepEqual(await links(), custom)
  await page.reload({ waitUntil: 'commit' })
  assert.deepEqual(await links(), custom)
  await edit()
  await choose('恢复默认')
  await choose('完成')
  assert.deepEqual(await links(), initial)
})

test('Android 首屏空闲时加载底栏页面代码，不提前请求会话或游戏数据', async t => {
  const context = await run.browser.newContext({ viewport: { width: 360, height: 800 },
    isMobile: true, hasTouch: true, userAgent: 'Android YunmenhuApp/1.4.1' })
  t.after(() => context.close())
  await installPortalMotionFixtures(context, { baseUrl: run.baseUrl })
  await context.route('https://fonts.googleapis.com/**', route => route.fulfill({ body: '' }))
  const page = await context.newPage()
  const requests = []
  page.on('request', request => requests.push(new URL(request.url()).pathname))
  await page.goto(run.baseUrl, { waitUntil: 'commit' })
  await page.locator('.cloud-home .job').first().waitFor()
  for (const name of ['ChatWorkspace', 'ForumListPage', 'GameCenterPage', 'UserCenter']) {
    const matches = path => path.endsWith('/' + name + '.vue')
    if (!requests.some(matches)) await page.waitForRequest(request => matches(new URL(request.url()).pathname), { timeout: 10000 })
  }
  assert.equal(requests.some(path => /\/api\/(im\/conversations|game\/types)$/.test(path)), false)
  assert.equal(await page.locator('#portal-main .cloud-home').isVisible(), true)
  // 慢接口下也有完整目录随页面滑入，开放状态返回前没有可点击的游戏。
  let release
  const pending = new Promise(resolve => { release = resolve })
  await page.route('**/api/game/types', async route => {
    await pending
    await route.fallback()
  })
  await page.locator('.site-header__dock a[href="/game"]').tap()
  const catalog = page.locator('.android-games #game-center-featured')
  try {
    await catalog.locator('.game-entry').first().waitFor()
    assert.equal(await catalog.getAttribute('aria-busy'), 'true')
    assert.equal(await catalog.locator('a').count(), 0)
  } finally { release() }
  await catalog.locator('a[href="/game/ddz"]').waitFor()
  assert.equal(await catalog.getAttribute('aria-busy'), 'false')
})

test('Android 主导航横移跟随页签方向，滚动首屏时内容逐渐淡出', async t => {
  const context = await run.browser.newContext({ viewport: { width: 390, height: 680 }, isMobile: true,
    hasTouch: true, userAgent: 'Android YunmenhuApp/1.4.1', reducedMotion: 'no-preference' })
  t.after(() => context.close())
  await installPortalMotionFixtures(context, { baseUrl: run.baseUrl })
  await context.route('https://fonts.googleapis.com/**', route => route.fulfill({ body: '' }))
  const page = await context.newPage()
  await page.goto(run.baseUrl, { waitUntil: 'commit' })
  await page.locator('.cloud-home .job').first().waitFor()
  await page.evaluate(() => window.scrollTo(0, 90))
  await page.waitForFunction(() => Number(getComputedStyle(document.querySelector('.welcome')).opacity) < .7)
  await page.evaluate(() => {
    window.slides = []
    const start = document.startViewTransition.bind(document)
    document.startViewTransition = options => {
      const transition = start(options)
      transition.ready.then(() => {
        const root = document.documentElement
        const slides = document.getAnimations().filter(a => a.animationName?.startsWith('app-tab-'))
        const offset = (name, index) => slides.find(a => a.animationName === name)?.effect.getKeyframes().at(index).transform
        window.slides.push({
          path: location.pathname, incoming: offset('app-tab-in', 0), outgoing: offset('app-tab-out', -1),
          dock: getComputedStyle(root, '::view-transition-group(portal-dock)').animationName
        })
      }, () => {}) // 快速连点可以打断尚未开始的转场
      return transition
    }
  })
  for (const [href, direction] of [['/forum', 'forward'], ['/chat', 'forward'], ['/game', 'forward'], ['/me', 'forward'], ['/', 'back']]) {
    await page.locator(`.site-header__dock a[href="${href}"]`).tap()
    await page.locator(`.site-header__dock a[href="${href}"][aria-current=page]`).waitFor()
    await page.locator('html[data-portal-route-transition]').waitFor({ state: 'detached' })
    const slide = await page.evaluate(() => window.slides.at(-1))
    assert.ok(slide, href)
    assert.equal(slide.path, href)
    assert.equal(slide.incoming, direction === 'forward' ? 'translateX(100%)' : 'translateX(-100%)')
    assert.equal(slide.outgoing, direction === 'forward' ? 'translateX(-34%)' : 'translateX(34%)')
    assert.equal(slide.dock, 'none')
  }
  // 一个过渡尚未结束就切到下一页，最终内容和高亮都应跟随最后一次点击。
  await page.evaluate(async () => {
    for (const path of ['/me', '/game', '/chat', '/forum', '/']) {
      document.querySelector(`.site-header__dock a[href="${path}"]`).click()
      await new Promise(resolve => requestAnimationFrame(resolve))
    }
  })
  await page.locator('.site-header__dock a[href="/"][aria-current=page]').waitFor()
  await page.locator('html[data-portal-route-transition]').waitFor({ state: 'detached' })
  await page.locator('.thread').first().tap()
  await page.locator('.post-detail__title').waitFor()
  await page.locator('html[data-portal-route-transition]').waitFor({ state: 'detached' })
  assert.equal(await page.evaluate(() => window.slides.at(-1).path), '/forum/91')
  assert.equal(await page.locator('#portal-main').getAttribute('data-app-tab-direction'), null)
})

test('Android 缺少视图快照能力时仍从屏幕边缘滑入', async t => {
  const context = await run.browser.newContext({ viewport: { width: 360, height: 800 },
    isMobile: true, hasTouch: true, userAgent: 'Android YunmenhuApp/1.4.1', reducedMotion: 'no-preference' })
  t.after(() => context.close())
  await installPortalMotionFixtures(context, { baseUrl: run.baseUrl })
  await context.route('https://fonts.googleapis.com/**', route => route.fulfill({ body: '' }))
  const page = await context.newPage()
  await page.addInitScript(() => { document.startViewTransition = undefined })
  await page.goto(run.baseUrl, { waitUntil: 'commit' })
  await page.locator('.cloud-home .job').first().waitFor()
  for (const [href, offset] of [['/forum', '100%'], ['/', '-100%']]) {
    await page.locator(`.site-header__dock a[href="${href}"]`).tap()
    await page.locator(`.site-header__dock a[href="${href}"][aria-current=page]`).waitFor()
    const incoming = await page.locator('#portal-main > :first-child').evaluate(el =>
      el.getAnimations().find(a => a.animationName === 'app-tab-in')?.effect.getKeyframes()[0].transform)
    assert.equal(incoming, `translateX(${offset})`)
  }
})

test('Android 全部服务按别名与分类过滤，外观、键盘和原生返回保留各层状态', async t => {
  const context = await run.browser.newContext({ viewport: { width: 320, height: 568 },
    isMobile: true, hasTouch: true, reducedMotion: 'reduce', userAgent: 'Android YunmenhuApp/1.4.1' })
  t.after(() => context.close())
  await installPortalMotionFixtures(context, { baseUrl: run.baseUrl })
  await context.route('https://fonts.googleapis.com/**', route => route.fulfill({ body: '' }))
  const page = await context.newPage()
  page.setDefaultTimeout(12000)
  await page.goto(run.baseUrl, { waitUntil: 'commit' })
  const trigger = page.locator('.cloud-home nav button')
  const panel = page.locator('#site-more-services')
  const search = panel.getByRole('searchbox')
  const filter = panel.getByRole('button', { name: '筛选服务' })
  const results = panel.locator('.service-label, .service-row-label')
  const back = async () => {
    assert.equal(await page.evaluate(() => window.dispatchEvent(new CustomEvent('yunmenhu:back', { cancelable: true }))), false)
  }
  const keyboard = visible => page.evaluate(visible =>
    window.dispatchEvent(new CustomEvent('yunmenhu:keyboard', { detail: { visible } })), visible)

  await trigger.tap()
  await panel.waitFor()
  assert.equal(await results.count(), 12)
  assert.deepEqual(await panel.locator('.service-legal a').evaluateAll(links => links.map(a => a.pathname)), ['/privacy', '/terms'])
  assert.equal(await panel.locator('.hint-about').textContent(), 'v1.4.1')
  assert.ok(await search.evaluate(el => parseFloat(getComputedStyle(el).fontSize) >= 16))
  assert.ok(await panel.locator('.service-grid a').evaluateAll(links =>
    links.length === 6 && links.every(a => a.offsetWidth >= 88 && a.offsetHeight >= 96)))
  await panel.evaluate(el => { el.scrollTop = 10 })
  await panel.locator('.app-page-bar.is-scrolled').waitFor()
  await panel.evaluate(el => { el.scrollTop = 0 })
  await panel.locator('.app-page-bar:not(.is-scrolled)').waitFor()

  await search.tap()
  await keyboard(true)
  for (const [keywords, labels] of [
    [['歌', '听歌'], ['云音乐']],
    [['AI', '问数', '小云'], ['智能助手', '小云悬浮助手']],
    [['主题', '深色', '暗黑'], ['外观设置']],
    [['职位', '找工作'], ['机会刊']]
  ]) {
    for (const word of keywords) {
      await search.fill(word)
      assert.deepEqual(await results.allTextContents(), labels, word)
    }
  }
  await keyboard(false)
  await panel.getByRole('button', { name: '清除关键词' }).tap()
  assert.equal(await search.inputValue(), '')
  await filter.tap()
  await panel.getByRole('button', { name: '核心服务' }).tap()
  assert.equal(await results.count(), 6)
  await search.fill('主题')
  await panel.getByRole('button', { name: '清除搜索' }).tap()
  assert.equal(await results.count(), 12)
  assert.equal(await filter.getAttribute('aria-expanded'), 'false')
  await filter.tap()
  await panel.getByRole('button', { name: '偏好与隐私' }).tap()
  await search.fill('主题')
  const appearance = panel.locator('[aria-controls="site-appearance"]')
  await appearance.tap()
  const preferences = page.locator('#site-appearance')
  await preferences.getByText('深色', { exact: true }).tap()
  await preferences.getByText('轻白 · 深色', { exact: true }).waitFor()
  await back()
  await preferences.waitFor({ state: 'hidden' })
  await panel.locator('[aria-controls="site-appearance"]:focus').waitFor()
  assert.equal(await appearance.locator('.hint-appearance').textContent(), '深色')
  assert.equal(await search.inputValue(), '主题')
  await search.tap()
  await back()
  assert.equal(await search.inputValue(), '')
  assert.equal(await results.count(), 6)
  await back()
  assert.equal(await filter.getAttribute('aria-expanded'), 'false')
  assert.equal(await results.count(), 12)
  await back()
  await panel.waitFor({ state: 'detached' })
  await page.waitForFunction(() => document.activeElement.matches('.cloud-home nav button'))
})

test('Android 首页、快捷编辑和个人中心在五档手机宽度下保留可用的触控区', async t => {
  const context = await run.browser.newContext({
    viewport: { width: 390, height: 844 }, isMobile: true, hasTouch: true,
    reducedMotion: 'reduce', userAgent: 'Android YunmenhuApp/1.4.1'
  })
  t.after(() => context.close())
  await installPortalMotionFixtures(context, { baseUrl: run.baseUrl })
  await context.route('https://fonts.googleapis.com/**', route => route.fulfill({ body: '' }))
  const page = await context.newPage()
  await page.goto(run.baseUrl, { waitUntil: 'commit' })
  await page.locator('.cloud-home .job').first().waitFor()
  const check = async selector => {
    for (const [width, height] of [[320, 568], [360, 640], [412, 915], [430, 932], [390, 844]]) {
      await page.setViewportSize({ width, height })
      // ResizeObserver 和指令异步更新滑块，确认它实际对齐当前入口后再量尺寸。
      if (selector.includes('.site-header__dock')) {
        await page.waitForFunction(() => {
          const dock = document.querySelector('.site-header__dock')
          const current = dock?.querySelector('a[aria-current]')
          if (!current) return false
          const slider = getComputedStyle(dock, '::before')
          return slider.display !== 'none' && new DOMMatrixReadOnly(slider.transform).m41 === current.offsetLeft &&
            parseFloat(slider.width) === current.offsetWidth
        })
      }
      const failures = await page.evaluate(selector => {
        const problems = []
        if (document.documentElement.scrollWidth > innerWidth) problems.push('横向溢出')
        for (const root of document.querySelectorAll(selector)) {
          if (root.scrollWidth > root.clientWidth) problems.push(root.className)
          for (const el of root.querySelectorAll('button, a, input, textarea')) {
            if (!el.offsetWidth || !el.offsetHeight) continue
            if (el.offsetHeight < 44 || el.offsetWidth < 44) problems.push(el.outerHTML.slice(0, 90))
            if (el.matches('input, textarea') && parseFloat(getComputedStyle(el).fontSize) < 16) problems.push(el.type)
          }
        }
        return problems
      }, selector)
      assert.deepEqual(failures, [], selector + ' @ ' + width)
    }
  }
  await check('.cloud-home, .site-header__dock')
  await page.getByRole('button', { name: '编辑常用服务' }).tap()
  const editor = page.locator('#home-shortcut-editor[open]')
  await editor.waitFor()
  await check('#home-shortcut-editor .app-modal__body, #home-shortcut-editor .app-modal__footer')
  await editor.getByRole('button', { name: '关闭' }).tap()
  await editor.waitFor({ state: 'hidden' })
  await page.locator('.site-header__dock [href="/me"]').tap()
  const menu = page.locator('.profile-tabs')
  await menu.waitFor()
  assert.equal(await menu.locator('button').count(), await menu.locator('.list-badge-icon').count())
  assert.equal(await page.locator('.profile-page :is(.fa-solid, .fa-regular)').count(), 0)
  await check('.profile-page, .site-header__dock')
  await menu.locator('[data-profile-tab="profile"]').tap()
  const save = page.locator('.profile-form button[type="submit"]')
  await save.waitFor()
  assert.match(await save.evaluate(el => getComputedStyle(el).backgroundImage), /linear-gradient/)
  await check('.profile-form')
})

test('Android 业务页保留小屏触控、搜索、问数预填和表单校验', async t => {
  const context = await run.browser.newContext({
    viewport: { width: 320, height: 568 }, hasTouch: true, isMobile: true,
    userAgent: 'Android YunmenhuApp/1.4.1', reducedMotion: 'reduce'
  })
  t.after(() => context.close())
  await installPortalMotionFixtures(context, { baseUrl: run.baseUrl })
  await context.route('https://fonts.googleapis.com/**', route => route.fulfill({ body: '' }))
  const page = await context.newPage()
  const errors = []
  page.on('pageerror', error => errors.push(error.message))
  const visit = async (path, ready) => {
    await page.goto(run.baseUrl + path, { waitUntil: 'commit' })
    await page.locator(ready).first().waitFor()
    await page.locator('#lxq-boot').waitFor({ state: 'detached' })
    const issues = await page.locator('#portal-main').evaluate(main => {
      const failures = []
      if (document.documentElement.scrollWidth > innerWidth) failures.push('横向溢出')
      if (main.querySelector('.fa-solid, .fa-regular')) failures.push('旧图标')
      for (const el of main.querySelectorAll('button,a,input,textarea,summary,select')) {
        if (!el.getClientRects().length || el.matches('input[type=file]') || getComputedStyle(el).visibility === 'hidden') continue
        if (el.offsetHeight < 44 || el.offsetWidth < 44) failures.push(el.outerHTML.slice(0, 100))
        if (el.matches('input,textarea') && parseFloat(getComputedStyle(el).fontSize) < 16) failures.push(el.type)
      }
      return failures
    })
    assert.deepEqual(issues, [], path)
  }
  await visit('/assistant', '.assistant-mascot [data-service=assistant]')
  const example = page.locator('.assistant-page__examples button').first()
  await example.tap()
  assert.equal(await page.locator('.assistant-page__input textarea').inputValue(), (await example.innerText()).trim())
  await visit('/jobs', '.job-card')
  await page.getByRole('searchbox', { name: '搜索职位或技能关键词' }).fill('交互设计师')
  await page.waitForFunction(() => document.querySelectorAll('.job-card').length === 1)
  await page.getByRole('button', { name: '清除搜索' }).tap()
  await page.waitForFunction(() => document.querySelectorAll('.job-card').length > 1)
  await visit('/progress', '.progress-query [data-service=progress]')
  await page.getByRole('button', { name: '查询进度' }).tap()
  await page.locator('#progress-error').waitFor()
  assert.equal(await page.locator('#progress-input').getAttribute('aria-invalid'), 'true')
  await visit('/my-resumes', '.empty-state [data-service=resume]')
  assert.equal(await page.getByRole('button', { name: '上传附件生成' }).count(), 1)
  await visit('/subscribe', '.email-code-button .app-icon')
  await visit('/music', '.music-card')
  await visit('/game', '.game-entry[href]')
  assert.equal(await page.locator('html[data-game-shell]').count(), 0)
  await page.setViewportSize({ width: 1024, height: 768 })
  await page.locator('html[data-game-shell=hub]').waitFor()
  assert.deepEqual(errors, [])
})
