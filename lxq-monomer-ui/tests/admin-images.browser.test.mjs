import assert from 'node:assert/strict'
import { test, before, after } from 'node:test'
import { resizeViewport, startBrowserTestServer } from './browser-test-server.mjs'
import { installAdminMotionFixtures } from './motion-regression-admin.mjs'

let runtime
before(async () => {
  runtime = await startBrowserTestServer('admin-images')
})
after(async () => {
  await runtime?.browser.close()
  await runtime?.server.close()
})

async function openPage(t) {
  const page = await runtime.browser.newPage()
  t.after(() => page.close())
  await installAdminMotionFixtures(page.context(), { extraSections: [{
    name: 'System', children: [
      { name: 'Notice', path: 'notice', component: 'system/notice/index', meta: { title: '公告管理' } },
      { name: 'Images', path: 'images', component: 'system/images/index', meta: { title: '图片资源管理' } }
    ]
  }, {
    name: 'Forum', children: [
      { name: 'AiOverview', path: 'ai-overview', component: 'ai/overview/index', meta: { title: 'AI 记录' } },
      { name: 'ForumPost', path: 'posts', component: 'forum/post/index', meta: { title: '帖子管理' } }
    ]
  }] })
  return page
}

test('后台图片管理展示分档占用和失败明细，扫描可暂停和继续，重建需确认', async t => {
  const page = await openPage(t)
  const actions = []
  const status = {
    running: false, paused: false, total: 107, completed: 80, missing: 19, failed: 1, absent: 7,
    originalBytes: 10485760, sBytes: 524288, mBytes: 1048576, lBytes: 2097152,
    errors: [{ path: '2026/broken.jpg', error: '无法解码' }], processed: 2, planned: 10
  }
  await page.route('**/dev-api/file/images/*', route => {
    const action = route.request().url().split('/').at(-1)
    if (action !== 'status') {
      actions.push([route.request().method(), action])
      status.paused = action === 'pause'
      status.running = ['scan', 'resume'].includes(action)
    }
    return route.fulfill({ json: { code: 200, data: status } })
  })
  await page.goto(runtime.baseUrl + '/admin/system/images')
  const main = page.locator('.app-main')
  await main.getByText('2026/broken.jpg').waitFor({ timeout: 15000 })
  const text = await main.innerText()
  for (const value of ['无法解码', '512 KB', '1 MB', '2 MB', '10 MB', '80', '19', '原图缺失', '95%', '90%', '80%']) assert.ok(text.includes(value), value)
  const click = name => main.getByRole('button', { name }).click()
  await click('扫描补齐')
  await click('暂停')
  await click('继续')
  status.running = false
  await click('刷新')
  await click('重试失败项')
  await click('全量重建')
  const confirm = page.locator('.el-message-box')
  await confirm.getByText('取消').click()
  assert.equal(actions.length, 4)
  await click('全量重建')
  await confirm.getByText('确认重建').click()
  await main.getByRole('button', { name: '扫描补齐', disabled: false }).waitFor()
  assert.deepEqual(actions, ['scan', 'pause', 'resume', 'retry', 'rebuild'].map(action => ['POST', action]))
  await resizeViewport(page, { width: 390, height: 760 })
  assert.ok(await main.evaluate(el => el.scrollWidth <= el.clientWidth + 1))
})

async function recordImageRequests(page) {
  const requests = []
  await page.route(url => /\b(?:thumb|statics)\//.test(url.pathname), route => {
    const url = new URL(route.request().url())
    requests.push(url.pathname + url.search)
    if (url.pathname.includes('broken')) return route.fulfill({ status: 404 })
    return route.fulfill({ contentType: 'image/svg+xml', body: '<svg xmlns="http://www.w3.org/2000/svg" width="40" height="40"/>' })
  })
  return requests
}

test('管理端帖子头像、详情、评论均只取对应缩略图，点击第 2 张时仅加载该原图', async t => {
  const page = await openPage(t)
  const requests = await recordImageRequests(page)
  const post = {
    postId: 1, userId: 25, title: '图集', avatar: 'http://127.0.0.1:9300/statics/user.jpg',
    attachments: [{ kind: 'image', url: '/statics/first.jpg' }, { kind: 'image', url: '/file/statics/second.jpg' }]
  }
  const comment = { commentId: 1, attachments: [{ kind: 'image', url: '/statics/broken.jpg' }] }
  await page.route('**/dev-api/forum/admin/posts**', route => {
    const path = new URL(route.request().url()).pathname
    const data = path.endsWith('/comments') ? { records: [comment] } : path.endsWith('/1') ? post : { records: [post], total: 1 }
    return route.fulfill({ json: { code: 200, data } })
  })
  await page.goto(runtime.baseUrl + '/admin/forum/posts')
  await page.getByRole('button', { name: '详情' }).click()
  await page.locator('.floor-images .el-image__error').waitFor()
  const originals = () => requests.filter(url => url.includes('/statics/'))
  assert.deepEqual(originals(), [])
  for (const expected of ['user.jpg?size=s', 'first.jpg?size=l', 'second.jpg?size=l', 'broken.jpg?size=m']) {
    assert.ok(requests.includes('/dev-api/file/thumb/' + expected + '&v=2'), requests.join(', '))
  }
  await page.locator('.detail-images img').nth(1).click()
  await page.locator('.el-image-viewer__img').waitFor()
  assert.deepEqual(originals(), ['/dev-api/file/statics/second.jpg'])
  await page.keyboard.press('ArrowLeft')
  await page.locator('.el-image-viewer__img[src$="/first.jpg"]').waitFor()
  assert.deepEqual(originals(), ['/dev-api/file/statics/second.jpg', '/dev-api/file/statics/first.jpg'])
})

