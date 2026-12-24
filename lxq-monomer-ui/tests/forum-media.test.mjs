import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'

const photoPath = (id) => `/statics/forum-motion-photo-${id}.png`
const pictures = Array.from({ length: 8 }, (_, index) => ({
  kind: 'image', name: `展览照片 ${index + 1}`, url: photoPath(index + 1),
}))
const post = { postId: 91, title: '展览现场照片', content: '组图记录', userId: 7, nickName: '测试访客', attachments: pictures }
const longBody = Array(38).fill('为了让首张图片位于折叠线以下，这是正文里的一行记录。').join('\n')
const image = '<svg xmlns="http://www.w3.org/2000/svg" width="960" height="320"><rect width="960" height="320" fill="teal"/></svg>'

let run
before(async () => { run = await startBrowserTestServer('forum-media') })
after(async () => {
  await run?.browser.close()
  await run?.server.close()
})

async function fixture(t, { theme = 'ink', appearance = 'system', path = '/forum', detail = post,
  reducedMotion = 'no-preference', beforePhoto } = {}) {
  const page = await run.browser.newPage({ viewport: { width: 1440, height: 900 }, reducedMotion })
  const requested = []
  t.after(() => page.close())
  await page.addInitScript((preferences) => {
    localStorage.setItem('lxq-portal-appearance:v1', JSON.stringify(preferences))
    window.imageLayoutShifts = []
    new PerformanceObserver((records) => window.imageLayoutShifts.push(...records.getEntries())).observe({ type: 'layout-shift' })
  }, { theme, appearance })
  await page.route('https://fonts.googleapis.com/**', (route) => route.fulfill({ contentType: 'text/css', body: '' }))
  await page.route((url) => url.pathname.includes('/forum-motion-photo-'), async (route) => {
    const pathname = new URL(route.request().url()).pathname
    requested.push(pathname + new URL(route.request().url()).search)
    await beforePhoto?.(pathname)
    await route.fulfill({ contentType: 'image/svg+xml', body: image })
  })
  await page.route(/\/(?:screen-api|dev-api)\//, (route) => {
    const { pathname } = new URL(route.request().url())
    if (pathname.includes('/forum-motion-photo-')) return route.fallback()
    const data = pathname.endsWith('/browse/posts') ? { records: [post], hasMore: false }
      : pathname.endsWith('/browse/posts/91') ? detail
        : pathname.endsWith('/comments') ? { records: [], total: 0, hasMore: false } : []
    return route.fulfill({ json: { code: 200, data } })
  })
  await page.goto(`${run.baseUrl}${path}`, { waitUntil: 'commit' })
  await page.getByRole('heading', { name: post.title }).waitFor({ timeout: 45_000 })
  await page.locator('#lxq-boot').waitFor({ state: 'detached' })
  return { page, requested }
}

async function angleOfStack(grid) {
  return grid.locator('.media-grid__stack i').evaluateAll((sheets) => sheets.map((sheet) => {
    const { a, b } = new DOMMatrix(getComputedStyle(sheet).transform)
    return Math.atan2(b, a) * 180 / Math.PI
  }))
}

