import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'

const user = { userId: 501, userName: 'fixture', nickName: '测试账号', emailVerified: '1' }
const post = { postId: 91, title: '公共讨论帖子', content: '公共帖子正文', userId: 7, nickName: '测试访客', attachments: [] }
const room = { roomId: 44, roomNo: '有效房间', ownerId: 501, status: 'WAITING', boardSize: 15 }
const group = { groupId: 18, groupName: '抽屉验收群聊', memberCount: 2, myRole: 1, lastMessageContent: '欢迎' }
const people = [
  { userId: 501, nickName: '测试账号', role: 1, status: '0' },
  { userId: 701, nickName: '群友', role: 3, status: '0' },
]
const conversations = Array.from({ length: 5 }, (_, index) => ({
  conversationId: 91 + index, peerUserId: 701 + index, peerNickName: `好友 ${index + 1}`, peerUserName: `peer${index + 1}`,
}))
const menu = [{
  name: 'System', path: '/system', component: 'Layout', meta: { title: '系统管理' }, children: [
    { name: 'User', path: 'user', component: 'system/user/index', meta: { title: '用户管理' } },
  ],
}, {
  name: 'Forum', path: '/forum', component: 'Layout', meta: { title: '论坛管理' }, children: [
    { name: 'ForumPost', path: 'post', component: 'forum/post/index', meta: { title: '帖子管理' } },
  ],
}]

let run
before(async () => { run = await startBrowserTestServer('component-motion') })
after(async () => {
  await run?.browser.close()
  await run?.server.close()
})

async function fixture(t, { path = '/forum', phone = false, theme = 'ink', appearance, reducedMotion = 'no-preference',
  admin = false, permissions = admin ? ['*:*:*'] : [], groupRole = group.myRole, peerGroupRole = groupRole === 1 ? 3 : 1 } = {}) {
  const page = await run.browser.newPage({
    viewport: phone ? { width: 390, height: 844 } : { width: 1440, height: 900 },
    isMobile: phone, hasTouch: phone, reducedMotion,
  })
  const identity = { user, roles: admin ? ['admin'] : ['common'], permissions }
  const requests = { comments: [], posts: [], postEdits: [], applications: [], memberRemarks: [], extractConfirmations: [], groupUpdates: [] }
  let activity = { welcome: false, review: false, proactive: false, summaryTime: '', reminderTime: '', reminderText: '' }
  const bot = { botName: '小石', enabled: true, canEdit: true }
  const groupConversation = { ...group, myRole: groupRole, federation: { available: true, canManage: groupRole === 1 } }
  let memberRemark = '群友的备注'
  const myPost = { ...post, postId: 92, title: '自己发布的帖子', userId: user.userId, nickName: user.nickName }
  let connect
  const live = new Promise((resolve) => { connect = resolve })
  t.after(() => page.close())
  await page.addInitScript(({ theme, appearance }) => {
    localStorage.setItem('lxq-portal-appearance:v2', JSON.stringify({ theme, appearance: appearance || 'system' }))
    localStorage.setItem('im-desktop-notify-dismissed', '1')
    window.segmentMotion = []
    document.addEventListener('transitionrun', (event) => {
      if (event.target.matches('.app-segmented__indicator')) window.segmentMotion.push(event.propertyName)
    })
  }, { theme, appearance })
  await page.context().addCookies([{ url: run.baseUrl, name: 'Admin-Token', value: 'component-motion-fixture' }])
  await page.route('https://fonts.googleapis.com/**', (route) => route.fulfill({ contentType: 'text/css', body: '' }))
  await page.routeWebSocket('**/ws/chat', (socket) => {
    socket.send(JSON.stringify({ type: 'ready', data: { userId: user.userId } }))
    connect(socket)
  })
  await page.routeWebSocket('**/ws/game', () => {})
  await page.route(/\/(?:screen-api|dev-api)\//, async (route) => {
    const request = route.request()
    const { pathname } = new URL(request.url())
    const reply = (data) => route.fulfill({ json: { code: 200, data } })
    if (pathname === '/dev-api/system/user/getInfo') return route.fulfill({ json: { code: 200, ...identity } })
    if (pathname === '/dev-api/system/user/list') return route.fulfill({ json: { code: 200, rows: [], total: 0 } })
    if (pathname.endsWith('/getInfo')) return reply(identity)
    if (pathname.endsWith('/system/menu/getRouters')) return reply(menu)
    if (pathname.endsWith('/forum/admin/posts')) {
      return reply({ records: [{ ...post, delFlag: '0', content: '文'.repeat(2_000) }], total: 1 })
    }
    if (pathname.endsWith('/forum/admin/posts/91/edit')) {
      return reply({ ...post, delFlag: '0', content: '文'.repeat(29_999) })
    }
    if (pathname.endsWith('/forum/admin/posts/91') && request.method() === 'PUT') {
      requests.postEdits.push(request.postDataJSON())
      return reply(post)
    }
    if (pathname.endsWith('/forum/posts') && request.method() === 'POST') {
      const created = { ...myPost, ...request.postDataJSON() }
      requests.posts.push(created)
      return reply(created)
    }
    if (pathname.endsWith('/forum/posts/92') && request.method() === 'PUT') {
      const edited = { ...myPost, ...request.postDataJSON() }
      requests.postEdits.push(edited)
      return reply(edited)
    }
    if (/\/forum\/posts\/(91|92)\/comments$/.test(pathname) && request.method() === 'POST') {
      const comment = { commentId: 12, floor: 1, userId: user.userId, nickName: user.nickName, ...request.postDataJSON() }
      requests.comments.push(comment)
      return reply(comment)
    }
    if (pathname.endsWith('/forum/browse/posts')) return reply({ records: [post, ...requests.posts], hasMore: false })
    if (pathname.endsWith('/forum/posts/mine')) return reply({ records: [myPost], hasMore: false })
    if (pathname.endsWith('/forum/browse/posts/91')) return reply(post)
    if (pathname.endsWith('/forum/browse/posts/92')) return reply(requests.postEdits.at(-1) || requests.posts.at(-1) || myPost)
    if (pathname.endsWith('/api/game/rooms/44')) return reply(room)
    if (pathname.endsWith('/positions/enabled/41')) return route.fulfill({ json: {
      id: 41, name: '测试交互设计师', category: '设计', requirements: '需要交互项目经验',
    } })
    if (pathname.endsWith('/resume/api/candidates/mine') && request.method() === 'POST') {
      requests.applications.push(request.postData())
      return reply({ candidateId: 41, flowId: 'resume-fixture' })
    }
    if (pathname.endsWith('/resume/api/flow/slide-confirmation')) {
      return reply({
        flow: { status: requests.extractConfirmations.length ? 'RUNNING' : 'WAITING_HUMAN', currentNode: 'confirmExtract' },
        candidate: { name: '李华', phone: '13800138000', email: 'candidate@example.com' },
        extractConflicts: [
          { field: 'name', label: '姓名', formValue: '李华', extractedValue: '李小华' },
          { field: 'phone', label: '手机号', formValue: '13800138000', extractedValue: '13900139000' },
        ],
      })
    }
    if (pathname.endsWith('/resume/api/flow/slide-confirmation/extract/confirm')) {
      requests.extractConfirmations.push(request.postDataJSON())
      return reply(null)
    }
    if (pathname.endsWith('/resume/api/flow/slide-confirmation/events')) {
      return route.fulfill({ contentType: 'text/event-stream', body: ': ready\n\n' })
    }
    if (pathname.endsWith('/api/im/conversations')) return reply(conversations)
    if (pathname.endsWith('/api/im/groups/conversations')) return reply([groupConversation])
    if (pathname.endsWith('/api/im/groups/18/bot/personal')) {
      return reply({ preference: '请简明回答', sources: [{ kind: 'direct', id: 24, title: '测试好友' }] })
    }
    if (pathname.endsWith('/api/im/groups/18/bot/personal/query')) {
      assert.equal(request.method(), 'POST')
      assert.equal(request.postDataJSON().id, 24)
      return reply(['只有本人能看到的记录'])
    }
    if (pathname.endsWith('/api/im/groups/18/bot/activity')) {
      if (request.method() === 'PUT') activity = request.postDataJSON()
      return reply(activity)
    }
    if (pathname.endsWith('/api/im/groups/18/bot')) {
      if (request.method() === 'PUT') Object.assign(bot, request.postDataJSON())
      return reply(bot)
    }
    if (pathname.endsWith('/api/im/groups/18/members')) {
      return reply([{ ...people[0], role: Number(groupRole) }, { ...people[1], role: peerGroupRole }])
    }
    if (pathname.endsWith('/api/im/groups/18') && request.method() === 'PUT') {
      const patch = request.postDataJSON()
      requests.groupUpdates.push(patch)
      groupConversation.groupName = patch.name ?? groupConversation.groupName
      groupConversation.groupAvatar = patch.avatar ?? groupConversation.groupAvatar
      return reply(null)
    }
    if (pathname.endsWith('/api/im/users/701/profile')) {
      return reply({ ...people[1], userName: 'member701', remark: memberRemark })
    }
    if (pathname.endsWith('/api/im/users/701/remark') && request.method() === 'PUT') {
      const change = request.postDataJSON()
      requests.memberRemarks.push(change)
      memberRemark = change.remark
      return reply({ ...people[1], userName: 'member701', remark: memberRemark })
    }
    if (pathname.endsWith('/api/im/users/7/profile')) return reply({ userId: 7, userName: 'author7', nickName: '测试访客' })
    if (pathname.endsWith('/api/im/users/7/remark') && request.method() === 'PUT') {
      return reply({ userId: 7, userName: 'author7', nickName: '测试访客', ...request.postDataJSON() })
    }
    if (pathname.endsWith('/api/im/users')) return reply({ records: [], hasMore: false })
    if (pathname.endsWith('/comments') || pathname.endsWith('/messages')) return reply({ records: [], hasMore: false, total: 0 })
    return reply([])
  })
  await page.goto(`${run.baseUrl}${path}`, { waitUntil: 'commit' })
  await page.locator(path.startsWith('/admin') ? '.admin-editorial' : '.site-layout').waitFor({ timeout: 45_000 })
  await page.locator('#lxq-boot').waitFor({ state: 'detached' })
  return { page, live, requests }
}

