import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'

const positions = Array.from({ length: 32 }, (_, index) => ({
  id: 41 + index,
  name: `开放职位 ${41 + index}`,
  category: index < 24 ? '设计' : '研发',
  requirements: '公共展览与创意制作',
}))
const coverPath = '/statics/list-motion-cover.svg'
const posts = Array.from({ length: 23 }, (_, index) => ({
  postId: 91 + index, title: `设计讨论 ${91 + index}`, content: '实地记录和讨论。', userId: 7, nickName: '测试访客',
  attachments: index === 16 ? [{ kind: 'image', name: '设计展览封面', url: coverPath }] : [],
}))

let run
before(async () => { run = await startBrowserTestServer('list-motion') })
after(async () => {
  await run?.browser.close()
  await run?.server.close()
})

function installProbe(theme) {
  localStorage.setItem('lxq-portal-appearance:v2', JSON.stringify({ theme, appearance: 'system' }))
  window.cardArrivals = []
  const animate = Element.prototype.animate
  Element.prototype.animate = function (...args) {
    const animation = animate.apply(this, args)
    const id = this.dataset?.jobId || this.dataset?.forumPost
    if (id) {
      const record = { id: Number(id), timing: animation.effect.getTiming(), done: false }
      window.cardArrivals.push(record)
      animation.finished.then(() => { record.done = true }, () => { record.done = true })
    }
    return animation
  }

  window.cardTransitions = []
  const start = document.startViewTransition.bind(document)
  function sharedNames() {
    return [...document.querySelectorAll('#portal-main *')].flatMap((element) => {
      const name = getComputedStyle(element).viewTransitionName
      return name.startsWith('vt-') ? [name] : []
    })
  }
  document.startViewTransition = (options) => {
    const types = options.types || []
    const record = { types: [...types], before: sharedNames() }
    window.cardTransitions.push(record)
    const transition = start({ types, update: async () => {
      await (options.update || options)()
      record.after = sharedNames()
    } })
    transition.finished.then(() => { record.finished = true }, () => { record.finished = false })
    return transition
  }
}

async function fixture(t, { path, theme = 'ink', phone = false, reducedMotion = 'no-preference' }) {
  const page = await run.browser.newPage({
    viewport: phone ? { width: 390, height: 844 } : { width: 1440, height: 900 },
    isMobile: phone, hasTouch: phone, reducedMotion,
  })
  const forumRequests = []
  t.after(() => page.close())
  await page.addInitScript(installProbe, theme)
  await page.route('https://fonts.googleapis.com/**', (route) => route.fulfill({ contentType: 'text/css', body: '' }))
  await page.route((url) => url.pathname === coverPath, (route) => route.fulfill({
    contentType: 'image/svg+xml',
    body: '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 360 160"><rect width="360" height="160" fill="teal"/></svg>',
  }))
  await page.route(/\/(?:screen-api|dev-api)\//, (route) => {
    const url = new URL(route.request().url())
    const { pathname } = url
    if (pathname.endsWith('/positions/enabled')) return route.fulfill({ json: positions })
    const position = positions.find(({ id }) => pathname.endsWith(`/positions/enabled/${id}`))
    if (position) return route.fulfill({ json: position })
    if (pathname.endsWith('/positions/popular')) return route.fulfill({ json: [] })
    if (pathname.endsWith('/browse/posts')) {
      const page = Number(url.searchParams.get('pageNum')) || 1
      forumRequests.push({ page, keyword: url.searchParams.get('kw') })
      return route.fulfill({ json: { code: 200, data: {
        records: page === 1 ? posts.slice(0, 12) : posts.slice(12), hasMore: page === 1,
      } } })
    }
    const post = posts.find(({ postId }) => pathname.endsWith(`/browse/posts/${postId}`))
    return route.fulfill({ json: { code: 200, data: post || [] } })
  })
  await page.goto(`${run.baseUrl}${path}`, { waitUntil: 'commit' })
  await page.locator(path.startsWith('/jobs') ? '[data-job-id="41"]' : '[data-forum-post="91"]').waitFor({ timeout: 45_000 })
  await page.locator('#lxq-boot').waitFor({ state: 'detached' })
  return { page, forumRequests }
}

