import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'
import { installPortalMotionFixtures } from './motion-regression-portal.mjs'

const photoPath = (index) => `/statics/photo-stack-${index}.svg`
const pictures = Array.from({ length: 8 }, (_, index) => ({
  kind: 'image', name: `叠图照片 ${index + 1}`, url: photoPath(index + 1),
}))
const comments = Array.from({ length: 8 }, (_, index) => ({
  commentId: index + 1, floor: index + 1, userId: 701, nickName: '林清', content: '补充一段场景记录。',
}))
const post = {
  postId: 91, userId: 701, nickName: '林清', title: '叠图拖拽验收',
  content: '讨论图像与取景。', attachments: pictures, createTime: '2026-12-01T09:10:00+08:00',
}
const title = (index) => `第 ${index} / 8 张图片`

let run
before(async () => { run = await startBrowserTestServer('photo-stack') })
after(async () => {
  await run?.browser.close()
  await run?.server.close()
})

async function openPost(t, { theme = 'ink', mobile = false, reducedMotion = 'no-preference' } = {}) {
  const page = await run.browser.newPage({
    viewport: mobile ? { width: 390, height: 844 } : { width: 1440, height: 900 },
    hasTouch: mobile, isMobile: mobile, reducedMotion,
  })
  t.after(() => page.context().close())
  await installPortalMotionFixtures(page.context(), { baseUrl: run.baseUrl, guest: true })
  await page.addInitScript((theme) => {
    localStorage.setItem('lxq-portal-appearance:v1', JSON.stringify({ theme, appearance: 'light' }))
  }, theme)
  await page.route('https://fonts.googleapis.com/**', (route) => route.fulfill({ body: '', contentType: 'text/css' }))
  await page.route((url) => url.pathname.startsWith('/statics/photo-stack-'), (route) => {
    const index = Number(new URL(route.request().url()).pathname.match(/(\d+)\.svg$/)[1])
    return route.fulfill({
      contentType: 'image/svg+xml',
      body: `<svg xmlns="http://www.w3.org/2000/svg" width="400" height="400">
        <rect width="400" height="400" fill="hsl(${40 * index}, 30%, 46%)"/>
      </svg>`,
    })
  })
  await page.route('**/screen-api/forum/browse/posts/91', (route) => route.fulfill({ json: { code: 200, data: post } }))
  await page.route((url) => url.pathname === '/screen-api/forum/browse/posts/91/comments', (route) =>
    route.fulfill({ json: { code: 200, data: { records: comments, total: comments.length, hasMore: false } } }))
  await page.goto(`${run.baseUrl}/forum/91`, { waitUntil: 'commit' })
  await page.getByRole('heading', { name: post.title }).waitFor({ timeout: 45000 })
  const grid = page.locator('.post-detail__reading .media-grid')
  const group = grid.getByRole('group', { name: title(1) })
  await group.waitFor()
  return { page, grid, stage: grid.locator('.media-grid__stage') }
}

async function dragMouse(page, stage, dx, dy, duringDrag) {
  await stage.scrollIntoViewIfNeeded()
  const { x, y, width, height } = await stage.boundingBox()
  const origin = { x: x + width / 2, y: y + height / 2 }
  await page.mouse.move(origin.x, origin.y)
  await page.mouse.down()
  await page.mouse.move(origin.x + dx, origin.y + dy, { steps: 5 })
  await duringDrag?.()
  await page.mouse.up()
}

async function dragTouch(page, stage, dx, dy) {
  await stage.scrollIntoViewIfNeeded()
  const { x, y, width, height } = await stage.boundingBox()
  const origin = { x: Math.round(x + width / 2), y: Math.round(y + height / 2) }
  const session = await page.context().newCDPSession(page)
  try {
    await session.send('Input.dispatchTouchEvent', { type: 'touchStart', touchPoints: [origin] })
    for (let step = 1; step <= 12; step++) {
      await session.send('Input.dispatchTouchEvent', {
        type: 'touchMove',
        touchPoints: [{ x: origin.x + dx * step / 12, y: origin.y + dy * step / 12 }],
      })
    }
    await session.send('Input.dispatchTouchEvent', { type: 'touchEnd', touchPoints: [] })
  } finally {
    await session.detach()
  }
}

async function assertIndex(stage, index) {
  assert.equal(await stage.getAttribute('aria-label'), title(index))
  assert.equal(await stage.getByRole('button', { name: `预览叠图照片 ${index}` }).count(), 1)
}

async function assertPreview(page, index) {
  const dialog = page.getByRole('dialog', { name: '图片预览' })
  await dialog.waitFor()
  assert.equal(await dialog.getByRole('img').getAttribute('src'), photoPath(index))
  await page.keyboard.press('Escape')
  await dialog.waitFor({ state: 'hidden' })
}