async function assertFocus(locator) {
  await locator.page().waitForFunction((element) => document.activeElement === element, await locator.elementHandle())
}

async function waitFrames(page, count = 3) {
  await page.evaluate((count) => new Promise((resolve) => {
    function frame() {
      if (--count) requestAnimationFrame(frame)
      else resolve()
    }
    requestAnimationFrame(frame)
  }), count)
}

test('candidate information changes one choice at a time and slides the selected card after clicking', async (t) => {
  const { page, requests } = await fixture(t, { path: '/flow/slide-confirmation' })
  const dialog = page.getByRole('dialog', { name: '请确认你的信息' })
  const names = dialog.getByRole('radiogroup', { name: '姓名', exact: true })
  const phones = dialog.getByRole('radiogroup', { name: '手机号', exact: true })
  const proposal = names.getByText('李小华', { exact: true })
  await proposal.hover()
  assert.equal(await names.getByRole('radio', { name: /我填写的/ }).isChecked(), true)

  const group = await names.elementHandle()
  function waitForSelection(inTransit) {
    return page.waitForFunction(({ group, inTransit }) => {
      if (!group.hasAttribute('data-sliding-selected-visible')) return false
      const [previous, next] = group.querySelectorAll('.extract-confirm__option')
      const x = new DOMMatrixReadOnly(getComputedStyle(group, '::before').transform).m41
      return inTransit ? x > previous.offsetLeft + 2 && x < next.offsetLeft - 2 : Math.abs(x - next.offsetLeft) < 2
    }, { group, inTransit })
  }

  const moving = waitForSelection(true)
  await proposal.click()
  await moving
  await waitForSelection(false)
  assert.equal(await names.getByRole('radio', { name: /简历识别的/ }).isChecked(), true)
  assert.equal(await phones.getByRole('radio', { name: /我填写的/ }).isChecked(), true)

  await dialog.getByRole('button', { name: '确认无误，继续筛选' }).click()
  await dialog.waitFor({ state: 'hidden' })
  assert.deepEqual(requests.extractConfirmations, [{ name: '李小华', phone: '13800138000', email: 'candidate@example.com' }])
})

