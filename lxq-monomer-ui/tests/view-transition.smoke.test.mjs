import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'

const positions = [
  { id: 41, name: 'A 视觉设计师', category: '设计', requirements: '纸面展览' },
  { id: 42, name: 'B 后端工程师', category: '研发', requirements: '服务开发' },
]
const coverPath = '/statics/view-transition-cover.svg'
const post = {
  postId: 91, title: '转场封面测试', content: '帖子正文', userId: 7, nickName: '测试访客', commentCount: 3,
  attachments: [{ kind: 'image', url: coverPath, name: '宽幅封面' }],
}
const postDetail = {
  ...post,
  attachments: [...post.attachments, { kind: 'image', url: `${coverPath}?second`, name: '正文第二张图' }],
}
const identity = {
  user: { userId: 501, userName: 'smoke', nickName: '测试账号', emailVerified: '1' },
  roles: ['admin'],
  permissions: ['*:*:*'],
}
const menu = [{
  name: 'System', path: '/system', component: 'Layout', meta: { title: '系统管理' }, children: [
    { name: 'User', path: 'user', component: 'system/user/index', meta: { title: '用户管理' } },
  ],
}]

let run
before(async () => { run = await startBrowserTestServer('view-transition-smoke') })
after(async () => {
  await run?.browser.close()
  await run?.server.close()
})

function installProbe() {
  const start = document.startViewTransition.bind(document)
  const calls = window.viewTransitionCalls = []

  function sample() {
    const html = document.documentElement
    const style = getComputedStyle(html)
    const chrome = ['.site-header', '.site-header__dock', '.site-motion-scene'].map((selector) => {
      const element = document.querySelector(selector)
      return element ? getComputedStyle(element).viewTransitionName : null
    })
    const shared = Array.from(document.querySelectorAll('#portal-main *')).flatMap((element) => {
      const name = getComputedStyle(element).viewTransitionName
      if (!name.startsWith('vt-')) return []
      const { width, height } = element.getBoundingClientRect()
      return [{ name, width, height, list: Boolean(element.closest('.position-list, .forum-page')) }]
    })
    return {
      path: location.pathname,
      mounted: document.querySelector('#portal-main h1')?.textContent.trim(),
      chrome,
      shared,
      theme: html.dataset.portalTheme || 'ink',
      ripple: html.dataset.appearanceRipple,
      frozen: html.classList.contains('appearance-ripple-freeze'),
      origin: ['x', 'y'].map((axis) => parseFloat(style.getPropertyValue(`--appearance-ripple-${axis}`))),
    }
  }

  document.startViewTransition = function (options) {
    const { types, update } = typeof options === 'function' ? { update: options } : options
    const call = { types: [...(types ?? [])], before: sample(), active: true }
    calls.push(call)
    call.concurrent = calls.filter((item) => item.active).length
    const transition = start({ types, update: async () => {
      await update()
      call.after = sample()
    } })
    transition.ready.then(() => {
      const html = document.documentElement
      call.ready = true
      const freshRoot = getComputedStyle(html, '::view-transition-new(root)')
      const edge = getComputedStyle(html, '::view-transition-new(appearance-ripple-edge)')
      call.appearance = { clip: freshRoot.clipPath, background: freshRoot.backgroundColor, edge: edge.backgroundImage, blur: edge.filter }
      call.animations = document.getAnimations().flatMap((animation) => {
        const selector = animation.effect?.pseudoElement
        if (!selector?.startsWith('::view-transition')) return []
        const style = getComputedStyle(html, selector)
        const { delay, duration } = animation.effect.getTiming()
        return [{
          selector, delay, duration,
          objectFit: style.objectFit,
          keyframes: animation.effect.getKeyframes().map(({ transform, opacity }) => ({ transform, opacity })),
        }]
      })
    }, (error) => { call.readyError = String(error) })
    transition.finished.then(() => { call.finished = true }, (error) => { call.finishedError = String(error) })
      .finally(() => { call.active = false })
    return transition
  }
}

