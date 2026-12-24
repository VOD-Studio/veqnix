import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'
import { adminRoutes, installAdminMotionFixtures } from './motion-regression-admin.mjs'
import { installPortalMotionFixtures, portalRoutes } from './motion-regression-portal.mjs'

const viewports = [{ width: 1440, height: 900 }, { width: 1024, height: 768 }, { width: 390, height: 844 }]
const appearances = [
  { name: 'porcelain-light', theme: 'porcelain', appearance: 'light', system: 'dark', resolved: 'light' },
  { name: 'porcelain-dark', theme: 'porcelain', appearance: 'dark', system: 'light', resolved: 'dark' },
  { name: 'porcelain-system', theme: 'porcelain', appearance: 'system', system: 'dark', resolved: 'dark' },
  { name: 'ink-light', theme: 'ink', appearance: 'light', system: 'dark', resolved: 'light' },
  { name: 'ink-dark', theme: 'ink', appearance: 'dark', system: 'light', resolved: 'dark' },
  { name: 'tech', theme: 'tech', appearance: 'light', system: 'light', resolved: 'dark' },
  { name: 'system', theme: 'ink', appearance: 'system', system: 'dark', resolved: 'dark' }
]
const profiles = viewports.flatMap(viewport => appearances.flatMap(appearance => [false, true].map(reduced => ({
  viewport,
  appearance,
  reduced,
  name: `${viewport.width}/${appearance.name}/${reduced ? 'reduce' : 'normal'}`
}))))
const groups = [
  { name: 'portal', routes: portalRoutes, install: installPortalMotionFixtures },
  { name: 'admin', routes: adminRoutes, install: installAdminMotionFixtures }
]
const onlyProfile = process.env.LXQ_MOTION_PROFILE
const onlyGroup = process.env.LXQ_MOTION_GROUP
const onlyRoute = process.env.LXQ_MOTION_ROUTE
const incremental = process.env.LXQ_MOTION_R6 === '1'
const skipSlowNetwork = incremental || process.env.LXQ_MOTION_SKIP_SLOW === '1'
const incrementalRoutes = new Set([
  '/', '/jobs', '/job/41', '/forum', '/forum/91', '/moments/701', '/chat', '/game/ddz',
  '/admin/index', '/admin/system/user', '/admin/forum/ai/knowledge',
])

if (onlyProfile) assert.ok(profiles.some(profile => profile.name === onlyProfile), `Unknown profile ${onlyProfile}`)
if (onlyGroup) assert.ok(groups.some(group => group.name === onlyGroup), `Unknown group ${onlyGroup}`)
if (onlyRoute) assert.ok(groups.some(group => group.routes.some(route => route.path === onlyRoute)), `Unknown route ${onlyRoute}`)

let run
before(async () => {
  run = await startBrowserTestServer(`motion-regression-${onlyGroup || 'all'}${skipSlowNetwork ? '-route' : ''}`)
})
after(async () => {
  await run?.browser.close()
  await run?.server.close()
})

function installProbes(appearance) {
  localStorage.setItem('lxq-portal-appearance:v1', JSON.stringify({
    theme: appearance.theme, appearance: appearance.appearance
  }))

  const data = { boot: [], shifts: [], hiddenFrames: [], viewTransitions: [] }
  window.motionRegression = data
  const requestFrame = window.requestAnimationFrame.bind(window)
  window.requestAnimationFrame = callback => {
    if (document.hidden && data.sampleHidden) {
      data.hiddenFrames.push(new Error().stack?.split('\n').slice(2, 5).join('\n'))
    }
    return requestFrame(callback)
  }

  if (document.startViewTransition) {
    const start = document.startViewTransition.bind(document)
    document.startViewTransition = options => {
      data.viewTransitions.push(options?.types ?? [])
      return start(options)
    }
  }

  if (PerformanceObserver.supportedEntryTypes.includes('layout-shift')) {
    const observer = new PerformanceObserver(entries => {
      for (const entry of entries.getEntries()) {
        if (!entry.hadRecentInput) data.shifts.push({
          value: entry.value,
          time: entry.startTime,
          sources: entry.sources.map(({ node }) => node?.getAttribute?.('class') || node?.nodeName)
        })
      }
    })
    observer.observe({ type: 'layout-shift', buffered: true })
  }

  function sampleBoot() {
    const html = document.documentElement
    const boot = document.querySelector('#lxq-boot')
    const outlet = document.querySelector('.admin-editorial, .site-layout')
    if (boot || outlet) data.boot.push({
      boot: Boolean(boot),
      theme: html.dataset.portalTheme || 'ink',
      mode: html.dataset.resolvedAppearance,
      preference: html.dataset.appearance,
      scheme: getComputedStyle(html).colorScheme,
      color: boot ? getComputedStyle(boot).backgroundColor : getComputedStyle(document.body).backgroundColor
    })
    if (boot || !outlet) requestFrame(sampleBoot)
  }
  requestFrame(sampleBoot)
}

