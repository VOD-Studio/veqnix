import { measure, relativeLuminance } from './rendered-contrast.mjs'
import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'

const key = 'lxq-portal-appearance:v2'
const previousKey = 'lxq-portal-appearance:v1'
const oldKey = 'lxq-portal-theme'
const jobs = [{ id: 41, name: '对比度测试职位', category: '设计', requirements: '职位要求' }]
const identity = {
  user: { userId: 501, userName: 'fixture', nickName: '用户管理测试', emailVerified: '1' },
  roles: ['admin'], permissions: ['*:*:*'],
}
const menu = [{
  name: 'System', path: '/system', component: 'Layout', meta: { title: '系统管理' }, children: [
    { name: 'User', path: 'user', component: 'system/user/index', meta: { title: '用户管理' } },
  ],
}]

let run
before(async () => { run = await startBrowserTestServer('theme-contrast') })
after(async () => {
  await run?.browser.close()
  await run?.server.close()
})

function init({ entries, capture, blockedKeys }) {
  for (const [name, value] of Object.entries(entries)) {
    if (!sessionStorage.getItem('theme-fixture-initialized')) localStorage.setItem(name, value)
  }
  sessionStorage.setItem('theme-fixture-initialized', '1')
  if (blockedKeys.length) {
    // Keep the Vite-only Pinia devtools storage available while denying appearance reads and writes.
    const { getItem, setItem } = Storage.prototype
    for (const [method, original] of Object.entries({ getItem, setItem })) {
      Storage.prototype[method] = function (name, ...args) {
        if (this === localStorage && blockedKeys.includes(name)) {
          throw new DOMException('Storage unavailable', 'SecurityError')
        }
        return original.call(this, name, ...args)
      }
    }
  }

  window.appearanceTransitions = []
  if (document.startViewTransition) {
    const start = document.startViewTransition.bind(document)
    document.startViewTransition = function (options) {
      const calls = window.appearanceTransitions
      const transition = start(options)
      if (options.types?.includes('appearance')) {
        const sample = { ready: false, done: false }
        calls.push(sample)
        transition.ready.then(() => { sample.ready = true }, () => {})
        transition.finished.then(() => { sample.done = true }, () => { sample.done = true })
      }
      return transition
    }
  }

  if (!capture) return
  window.themeBootFrames = []
  const canvas = document.createElement('canvas')
  canvas.width = canvas.height = 1
  const pixel = canvas.getContext('2d', { willReadFrequently: true })
  const sampleFrame = () => {
    const html = document.documentElement
    const boot = document.querySelector('#lxq-boot')
    const surface = boot || document.querySelector('.initial-route, .site-layout')
    if (surface) {
      const background = getComputedStyle(surface).backgroundColor
      pixel.clearRect(0, 0, 1, 1)
      pixel.fillStyle = background
      pixel.fillRect(0, 0, 1, 1)
      window.themeBootFrames.push({
        boot: Boolean(boot), mode: html.dataset.resolvedAppearance, theme: html.dataset.portalTheme || 'ink',
        background, color: Array.from(pixel.getImageData(0, 0, 1, 1).data),
      })
    }
    if (boot || !document.querySelector('.position-list')) requestAnimationFrame(sampleFrame)
  }
  requestAnimationFrame(sampleFrame)
}

