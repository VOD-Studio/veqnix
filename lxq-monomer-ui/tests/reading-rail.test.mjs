import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'

const headings = ['沿岸概况', '实地记录', '现场观察', '整理方法', '小结']
const paragraph = '这是沿岸的阅读资料。记录按观察时段整理，描述现场路径、布置和采访。'
const content = headings.map((title, index) => `${index === 2 ? '###' : '##'} ${title}\n\n${Array(7).fill(paragraph).join('\n\n')}`).join('\n\n')
const post = { postId: 91, title: '一份很长的沿岸记录', content, userId: 7, nickName: '测试访客', commentCount: 20, attachments: [] }
const identity = {
  user: { userId: 8, userName: 'fixture', nickName: '评论测试账号', emailVerified: '1' },
  roles: [],
  permissions: [],
}

function makeComment(floor, body) {
  return { commentId: floor, floor, userId: 7, nickName: '测试访客', content: body, replies: [], attachments: [] }
}

let run
before(async () => { run = await startBrowserTestServer('reading-rail') })
after(async () => {
  await run?.browser.close()
  await run?.server.close()
})

function probeRail() {
  const pending = new Set()
  const stats = window.railFrames = { scheduled: 0, ran: 0, pending }
  const request = window.requestAnimationFrame.bind(window)
  const cancel = window.cancelAnimationFrame.bind(window)
  window.requestAnimationFrame = function (callback) {
    if (callback.name !== 'renderArticleRail') return request(callback)
    const token = request((time) => {
      stats.ran++
      pending.delete(token)
      callback(time)
    })
    pending.add(token)
    stats.scheduled++
    return token
  }
  window.cancelAnimationFrame = function (token) {
    pending.delete(token)
    cancel(token)
  }
}

async function fixture(t, {
  viewport = { width: 1440, height: 900 }, reducedMotion = 'no-preference', comments, authenticated = false, note,
} = {}) {
  const page = await run.browser.newPage({ viewport, reducedMotion })
  t.after(() => page.close())
  await page.addInitScript(probeRail)
  await page.route('https://fonts.googleapis.com/**', (route) => route.fulfill({ contentType: 'text/css', body: '' }))
  await page.routeWebSocket('**/ws/**', () => {})
  await page.route(/\/(?:screen-api|dev-api)\//, async (route) => {
    const { pathname, searchParams } = new URL(route.request().url())
    if (pathname.endsWith('/browse/posts/91/comments')) {
      const data = comments ? await comments(Number(searchParams.get('pageNum'))) : { records: [], total: 0, hasMore: false }
      return route.fulfill({ json: { code: 200, data } })
    }
    if (pathname.endsWith('/forum/posts/91/comments') && route.request().method() === 'POST') {
      const data = makeComment(21, route.request().postDataJSON().content)
      return route.fulfill({ json: { code: 200, data } })
    }
    const data = pathname.endsWith('/browse/posts/91') ? { ...post, content: note ?? content }
      : pathname.endsWith('/getInfo') ? identity : []
    return route.fulfill({ json: { code: 200, data } })
  })
  if (authenticated) {
    await page.context().addCookies([{ name: 'Admin-Token', value: 'rail-test', url: run.baseUrl }])
  }
  await page.goto(`${run.baseUrl}/forum/91`, { waitUntil: 'commit' })
  await page.getByRole('heading', { name: post.title, level: 1 }).waitFor({ timeout: 45_000 })
  await page.locator('#lxq-boot').waitFor({ state: 'detached' })
  return page
}

async function waitFrames(page, count = 5) {
  await page.evaluate((count) => new Promise((resolve) => {
    function next() {
      if (--count) requestAnimationFrame(next)
      else resolve()
    }
    requestAnimationFrame(next)
  }), count)
}

async function alignAtHeading(heading) {
  await heading.evaluate((element) => window.scrollTo({
    top: element.getBoundingClientRect().top + scrollY - 100, behavior: 'instant',
  }))
}

test('wide reading rail follows section headings, increases the percentage, and stops stepping at rest', async (t) => {
  const page = await fixture(t)
  const article = page.locator('.post-detail__reading')
  const rail = page.locator('.article-rail')
  const toc = rail.getByRole('navigation', { name: '文章目录' })
  await toc.waitFor()
  assert.deepEqual(await toc.getByRole('link').allTextContents(), headings)
  assert.equal(await article.getByRole('heading', { name: '现场观察', level: 3 }).count(), 1)
  const progress = rail.getByRole('progressbar', { name: '阅读进度' })
  const percentages = [Number(await progress.getAttribute('aria-valuenow'))]
  for (const title of headings.slice(1)) {
    const before = await page.evaluate(() => window.railFrames.ran)
    const heading = article.getByRole('heading', { name: title, exact: true })
    await alignAtHeading(heading)
    await page.waitForFunction((before) => window.railFrames.ran > before && window.railFrames.pending.size === 0, before)
    assert.equal(await toc.getByRole('link', { name: title, exact: true }).getAttribute('aria-current'), 'location')
    percentages.push(Number(await progress.getAttribute('aria-valuenow')))
  }
  assert.ok(percentages.every((value, index) => value >= 0 && value <= 100 && (index === 0 || value >= percentages[index - 1])),
    JSON.stringify(percentages))
  assert.ok(new Set(percentages).size >= 3, JSON.stringify(percentages))
  const frames = await page.evaluate(() => window.railFrames.ran)
  await waitFrames(page, 12)
  assert.deepEqual(await page.evaluate(() => [window.railFrames.ran, window.railFrames.pending.size]), [frames, 0])
  const body = await article.boundingBox()
  const side = await rail.boundingBox()
  assert.ok(side.x >= body.x + body.width - 1, JSON.stringify({ body, side }))
  t.diagnostic(`Observed reading progression ${percentages.join('%, ')}%; 0 pending at rest`)
})