async function createContext(group, profile, guest = false) {
  const context = await run.browser.newContext({
    viewport: profile.viewport,
    reducedMotion: profile.reduced ? 'reduce' : 'no-preference',
    colorScheme: profile.appearance.system
  })
  try {
    await context.addInitScript(installProbes, profile.appearance)
    await context.route('https://fonts.googleapis.com/**', route => route.fulfill({ contentType: 'text/css', body: '' }))
    await group.install(context, { baseUrl: run.baseUrl, guest, richForumPost: incremental })
    return context
  } catch (error) {
    await context.close()
    throw error
  }
}

function observeErrors(page) {
  const errors = []
  page.on('pageerror', error => errors.push(error.message))
  page.on('console', message => {
    if (message.type() === 'error') errors.push(message.text())
  })
  return errors
}

async function visit(page, route, retryTimeout = 15_000) {
  await page.goto(`${run.baseUrl}${route.path}`, { waitUntil: 'commit', timeout: retryTimeout })
  const ready = page.viewportSize().width < 768 && route.mobileReady ? route.mobileReady : route.ready
  await page.locator(ready).first().waitFor({ timeout: retryTimeout })
  await page.locator('#lxq-boot').waitFor({ state: 'detached', timeout: retryTimeout })
  await page.evaluate(() => document.fonts.ready.then(() => true))
  assert.equal(new URL(page.url()).pathname, route.path)
}

function layoutAndMotion() {
  const main = document.querySelector('.app-main')
  const root = document.documentElement
  const viewport = root.clientWidth
  const bodyWidth = document.body.scrollWidth
  return {
    viewport,
    width: Math.max(root.scrollWidth, bodyWidth),
    mainOverflow: main ? main.scrollWidth - main.clientWidth : 0,
    overflowing: root.scrollWidth > viewport + 1 || main?.scrollWidth > main?.clientWidth + 1
      ? [...document.querySelectorAll('#app *')].filter(element => {
        return !element.closest('.el-table, .el-pagination, .el-scrollbar__wrap, .tags-view-container') &&
          element.getBoundingClientRect().right > viewport + 1 && getComputedStyle(element).visibility === 'visible'
      }).slice(0, 6).map(element => [element.tagName, element.getAttribute('class'), Math.round(element.getBoundingClientRect().right)])
      : [],
    loops: document.getAnimations().filter(animation => animation.playState === 'running' &&
      animation.effect?.getTiming().iterations === Infinity).map(animation => animation.animationName || animation.id)
  }
}

function firstBootFrame(appearance) {
  const color = {
    tech: { dark: 'rgb(8, 19, 30)' },
    ink: { dark: 'rgb(27, 24, 20)', light: 'rgb(247, 243, 232)' },
    porcelain: { dark: 'rgb(13, 13, 17)', light: 'rgb(247, 247, 250)' },
  }
  const expectedBoot = color[appearance.theme][appearance.resolved]
  return { boot: expectedBoot, dark: appearance.resolved }
}

async function verifyBoot(page, profile) {
  const expected = firstBootFrame(profile.appearance)
  const frames = await page.evaluate(() => window.motionRegression.boot)
  assert.ok(frames.length, 'startup appearance probe did not sample a frame')
  for (const frame of frames) {
    assert.equal(frame.theme, profile.appearance.theme, `startup theme ${JSON.stringify(frame)}`)
    assert.equal(frame.mode, expected.dark, `startup theme ${JSON.stringify(frame)}`)
    assert.equal(frame.preference, profile.appearance.appearance, `startup preference ${JSON.stringify(frame)}`)
    assert.ok(frame.scheme.split(' ').includes(expected.dark), `startup color scheme ${JSON.stringify(frame)}`)
    if (frame.boot) assert.equal(frame.color, expected.boot, 'boot background color')
  }
}