async function fixture(t, { entries = {}, colorScheme = 'light', reducedMotion = 'no-preference',
  startup, disabled = false, admin = false,
} = {}) {
  const page = await run.browser.newPage({ viewport: { width: 1440, height: 900 }, colorScheme, reducedMotion })
  t.after(() => page.close())
  await page.addInitScript(init, { entries, blockedKeys: disabled ? [key, previousKey, oldKey] : [], capture: Boolean(startup) })
  if (admin) await page.context().addCookies([{ name: 'Admin-Token', value: 'contrast-admin-fixture', url: run.baseUrl }])
  await page.route('https://fonts.googleapis.com/**', (route) => route.fulfill({ contentType: 'text/css', body: '' }))
  await page.routeWebSocket('**/ws/**', () => {})
  await page.route(/\/(?:screen-api|dev-api)\//, (route) => {
    const { pathname } = new URL(route.request().url())
    if (pathname === '/dev-api/system/user/getInfo') return route.fulfill({ json: { code: 200, ...identity } })
    if (pathname === '/dev-api/system/user/list') return route.fulfill({ json: { code: 200, rows: [], total: 0 } })
    if (pathname === '/screen-api/code') return route.fulfill({ json: { code: 200, captchaEnabled: false } })
    if (pathname.endsWith('/positions/enabled')) return route.fulfill({ json: jobs })
    const data = pathname.endsWith('/getInfo') ? identity : pathname.endsWith('/system/menu/getRouters') ? menu : []
    return route.fulfill({ json: { code: 200, data } })
  })
  if (startup) {
    await page.route((url) => url.pathname === '/src/main.js', async (route) => {
      await startup
      await route.continue()
    })
  }
  await page.goto(`${run.baseUrl}${admin ? '/admin/system/user' : '/jobs'}`, { waitUntil: 'commit' })
  if (!startup) await hydrated(page, admin)
  return page
}

async function hydrated(page, admin = false) {
  const ready = admin ? page.getByRole('button', { name: '新增', exact: true }) : page.getByRole('heading', { name: '机会刊', exact: true })
  await ready.waitFor({ timeout: 45_000 })
  await page.locator('#lxq-boot').waitFor({ state: 'detached' })
}

async function snapshot(page) {
  return page.evaluate(() => {
    const html = document.documentElement
    return {
      theme: html.dataset.portalTheme || 'ink', appearance: html.dataset.appearance, mode: html.dataset.resolvedAppearance,
      attribute: html.getAttribute('data-portal-theme'),
      scheme: getComputedStyle(html).colorScheme,
    }
  })
}

async function frames(page, count = 3) {
  await page.evaluate((count) => new Promise((resolve) => {
    function frame() {
      if (--count) requestAnimationFrame(frame)
      else resolve()
    }
    requestAnimationFrame(frame)
  }), count)
}

const checks = [
  { label: '正文', selector: '.position-list__intro p', minimum: 4.5 },
  { label: '列表标题', selector: '.job-card__title', minimum: 4.5 },
  { label: '列表次要文本', selector: '.job-card__details > span', minimum: 4.5 },
  { label: '搜索占位', selector: '.position-list__search input', pseudo: '::placeholder', minimum: 4.5 },
  { label: '激活筛选', selector: '.position-list__categories [aria-pressed="true"]', minimum: 4.5 },
  { label: '顶栏主题图标', selector: '.site-header__theme-control', minimum: 3 },
  { label: '搜索框边界（内侧）', selector: '.position-list__search', property: 'outlineColor', minimum: 3 },
  { label: '搜索框边界（外侧）', selector: '.position-list__search', property: 'outlineColor', parent: true, minimum: 3 },
  { label: '键盘焦点环', selector: '.site-header__theme-control', property: 'outlineColor', parent: true, keyboardFocus: true, minimum: 3 },
]