test('desktop post dialog traps keyboard focus, keeps its draft through a nested preview, and publishes through the normal form', async (t) => {
  const { page, requests } = await fixture(t)
  const publish = page.getByRole('button', { name: '发布新帖' })
  await publish.press('Enter')
  const dialog = page.getByRole('dialog', { name: '发布新帖' })
  await dialog.waitFor()
  assert.equal(await dialog.getAttribute('data-entrance'), 'settle')
  const close = dialog.getByRole('button', { name: '关闭', exact: true })
  await close.focus()
  const ring = await close.evaluate((element) => {
    const bounds = element.getBoundingClientRect()
    const dialogBounds = element.closest('.app-modal__sheet').getBoundingClientRect()
    const style = getComputedStyle(element)
    return {
      visible: style.outlineStyle !== 'none' && parseFloat(style.outlineWidth) > 0,
      space: Math.min(bounds.left - dialogBounds.left, dialogBounds.right - bounds.right,
        bounds.top - dialogBounds.top, dialogBounds.bottom - bounds.bottom),
    }
  })
  assert.ok(ring.visible && ring.space >= 4, JSON.stringify(ring))

  const title = dialog.getByRole('textbox', { name: '帖子标题' })
  const body = dialog.getByRole('textbox', { name: '帖子正文' })
  await page.keyboard.press('Tab')
  await assertFocus(title)
  await title.fill('从键盘发布')
  await body.fill('弹窗关闭后可再进入。')
  const png = await page.evaluate(() => {
    const canvas = document.createElement('canvas')
    canvas.width = canvas.height = 16
    canvas.getContext('2d').fillRect(0, 0, 16, 16)
    return canvas.toDataURL('image/png').split(',')[1]
  })
  await dialog.locator('input[type="file"][accept*="image/png"]').setInputFiles({
    name: '现场.png', mimeType: 'image/png', buffer: Buffer.from(png, 'base64'),
  })
  const preview = dialog.getByTitle('点击预览大图')
  await preview.press('Enter')
  const lightbox = page.getByRole('dialog', { name: '图片预览' })
  await lightbox.waitFor()
  await page.keyboard.press('Escape')
  await lightbox.waitFor({ state: 'hidden' })
  assert.equal(await dialog.isVisible(), true)
  assert.equal(await title.inputValue(), '从键盘发布')
  await assertFocus(preview)
  await page.keyboard.press('Escape')
  await dialog.waitFor({ state: 'hidden' })
  await assertFocus(publish)

  await publish.click()
  assert.equal(await title.inputValue(), '')
  await title.fill('发布回归帖子')
  await body.fill('已通过正常发帖入口。')
  await dialog.getByRole('button', { name: '发布', exact: true }).click()
  await dialog.waitFor({ state: 'hidden' })
  await page.getByRole('link', { name: /发布回归帖子/ }).waitFor()
  await page.getByRole('region', { name: '操作提示' }).getByText('帖子已发布').waitFor({ timeout: 3000 })
  assert.deepEqual(requests.posts.map(({ title, content }) => [title, content]), [['发布回归帖子', '已通过正常发帖入口。']])
  await assertFocus(publish)
})

test('发帖失败时在当前手机弹窗中央说明原因，保留输入并允许重试', async t => {
  const { page, requests } = await fixture(t, { phone: true, reducedMotion: 'reduce' })
  await page.route('**/forum/posts', route => route.fulfill({ json: { code: 500, msg: '发布失败，请稍后重试' } }), { times: 1 })
  await page.getByRole('button', { name: '发布新帖' }).click()
  const dialog = page.getByRole('dialog', { name: '发布新帖' })
  const title = dialog.getByRole('textbox', { name: '帖子标题' })
  const content = dialog.getByRole('textbox', { name: '帖子正文' })
  const submit = dialog.getByRole('button', { name: '发布', exact: true })
  await title.fill('暂存测试')
  await content.fill('这段文字需要保留')
  await submit.click()
  const notice = dialog.getByRole('region', { name: '操作提示' })
  await notice.getByText('发布失败，请稍后重试').waitFor({ timeout: 3500 })
  assert.equal(await title.inputValue(), '暂存测试')
  assert.equal(await content.inputValue(), '这段文字需要保留')
  await notice.getByRole('button', { name: '关闭提示' }).click()
  assert.equal(await dialog.isVisible(), true)
  await submit.click()
  await dialog.waitFor({ state: 'hidden' })
  assert.equal(requests.posts.length, 1)
  await page.getByRole('region', { name: '操作提示' }).getByText('帖子已发布').waitFor({ timeout: 3500 })
})

test('forum publishes and edits long posts and accepts 29,999 Chinese characters in a comment', async (t) => {
  const { page, requests } = await fixture(t, { reducedMotion: 'reduce' })
  const commentText = '长'.repeat(29_999)
  const bodyText = commentText + '😀'.repeat(170_001)
  await page.getByRole('button', { name: '发布新帖' }).click()
  const publishDialog = page.getByRole('dialog', { name: '发布新帖' })
  const body = publishDialog.getByRole('textbox', { name: '帖子正文' })
  const publish = publishDialog.getByRole('button', { name: '发布', exact: true })
  await publishDialog.getByRole('textbox', { name: '帖子标题' }).fill('论坛长文验收')
  await body.fill(bodyText + '限')
  await publishDialog.getByText('已超出上限', { exact: false }).waitFor()
  assert.equal(await publish.isDisabled(), true)
  assert.deepEqual(requests.posts, [])

  await body.fill(bodyText)
  await publishDialog.getByText('200,000 / 200,000 字', { exact: true }).waitFor()
  await publish.click()
  await publishDialog.waitFor({ state: 'hidden' })
  assert.equal(requests.posts[0].content, bodyText)

  await page.getByRole('link', { name: /论坛长文验收/ }).click()
  await page.getByRole('button', { name: '编辑', exact: true }).click()
  const editDialog = page.getByRole('dialog', { name: '编辑帖子' })
  const editBody = editDialog.getByRole('textbox', { name: '帖子正文' })
  assert.equal(await editBody.inputValue(), bodyText)
  const edited = '修' + bodyText.slice(1)
  await editBody.fill(edited)
  await editDialog.getByRole('button', { name: '保存', exact: true }).click()
  await editDialog.waitFor({ state: 'hidden' })
  assert.equal(requests.postEdits[0].content, edited)

  await page.getByRole('textbox', { name: '评论内容' }).fill(commentText)
  const sentComment = page.waitForResponse((response) => response.url().endsWith('/forum/posts/92/comments'))
  await page.getByRole('button', { name: '评论', exact: true }).click()
  await sentComment
  assert.equal(requests.comments[0].content, commentText)
})

test('forum admin edit loads the full post even without the separate detail permission', async (t) => {
  const { page, requests } = await fixture(t, {
    path: '/admin/forum/post', admin: true, permissions: ['forum:post:list', 'forum:post:edit']
  })
  await page.getByRole('button', { name: '修改', exact: true }).click()
  const dialog = page.getByRole('dialog', { name: '修改帖子 #91' })
  const body = dialog.getByPlaceholder('正文（可只发图/视频）')
  assert.equal(await body.inputValue(), '文'.repeat(29_999))
  await dialog.getByRole('button', { name: /保\s*存/ }).click()
  await dialog.waitFor({ state: 'hidden' })
  assert.equal(requests.postEdits[0].content, '文'.repeat(29_999))
})

