import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'
import { installPortalMotionFixtures } from './motion-regression-portal.mjs'

let run
before(async () => { run = await startBrowserTestServer('music-dock') })
after(async () => {
  await run?.browser.close()
  await run?.server.close()
})

const config = { enabled: true, playlists: ['11'], quality: 'standard' }
const playlist = {
  id: '11', name: '雨天书房', tracks: [{
    id: '1', title: '雨后', artists: [{ id: '10', name: '测试音乐人' }],
    album: { id: '20', name: '春日纪行', cover: '/statics/motion-fixture-cover.svg' },
    durationMs: 20_000, access: 'free', playable: true, stream: '/api/music/public/test-audio.wav', lyrics: ''
  }]
}

function testAudio() {
  const audio = Buffer.alloc(44 + 8000 * 2 * 20)
  audio.write('RIFF', 0)
  audio.writeUInt32LE(audio.length - 8, 4)
  audio.write('WAVEfmt ', 8)
  audio.writeUInt32LE(16, 16)
  audio.writeUInt16LE(1, 20) // PCM
  audio.writeUInt16LE(1, 22) // 单声道
  audio.writeUInt32LE(8000, 24)
  audio.writeUInt32LE(16000, 28)
  audio.writeUInt16LE(2, 32)
  audio.writeUInt16LE(16, 34)
  audio.write('data', 36)
  audio.writeUInt32LE(audio.length - 44, 40)
  return audio
}

test('music page opens the account, refreshes membership and seeks the shared player', async (t) => {
  const page = await run.browser.newPage({ reducedMotion: 'reduce', timezoneId: 'America/New_York' })
  t.after(() => page.close())
  const context = page.context()
  await installPortalMotionFixtures(context, { baseUrl: run.baseUrl })
  await context.route('https://fonts.googleapis.com/**', route => route.fulfill({ contentType: 'text/css', body: '' }))
  const account = { serviceEnabled: true, bindable: true, bound: true, provider: 'netease', providerUserId: '42',
    providerName: '网易云音乐', nickname: '浮生若梦凉如初', status: '0' }
  let membership = { member: true, expiresAt: Date.parse('2099-06-18T23:59:00+08:00') }
  const respond = (route, data) => route.fulfill({ json: { code: 200, data } })
  await context.route(/\/api\/music\/account(?:\/refresh)?(?:\?|$)/, route => respond(route, account))
  await context.route('**/api/music/account/membership?provider=netease', route =>
    membership ? respond(route, { providerUserId: '42', ...membership }) : route.abort())
  await page.goto(`${run.baseUrl}/music`, { waitUntil: 'commit' })
  const panel = page.locator('.music-page__account')
  const badge = panel.locator('.music-account__badge')
  await badge.filter({ hasText: 'VIP 会员' }).waitFor()
  assert.match(await panel.innerText(), /2099年6月18日 23:59 到期/)
  await page.evaluate(async (track) => {
    const { getLxqMusicPlayer } = await import('/src/screen/features/music-player/musicSource.js')
    getLxqMusicPlayer().setQueue([track], 0)
  }, playlist.tracks[0])
  const slider = page.getByRole('slider', { name: '播放进度' })
  await slider.press('ArrowRight')
  assert.equal(await slider.getAttribute('aria-valuetext'), '0:01，共 0:20')
  assert.equal(await page.evaluate(async () =>
    (await import('/src/screen/features/music-player/musicSource.js')).getLxqMusicPlayer().state.time), 1)
  await slider.press('End')
  assert.equal(await slider.getAttribute('aria-valuetext'), '0:20，共 0:20')
  await slider.press('Home')
  assert.equal(await slider.getAttribute('aria-valuetext'), '0:00，共 0:20')
  const box = await slider.boundingBox()
  await slider.click({ position: { x: box.width / 2, y: box.height / 2 } })
  assert.equal(await slider.getAttribute('aria-valuetext'), '0:10，共 0:20')
  await panel.locator('summary').click()
  assert.equal(await badge.isVisible(), false)
  await panel.locator('summary').click()
  await page.setViewportSize({ width: 360, height: 800 })
  assert.ok(await page.locator('.music-page__playing').evaluate(el => el.scrollWidth <= el.clientWidth))
  const refresh = panel.getByRole('button', { name: '刷新登录' })
  for (const [value, text] of [
    [{ member: false, expiresAt: Date.parse('2020-01-01T16:00:00Z') }, '会员已过期'],
    [{ member: false }, '非会员'],
    [{ member: true }, 'VIP 会员'],
    [null, '会员状态未知']
  ]) {
    membership = value
    await refresh.click()
    await badge.filter({ hasText: text }).waitFor()
    assert.equal(await panel.locator('.music-account__expiry').count(), value?.expiresAt ? 1 : 0)
  }
  account.status = '2'
  await refresh.click()
  await panel.getByRole('button', { name: '重新扫码' }).waitFor()
  assert.equal(await badge.count(), 0)
})

