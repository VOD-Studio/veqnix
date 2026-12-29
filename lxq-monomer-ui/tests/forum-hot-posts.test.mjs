import assert from 'node:assert/strict'
import { test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'

test('forum heat ranking loads independently and keeps ordinary results when returning from detail', async (t) => {
  const { server, baseUrl, browser } = await startBrowserTestServer('forum-hot-posts')
  t.after(async () => {
    await browser.close()
    await server.close()
  })

  const page = await browser.newPage({ reducedMotion: 'reduce' })
  await page.addInitScript(() => localStorage.setItem('lxq-portal-appearance:v2', JSON.stringify({ theme: 'porcelain', appearance: 'system' })))
  const post = {
    postId: 91,
    title: '讨论最多的帖子',
    content: '从热帖进入的正文',
    commentCount: 24,
    userId: 7,
    nickName: '测试访客',
    createTime: '2026-11-23T12:00:00',
    attachments: [{ kind: 'image', url: 'http://localhost:9299/statics/topic-cover.webp' }],
  }
  const ranking = Array.from({ length: 10 }, (_, index) => index === 0 ? post : ({
    postId: index,
    title: `热帖 ${index + 1}`,
    commentCount: 24 - index,
  }))
  const listCalls = []
  let rankingCalls = 0
  let failRanking = true
  await page.route('https://fonts.googleapis.com/**', (route) => route.abort())
  await page.route('**/file/thumb/topic-cover.webp*', (route) => route.fulfill({
    contentType: 'image/svg+xml',
    body: '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1 1"><rect width="1" height="1"/></svg>',
  }))
  await page.route('**/screen-api/forum/browse/**', (route) => {
    const { pathname, searchParams } = new URL(route.request().url())
    let data
    if (pathname.endsWith('/hot-posts')) {
      rankingCalls++
      if (failRanking) return route.fulfill({ status: 503, json: { code: 503 } })
      assert.equal(searchParams.size, 0)
      data = ranking
    } else if (pathname.endsWith('/posts')) {
      const pageNum = Number(searchParams.get('pageNum'))
      const keyword = searchParams.get('kw')
      listCalls.push({ pageNum, keyword })
      data = {
        records: [{ postId: 200 + pageNum, title: `${keyword}结果 ${pageNum}`, commentCount: 0 }],
        hasMore: pageNum === 1,
      }
    } else if (pathname.endsWith('/comments')) {
      data = { records: [], total: 0, hasMore: false }
    } else {
      data = post
    }
    return route.fulfill({ json: { code: 200, data } })
  })

  await page.goto(`${baseUrl}/forum?kw=正文`)
  const list = page.getByRole('region', { name: '帖子列表' })
  await list.getByRole('link', { name: '正文结果 1' }).waitFor()
  await page.getByText('热帖暂时无法加载。').waitFor()
  failRanking = false
  await page.getByRole('button', { name: '重试热帖' }).click()
  const readPost = page.getByRole('link', { name: '阅读帖子' })
  await readPost.waitFor()
  assert.equal(await page.locator('img[src="/screen-api/file/thumb/topic-cover.webp?size=l&v=2"]').count(), 1)
  assert.equal(await list.getByRole('link', { name: '讨论最多的帖子' }).count(), 0)
  const carousel = page.locator('#forum-hot-posts')
  const [rankingPosition, searchPosition] = await Promise.all([
    carousel.boundingBox(),
    list.locator('.forum-page__tools').boundingBox(),
  ])
  assert.ok(rankingPosition.y < searchPosition.y)
  assert.ok(Math.abs(rankingPosition.x - searchPosition.x) < 2,
    `Carousel at ${rankingPosition.x}px, list tools at ${searchPosition.x}px`)

  await carousel.locator('[data-active="true"]').press('ArrowLeft')
  await carousel.getByRole('heading', { name: '热帖 10' }).waitFor()
  await carousel.locator('[data-active="true"]').press('ArrowRight')
  await carousel.getByRole('heading', { name: '讨论最多的帖子' }).waitFor()

  const input = list.getByRole('searchbox', { name: '搜索帖子' })
  await input.fill('搜索')
  await input.press('Enter')
  await list.getByRole('link', { name: '搜索结果 1' }).waitFor()
  await list.getByRole('button', { name: '加载更多帖子' }).click()
  await list.getByRole('link', { name: '搜索结果 2' }).waitFor()
  assert.equal(rankingCalls, 2)
  assert.deepEqual(listCalls, [
    { pageNum: 1, keyword: '正文' },
    { pageNum: 1, keyword: '搜索' },
    { pageNum: 2, keyword: '搜索' },
  ])

  await readPost.click()
  await page.waitForURL((url) => url.pathname === '/forum/91')
  const origin = new URL(new URL(page.url()).searchParams.get('fromForum'), baseUrl)
  assert.equal(origin.pathname, '/forum')
  assert.equal(origin.searchParams.get('kw'), '搜索')
  await page.getByRole('heading', { name: '讨论最多的帖子' }).waitFor()
  await page.goBack()
  await list.getByRole('link', { name: '搜索结果 2' }).waitFor()
  assert.equal(await input.inputValue(), '搜索')
})

test('a new forum search cancels the previous list request', async (t) => {
  const { server, baseUrl, browser } = await startBrowserTestServer('forum-search-cancel')
  let releasePrevious
  const previousResponse = new Promise((resolve) => { releasePrevious = resolve })
  t.after(async () => {
    releasePrevious()
    await browser.close()
    await server.close()
  })

  const page = await browser.newPage({ reducedMotion: 'reduce' })
  const isPreviousSearch = (request) => new URL(request.url()).searchParams.get('kw') === '旧搜索'
  await page.route('https://fonts.googleapis.com/**', (route) => route.abort())
  await page.route('**/screen-api/**', async (route) => {
    const { pathname, searchParams } = new URL(route.request().url())
    if (pathname !== '/screen-api/forum/browse/posts') return route.fulfill({ json: { code: 200, data: [] } })
    if (isPreviousSearch(route.request())) await previousResponse
    const data = { records: [{ postId: 91, title: searchParams.get('kw') || '最新帖子' }] }
    await route.fulfill({ json: { code: 200, data } }).catch((error) => {
      if (!isPreviousSearch(route.request())) throw error
    })
  })

  await page.goto(`${baseUrl}/forum`)
  const list = page.getByRole('region', { name: '帖子列表' })
  await list.getByRole('link', { name: '最新帖子' }).waitFor()
  const input = list.getByRole('searchbox', { name: '搜索帖子' })
  await input.fill('旧搜索')
  await Promise.all([page.waitForRequest(isPreviousSearch), input.press('Enter')])
  const canceled = page.waitForEvent('requestfailed', { predicate: isPreviousSearch })
  await input.fill('新搜索')
  await input.press('Enter')

  assert.match((await canceled).failure().errorText, /ABORTED/)
  releasePrevious()
  await list.getByRole('link', { name: '新搜索' }).waitFor()
  assert.equal(await list.getByRole('link', { name: '旧搜索' }).count(), 0)
})
