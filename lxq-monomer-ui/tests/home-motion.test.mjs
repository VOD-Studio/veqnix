import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'

const desktop = { width: 1440, height: 900 }
const phone = { width: 390, height: 844 }
const position = { id: 19, name: '首页测试职位', category: '设计', requirements: '测试需求' }
const identity = {
  user: { userId: 7, userName: 'fixture', nickName: '测试账号', emailVerified: '1' },
  roles: [],
  permissions: [],
}
const windowSelector = '[data-window-backdrop]'
const decorationSelector = '.season-decorate'

let run
before(async () => { run = await startBrowserTestServer('home-motion') })
after(async () => {
  await run?.browser.close()
  await run?.server.close()
})

function installProbe({ theme, decoration, probeFirstPaint }) {
  localStorage.setItem('lxq-portal-appearance:v2', JSON.stringify({ theme, appearance: 'system' }))
  if (decoration) localStorage.setItem('lxq-portal-decoration', decoration)

  const motion = window.homeMotion = { animations: [], windowFrames: 0, windowRequests: 0 }
  if (probeFirstPaint) {
    // Vite 开发模式按模块加载，默认资源记录上限可能丢掉后加载的装饰组件。
    performance.setResourceTimingBufferSize(1500)
    const intro = new MutationObserver(() => {
      const landscape = document.querySelector('.home-editorial__landscape')
      if (!document.querySelector('#home-title') || !landscape || document.querySelector('#lxq-boot')) return
      intro.disconnect()
      requestAnimationFrame(() => requestAnimationFrame(() => {
        motion.firstPaint = {
          at: performance.now(),
          opacity: Number(getComputedStyle(landscape).opacity),
          withBackdrop: Boolean(document.querySelector('[data-window-backdrop]')),
        }
      }))
    })
    intro.observe(document, { childList: true, subtree: true })
  }

  const animate = Element.prototype.animate
  Element.prototype.animate = function (...args) {
    const animation = animate.apply(this, args)
    const hero = Boolean(this.closest('section[aria-labelledby="home-title"]'))
    const chapter = this.id || this.getAttribute('aria-labelledby') || ''
    const title = Boolean(this.closest('#home-title'))
    const footer = this.matches('.site-footer__inner')
    if (hero || chapter || footer) {
      const record = {
        hero, chapter, title, footer,
        at: performance.now(),
        frames: animation.effect.getKeyframes(),
        timing: animation.effect.getTiming(),
      }
      motion.animations.push(record)
      animation.finished.then(() => { record.finishedAt = performance.now() }, () => { record.cancelled = true })
    }
    return animation
  }

  const raf = window.requestAnimationFrame.bind(window)
  window.requestAnimationFrame = function (callback) {
    if (callback.name !== 'renderWindowFrame') return raf(callback)
    motion.windowRequests++
    return raf((time) => {
      motion.windowFrames++
      callback(time)
    })
  }
}

async function fixture(t, {
  theme = 'ink', viewport = desktop, reducedMotion = 'no-preference', authenticated = false, decoration, probeFirstPaint = false,
} = {}) {
  const page = await run.browser.newPage({
    viewport, reducedMotion, colorScheme: 'light',
    isMobile: viewport.width === phone.width, hasTouch: viewport.width === phone.width,
  })
  const errors = []
  const assets = new Set()
  t.after(async () => {
    await page.close()
    assert.deepEqual(errors, [])
  })
  page.on('console', (message) => { if (message.type() === 'error') errors.push(message.text()) })
  page.on('pageerror', (error) => { errors.push(error.message) })
  page.on('request', (request) => { assets.add(new URL(request.url()).pathname) })
  await page.addInitScript(installProbe, { theme, decoration, probeFirstPaint })
  await page.route('https://fonts.googleapis.com/**', (route) => route.fulfill({ contentType: 'text/css', body: '' }))
  await page.routeWebSocket('**/ws/**', () => {})
  await page.route(/\/(?:screen-api|dev-api)\//, (route) => {
    const path = new URL(route.request().url()).pathname
    // Keep the service directory below the initial viewport even with the compact phone header.
    if (path.endsWith('/positions/enabled')) return route.fulfill({ json: [0, 1, 2].map(index =>
      ({ ...position, id: position.id + index, name: `${position.name} ${index + 1}` })) })
    const data = path.endsWith('/getInfo') ? identity
      : path.endsWith('/ai/assistant/v1/sessions') ? [{ id: 41, messageCount: 1, sessionName: '待办测试会话' }]
        : path.endsWith('/api/im/unread/count') ? { total: 2, conversations: {}, groups: {} }
          : path.endsWith('/browse/posts') ? { records: [], hasMore: false } : []
    return route.fulfill({ json: { code: 200, data } })
  })
  if (authenticated) {
    await page.context().addCookies([{ name: 'Admin-Token', value: 'home-motion-test', url: run.baseUrl }])
  }
  await page.goto(run.baseUrl, { waitUntil: 'commit' })
  await page.locator('#home-title').waitFor({ timeout: 45_000 })
  await page.locator('#lxq-boot').waitFor({ state: 'detached' })
  return { page, assets }
}

