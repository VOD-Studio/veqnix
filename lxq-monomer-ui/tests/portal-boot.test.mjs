import assert from 'node:assert/strict'
import { mkdir } from 'node:fs/promises'
import { join } from 'node:path'
import { after, before, test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'

let run

before(async () => {
  run = await startBrowserTestServer('portal-boot')
})

after(async () => {
  await run?.browser.close()
  await run?.server.close()
})

test('the login page mounts while the external font stylesheet is still pending', async (t) => {
  const page = await run.browser.newPage()
  let releaseFont
  const fontGate = new Promise((resolve) => { releaseFont = resolve })
  t.after(async () => {
    releaseFont()
    await page.close()
  })

  await page.route('https://fonts.googleapis.com/**', async (route) => {
    await fontGate
    await route.fulfill({ contentType: 'text/css', body: '' })
  })
  await page.goto(`${run.baseUrl}/login`, { waitUntil: 'commit' })
  await page.getByRole('heading', { name: '登录', exact: true }).waitFor({ timeout: 12_000 })
  assert.equal(await page.locator('#lxq-boot').count(), 0)
})

test('one failed entry script triggers one fresh load of the same page', async (t) => {
  const page = await run.browser.newPage()
  t.after(() => page.close())
  await page.route('https://fonts.googleapis.com/**', (route) => route.abort())
  let entryLoads = 0
  await page.route('**/src/main.js', (route) => ++entryLoads === 1
    ? route.fulfill({ contentType: 'text/html', body: '<!doctype html>' })
    : route.continue())

  await page.goto(`${run.baseUrl}/login?redirect=%2Fchat`, { waitUntil: 'commit' })
  await page.getByRole('heading', { name: '登录', exact: true }).waitFor({ timeout: 12_000 })
  assert.equal(entryLoads, 2)
  assert.equal(new URL(page.url()).searchParams.get('redirect'), '/chat')
})

test('persistent entry failure offers manual retry without a reload loop', async (t) => {
  const page = await run.browser.newPage()
  t.after(() => page.close())
  await page.route('https://fonts.googleapis.com/**', (route) => route.abort())
  let entryLoads = 0
  await page.route('**/src/main.js', async (route) => {
    entryLoads++
    await route.abort()
  })

  await page.goto(`${run.baseUrl}/login`, { waitUntil: 'commit' })
  await page.getByText('页面资源加载失败，请重试。', { exact: true }).waitFor({ timeout: 8_000 })
  assert.equal(entryLoads, 2)
  assert.equal(await page.getByRole('button', { name: '重新加载' }).isVisible(), true)
})

test('a malformed legacy SSO link still opens the login page', async (t) => {
  const page = await run.browser.newPage()
  t.after(() => page.close())
  await page.route('https://fonts.googleapis.com/**', (route) => route.abort())
  await page.addInitScript(() => history.replaceState(null, '', '/login?ssoToken=%E0%A4%A&redirect=%2Fchat'))
  await page.goto(`${run.baseUrl}/login`, { waitUntil: 'commit' })
  await page.getByRole('heading', { name: '登录', exact: true }).waitFor({ timeout: 12_000 })
  const url = new URL(page.url())
  assert.equal(url.searchParams.has('ssoToken'), false)
  assert.equal(url.searchParams.get('redirect'), '/chat')
})

for (const { path, width, theme } of [
  { path: '/login', width: 320, theme: 'porcelain' },
  { path: '/hr/login', width: 320, theme: 'porcelain' },
  { path: '/login', width: 1440, theme: 'ink' },
  { path: '/login', width: 320, theme: 'tech' },
  { path: '/hr/login', width: 390, theme: 'ink' }
]) {
  test(`the captcha fills its frame at ${path} (${width}px, ${theme})`, async (t) => {
    const page = await run.browser.newPage({ viewport: { width, height: 900 }, reducedMotion: 'reduce' })
    t.after(() => page.close())
    await page.addInitScript((mode) => localStorage.setItem('lxq-portal-appearance:v2', JSON.stringify({ theme: mode, appearance: 'system' })), theme)
    await page.route('https://fonts.googleapis.com/**', (route) => route.abort())

    const captchaImage = await page.evaluate(() => {
      const canvas = document.createElement('canvas')
      canvas.width = 130
      canvas.height = 44
      const context = canvas.getContext('2d')
      context.fillStyle = '#f2f2f0'
      context.fillRect(0, 0, canvas.width, canvas.height)
      context.fillStyle = '#171e22'
      context.font = '24px sans-serif'
      context.fillText('6 + 2 = ?', 12, 31)
      return canvas.toDataURL('image/jpeg').split(',')[1]
    })
    await page.route('**/screen-api/code', (route) => route.fulfill({
      json: { code: 200, captchaEnabled: true, uuid: 'captcha-layout-fixture', img: captchaImage },
    }))
    await page.goto(`${run.baseUrl}${path}`, { waitUntil: 'commit' })

    const image = page.getByRole('img', { name: '算式验证码' })
    await image.waitFor({ timeout: 12_000 })
    const layout = await image.evaluate(async (element) => {
      await element.decode()
      const button = element.closest('button')
      const row = button.parentElement
      const inputBounds = row.querySelector('input').getBoundingClientRect()
      const buttonBounds = button.getBoundingClientRect()
      const imageBounds = element.getBoundingClientRect()
      return {
        aspectRatio: element.naturalWidth / element.naturalHeight,
        width: imageBounds.width,
        height: imageBounds.height,
        frameWidth: button.clientWidth,
        frameHeight: button.clientHeight,
        buttonHeight: buttonBounds.height,
        inputHeight: inputBounds.height,
        inputWidth: inputBounds.width,
        overflow: buttonBounds.right - row.getBoundingClientRect().right,
      }
    })
    assert.ok(Math.abs(layout.width - layout.height * layout.aspectRatio) <= 1, 'the frame should match the image aspect ratio')
    assert.ok(Math.abs(layout.width - layout.frameWidth) <= 1 && Math.abs(layout.height - layout.frameHeight) <= 1,
      'the image should fill the button interior')
    assert.ok(Math.abs(layout.buttonHeight - layout.inputHeight) <= 1, 'the captcha and input should align')
    assert.ok(layout.overflow <= 1 && layout.inputWidth >= 75, 'both controls should fit with room to enter the captcha')
    if (theme === 'porcelain' && process.env.LXQ_PORCELAIN_SCREENSHOTS) {
      const output = process.env.LXQ_PORCELAIN_SCREENSHOTS
      await mkdir(output, { recursive: true })
      const pageName = path === '/hr/login' ? 'hr-login' : 'login'
      await page.screenshot({ path: join(output, `porcelain-light-320--${pageName}-captcha.png`), animations: 'disabled' })
    }
  })
}