async function fixture(t, options) {
  const page = await run.browser.newPage({ reducedMotion: 'no-preference', ...options })
  t.after(() => page.close())
  await page.addInitScript(installProbe)
  await page.routeWebSocket('**/ws/**', (socket) => socket.close())
  await page.route('https://fonts.googleapis.com/**', (route) => route.abort())
  await page.route((url) => url.pathname === coverPath, (route) => route.fulfill({
    contentType: 'image/svg+xml',
    body: '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 320 80"><circle cx="160" cy="40" r="38" fill="teal"/></svg>',
  }))
  await page.route(/\/(?:screen-api|dev-api)\//, async (route) => {
    const { pathname } = new URL(route.request().url())
    const detail = positions.find(({ id }) => pathname.endsWith(`/positions/enabled/${id}`))
    if (detail || pathname.endsWith(`/browse/posts/${post.postId}`)) {
      await new Promise((resolve) => setTimeout(resolve, 70))
      return route.fulfill({ json: detail || { code: 200, data: postDetail } })
    }
    if (pathname.endsWith('/positions/enabled') || pathname.endsWith('/positions/popular')) {
      return route.fulfill({ json: positions })
    }
    if (pathname === '/screen-api/system/user/getInfo') {
      return route.fulfill({ json: { code: 200, data: identity } })
    }
    if (pathname.endsWith('/system/user/getInfo')) return route.fulfill({ json: { code: 200, ...identity } })
    if (pathname.endsWith('/system/menu/getRouters')) return route.fulfill({ json: { code: 200, data: menu } })
    if (pathname.endsWith('/system/user/list')) {
      return route.fulfill({ json: { code: 200, rows: [{ ...identity.user, status: '0' }], total: 1 } })
    }
    const data = pathname.endsWith('/browse/posts') ? { records: [post], hasMore: false }
      : pathname.endsWith('/browse/hot-posts') ? [post]
        : pathname.endsWith('/comments') ? { records: [], total: 0, hasMore: false } : []
    return route.fulfill({ json: { code: 200, data } })
  })
  return page
}

async function open(page, path, selector) {
  await page.goto(`${run.baseUrl}${path}`, { waitUntil: 'commit' })
  await page.locator(selector).waitFor({ timeout: 45_000 })
  await page.locator('#lxq-boot').waitFor({ state: 'detached' })
}

async function getCall(page, index, type) {
  await page.waitForFunction((value) => {
    const call = window.viewTransitionCalls[value]
    return call && !call.active
  }, index)
  const call = await page.evaluate((value) => window.viewTransitionCalls[value], index)
  assert.deepEqual(call.types, [type])
  assert.equal(call.ready, true, call.readyError)
  assert.equal(call.finished, true, call.finishedError)
  assert.equal(call.concurrent, 1)
  return call
}

async function assertNoSharedNames(page) {
  assert.deepEqual(await page.locator('#portal-main *').evaluateAll((elements) => elements
    .map((element) => getComputedStyle(element).viewTransitionName).filter((name) => name.startsWith('vt-'))), [])
}

async function assertCallCount(page, count) {
  const observed = await page.evaluate(async () => {
    await new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve)))
    return window.viewTransitionCalls.length
  })
  assert.equal(observed, count)
}

function assertOpacityOnly(call, out, enter) {
  const [oldFrame, newFrame] = ['old', 'new'].map((side) => call.animations.find(({ selector }) =>
    selector === `::view-transition-${side}(root)`))
  assert.equal(oldFrame?.duration, out)
  assert.equal(newFrame?.duration, enter)
  assert.ok(newFrame.delay > oldFrame.delay)
  for (const frame of [...oldFrame.keyframes, ...newFrame.keyframes]) {
    assert.ok(frame.transform === undefined || frame.transform === 'none')
    assert.notEqual(frame.opacity, undefined)
  }
  assert.equal(call.animations.some(({ selector }) => /\(portal-(header|dock|backdrop)\)/.test(selector)), false)
}

function assertMorph(call, name, duration, sourceIsList = true) {
  assert.deepEqual(call.before.shared.map((item) => [item.name, item.list]), [[name, sourceIsList]])
  assert.deepEqual(call.after.shared.map((item) => [item.name, item.list]), [[name, !sourceIsList]])
  assert.equal(call.animations.find(({ selector }) => selector === `::view-transition-group(${name})`)?.duration, duration)
}

