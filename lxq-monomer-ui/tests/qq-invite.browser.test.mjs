import assert from 'node:assert/strict'
import test from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'
import { installPortalMotionFixtures } from './motion-regression-portal.mjs'

const users = ['林清', '明月', '陈小雨', '云海'].map((nickName, index) => ({
  userId: 701 + index, userName: ['linqing', 'mingyue', 'chen_xiaoyu_2026', 'yunhai'][index],
  nickName, online: false, qqBound: true
}))

test('QQ 邀请在网页优先调用系统分享，取消时静默，不支持时可复制或网页分享', async t => {
  const { browser, server, baseUrl } = await startBrowserTestServer('qq-invite')
  t.after(async () => { await browser.close(); await server.close() })
  const context = await browser.newContext({ viewport: { width: 1300, height: 780 }, reducedMotion: 'reduce' })
  await installPortalMotionFixtures(context, { baseUrl })
  const ok = (route, data) => route.fulfill({ json: { code: 200, data } })
  await context.route('**/screen-api/api/im/users?*', route => ok(route, { records: users, total: 4, hasMore: false }))
  const targetUrl = baseUrl + '/app/qq-invite?user=501'
  await context.route('**/screen-api/api/im/users/701/qq-invite', route => ok(route, {
    title: '邀请', summary: '一起聊天', targetUrl, imageUrl: baseUrl + '/apple-touch-icon.png', appName: '云门户',
    targetOpenid: 'unexpected', userOpenid: 'unexpected'
  }))
  const page = await context.newPage()
  await page.goto(baseUrl + '/chat')
  await page.getByRole('button', { name: '联系人', exact: true }).first().click()
  const button = page.locator('.contact-row__invite').first()
  await button.waitFor()
  await page.evaluate(() => {
    Object.defineProperty(navigator, 'share', { configurable: true, value: async data => {
      window.shared = data
      if (window.cancel) throw new DOMException('cancelled', 'AbortError')
    } })
  })
  await button.click()
  await page.waitForFunction(() => window.shared)
  assert.deepEqual(await page.evaluate(() => window.shared), { title: '邀请', text: '一起聊天', url: targetUrl })
  await page.evaluate(() => { window.cancel = true })
  await button.click()
  await page.waitForFunction(() => !document.querySelector('.contact-row__invite').disabled)
  assert.equal(await page.getByText('复制邀请链接').count(), 0)
  assert.equal(context.pages().length, 1)
  await page.evaluate(() => Object.defineProperty(navigator, 'share', { value: undefined }))
  await button.click()
  await page.getByText('复制邀请链接').waitFor()
  const url = new URL(await page.getByText('QQ 网页分享').getAttribute('href'))
  assert.equal(url.searchParams.get('url'), targetUrl)
  assert.equal(url.href.includes('unexpected'), false)
})

test('安卓邀请落地页提供 App 唤起和网页登录回跳，桌面端直接进入网页', async t => {
  const { browser, server, baseUrl } = await startBrowserTestServer('qq-landing')
  t.after(async () => { await browser.close(); await server.close() })
  for (const userAgent of ['Android QQ/9.3.90', 'Desktop']) {
    const context = await browser.newContext({ userAgent, viewport: { width: 360, height: 740 } })
    await installPortalMotionFixtures(context, { baseUrl, guest: true })
    const page = await context.newPage()
    await page.goto(baseUrl + '/app/qq-invite?user=701', { waitUntil: 'domcontentloaded' })
    if (userAgent.startsWith('Android')) {
      assert.match(await page.getByText('打开云门户 App').getAttribute('href'), /^com\.lxq\.yunmenhu(\.debug)?:\/\/invite\/chat\?user=701$/)
      await page.evaluate(() => {
        document.querySelector('.open-app').addEventListener('click', e => e.preventDefault())
        Object.defineProperty(navigator, 'clipboard', { value: { writeText: t => { window.copied = t } } })
      })
      await page.getByText('打开云门户 App').click()
      await page.getByText('正在打开云门户…').waitFor()
      await page.getByText('复制邀请链接', { exact: true }).click()
      const href = await page.getByText('换一种方式打开 App').getAttribute('href')
      assert.ok(href.startsWith('intent://' + new URL(baseUrl).host + '/app/qq-invite?user=701#Intent;scheme=https;'))
      assert.ok(href.includes(encodeURIComponent(baseUrl + '/chat?user=701')))
      assert.equal(await page.evaluate(() => window.copied), baseUrl + '/app/qq-invite?user=701')
      await page.getByText('继续使用网页版').click()
    }
    await page.waitForURL(url => url.pathname === '/login')
    assert.equal(new URL(page.url()).searchParams.get('redirect'), '/chat?user=701')
    await context.close()
  }
})
