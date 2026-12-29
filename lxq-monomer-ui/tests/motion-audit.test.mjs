import assert from 'node:assert/strict'
import { mkdir } from 'node:fs/promises'
import { join } from 'node:path'
import { after, before, test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'

const screens = [
  { name: 'portal-home', path: '/', ready: '#home-title' },
  { name: 'admin-index', path: '/admin/index', ready: '.admin-editorial .admin-overview' },
  { name: 'portal-forum', path: '/forum', ready: '.forum-masthead h1', mobileReady: '.forum-page__tools .forum-page__publish' },
]
const loopScreens = [
  ...screens,
  { name: 'portal-jobs', path: '/jobs', ready: '.position-list h1' },
]
const viewports = [{ width: 1440, height: 900 }, { width: 390, height: 844 }]
const themes = ['ink', 'tech']
const palettes = ['porcelain', ...themes]
const screenshotDir = process.env.LXQ_MOTION_SCREENSHOTS
const user = { userId: 501, userName: 'audit', nickName: '测试账号', emailVerified: '1' }
const menu = [{
  name: 'System', path: '/system', component: 'Layout', meta: { title: '系统管理' }, children: [
    { name: 'User', path: 'user', component: 'system/user/index', meta: { title: '用户管理' } },
  ],
}]
const forumRecords = Array.from({ length: 10 }, (_, index) => ({
  postId: index + 1, title: `预算验收帖 ${index + 1}`, content: '滚动至页脚后离开论坛标题区。',
  userId: 7, nickName: '测试访客', commentCount: 0,
}))

let run

before(async () => {
  if (screenshotDir) await mkdir(screenshotDir, { recursive: true })
  run = await startBrowserTestServer('motion-audit')
})

after(async () => {
  await run?.browser.close()
  await run?.server.close()
})

async function openScreen(t, screen, theme, viewport, reducedMotion, { ambientPaused = false, colorScheme = 'light' } = {}) {
  const page = await run.browser.newPage({ viewport, reducedMotion, colorScheme })
  t.after(() => page.close())

  await page.addInitScript(({ mode, pause }) => {
    localStorage.setItem('lxq-portal-appearance:v2', JSON.stringify({ theme: mode, appearance: 'system' }))
    if (pause) localStorage.setItem('lxq-ambient-paused', '1')
  }, { mode: theme, pause: ambientPaused })
  if (screen.name === 'admin-index' || screen.authenticated) {
    await page.context().addCookies([{ url: run.baseUrl, name: 'Admin-Token', value: 'motion-audit-fixture' }])
  }
  await page.routeWebSocket('**/ws/**', (socket) => socket.close())
  await page.route('https://fonts.googleapis.com/**', (route) => route.abort())
  await page.route(/\/(?:screen-api|dev-api|prod-api)\//, async (route) => {
    const { pathname } = new URL(route.request().url())
    const identity = { user, roles: ['admin'], permissions: ['*:*:*'] }
    if (pathname === '/screen-api/system/user/getInfo') {
      return route.fulfill({ json: { code: 200, data: identity } })
    }
    if (pathname.endsWith('/system/user/getInfo')) {
      return route.fulfill({ json: { code: 200, ...identity } })
    }
    if (pathname.endsWith('/system/menu/getRouters')) {
      return route.fulfill({ json: { code: 200, data: menu } })
    }
    if (pathname.endsWith('/positions/enabled')) {
      return route.fulfill({ json: [] })
    }
    if (pathname.endsWith('/resume/api/candidates/flows')) {
      return route.fulfill({ json: { records: [], total: 0 } })
    }
    if (pathname.endsWith('/browse/posts')) {
      return route.fulfill({ json: { code: 200, data: { records: forumRecords, hasMore: false } } })
    }
    return route.fulfill({ json: { code: 200, data: [] } })
  })

  await page.goto(`${run.baseUrl}${screen.path}`, { waitUntil: 'commit' })
  const ready = viewport.width < 768 && screen.mobileReady ? screen.mobileReady : screen.ready
  await page.locator(ready).waitFor({ timeout: 45_000 })
  await page.locator('#lxq-boot').waitFor({ state: 'detached' })
  assert.equal(new URL(page.url()).pathname, screen.path)
  assert.equal(await page.locator('html').getAttribute('data-portal-theme'), theme === 'ink' ? null : theme)
  return page
}

