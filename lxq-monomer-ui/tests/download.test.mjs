import test from 'node:test'
import assert from 'node:assert/strict'
import jsQR from 'jsqr'
import { startBrowserTestServer } from './browser-test-server.mjs'
import { installPortalMotionFixtures } from './motion-regression-portal.mjs'
import { parseRelease } from '../src/screen/shared/config/appDownload.js'

const release = {
  versionCode: 3, versionName: '1.0.2', size: 10000, minSdk: 24, minAndroid: 'Android 7.0',
  minWebView: 111, sha256: 'd'.repeat(64), publishedAt: '2026-12-17T10:00:00Z',
  changelog: ['测试清单'], apkUrl: 'https://example.com/downloads/yunmenhu-android-v1.0.2-3.apk'
}
test('拒绝来源、文件名、类型或摘要不符合发布协议的清单', () => {
  assert.equal(parseRelease(release).versionCode, 3)
  for (const input of [{ size: 0 }, { versionCode: '3' }, { minSdk: -1 }, { sha256: 'abc' },
    { publishedAt: 'today' }, { changelog: [] }, { changelog: ['x'.repeat(501)] }, { versionName: '1.0.3' },
    { apkUrl: release.apkUrl.replace('example.com', 'example.com.invalid') }]) {
    assert.throws(() => parseRelease({ ...release, ...input }))
  }
})

const pageLink = 'https://example.com/download'
const apkLink = 'https://example.com/downloads/yunmenhu-android-latest.apk'
async function decode(page) {
  const { pixels, width } = await page.locator('canvas[aria-label="安卓手机扫码下载"]').evaluate(el => ({
    pixels: Array.from(el.getContext('2d').getImageData(0, 0, el.width, el.height).data), width: el.width
  }))
  return jsQR(new Uint8ClampedArray(pixels), width, width)?.data
}

for (const target of ['page', 'apk']) {
  test('匿名下载 · 二维码 ' + target + ' 和两个独立复制目标', { timeout: 90000 }, async () => {
    // 清单中的下载域名必须与测试站点相同，避免使用开发服务器的随机端口。
    const previousSite = process.env.VITE_SITE_ORIGIN
    process.env.VITE_SITE_ORIGIN = new URL(pageLink).origin
    process.env.VITE_APP_QR_TARGET = target
    const { browser, server, baseUrl } = await startBrowserTestServer('download-' + target)
    try {
      const context = await browser.newContext({ permissions: ['clipboard-read', 'clipboard-write'] })
      await installPortalMotionFixtures(context, { baseUrl, guest: true })
      let state = 'unpublished'
      await context.route('**/downloads/**', route => {
        if (state === 'unpublished') return route.fulfill({ status: 404 })
        if (route.request().url().endsWith('.json')) return route.fulfill({ json: state === 'bad' ? {} : release })
        return route.fulfill({ status: state === 'missing' ? 404 : 200,
          headers: { 'content-length': '10000', 'content-type': 'application/vnd.android.package-archive' } })
      })
      const page = await context.newPage()
      await page.route('https://fonts.googleapis.com/**', route => route.fulfill({ contentType: 'text/css', body: '' }))
      await page.goto(baseUrl + '/download', { waitUntil: 'domcontentloaded' })
      const card = page.locator('.app-release')
      await card.getByText(/尚未发布/).waitFor()
      assert.equal(await card.locator('a.install').count(), 0)
      for (const [next, text] of [['bad', /格式异常/], ['missing', /安装包缺失/], ['valid', /测试清单/]]) {
        state = next
        await card.getByText('重试').click()
        await card.getByText(text).waitFor()
      }
      assert.equal(await decode(page), target === 'apk' ? apkLink : pageLink)
      assert.equal(await card.locator('.install').getAttribute('href'), apkLink)
      for (const [label, url] of [['复制安装包链接', apkLink], ['复制介绍页链接', pageLink]]) {
        await card.getByText(label).click()
        await card.getByRole('status').waitFor()
        assert.equal(await page.evaluate(() => navigator.clipboard.readText()), url)
      }
      for (const width of [1440, 1024, 768, 430, 412, 390, 360, 320]) {
        await page.setViewportSize({ width, height: 800 })
        assert.equal(await page.evaluate(() => {
          window.scrollTo({ left: 1000, behavior: 'instant' })
          return window.scrollX
        }), 0, '出现横向滚动，视口宽度 ' + width)
        if (width >= 768) assert.ok(await page.locator('.site-header .download-entry').isVisible())
      }
    } finally {
      if (previousSite === undefined) delete process.env.VITE_SITE_ORIGIN
      else process.env.VITE_SITE_ORIGIN = previousSite
      delete process.env.VITE_APP_QR_TARGET
      await browser.close()
      await server.close()
    }
  })
}

test('移动浏览器下载提示与 App 内部边界', { timeout: 90000 }, async () => {
  const { browser, server, baseUrl } = await startBrowserTestServer('download-mobile')
  try {
    for (const [userAgent, expected] of [['Android MicroMessenger/8', '在浏览器中打开'],
      ['Android QQ/9', '在浏览器中打开'], ['iPhone', '仅支持安卓系统'], ['Android Chrome', '尚未发布'],
      ['Android YunmenhuApp/1.0.0', null]]) {
      const context = await browser.newContext({ userAgent, viewport: { width: 360, height: 640 } })
      await installPortalMotionFixtures(context, { baseUrl, guest: true })
      await context.route('**/downloads/**', route => route.fulfill({ status: 404 }))
      const page = await context.newPage()
      if (expected) {
        await page.goto(baseUrl + '/download')
        await page.locator('.app-release').getByText(expected, { exact: false }).waitFor()
        assert.equal(await page.locator('.app-release canvas').count(), 0)
      } else {
        for (const path of ['/admin', '/hr/login', '/admin/index', '/hr', '/download', '/?ssoToken=old']) {
          await page.goto(baseUrl + path)
          await page.locator('#home-title, .vx-now-page').first().waitFor()
          assert.equal(new URL(page.url()).pathname, '/')
          assert.equal(await page.locator('.download-entry, a[href="/download"], a[href="/admin"], a[href="/hr"]').count(), 0)
          assert.ok(!(await context.cookies()).some(c => c.name === 'Admin-Token'))
        }
      }
      await context.close()
    }
  } finally {
    await browser.close()
    await server.close()
  }
})