async function frames(page, count = 4) {
  await page.evaluate((count) => new Promise((resolve) => {
    function next() {
      if (--count === 0) resolve()
      else requestAnimationFrame(next)
    }
    requestAnimationFrame(next)
  }), count)
}

async function setHidden(page, hidden) {
  await page.evaluate((hidden) => {
    if (hidden) {
      Object.defineProperties(document, {
        hidden: { configurable: true, value: true },
        visibilityState: { configurable: true, value: 'hidden' },
      })
    } else {
      delete document.hidden
      delete document.visibilityState
    }
    document.dispatchEvent(new Event('visibilitychange', { bubbles: true }))
  }, hidden)
  await frames(page)
}

for (const [theme, viewport, duration, rise, delay] of [
  ['ink', desktop, 620, 16, 45],
  ['tech', phone, 450, 10, 34],
]) {
  test(`${theme} home opens in narrative order and finishes the first screen in 1.2s`, async (t) => {
    const { page, assets } = await fixture(t, { theme, viewport, authenticated: true, decoration: 'on' })
    await page.locator('#home-continue').waitFor()
    const order = await page.locator('#home-title, #home-jobs, #home-continue, #home-services, .site-footer')
      .evaluateAll((elements) => elements.map((element) => element.id || 'footer'))
    assert.deepEqual(order, ['home-title', 'home-jobs', 'home-continue', 'home-services', 'footer'])
    await page.waitForFunction(() => {
      const intro = window.homeMotion.animations.filter(({ hero }) => hero)
      return intro.some(({ title }) => title) && intro.every(({ finishedAt }) => finishedAt)
    })
    const result = await page.evaluate(() => {
      const hero = window.homeMotion.animations.filter(({ hero }) => hero)
      return {
        hero,
        elapsed: Math.max(...hero.map(({ finishedAt }) => finishedAt)) - Math.min(...hero.map(({ at }) => at)),
        fits: document.documentElement.scrollWidth <= document.documentElement.clientWidth,
      }
    })
    assert.ok(result.elapsed < 1200, `first screen finished in ${result.elapsed.toFixed(0)}ms`)
    assert.ok(result.fits)
    const title = result.hero.filter(({ title }) => title)
    const startTimes = [...new Set(title.map(({ timing }) => timing.delay))]
    assert.ok(startTimes.length >= 2 && startTimes.length <= 3, JSON.stringify(startTimes))
    for (const animation of title) {
      assert.equal(animation.timing.duration, duration)
      assert.ok([0, delay, delay * 2].includes(animation.timing.delay))
      assert.equal(Number(animation.frames[0].opacity), 0.42)
      assert.equal(Number(animation.frames.at(-1).opacity), 1)
      const start = animation.frames[0]
      assert.match(start.translate || start.transform, new RegExp(`${rise}px`))
      if (theme === 'tech') assert.ok(!start.filter || start.filter === 'none')
    }
    if (theme === 'tech') {
      assert.equal(await page.locator(`${windowSelector}, ${decorationSelector}`).count(), 0)
      assert.deepEqual([...assets].filter((path) => /WindowBackdrop|SeasonDecorate/i.test(path)), [])
    }
    t.diagnostic(`${theme} first screen finished in ${result.elapsed.toFixed(0)}ms`)
  })
}