async function scrollTo(page, top) {
  await page.evaluate((top) => window.scrollTo({ top, behavior: 'instant' }), top)
  await page.waitForFunction((top) => Math.abs(window.scrollY - top) < 1, top)
  await page.evaluate(() => new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve))))
}

for (const { appearance, accent, onAccent, accentHover, link, text } of [
  { appearance: 'light', accent: 'rgb(115, 87, 246)', onAccent: 'rgb(255, 255, 255)', accentHover: 'rgb(98, 69, 232)',
    link: 'rgb(90, 63, 217)', text: 'rgb(22, 21, 29)' },
  { appearance: 'dark', accent: 'rgb(139, 116, 255)', onAccent: 'rgb(18, 17, 24)', accentHover: 'rgb(160, 141, 255)',
    link: 'rgb(196, 184, 255)', text: 'rgb(243, 242, 248)' },
]) {
  test(`porcelain ${appearance} uses accent music actions and a readable expired QR overlay`, async (t) => {
    const page = await run.browser.newPage({ reducedMotion: 'reduce' })
    t.after(() => page.close())
    const context = page.context()
    await installPortalMotionFixtures(context, { baseUrl: run.baseUrl })
    await context.route('https://fonts.googleapis.com/**', (route) => route.fulfill({ contentType: 'text/css', body: '' }))
    await context.addInitScript((appearance) => localStorage.setItem('lxq-portal-appearance:v2',
      JSON.stringify({ theme: 'porcelain', appearance })), appearance)
    await context.route('**/screen-api/api/music/player/playlists/11', (route) =>
      route.fulfill({ json: { code: 200, data: playlist } }))
    await context.route((url) => url.pathname.endsWith('/api/music/account/qrcode'), (route) =>
      route.fulfill({ json: { code: 200, data: { key: 'fixture', url: 'about:blank' } } }))
    await context.route((url) => url.pathname.endsWith('/api/music/account/qrcode/check'), (route) =>
      route.fulfill({ json: { code: 200, data: { status: 'EXPIRED', message: '二维码已过期' } } }))
    await page.goto(`${run.baseUrl}/music?account=netease`, { waitUntil: 'commit' })
    const search = page.getByRole('button', { name: '搜索', exact: true })
    await search.waitFor()
    assert.equal(await search.isDisabled(), true)
    await page.getByRole('searchbox', { name: '搜索音乐' }).fill('雨后')
    const colors = (button) => button.evaluate((node) => {
      const style = getComputedStyle(node)
      return [style.backgroundColor, style.color]
    })
    await page.getByRole('button', { name: /雨天书房/ }).click()
    const play = page.getByRole('button', { name: '播放全部' })
    await page.waitForFunction(() => document.querySelector('.music-page__primary')?.disabled === false)
    assert.deepEqual(await colors(search), [accent, onAccent])
    assert.deepEqual(await colors(play), [accent, onAccent])
    await play.hover()
    await page.waitForFunction((background) => {
      const button = document.querySelector('.music-page__primary')
      return button?.matches(':hover') && getComputedStyle(button).backgroundColor === background
    }, accentHover)
    assert.deepEqual(await colors(play), [accentHover, onAccent])

    const bind = page.getByRole('button', { name: '扫码绑定' })
    await bind.click()
    const qr = page.getByRole('dialog', { name: '网易云音乐扫码登录' })
    await qr.waitFor()
    assert.equal(await qr.getByRole('link', { name: '在客户端中打开登录链接' })
      .evaluate((node) => getComputedStyle(node).color), link)
    const reload = qr.getByRole('button', { name: '二维码已过期，点击刷新' })
    await reload.waitFor()
    const [background, foreground] = await colors(reload)
    assert.notEqual(background, 'rgba(0, 0, 0, 0)')
    assert.equal(foreground, text)
    await page.keyboard.press('Escape')
    await qr.waitFor({ state: 'hidden' })
  })
}