for (const variant of [
  { name: 'first visit with a dark OS', theme: 'cloud', appearance: 'light', mode: 'light', colorScheme: 'dark', entries: {} },
  { name: 'cloud dark', theme: 'cloud', appearance: 'dark', mode: 'dark', colorScheme: 'light' },
  { name: 'porcelain light', theme: 'porcelain', appearance: 'light', mode: 'light', colorScheme: 'dark' },
  { name: 'porcelain dark', theme: 'porcelain', appearance: 'dark', mode: 'dark', colorScheme: 'light' },
  { name: 'porcelain system dark', theme: 'porcelain', appearance: 'system', mode: 'dark', colorScheme: 'dark' },
  { name: 'invalid theme record without a valid legacy theme', theme: 'cloud', appearance: 'light', mode: 'light', colorScheme: 'dark',
    entries: { [key]: '{"theme":"unknown","appearance":"dark"}', [oldKey]: '' } },
  { name: 'valid versioned theme with an invalid appearance', theme: 'porcelain', appearance: 'system', mode: 'dark', colorScheme: 'dark',
    entries: { [key]: '{"theme":"porcelain","appearance":"unknown"}', [oldKey]: 'ink' } },
  { name: 'ink light', theme: 'ink', appearance: 'light', mode: 'light', colorScheme: 'dark' },
  { name: 'ink dark', theme: 'ink', appearance: 'dark', mode: 'dark', colorScheme: 'light' },
  { name: 'tech', theme: 'tech', appearance: 'light', mode: 'dark', colorScheme: 'light' },
  { name: 'system dark', theme: 'ink', appearance: 'system', mode: 'dark', colorScheme: 'dark' },
  { name: 'ink light reduced-motion', theme: 'ink', appearance: 'light', mode: 'light', colorScheme: 'dark', reducedMotion: 'reduce' },
  { name: 'tech reduced-motion', theme: 'tech', appearance: 'system', mode: 'dark', colorScheme: 'light', reducedMotion: 'reduce' },
]) {
  test(`${variant.name} applies the correct first color scheme and passes rendered contrast`, async (t) => {
    let release
    const startup = new Promise((resolve) => { release = resolve })
    t.after(() => release())
    const { theme, appearance, mode, colorScheme, reducedMotion } = variant
    const page = await fixture(t, {
      entries: variant.entries ?? { [key]: JSON.stringify({ theme, appearance }), [oldKey]: theme === 'tech' ? 'ink' : 'tech' },
      colorScheme, reducedMotion, startup,
    })
    try {
      const cover = page.locator('#lxq-boot')
      await cover.waitFor()
      await frames(page)
      assert.deepEqual(await snapshot(page), { theme, appearance, mode, attribute: theme === 'ink' ? null : theme, scheme: mode })
      // Vue 尚未启动时 #app 只含 index.html 的无脚本访问说明。
      assert.deepEqual(await page.locator('#app').evaluate(node => [...node.children].map(el => el.tagName)), ['NOSCRIPT'])
      release()
      await hydrated(page)
      assert.deepEqual(await snapshot(page), { theme, appearance, mode, attribute: theme === 'ink' ? null : theme, scheme: mode })
      await page.locator('.job-card__title').waitFor()
      const startupSamples = await page.evaluate(() => window.themeBootFrames)
      assert.ok(startupSamples.some((sample) => sample.boot))
      assert.ok(startupSamples.some((sample) => !sample.boot))
      if (theme === 'cloud') {
        assert.deepEqual(startupSamples[0].color, mode === 'dark' ? [16, 26, 43, 255] : [243, 247, 255, 255])
      }
      if (theme === 'porcelain') {
        assert.deepEqual(startupSamples[0].color, mode === 'dark' ? [13, 13, 17, 255] : [247, 247, 250, 255])
      }
      for (const sample of startupSamples) {
        assert.equal(sample.theme, theme)
        assert.equal(sample.mode, mode)
        assert.equal(sample.color[3], 255, JSON.stringify(sample))
        assert.ok(mode === 'dark' ? relativeLuminance(sample.color) < 0.18 : relativeLuminance(sample.color) > 0.6, JSON.stringify(sample))
      }
      await page.keyboard.press('Tab')
      await page.locator('.site-header__theme-control').focus()
      t.diagnostic(await measure(page, checks))
      for (const tone of ['success', 'error', 'warning', 'info']) {
        await page.evaluate(async tone => {
          const { default: feedback } = await import('/src/utils/feedback.js')
          feedback.closeAll()
          feedback[tone]('操作提示对比度', 0)
        }, tone)
        const card = `.feedback-card[data-tone="${tone}"]:not([inert])`
        await page.locator(card).waitFor()
        t.diagnostic(await measure(page, [
          { label: `${tone} 正文`, selector: card + ' .feedback-copy', minimum: 4.5 },
          { label: '状态图标', selector: card + ' .feedback-mark', minimum: 3 },
          { label: '关闭按钮', selector: card + ' .feedback-close', minimum: 3 },
        ]))
      }
      if (variant.name === 'porcelain light' || variant.name === 'porcelain dark') {
        await page.goto(`${run.baseUrl}/login`, { waitUntil: 'commit' })
        const submit = page.locator('.login-form__submit')
        await submit.waitFor()
        await page.waitForFunction(() => !document.querySelector('.login-form__submit').disabled)
        t.diagnostic(await measure(page, [
          { label: '门户登录主按钮', selector: '.login-form__submit', minimum: 4.5 },
          { label: '登录占位', selector: '#login-username', pseudo: '::placeholder', minimum: 4.5 },
        ]))
      }
    } finally {
      release()
    }
  })
}

