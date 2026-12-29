import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'

let run

before(async () => {
  run = await startBrowserTestServer('assistant-workspace')
})

after(async () => {
  await run?.browser.close()
  await run?.server.close()
})

const lastAnswer = '当前回答已经接收了第一部分。'
const chartBlock = [
  '```echarts',
  JSON.stringify({
    title: { text: '近三天请求量' },
    xAxis: { type: 'category', data: ['周一', '周二', '周三'] },
    yAxis: { type: 'value' },
    series: [{ type: 'bar', data: [12, 16, 11] }]
  }),
  '```'
].join('\n')

function sessionDate(daysAgo) {
  const date = new Date()
  date.setHours(0, 0, 0, 0)
  date.setDate(date.getDate() - daysAgo)
  return date.toISOString()
}

async function openWorkspace(t, { width, theme, openSession = false, reducedMotion = 'reduce' } = {}) {
  const mobile = width < 700
  const page = await run.browser.newPage({
    viewport: { width, height: 820 },
    hasTouch: mobile,
    isMobile: mobile,
    reducedMotion,
    colorScheme: theme === 'tech' ? 'dark' : 'light'
  })
  t.after(() => page.close())
  page.on('pageerror', (error) => t.diagnostic(error.stack || error.message))
  await page.context().addCookies([{ url: run.baseUrl, name: 'Admin-Token', value: 'assistant-workspace-fixture' }])
  await page.addInitScript((value) => localStorage.setItem('lxq-portal-appearance:v2', JSON.stringify({ theme: value, appearance: 'system' })), theme)
  await page.route('https://fonts.googleapis.com/**', (route) => route.abort())
  await page.routeWebSocket('**/ws/**', (socket) => socket.close())

  const sessions = [
    { id: 42, sessionName: '项目周报', updateTime: sessionDate(0) },
    { id: 43, sessionName: '论坛最近有哪些新帖', updateTime: sessionDate(3) },
    { id: 44, sessionName: '旧资料查询', updateTime: sessionDate(15) }
  ]
  const longAnswer = Array.from({ length: 26 }, (_, index) => `第 ${index + 1} 项。为这段历史回复提供可独立滚动的内容。`).join('\n\n')
  const pending = { jobId: '8', conversationId: 42, messageId: 8, status: 'streaming', version: 1 }
  const draft = { content: lastAnswer }
  const deleted = new Set()
  const calls = { send: 0, upload: 0, delete: [] }
  await page.route(/\/(?:screen-api|dev-api|prod-api)\//, (route) => {
    const request = route.request()
    const path = new URL(request.url()).pathname
    const reply = (data) => route.fulfill({ json: { code: 200, data } })
    if (path.endsWith('/system/user/getInfo')) {
      return reply({ user: { userId: 501, nickName: '验收账号', emailVerified: '1' }, roles: ['common'], permissions: [] })
    }
    if (path.endsWith('/assistant/v1/sessions')) return reply(sessions.filter(({ id }) => !deleted.has(id)))
    if (path.endsWith('/assistant/v1/sessions/43') && request.method() === 'DELETE') {
      calls.delete.push(43)
      deleted.add(43)
      return reply(null)
    }
    if (path.endsWith('/assistant/v1/sessions/42/generations')) {
      return reply({
        messages: [
          { id: 1, role: 'user', content: '帮我整理项目周报' },
          { id: 2, role: 'assistant', content: '## 上周工作\n\n' + longAnswer + '\n\n' + chartBlock },
          { id: 7, role: 'user', content: '补充一下今天的结果' },
          { id: 8, role: 'assistant', content: draft.content }
        ],
        generations: [pending],
        actions: []
      })
    }
    if (path.endsWith('/assistant/v1/sessions/43/generations')) {
      return reply({ messages: [{ id: 3, role: 'assistant', content: '这里是论坛整理结果。' }], generations: [], actions: [] })
    }
    if (path.endsWith('/assistant/v1/generations') && request.method() === 'POST') {
      calls.send++
      return route.abort()
    }
    if (path.endsWith('/file/upload') && request.method() === 'POST') {
      calls.upload++
      return reply({ name: '项目附录.txt', url: '/statics/workspace-fixture.txt' })
    }
    return reply([])
  })
  await page.goto(`${run.baseUrl}/assistant${openSession ? '?sessionId=42' : ''}`, { waitUntil: 'commit' })
  await page.getByRole('region', { name: '智能问数工作区' }).waitFor()
  return { page, calls, draft }
}

const textbox = (page) => page.getByRole('textbox', { name: '输入你的问题或操作指令' })
const scrollRegion = (page) => page.getByRole('region', { name: '会话消息' })
const sessionActions = (sidebar) => sidebar.getByRole('button', { name: /的会话操作$/ })