test('chat shares use the site queue without changing direct URLs or letting a stale lookup take over', async (t) => {
  const page = await run.browser.newPage()
  // 云朵首页自带播放器卡片，这里专门覆盖未初始化播放器时首次收到分享的场景。
  await page.addInitScript(() => localStorage.setItem('lxq-portal-appearance:v2', JSON.stringify({ theme: 'porcelain', appearance: 'system' })))
  t.after(() => page.close())
  const context = page.context()
  await installPortalMotionFixtures(context, { baseUrl: run.baseUrl })
  await context.route('https://fonts.googleapis.com/**', (route) => route.fulfill({ contentType: 'text/css', body: '' }))

  const directPath = '/shared-test.wav?quality=source&sig=fixture'
  const directUrl = new URL(directPath, run.baseUrl).href
  const signedPath = '/api/music/stream/27808770?sign=fixture'
  const wav = testAudio()
  const serveAudio = (route) => route.fulfill({ body: wav, contentType: 'audio/wav' })
  await context.route(directUrl, serveAudio)
  await context.route('**/screen-api/api/music/stream/27808770?*', serveAudio)
  let releaseLookup
  const lookupGate = new Promise(resolve => { releaseLookup = resolve })
  t.after(releaseLookup)
  let lookups = 0
  const trackPath = '**/screen-api/api/music/player/tracks/27808770?*'
  await context.route(trackPath, async (route) => {
    assert.equal(route.request().headers().authorization, 'Bearer portal-motion-fixture')
    assert.equal(new URL(route.request().url()).searchParams.get('checkPlayback'), 'true')
    if (++lookups === 1) await lookupGate
    await route.fulfill({ json: { code: 200, data: {
      id: 27808770, title: 'No.9', artists: [], album: { cover: '' },
      durationMs: 20_000, access: 'free', playable: true, stream: signedPath, lyrics: ''
    } } })
  })

  await page.goto(run.baseUrl, { waitUntil: 'commit' })
  await page.locator('#home-title').waitFor()
  await page.evaluate(async (directUrl) => {
    const { subscribeSharedPlayback, toggleSharedTrack } = await import('/src/screen/features/music-player/musicSource.js')
    subscribeSharedPlayback((state) => { window.sharePlayback = state })
    const shares = { '共享音频': { title: '共享音频', audioUrl: directUrl }, '网易云歌曲': { trackId: '27808770' } }
    for (const [label, share] of Object.entries(shares)) {
      const button = document.createElement('button')
      button.textContent = label
      button.style.cssText = 'position:relative;z-index:200;display:block;'
      button.onclick = () => {
        window.shareRequest = toggleSharedTrack(share).catch((error) => { window.shareError = error.message })
      }
      document.querySelector('main').prepend(button)
    }
  }, directUrl)
  assert.equal(await page.evaluate(() => Boolean(window.__kitePlayer)), false)

  const catalog = page.getByRole('button', { name: '网易云歌曲' })
  const direct = page.getByRole('button', { name: '共享音频', exact: true })
  const firstLookup = page.waitForRequest(trackPath)
  await catalog.click()
  const staleRequest = await firstLookup
  assert.equal(await page.evaluate(() => window.sharePlayback.pendingKey), '27808770')
  await page.evaluate(() => { window.staleShare = window.shareRequest })

  const directRequest = page.waitForRequest(directUrl)
  await direct.click()
  assert.equal((await directRequest).url(), directUrl)
  await page.waitForFunction(() => window.sharePlayback.playing && window.sharePlayback.currentTime > 0)
  releaseLookup()
  await staleRequest.response()
  await page.evaluate(() => window.staleShare)
  assert.match(await page.evaluate(() => window.sharePlayback.key), /^shared-audio:/)
  const player = page.locator('kite-player.site-music-player')
  await player.locator('.bar').getByRole('button', { name: '暂停', exact: true }).click()
  await page.waitForFunction(() => !window.sharePlayback.playing)

  const signedRequest = page.waitForRequest('**/screen-api/api/music/stream/27808770?*')
  await catalog.click()
  assert.match((await signedRequest).url(), /[?&]sign=fixture&quality=/)
  await page.waitForFunction(() => window.sharePlayback.key === '27808770' && window.sharePlayback.playing && window.sharePlayback.currentTime > 0)
  const queue = await page.evaluate(() => window.__kitePlayer.state.queue.map(track => track.title))
  assert.deepEqual(queue, ['共享音频', 'No.9'])
  const pauseStates = await page.evaluate(async () => {
    const { pauseSharedPlayback, subscribeSharedPlayback } = await import('/src/screen/features/music-player/musicSource.js')
    const states = []
    const unsubscribe = subscribeSharedPlayback(state => states.push(state.playing))
    pauseSharedPlayback()
    if (window.sharePlayback.playing) throw new Error('共享播放状态没有立即暂停')
    await new Promise(resolve => requestAnimationFrame(resolve))
    unsubscribe()
    return states
  })
  assert.equal(pauseStates[0], true)
  assert.ok(pauseStates.length > 1 && pauseStates.slice(1).every(playing => !playing))
  await catalog.click()
  await page.waitForFunction(() => window.sharePlayback.playing)
  await catalog.click()
  await page.waitForFunction(() => !window.sharePlayback.playing)
  assert.equal(await page.evaluate(() => window.shareError), undefined)
})