async function expectMode(page, theme, appearance, mode) {
  await page.waitForFunction(({ theme, appearance, mode }) => {
    const html = document.documentElement
    return (html.dataset.portalTheme || 'ink') === theme && html.dataset.appearance === appearance && html.dataset.resolvedAppearance === mode
  }, { theme, appearance, mode })
  assert.deepEqual(await snapshot(page), { theme, appearance, mode, attribute: theme === 'ink' ? null : theme, scheme: mode })
}

async function portalPreferences(page) {
  await page.getByRole('button', { name: '更多服务', exact: true }).click()
  await page.getByRole('button', { name: '外观设置', exact: true }).click()
  return page.getByRole('region', { name: '外观设置' })
}

for (const [source, entries, appearance, mode] of [
  ['legacy ink', { [oldKey]: 'ink' }, 'system', 'light'],
  ['legacy tech', { [oldKey]: 'tech' }, 'system', 'light'],
  ['legacy porcelain', { [oldKey]: 'porcelain' }, 'system', 'light'],
  ['v1 ink', { [previousKey]: '{"theme":"ink","appearance":"dark"}' }, 'dark', 'dark'],
  ['v1 tech', { [previousKey]: '{"theme":"tech","appearance":"light"}', [oldKey]: 'tech' }, 'light', 'light'],
  ['v1 porcelain', { [previousKey]: '{"theme":"porcelain","appearance":"system"}' }, 'system', 'light'],
  ['malformed v2', { [key]: '{', [previousKey]: '{"theme":"ink","appearance":"dark"}' }, 'dark', 'dark']
]) {
  test(`${source} starts on Cloud before hydration and keeps later choices`, async (t) => {
    let release
    const held = new Promise((resolve) => { release = resolve })
    t.after(() => release())
    const page = await fixture(t, { entries, startup: held, reducedMotion: 'reduce' })
    try {
      await page.locator('#lxq-boot').waitFor()
      await expectMode(page, 'cloud', appearance, mode)
      release()
      await hydrated(page)
      await expectMode(page, 'cloud', appearance, mode)
      assert.deepEqual(await page.evaluate(key => JSON.parse(localStorage.getItem(key)), key), { theme: 'cloud', appearance })
      const preferences = await portalPreferences(page)
      await preferences.getByRole('button', { name: '水墨', exact: true }).click()
      await expectMode(page, 'ink', appearance, mode)
      await page.reload({ waitUntil: 'domcontentloaded' })
      await hydrated(page)
      await expectMode(page, 'ink', appearance, mode)
      assert.equal(await page.evaluate(key => localStorage.getItem(key), previousKey), entries[previousKey] ?? null)
      assert.equal(await page.evaluate(key => localStorage.getItem(key), oldKey), entries[oldKey] ?? null)
    } finally {
      release()
    }
  })
}