function runningInfiniteAnimations() {
  return document.getAnimations().flatMap((animation) => {
    const timing = animation.effect?.getComputedTiming()
    if (timing?.iterations !== Infinity || animation.playState !== 'running') return []
    return [{ name: animation.animationName || animation.id, duration: timing.duration }]
  })
}

for (const screen of screens) {
  for (const theme of palettes) {
    for (const viewport of viewports) {
      const size = `${viewport.width}x${viewport.height}`
      test(`${screen.path} ${theme} ${size} fits without infinite reduced-motion loops`, async (t) => {
        const page = await openScreen(t, screen, theme, viewport, 'reduce')
        await page.locator('#portal-route-progress:is(.is-visible, .is-complete), #nprogress').waitFor({ state: 'detached' })
        await page.evaluate(() => document.fonts.ready)
        const layout = await page.evaluate(() => ({
          viewport: document.documentElement.clientWidth,
          document: document.documentElement.scrollWidth,
          body: document.body.scrollWidth,
        }))
        assert.ok(Math.max(layout.document, layout.body) <= layout.viewport, JSON.stringify(layout))

        assert.deepEqual(await page.evaluate(runningInfiniteAnimations), [])
        if (screenshotDir) {
          await page.screenshot({
            path: join(screenshotDir, `${screen.name}-${theme}-${size}.png`),
            animations: 'disabled',
          })
        }
      })
    }
  }
}

const motionTokenValues = {
  ease: ['cubic-bezier(.2,.75,.25,1)', 'cubic-bezier(.2,.72,.2,1)'],
  'ease-out': ['cubic-bezier(.4,0,1,1)', 'cubic-bezier(.3,0,.9,.2)'],
  'enter-duration': ['620ms', '450ms'],
  'page-in': ['260ms', '200ms'],
  'page-out': ['160ms', '120ms'],
  'float-in': ['220ms', '180ms'],
  'float-out': ['160ms', '120ms'],
  dialog: ['400ms', '300ms'],
  sheet: ['380ms', '300ms'],
  indicator: ['300ms', '240ms'],
  rise: ['16px', '10px'],
  'hover-lift': ['2px', '1px'],
  press: ['.97', '.975'],
  stagger: ['45ms', '34ms'],
  'ambient-opacity': ['.5', '.35'],
}

test('legacy themes keep their motion tokens when cycling through porcelain', async (t) => {
  const page = await openScreen(t, screens[0], 'ink', viewports[0], 'reduce')
  async function computedTokens() {
    return page.evaluate((names) => {
      const style = getComputedStyle(document.documentElement)
      return names.map((name) => style.getPropertyValue(`--motion-${name}`).replace(/\s/g, ''))
    }, Object.keys(motionTokenValues))
  }
  const [inkValues, techValues] = [0, 1].map((theme) => Object.values(motionTokenValues).map((values) => values[theme]))

  assert.deepEqual(await computedTokens(), inkValues)
  await page.getByRole('button', { name: '切换为科技主题' }).click()
  assert.deepEqual(await computedTokens(), techValues)
  await page.getByRole('button', { name: '切换为轻白主题' }).click()
  assert.equal(await page.locator('html').getAttribute('data-portal-theme'), 'porcelain')
  await page.getByRole('button', { name: '切换为水墨主题' }).click()
  assert.deepEqual(await computedTokens(), inkValues)
})