test('mobile reduced-motion dialog fits the viewport, exposes no slide and restores the trigger on an outside tap', async (t) => {
  const { page } = await fixture(t, { phone: true, theme: 'tech', reducedMotion: 'reduce' })
  const trigger = page.getByRole('button', { name: '发布新帖' })
  await trigger.tap()
  const dialog = page.getByRole('dialog', { name: '发布新帖' })
  await dialog.waitFor()
  const transforms = await dialog.evaluate((element) => element.getAnimations({ subtree: true }).flatMap((animation) =>
    animation.effect.getKeyframes().flatMap(({ transform, translate }) => [transform, translate].filter(Boolean))))
  assert.ok(transforms.every((frame) => frame === 'none' || /^(?:0px )*0px$/.test(frame) || new DOMMatrix(frame).isIdentity),
    JSON.stringify(transforms))
  const { x, y, width, height } = await dialog.boundingBox()
  assert.ok(x >= 0 && y >= 0 && x + width <= 390 && y + height <= 844)
  await page.touchscreen.tap(2, 4)
  await dialog.waitFor({ state: 'hidden' })
  await assertFocus(trigger)
})

test('forum segmented control places the initial indicator without motion and preserves navigation by arrow, Home and End', async (t) => {
  const { page } = await fixture(t, { theme: 'tech' })
  const latest = page.getByRole('button', { name: '最新', exact: true })
  const mine = page.getByRole('button', { name: '我的', exact: true })
  await latest.waitFor()
  const indicator = page.locator('.app-segmented__indicator')
  await indicator.waitFor({ state: 'attached' })
  await waitFrames(page)
  assert.equal(await latest.getAttribute('aria-pressed'), 'true')
  assert.deepEqual(await page.evaluate(() => window.segmentMotion), [])
  await latest.press('ArrowRight')
  await page.waitForURL((url) => url.searchParams.get('scope') === 'mine')
  await page.getByRole('link', { name: /自己发布的帖子/ }).waitFor()
  assert.equal(await mine.getAttribute('aria-pressed'), 'true')
  await assertFocus(mine)
  await page.waitForFunction(() => window.segmentMotion.length > 0)
  await mine.press('Home')
  await page.waitForURL((url) => !url.searchParams.has('scope'))
  assert.equal(await latest.getAttribute('aria-pressed'), 'true')
  await latest.press('End')
  await page.waitForURL((url) => url.searchParams.get('scope') === 'mine')
  await mine.press('ArrowLeft')
  await page.waitForURL((url) => !url.searchParams.has('scope'))
  assert.equal(await latest.getAttribute('aria-pressed'), 'true')
})

test('forum profile stays open while editing, shows theme-specific success feedback, and returns focus on outside click', async (t) => {
  for (const theme of ['ink', 'tech']) {
    const { page } = await fixture(t, { theme })
    const author = page.getByRole('button', { name: '查看测试访客的资料' })
    const origin = await author.elementHandle()
    await author.click()
    const profile = page.getByRole('region', { name: '用户资料' })
    assert.match(await profile.getAttribute('data-side'), /^(left|right)$/)
    const remark = profile.getByPlaceholder('测试访客')
    await remark.click()
    assert.equal(await profile.isVisible(), true)
    await remark.fill('编辑后的备注')
    await remark.press('Enter')
    const toast = page.getByRole('region', { name: '操作提示' }).locator('[data-tone="success"]')
    await toast.getByText('好友备注已更新').waitFor()
    assert.equal(await toast.locator('.feedback-mark').isVisible(), true)
    assert.equal(await toast.locator('.feedback-clock').isVisible(), theme === 'tech')
    await page.mouse.click(4, 180)
    await profile.waitFor({ state: 'hidden' })
    await page.waitForFunction((element) => document.activeElement === element, origin)
  }
})

test('forum comments and the working game-room entry still load through their existing routes', async (t) => {
  const { page, requests } = await fixture(t, { path: '/forum/91', reducedMotion: 'reduce' })
  await page.getByRole('textbox', { name: '评论内容' }).fill('评论入口回归')
  await page.getByRole('button', { name: '评论', exact: true }).click()
  await page.getByText('评论入口回归', { exact: true }).waitFor()
  assert.deepEqual(requests.comments.map(({ content }) => content), ['评论入口回归'])
  await page.goto(`${run.baseUrl}/game/gomoku/room/44`, { waitUntil: 'commit' })
  await page.getByText('房间 有效房间').waitFor()
  assert.equal(await page.getByRole('dialog', { name: '对局结果' }).count(), 0)
})

test('staged video upload reports progress without resizing the upload tile and then publishes the returned attachment', async (t) => {
  const { page, requests } = await fixture(t)
  const uploads = []
  let release
  const upload = new Promise((resolve) => { release = resolve })
  await page.evaluate(() => {
    const open = XMLHttpRequest.prototype.open
    XMLHttpRequest.prototype.open = function (method, url, ...rest) {
      if (String(url).endsWith('/screen-api/file/upload')) window.testUpload = this.upload
      return open.call(this, method, url, ...rest)
    }
  })
  await page.route('**/screen-api/file/upload', async (route) => {
    uploads.push(route.request().postData())
    await upload
    return route.fulfill({ json: { code: 200, data: { name: 'fixture.webm', url: '/statics/fixture.webm' } } })
  })
  try {
    await page.getByRole('button', { name: '发布新帖' }).click()
    const dialog = page.getByRole('dialog', { name: '发布新帖' })
    await dialog.getByRole('textbox', { name: '帖子标题' }).fill('附件上传回归')
    await dialog.locator('input[type="file"][accept*="video/webm"]').setInputFiles({
      name: 'fixture.webm', mimeType: 'video/webm', buffer: Buffer.alloc(128 * 1024),
    })
    const tile = dialog.locator('.composer__stage-video')
    const dimensions = () => tile.evaluate((element) => [element.offsetWidth, element.offsetHeight])
    const before = await dimensions()
    await dialog.getByRole('button', { name: '发布', exact: true }).click()
    const progress = dialog.getByRole('progressbar', { name: '视频上传进度' })
    await progress.waitFor()
    await page.waitForFunction(() => window.testUpload)
    await page.evaluate(() => window.testUpload.dispatchEvent(new ProgressEvent('progress', { lengthComputable: true, loaded: 512, total: 1024 })))
    await page.waitForFunction((element) => Number(element.getAttribute('aria-valuenow')) === 50, await progress.elementHandle())
    assert.deepEqual(await dimensions(), before)
    assert.deepEqual(requests.posts, [])
    release()
    await dialog.waitFor({ state: 'hidden' })
    await page.getByRole('link', { name: /附件上传回归/ }).waitFor()
    assert.equal(uploads.length, 1)
    assert.match(uploads[0], /filename="fixture\.webm"/)
    assert.deepEqual(requests.posts[0].attachments.map(({ kind, url }) => [kind, url]), [['video', '/statics/fixture.webm']])
  } finally {
    release()
  }
})