async function scrollToCard(card) {
  await card.evaluate((element) => element.scrollIntoView({ behavior: 'instant', block: 'center' }))
}

async function waitForArrival(card, id) {
  await card.page().waitForFunction((id) => window.cardArrivals.some((entry) => entry.id === id && entry.done), id)
}

async function assertRowStable(card) {
  const offset = await card.evaluate(async element => {
    await new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve)))
    await Promise.allSettled(element.getAnimations().filter(a => a.effect.getTiming().iterations !== Infinity).map(a => a.finished))
    const style = getComputedStyle(element)
    const fly = Number.parseFloat(style.translate.split(' ')[1]) || 0
    const transform = style.transform === 'none' ? 0 : new DOMMatrix(style.transform).m42
    return fly + transform
  })
  assert.ok(Math.abs(offset) < 0.03, `列表行意外位移 ${offset}px`)
}

for (const { theme, path, attr, ids, delay } of [
  { theme: 'ink', path: '/jobs', attr: 'data-job-id', ids: [55, 56, 57], delay: 45 },
  { theme: 'tech', path: '/forum', attr: 'data-forum-post', ids: [98, 99, 100], delay: 34 },
]) {
  test(`${theme} 列表行进入视口时分三档依次出现，悬停和聚焦时保持原位`, async (t) => {
    const { page } = await fixture(t, { path, theme })
    const card = (id) => page.locator(`[${attr}="${id}"]`)
    const observed = () => page.evaluate((ids) => window.cardArrivals.filter((entry) => ids.includes(entry.id)), ids)
    assert.ok((await card(ids[0]).boundingBox()).y > 900)
    assert.deepEqual(await observed(), [])
    for (const id of ids) {
      await scrollToCard(card(id))
      await waitForArrival(card(id), id)
    }
    const delays = (await observed()).map(({ timing }) => timing.delay).sort((a, b) => a - b)
    assert.deepEqual(delays, [0, delay, delay * 2])

    const target = card(ids.at(-1))
    const bounds = () => target.evaluate((element) => ({ layout: element.offsetTop, visual: element.getBoundingClientRect().top }))
    const before = await bounds()
    await target.hover()
    await assertRowStable(target)
    const after = await bounds()
    assert.equal(after.layout, before.layout)
    assert.ok(Math.abs(before.visual - after.visual) < 0.25, JSON.stringify({ before, after }))
    await page.mouse.move(1, 1)
    await assertRowStable(target)
    await page.keyboard.press('Tab')
    await target.evaluate((element) => (element.matches('a') ? element : element.querySelector('a')).focus({ preventScroll: true }))
    await assertRowStable(target)
    assert.ok(await target.evaluate(element => element.matches(':focus-within')))
    await page.evaluate(() => window.scrollTo({ top: 0, behavior: 'instant' }))
    await scrollToCard(target)
    assert.equal((await observed()).length, ids.length)
  })
}

test('touch does not lift the card on hover and reduced-motion suppresses list entrance', async (t) => {
  const { page } = await fixture(t, { path: '/jobs', phone: true })
  const card = page.locator('[data-job-id="55"]')
  await scrollToCard(card)
  await waitForArrival(card, 55)
  assert.equal(await page.evaluate(() => matchMedia('(hover: none)').matches), true)
  const box = await card.boundingBox()
  await page.mouse.move(box.x + box.width / 2, box.y + box.height / 2)
  await page.evaluate(() => new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve))))
  assert.deepEqual(await card.boundingBox(), box)

  const { page: reduced } = await fixture(t, { path: '/jobs', reducedMotion: 'reduce' })
  const reducedCard = reduced.locator('[data-job-id="55"]')
  await scrollToCard(reducedCard)
  await reducedCard.hover()
  await assertRowStable(reducedCard)
  assert.deepEqual(await reduced.evaluate(() => window.cardArrivals), [])
})

