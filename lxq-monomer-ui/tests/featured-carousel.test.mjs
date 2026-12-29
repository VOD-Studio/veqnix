import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'

let run
const posts = Array.from({ length: 10 }, (_, index) => ({
  postId: index + 1,
  title: `论坛热帖 ${index + 1}`,
  content: '公开论坛内容',
  commentCount: 30 - index,
  attachments: index === 0 ? [{ kind: 'image', url: '/statics/carousel-missing.webp' }] : []
}))

before(async () => {
  run = await startBrowserTestServer('featured-carousel')
})

after(async () => {
  await run?.browser.close()
  await run?.server.close()
})

async function openForum(page, theme, featuredPosts = posts, feed = []) {
  await page.addInitScript((mode) => localStorage.setItem('lxq-portal-appearance:v2', JSON.stringify({ theme: mode, appearance: 'system' })), theme)
  await page.route('https://fonts.googleapis.com/**', (route) => route.abort())
  await page.route('**/screen-api/**', (route) => {
    const path = new URL(route.request().url()).pathname
    const postId = Number(path.match(/\/posts\/(\d+)$/)?.[1])
    const data = path.endsWith('/hot-posts') ? featuredPosts
      : path.endsWith('/posts') ? { records: feed, hasMore: false }
        : posts.find((post) => post.postId === postId) ?? {}
    return route.fulfill({ json: { code: 200, data } })
  })
  await page.route('**/file/thumb/carousel-missing.webp*', (route) => route.fulfill({ status: 404 }))
  await page.goto(`${run.baseUrl}/forum`, { waitUntil: 'domcontentloaded' })
  const carousel = page.locator('#forum-hot-posts')
  await carousel.waitFor()
  return carousel
}

const activeCover = (carousel, id) => carousel.locator(`[data-active="true"][href^="/forum/${id}?"]`)

test('cloud forum shows five live rankings at a time and keeps feed actions on narrow screens', async (t) => {
  const page = await run.browser.newPage({ viewport: { width: 1440, height: 960 }, reducedMotion: 'reduce' })
  t.after(() => page.close())
  const feed = [{ ...posts[1], content: '聊一聊 #出行计划' }]
  const ranking = await openForum(page, 'cloud', posts, feed)
  await ranking.getByText('论坛热帖 1', { exact: true }).waitFor()
  assert.equal(await ranking.getByRole('link').count(), 5)
  const update = ranking.getByRole('button', { name: '换一批' })
  await update.click()
  await ranking.getByText('论坛热帖 10', { exact: true }).waitFor()
  assert.equal(await ranking.getByText('论坛热帖 1', { exact: true }).count(), 0)
  await update.click()
  await ranking.getByText('论坛热帖 1', { exact: true }).waitFor()
  const topic = page.getByRole('link', { name: '#出行计划', exact: true })
  await topic.waitFor()
  await topic.click()
  await page.waitForURL((url) => url.searchParams.get('kw') === '#出行计划')
  await page.setViewportSize({ width: 375, height: 812 })
  await ranking.waitFor({ state: 'hidden' })
  await page.getByRole('searchbox', { name: '搜索帖子' }).waitFor()
  await page.getByRole('button', { name: '复制帖子链接' }).waitFor()
  await page.getByRole('link', { name: '登录后发帖' }).waitFor()
  assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), true)
})

function isCoverCentered(element) {
  const card = element.getBoundingClientRect()
  const stage = element.closest('.featured-carousel__stage').getBoundingClientRect()
  return Math.abs(card.x + card.width / 2 - (stage.x + stage.width / 2)) < 1
}