const decorativeScreens = [
  {
    path: '/chat', ready: '.chat-window__welcome-mark', authenticated: true,
    inkAnimation: /^chat-welcome-breath(?:-|$)/, techAnimation: /^chat-welcome-grid(?:-|$)/,
  },
  {
    path: '/hr', ready: '.workbench__overview', authenticated: true,
    inkAnimation: /^hr-ledger-ink(?:-|$)/, techAnimation: /^hr-ledger-signal(?:-|$)/,
  },
]

function decoration(locator) {
  return locator.evaluate((element) => {
    const { animationName, animationIterationCount, content } = getComputedStyle(element, '::before')
    return { animationName, animationIterationCount, content }
  })
}

for (const screen of decorativeScreens) {
  for (const colorScheme of ['light', 'dark']) {
    test(`${screen.path} porcelain ${colorScheme} omits the looping theme decoration`, async (t) => {
      const page = await openScreen(t, screen, 'porcelain', viewports[0], 'no-preference', { colorScheme })
      assert.equal(await page.locator('html').getAttribute('data-resolved-appearance'), colorScheme)

      const { animationName, content } = await decoration(page.locator(screen.ready))
      assert.equal(animationName, 'none')
      assert.match(content, /^(?:none|normal)$/)

      if (screen.path === '/chat') {
        const replay = page.getByRole('button', { name: '重播即时协作图标动效' })
        assert.equal(await replay.evaluate((element) => getComputedStyle(element).borderRadius), '50%')
        await replay.click()
        const mark = await page.locator('.chat-window__welcome-wake').evaluate((element) => {
          const style = getComputedStyle(element)
          return { radius: style.borderRadius, iterations: style.animationIterationCount, name: style.animationName }
        })
        assert.equal(mark.radius, '50%')
        assert.equal(mark.iterations, '1')
        assert.notEqual(mark.name, 'none')
      }
    })
  }
  for (const [theme, expected] of [['ink', screen.inkAnimation], ['tech', screen.techAnimation]]) {
    test(`${screen.path} ${theme} retains its looping theme decoration`, async (t) => {
      const page = await openScreen(t, screen, theme, viewports[0], 'no-preference')
      const { animationName, animationIterationCount, content } = await decoration(page.locator(screen.ready))
      assert.match(animationName, expected)
      assert.equal(animationIterationCount, 'infinite')
      assert.equal(content, '""')
    })
  }
}

for (const screen of loopScreens) {
  for (const theme of themes) {
    test(`${screen.path} ${theme} ambient loops respond to emulated tab visibility`, async (t) => {
      const page = await openScreen(t, screen, theme, viewports[0], 'no-preference')
      if (screen.name === 'admin-index') {
        await page.waitForFunction(() => document.getAnimations().some((animation) =>
          animation.animationName?.startsWith('mascot-float') && animation.playState === 'running'))
      }
      if (screen.path === '/') {
        await page.locator('.signature:not(.is-paused)').waitFor({ state: 'attached' })
        if (theme === 'ink') await page.locator('.season-decorate[data-playing="true"] svg').waitFor({ state: 'attached' })
      }
      if (screen.name === 'portal-forum') await page.locator('.forum-masthead.has-atmosphere').waitFor()
      const running = await page.evaluate(runningInfiniteAnimations)
      if (screen.path === '/') {
        assert.ok(running.length > 0, 'the visible portal home must have running ambient loops')
      }
      if (screen.name === 'admin-index') {
        assert.equal(running.filter(({ name }) => name.startsWith('mascot-')).length, 1)
      }
      assert.ok(running.length <= 2, JSON.stringify(running))
      t.diagnostic(`Running infinite animations before hiding (${running.length}): ${JSON.stringify(running)}`)

      // Headless Chromium keeps both tabs visible. Exercise the actual app listener
      // with a simulated visibility event and read the real browser animation state.
      await page.evaluate(() => {
        Object.defineProperties(document, {
          hidden: { configurable: true, value: true },
          visibilityState: { configurable: true, value: 'hidden' },
        })
        document.dispatchEvent(new Event('visibilitychange', { bubbles: true }))
      })
      const inactive = page.locator('html[data-ambient-inactive]')
      await inactive.waitFor({ state: 'attached' })
      assert.deepEqual(await page.evaluate(runningInfiniteAnimations), [])

      await page.evaluate(() => {
        delete document.hidden
        delete document.visibilityState
        document.dispatchEvent(new Event('visibilitychange', { bubbles: true }))
      })
      await inactive.waitFor({ state: 'detached' })
      if (screen.name === 'portal-forum') await page.locator('.forum-masthead.has-atmosphere').waitFor()
      assert.deepEqual(await page.evaluate(runningInfiniteAnimations), running)

      if (screen.name === 'portal-forum') {
        await page.locator('.site-footer').scrollIntoViewIfNeeded()
        await page.locator('.site-footer--visible').waitFor()
        await page.locator('.forum-masthead.has-atmosphere').waitFor({ state: 'detached' })
        const nearFooter = await page.evaluate(runningInfiniteAnimations)
        t.diagnostic(`Running infinite animations at the footer (${nearFooter.length}): ${JSON.stringify(nearFooter)}`)
        assert.ok(nearFooter.length <= 2, JSON.stringify(nearFooter))
        assert.equal(nearFooter.some(({ name }) => name.startsWith('forum-')), false)
      }
    })
  }
}