async function verifyRoute(page, profile, group, errors) {
  const checks = [
    () => verifyBoot(page, profile),
    async () => {
      const layout = await page.evaluate(layoutAndMotion)
      assert.ok(layout.width <= layout.viewport + 1 && layout.mainOverflow <= 1, `horizontal overflow ${JSON.stringify(layout)}`)
      assert.ok(layout.loops.length <= (profile.reduced ? 0 : 2), `running loops ${JSON.stringify(layout.loops)}`)
    },
    () => verifyHidden(page),
    () => verifyKeyboardFocus(page),
    async () => {
      assert.deepEqual(errors, [], 'console or uncaught runtime errors')
      if (profile.reduced || group.name === 'admin') {
        assert.deepEqual(await page.evaluate(() => window.motionRegression.viewTransitions), [])
      }
    }
  ]
  const failures = []
  for (const check of checks) {
    try {
      await check()
    } catch (error) {
      failures.push(error.message)
    }
  }
  if (failures.length) throw new Error(failures.join('\n'))
}

function focusSample() {
  const element = document.activeElement
  if (!element || element === document.body || !element.matches(':focus-visible')) return null
  let ring
  for (let target = element; target && target !== document.body; target = target.parentElement) {
    const css = getComputedStyle(target)
    const outline = parseFloat(css.outlineWidth) || 0
    const shadow = css.boxShadow !== 'none' && (target === element || target.matches(':focus-within'))
    if ((outline && css.outlineStyle !== 'none' && css.outlineColor !== 'rgba(0, 0, 0, 0)') || shadow) {
      const bounds = target.getBoundingClientRect()
      const spread = Math.max(0, outline + (parseFloat(css.outlineOffset) || 0))
      if (bounds.width < 2 || bounds.height < 2) continue
      ring = {
        left: bounds.left - spread, top: bounds.top - spread, right: bounds.right + spread, bottom: bounds.bottom + spread
      }
      for (let parent = target.parentElement; parent && parent !== document.body; parent = parent.parentElement) {
        const { overflowX, overflowY } = getComputedStyle(parent)
        const limits = parent.getBoundingClientRect()
        if (overflowX !== 'visible' && (ring.left < limits.left - 1 || ring.right > limits.right + 1)) return null
        if (overflowY !== 'visible' && (ring.top < limits.top - 1 || ring.bottom > limits.bottom + 1)) return null
      }
      const visible = ring.left >= -1 && ring.top >= -1 && ring.right <= innerWidth + 1 && ring.bottom <= innerHeight + 1
      if (visible) return target.id || target.getAttribute('aria-label') || target.tagName
      return null
    }
  }
  return null
}

async function verifyKeyboardFocus(page) {
  const visited = []
  for (let count = 0; count < 8; count += 1) {
    await page.keyboard.press('Tab')
    await page.evaluate(() => new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve))))
    const ring = await page.evaluate(focusSample)
    if (ring) return
    visited.push(await page.evaluate(() => {
      const element = document.activeElement
      const css = getComputedStyle(element)
      const { x, y, width, height } = element.getBoundingClientRect()
      return [element.getAttribute('aria-label') || element.getAttribute('class') || element.tagName,
        element.matches(':focus-visible'), css.outline, css.outlineOffset, x, y, width, height]
    }))
  }
  assert.fail(`No unobstructed visible keyboard focus in the first 8 Tab stops: ${JSON.stringify(visited)}`)
}