test('点击另一段历史会话时选中底板滑到新会话，悬停期间保留原来的选中位置', async (t) => {
  const { page } = await openWorkspace(t, { width: 1440, theme: 'ink', reducedMotion: 'no-preference' })
  const sidebar = page.getByRole('complementary', { name: 'AI 会话列表' })
  const report = sidebar.getByRole('button', { name: '项目周报', exact: true })
  const forum = sidebar.getByRole('button', { name: '论坛最近有哪些新帖', exact: true })

  function waitForSlide(entering) {
    return page.waitForFunction((entering) => {
      const list = document.querySelector('.assistant-page__sessions[data-sliding-selected-visible]')
      if (!list) return false
      const style = getComputedStyle(list, '::before')
      const y = new DOMMatrixReadOnly(style.transform).m42
      const top = list.getBoundingClientRect().top + list.clientTop - list.scrollTop
      const [first, second] = [...list.querySelectorAll('.assistant-page__session')]
        .slice(0, 2).map((row) => row.getBoundingClientRect().top - top)
      if (entering) return y > first + 2 && y < second - 2
      const current = list.querySelector('.assistant-page__session.is-active')?.getBoundingClientRect().top
      return Math.abs(y + top - current) < 2
    }, entering)
  }

  await report.click()
  await waitForSlide(false)
  await forum.hover()
  assert.equal(await report.getAttribute('aria-current'), 'page')
  await waitForSlide(false)

  const moved = waitForSlide(true)
  await forum.click()
  await moved
  await waitForSlide(false)
  assert.equal(await forum.getAttribute('aria-current'), 'page')
})

test('桌面会话可搜索、收起侧栏，只有选中会话显示操作', async (t) => {
  const { page, calls } = await openWorkspace(t, { width: 1440, theme: 'ink' })
  const sidebar = page.getByRole('complementary', { name: 'AI 会话列表' })
  for (const label of ['今天', '过去 7 天', '更早']) {
    await sidebar.getByText(label, { exact: true }).waitFor()
  }
  assert.ok((await sidebar.boundingBox()).width >= 280, '桌面侧栏留出更宽的标题列')
  assert.equal(await sessionActions(sidebar).count(), 0, '新会话界面没有选中任何历史会话')
  const question = textbox(page)
  await question.fill('还在编辑的问题')
  const attach = page.getByRole('button', { name: '上传图片或文件' })
  const [inputBounds, attachmentBounds] = await Promise.all([question.boundingBox(), attach.boundingBox()])
  assert.ok(attachmentBounds.y > inputBounds.y + inputBounds.height / 2, '编辑与附件操作分两层')
  await page.locator('.assistant-page input[type=file]').setInputFiles({
    name: '项目附录.txt',
    mimeType: 'text/plain',
    buffer: Buffer.from('回归附件')
  })
  await page.getByText('项目附录.txt', { exact: true }).waitFor()
  await page.getByText(/^\d+ B$/).waitFor()
  assert.equal(calls.upload, 1)

  await sidebar.getByRole('button', { name: '搜索会话' }).click()
  const search = sidebar.getByLabel('搜索会话标题')
  await search.fill('论坛')
  await sidebar.getByRole('button', { name: /^论坛最近有哪些新帖$/ }).waitFor()
  assert.equal(await sidebar.getByText('项目周报', { exact: true }).count(), 0)
  await search.fill('没有这个标题')
  await sidebar.getByText('没有匹配的会话', { exact: true }).waitFor()
  await search.fill('')
  await sidebar.getByText('项目周报', { exact: true }).waitFor()

  await sidebar.getByRole('button', { name: '收起会话列表' }).click()
  await sidebar.waitFor({ state: 'hidden' })
  await page.getByRole('button', { name: '打开会话列表' }).click()
  await sidebar.getByRole('button', { name: '新会话' }).waitFor()
  assert.equal(await question.inputValue(), '还在编辑的问题')
  assert.equal(await page.getByText('项目附录.txt', { exact: true }).isVisible(), true)

  const forum = sidebar.getByRole('button', { name: '论坛最近有哪些新帖', exact: true })
  const report = sidebar.getByRole('button', { name: '项目周报', exact: true })
  await forum.click()
  await page.getByText('这里是论坛整理结果。', { exact: true }).waitFor()
  const forumActions = sidebar.getByRole('button', { name: '论坛最近有哪些新帖的会话操作' })
  await forumActions.waitFor()
  await report.hover()
  assert.equal(await sessionActions(sidebar).count(), 1, '悬停未选中会话也不显示操作')
  assert.ok((await report.boundingBox()).width > (await forum.boundingBox()).width, '未选中行将操作列让给标题')
  await forumActions.click()
  await sidebar.getByRole('button', { name: '重命名会话' }).waitFor()
  await page.keyboard.press('Escape')
  await sidebar.getByRole('button', { name: '重命名会话' }).waitFor({ state: 'hidden' })
  assert.equal(await forumActions.evaluate((node) => document.activeElement === node), true)

  await report.press('Enter')
  await page.getByText(lastAnswer, { exact: true }).waitFor()
  await forumActions.waitFor({ state: 'hidden' })
  await sidebar.getByRole('button', { name: '项目周报的会话操作' }).waitFor()
  assert.equal(await sessionActions(sidebar).count(), 1)
  assert.equal(calls.send, 0)
})