async function captureRoutePaint(page, navigate) {
  const settlePaint = () => page.evaluate(() => new Promise(resolve =>
    requestAnimationFrame(() => requestAnimationFrame(resolve))))
  await settlePaint()
  const cdp = await page.context().newCDPSession(page)
  const frames = []
  const firstFrame = new Promise(resolve => {
    cdp.on('Page.screencastFrame', ({ data, metadata, sessionId }) => {
      frames.push({ data, time: metadata.timestamp })
      resolve()
      cdp.send('Page.screencastFrameAck', { sessionId }).catch(() => {})
    })
  })
  try {
    await cdp.send('Page.startScreencast', { format: 'png', maxWidth: 300, maxHeight: 240, everyNthFrame: 1 })
    await firstFrame
    await navigate()
    await settlePaint()
  } finally {
    await cdp.send('Page.stopScreencast')
    await cdp.detach()
  }

  assert.ok(frames.length >= 4, 'the compositor provided intermediate paint samples')
  // Chromium can finish the transition before delivering its last screencast frame.
  const settled = await page.screenshot({ scale: 'css' })
  frames.push({ data: settled.toString('base64'), time: Date.now() / 1000 })

  const samples = await page.evaluate(async (frames) => {
    const canvas = new OffscreenCanvas(1, 1)
    const context = canvas.getContext('2d', { willReadFrequently: true })
    const result = []
    for (const frame of frames) {
      const bytes = Uint8Array.from(atob(frame.data), char => char.charCodeAt(0))
      const bitmap = await createImageBitmap(new Blob([bytes], { type: 'image/png' }))
      const scale = Math.min(1, 300 / bitmap.width, 240 / bitmap.height)
      canvas.width = Math.round(bitmap.width * scale)
      canvas.height = Math.round(bitmap.height * scale)
      context.drawImage(bitmap, 0, 0, canvas.width, canvas.height)
      bitmap.close()
      const pixels = context.getImageData(0, 0, canvas.width, canvas.height).data
      let marked = 0
      for (let offset = 0; offset < pixels.length; offset += 4) {
        // 排除固定导航里紫色吉祥物的像素，只识别标题上的洋红色标记。
        const red = pixels[offset], green = pixels[offset + 1], blue = pixels[offset + 2]
        if (Math.min(red, blue) - green >= 64 && Math.abs(red - blue) < 25) marked++
      }
      result.push({ time: frame.time, visible: marked >= 3 })
    }
    return result
  }, frames)
  const visibility = samples.map(({ visible }) => visible ? '•' : '·').join('')
  assert.ok(samples[0].visible && samples.at(-1).visible, `both headings are painted (${visibility})`)
  let blankSince
  let longestGap = 0
  for (const { time, visible } of samples) {
    if (!visible) blankSince ??= time
    else if (blankSince !== undefined) {
      longestGap = Math.max(longestGap, (time - blankSince) * 1000)
      blankSince = undefined
    }
  }
  return { longestGap, frames: samples.length, visibility }
}

for (const { theme, viewport } of [
  { theme: 'cloud', viewport: { width: 1280, height: 800 } },
  { theme: 'porcelain', viewport: { width: 1024, height: 768 } },
  { theme: 'ink', viewport: { width: 1440, height: 900 } },
  { theme: 'tech', viewport: { width: 390, height: 844 } },
]) {
  test(`${theme} fade and morph retain a visibly painted content heading`, { timeout: 45_000 }, async (t) => {
    const page = await fixture(t, { viewport, isMobile: viewport.width < 500, hasTouch: viewport.width < 500 })
    await page.addInitScript((mode) => localStorage.setItem('lxq-portal-appearance:v2', JSON.stringify({ theme: mode, appearance: 'system' })), theme)
    await open(page, '/', '#home-title')
    // An in-flow heading carries a test-only color marker through the real viewport snapshots.
    await page.addStyleTag({ content: `
      #portal-main h1 { position: relative; }
      #portal-main h1::after {
        content: '';
        position: absolute;
        inset: 0 auto auto 0;
        width: 24px;
        height: 24px;
        background: #ff00ff;
        pointer-events: none;
      }
    ` })
    const fade = await captureRoutePaint(page, async () => {
      await page.locator('#portal-main a[href="/jobs"]').first().evaluate(link => link.click())
      await page.locator('.position-list h1').waitFor()
      await getCall(page, 0, 'fade')
    })
    const morph = await captureRoutePaint(page, async () => {
      await page.locator('[data-job-id="41"]').evaluate(link => link.click())
      await page.getByRole('heading', { name: positions[0].name }).waitFor()
      await getCall(page, 1, 'morph')
    })
    for (const [type, { longestGap, frames, visibility }] of [['fade', fade], ['morph', morph]]) {
      t.diagnostic(`${type}: ${frames} compositor frames, longest invisible interval ${longestGap.toFixed(1)}ms (${visibility})`)
      assert.ok(longestGap <= 100, `${type} invisible for ${longestGap.toFixed(1)}ms`)
    }

    if (theme === 'ink') {
      await page.evaluate(() => {
        document.documentElement.style.setProperty('--motion-page-out', '40ms')
        document.documentElement.style.setProperty('--motion-page-in-delay', '280ms')
      })
      const delayed = await captureRoutePaint(page, async () => {
        await page.goBack({ waitUntil: 'commit' })
        await page.locator('.position-list h1').waitFor()
        await getCall(page, 2, 'morph')
      })
      assert.ok(delayed.longestGap > 100, 'the same probe detects an intentionally delayed incoming page')
    }
  })
}