test('the floating assistant respects the saved ambient pause setting', async (t) => {
  const page = await openScreen(t, screens[1], 'ink', viewports[0], 'no-preference', { ambientPaused: true })
  const orb = page.locator('.floating-ai-orb')
  await page.locator('html[data-ambient-paused]').waitFor({ state: 'attached' })
  await orb.hover()
  assert.deepEqual(await orb.evaluate((node) => node.getAnimations({ subtree: true })
    .flatMap((animation) => animation.animationName ? [animation.animationName] : [])), [])
})

test('the reduced-motion helper observes preferences and cancels animations within its root', async (t) => {
  const page = await openScreen(t, screens[1], 'ink', viewports[0], 'no-preference')
  const api = await page.evaluateHandle(async () => {
    const motion = await import('/src/screen/shared/motion/reducedMotion.js')
    const changes = []
    const unsubscribe = motion.onReducedMotionChange((matches) => changes.push(matches))
    return { ...motion, changes, unsubscribe }
  })
  assert.equal(await api.evaluate((motion) => motion.isReducedMotion()), false)
  await page.emulateMedia({ reducedMotion: 'reduce' })
  await page.waitForFunction((motion) => motion.changes.length === 1, api)
  assert.deepEqual(await api.evaluate((motion) => [motion.isReducedMotion(), ...motion.changes]), [true, true])

  await api.evaluate((motion) => motion.unsubscribe())
  await page.emulateMedia({ reducedMotion: 'no-preference' })
  await page.evaluate(() => new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve))))
  assert.deepEqual(await api.evaluate((motion) => [motion.isReducedMotion(), ...motion.changes]), [false, true])

  await page.addStyleTag({ content: `
    @keyframes motion-audit-fade { to { opacity: .5; } }
    .motion-audit-child::before { content: ''; animation: motion-audit-fade 5s infinite; }
  ` })
  const states = await api.evaluate((motion) => {
    const root = document.createElement('div')
    const child = root.appendChild(document.createElement('span'))
    child.className = 'motion-audit-child'
    const outside = document.createElement('div')
    document.body.append(root, outside)

    const keyframes = [{ opacity: 1 }, { opacity: 0.5 }]
    const childAnimation = child.animate(keyframes, 5_000)
    const outsideAnimation = outside.animate(keyframes, 5_000)
    const inside = root.getAnimations({ subtree: true })
    motion.stopAnimations(root)
    return [inside.length, childAnimation.playState, outsideAnimation.playState, ...inside.map((animation) => animation.playState)]
  })
  assert.deepEqual(states, [2, 'idle', 'running', 'idle', 'idle'])
})