test('the actual portal appearance controls work when preference storage is denied and motion is reduced', async (t) => {
  const page = await fixture(t, { disabled: true, colorScheme: 'light', reducedMotion: 'reduce' })
  await expectMode(page, 'cloud', 'light', 'light')
  const preferences = await portalPreferences(page)
  const scheme = preferences.getByRole('group', { name: '明暗' })
  await scheme.getByRole('button', { name: '深色', exact: true }).click()
  await expectMode(page, 'cloud', 'dark', 'dark')
  const palettes = preferences.getByRole('group', { name: '配色' })
  await palettes.getByRole('button', { name: '科技', exact: true }).click()
  await expectMode(page, 'tech', 'dark', 'dark')
  assert.equal(await scheme.getByRole('button', { name: '浅色', exact: true }).isDisabled(), true)
  await palettes.getByRole('button', { name: '水墨', exact: true }).click()
  await expectMode(page, 'ink', 'dark', 'dark')
  await palettes.getByRole('button', { name: '轻白', exact: true }).click()
  await expectMode(page, 'porcelain', 'dark', 'dark')
  assert.deepEqual(await page.evaluate(() => window.appearanceTransitions), [])
  assert.deepEqual(await page.evaluate(([current, legacy]) => [localStorage[current] ?? null, localStorage[legacy] ?? null], [key, oldKey]), [null, null])
})

test('system changes animate ink and porcelain, while tech preserves the independent preference', async (t) => {
  const page = await fixture(t, { entries: {
    [key]: JSON.stringify({ theme: 'ink', appearance: 'system' }),
    'lxq-portal-decoration': 'on', 'lxq-ambient-paused': '1',
  } })
  await expectMode(page, 'ink', 'system', 'light')
  await page.emulateMedia({ colorScheme: 'dark' })
  await expectMode(page, 'ink', 'system', 'dark')
  await page.waitForFunction(() => window.appearanceTransitions.length === 1 && window.appearanceTransitions[0].ready &&
    window.appearanceTransitions[0].done && !document.documentElement.hasAttribute('data-appearance-ripple'))
  const readStatusColors = () => page.evaluate(() => ['success', 'warning', 'danger', 'info'].map((status) =>
    getComputedStyle(document.documentElement).getPropertyValue(`--portal-${status}`).trim()))
  const darkInkStatuses = await readStatusColors()

  await page.locator('.site-header__theme-control').click()
  await expectMode(page, 'tech', 'system', 'dark')
  await page.waitForFunction(() => window.appearanceTransitions.length === 2 && window.appearanceTransitions[1].done)
  assert.deepEqual(await readStatusColors(), darkInkStatuses)
  await page.emulateMedia({ colorScheme: 'light' })
  await frames(page, 6)
  await expectMode(page, 'tech', 'system', 'dark')
  assert.equal(await page.evaluate(() => window.appearanceTransitions.length), 2)
  await page.locator('.site-header__theme-control').click()
  await expectMode(page, 'porcelain', 'system', 'light')
  await page.waitForFunction(() => window.appearanceTransitions.length === 3 && window.appearanceTransitions[2].done)
  await page.emulateMedia({ colorScheme: 'dark' })
  await expectMode(page, 'porcelain', 'system', 'dark')
  await page.waitForFunction(() => window.appearanceTransitions.length === 4 && window.appearanceTransitions[3].ready &&
    window.appearanceTransitions[3].done && !document.documentElement.hasAttribute('data-appearance-ripple'))
  const saved = await page.evaluate((key) => ({
    preference: JSON.parse(localStorage.getItem(key)),
    decoration: localStorage.getItem('lxq-portal-decoration'),
    paused: localStorage.getItem('lxq-ambient-paused'),
  }), key)
  assert.deepEqual(saved, { preference: { theme: 'porcelain', appearance: 'system' }, decoration: 'on', paused: '1' })
})

test('cloud follows system changes without losing the saved theme', async (t) => {
  const preference = { theme: 'cloud', appearance: 'system' }
  const page = await fixture(t, { entries: { [key]: JSON.stringify(preference) } })
  await expectMode(page, 'cloud', 'system', 'light')
  await page.emulateMedia({ colorScheme: 'dark' })
  await expectMode(page, 'cloud', 'system', 'dark')
  await page.waitForFunction(() => window.appearanceTransitions.length === 1 && window.appearanceTransitions[0].done &&
    !document.documentElement.hasAttribute('data-appearance-ripple'))
  assert.deepEqual(await page.evaluate(key => JSON.parse(localStorage.getItem(key)), key), preference)
})