test('job applications preserve form data when confirmation is cancelled and send only after accepting', async (t) => {
  const { page, requests } = await fixture(t, { path: '/job/41', theme: 'tech' })
  await page.getByRole('heading', { name: '测试交互设计师' }).waitFor()
  const trigger = page.locator('.apply-form').getByRole('button', { name: '确认投递' })
  await page.getByLabel(/姓名/).fill('测试候选人')
  await page.getByLabel(/手机号/).fill('13800000001')
  await page.getByLabel(/邮箱/).fill('candidate@example.test')
  const attachment = page.locator('#apply-file')
  await attachment.setInputFiles({ name: 'resume-fixture.pdf', mimeType: 'application/pdf', buffer: Buffer.from('%PDF-1.4\n%%EOF') })
  await trigger.click()
  const confirm = page.getByRole('dialog', { name: '确认投递' })
  const cancel = confirm.getByRole('button', { name: '取消', exact: true })
  await cancel.waitFor()
  await assertFocus(cancel)
  assert.deepEqual(requests.applications, [])
  await page.keyboard.press('Escape')
  await confirm.waitFor({ state: 'hidden' })
  await assertFocus(trigger)
  assert.equal(await page.getByLabel(/姓名/).inputValue(), '测试候选人')
  assert.equal(await attachment.evaluate((input) => input.files[0]?.name), 'resume-fixture.pdf')
  assert.deepEqual(requests.applications, [])
  await trigger.click()
  await confirm.getByRole('button', { name: '确认投递', exact: true }).click()
  await page.waitForURL((url) => url.pathname === '/apply/success/resume-fixture')
  assert.equal(requests.applications.length, 1)
  assert.match(requests.applications[0], /resume-fixture\.pdf/)
})

for (const groupRole of [1, 3]) {
  test(`${groupRole === 1 ? "群主" : "成员"}的群管理在机器人配置慢返回时保留入口空间，进场期间无需全屏模糊`, async t => {
    const { page } = await fixture(t, { path:'/chat?groupId=18', theme:'porcelain', groupRole })
    let release
    const waiting = new Promise(resolve => { release = resolve })
    await page.route('**/api/im/groups/18/bot', async route => {
      await waiting
      await route.fallback()
    })
    const drawer = page.getByRole('dialog', { name:'群管理' })
    const announcement = drawer.getByRole('button', { name:'查看群公告' })
    let before
    try {
      await page.getByRole('button', { name:'群管理', exact:true }).click()
      await drawer.locator('.group-bot-link.is-pending').waitFor()
      await drawer.getByRole('button', { name:/群友/ }).first().waitFor()
      assert.equal(await drawer.evaluate(el => getComputedStyle(el.parentElement).backdropFilter), 'none')
      before = await announcement.evaluate(el => el.offsetTop)
    } finally {
      release()
    }
    await drawer.getByRole('button', { name:groupRole === 1 ? /群智能机器人/ : /我的机器人偏好与查询/ }).waitFor()
    assert.equal(await announcement.evaluate(el => el.offsetTop), before)
  })
}

test('desktop chat drawer opens from the right and Escape dismisses an inner invite before restoring the chat trigger', async (t) => {
  const { page } = await fixture(t, { path: '/chat?groupId=18' })
  const trigger = page.getByRole('button', { name: '群管理', exact: true })
  await trigger.click()
  const drawer = page.getByRole('dialog', { name: '群管理' })
  await drawer.waitFor()
  assert.equal(await drawer.getAttribute('data-side'), 'right')
  const close = drawer.getByRole('button', { name: '关闭', exact: true })
  await assertFocus(close)
  assert.equal(await drawer.locator('.group-drawer__handle').isVisible(), false)
  await drawer.getByRole('button', { name: '邀请', exact: true }).click()
  const search = drawer.getByRole('searchbox')
  await search.waitFor()
  await page.keyboard.press('Escape')
  await search.waitFor({ state: 'hidden' })
  assert.equal(await drawer.isVisible(), true)
  const member = drawer.getByRole('button', { name: /群友/ })
  await member.click()
  const profile = page.getByRole('region', { name: '用户资料' })
  await profile.getByRole('button', { name: '关闭资料卡片' }).waitFor()
  assert.match(await profile.getAttribute('data-side'), /^(left|right)$/)
  await page.keyboard.press('Escape')
  await profile.waitFor({ state: 'hidden' })
  await assertFocus(member)
  assert.equal(await drawer.isVisible(), true)
  await page.keyboard.press('Escape')
  await drawer.waitFor({ state: 'hidden' })
  await assertFocus(trigger)
})