test('the forum folds overflow into a photo stack and the expanded detail keeps all images in the keyboard lightbox', async (t) => {
  const { page, requested } = await fixture(t)
  const row = page.locator('[data-forum-post="91"]')
  const compact = row.locator('.media-grid')
  assert.equal(await compact.getByRole('button', { name: /预览展览照片/ }).count(), 3)
  const more = compact.getByRole('button', { name: '展开另外 5 张图片' })
  assert.equal(await more.innerText(), '+5')
  const angles = await angleOfStack(compact)
  assert.equal(angles.length, 2)
  assert.ok(angles.every((angle) => Math.abs(angle) > 1 && Math.abs(angle) <= 2.05), angles.join(', '))
  await compact.scrollIntoViewIfNeeded()
  await compact.locator('[data-image-state="loaded"]').first().waitFor()
  assert.ok(requested.includes('/screen-api/file/thumb/forum-motion-photo-1.png?size=m&v=2'), requested.join(', '))
  await more.press('Enter')
  assert.equal(await compact.getByRole('button', { name: /预览展览照片/ }).count(), 8)
  const less = compact.getByRole('button', { name: '收起多图' })
  assert.equal(await less.getAttribute('aria-expanded'), 'true')
  await less.click()
  assert.equal(await compact.getByRole('button', { name: /预览展览照片/ }).count(), 3)

  await row.getByRole('link', { name: /展览现场照片/ }).click()
  await page.waitForURL((url) => url.pathname === '/forum/91')
  const grid = page.locator('.post-detail .media-grid')
  await grid.waitFor()
  assert.equal(await grid.getByRole('button', { name: /预览展览照片/ }).count(), 1)
  await grid.getByRole('button', { name: '展开全部 8 张图片' }).click()
  const origin = grid.getByRole('button', { name: '预览展览照片 7' })
  assert.ok(requested.every(url => !url.includes('/statics/')))
  await origin.click()
  const lightbox = page.getByRole('dialog', { name: '图片预览' })
  await lightbox.waitFor()
  await lightbox.locator('img').evaluate(img => img.decode())
  assert.deepEqual(requested.filter(url => url.includes('/statics/')), [photoPath(7)])
  assert.equal(await lightbox.getByRole('img').getAttribute('src'), photoPath(7))
  await page.keyboard.press('ArrowRight')
  assert.equal(await lightbox.getByRole('img').getAttribute('src'), photoPath(8))
  assert.equal(await lightbox.getByRole('button', { name: '下一张' }).isDisabled(), true)
  await page.keyboard.press('ArrowLeft')
  assert.equal(await lightbox.getByRole('img').getAttribute('src'), photoPath(7))

  for (let press = 0; press < 8; press++) {
    await page.keyboard.press('Tab')
    assert.equal(await lightbox.evaluate((dialog) => dialog.contains(document.activeElement) || document.activeElement === document.body), true)
  }
  await page.keyboard.press('Escape')
  await lightbox.waitFor({ state: 'hidden' })
  assert.equal(await origin.evaluate((element) => document.activeElement === element), true)
})

test('tech uses the same expandable stack without rotating papers', async (t) => {
  const { page } = await fixture(t, { theme: 'tech' })
  const grid = page.locator('[data-forum-post="91"] .media-grid')
  assert.deepEqual(await angleOfStack(grid), [0, 0])
  await grid.getByRole('button', { name: '展开另外 5 张图片' }).click()
  assert.equal(await grid.getByRole('button', { name: /预览展览照片/ }).count(), 8)
})

for (const [appearance, surface, foreground] of [
  ['light', 'rgb(255, 255, 255)', 'rgb(22, 21, 29)'],
  ['dark', 'rgb(29, 28, 36)', 'rgb(243, 242, 248)'],
]) {
  test(`porcelain ${appearance} styles the body-level lightbox while preserving disabled and keyboard states`, async (t) => {
    const { page } = await fixture(t, { theme: 'porcelain', appearance, path: '/forum/91', reducedMotion: 'reduce' })
    const grid = page.locator('.post-detail .media-grid')
    await grid.getByRole('button', { name: '展开全部 8 张图片' }).click()
    const origin = grid.getByRole('button', { name: '预览展览照片 8' })
    await origin.press('Enter')
    const lightbox = page.getByRole('dialog', { name: '图片预览' })
    const close = lightbox.getByRole('button', { name: '关闭图片预览' })
    await close.waitFor()
    assert.deepEqual(await close.evaluate((node) => ({
      surface: getComputedStyle(node).backgroundColor,
      text: getComputedStyle(node).color,
      teleported: node.closest('dialog').parentElement === document.body,
    })), { surface, text: foreground, teleported: true })
    assert.equal(await lightbox.getByRole('button', { name: '下一张' }).isDisabled(), true)
    await page.keyboard.press('ArrowLeft')
    assert.equal(await lightbox.getByRole('img').getAttribute('src'), photoPath(7))
    assert.equal(await lightbox.getByRole('button', { name: '下一张' }).isDisabled(), false)
    await page.keyboard.press('Escape')
    await lightbox.waitFor({ state: 'hidden' })
    assert.equal(await origin.evaluate((node) => document.activeElement === node), true)
  })
}