test('the desktop drag has a 40px threshold, yields to vertical intent and preserves attachment order', async (t) => {
  const { page, grid, stage } = await openPost(t)
  const requests = []
  page.on('request', (request) => {
    if (new URL(request.url()).pathname.startsWith('/screen-api/')) requests.push(request.url())
  })

  assert.equal(await grid.locator('[data-image-reveal]').count(), 1)
  assert.equal(await stage.locator('.media-grid__stack i').count(), 2)
  await dragMouse(page, stage, -39, 0)
  await assertIndex(stage, 1)
  await dragMouse(page, stage, -50, -75)
  await assertIndex(stage, 1)
  await dragMouse(page, stage, -40, 0, async () => {
    assert.match(await stage.getAttribute('class'), /is-dragging/)
    const frame = stage.locator('.media-grid__frame .media-grid__image')
    assert.equal(await frame.evaluate((element) => getComputedStyle(element).translate), '-24px')
    assert.equal(await frame.evaluate((element) => getComputedStyle(element).transitionProperty), 'none')
  })
  await assertIndex(stage, 2)
  assert.equal(await page.getByRole('dialog').count(), 0)
  await stage.getByRole('button').click()
  await assertPreview(page, 2)
  await dragMouse(page, stage, 55, 0)
  await assertIndex(stage, 1)
  assert.deepEqual(requests, [])
})

test('the stack is keyboard operable and keeps focus, attachment index and expansion state', async (t) => {
  const { page, grid, stage } = await openPost(t)
  await stage.focus()
  assert.equal(await stage.evaluate(element => document.activeElement === element &&
    getComputedStyle(element).outlineStyle !== 'none'), true)
  await stage.press('ArrowRight')
  await assertIndex(stage, 2)
  await stage.press('End')
  await assertIndex(stage, 8)
  await stage.press('ArrowRight')
  await assertIndex(stage, 8)
  await stage.press('Enter')
  await assertPreview(page, 8)
  assert.equal(await stage.evaluate(element => document.activeElement === element), true)
  await stage.press('ArrowLeft')
  await assertIndex(stage, 7)
  await stage.press('Home')
  await assertIndex(stage, 1)
  await stage.press('ArrowRight')

  const toggle = grid.locator('.media-grid__more')
  const controlledId = await toggle.getAttribute('aria-controls')
  assert.equal(await toggle.getAttribute('aria-expanded'), 'false')
  assert.equal(await toggle.innerText(), '+7')
  await toggle.press('Enter')
  assert.equal(await toggle.getAttribute('aria-expanded'), 'true')
  assert.equal(await grid.locator('.media-grid__images').getAttribute('id'), controlledId)
  assert.deepEqual(await grid.getByRole('button', { name: /预览叠图照片/ }).evaluateAll((buttons) =>
    buttons.map((button) => button.getAttribute('aria-label'))), pictures.map((picture) => '预览' + picture.name))
  await grid.getByRole('button', { name: '预览叠图照片 5' }).click()
  await assertPreview(page, 5)
  await toggle.press('Enter')
  assert.equal(await toggle.getAttribute('aria-expanded'), 'false')
  assert.equal(await stage.getAttribute('id'), controlledId)
  assert.equal(await grid.locator('[data-image-reveal]').count(), 1)
  await assertIndex(stage, 2)
})

test('390px tech touch swipes preserve scrolling and skip slide motion when reduced', async (t) => {
  const { page, grid, stage } = await openPost(t, { mobile: true, reducedMotion: 'reduce', theme: 'tech' })
  const toggle = grid.locator('.media-grid__more')
  await toggle.tap()
  await grid.locator('.media-grid__images').waitFor()
  assert.equal(await grid.getByRole('button', { name: /预览叠图照片/ }).count(), 8)
  assert.equal(await page.evaluate(() => document.documentElement.scrollWidth), 390)
  await toggle.tap()
  await stage.waitFor()

  await stage.scrollIntoViewIfNeeded()
  const startY = await page.evaluate(() => scrollY)
  await dragTouch(page, stage, -22, -140)
  await page.waitForFunction((before) => scrollY > before, startY)
  await assertIndex(stage, 1)
  assert.equal(await page.getByRole('dialog').count(), 0)

  await dragTouch(page, stage, -90, 0)
  await assertIndex(stage, 2)
  const photo = stage.locator('.media-grid__frame .media-grid__image')
  assert.equal(await photo.evaluate((element) => getComputedStyle(element).translate), 'none')
  const animations = await photo.evaluate((element) => element.getAnimations().map((animation) => ({
    property: animation.transitionProperty, duration: animation.effect.getTiming().duration,
  })))
  assert.ok(animations.every(({ property, duration }) => property === 'scrollbar-color' && duration <= 0.01),
    JSON.stringify(animations))
  assert.deepEqual(await stage.locator('.media-grid__stack i').evaluateAll((papers) =>
    papers.map((paper) => new DOMMatrix(getComputedStyle(paper).transform).b)), [0, 0])
  assert.equal(await page.evaluate(() => document.documentElement.scrollWidth), 390)
})