for (const { role, phone, title } of [
  { role: 1, phone: false, title: '桌面群主' },
  { role: 2, phone: false, title: '桌面群管理员' },
  { role: '2', phone: true, title: '手机群管理员' },
  { role: 3, phone: false, title: '桌面普通群成员' },
]) {
  test(`${title}的群名、头像与解散操作按群角色开放`, async (t) => {
    const { page, requests } = await fixture(t, { path: '/chat?groupId=18', phone, groupRole: role })
    const trigger = page.getByRole('button', { name: '群管理', exact: true })
    if (phone) await trigger.tap()
    else await trigger.click()
    const drawer = page.getByRole('dialog', { name: '群管理' })
    await drawer.waitFor()
    const avatar = drawer.getByTitle('更换群头像', { exact: true })
    assert.equal(await avatar.count(), role === 3 ? 0 : 1)
    assert.equal(await drawer.getByRole('button', { name: '解散该群', exact: true }).count(), role === 1 ? 1 : 0)

    await drawer.getByText('小石 · 已启用', { exact: true }).waitFor()
    assert.equal(await drawer.getByRole('button', { name: /跨站群聊/ }).count(), role === 1 ? 1 : 0)
    const botEntry = drawer.getByRole('button', { name: /群智能机器人/ })
    if (role === 3) {
      assert.equal(await botEntry.count(), 0)
      await drawer.getByText('输入 @小石 提问').waitFor()
      await drawer.getByRole('button', { name: /我的机器人偏好与查询/ }).click()
      await drawer.getByRole('tab', { name: '会话查询' }).click()
      await drawer.getByText('查询其他会话 · 仅自己可见').waitFor()
      assert.equal(await drawer.getByText('全群自动行为').count(), 0)
      assert.equal(await drawer.getByRole('textbox', { name: '群机器人昵称' }).count(), 0)
      await drawer.getByRole('combobox').selectOption({ index: 1 })
      await drawer.getByRole('button', { name: '仅查询' }).click()
      await drawer.getByText('只有本人能看到的记录').waitFor()
      await drawer.getByRole('tab', { name: '回复偏好' }).click()
      await drawer.getByRole('tab', { name: '会话查询' }).click()
      assert.equal(await drawer.getByRole('combobox').evaluate(el => el.selectedIndex), 0)
      assert.equal(await drawer.getByRole('button', { name: '仅查询' }).isDisabled(), true)
      assert.equal(await drawer.getByText('只有本人能看到的记录').count(), 0)
      await drawer.getByRole('button', { name: '返回', exact: true }).click()
      await page.getByText('只有本人能看到的记录').waitFor({ state: 'detached' })
    } else {
      await botEntry.click()
      await drawer.getByText('全群自动行为').waitFor()
      assert.equal(await drawer.getByRole('checkbox', { name: /主动接话/ }).isChecked(), false)
      const saveGroup = drawer.getByRole('button', { name: '保存全群设置' })
      const reminder = drawer.getByRole('switch', { name: '每日提醒', exact: true })
      const summary = drawer.getByRole('switch', { name: '每日群聊小结', exact: true })
      assert.equal(await drawer.locator('input[type=time]').count(), 0)
      assert.equal(await reminder.isChecked(), false)
      assert.equal(await summary.isChecked(), false)
      assert.equal(await saveGroup.isEnabled(), true)
      await reminder.click()
      assert.equal(await saveGroup.isDisabled(), true)
      await drawer.getByRole('textbox', { name: '每日提醒内容' }).fill('站会')
      await drawer.getByRole('button', { name: '每日提醒时间' }).click()
      const picker = page.getByRole('dialog', { name: '每日提醒时间' })
      await picker.getByRole('button', { name: '18:00' }).click()
      assert.equal(await picker.getByRole('spinbutton').evaluateAll(els => els.every(el => el.scrollWidth === el.clientWidth)), true)
      await picker.getByRole('spinbutton', { name: '小时' }).press('ArrowUp')
      await picker.getByRole('spinbutton', { name: '分钟' }).press('End')
      await picker.getByRole('button', { name: '确定' }).click()
      await picker.waitFor({ state: 'hidden' })
      await drawer.getByText('19:59', { exact: true }).waitFor()
      await summary.click()
      assert.equal(await saveGroup.isEnabled(), true)
      await drawer.getByRole('button', { name: '每日群聊小结时间' }).click()
      const summaryPicker = page.getByRole('dialog', { name: '每日群聊小结时间' })
      await summaryPicker.getByRole('button', { name: '22:00' }).click()
      await page.keyboard.press('Escape')
      await summaryPicker.waitFor({ state: 'hidden' })
      await drawer.getByText('21:00', { exact: true }).waitFor()
      await reminder.click()
      assert.equal(await drawer.getByRole('textbox', { name: '每日提醒内容' }).count(), 0)
      await reminder.click()
      await drawer.getByText('19:59', { exact: true }).waitFor()
      await reminder.click()
      await drawer.getByRole('checkbox', { name: '欢迎新成员' }).check()
      const preferences = drawer.getByRole('tab', { name: '回复偏好' })
      await preferences.click()
      await drawer.getByRole('textbox', { name: '我的回复偏好' }).fill('先说重点')
      await drawer.getByRole('button', { name: '分点回答' }).click()
      assert.equal(await drawer.getByRole('button', { name: '分点回答' }).isDisabled(), true)
      await drawer.getByRole('tab', { name: '自动行为' }).click()
      assert.equal(await drawer.getByRole('checkbox', { name: '欢迎新成员' }).isChecked(), true)
      const [saved] = await Promise.all([
        page.waitForRequest(r => r.method() === 'PUT' && r.url().endsWith('/groups/18/bot/activity')),
        saveGroup.click()
      ])
      assert.equal(saved.postDataJSON().welcome, true)
      assert.equal(saved.postDataJSON().reminderTime, '')
      assert.equal(saved.postDataJSON().summaryTime, '21:00')
      await preferences.click()
      assert.equal(await drawer.getByRole('textbox', { name: '我的回复偏好' }).inputValue(), '先说重点，分点回答')
      await drawer.getByRole('button', { name: '修改机器人昵称' }).click()
      await drawer.getByRole('textbox', { name: '群机器人昵称' }).fill('小石助手')
      await drawer.getByRole('button', { name: '保存昵称' }).click()
      await drawer.getByRole('button', { name: '停用机器人' }).click()
      await drawer.getByRole('button', { name: '启用机器人' }).waitFor()
      await drawer.getByRole('button', { name: '返回', exact: true }).click()
      await drawer.getByText('小石助手 · 已停用', { exact: true }).waitFor()
      await botEntry.click()
      await summary.waitFor()
      assert.equal(await summary.isChecked(), true)
      assert.equal(await reminder.isChecked(), false)
      await summary.click()
      await reminder.click()
      await drawer.getByRole('button', { name: '每日提醒时间' }).click()
      await picker.getByRole('spinbutton', { name: '小时' }).press('Home')
      await picker.getByRole('spinbutton', { name: '分钟' }).press('Home')
      await picker.getByRole('button', { name: '确定' }).click()
      await picker.waitFor({ state: 'hidden' })
      const [midnight] = await Promise.all([
        page.waitForRequest(r => r.method() === 'PUT' && r.url().endsWith('/groups/18/bot/activity')),
        saveGroup.click()
      ])
      assert.equal(midnight.postDataJSON().summaryTime, '')
      assert.equal(midnight.postDataJSON().reminderTime, '00:00')
      assert.equal(midnight.postDataJSON().reminderText, '站会')
      await drawer.getByRole('button', { name: '返回', exact: true }).click()
    }

    const rename = drawer.getByRole('button', { name: '修改群名', exact: true })
    if (role === 3) {
      assert.equal(await rename.count(), 0)
      assert.deepEqual(requests.groupUpdates, [])
      return
    }

    await rename.click()
    const name = drawer.getByRole('textbox', { name: '群名', exact: true })
    assert.equal(await name.inputValue(), group.groupName)
    await name.fill('  新的群聊名称  ')
    if (phone) await drawer.getByRole('button', { name: '保存群名', exact: true }).tap()
    else await name.press('Enter')
    await drawer.locator('.group-drawer__name-block').getByText('新的群聊名称', { exact: true }).waitFor()
    assert.deepEqual(requests.groupUpdates, [{ name: '新的群聊名称' }])

    const image = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==', 'base64')
    const avatarPath = '/statics/group-avatar-fixture.png'
    await page.route('**/file/upload', (route) => {
      assert.match(route.request().postData(), /filename="group-avatar\.png"/)
      return route.fulfill({ json: { code: 200, data: { url: `/file${avatarPath}` } } })
    })
    await page.route('**/file/thumb/group-avatar-fixture.png*', (route) => route.fulfill({ body: image, contentType: 'image/png' }))
    const picker = page.waitForEvent('filechooser')
    if (phone) await avatar.tap()
    else await avatar.click()
    await (await picker).setFiles({ name: 'group-avatar.png', mimeType: 'image/png', buffer: image })
    const preview = page.getByRole('dialog', { name: '设置群头像' })
    await preview.getByRole('img', { name: '新群头像预览' }).waitFor()
    assert.deepEqual(requests.groupUpdates, [{ name: '新的群聊名称' }])
    await preview.getByRole('button', { name: '保存头像' }).click()
    await page.getByRole('region', { name: '操作提示' }).getByText('群头像已更新', { exact: true }).waitFor()
    await avatar.locator('img.is-resource-loaded').waitFor()
    assert.deepEqual(requests.groupUpdates, [{ name: '新的群聊名称' }, { avatar: avatarPath }])
  })
}