for (const viewport of [{ width: 1440, height: 900 }, { width: 390, height: 844 }]) {
  test(`music player stays in its selected state when scrolling (${viewport.width}px)`, async (t) => {
    const mobile = viewport.width < 500
    const page = await run.browser.newPage({ viewport, hasTouch: mobile, isMobile: mobile, reducedMotion: 'reduce' })
    t.after(() => page.close())
    const context = page.context()
    await installPortalMotionFixtures(context, { baseUrl: run.baseUrl, guest: true })
    await context.route('https://fonts.googleapis.com/**', (route) => route.fulfill({ contentType: 'text/css', body: '' }))
    await context.route('**/screen-api/api/music/public/config', (route) => route.fulfill({ json: { code: 200, data: config } }))
    await context.route('**/screen-api/api/music/public/playlists/11', (route) => route.fulfill({ json: { code: 200, data: playlist } }))
    await context.route('**/screen-api/api/music/public/test-audio.wav*', (route) =>
      route.fulfill({ body: testAudio(), contentType: 'audio/wav' }))
    const host = page.locator('kite-player.site-music-player')
    const bar = host.locator('.kp[data-mode="bar"] .bar')
    const dockControl = host.getByRole('button', { name: '收起到页面边缘' })
    const restore = page.getByRole('button', { name: '恢复音乐播放器' })

    await page.goto(run.baseUrl, { waitUntil: 'commit' })
    if (mobile) await host.locator('.bar .disc').click()
    await dockControl.waitFor()
    await page.locator('#home-title').waitFor()
    await page.locator('#lxq-boot').waitFor({ state: 'detached' })
    await page.addStyleTag({ content: '#portal-main { min-height: calc(100dvh + 760px); }' })
    await page.waitForFunction(() => document.documentElement.scrollHeight >= innerHeight + 700)
    await page.evaluate(() => new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve))))
    await scrollTo(page, 700)
    assert.ok(await bar.isVisible())
    await scrollTo(page, 0)
    assert.ok(await bar.isVisible())

    await bar.getByRole('button', { name: '播放', exact: true }).click()
    const pause = bar.getByRole('button', { name: '暂停', exact: true })
    await pause.waitFor()
    await dockControl.click()
    await restore.waitFor()
    await host.waitFor({ state: 'detached' })
    const position = await restore.boundingBox()
    assert.equal(position.x, 0)
    await scrollTo(page, 700)
    assert.deepEqual(await restore.boundingBox(), position)
    await scrollTo(page, 0)

    await restore.click()
    await pause.waitFor()
    await dockControl.click()
    await page.reload({ waitUntil: 'commit' })
    await restore.waitFor()
    await host.waitFor({ state: 'detached' })
    await restore.click()
    await bar.waitFor()
    await restore.waitFor({ state: 'detached' })
  })
}