test('mobile home to jobs fades; job click and browser back morph; query-only changes stay instant', async (t) => {
  const page = await fixture(t, { viewport: { width: 390, height: 844 }, isMobile: true, hasTouch: true })
  await page.addInitScript(() => localStorage.setItem('lxq-portal-appearance:v2', JSON.stringify({ theme: 'ink', appearance: 'system' })))
  await open(page, '/', '#home-title')
  await assertCallCount(page, 0)

  await page.locator('.home-editorial__links a[href="/jobs"]').click()
  await page.locator('[data-job-id="41"]').waitFor()
  const fade = await getCall(page, 0, 'fade')
  assert.equal(fade.before.path, '/')
  assert.equal(fade.after.path, '/jobs')
  assert.match(fade.after.mounted, /机会刊/)
  assert.deepEqual(fade.before.chrome, ['portal-header', 'portal-dock', 'portal-backdrop'])
  assert.deepEqual(fade.after.chrome, fade.before.chrome)
  assertOpacityOnly(fade, 160, 260)
  await assertNoSharedNames(page)

  await page.locator('[data-job-id="41"]').click()
  await page.getByRole('heading', { name: positions[0].name }).waitFor()
  assertMorph(await getCall(page, 1, 'morph'), 'vt-job-logo', 420)
  await assertNoSharedNames(page)

  await page.goBack({ waitUntil: 'commit' })
  await page.locator('[data-job-id="41"]').waitFor()
  assertMorph(await getCall(page, 2, 'morph'), 'vt-job-logo', 420, false)
  await assertNoSharedNames(page)

  for (const [keyword, id] of [['a', 41], ['b', 42]]) {
    await page.getByRole('button', { name: '搜索，打开云笺指令台' }).click()
    await page.getByRole('combobox', { name: '查找服务或职位' }).fill(keyword)
    await page.getByRole('option', { name: new RegExp(`在机会刊搜索“${keyword}”`) }).click()
    await page.waitForURL(`**/jobs?kw=${keyword}`)
    assert.deepEqual(await page.locator('[data-job-id]').evaluateAll((rows) => rows.map((row) => Number(row.dataset.jobId))), [id])
  }
  await assertCallCount(page, 3)
})

test('tech forum crossfades and morphs one cover when the same post is also featured', async (t) => {
  const page = await fixture(t)
  await page.addInitScript(() => localStorage.setItem('lxq-portal-appearance:v2', JSON.stringify({ theme: 'tech', appearance: 'system' })))
  await open(page, '/jobs', '.position-list')
  await page.locator('.site-header__nav a[href="/forum"]').click()
  const coverFrame = page.locator('[data-forum-post="91"] [data-image-reveal]')
  await coverFrame.scrollIntoViewIfNeeded()
  const listCover = coverFrame.locator('img')
  await listCover.waitFor()
  await page.waitForFunction((image) => image.naturalWidth > 0, await listCover.elementHandle())
  assertOpacityOnly(await getCall(page, 0, 'fade'), 120, 200)
  assert.equal(await page.locator(`img[src="${coverPath}"]`).count(), 2)
  await assertNoSharedNames(page)

  await page.locator('[data-forum-post="91"] .forum-card__body').click()
  await page.getByRole('heading', { name: post.title, level: 1 }).waitFor()
  const morph = await getCall(page, 1, 'morph')
  assertMorph(morph, 'vt-cover', 340)
  const [fromCover, toCover] = [morph.before.shared[0], morph.after.shared[0]]
  assert.ok(fromCover.width > 0 && fromCover.height > 0 && toCover.width > 0 && toCover.height > 0)
  assert.ok(Math.abs(fromCover.width / fromCover.height - toCover.width / toCover.height) > 0.2)
  for (const side of ['old', 'new']) {
    assert.equal(morph.animations.find(({ selector }) => selector === `::view-transition-${side}(vt-cover)`)?.objectFit, 'cover')
  }
  await assertNoSharedNames(page)
})

