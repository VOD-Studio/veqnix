import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { resizeViewport, startBrowserTestServer } from './browser-test-server.mjs'

const mobile = { width: 390, height: 844 }
const headings = ['沿岸概况', '现场观察', '整理方法']
const paragraph = '按观察时段记录沿岸现场的访谈、布置、天气、路径、人员与交通。'
const article = headings.map((title, index) =>
  `${index === 1 ? '###' : '##'} ${title}\n\n${Array(9).fill(paragraph).join('\n\n')}`
).join('\n\n')
const post = { postId: 91, title: '一份沿岸记录', userId: 7, nickName: '测试访客', commentCount: 0, attachments: [] }

let run
before(async () => { run = await startBrowserTestServer('mobile-toc') })
after(async () => {
  await run?.browser.close()
  await run?.server.close()
})

async function openArticle(t, { theme = 'ink', appearance = 'light', reducedMotion = 'no-preference', content = article } = {}) {
  const page = await run.browser.newPage({ viewport: mobile, isMobile: true, hasTouch: true, reducedMotion })
  t.after(() => page.close())
  await page.addInitScript((storedAppearance) => {
    localStorage.setItem('lxq-portal-appearance:v1', JSON.stringify(storedAppearance))
    window.tocJump = null
    const scroll = Element.prototype.scrollIntoView
    Element.prototype.scrollIntoView = function (options) {
      if (this.matches('.post-detail__reading :is(h2, h3)')) window.tocJump = options
      return scroll.call(this, options)
    }
  }, { theme, appearance })
  await page.routeWebSocket('**/ws/**', () => {})
  await page.route('https://fonts.googleapis.com/**', (route) => route.fulfill({ contentType: 'text/css', body: '' }))
  await page.route(/\/(?:screen-api|dev-api)\//, (route) => {
    const { pathname } = new URL(route.request().url())
    const data = pathname.endsWith('/browse/posts/91') ? { ...post, content }
      : pathname.endsWith('/browse/posts/91/comments') ? { records: [], total: 0, hasMore: false } : []
    return route.fulfill({ json: { code: 200, data } })
  })
  await page.goto(`${run.baseUrl}/forum/91`, { waitUntil: 'commit' })
  await page.getByRole('heading', { name: post.title, exact: true }).waitFor({ timeout: 45_000 })
  await page.locator('#lxq-boot').waitFor({ state: 'detached' })
  const toggle = page.getByRole('button', { name: '打开目录' })
  const sheet = page.getByRole('dialog', { name: '文章目录' })
  return { page, toggle, sheet }
}

async function waitForFocus(locator) {
  await locator.page().waitForFunction((element) => document.activeElement === element, await locator.elementHandle())
}

test('a short article and long prose without headings have no floating directory', async (t) => {
  for (const content of ['## 简短\n\n只有一段正文。', Array(25).fill(paragraph).join('\n\n')]) {
    const { page, toggle } = await openArticle(t, { content })
    await page.evaluate(() => new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve))))
    assert.equal(await toggle.count(), 0)
  }
})