test('focus stops the active intro and a scrolled-in chapter only appears once', async (t) => {
  const { page } = await fixture(t, { viewport: { width: 390, height: 640 } })
  const stopped = await page.waitForFunction(() => {
    const nav = document.querySelector('.home-editorial__links')
    const active = nav?.getAnimations().find((animation) => animation.playState === 'running' && !animation.animationName)
    if (!active) return false
    nav.querySelector('a').focus({ preventScroll: true })
    return active.playState === 'idle'
  })
  assert.equal(await stopped.jsonValue(), true)
  const service = page.locator('section#services')
  const servicePlays = () => page.evaluate(() => window.homeMotion.animations.filter(({ chapter }) => chapter === 'services').length)
  assert.equal(await servicePlays(), 0)
  await service.scrollIntoViewIfNeeded()
  await page.waitForFunction(() => window.homeMotion.animations.some(({ chapter, finishedAt }) => chapter === 'services' && finishedAt))
  await page.evaluate(() => window.scrollTo({ top: 0, behavior: 'instant' }))
  await frames(page)
  await service.scrollIntoViewIfNeeded()
  await frames(page)
  assert.equal(await servicePlays(), 1)
})

test('a chapter encountered while the tab is hidden stays readable without playing later', async (t) => {
  const { page } = await fixture(t, { viewport: { width: 390, height: 640 } })
  const service = page.locator('section#services')
  await setHidden(page, true)
  await service.scrollIntoViewIfNeeded()
  await frames(page)
  await setHidden(page, false)
  await frames(page)
  assert.equal(await service.getByRole('heading', { name: '服务目录' }).isVisible(), true)
  assert.equal(await page.evaluate(() => window.homeMotion.animations.filter(({ chapter }) => chapter === 'services').length), 0)
})

test('reduced-motion leaves the home still, and mobile decoration defaults to off', async (t) => {
  const { page } = await fixture(t, { viewport: phone, reducedMotion: 'reduce' })
  const fog = page.locator(windowSelector)
  await fog.waitFor({ state: 'attached' })
  assert.equal(await fog.getAttribute('data-window-backdrop-mode'), 'static')
  assert.equal(await page.locator(decorationSelector).count(), 0)
  await page.locator('section#services').scrollIntoViewIfNeeded()
  await frames(page)
  assert.deepEqual(await page.evaluate(() => window.homeMotion.animations), [])
  assert.equal(await page.evaluate(() => window.homeMotion.windowRequests), 0)
})

test('ink particles drift at both edges without animating across the reading area', async (t) => {
  const { page } = await fixture(t, { viewport: { width: 2048, height: 984 }, decoration: 'on' })
  const layer = page.locator(`${decorationSelector}[data-playing="true"] svg`)
  await layer.waitFor()
  const motion = await layer.evaluate((svg) => {
    const [animation] = svg.getAnimations({ subtree: true })
    const { duration } = animation.effect.getTiming()
    animation.pause()
    const particles = [...svg.querySelectorAll('.season-decorate__particles path')]
      .sort((a, b) => a.getBoundingClientRect().left - b.getBoundingClientRect().left)
    const edges = [particles[0], particles.at(-1)]
    const sample = (time) => {
      animation.currentTime = time
      return edges.map((path) => path.getBoundingClientRect().top)
    }
    const start = sample(0)
    const end = sample(duration)
    let previous = sample(duration / 2)
    let simultaneous = 0
    for (let frame = 1; frame <= 30; frame++) {
      const current = sample(duration / 2 + frame * 1000 / 60)
      if (current.every((y, i) => y !== previous[i])) simultaneous++
      previous = current
    }
    return { drift: end.map((y, i) => Math.round(y - start[i])), simultaneous }
  })
  assert.deepEqual(motion, { drift: [12, 12], simultaneous: 0 })
})