test('reading rail is absent at 1024px and reduced-motion updates directly when shown at 1440px', async (t) => {
  const page = await fixture(t, { viewport: { width: 1024, height: 768 }, reducedMotion: 'reduce' })
  const rail = page.locator('.article-rail')
  await waitFrames(page)
  assert.equal(await rail.isVisible(), false)

  await page.setViewportSize({ width: 1440, height: 900 })
  const toc = rail.getByRole('navigation', { name: '文章目录' })
  await toc.waitFor()
  const progress = rail.getByRole('progressbar', { name: '阅读进度' })
  const before = Number(await progress.getAttribute('aria-valuenow'))
  const heading = page.locator('.post-detail__reading').getByRole('heading', { name: '整理方法' })
  await alignAtHeading(heading)
  await waitFrames(page, 3)
  assert.equal(await toc.getByRole('link', { name: '整理方法' }).getAttribute('aria-current'), 'location')
  assert.ok(Number(await progress.getAttribute('aria-valuenow')) > before + 25)
  const frames = await page.evaluate(() => window.railFrames.ran)
  await waitFrames(page, 10)
  assert.deepEqual(await page.evaluate(() => [window.railFrames.ran, window.railFrames.pending.size]), [frames, 0])
})

test('older comments insert ahead of existing floors without moving the reader’s anchor', async (t) => {
  const pages = []
  let unblock
  const older = new Promise((resolve) => { unblock = resolve })
  const page = await fixture(t, {
    note: '作者的纯文本正文',
    async comments(pageNum) {
      pages.push(pageNum)
      if (pageNum === 2) await older
      const records = Array.from({ length: 10 }, (_, i) => makeComment((pageNum === 1 ? 11 : 1) + i, paragraph.repeat(22)))
      return { records, total: 20, hasMore: pageNum === 1 }
    },
  })
  try {
    const floor = page.locator('.floor[data-comment-id="20"]')
    const more = page.getByRole('button', { name: '加载更多评论' })
    await more.scrollIntoViewIfNeeded()
    const top = await floor.evaluate((element) => element.getBoundingClientRect().top)
    await more.click()
    unblock()
    await page.locator('.floor[data-comment-id="1"]').waitFor({ state: 'attached' })
    await waitFrames(page)
    const restored = await floor.evaluate((element) => element.getBoundingClientRect().top)
    assert.ok(Math.abs(restored - top) <= 2, `floor top changed from ${top} to ${restored}`)
    const order = await page.locator('.floor').evaluateAll((elements) => elements.map((element) => Number(element.dataset.commentId)))
    assert.deepEqual(order, Array.from({ length: 20 }, (_, index) => index + 1))
    assert.deepEqual(pages, [1, 2])
    assert.equal(await page.locator('[data-comment-enter]').count(), 0)
  } finally {
    unblock()
  }
})

test('newly posted comments fade in for 200ms without animating existing floors', async (t) => {
  const page = await fixture(t, {
    authenticated: true,
    note: '作者的纯文本正文',
    comments: () => ({ records: [makeComment(1, '旧楼层')], total: 1, hasMore: false }),
  })
  await page.getByText('旧楼层', { exact: true }).waitFor()
  assert.equal(await page.locator('[data-comment-enter]').count(), 0)
  await page.getByRole('textbox', { name: '评论内容' }).fill('新的讨论记录')
  await page.getByRole('button', { name: '评论', exact: true }).click()
  const sample = await page.waitForFunction(() => {
    const entering = [...document.querySelectorAll('[data-comment-enter]')]
    const newest = entering.find((element) => element.textContent.includes('新的讨论记录'))
    if (!newest) return false
    return { animatedCount: entering.length, times: newest.getAnimations().map((animation) => animation.effect.getTiming().duration) }
  })
  const { animatedCount, times } = await sample.jsonValue()
  assert.ok(animatedCount <= 3)
  assert.ok(times.includes(200), JSON.stringify(times))
  assert.equal(await page.getByText('新的讨论记录', { exact: true }).count(), 1)
})