test('the ranked carousel has no extra controls and supports keyboard and side covers', async (t) => {
  const page = await run.browser.newPage({ viewport: { width: 1440, height: 1000 }, reducedMotion: 'reduce' })
  t.after(() => page.close())
  const carousel = await openForum(page, 'ink')
  const active = carousel.locator('[data-active="true"]')
  await activeCover(carousel, 1).waitFor()
  await active.locator('img[src="/images/carousel/forum.webp"]').waitFor()
  assert.equal(await carousel.getByRole('button').count(), 0)
  assert.equal(await carousel.getByText(/暂停轮播|继续轮播/).count(), 0)

  await active.focus()
  await page.keyboard.press('ArrowLeft')
  await activeCover(carousel, 10).waitFor()
  const position = await active.evaluate((element) => ({
    slot: element.dataset.slot,
    offset: element.closest('.featured-carousel__stage').style.getPropertyValue('--track-position'),
  }))
  assert.equal(position.slot, position.offset, 'reduced motion should settle immediately')
  await page.keyboard.press('ArrowRight')
  await activeCover(carousel, 1).waitFor()
  assert.equal(await active.evaluate((element) => element === document.activeElement), true)
  const stageBox = await carousel.locator('.featured-carousel__stage').boundingBox()
  const selectionBox = await carousel.locator('.featured-carousel__selection').boundingBox()
  assert.ok(stageBox.width > 500 && stageBox.x + stageBox.width <= selectionBox.x + 1)
  const clickableSide = await page.waitForFunction(() => {
    for (const element of document.querySelectorAll('#forum-hot-posts a[href^="/forum/2?"]')) {
      const { left, right, top, height } = element.getBoundingClientRect()
      const y = top + height / 2
      for (let x = Math.round(left + 4); x < right; x += 8) {
        if (document.elementFromPoint(x, y)?.closest('a') === element) return { x, y }
      }
    }
    return null
  }, null, { timeout: 5000 })
  const sidePoint = await clickableSide.jsonValue()
  await page.mouse.click(sidePoint.x, sidePoint.y)
  await activeCover(carousel, 2).waitFor()
  assert.equal(new URL(page.url()).pathname, '/forum')
  const readPost = carousel.getByRole('link', { name: '阅读帖子' })
  assert.match(await readPost.getAttribute('href'), /^\/forum\/2\?/)
  await readPost.press('ArrowRight')
  await activeCover(carousel, 3).waitFor()
  assert.match(await readPost.getAttribute('href'), /^\/forum\/3\?/)
  assert.equal(await readPost.evaluate((element) => element === document.activeElement), true)
})

test('a three-cover loop moves the incoming cover without sweeping the opposite cover through the center', async (t) => {
  const page = await run.browser.newPage({ viewport: { width: 1440, height: 1000 }, reducedMotion: 'no-preference' })
  t.after(() => page.close())
  const carousel = await openForum(page, 'ink', posts.slice(0, 3))
  const stage = carousel.locator('.featured-carousel__stage')
  await activeCover(carousel, 1).focus()

  const movement = await stage.evaluate(async (element) => {
    const active = element.querySelector('[data-active="true"]')
    const centerOf = (cover) => {
      const rect = cover.getBoundingClientRect()
      return rect.x + rect.width / 2
    }
    const center = centerOf(active)
    const incomingSelector = 'a[href^="/forum/2?"]'
    const oppositeCovers = 'a[href^="/forum/3?"]'
    const sideOffsets = [...element.querySelectorAll(incomingSelector)].map((cover) => centerOf(cover) - center)
    const initialOffset = Math.min(...sideOffsets.filter((offset) => offset > 45))
    let incomingTravelled = false
    let crossedCenter = false
    active.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true }))
    for (let frame = 0; frame < 36; frame++) {
      await new Promise(requestAnimationFrame)
      const incoming = element.querySelector(`${incomingSelector}[data-active="true"]`)
      if (incoming) {
        const offset = centerOf(incoming) - center
        incomingTravelled ||= offset > 12 && offset < initialOffset * .8
      }
      for (const cover of element.querySelectorAll(oppositeCovers)) {
        const { opacity, visibility } = getComputedStyle(cover)
        const rect = cover.getBoundingClientRect()
        if (visibility === 'visible' && Number(opacity) > 0.2 && rect.width > 0 &&
            Math.abs(centerOf(cover) - center) < 45) crossedCenter = true
      }
    }
    return { incomingTravelled, crossedCenter }
  })

  await activeCover(carousel, 2).waitFor()
  assert.equal(movement.incomingTravelled, true, 'the selected cover should travel from the right before settling')
  assert.equal(movement.crossedCenter, false, 'a side cover must scroll off its side before coming around the loop')
})

