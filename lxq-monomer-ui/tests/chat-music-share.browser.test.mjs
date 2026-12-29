import assert from 'node:assert/strict'
import { test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'

const account = { userId: 501, userName: 'fixture', nickName: '测试账号', emailVerified: '1' }
const peer = { userId: 701, nickName: '林清' }
const contact = { conversationId: 101, peerUserId: peer.userId, peerNickName: peer.nickName }
const group = { groupId: 18, groupName: '协作项目组', memberCount: 2, myRole: 1 }
const song = { id: '27808770', title: '넘버나인 (No.9) - 舞曲版', artists: [{ name: 'T-ara' }], album: { name: 'Again', cover: '/statics/motion-fixture-cover.svg' }, durationMs: 228_000, access: 'vip' }
const shareUrl = 'https://music.163.com/song?id=27808770'
const content = `分享歌曲：${song.title}\n歌手：T-ara\n时长：3:48\n${shareUrl}`
const draft = '音乐之外还要发这句话'

function wavFixture() {
  const sampleRate = 8000
  const bytes = sampleRate * 8 * 2
  const wave = Buffer.alloc(44 + bytes)
  wave.write('RIFF', 0)
  wave.writeUInt32LE(wave.length - 8, 4)
  wave.write('WAVEfmt ', 8)
  wave.writeUInt32LE(16, 16)
  wave.writeUInt16LE(1, 20)
  wave.writeUInt16LE(1, 22)
  wave.writeUInt32LE(sampleRate, 24)
  wave.writeUInt32LE(sampleRate * 2, 28)
  wave.writeUInt16LE(2, 32)
  wave.writeUInt16LE(16, 34)
  wave.write('data', 36)
  wave.writeUInt32LE(bytes, 40)
  return wave
}

test('群聊和移动端单聊可以从搜索分享歌曲，历史卡片按原 ID 播放', { timeout: 70_000 }, async (t) => {
  const { browser, server, baseUrl } = await startBrowserTestServer('chat-music-share', { channel: 'msedge' })
  t.after(async () => {
    await browser.close()
    await server.close()
  })

  const views = [
    { viewport: { width: 1440, height: 900 }, conversation: group.groupName, query: 'groupId=18', frameType: 'group_message' },
    { viewport: { width: 390, height: 844 }, conversation: peer.nickName, query: 'conversationId=101', frameType: 'message' }
  ]
  for (const view of views) {
    const phone = view.viewport.width < 500
    const page = await browser.newPage({ viewport: view.viewport, isMobile: phone, hasTouch: phone, reducedMotion: 'reduce' })
    const frames = []
    const searches = []
    const trackReads = []
    let preview = true
    const streams = []
    const errors = []
    let allowOldResult
    const oldResultGate = new Promise((resolve) => { allowOldResult = resolve })
    let markOldResultSent
    const oldResultSent = new Promise((resolve) => { markOldResultSent = resolve })
    page.on('pageerror', (error) => errors.push(error.message))
    await page.context().addCookies([{ name: 'Admin-Token', value: 'chat-music-fixture', url: baseUrl }])
    await page.addInitScript(() => localStorage.setItem('im-desktop-notify-dismissed', '1'))
    await page.route('https://fonts.googleapis.com/**', (route) => route.fulfill({ contentType: 'text/css', body: '' }))
    await page.routeWebSocket('**/ws/game', () => {})
    await page.routeWebSocket('**/ws/chat', (socket) => {
      const send = (type, data) => socket.send(JSON.stringify({ type, data }))
      send('ready', { userId: account.userId })
      socket.onMessage((raw) => {
        const frame = JSON.parse(String(raw))
        if (frame.type === 'heartbeat') return send('heartbeat_ack', {})
        if (!['message', 'group_message'].includes(frame.type)) return
        frames.push({
          type: frame.type,
          message: { ...frame.data, msgId: 999, conversationId: contact.conversationId, senderId: account.userId,
            sendTime: new Date().toISOString(), status: 0 }
        })
        send(`${frame.type}_ack`, frames.at(-1).message)
      })
    })
    await page.route('**/statics/motion-fixture-cover.svg', route => route.fulfill({
      contentType: 'image/svg+xml', body: '<svg xmlns="http://www.w3.org/2000/svg" width="40" height="40"><circle r="20" cx="20" cy="20"/></svg>'
    }))
    await page.route(/\/(?:screen-api|dev-api)\//, async (route) => {
      const request = route.request()
      const { pathname, searchParams } = new URL(request.url())
      const path = pathname.replace(/^\/(?:screen-api|dev-api)/, '')
      const reply = (data) => route.fulfill({ json: { code: 200, data } })
      if (path.endsWith('/getInfo')) return reply({ user: account, roles: ['common'], permissions: [] })
      if (path === '/api/im/conversations') return reply([contact])
      if (path === '/api/im/conversations/101') return reply(contact)
      if (path === '/api/im/groups/conversations' || path === '/api/im/groups/contacts') return reply([group])
      if (path === '/api/im/groups/18' || path === '/api/im/groups/18/conversation') return reply(group)
      if (path === '/api/im/groups/18/members') return reply([{ ...account, role: 1 }, { ...peer, role: 3 }])
      if (path.endsWith('/messages')) {
        const historical = [
          '[分享歌曲] 往期分享 - 老歌手\nhttps://music.163.com/song?id=2',
          '这段附言要保留\nhttps://example.test/preview.wav'
        ].map((content, index) => ({
          content, msgId: index + 1, msgType: 1, senderId: peer.userId, sendTime: '2026-12-10T03:00:00Z',
          conversationId: contact.conversationId, groupId: group.groupId
        }))
        return reply({ records: [...historical, ...frames.map(({ message }) => message)], hasMore: false })
      }
      if (path === '/api/music/search') {
        assert.equal(request.headers().authorization, 'Bearer chat-music-fixture')
        const query = Object.fromEntries(searchParams)
        searches.push(query)
        if (query.keyword === '故障') {
          if (searches.filter(({ keyword }) => keyword === '故障').length === 1) {
            return route.fulfill({ json: { code: 500, msg: '曲库暂时不可用' } })
          }
          return reply({ songs: [], total: 0 })
        }
        if (query.keyword === '慢查询') {
          await oldResultGate
          try {
            return await reply({ songs: [{ ...song, id: '3', title: '过期结果' }], total: 1 })
          } finally {
            markOldResultSent()
          }
        }
        if (!phone && query.offset === '0') return reply({ songs: [{ ...song, id: '1', title: '另一首歌' }], total: 2 })
        return reply({ songs: [song], total: phone ? 1 : 2 })
      }
      if (path === '/api/im/link-preview') return route.fulfill({ json: { code: 500, msg: '网页预览暂时不可用' } })
      if (path === '/api/music/player/tracks/2') return reply({
        ...song, id: '2', access: 'paid', playable: false,
        playbackIssue: { code: 'PURCHASE_REQUIRED', message: '这首歌需要在网易云音乐单独购买' }
      })
      if (path === '/api/music/player/tracks/27808770') {
        assert.equal(request.headers().authorization, 'Bearer chat-music-fixture')
        assert.equal(searchParams.get('checkPlayback'), 'true')
        assert.ok(searchParams.get('quality'))
        if (preview) return reply({ ...song, playable: true, trial: true,
          stream: '/api/music/stream/27808770?fixture=preview' })
        trackReads.push(path)
        if (trackReads.length === 1) return reply({
          ...song, access: 'vip', playable: false,
          playbackIssue: { code: 'ACCOUNT_REQUIRED', message: '这首歌需要 VIP 权限，请先绑定网易云音乐账号' }
        })
        const trial = !phone && trackReads.length === 2
        return reply({ ...song, playable: true, access: 'vip', trial,
          stream: '/api/music/stream/27808770?fixture=' + (trial ? 'trial' : 'vip') })
      }
      if (path === '/api/music/stream/27808770') {
        streams.push(searchParams.get('fixture'))
        return route.fulfill({ contentType: 'audio/wav', body: wavFixture() })
      }
      return reply([])
    })

    await page.goto(`${baseUrl}/chat?${view.query}`, { waitUntil: 'domcontentloaded' })
    const draftInput = page.getByRole('textbox', { name: '消息内容' })
    await draftInput.fill(draft)
    if (phone) {
      assert.equal(await page.getByRole('button', { name: '更多聊天功能' }).count(), 0)
      await page.getByRole('group', { name: '聊天工具' }).waitFor()
      assert.equal(await draftInput.inputValue(), draft)
    }
    const trigger = page.getByRole('button', { name: '分享音乐', exact: true })
    await trigger.click()
    const dialog = page.getByRole('dialog', { name: '分享音乐' })
    await dialog.getByText(view.conversation, { exact: true }).waitFor()
    const keyword = dialog.getByRole('searchbox', { name: '搜索歌曲或歌手' })
    await keyword.focus()
    const focus = await keyword.evaluate((input) => {
      const field = getComputedStyle(input.parentElement)
      return [getComputedStyle(input).outlineStyle, field.outlineStyle, field.borderColor === field.color]
    })
    assert.deepEqual(focus, ['none', 'none', true])
    if (!phone) {
      await keyword.fill('故障')
      await dialog.getByText('曲库暂时不可用').waitFor()
      await dialog.getByRole('button', { name: '重试', exact: true }).click()
      await dialog.getByText('没有找到歌曲，试试其他关键词。').waitFor()

      // 组字期间输入的拼音不查询，提交候选文字后才查询。
      await keyword.evaluate((input) => {
        input.dispatchEvent(new CompositionEvent('compositionstart', { bubbles: true }))
        input.value = 'manchaxun'
        input.dispatchEvent(new InputEvent('input', { bubbles: true, isComposing: true }))
      })
      await new Promise((resolve) => setTimeout(resolve, 350))
      assert.ok(!searches.some(({ keyword }) => keyword === 'manchaxun'))
      const oldSearch = page.waitForRequest((request) => new URL(request.url()).searchParams.get('keyword') === '慢查询')
      await keyword.evaluate((input) => {
        input.value = '慢查询'
        input.dispatchEvent(new CompositionEvent('compositionend', { bubbles: true, data: '慢查询' }))
      })
      await oldSearch
    }
    await keyword.fill('T-ara')
    if (!phone) {
      const moreSongs = dialog.getByRole('button', { name: '加载更多' })
      await moreSongs.waitFor()
      allowOldResult()
      await oldResultSent
      assert.equal(await dialog.getByText('过期结果', { exact: true }).count(), 0)
      await keyword.press('Enter')
      await moreSongs.click()
    }
    const result = dialog.getByRole('listitem').filter({ hasText: song.title })
    await result.getByText('T-ara · Again · VIP 曲目', { exact: true }).waitFor()
    assert.equal(await result.locator('.music-share-dialog__cover img').count(), 1)
    await result.getByRole('button', { name: `试听 ${song.title}`, exact: true }).click()
    await result.getByRole('button', { name: `暂停试听 ${song.title}`, exact: true }).click()
    assert.equal(frames.length, 0)
    assert.deepEqual(streams.splice(0), ['preview'])
    preview = false
    await result.getByRole('button', { name: `分享 ${song.title}`, exact: true }).click()
    await dialog.waitFor({ state: 'hidden' })
    assert.equal(await draftInput.inputValue(), draft)
    assert.deepEqual(searches.at(-1), { keyword: 'T-ara', provider: 'netease', type: 'song', limit: '15', offset: phone ? '0' : '1' })
    assert.equal(searches.filter(({ keyword, offset }) => keyword === 'T-ara' && offset === '0').length, 1)
    assert.equal(frames.length, 1)
    assert.equal(frames[0].type, view.frameType)
    assert.equal(frames[0].message.content, content)
    assert.equal(frames[0].message.msgType, 1)

    await page.reload({ waitUntil: 'domcontentloaded' })
    const card = page.locator('.chat-music-card').filter({ hasText: song.title })
    const play = card.getByRole('button', { name: `播放 ${song.title}`, exact: true })
    await play.waitFor()
    assert.equal(await card.locator('xpath=ancestor::article').locator('.message-row__bubble').count(), 0)
    await card.getByText('· 3:48', { exact: true }).waitFor()
    assert.equal(await page.locator('[data-msg-id="1"] .message-row__bubble').count(), 0)
    await page.locator('[data-msg-id="2"] .message-row__bubble').getByText('这段附言要保留').waitFor()
    const idleHeight = (await card.boundingBox()).height
    if (!phone) {
      await play.press('Shift+F10')
      await page.getByRole('button', { name: '复制', exact: true }).waitFor()
      await page.getByRole('button', { name: '打开原链接', exact: true }).waitFor()
      await page.keyboard.press('Escape')
    }
    await play.click()
    await card.getByRole('status').getByText('这首歌需要 VIP 权限，请先绑定网易云音乐账号').waitFor()
    assert.equal(await card.getByRole('link', { name: '绑定网易云账号', exact: true }).getAttribute('href'), '/music?account=netease')
    assert.deepEqual(streams, [])
    const stream = page.waitForResponse((response) => new URL(response.url()).pathname.endsWith('/api/music/stream/27808770') && response.ok())
    await play.click()
    await stream
    const pause = card.getByRole('button', { name: `暂停 ${song.title}`, exact: true })
    await pause.waitFor()
    await card.getByText(phone ? '· 3:48' : '· 3:48 · 试听', { exact: true }).waitFor()
    assert.equal(await card.getByRole('slider').count(), 0)
    assert.equal((await card.boundingBox()).height, idleHeight)
    await pause.click()
    await play.waitFor()
    assert.equal((await card.boundingBox()).height, idleHeight)
    if (!phone) {
      // 同一首歌暂停期间，当前用户升级了绑定账号的播放权限。
      const full = page.waitForResponse((response) => new URL(response.url()).searchParams.get('fixture') === 'vip' && response.ok())
      await play.click()
      await full
      await pause.waitFor()
      await card.getByText('· 3:48', { exact: true }).waitFor()
      const paid = page.locator('[data-msg-id="1"] .chat-music-card')
      await paid.getByRole('button', { name: '播放 往期分享', exact: true }).click()
      await paid.getByRole('status').getByText('这首歌需要在网易云音乐单独购买').waitFor()
      assert.equal(await paid.getByRole('link', { name: '绑定网易云账号', exact: true }).count(), 0)
    }
    assert.equal(trackReads.length, phone ? 2 : 3)
    assert.deepEqual(streams, phone ? ['vip'] : ['trial', 'vip'])
    assert.deepEqual(errors, [])
    await page.close()
  }
})