for (const theme of ['ink', 'porcelain']) {
  test(`admin preserves ${theme} appearance when returning to the portal`, async (t) => {
    const page = await fixture(t, { admin: true, reducedMotion: 'reduce', entries: {
      [key]: JSON.stringify({ theme, appearance: 'light' }),
    } })
    const control = { label: '后台主要操作', selector: 'button.el-button--primary.is-plain', minimum: 4.5 }
    await expectMode(page, theme, 'light', 'light')
    if (theme === 'porcelain') t.diagnostic(await measure(page, [control]))
    await page.getByRole('button', { name: /账号菜单/ }).click()
    await page.getByText('布局设置', { exact: true }).click()
    const drawer = page.getByRole('dialog', { name: '布局设置' })
    const panelSurface = () => drawer.evaluate(async (node) => {
      const backgroundTransitions = node.getAnimations().filter((animation) => animation.transitionProperty === 'background-color')
      await Promise.allSettled(backgroundTransitions.map((animation) => animation.finished))
      return {
        background: getComputedStyle(node).backgroundColor,
        nested: Boolean(node.closest('.app-main')),
      }
    })
    if (theme === 'porcelain') assert.deepEqual(await panelSurface(), { background: 'rgb(255, 255, 255)', nested: false })
    await drawer.getByRole('group', { name: '明暗' }).getByRole('button', { name: '深色', exact: true }).click()
    await expectMode(page, theme, 'dark', 'dark')
    if (theme === 'porcelain') assert.deepEqual(await panelSurface(), { background: 'rgb(29, 28, 36)', nested: false })
    t.diagnostic(await measure(page, [control]))
    await page.goto(`${run.baseUrl}/jobs`, { waitUntil: 'commit' })
    await hydrated(page)
    await expectMode(page, theme, 'dark', 'dark')
  })
}

for (const appearance of ['light', 'dark']) {
  test(`porcelain ${appearance} keeps floating assistant history and highlighted code readable`, async (t) => {
    const page = await fixture(t, { reducedMotion: 'reduce', entries: {
      [key]: JSON.stringify({ theme: 'porcelain', appearance }),
    } })
    await page.context().addCookies([{ name: 'Admin-Token', value: 'contrast-assistant-fixture', url: run.baseUrl }])
    await page.route('**/ai/assistant/v1/sessions', (route) => route.fulfill({
      json: { code: 200, data: [{ id: 7, sessionName: '对比度测试会话' }] },
    }))
    await page.route('**/ai/assistant/v1/sessions/7/messages', (route) => route.fulfill({
      json: { code: 200, data: [{ id: 1, role: 'assistant',
        content: ['```javascript', 'const example = true;', '// 示例注释', '```'].join('\n'),
      }] },
    }))
    await page.goto(`${run.baseUrl}/jobs`, { waitUntil: 'commit' })
    await hydrated(page)
    await page.getByRole('button', { name: /打开小云悬浮助手/ }).press('Enter')
    const panel = page.getByRole('dialog', { name: '小云悬浮助手' })
    await panel.getByRole('button', { name: '历史对话' }).click()
    await panel.locator('.hljs-keyword').waitFor()
    await panel.locator('.floating-ai-history__item.is-active').waitFor()
    t.diagnostic(await measure(page, [
      { label: '当前会话', selector: '.floating-ai-history__item.is-active', minimum: 4.5 },
      { label: '代码关键字', selector: '.floating-ai-panel .hljs-keyword', minimum: 4.5 },
      { label: '代码注释', selector: '.floating-ai-panel .hljs-comment', minimum: 4.5 },
      { label: '复制按钮', selector: '.floating-ai-panel .ai-code__bar button', minimum: 4.5 },
    ]))
    await panel.locator('.ai-code__bar button').hover()
    t.diagnostic(await measure(page, [
      { label: '复制按钮悬停', selector: '.floating-ai-panel .ai-code__bar button', minimum: 4.5 },
    ]))
  })
}