test('admin internal navigation and reduced-motion routes never start a view transition', async (t) => {
  const admin = await fixture(t)
  await admin.context().addCookies([{ url: run.baseUrl, name: 'Admin-Token', value: 'view-transition-fixture' }])
  await open(admin, '/admin/index', '.admin-editorial .admin-overview')
  await admin.getByRole('navigation', { name: '后台分区' }).getByRole('button', { name: '系统管理', exact: true }).click()
  await admin.getByRole('navigation', { name: '系统管理栏目' }).getByRole('link', { name: '用户管理', exact: true }).click()
  await admin.waitForURL('**/admin/system/user')
  await admin.locator('.app-main .el-table').waitFor()
  assert.equal(await admin.locator('.app-main > *').first().evaluate((element) => getComputedStyle(element).transform), 'none')
  await assertCallCount(admin, 0)

  const reduced = await fixture(t, { reducedMotion: 'reduce' })
  await reduced.addInitScript(() => localStorage.setItem('lxq-portal-appearance:v2', JSON.stringify({ theme: 'porcelain', appearance: 'system' })))
  await open(reduced, '/jobs', '[data-job-id="41"]')
  await reduced.locator('[data-job-id="41"]').click()
  await reduced.getByRole('heading', { name: positions[0].name }).waitFor()
  await reduced.getByRole('button', { name: '切换为水墨主题' }).click()
  assert.equal(await reduced.locator('html').getAttribute('data-portal-theme'), null)
  await reduced.getByRole('button', { name: '切换为科技主题' }).click()
  assert.equal(await reduced.locator('html').getAttribute('data-portal-theme'), 'tech')
  await assertNoSharedNames(reduced)
  await assertCallCount(reduced, 0)
})

test('theme ripple uses the button center, suppresses chrome names, and skips an in-flight ripple on repeated clicks', async (t) => {
  const page = await fixture(t)
  await page.addInitScript(() => localStorage.setItem('lxq-portal-appearance:v2', JSON.stringify({ theme: 'porcelain', appearance: 'system' })))
  await open(page, '/jobs', '.position-list')
  const button = page.locator('.site-header__theme-control')

  for (const [index, theme] of ['ink', 'tech'].entries()) {
    const { x, y, width, height } = await button.boundingBox()
    await button.click({ position: { x: width / 4, y: height / 2 } })
    const call = await getCall(page, index, 'appearance')
    assert.equal(call.before.ripple, theme)
    assert.equal(call.after.theme, theme)
    assert.equal(call.before.frozen, true)
    assert.equal(call.after.frozen, true)
    assert.ok(call.before.origin.every((value, axis) => Math.abs(value - [x + width / 2, y + height / 2][axis]) < 1))
    assert.ok(call.before.chrome.every((name) => name === null || name === 'none'))
    assert.equal(call.animations.find(({ selector }) => selector === '::view-transition')?.duration, 420)
    assert.match(call.appearance.clip, /^circle\(/)
    assert.ok(!['rgb(255, 255, 255)', 'rgba(0, 0, 0, 0)'].includes(call.appearance.background))
    assert.match(call.appearance.edge, /^radial-gradient\(/)
    assert.equal(call.appearance.blur, theme === 'ink' ? 'blur(1px)' : 'none')
    assert.equal(await page.locator('html').getAttribute('data-appearance-ripple'), null)
  }

  await button.evaluate((element) => { element.click(); element.click() })
  await page.waitForFunction(() => window.viewTransitionCalls[2] && !window.viewTransitionCalls[2].active)
  await assertCallCount(page, 3)
  assert.equal(await page.locator('html').getAttribute('data-portal-theme'), null)
  assert.equal(await page.locator('html').getAttribute('data-appearance-ripple'), null)

  await page.evaluate(() => {
    document.startViewTransition = () => { throw new Error('View Transition unavailable') }
  })
  await button.click()
  assert.equal(await page.locator('html').getAttribute('data-portal-theme'), 'tech')
  assert.equal(await page.locator('html').getAttribute('data-appearance-ripple'), null)
})

test('the porcelain transition fades without an ink or technology edge', async (t) => {
  const page = await fixture(t)
  await page.addInitScript(() => localStorage.setItem('lxq-portal-appearance:v2', JSON.stringify({ theme: 'tech', appearance: 'system' })))
  await open(page, '/jobs', '.position-list')
  await page.getByRole('button', { name: '切换为轻白主题' }).click()
  const call = await getCall(page, 0, 'appearance')
  assert.equal(call.before.ripple, 'porcelain')
  assert.equal(call.after.theme, 'porcelain')
  assert.equal(call.appearance.clip, 'none')
  assert.equal(call.appearance.edge, 'none')
  assert.equal(call.animations.find(({ selector }) => selector === '::view-transition-new(root)')?.duration, 180)
  assert.equal(await page.locator('html').getAttribute('data-appearance-ripple'), null)
})