for (const theme of ['porcelain', 'cloud']) {
  test(`${theme} player shares its moving background with sound quality choices and queue rows inside the shadow root`, async (t) => {
    const page = await run.browser.newPage({ viewport: { width: 1440, height: 900 } })
    await page.addInitScript(value => localStorage.setItem('lxq-portal-appearance:v2', JSON.stringify({ theme: value, appearance: 'system' })), theme)
    t.after(() => page.close())
    const context = page.context()
    await installPortalMotionFixtures(context, { baseUrl: run.baseUrl, guest: true })
    await context.route('https://fonts.googleapis.com/**', (route) => route.fulfill({ contentType: 'text/css', body: '' }))
    await context.route('**/screen-api/api/music/public/config', (route) =>
      route.fulfill({ json: { code: 200, data: { ...config, quality: 'hires' } } }))
    await context.route('**/screen-api/api/music/public/playlists/11', (route) =>
      route.fulfill({ json: { code: 200, data: { ...playlist, tracks: [
        ...playlist.tracks,
        { ...playlist.tracks[0], id: '2', title: '夜色' },
        { ...playlist.tracks[0], id: '3', title: '微风' }
      ] } } }))
    await context.route('**/screen-api/api/music/public/test-audio.wav*', (route) =>
      route.fulfill({ body: testAudio(), contentType: 'audio/wav' }))

    const host = page.locator('kite-player.site-music-player')
    await page.goto(run.baseUrl, { waitUntil: 'commit' })
    await host.locator('.bar').waitFor()
    assert.equal(await host.getAttribute('theme'), 'light')

    async function dragBy(selector, point, offset) {
      const locator = host.locator(selector)
      const before = await locator.boundingBox()
      await page.mouse.move(before.x + point.x, before.y + point.y)
      await page.mouse.down()
      await page.mouse.move(before.x + point.x + offset.x, before.y + point.y + offset.y, { steps: 10 })
      await page.mouse.up()
      await page.waitForFunction(({ selector, x, y }) => {
        const element = document.querySelector('kite-player').shadowRoot.querySelector(selector)
        const box = element.getBoundingClientRect()
        return Math.abs(box.x - x) < 2 && Math.abs(box.y - y) < 2
      }, { selector, x: before.x + offset.x, y: before.y + offset.y })
    }

    await dragBy('.bar', { x: 105, y: 35 }, { x: 105, y: -38 })
    await host.locator('.bar .disc').click()
    const volume = host.getByRole('slider', { name: '音量' })
    const initialVolume = Number(await volume.inputValue())
    await volume.press('ArrowLeft')
    assert.ok(Number(await volume.inputValue()) < initialVolume)

    await host.getByRole('button', { name: /^音质/ }).click()
    const qualityMenu = host.getByRole('menu')
    const stage = host.locator('.stage')
    const stageBackground = () => stage.locator('.stage-amb').evaluate((element) => getComputedStyle(element).backgroundColor)
    const menuColors = () => qualityMenu.evaluate((element) => ({
      background: getComputedStyle(element).backgroundColor,
      selected: getComputedStyle(element.querySelector('[aria-checked="true"]')).color
    }))

    assert.equal(await stageBackground(), 'rgb(255, 255, 255)')
    assert.deepEqual(await menuColors(), { background: 'rgb(255, 255, 255)', selected: theme === 'cloud' ? 'rgb(33, 92, 204)' : 'rgb(90, 63, 217)' })

    async function expectAlignment(group, option, pseudo = '::after') {
      const groupEl = await group.elementHandle()
      const optionEl = await option.elementHandle()
      await page.waitForFunction(({ group, option, pseudo }) => {
        const style = getComputedStyle(group, pseudo)
        const y = new DOMMatrixReadOnly(style.transform).m42
        return Number(style.opacity) > .99 && Math.abs(y - option.offsetTop) < 1
      }, { group: groupEl, option: optionEl, pseudo })
    }

    const checked = qualityMenu.getByRole('menuitemradio', { checked: true })
    await expectAlignment(qualityMenu, checked, '::before')
    const otherQuality = qualityMenu.getByRole('menuitemradio', { checked: false }).last()
    await otherQuality.hover()
    await expectAlignment(qualityMenu, otherQuality)
    await expectAlignment(qualityMenu, checked, '::before')
    await page.keyboard.press('Escape')
    await qualityMenu.waitFor({ state: 'hidden' })
    await dragBy('.stage', { x: 96, y: 28 }, { x: 50, y: -26 })

    await stage.getByRole('button', { name: '播放列表', exact: true }).click()
    const queue = host.getByRole('dialog', { name: '播放列表' }).locator('.list')
    const second = queue.getByRole('listitem').filter({ hasText: '夜色' })
    const third = queue.getByRole('listitem').filter({ hasText: '微风' })
    const first = queue.getByRole('listitem').filter({ hasText: '雨后' })
    await second.hover()
    await expectAlignment(queue, second)
    await third.hover()
    await expectAlignment(queue, third)
    await expectAlignment(queue, first, '::before')
    await third.click()
    await expectAlignment(queue, third, '::before')
    await page.mouse.move(4, 4)
    await expectAlignment(queue, third, '::before')

    await page.evaluate(async () => {
      const { useThemeStore } = await import('/src/screen/app/store/theme.js')
      useThemeStore().setAppearance('dark')
    })
    await page.waitForFunction(() => document.documentElement.dataset.resolvedAppearance === 'dark')
    const darkSurface = theme === 'cloud' ? 'rgb(25, 39, 62)' : 'rgb(29, 28, 36)'
    assert.equal(await host.getAttribute('theme'), theme === 'cloud' ? 'dark' : 'light')
    assert.equal(await stageBackground(), darkSurface)
    assert.equal(await queue.evaluate((element) => getComputedStyle(element.closest('.sheet')).backgroundColor), darkSurface)
  })
}