test('删除当前 AI 会话后返回新会话，刷新后历史列表仍隐藏该会话', async (t) => {
  const { page, calls } = await openWorkspace(t, { width: 1440, theme: 'ink' })
  const sidebar = page.getByRole('complementary', { name: 'AI 会话列表' })
  const session = sidebar.getByRole('button', { name: '论坛最近有哪些新帖', exact: true })
  await session.click()
  await page.getByText('这里是论坛整理结果。', { exact: true }).waitFor()
  await sidebar.getByRole('button', { name: '论坛最近有哪些新帖的会话操作' }).click()
  await sidebar.getByRole('button', { name: '删除会话' }).click()
  const dialog = page.getByRole('dialog', { name: '删除会话' })
  await dialog.getByText('管理员仍可在后台查看记录。', { exact: false }).waitFor()
  await dialog.getByRole('button', { name: '确认删除' }).click()

  await page.waitForURL('**/assistant')
  await session.waitFor({ state: 'hidden' })
  assert.deepEqual(calls.delete, [43])
  await page.reload()
  await sidebar.getByRole('button', { name: '项目周报', exact: true }).waitFor()
  assert.equal(await session.count(), 0)
})

test('手机会话抽屉关闭后归还焦点，切换历史时无需横向滚动', async (t) => {
  const { page, calls } = await openWorkspace(t, { width: 390, theme: 'tech' })
  const trigger = page.getByRole('button', { name: '打开会话列表' })
  await trigger.tap()
  const drawer = page.getByRole('dialog', { name: '会话列表' })
  await drawer.getByText('项目周报', { exact: true }).waitFor()
  assert.equal(await sessionActions(drawer).count(), 0)
  await drawer.getByRole('button', { name: '关闭会话列表' }).tap()
  await drawer.waitFor({ state: 'hidden' })
  await page.waitForFunction(() => document.activeElement?.getAttribute('aria-label') === '打开会话列表')
  assert.notEqual(await page.locator('html').evaluate((node) => getComputedStyle(node).overflowY), 'hidden')

  await trigger.tap()
  await drawer.getByRole('button', { name: /^论坛最近有哪些新帖$/ }).tap()
  await page.waitForURL('**/assistant?sessionId=43')
  await page.getByText('这里是论坛整理结果。', { exact: true }).waitFor()
  await drawer.waitFor({ state: 'hidden' })
  assert.equal(await page.evaluate(() => document.documentElement.scrollWidth > innerWidth), false)

  await trigger.tap()
  const actions = drawer.getByRole('button', { name: '论坛最近有哪些新帖的会话操作' })
  await actions.waitFor()
  assert.equal(await sessionActions(drawer).count(), 1)
  await actions.tap()
  await drawer.getByRole('button', { name: '重命名会话' }).waitFor()
  await drawer.getByRole('button', { name: '关闭会话列表' }).tap()
  await drawer.waitFor({ state: 'hidden' })
  await page.waitForFunction(() => document.activeElement?.getAttribute('aria-label') === '打开会话列表')
  assert.equal(calls.send, 0)
})

test('浏览旧消息时后台生成更新不抢滚动，回到最新后可继续跟随', async (t) => {
  const { page, draft } = await openWorkspace(t, { width: 1440, theme: 'tech', openSession: true })
  const region = scrollRegion(page)
  await region.getByText(lastAnswer, { exact: true }).waitFor()
  await page.getByRole('region', { name: 'AI 数据图表' }).waitFor()
  const element = await region.elementHandle()
  const atBottom = (node) => node.scrollHeight - node.scrollTop - node.clientHeight <= 4
  await page.waitForFunction(atBottom, element)
  await region.evaluate((node) => { node.scrollTop = 0 })
  const latest = page.getByRole('button', { name: '回到最新' })
  await latest.waitFor()
  draft.content = `${lastAnswer}第二部分在你读历史时已经生成。`
  await region.getByText(draft.content, { exact: true }).waitFor()
  assert.ok(await region.evaluate(node => node.scrollTop <= 1))
  assert.equal(await page.getByRole('button', { name: '停止生成' }).isVisible(), true)

  await latest.click()
  await page.waitForFunction(atBottom, element)
  await latest.waitFor({ state: 'hidden' })
})