test('群友备注未修改时点击空白处静默关闭，修改后点击空白处仍会保存', async (t) => {
  const { page, requests } = await fixture(t, { path: '/chat?groupId=18' })
  await page.getByRole('button', { name: '群管理', exact: true }).click()
  const drawer = page.getByRole('dialog', { name: '群管理' })
  const member = drawer.getByRole('button', { name: /群友/ })
  const profile = page.getByRole('region', { name: '用户资料' })
  const remark = profile.getByPlaceholder('群友')
  const clickBlankSpace = () => drawer.locator('.group-drawer__header').click({ position: { x: 8, y: 12 } })
  const errors = page.getByRole('region', { name: '操作提示' }).getByRole('alert')

  await member.click()
  await remark.click()
  assert.equal(await remark.inputValue(), '群友的备注')
  await clickBlankSpace()
  await profile.waitFor({ state: 'detached' })
  assert.deepEqual(await errors.allTextContents(), [])
  assert.deepEqual(requests.memberRemarks, [])

  await member.click()
  await remark.fill('更新的群友备注')
  await clickBlankSpace()
  await profile.waitFor({ state: 'detached' })
  await page.getByRole('region', { name: '操作提示' }).getByText('好友备注已更新').waitFor()
  assert.deepEqual(requests.memberRemarks, [{ remark: '更新的群友备注' }])
  assert.deepEqual(await errors.allTextContents(), [])
  await member.click()
  assert.equal(await remark.inputValue(), '更新的群友备注')
})

async function touchDrag(cdp, start, delta, { steps = 9, delay = 0, beforeRelease } = {}) {
  const point = (fraction) => ({ x: start.x + delta.x * fraction, y: start.y + delta.y * fraction })
  await cdp.send('Input.dispatchTouchEvent', { type: 'touchStart', touchPoints: [point(0)] })
  try {
    for (let step = 1; step <= steps; step++) {
      await cdp.send('Input.dispatchTouchEvent', { type: 'touchMove', touchPoints: [point(step / steps)] })
      if (delay) await new Promise((resolve) => setTimeout(resolve, delay))
    }
    await beforeRelease?.()
  } finally {
    await cdp.send('Input.dispatchTouchEvent', { type: 'touchEnd', touchPoints: [] })
  }
}

async function middle(locator) {
  const { x, y, width, height } = await locator.boundingBox()
  return { x: x + width / 2, y: y + height / 2 }
}

test('mobile chat drawer respects the safe area and drag moves from half to full, back to half, then closes', async (t) => {
  const { page } = await fixture(t, { path: '/chat?groupId=18', phone: true })
  const cdp = await page.context().newCDPSession(page)
  await cdp.send('Emulation.setSafeAreaInsetsOverride', { insets: { bottom: 22, bottomMax: 22 } })
  const trigger = page.getByRole('button', { name: '群管理', exact: true })
  await trigger.tap()
  const drawer = page.getByRole('dialog', { name: '群管理' })
  await drawer.waitFor()
  assert.equal(await drawer.getAttribute('data-side'), 'bottom')
  assert.equal(await drawer.getAttribute('data-detent'), 'half')
  const handle = drawer.locator('.group-drawer__handle')
  await handle.waitFor()
  await drawer.evaluate((element) => Promise.allSettled(element.getAnimations().map((animation) => animation.finished)))
  const action = drawer.getByRole('button', { name: '退出群聊' })
  const { y, height } = await action.boundingBox()
  assert.ok(844 - y - height >= 22 - 1)

  assert.doesNotMatch(await drawer.evaluate(el => getComputedStyle(el).transitionProperty), /height|all/)
  const half = (await drawer.boundingBox()).height
  await touchDrag(cdp, await middle(handle), { x: 0, y: -110 }, {
    beforeRelease: async () => {
      assert.equal(await drawer.getAttribute('data-dragging'), 'true')
      const motion = await drawer.evaluate((element) => getComputedStyle(element).transitionDuration)
      assert.ok(motion.split(',').every((duration) => Number.parseFloat(duration) === 0), motion)
    },
  })
  await page.locator('[data-detent="full"]').waitFor()
  await drawer.evaluate((element) => Promise.allSettled(element.getAnimations().map((animation) => animation.finished)))
  assert.ok((await drawer.boundingBox()).height > half + 100)
  await touchDrag(cdp, await middle(handle), { x: 0, y: 90 }, { steps: 11, delay: 32 })
  await page.locator('[data-detent="half"]').waitFor()
  await drawer.evaluate((element) => Promise.allSettled(element.getAnimations().map((animation) => animation.finished)))
  await touchDrag(cdp, await middle(handle), { x: 0, y: 180 })
  await drawer.waitFor({ state: 'hidden' })
  await assertFocus(trigger)
})

function sendNotification(socket, id, content = `聊天提醒 ${id}`) {
  const peer = conversations[(id - 1) % conversations.length]
  socket.send(JSON.stringify({ type: 'message', data: {
    msgId: id, conversationId: peer.conversationId, senderId: peer.peerUserId, receiverId: user.userId,
    msgType: 1, content, sendTime: new Date().toISOString(),
  } }))
}

