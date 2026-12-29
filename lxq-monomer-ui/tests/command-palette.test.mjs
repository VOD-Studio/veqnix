import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'

const post = { postId: 78, title: '星期日记事', content: '仅正文包含暖意二字', userId: 7, nickName: '测试访客' }
const identity = {
  user: { userId: 7, userName: 'fixture', nickName: '测试账号', emailVerified: '1' },
  roles: ['admin'],
  permissions: ['*:*:*'],
}

let run
before(async () => { run = await startBrowserTestServer('command-palette') })
after(async () => {
  await run?.browser.close()
  await run?.server.close()
})

function isPostSearch(url) {
  return url.pathname.endsWith('/forum/browse/posts') && url.searchParams.has('kw')
}

async function fixture(t, { authenticated = false, onSearch, clock = false, theme, ...options } = {}) {
  const page = await run.browser.newPage({ reducedMotion: 'reduce', ...options })
  t.after(() => page.close())
  if (clock) await page.clock.install()
  if (theme) await page.addInitScript(value => localStorage.setItem('lxq-portal-appearance:v2', JSON.stringify({ theme: value, appearance: 'system' })), theme)
  await page.routeWebSocket('**/ws/**', (socket) => socket.close())
  await page.route('https://fonts.googleapis.com/**', (route) => route.abort())
  await page.route(/\/(?:screen-api|dev-api)\//, async (route) => {
    const url = new URL(route.request().url())
    const { pathname } = url
    if (isPostSearch(url) && onSearch) await onSearch(url)
    const data = pathname.endsWith('/getInfo') ? identity
      : pathname.endsWith(`/browse/posts/${post.postId}`) ? post
        : pathname.endsWith('/browse/posts') ? { records: url.searchParams.get('kw') === '暖意' ? [post] : [], hasMore: false }
          : pathname.endsWith('/comments') ? { records: [], total: 0, hasMore: false } : []
    return route.fulfill({ json: { code: 200, data } })
  })
  if (authenticated) {
    await page.context().addCookies([{ name: 'Admin-Token', value: 'command-test', url: run.baseUrl }])
  }
  await page.goto(run.baseUrl, { waitUntil: 'commit' })
  const trigger = page.getByRole('button', { name: '搜索，打开云笺指令台' })
  await trigger.waitFor({ timeout: 45_000 })
  await page.locator('#lxq-boot').waitFor({ state: 'detached' })
  const dialog = page.getByRole('dialog', { name: '云笺指令台' })
  const input = dialog.getByRole('combobox', { name: '查找服务或职位' })
  return { page, trigger, dialog, input }
}

async function hasFocus(locator) {
  return locator.evaluate((element) => element === document.activeElement)
}

async function selectOption(input, dialog, option) {
  const id = await option.getAttribute('id')
  const count = await dialog.getByRole('option').count()
  for (let i = 0; i < count; i++) {
    if (await input.getAttribute('aria-activedescendant') === id) return
    await input.press('ArrowDown')
  }
  assert.equal(await input.getAttribute('aria-activedescendant'), id)
}

test('the keyboard shortcut opens and focuses the dialog, preserves keyboard selection, and restores the caller', async (t) => {
  const { page, dialog, input } = await fixture(t)
  const origin = page.getByRole('button', { name: '更多服务', exact: true })
  await origin.focus()
  await page.keyboard.press('Control+k')
  await dialog.waitFor()
  assert.equal(await hasFocus(input), true)
  for (const name of ['页面', '服务', '命令', '职位']) {
    assert.equal(await dialog.getByRole('group', { name, exact: true }).count(), 1, name)
  }
  assert.equal(await dialog.getByRole('group', { name: '命令' }).getByRole('option', { name: /平台管理后台/ }).count(), 0)
  assert.equal(await dialog.getByRole('option', { name: /打开聊天/ }).count(), 1)
  assert.equal(await dialog.getByRole('option', { name: /打开音乐/ }).count(), 1)

  const closeButton = dialog.getByRole('button', { name: '关闭指令台' })
  await input.press('Tab')
  assert.equal(await hasFocus(closeButton), true)
  await closeButton.press('Shift+Tab')
  assert.equal(await hasFocus(input), true)

  const themeCommand = dialog.getByRole('option', { name: /切换主题/ })
  await selectOption(input, dialog, themeCommand)
  const selected = await input.getAttribute('aria-activedescendant')
  assert.equal(await themeCommand.getAttribute('aria-selected'), 'true')
  await input.press('ArrowUp')
  assert.notEqual(await input.getAttribute('aria-activedescendant'), selected)
  await input.press('ArrowDown')
  assert.equal(await input.getAttribute('aria-activedescendant'), selected)
  await input.press('Escape')
  await dialog.waitFor({ state: 'hidden' })
  assert.equal(await hasFocus(origin), true)

  await page.keyboard.press('Meta+k')
  await input.waitFor()
  assert.equal(await input.inputValue(), '')
  assert.equal(await input.getAttribute('aria-activedescendant'), selected)
})