for (const reducedMotion of ['reduce', 'no-preference']) {
  test(`a mouse drag follows and settles without opening a cover with motion ${reducedMotion}`, async (t) => {
    const page = await run.browser.newPage({ viewport: { width: 1440, height: 1000 }, reducedMotion })
    t.after(() => page.close())
    const carousel = await openForum(page, 'ink')
    const stage = carousel.locator('.featured-carousel__stage')

    async function dragCover(fromId, toId, direction, releaseOutside = false) {
      const cover = activeCover(carousel, fromId)
      await cover.scrollIntoViewIfNeeded()
      await page.waitForFunction(isCoverCentered, await cover.elementHandle())
      const before = await cover.boundingBox()
      const x = before.x + before.width / 2
      const y = before.y + before.height / 2
      const bounds = await stage.boundingBox()
      const endX = releaseOutside ? bounds.x + bounds.width + 18 : x + direction * 110
      await page.mouse.move(x, y)
      await page.mouse.down()
      try {
        await page.mouse.move(endX, y, { steps: 8 })
        assert.equal(await cover.count(), 1, 'selection should change on release')
        const held = await cover.boundingBox()
        assert.ok(direction * (held.x - before.x) >= 36, 'the active cover should follow the pointer')
      } finally {
        await page.mouse.up()
      }
      await activeCover(carousel, toId).waitFor()
      assert.equal(new URL(page.url()).pathname, '/forum')
    }

    await dragCover(1, 2, -1)
    await dragCover(2, 1, 1, true)
    await activeCover(carousel, 1).click()
    await page.waitForURL((url) => url.pathname === '/forum/1')
    await page.getByRole('heading', { name: '论坛热帖 1' }).waitFor()
  })
}

test('a short or predominantly vertical mouse gesture leaves the selected cover in place', async (t) => {
  const page = await run.browser.newPage({ viewport: { width: 1440, height: 1000 }, reducedMotion: 'reduce' })
  t.after(() => page.close())
  const carousel = await openForum(page, 'tech')
  const stage = carousel.locator('.featured-carousel__stage')
  await stage.scrollIntoViewIfNeeded()
  const stageBounds = await stage.boundingBox()
  const active = activeCover(carousel, 1)
  const before = await active.boundingBox()
  const x = before.x + before.width / 2

  const gestures = [
    { y: stageBounds.y + 3, dx: 5, dy: 0 },
    { y: before.y + before.height / 2, dx: 26, dy: 0 },
    { y: before.y + before.height / 2, dx: 29, dy: 85 }
  ]
  for (const { y, dx, dy } of gestures) {
    await page.mouse.move(x, y)
    await page.mouse.down()
    await page.mouse.move(x + dx, y + dy, { steps: 5 })
    await page.mouse.up()
    await page.evaluate(() => new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve))))
    assert.equal(await active.count(), 1)
    assert.ok(Math.abs((await active.boundingBox()).x - before.x) <= 1)
    assert.equal(new URL(page.url()).pathname, '/forum')
  }
})

test('平板触屏滑动切换热帖封面，不跳转且页面无横向溢出', async (t) => {
  const page = await run.browser.newPage({
    viewport: { width: 820, height: 1180 },
    hasTouch: true,
    isMobile: true,
    reducedMotion: 'reduce'
  })
  t.after(() => page.close())
  const carousel = await openForum(page, 'tech')
  const stage = carousel.locator('.featured-carousel__stage')
  await stage.scrollIntoViewIfNeeded()
  const bounds = await stage.boundingBox()
  const client = await page.context().newCDPSession(page)
  const y = Math.round(bounds.y + bounds.height * .48)
  const x = Math.round(bounds.x + bounds.width * .65)
  await client.send('Input.dispatchTouchEvent', { type: 'touchStart', touchPoints: [{ x, y }] })
  for (const distance of [30, 65, 110]) {
    await client.send('Input.dispatchTouchEvent', { type: 'touchMove', touchPoints: [{ x: x - distance, y }] })
  }
  await client.send('Input.dispatchTouchEvent', { type: 'touchEnd', touchPoints: [] })
  await activeCover(carousel, 2).waitFor()
  assert.equal(new URL(page.url()).pathname, '/forum')
  assert.equal(await page.evaluate(() => document.documentElement.scrollWidth > window.innerWidth), false)
})

test('the selected cover stays in place while idle and still responds to input', async (t) => {
  const page = await run.browser.newPage({ viewport: { width: 1440, height: 1050 }, reducedMotion: 'no-preference' })
  t.after(() => page.close())
  await page.clock.install()
  const carousel = await openForum(page, 'ink')
  await carousel.locator('.featured-carousel__stage').scrollIntoViewIfNeeded()
  await activeCover(carousel, 1).waitFor()
  await page.clock.runFor(120)
  await page.clock.fastForward(8500)
  assert.equal(await activeCover(carousel, 1).count(), 1)
  await activeCover(carousel, 1).press('ArrowRight')
  await activeCover(carousel, 2).waitFor()
})