for (const [theme, appearance, duration, lift] of [['ink', 'light', 380, 16], ['ink', 'dark', 380, 16], ['tech', 'light', 300, 10]]) {
  test(`${theme} ${appearance} mobile directory opens above the dock and restores focus on dismissal`, async (t) => {
    const { page, toggle, sheet } = await openArticle(t, { theme, appearance })
    await toggle.waitFor()
    const dock = page.getByRole('navigation', { name: '手机快捷导航' })
    const buttonBox = await toggle.boundingBox()
    const dockBox = await dock.boundingBox()
    assert.equal(buttonBox.width, 44)
    assert.equal(buttonBox.height, 44)
    const contentWidth = await page.evaluate(() => document.documentElement.clientWidth)
    assert.equal(contentWidth - buttonBox.x - buttonBox.width, 16)
    assert.ok(buttonBox.y + buttonBox.height + 3 < dockBox.y, JSON.stringify({ buttonBox, dockBox }))
    assert.equal(await toggle.getAttribute('aria-expanded'), 'false')

    await toggle.press('Enter')
    await sheet.waitFor()
    assert.equal(await sheet.getAttribute('id'), await page.locator('.article-rail__toggle').getAttribute('aria-controls'))
    assert.equal(await page.locator('.article-rail__toggle').getAttribute('aria-expanded'), 'true')
    assert.deepEqual(await sheet.getByRole('link').allTextContents(), headings)
    const panel = sheet.locator('.app-modal__sheet')
    const panelBox = await panel.boundingBox()
    assert.ok(panelBox.height <= mobile.height * .7 + 1)
    assert.equal(panelBox.width, contentWidth)
    const motionStyle = await panel.evaluate((element) => {
      const style = getComputedStyle(element)
      return [parseFloat(style.transitionDuration) * 1000, style.getPropertyValue('--modal-rise').trim()]
    })
    assert.deepEqual(motionStyle, [duration, `${lift}px`])

    await toggledBy('button')
    await toggledBy('Escape')
    await toggledBy('backdrop')
    assert.equal(await page.evaluate(() => Math.max(document.body.scrollWidth, document.documentElement.scrollWidth)), mobile.width)
    t.diagnostic(`390×844 button ${JSON.stringify(buttonBox)}, dock top ${dockBox.y}, sheet ${panelBox.height}px high`)

    async function toggledBy(action) {
      if (!await sheet.isVisible()) {
        // 触屏只在 Tab 导航后显示焦点框
        if (action === 'Escape') await page.keyboard.press('Tab')
        await toggle.press('Enter')
        await sheet.waitFor()
      }
      if (action === 'button') await sheet.getByRole('button', { name: '关闭' }).click()
      else if (action === 'Escape') await page.keyboard.press('Escape')
      else await page.mouse.click(8, 50)
      await sheet.waitFor({ state: 'hidden' })
      await waitForFocus(toggle)
      assert.equal(await toggle.getAttribute('aria-expanded'), 'false')
      if (action === 'Escape') {
        const ring = await toggle.evaluate((element) => getComputedStyle(element).outlineStyle)
        assert.equal(ring, 'solid')
      }
    }
  })
}

test('the active heading follows scroll, a jump focuses the heading, and resize switches to the desktop rail', async (t) => {
  const { page, toggle, sheet } = await openArticle(t, { theme: 'tech', reducedMotion: 'reduce' })
  const reading = page.locator('.post-detail__reading')
  const second = reading.getByRole('heading', { name: headings[1], exact: true })
  await second.evaluate((element) => window.scrollTo({
    top: element.getBoundingClientRect().top + scrollY - 100, behavior: 'instant',
  }))
  await toggle.press('Enter')
  await sheet.waitFor()
  assert.equal(await sheet.getByRole('link', { name: headings[1] }).getAttribute('aria-current'), 'location')
  const panel = sheet.locator('.app-modal__sheet')
  assert.equal(await panel.evaluate((element) => getComputedStyle(element).translate), 'none')
  assert.equal(await panel.evaluate((element) => getComputedStyle(element).transitionProperty), 'opacity')
  const last = reading.getByRole('heading', { name: headings[2], exact: true })
  await sheet.getByRole('link', { name: headings[2] }).press('Enter')
  await sheet.waitFor({ state: 'hidden' })
  await waitForFocus(last)
  assert.deepEqual(await page.evaluate(() => window.tocJump), { block: 'start', behavior: 'instant' })
  const [headingTop, margin] = await last.evaluate((element) => [
    element.getBoundingClientRect().top, Number.parseFloat(getComputedStyle(element).scrollMarginTop),
  ])
  assert.ok(Math.abs(headingTop - margin) <= 1, JSON.stringify({ headingTop, margin }))

  // Resize while the modal is open and check that resizing back does not reopen it.
  await toggle.press('Enter')
  await sheet.waitFor()
  const rail = page.getByRole('complementary', { name: '文章阅读轨' })
  for (const width of [1100, 1440]) {
    await resizeViewport(page, { width, height: 900 })
    await rail.waitFor()
    assert.equal(await toggle.count(), 0)
    assert.equal(await sheet.count(), 0)
    assert.equal(await rail.getByRole('link', { name: headings[2] }).getAttribute('aria-current'), 'location')
  }
  await page.setViewportSize({ width: 1099, height: 900 })
  await toggle.waitFor()
  assert.equal(await toggle.getAttribute('aria-expanded'), 'false')
  assert.equal(await rail.count(), 0)
})