test('mobile readers can persist a seasonal decoration and hidden tabs pause its particles', async (t) => {
  const { page } = await fixture(t, { viewport: phone })
  const decoration = page.locator(decorationSelector)
  assert.equal(await decoration.count(), 0)
  await page.getByRole('button', { name: '打开导航', exact: true }).tap()
  await page.getByRole('button', { name: '外观设置', exact: true }).tap()
  const setting = page.getByRole('region', { name: '外观设置' }).getByRole('combobox', { name: '季节装饰' })
  await setting.selectOption('on')
  const svg = decoration.locator('svg')
  await svg.waitFor({ state: 'attached' })
  const initial = await svg.innerHTML()
  assert.ok(initial.includes('<path'))
  await page.locator(`${decorationSelector}[data-playing='true']`).waitFor({ state: 'attached' })
  assert.equal(await page.evaluate(() => localStorage.getItem('lxq-portal-decoration')), 'on')
  await setHidden(page, true)
  assert.equal(await decoration.getAttribute('data-playing'), 'false')
  await setHidden(page, false)
  assert.equal(await decoration.getAttribute('data-playing'), 'true')
  await setting.selectOption('off')
  await decoration.waitFor({ state: 'detached' })
  assert.equal(await page.evaluate(() => localStorage.getItem('lxq-portal-decoration')), 'off')
  await setting.selectOption('on')
  await svg.waitFor({ state: 'attached' })
  assert.equal(await svg.innerHTML(), initial)
})

async function fogAlpha(page, x, y) {
  return page.locator('canvas[data-window-layer="fog"]').evaluate((canvas, { x, y }) => {
    const bounds = canvas.getBoundingClientRect()
    const row = Math.floor((y - bounds.top) * canvas.height / bounds.height)
    const column = Math.floor((x - bounds.left) * canvas.width / bounds.width)
    return canvas.getContext('2d').getImageData(column, row, 1, 1).data[3]
  }, { x, y })
}

async function windowFrames(page) {
  return page.evaluate(() => [window.homeMotion.windowFrames, window.homeMotion.windowRequests])
}

async function waitForWindow(page) {
  await page.locator(`${windowSelector}[data-window-backdrop-mode='canvas'] canvas[data-window-layer='fog']`).waitFor()
  await page.waitForFunction(() => window.homeMotion.animations.some(({ title, finishedAt }) => title && finishedAt))
  await frames(page, 8)
}

test('first paint shows the stable hero facade before requesting optional decor', async (t) => {
  const { page } = await fixture(t, { probeFirstPaint: true })
  await waitForWindow(page)
  await page.locator(`${decorationSelector} svg`).waitFor({ state: 'attached' })
  const timing = await page.evaluate(() => {
    const first = window.homeMotion.firstPaint
    const resources = performance.getEntriesByType('resource').filter(({ name }) =>
      /\/(?:WindowBackdrop|SeasonDecorate)\.vue$/.test(new URL(name).pathname))
    return {
      first,
      loaded: Number(getComputedStyle(document.querySelector('.home-editorial__landscape')).opacity),
      requests: resources.map(({ name, startTime }) => ({ name: new URL(name).pathname, startTime })),
    }
  })
  assert.equal(timing.first.withBackdrop, false)
  assert.ok(timing.first.opacity > 0)
  assert.equal(timing.loaded, timing.first.opacity)
  assert.deepEqual([...new Set(timing.requests.map(request => request.name))].sort(), [
    '/src/screen/widgets/SeasonDecorate.vue',
    '/src/screen/widgets/WindowBackdrop.vue',
  ])
  assert.ok(timing.requests.every(request => request.startTime > timing.first.at), JSON.stringify(timing))
})