for (const { appearance, path, background, foreground, accent } of [
  { appearance: 'light', path: '/forum', background: 'rgb(255, 255, 255)', foreground: 'rgb(22, 21, 29)', accent: 'rgb(115, 87, 246)' },
  { appearance: 'dark', path: '/admin/system/user', background: 'rgb(29, 28, 36)', foreground: 'rgb(243, 242, 248)', accent: 'rgb(139, 116, 255)' },
]) {
  test(`porcelain ${appearance} ${path} styles a body-level chat notification with a keyboard focus ring`, async (t) => {
    const { page, live } = await fixture(t, { path, theme: 'porcelain', appearance, reducedMotion: 'reduce', admin: path.startsWith('/admin') })
    sendNotification(await live, 1)
    const stack = page.getByRole('region', { name: '即时提醒' })
    const surface = stack.locator('.im-toast__surface')
    await surface.waitFor()
    assert.equal(await stack.evaluate((node) => node.parentElement === document.body && !node.classList.contains('screen-scope')), true)
    assert.match(await stack.evaluate((node) => getComputedStyle(node).fontFamily), /Inter/)
    assert.deepEqual(await surface.evaluate((node) => {
      const style = getComputedStyle(node)
      return [style.backgroundColor, style.color, style.borderInlineStartColor, style.borderRadius]
    }), [background, foreground, accent, '16px'])
    await stack.getByRole('button', { name: '关闭提醒' }).focus()
    await page.waitForFunction(() => document.activeElement?.matches('.im-toast__close'))
    await page.keyboard.press('Shift+Tab')
    await page.waitForFunction((accent) => {
      const focused = document.activeElement
      if (!focused?.matches('.im-toast__main:focus-visible')) return false
      const style = getComputedStyle(focused)
      return style.outlineColor === accent && style.outlineWidth === '2px' && style.outlineStyle === 'solid'
    }, accent)
  })
}

test('porcelain separates a group administrator badge from the destructive dissolve action', async (t) => {
  const { page } = await fixture(t, {
    path: '/chat?groupId=18', theme: 'porcelain', appearance: 'dark', reducedMotion: 'reduce', peerGroupRole: 2,
  })
  await page.getByRole('button', { name: '群管理', exact: true }).click()
  const drawer = page.getByRole('dialog', { name: '群管理' })
  await drawer.getByRole('button', { name: /查看全部/ }).click()
  const role = drawer.getByText('管理员', { exact: true })
  await role.waitFor()
  assert.deepEqual(await role.evaluate((node) => {
    const style = getComputedStyle(node)
    return [style.color, style.backgroundColor]
  }), ['rgb(196, 184, 255)', 'rgb(43, 36, 69)'])
  await drawer.getByRole('button', { name: '返回', exact: true }).click()
  const dissolve = drawer.getByRole('button', { name: '解散该群' })
  assert.equal(await dissolve.evaluate((node) => getComputedStyle(node).color), 'rgb(255, 167, 173)')
  await dissolve.click()
  const confirm = page.getByRole('dialog', { name: '解散该群？' })
  await confirm.getByRole('button', { name: '确认解散' }).waitFor()
  await confirm.getByRole('button', { name: '取消' }).click()
  await confirm.waitFor({ state: 'hidden' })
  await dissolve.waitFor()
})

test('live message toasts cap their stack, pause on hover and undo a dismissal', { timeout: 45_000 }, async (t) => {
  const { page, live } = await fixture(t, { path: '/forum' })
  const socket = await live
  for (let id = 1; id <= 5; id++) sendNotification(socket, id)
  const stack = page.getByRole('region', { name: '即时提醒' })
  const toasts = stack.locator('.im-toast:not([inert])')
  const latest = toasts.filter({ hasText: '聊天提醒 5' })
  await latest.waitFor()
  await page.waitForFunction(() => document.querySelectorAll('.im-toast:not([inert])').length === 3)
  assert.deepEqual((await toasts.allTextContents()).map((text) => text.match(/聊天提醒 \d/)?.[0]),
    ['聊天提醒 5', '聊天提醒 4', '聊天提醒 3'])

  await latest.hover()
  await toasts.filter({ hasText: '聊天提醒 4' }).waitFor({ state: 'hidden' })
  assert.equal(await latest.isVisible(), true)
  await latest.getByRole('button', { name: '关闭提醒' }).click()
  await latest.waitFor({ state: 'hidden' })
  await stack.getByRole('button', { name: '撤销' }).click()
  await latest.waitFor()
})

test('手机收到消息仅增加未读数，旋转屏幕及返回会话不重放网页横幅', async t => {
  const { page, live } = await fixture(t, { path: '/chat', phone: true, theme: 'tech', reducedMotion: 'reduce' })
  const socket = await live
  const badge = page.locator('.site-header__dock .site-header__unread-dot')
  await page.locator('[data-conversation-id="91"]').waitFor()
  sendNotification(socket, 1)
  await badge.filter({ hasText: /^1$/ }).waitFor()
  assert.equal(await page.locator('.im-toast-stack').count(), 0)
  await page.setViewportSize({ width: 844, height: 390 })
  sendNotification(socket, 2)
  await waitFrames(page)
  assert.equal(await page.locator('.im-toast-stack').count(), 0)
  await page.setViewportSize({ width: 390, height: 844 })
  await page.locator('[data-conversation-id="91"]').tap()
  await page.getByRole('textbox', { name: '消息内容' }).waitFor()
  sendNotification(socket, 6, '会话中的新消息')
  await page.locator('.chat-window__messages').getByText('会话中的新消息').waitFor()
  assert.equal(await page.locator('.im-toast-stack').count(), 0)
})

test('从桌面切换到手机立即移除悬浮提醒，切回桌面只提示新消息', async t => {
  const { page, live } = await fixture(t, { path: '/forum' })
  const socket = await live
  sendNotification(socket, 1)
  await page.locator('.im-toast').waitFor()
  await page.setViewportSize({ width: 375, height: 800 })
  await page.locator('.im-toast-stack').waitFor({ state: 'detached' })
  await page.route('**/api/im/unread/count', route => route.fulfill({ json: {
    code: 200, data: { total: 2, conversations: { 91: 1, 92: 1 }, groups: {} }
  } }))
  sendNotification(socket, 2)
  await page.locator('.site-header__dock .site-header__unread-dot').waitFor()
  await waitFrames(page)
  await page.setViewportSize({ width: 1280, height: 850 })
  await page.locator('.im-toast-stack').waitFor({ state: 'attached' })
  assert.equal(await page.locator('.im-toast').count(), 0)
  sendNotification(socket, 3)
  await page.locator('.im-toast').getByText('聊天提醒 3').waitFor()
})

test('the admin user form still opens in Element Plus and restores its keyboard entry on closing', async (t) => {
  const { page } = await fixture(t, { path: '/admin/system/user', admin: true })
  const trigger = page.getByRole('button', { name: '新增', exact: true })
  await trigger.press('Enter')
  const dialog = page.getByRole('dialog', { name: '添加用户' })
  await dialog.waitFor()
  assert.equal(await dialog.evaluate((element) => element.matches('.el-dialog') || Boolean(element.querySelector('.el-dialog'))), true)
  await page.keyboard.press('Escape')
  await dialog.waitFor({ state: 'hidden' })
  await assertFocus(trigger)
})