for (const [theme, reducedMotion] of [['ink', 'no-preference'], ['tech', 'no-preference'], ['tech', 'reduce']]) {
  test(`${theme} ${reducedMotion} delays offscreen images and preserves layout when a slow photo appears`, async (t) => {
    let release
    const hold = new Promise((resolve) => { release = resolve })
    const { page, requested } = await fixture(t, {
      theme, reducedMotion, path: '/forum/91', detail: { ...post, content: longBody, attachments: pictures.slice(0, 1) },
      beforePhoto: () => hold,
    })
    try {
      const tile = page.locator('[data-image-reveal]')
      const placeholder = tile.locator('[data-image-placeholder]')
      await placeholder.waitFor()
      const idle = await tile.boundingBox()
      assert.ok(idle.y > 900, `offscreen placeholder top = ${idle.y}`)
      assert.equal(await tile.getAttribute('data-image-state'), 'idle')
      assert.equal(await tile.locator('[data-image-photo]').count(), 0)
      assert.deepEqual(requested, [])

      const fetch = page.waitForRequest((request) => request.url().endsWith('/screen-api/file/thumb/forum-motion-photo-1.png?size=l&v=2'))
      await tile.scrollIntoViewIfNeeded()
      await fetch
      await page.locator('[data-image-state="loading"]').waitFor()
      assert.equal(await placeholder.isVisible(), true)
      const loading = await tile.boundingBox()
      assert.equal(loading.height, idle.height)
      assert.equal(loading.width, idle.width)
      const placeholderMotion = await placeholder.evaluate((element) => element.getAnimations().map((animation) => ({
        duration: animation.effect.getTiming().duration,
        opacities: animation.effect.getKeyframes().map(({ opacity }) => Number(opacity)),
      })))
      if (reducedMotion === 'reduce') assert.deepEqual(placeholderMotion, [])
      else assert.deepEqual(placeholderMotion, [{ duration: 1800, opacities: [1, 0.55, 1] }])

      const layoutAt = await page.evaluate(() => performance.now())
      release()
      if (reducedMotion === 'no-preference') {
        const revealed = await page.waitForFunction((theme) => {
          const photo = document.querySelector(`[data-image-photo][data-reveal="${theme}"]`)
          const animation = photo?.getAnimations().find((animation) => animation.effect.getTiming().duration === 450)
          if (!animation) return false
          const style = getComputedStyle(photo)
          return { mask: style.maskImage, clip: style.clipPath, tiles: photo.parentElement.querySelectorAll('clipPath rect').length }
        }, theme)
        const motion = await revealed.jsonValue()
        if (theme === 'ink') assert.match(motion.mask, /^radial-gradient/)
        else {
          assert.match(motion.clip, /^url/)
          assert.equal(motion.tiles, 16)
        }
      }
      await page.locator('[data-image-state="loaded"]').waitFor()
      await placeholder.waitFor({ state: 'detached' })
      const decoded = await tile.locator('[data-image-photo]').evaluate((photo) => ({
        size: photo.naturalWidth, type: photo.dataset.reveal,
        animations: photo.getAnimations().map((animation) => ({
          name: animation.animationName || animation.transitionProperty,
          duration: animation.effect.getTiming().duration,
        })),
      }))
      assert.equal(decoded.size, 960)
      if (reducedMotion === 'reduce') {
        assert.equal(decoded.type, undefined)
        assert.ok(decoded.animations.every(({ name, duration }) => duration < 1 && ['opacity', 'scrollbar-color'].includes(name)),
          JSON.stringify(decoded.animations))
      }
      const loaded = await tile.boundingBox()
      assert.deepEqual(loaded, loading)
      assert.deepEqual(requested, ['/screen-api/file/thumb/forum-motion-photo-1.png?size=l&v=2'])
      assert.equal(await page.evaluate((from) => window.imageLayoutShifts.filter(({ startTime, hadRecentInput }) =>
        startTime >= from && !hadRecentInput).reduce((sum, record) => sum + record.value, 0), layoutAt), 0)
    } finally {
      release()
    }
  })
}