test('desktop fog reacts to a mouse drag and stops scheduling frames when hidden, paused or left behind', async (t) => {
  const { page } = await fixture(t)
  const backdrop = page.locator(windowSelector)
  await waitForWindow(page)
  assert.equal(await backdrop.evaluate((element) => getComputedStyle(element).pointerEvents), 'none')
  const layers = await backdrop.locator('canvas').count()
  assert.ok(layers >= 2 && layers <= 4, `${layers} canvas layers`)
  const point = { x: 30, y: 210 }
  await page.waitForFunction(({ x, y }) => Boolean(document.elementFromPoint(x, y)?.matches('[data-window-blank]')), point)
  const before = await fogAlpha(page, point.x, point.y)
  assert.ok(before > 0, 'fog must be present before clearing')
  await page.mouse.move(8, point.y)
  await page.mouse.down()
  await page.mouse.move(50, point.y, { steps: 8 })
  await frames(page)
  assert.equal(await backdrop.getAttribute('data-window-backdrop-mode'), 'canvas')
  assert.ok(await fogAlpha(page, point.x, point.y) < before, 'dragging lowers the fog alpha under the pointer')
  assert.ok((await windowFrames(page))[0] > 0, 'browser ran the window drawing callback')
  const ambient = await page.evaluate(() => document.getAnimations()
    .filter(animation => animation.playState === 'running' && animation.effect?.getTiming().iterations === Infinity)
    .map(animation => animation.animationName || animation.id))
  assert.ok(ambient.length + 1 <= 2, `canvas and running CSS loops: ${JSON.stringify(ambient)}`)

  await setHidden(page, true)
  const hidden = await windowFrames(page)
  await page.mouse.move(42, point.y + 55, { steps: 7 })
  await page.mouse.up()
  await frames(page, 8)
  assert.deepEqual(await windowFrames(page), hidden)
  await setHidden(page, false)

  const hero = page.locator('.home-editorial__hero')
  await page.evaluate(() => window.scrollTo({ top: document.scrollingElement.scrollHeight, behavior: 'instant' }))
  await hero.locator('xpath=self::*[contains(@class, "is-offscreen")]').waitFor()
  await frames(page)
  const offscreen = await windowFrames(page)
  await page.evaluate(() => window.scrollTo({ top: scrollY - 32, behavior: 'instant' }))
  await frames(page, 8)
  assert.deepEqual(await windowFrames(page), offscreen)
  await page.evaluate(() => window.scrollTo({ top: 0, behavior: 'instant' }))
  await hero.locator('xpath=self::*[not(contains(@class, "is-offscreen"))]').waitFor()
  await page.evaluate(() => window.scrollTo({ top: 32, behavior: 'instant' }))
  await frames(page, 8)
  assert.ok((await windowFrames(page))[1] > offscreen[1], 'the visible canvas resumes sampling on scroll')
  await page.evaluate(() => window.scrollTo({ top: 0, behavior: 'instant' }))

  await page.keyboard.press('Control+k')
  const dialog = page.getByRole('dialog', { name: '云笺指令台' })
  await dialog.getByRole('option', { name: /暂停背景动效/ }).click()
  await dialog.waitFor({ state: 'hidden' })
  await frames(page)
  const paused = await windowFrames(page)
  await page.mouse.move(7, point.y)
  await page.mouse.down()
  await page.mouse.move(42, point.y + 55, { steps: 7 })
  await page.mouse.up()
  await frames(page, 8)
  assert.deepEqual(await windowFrames(page), paused)

  await page.keyboard.press('Control+k')
  await dialog.getByRole('option', { name: /恢复背景动效/ }).click()
  await dialog.waitFor({ state: 'hidden' })
  await page.locator('.home-editorial__links a[href="/jobs"]').click()
  await page.waitForURL((url) => url.pathname === '/jobs')
  await backdrop.waitFor({ state: 'detached' })
  const left = await windowFrames(page)
  await page.evaluate(() => window.scrollTo({ top: 150, behavior: 'instant' }))
  await page.mouse.move(32, 180, { steps: 6 })
  await frames(page, 8)
  assert.deepEqual(await windowFrames(page), left)
})

test('a touch swipe over the window scrolls the page without wiping the fog', async (t) => {
  const { page } = await fixture(t, { viewport: phone })
  await waitForWindow(page)
  const x = 8
  const y = 310
  const before = await fogAlpha(page, x, y)
  const cdp = await page.context().newCDPSession(page)
  await cdp.send('Input.dispatchTouchEvent', { type: 'touchStart', touchPoints: [{ x, y: 405 }] })
  for (const y of [385, 365, 345, 325, 305, 285]) {
    await cdp.send('Input.dispatchTouchEvent', { type: 'touchMove', touchPoints: [{ x, y }] })
  }
  await cdp.send('Input.dispatchTouchEvent', { type: 'touchEnd', touchPoints: [] })
  await page.waitForFunction(() => scrollY > 20)
  assert.equal(await fogAlpha(page, x, y), before)
})