async function verifyHidden(page) {
  await page.evaluate(() => {
    Object.defineProperties(document, {
      hidden: { configurable: true, value: true },
      visibilityState: { configurable: true, value: 'hidden' }
    })
    document.dispatchEvent(new Event('visibilitychange', { bubbles: true }))
  })
  try {
    // Let the visibility handlers and already queued callbacks settle before sampling.
    await page.waitForTimeout(40)
    await page.evaluate(() => { window.motionRegression.sampleHidden = true })
    await page.waitForTimeout(90)
    const scheduled = await page.evaluate(() => window.motionRegression.hiddenFrames)
    const { loops } = await page.evaluate(layoutAndMotion)
    assert.deepEqual(scheduled, [], 'requestAnimationFrame scheduled while hidden')
    assert.deepEqual(loops, [], 'infinite animation running while hidden')
  } finally {
    await page.evaluate(() => {
      window.motionRegression.sampleHidden = false
      delete document.hidden
      delete document.visibilityState
      document.dispatchEvent(new Event('visibilitychange', { bubbles: true }))
    })
  }
}

function layoutShiftScore(entries) {
  let max = 0
  let sum = 0
  let first = 0
  let previous = 0
  for (const { time, value } of entries) {
    if (time - previous > 1000 || time - first > 5000) {
      sum = 0
      first = time
    }
    sum += value
    max = Math.max(max, sum)
    previous = time
  }
  return max
}

for (const group of groups.filter(group => !onlyGroup || onlyGroup === group.name)) {
  const routes = group.routes.filter(route => (!onlyRoute || onlyRoute === route.path) &&
    (!incremental || incrementalRoutes.has(route.path))).map(route => (
    incremental && route.path === '/forum/91'
      ? { ...route, ready: '.post-detail__reading:has(h2):has(h3):has(.media-grid__stage) .post-detail__title' }
      : route
  ))
  if (!routes.length) continue

  test(`${group.name} route and appearance matrix`, { concurrency: 2 }, async (t) => {
    const selectedProfiles = profiles.filter(profile => (!onlyProfile || onlyProfile === profile.name) &&
      (!incremental || (profile.viewport.width !== 1024 && profile.appearance.name !== 'system')))
    await Promise.all(selectedProfiles.map(profile => t.test(profile.name, { timeout: 180_000 }, async (scenario) => {
      let context
      let guestContext
      let passed = 0
      const failures = []
      try {
        context = await createContext(group, profile)
        if (routes.some(route => route.guest)) guestContext = await createContext(group, profile, true)
        for (const route of routes) {
          const page = await (route.guest ? guestContext : context).newPage()
          const errors = observeErrors(page)
          try {
            await visit(page, route)
            await verifyRoute(page, profile, group, errors)
            passed += 1
          } catch (error) {
            failures.push(`${route.path}: ${error.message}${errors.length ? `\nconsole: ${errors.join(' | ')}` : ''}`)
          } finally {
            await page.close()
          }
        }
      } finally {
        await guestContext?.close()
        await context?.close()
      }
      scenario.diagnostic(`${passed}/${routes.length} routes`)
      assert.deepEqual(failures, [])
    })))
  })

  if (skipSlowNetwork) continue
  test(`${group.name} slow network layout stability`, { concurrency: 2 }, async (t) => {
    const profile = profiles.find(profile => profile.name === (onlyProfile || '390/ink-dark/normal'))
    const results = []
    await Promise.all(routes.map(route => t.test(route.path, { timeout: 60_000 }, async (journey) => {
      const context = await createContext(group, profile, route.guest)
      try {
        const page = await context.newPage()
        const cdp = await context.newCDPSession(page)
        await cdp.send('Network.enable')
        await cdp.send('Network.emulateNetworkConditions', {
          offline: false, latency: 100, downloadThroughput: 450_000, uploadThroughput: 200_000
        })
        const errors = observeErrors(page)
        await visit(page, route, 45_000)
        await page.waitForLoadState('load')
        await page.waitForTimeout(450)
        const shifts = await page.evaluate(() => window.motionRegression.shifts)
        const cls = layoutShiftScore(shifts)
        results.push({ path: route.path, cls })
        journey.diagnostic(`CLS ${cls.toFixed(4)}`)
        assert.ok(cls <= 0.1, `layout shifts ${JSON.stringify(shifts)}`)
        await verifyBoot(page, profile)
        assert.deepEqual(errors, [], 'console or uncaught runtime errors')
      } finally {
        await context.close()
      }
    })))
    if (results.length) t.diagnostic(`Worst CLS: ${JSON.stringify(results.reduce((a, b) => a.cls > b.cls ? a : b))}`)
  })
}