test('Android 播放卡只有音浪和柔光循环，暂停环境动效或减少动态效果时都停止', async t => {
  const page = await run.browser.newPage({
    viewport: { width: 390, height: 844 }, hasTouch: true, isMobile: true,
    userAgent: 'Android YunmenhuApp/1.4.1', reducedMotion: 'no-preference'
  })
  t.after(() => page.close())
  await installPortalMotionFixtures(page.context(), { baseUrl: run.baseUrl })
  await page.route('https://fonts.googleapis.com/**', route => route.fulfill({ body: '' }))
  await page.route('**/api/music/public/test-audio.wav*', route =>
    route.fulfill({ body: testAudio(), contentType: 'audio/wav' }))
  await page.goto(run.baseUrl + '/music', { waitUntil: 'commit' })
  await page.locator('.music-page__tabs').waitFor()
  await page.evaluate(async track => {
    const { getLxqMusicPlayer } = await import('/src/screen/features/music-player/musicSource.js')
    getLxqMusicPlayer().setQueue([track], 0)
  }, playlist.tracks[0])
  await page.locator('.music-now__play').tap()
  await page.locator('.music-now__levels.is-visible').waitFor()
  const expectLoops = count => page.waitForFunction(expected =>
    document.getAnimations().filter(a => a.playState === 'running' && a.effect.getTiming().iterations === Infinity).length === expected, count)
  await expectLoops(2)
  for (const flag of ['data-ambient-paused', 'data-ambient-inactive']) {
    await page.evaluate(name => document.documentElement.setAttribute(name, ''), flag)
    await expectLoops(0)
    await page.evaluate(name => document.documentElement.removeAttribute(name), flag)
    await expectLoops(2)
  }
  await page.emulateMedia({ reducedMotion: 'reduce' })
  await expectLoops(0)
  await page.locator('.music-now__play').tap()
  await page.locator('.music-now__levels').waitFor({ state: 'detached' })
})