test('the option background slides with keyboard selection and previews mouse targets without changing the active descendant', async (t) => {
  const { page, dialog, input } = await fixture(t, { reducedMotion: 'no-preference' })
  await page.keyboard.press('Control+k')
  await dialog.waitFor()
  const options = dialog.getByRole('option')
  const firstId = await options.nth(0).getAttribute('id')
  const secondId = await options.nth(1).getAttribute('id')
  const thirdId = await options.nth(2).getAttribute('id')

  async function waitForHighlight(targetId) {
    await page.waitForFunction((id) => {
      const list = document.querySelector('#yun-note-options[data-sliding-highlight-visible]')
      const row = document.getElementById(id)
      if (!list || !row) return false
      const y = new DOMMatrixReadOnly(getComputedStyle(list, '::after').transform).m42
      return Math.abs(list.getBoundingClientRect().top + y - row.getBoundingClientRect().top) < 2
    }, targetId)
  }

  await input.press('ArrowDown')
  await waitForHighlight(firstId)
  await options.nth(0).hover()
  const moving = page.waitForFunction(({ firstId, secondId }) => {
    const list = document.getElementById('yun-note-options')
    const rootTop = list.getBoundingClientRect().top
    const start = document.getElementById(firstId).getBoundingClientRect().top - rootTop
    const end = document.getElementById(secondId).getBoundingClientRect().top - rootTop
    const y = new DOMMatrixReadOnly(getComputedStyle(list, '::after').transform).m42
    return y > start + 2 && y < end - 2
  }, { firstId, secondId })
  await input.press('ArrowDown')
  await moving
  await waitForHighlight(secondId)

  await options.nth(2).hover()
  await waitForHighlight(thirdId)
  assert.equal(await input.getAttribute('aria-activedescendant'), secondId)
  await input.hover()
  await waitForHighlight(secondId)
})

test('inside clicks leave the palette open, a backdrop click clears the query, and executing a command updates recent use', async (t) => {
  const { page, trigger, dialog, input } = await fixture(t, { authenticated: true })
  await trigger.click()
  const commands = dialog.getByRole('group', { name: '命令' })
  await commands.getByRole('option', { name: /平台管理后台/ }).waitFor()
  await input.fill('  ')
  await dialog.getByRole('heading', { name: '云笺指令台' }).click()
  assert.equal(await dialog.isVisible(), true)
  await page.mouse.click(1, 1)
  await dialog.waitFor({ state: 'hidden' })
  assert.equal(await hasFocus(trigger), true)

  await trigger.click()
  assert.equal(await input.inputValue(), '')
  const pause = commands.getByRole('option', { name: /暂停背景动效/ })
  await selectOption(input, dialog, pause)
  await input.press('Enter')
  await dialog.waitFor({ state: 'hidden' })
  assert.equal(await page.evaluate(() => localStorage.getItem('lxq-ambient-paused')), '1')
  await trigger.click()
  const recent = dialog.getByRole('group', { name: '最近使用' })
  const resume = recent.getByRole('option', { name: /恢复背景动效/ })
  await resume.waitFor()
  await resume.click()
  await dialog.waitFor({ state: 'hidden' })
  assert.equal(await page.evaluate(() => localStorage.getItem('lxq-ambient-paused')), '0')
})

test('a palette opened by shortcut while the header is compact stays clickable', async (t) => {
  const { page, dialog } = await fixture(t, { theme: 'porcelain' })
  await page.evaluate(() => window.scrollTo({ top: 250, behavior: 'instant' }))
  await page.locator('.site-header[data-compact="true"]').waitFor()
  await page.keyboard.press('Control+k')
  const closeButton = dialog.getByRole('button', { name: '关闭指令台' })
  await closeButton.waitFor()
  const { x, y, width, height } = await closeButton.boundingBox()
  await page.mouse.move(x + width / 2, y + height / 2)
  await page.mouse.down()
  assert.equal(await dialog.isVisible(), true)
  await page.mouse.up()
  await dialog.waitFor({ state: 'hidden' })
})

test('post search waits for two characters and the final 250ms, then shows and opens a body-only match', async (t) => {
  const searches = []
  let releaseSearch
  const searchGate = new Promise((resolve) => { releaseSearch = resolve })
  const { page, trigger, dialog, input } = await fixture(t, {
    clock: true,
    async onSearch(url) {
      searches.push(url.searchParams.get('kw'))
      if (url.searchParams.get('kw') === '暖意') await searchGate
    },
  })
  await trigger.click()
  await page.clock.pauseAt(await page.evaluate(() => Date.now() + 1000))
  try {
    await input.fill('暖')
    await page.clock.runFor(350)
    assert.deepEqual(searches, [])
    await input.fill('无效')
    await page.clock.runFor(200)
    assert.deepEqual(searches, [])
    await input.fill('暖意')
    await page.clock.runFor(249)
    assert.deepEqual(searches, [])
    const request = page.waitForRequest((request) => isPostSearch(new URL(request.url())))
    await page.clock.runFor(1)
    assert.equal(new URL((await request).url()).searchParams.get('kw'), '暖意')
    await dialog.getByRole('status').filter({ hasText: '正在搜索帖子…' }).waitFor()
    releaseSearch()
    const result = dialog.getByRole('group', { name: '帖子' }).getByRole('option', { name: /星期日记事/ })
    await result.waitFor()
    assert.match(await result.innerText(), /正文匹配/)
    assert.deepEqual(searches, ['暖意'])
    await page.clock.resume()
    await selectOption(input, dialog, result)
    await input.press('Enter')
    await page.waitForURL(`**/forum/${post.postId}`)
    await page.getByRole('heading', { name: post.title, level: 1 }).waitFor()
  } finally {
    releaseSearch()
  }
})

test('a search with no matches shows an empty-state suggestion and keeps the existing job-search entry', async (t) => {
  const { trigger, dialog, input } = await fixture(t)
  await trigger.click()
  await input.fill('绝无匹配')
  await dialog.getByText(/没有匹配结果。试试更短的关键词/).waitFor()
  assert.equal(await dialog.getByRole('group', { name: '帖子' }).count(), 0)
  assert.equal(await dialog.getByRole('group', { name: '职位' })
    .getByRole('option', { name: /在机会刊搜索“绝无匹配”/ }).count(), 1)
})