async function expectMorph(page, index, shared) {
  await page.waitForFunction((index) => window.cardTransitions[index]?.finished, index)
  const transition = await page.evaluate((index) => window.cardTransitions[index], index)
  assert.deepEqual(transition.types, ['morph'])
  assert.deepEqual(transition.before, [shared])
  assert.deepEqual(transition.after, [shared])
}

async function restoredTop(page, selector, top) {
  try {
    await page.waitForFunction(({ selector, top }) => {
      const match = document.querySelector(selector)
      return match && Math.abs(match.getBoundingClientRect().top - top) <= 3
    }, { selector, top }, { timeout: 3000 })
  } catch {
    const state = await page.evaluate((selector) => ({
      actualTop: document.querySelector(selector)?.getBoundingClientRect().top, scroll: scrollY,
      visit: history.state?.positionListVisit, focus: document.activeElement?.getAttribute('data-job-id'),
    }), selector)
    assert.fail(`Expected ${selector} top near ${top}px on return. ${JSON.stringify(state)}`)
  }
}

test('job detail morphs in both directions and back restores the exact list filter and scroll anchor', async (t) => {
  const { page } = await fixture(t, { path: '/jobs' })
  const search = page.getByRole('searchbox', { name: '搜索职位或技能关键词' })
  await search.fill('公共展览')
  const category = page.getByRole('button', { name: '设计', exact: true })
  await category.click()
  const selector = '[data-job-id="62"]'
  const row = page.locator(selector)
  await scrollToCard(row)
  await waitForArrival(row, 62)
  await row.hover()
  await assertRowStable(row)
  const { x, y: top, width, height } = await row.boundingBox()
  await page.mouse.click(x + width / 2, top + height / 2)
  await page.waitForURL((url) => url.pathname === '/job/62')
  await page.getByRole('heading', { name: '开放职位 62' }).waitFor()
  await expectMorph(page, 0, 'vt-job-logo')
  await page.goBack({ waitUntil: 'commit' })
  await page.waitForURL((url) => url.pathname === '/jobs')
  await expectMorph(page, 1, 'vt-job-logo')
  await restoredTop(page, selector, top)
  assert.equal(await search.inputValue(), '公共展览')
  assert.equal(await category.getAttribute('aria-pressed'), 'true')
  assert.equal(await page.locator('[data-job-id]').count(), 24)
  assert.equal(await row.evaluate((element) => document.activeElement === element), true)
})

test('forum cover morph preserves the search and restores the second result page and anchor on back', async (t) => {
  const { page, forumRequests } = await fixture(t, { path: '/forum?kw=设计' })
  await page.getByRole('button', { name: '加载更多帖子' }).click()
  const selector = '[data-forum-post="107"]'
  const card = page.locator(selector)
  await scrollToCard(card)
  await waitForArrival(card, 107)
  await page.waitForFunction((selector) => document.querySelector(`${selector} img`)?.naturalWidth > 0, selector)
  const link = card.getByRole('link', { name: /设计讨论 107/ })
  await link.hover()
  await assertRowStable(card)
  const { y: top } = await card.boundingBox()
  await link.click()
  await page.waitForURL((url) => url.pathname === '/forum/107')
  await page.getByRole('heading', { name: '设计讨论 107', level: 1 }).waitFor()
  await expectMorph(page, 0, 'vt-cover')
  await page.goBack({ waitUntil: 'commit' })
  await page.waitForURL((url) => url.pathname === '/forum' && url.searchParams.get('kw') === '设计')
  await expectMorph(page, 1, 'vt-cover')
  await restoredTop(page, selector, top)
  assert.equal(await page.getByRole('searchbox', { name: '搜索帖子' }).inputValue(), '设计')
  assert.equal(await page.locator('[data-forum-post]').count(), posts.length)
  assert.deepEqual(forumRequests, [1, 2, 1, 2].map((page) => ({ page, keyword: '设计' })))
})