test('公告视频封面使用压缩图，编辑时保留已有视频嵌入', async t => {
  const page = await openPage(t)
  await page.goto(runtime.baseUrl + '/admin/system/notice')
  const [preview, saved] = await page.evaluate(async () => {
    const { noticePreview, editorImages } = await import('/src/utils/adminRichText.js')
    const html = '<video poster="/statics/poster.png"></video><iframe class="ql-video" src="https://example.org/embed" allowfullscreen></iframe>'
    const editor = editorImages()
    return [noticePreview(html), editor.forSave(editor.forDisplay(html))]
  })
  assert.match(preview, /poster="\/dev-api\/file\/thumb\/poster.png/)
  assert.doesNotMatch(preview, /iframe/)
  assert.match(saved, /iframe class="ql-video" src="https:\/\/example.org\/embed"/)
  assert.match(saved, /poster="\/statics\/poster.png"/)
})

test('公告编辑时只加载预览，修改文字后提交原始地址', async t => {
  const page = await openPage(t)
  const requests = await recordImageRequests(page)
  const notice = {
    noticeId: 42, noticeTitle: '通知', noticeType: '1', status: '0',
    noticeContent: '<p>活动<img src="/statics/poster.png" srcset="/statics/large.png 1x"></p>'
  }
  await page.route('**/dev-api/system/notice/list**', route => route.fulfill({ json: { code: 200, rows: [notice], total: 1 } }))
  await page.route('**/dev-api/system/notice/42', route => route.fulfill({ json: { code: 200, data: notice } }))
  await page.goto(runtime.baseUrl + '/admin/system/notice')
  await page.locator('.el-table').getByRole('button', { name: '修改' }).click()
  const editor = page.locator('.ql-editor')
  await editor.locator('img').waitFor()
  await editor.press('Home')
  await editor.press('A')
  assert.deepEqual(requests, ['/dev-api/file/thumb/poster.png?size=l&v=2'])
  const submitted = page.waitForRequest(request => request.method() === 'PUT' && request.url().endsWith('/system/notice'))
  await page.locator('.el-dialog__footer').getByRole('button', { name: '确 定' }).click()
  const content = (await submitted).postDataJSON().noticeContent
  assert.match(content, /src="\/statics\/poster.png"/)
  assert.match(content, /a活动/i)
  assert.doesNotMatch(content, /\/thumb\//)
})

test('AI 审计附件和正文图片使用后台缩略图地址', async t => {
  const page = await openPage(t)
  const requests = await recordImageRequests(page)
  const history = [
    { id: 20, role: 'user', attachments: JSON.stringify([{ kind: 'image', url: '/statics/prompt.jpg' }]) },
    { id: 21, role: 'assistant', content: '![插图](/statics/kb/output.png)' }
  ]
  await page.route('**/dev-api/ai/overview/**', route => {
    const path = new URL(route.request().url()).pathname
    const data = path.endsWith('/messages/2') ? history : path.endsWith('/sessions/1') ? [{ id: 2, sessionName: '图片对话' }] : []
    return route.fulfill({ json: { code: 200, data, rows: [{ userId: 1, nickName: '测试用户' }], total: 1 } })
  })
  await page.goto(runtime.baseUrl + '/admin/forum/ai-overview')
  await page.getByRole('button', { name: /测试用户/ }).click()
  await page.getByText('图片对话').click()
  await page.waitForFunction(() => ['.strip-image img', '.markdown-body img'].every(selector =>
    document.querySelector(selector)?.naturalWidth > 0))
  assert.deepEqual(requests.sort(), ['/dev-api/file/thumb/kb/output.png?size=l&v=2', '/dev-api/file/thumb/prompt.jpg?size=m&v=2'])
})

test('站点歌单的本地封面也使用缩略图，外部封面保留上游缩放参数', async t => {
  const page = await openPage(t)
  const requests = await recordImageRequests(page)
  await page.route('**/dev-api/api/music/admin/playlists**', route => route.fulfill({ json: {
    code: 200, data: { records: [
      { id: 5, provider: 'netease', playlistId: '103', name: '本地封面', coverUrl: '/statics/cover.png' },
      { id: 6, provider: 'netease', playlistId: '104', name: '外部封面', coverUrl: 'https://example.test/statics/cover.png' }
    ], total: 2 }
  } }))
  await page.goto(runtime.baseUrl + '/admin/forum/music/playlist')
  await page.waitForFunction(() => [...document.querySelectorAll('.music-playlist-admin__cover img')]
    .filter(image => image.naturalWidth > 0).length === 2)
  assert.deepEqual(requests.sort(), ['/dev-api/file/thumb/cover.png?size=m&v=2', '/statics/cover.png?param=96y96'])
})