test('knocking on an empty desktop area announces local time and then dismisses the note', async (t) => {
  const { page } = await fixture(t)
  await page.locator(windowSelector).waitFor({ state: 'attached' })
  await page.mouse.dblclick(8, 240)
  const note = page.locator('[data-window-note]')
  await note.waitFor()
  assert.equal(await note.getAttribute('role'), 'status')
  assert.match(await note.innerText(), /窗边时刻/)
  assert.match(await note.innerText(), /本地时间.*\d{1,2}:\d{2}/s)
  const started = await page.evaluate(() => performance.now())
  await note.waitFor({ state: 'hidden', timeout: 6500 })
  const elapsed = await page.evaluate((started) => performance.now() - started, started)
  assert.ok(elapsed >= 4500, `note stayed visible for ${elapsed.toFixed(0)}ms`)
})

async function sampleHomeScroll(page, withinHero) {
  return page.evaluate(async (withinHero) => {
    const longTasks = []
    const observer = new PerformanceObserver((entries) => longTasks.push(...entries.getEntries()))
    observer.observe({ type: 'longtask' })
    const timestamps = []
    const bottom = withinHero ? 180 : document.documentElement.scrollHeight - innerHeight
    await new Promise((resolve) => {
      function step(timestamp) {
        timestamps.push(timestamp)
        const frame = timestamps.length - 1
        if (frame === 80) return resolve()
        window.scrollTo({ top: Math.min(frame, 80 - frame) / 40 * bottom, behavior: 'instant' })
        requestAnimationFrame(step)
      }
      requestAnimationFrame(step)
    })
    await new Promise((resolve) => setTimeout(resolve, 50))
    longTasks.push(...observer.takeRecords())
    observer.disconnect()
    const start = timestamps[0]
    const end = timestamps.at(-1)
    return {
      fps: 80_000 / (end - start),
      longTasks: longTasks.filter(({ startTime, duration }) =>
        startTime < end && startTime + duration > start).map(({ duration }) => duration)
    }
  }, withinHero)
}

for (const viewport of [desktop, { width: 1024, height: 768 }, phone]) {
  test(`ink home scroll stays within the frame and long task budgets at ${viewport.width}×${viewport.height}`, async (t) => {
    const { page } = await fixture(t, { viewport })
    await waitForWindow(page)
    const before = await windowFrames(page)
    const hero = await sampleHomeScroll(page, true)
    assert.ok((await windowFrames(page))[0] > before[0], 'the visible fog ran during the hero scroll sample')
    const pageScroll = await sampleHomeScroll(page, false)
    for (const [label, sampled] of [['hero', hero], ['full page', pageScroll]]) {
      t.diagnostic(`${label} ${sampled.fps.toFixed(1)} fps, long tasks ${JSON.stringify(sampled.longTasks)} ms`)
      assert.deepEqual(sampled.longTasks.filter(duration => duration > 50), [])
      if (sampled.fps < 50) {
        assert.equal(await page.locator(windowSelector).getAttribute('data-window-backdrop-mode'), 'fallback')
      }
    }
  })
}

test('a long task during a visible hero scroll degrades the canvas without continuing its loop', async (t) => {
  const { page } = await fixture(t)
  await waitForWindow(page)
  const backdrop = page.locator(windowSelector)
  await page.evaluate(() => new Promise((resolve) => {
    window.scrollTo({ top: 96, behavior: 'instant' })
    requestAnimationFrame(() => {
      const end = performance.now() + 65
      while (performance.now() < end) { /* Exercise the real Long Tasks observer. */ }
      requestAnimationFrame(resolve)
    })
  }))
  await page.locator(`${windowSelector}[data-window-backdrop-mode="fallback"]`).waitFor()
  assert.equal(await backdrop.locator('canvas').count(), 0)
  const fallback = await windowFrames(page)
  await page.evaluate(() => window.scrollTo({ top: 24, behavior: 'instant' }))
  await frames(page, 8)
  assert.deepEqual(await windowFrames(page), fallback)
})
