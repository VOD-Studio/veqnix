import assert from 'node:assert/strict'
import { measure } from './rendered-contrast.mjs'
import { test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'

const account = { userId: 501, userName: 'fixture', nickName: '本地用户', emailVerified: '1' }
const member = { userId: 502, userName: 'local-member', nickName: '本站成员', status: '0', role: 3 }
const shadow = { userId: 702, nickName: '远端用户', federationId: 'alice@peer.example', status: '0', role: 3 }
const group = { groupId: 18, groupName: '联邦试点群', memberCount: 11, myRole: 1, announcementPreview: '本站群公告' }
const base = { available: true, role: null, archived: false, canManage: true, myAddress: '501@lxq.example' }

test('跨站群聊、私聊、隐私设置和镜像归档', { timeout: 120_000 }, async (t) => {
  const { browser, server, baseUrl } = await startBrowserTestServer('chat-federation', {
    channel: process.env.LXQ_BROWSER_CHANNEL || 'msedge'
  })
  t.after(async () => {
    await browser.close()
    await server.close()
  })
  const page = await browser.newPage({ viewport: { width: 1280, height: 850 }, reducedMotion: 'reduce' })
  await page.context().addCookies([{ name: 'Admin-Token', value: 'chat-federation-fixture', url: baseUrl }])
  await page.addInitScript(() => localStorage.setItem('im-desktop-notify-dismissed', '1'))
  await page.route('https://fonts.googleapis.com/**', (route) => route.fulfill({ contentType: 'text/css', body: '' }))
  await page.addInitScript(() => {
    Object.defineProperty(navigator, 'clipboard', { value: { async writeText(value) { window.copied = value } } })
  })
  await page.routeWebSocket('**/ws/game', () => {})

  let federation = base
  let preferences = { allowFederatedDm: false, shareReadReceipts: false, sharePresence: false }
  let socket
  let sent
  let activityRequests = 0
  let profileReads = 0
  let federationReads = 0
  let closeRequests = 0
  const others = Array.from({ length: 8 }, (_, i) => ({ ...member, nickName: '同事' + i, userId: 800 + i }))
  let directOpened = false
  let directRead = false
  const invitations = []
  let revoked = 0
  const directRequests = []
  const preferencePatches = []
  const groupTypingFrames = []
  const votes = []
  const direct = {
    groupId: 19, groupName: shadow.nickName, memberCount: 2, myRole: 1, announcementPreview: '私聊中隐藏群公告',
    federation: { ...base, role: 'owner', kind: 'direct', canManage: false }
  }
  const send = (type, data) => socket.send(JSON.stringify({ type, data }))
  await page.routeWebSocket('**/ws/chat', (connection) => {
    socket = connection
    send('ready', { userId: account.userId })
    socket.onMessage((raw) => {
      const frame = JSON.parse(String(raw))
      if (frame.type === 'heartbeat') send('heartbeat_ack', {})
      if (frame.type === 'group_typing') groupTypingFrames.push(frame.data)
      if (frame.type !== 'group_message') return
      const isDirect = Number(frame.data.groupId) === 19
      const localOnly = Number(frame.data.msgType) === 6
      sent = { ...frame.data, msgId: localOnly ? 35 : isDirect ? 42 : federation.archived ? 34 : 33,
        senderId: account.userId, sendTime: '2026-12-11 12:00:00' }
      send('group_message_ack', localOnly ? { ...sent, federationStatus: 'local' }
        : !isDirect && federation.archived ? sent : { ...sent, federationStatus: 'pending' })
    })
  })
  await page.route(/\/(?:screen-api|dev-api)\//, (route) => {
    const request = route.request()
    const path = new URL(request.url()).pathname.replace(/^\/(?:screen-api|dev-api)/, '')
    const reply = (data) => route.fulfill({ json: { code: 200, data } })
    const summary = { ...group, myRole: federation.role === 'mirror' ? 3 : 1, federation }
    if (path.endsWith('/getInfo')) return reply({ user: account, roles: ['common'], permissions: [] })
    if (path === '/api/im/groups/18/activities') {
      activityRequests++
      return reply({ records: [], pageNum: 1, hasMore: false })
    }
    if (path === '/api/im/groups/conversations') return reply(directOpened ? [summary, direct] : [summary])
    if (path === '/api/im/groups/contacts') return reply([summary])
    if (path === '/api/im/groups/18' || path === '/api/im/groups/18/conversation') return reply(summary)
    if (/^\/api\/im\/groups\/1[89]\/members$/.test(path)) return reply([{ ...account, status: '0', role: 1 }, member, shadow, ...others, { ...member, userId: 900, status: '1', nickName: '前同事' }])
    if (/^\/api\/im\/groups\/1[89]\/messages$/.test(path)) return reply({ records: [], pageNum: 1, hasMore: false })
    if (path === '/file/upload') return reply({ url: '/statics/federation/sample.mp4' })
    if (path === '/api/im/groups/18/votes' && request.method() === 'POST') {
      votes.push(request.postDataJSON())
      return reply({ voteId: 'vote-test' })
    }
    if (/^\/file\/statics\/federation\/image-[12]\.png$/.test(path)) {
      return route.fulfill({ contentType: 'image/png', body: Buffer.from(
        'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+a9uQAAAAASUVORK5CYII=', 'base64') })
    }
    if (path === '/api/im/groups/19/messages/read-receipts') {
      return reply(directRead ? [{ msgId: 42, recipientCount: 1, readCount: 1 }] : [])
    }
    if (path === '/api/im/federation/direct-messages') {
      directRequests.push(request.postDataJSON())
      if (directRequests.length === 1) return route.fulfill({ json: { code: 500, msg: '对方未开放跨站私聊' } })
      directOpened = true
      return reply(direct)
    }
    if (path === '/api/im/groups/18/federation') {
      if (request.method() === 'GET') federationReads++
      if (request.method() === 'POST') federation = { ...base, role: 'owner', federationId: 'room@lxq.example', ownerDomain: 'lxq.example' }
      return reply(federation)
    }
    if (path === '/api/im/groups/18/federation/invitations') {
      invitations.push(request.postDataJSON())
      if (invitations.length === 1) return route.fulfill({ json: { code: 500, msg: '该站点尚未配置为联邦对端' } })
      return reply({ invitation_id: 'invitation-1234' })
    }
    if (path === '/api/im/groups/18/federation/invitations/invitation-1234/revoke') {
      revoked++
      assert.equal(request.method(), 'POST')
      return reply(null)
    }
    if (path === '/api/im/groups/18/federation/disable') {
      assert.equal(request.method(), 'POST')
      closeRequests += 1
      if (closeRequests === 1) return route.fulfill({ json: { code: 500, msg: '暂时未关闭，请重试' } })
      federation = { ...federation, archived: true, canManage: false }
      return reply(federation)
    }
    if (path === '/api/im/users/501/profile' || path === '/system/user/profile') return reply(account)
    if (path === '/api/im/federation/me') {
      if (++profileReads === 1) return route.fulfill({ json: { code: 500, msg: '跨站设置读取失败' } })
      return reply({ ...preferences, available: true, myAddress: base.myAddress })
    }
    if (path === '/api/im/federation/preferences') {
      if (request.method() === 'PUT') {
        const patch = request.postDataJSON()
        preferencePatches.push(patch)
        if (preferencePatches.length === 1) return route.fulfill({ json: { code: 500, msg: '隐私设置保存失败' } })
        preferences = { ...preferences, ...patch }
      }
      return reply(preferences)
    }
    return reply([])
  })

  await page.goto(`${baseUrl}/chat?groupId=18`, { waitUntil: 'commit' })
  const tools = page.locator('.chat-sidebar__header-actions')
  const chatSettings = tools.getByRole('button', { name: '聊天设置' })
  const preferencesPanel = page.getByRole('dialog', { name: '聊天设置' })
  const manage = page.getByRole('button', { name: '群管理', exact: true })
  await manage.click()
  const drawer = page.getByRole('dialog', { name: '群管理' })
  await drawer.getByRole('button', { name: /本地用户/ }).click()
  const own = page.getByRole('region', { name: '用户资料' })
  await own.getByText('无法读取跨站通信设置。').waitFor()
  await own.getByRole('button', { name: '重新加载' }).click()
  assert.equal(await own.getByRole('textbox', { name: '我的跨站地址' }).inputValue(), '501@lxq.example')
  await own.getByRole('button', { name: '复制我的跨站地址' }).click()
  await page.getByText('已复制跨站地址。', { exact: true }).waitFor()
  assert.equal(await page.evaluate(() => window.copied), '501@lxq.example')
  await own.getByRole('link', { name: '隐私设置' }).click()
  await page.waitForURL('**/me?tab=profile')
  const settings = page.getByRole('region', { name: '跨站通信' })
  const allowDm = settings.getByRole('switch', { name: '允许跨站私聊' })
  const shareReads = settings.getByRole('switch', { name: '同步跨站已读状态' })
  const sharePresence = settings.getByRole('switch', { name: '跨站共享在线状态' })
  await allowDm.click()
  const feedback = page.getByRole('region', { name: '操作提示' })
  await feedback.getByText('隐私设置保存失败', { exact: true }).waitFor()
  assert.equal(await allowDm.getAttribute('aria-checked'), 'false')
  await allowDm.click()
  await shareReads.click()
  await shareReads.and(settings.locator('[aria-checked="true"]:not([disabled])')).waitFor()
  assert.equal(await sharePresence.getAttribute('aria-checked'), 'false')
  await sharePresence.click()
  await sharePresence.and(settings.locator('[aria-checked="true"]:not([disabled])')).waitFor()
  assert.equal(await allowDm.getAttribute('aria-checked'), 'true')
  assert.deepEqual(preferencePatches, [
    { allowFederatedDm: true }, { allowFederatedDm: true }, { shareReadReceipts: true }, { sharePresence: true }
  ])
  assert.equal(await settings.getByRole('textbox', { name: '我的跨站地址' }).inputValue(), '501@lxq.example')
  await page.setViewportSize({ width: 375, height: 812 })
  await page.goto(`${baseUrl}/me`, { waitUntil: 'commit' })
  await page.getByRole('button', { name: '个人资料', exact: true }).click()
  await settings.getByText('跨站隐私设置').waitFor()
  assert.equal(await sharePresence.getAttribute('aria-checked'), 'true')
  await page.setViewportSize({ width: 1280, height: 850 })

  await page.goto(`${baseUrl}/chat?groupId=18`, { waitUntil: 'commit' })
  await manage.waitFor()
  for (const width of [768, 960, 1280]) {
    await page.setViewportSize({ width, height: 850 })
    assert.deepEqual(await tools.locator('button').evaluateAll(buttons => buttons.map(b => b.title)),
      ['聊天外观', '消息收藏', '发起群聊', '聊天设置'])
    assert.ok(await tools.evaluate(el => {
      const bounds = el.closest('header').getBoundingClientRect()
      const buttons = [...el.querySelectorAll('button')].map(b => b.getBoundingClientRect())
      return buttons.every(b => b.right <= bounds.right && b.top === buttons[0].top)
        && buttons[0].left >= el.closest('header').querySelector('h1').getBoundingClientRect().right
    }))
  }
  await chatSettings.click()
  assert.equal(await preferencesPanel.getByRole('textbox', { name: '我的跨站地址' }).inputValue(), base.myAddress)
  await measure(page, [
    { label: '聊天工具', selector: '.chat-sidebar__tool', minimum: 3 },
    { label: '复制跨站地址', selector: '.chat-preferences .federation-profile__address button', minimum: 4.5 },
    { label: '跨站说明', selector: '.chat-preferences .federation-profile p', minimum: 4.5 }
  ])
  const panelDm = preferencesPanel.getByRole('switch', { name: '允许跨站私聊' })
  assert.equal(await panelDm.getAttribute('aria-checked'), 'true')
  await panelDm.click()
  await panelDm.and(preferencesPanel.locator('[aria-checked="false"]:not([disabled])')).waitFor()
  assert.deepEqual(preferencePatches.at(-1), { allowFederatedDm: false })
  await preferencesPanel.getByText('隐藏内容', { exact: true }).click()
  await preferencesPanel.getByText('你收到一条新消息').waitFor()
  const mic = preferencesPanel.getByRole('switch', { name: '允许录音（麦克风）' })
  await mic.click()
  assert.equal(await mic.getAttribute('aria-checked'), 'false')
  await page.keyboard.press('Escape')
  await preferencesPanel.waitFor({ state: 'hidden' })
  assert.ok(await chatSettings.evaluate(el => document.activeElement === el))
  await chatSettings.click()
  assert.ok(await preferencesPanel.getByRole('radio', { name: '隐藏内容' }).isChecked())
  assert.equal(await mic.getAttribute('aria-checked'), 'false')
  await preferencesPanel.getByRole('button', { name: '关闭', exact: true }).click()
  await manage.click()
  await drawer.getByRole('button', { name: /同事5/ }).waitFor()
  assert.equal(await drawer.getByText('同事6').count(), 0)
  assert.equal(await drawer.getByText('前同事').count(), 0)
  await drawer.getByRole('button', { name: /查看全部/ }).click()
  const search = drawer.getByRole('searchbox', { name: '搜索群成员' })
  await search.fill('同事7')
  await drawer.getByText('同事7', { exact: true }).waitFor()
  assert.equal(await drawer.getByText('同事6').count(), 0)
  await search.fill('')
  await drawer.getByText(/已退出/).click()
  await drawer.getByText('前同事', { exact: true }).waitFor()
  const back = drawer.getByRole('button', { name: '返回', exact: true })
  await back.click()
  assert.equal(activityRequests, 0)
  await drawer.getByRole('button', { name: /历史动态/ }).click()
  await drawer.getByText('暂无历史动态记录').waitFor()
  assert.equal(activityRequests, 1)
  await page.keyboard.press('Escape')
  const federationEntry = drawer.getByRole('button', { name: /跨站群聊/ })
  assert.equal(federationReads, 0)
  await federationEntry.click()
  const panel = drawer.getByRole('region', { name: '跨站群聊' })
  const toggle = panel.getByRole('switch', { name: '跨站群聊', exact: true })
  await panel.getByText('跨站未开启', { exact: true }).waitFor()
  assert.equal(await toggle.getAttribute('aria-checked'), 'false')
  await toggle.click()
  await panel.getByRole('button', { name: '取消', exact: true }).click()
  await toggle.click()
  await panel.getByRole('button', { name: '确认开启' }).press('Enter')
  await panel.getByText('跨站已开启', { exact: true }).waitFor()
  assert.equal(await toggle.getAttribute('aria-checked'), 'true')
  assert.equal(await drawer.getByRole('textbox', { name: '我的跨站地址' }).count(), 0)
  for (const name of ['允许跨站私聊', '同步跨站已读状态', '跨站共享在线状态']) {
    assert.equal(await drawer.getByRole('switch', { name }).count(), 0)
  }
  assert.equal(await panel.getByRole('link', { name: /个人中心/ }).getAttribute('href'), '/me?tab=profile')
  const address = panel.getByRole('textbox', { name: '邀请远端成员' })
  await address.fill('not-an-address')
  await panel.getByRole('button', { name: '发送邀请' }).click()
  await panel.getByRole('alert').getByText(/请输入有效的跨站地址/).waitFor()
  assert.deepEqual(invitations, [])
  await address.fill('alice@PEER.example')
  await panel.getByRole('button', { name: '发送邀请' }).click()
  await feedback.getByText(/本站尚未将 peer\.example 配置为联邦对端/).waitFor()
  await panel.getByRole('button', { name: '发送邀请' }).click()
  await feedback.getByText(/已提交对 alice@peer.example 的邀请/).waitFor()
  assert.equal(invitations[0].address, 'alice@peer.example')
  assert.match(invitations[0].requestId, /^[A-Za-z0-9][A-Za-z0-9._:-]{7,63}$/)
  assert.deepEqual(invitations[1], invitations[0])
  await back.click()
  await federationEntry.click()
  await panel.getByRole('button', { name: '撤销最近一次邀请' }).click()
  assert.equal(federationReads, 1)
  const revokeDialog = page.getByRole('dialog', {name:'撤销跨站邀请？'})
  await revokeDialog.getByRole('button', {name:'取消',exact:true}).click()
  await revokeDialog.waitFor({state:'hidden'})
  assert.equal(revoked, 0)
  await panel.getByRole('button', { name: '撤销最近一次邀请' }).click()
  await revokeDialog.getByRole('button', {name:'撤销邀请',exact:true}).click()
  await feedback.getByText(/已提交撤销对 alice@peer.example 的邀请/).waitFor()
  assert.equal(revoked, 1)

  await back.click()
  await drawer.getByRole('button', { name: '管理 远端用户', exact: true }).click()
  const remoteProfile = page.getByRole('region', { name: '用户资料' })
  await remoteProfile.getByText(shadow.federationId, { exact: true }).waitFor()
  for (const name of ['禁言', '设为管理员', '移出群聊']) {
    assert.equal(await remoteProfile.getByRole('button', { name, exact: true }).isEnabled(), true)
  }
  await remoteProfile.getByRole('button', { name: '关闭资料卡片' }).click()
  await remoteProfile.waitFor({ state: 'hidden' })
  const directButton = drawer.getByRole('button', { name: '跨站私聊 远端用户', exact: true })
  await directButton.click()
  await drawer.getByRole('alert').getByText('对方未开放跨站私聊', { exact: true }).waitFor()
  await directButton.click()
  await drawer.waitFor({ state: 'hidden' })
  await page.locator('.chat-window__header').getByText('跨站私聊', { exact: true }).waitFor()
  assert.deepEqual(directRequests, [{ address: shadow.federationId }, { address: shadow.federationId }])
  await page.locator('[data-conversation-id="g19"]').getByText('跨站私聊', { exact: true }).waitFor()
  for (const name of ['群管理', '查看群资料', '群协作菜单']) {
    assert.equal(await page.getByRole('button', { name, exact: true }).count(), 0)
  }
  await page.getByRole('button', { name: '发送图片', exact: true }).waitFor()
  assert.equal(await page.getByText('私聊中隐藏群公告', { exact: true }).count(), 0)
  const composer = page.getByRole('textbox', { name: '消息内容' })
  await composer.fill('发给远端好友')
  await page.getByRole('button', { name: '发送消息' }).click()
  await page.getByText('等待归属站确认', { exact: true }).waitFor()
  assert.equal(Number(sent.groupId), 19)
  send('group_message', { ...sent, federationStatus: 'confirmed', federationId: 'direct-1@lxq.example', federationSeq: 1 })
  await page.getByText('跨站已确认', { exact: true }).waitFor()
  directRead = true
  send('group_event', { groupId: 19, action: 'messages_read' })
  await page.getByRole('button', { name: /1 人已读/ }).waitFor()

  await page.locator('[data-conversation-id="g18"]').click()
  await page.getByText('本站群公告', { exact: true }).waitFor()
  for (const name of ['选择表情', '发送图片', '发送视频', '添加文件', '录制语音']) {
    assert.equal(await page.getByRole('button', { name, exact: true }).isEnabled(), true)
  }
  const collab = page.getByRole('button', { name: '群协作菜单', exact: true })
  await collab.click()
  const collabMenu = page.getByRole('menu', { name: '群协作菜单', exact: true })
  assert.equal(await collabMenu.getByRole('menuitem', { name: /发起群任务/ }).isVisible(), true)
  assert.equal(await collabMenu.getByRole('menuitem', { name: /发起群投票/ }).isVisible(), true)
  await collabMenu.getByRole('menuitem', { name: /发起群任务/ }).click()
  const taskDialog = page.getByRole('dialog', { name: '发起群任务' })
  const shareTask = taskDialog.getByRole('checkbox', { name: '同步到跨站群' })
  assert.equal(await shareTask.isChecked(), false)
  await shareTask.check()
  await taskDialog.getByText('各站成员均可查看任务、确认和查看进度。').waitFor()
  await taskDialog.getByRole('button', { name: '取消' }).click()
  await taskDialog.waitFor({ state: 'hidden' })
  await collab.click()
  for (const shared of [true, false]) {
    await collabMenu.getByRole('menuitem', { name: /发起群投票/ }).click()
    const voteDialog = page.getByRole('dialog', { name: '发起群投票' })
    const federationVote = voteDialog.getByRole('checkbox', { name: '同步到跨站群' })
    assert.equal(await federationVote.isChecked(), false)
    await voteDialog.getByText('仅本站群成员可见和参与。').waitFor()
    if (shared) {
      await federationVote.check()
      await voteDialog.getByText(/两站群成员均可投票/).waitFor()
    }
    await voteDialog.getByRole('textbox', { name: '投票标题' }).fill('团队午餐')
    await voteDialog.getByPlaceholder('选项 1', { exact: true }).fill('周四')
    await voteDialog.getByPlaceholder('选项 2', { exact: true }).fill('周五')
    await voteDialog.getByRole('button', { name: '发起投票', exact: true }).click()
    await voteDialog.waitFor({ state: 'hidden' })
    if (shared) await collab.click()
  }
  assert.deepEqual(votes.map((vote) => vote.federated), [true, undefined])
  await composer.fill('@')
  await page.waitForFunction(() => document.querySelector('[aria-label="选择要提醒的成员"]'))
  assert.ok(groupTypingFrames.some((frame) => Number(frame.groupId) === 18))
  const mentionPicker = page.getByRole('dialog', { name: '选择要提醒的成员' })
  await mentionPicker.getByRole('option', { name: /本站成员/ }).waitFor()
  const remoteOption = mentionPicker.getByRole('option', { name: /远端用户/ })
  assert.doesNotMatch(await remoteOption.innerText(), /alice@/)
  await remoteOption.click()
  assert.equal(await composer.inputValue(), '@远端用户 ')
  await composer.fill('')
  const remoteStatus = { groupId: 18, memberUserId: shadow.userId, ttlMs: 3500 }
  // 群输入提示点名到成员：多人同时输入逐个列出，某个人停手只清他自己
  const localStatus = { groupId: 18, memberUserId: member.userId, ttlMs: 8000 }
  send('group_event', { ...remoteStatus, ttlMs: 8000, action: 'federation_typing', active: true })
  await page.getByText('远端用户正在输入', { exact: true }).waitFor()
  send('group_event', { ...localStatus, action: 'federation_typing', active: true })
  await page.getByText('本站成员、远端用户正在输入', { exact: true }).waitFor()
  send('group_event', { ...remoteStatus, action: 'federation_typing', active: false })
  await page.getByText('本站成员正在输入', { exact: true }).waitFor()
  send('group_event', { ...localStatus, action: 'federation_typing', active: false })
  await page.getByText('本站成员正在输入', { exact: true }).waitFor({ state: 'hidden' })
  await manage.click()
  const remoteButton = drawer.getByRole('button', { name: '跨站私聊 远端用户', exact: true })
  await remoteButton.waitFor()
  send('group_event', { ...remoteStatus, action: 'federation_presence', active: true })
  await remoteButton.locator('.is-online').waitFor()
  send('group_event', { ...remoteStatus, action: 'federation_presence', active: false })
  await remoteButton.locator('.is-online').waitFor({ state: 'hidden' })
  await drawer.getByRole('button', { name: '关闭', exact: true }).click()
  await page.getByRole('button', { name: '切换为小窗', exact: true }).click()
  await page.waitForFunction(() => globalThis.documentPictureInPicture?.window?.document
    ?.querySelector('.chat-window__group-manage'), undefined, { polling: 100 })
  await page.evaluate(() => documentPictureInPicture.window.document.querySelector('.chat-window__group-manage').click())
  const compactDirect = '[data-compact-chat-panel="manage"] [aria-label="跨站私聊 远端用户"]'
  const compactModeration = '[data-compact-chat-panel="manage"] [aria-label="管理 远端用户"]'
  await page.waitForFunction((selector) => documentPictureInPicture.window.document.querySelector(selector),
    compactModeration, { polling: 100 })
  await page.evaluate((selector) => documentPictureInPicture.window.document.querySelector(selector).click(), compactModeration)
  await page.waitForFunction(() => documentPictureInPicture.window.document.querySelector('[data-compact-chat-panel="user"]')
    ?.textContent.includes('移出群聊'), undefined, { polling: 100 })
  await page.evaluate(() => documentPictureInPicture.window.document.querySelector('[aria-label="返回上一级"]').click())
  await page.waitForFunction((selector) => documentPictureInPicture.window.document.querySelector(selector),
    compactDirect, { polling: 100 })
  await page.evaluate((selector) => documentPictureInPicture.window.document.querySelector(selector).click(), compactDirect)
  await page.waitForFunction(() => documentPictureInPicture.window.document
    .querySelector('.chat-window__identity-meta')?.textContent.trim() === '跨站私聊', undefined, { polling: 100 })
  assert.deepEqual(directRequests[2], { address: shadow.federationId })
  await page.evaluate(() => documentPictureInPicture.window.close())
  await page.locator('[data-conversation-id="g18"]').click()
  await page.getByRole('button', { name: '发送图片', exact: true }).waitFor()
  await composer.fill('来自本站')
  await page.getByRole('button', { name: '发送消息' }).click()
  await page.getByText('等待归属站确认', { exact: true }).waitFor()
  const remote = (id, seq, content, sendTime) => ({
    groupId: 18, senderId: shadow.userId, senderDisplayName: shadow.nickName, senderFederationId: shadow.federationId,
    msgId: id, msgType: 1, content, sendTime, federationId: `event-${seq}@peer.example`,
    federationStatus: 'confirmed', federationSeq: seq
  })
  send('group_message', remote(32, 9, '归属站第二条', '2026-12-11 11:45:00'))
  send('group_message', remote(31, 8, '归属站第一条', '2026-12-11 11:50:00'))
  send('group_message', { ...sent, federationStatus: 'confirmed', federationId: 'event-10@lxq.example', federationSeq: 10 })
  await page.getByText('跨站已确认', { exact: true }).waitFor()
  assert.deepEqual(await page.getByRole('log', { name: '会话记录' }).locator('.message-row__bubble').allTextContents(),
    ['归属站第一条', '归属站第二条', '来自本站'])
  assert.equal(await page.getByText('peer.example', { exact: true }).count(), 2)
  assert.equal(await page.getByRole('button', { name: '查看远端用户资料' }).count(), 0)

  await page.locator('input[accept^="video/"]').setInputFiles({
    name: 'sample.mp4', mimeType: 'video/mp4', buffer: Buffer.from('test video')
  })
  await page.getByText('仅本站可见', { exact: true }).waitFor()
  assert.equal(Number(sent.msgType), 6)
  assert.equal(JSON.parse(sent.content).url, '/file/statics/federation/sample.mp4')
  const first = '/file/statics/federation/image-1.png'
  const second = '/file/statics/federation/image-2.png'
  send('group_message', { ...remote(36, 11, JSON.stringify({
    url: first, caption: '远端图片说明', images: [{ url: first }, { url: second, alt: '第二张照片' }]
  }), '2026-12-11 12:01:00'), msgType: 2 })
  await page.getByText('远端图片说明', { exact: true }).waitFor()
  await page.getByRole('button', { name: '展开 2' }).click()
  await page.getByRole('button', { name: '查看第 2 项图片' }).click()
  const lightbox = page.getByRole('dialog', { name: '图片预览' })
  await lightbox.waitFor()
  assert.match(await lightbox.locator('.chat-original').getAttribute('src'), /image-2\.png$/)
  await lightbox.getByRole('button', { name: '上一张' }).click()
  assert.match(await lightbox.locator('.chat-original').getAttribute('src'), /image-1\.png$/)
  await lightbox.getByRole('button', { name: '关闭图片预览' }).click()

  // 跨站语音不带时长：气泡从音频元数据读取秒数，发送站附带的文字直接查看，不调用本站转写。
  const wav = Buffer.alloc(44 + 16000)
  wav.write('RIFF', 0)
  wav.writeUInt32LE(wav.length - 8, 4)
  wav.write('WAVEfmt ', 8)
  wav.writeUInt32LE(16, 16)
  wav.writeUInt16LE(1, 20)
  wav.writeUInt16LE(1, 22)
  wav.writeUInt32LE(8000, 24)
  wav.writeUInt32LE(16000, 28)
  wav.writeUInt16LE(2, 32)
  wav.writeUInt16LE(16, 34)
  wav.write('data', 36)
  wav.writeUInt32LE(16000, 40)
  await page.route('**/file/statics/federation/voice.wav', (route) => {
    route.fulfill({ contentType: 'audio/wav', body: wav })
  })
  send('group_message', { ...remote(37, 12, JSON.stringify({
    url: '/file/statics/federation/voice.wav', caption: '远端发来的语音文字'
  }), '2026-12-11 12:05:00'), msgType: 3 })
  const history = page.getByRole('log', { name: '会话记录' })
  const voice = history.locator('.message-row__voice')
  await voice.waitFor()
  await voice.filter({ hasText: '1"' }).waitFor()
  await history.getByRole('button', { name: '查看文字' }).click()
  await history.getByText('远端发来的语音文字', { exact: true }).waitFor()
  assert.equal(await history.getByRole('button', { name: '收起文字' }).count(), 1)
  await history.getByRole('button', { name: '收起文字' }).click()
  assert.equal(await history.locator('.message-row__voice-transcript-text').count(), 0)

  await manage.click()
  await federationEntry.click()
  await toggle.click()
  const confirmation = panel.getByRole('group', { name: '关闭跨站群聊' })
  await confirmation.getByRole('button', { name: '取消', exact: true }).click()
  assert.equal(closeRequests, 0)
  assert.equal(await toggle.getAttribute('aria-checked'), 'true')
  await toggle.click()
  const close = confirmation.getByRole('button', { name: '确认关闭' })
  await close.click()
  await page.getByRole('region', { name: '操作提示' }).getByText('暂时未关闭，请重试', { exact: true }).waitFor()
  await close.click()
  await panel.getByText('跨站已关闭', { exact: true }).waitFor()
  assert.equal(closeRequests, 2)
  assert.equal(await toggle.count(), 0)
  assert.equal(await panel.getByRole('button', { name: '发送邀请' }).count(), 0)
  await back.click()
  await drawer.getByRole('button', { name: '修改群名' }).waitFor()
  await drawer.getByRole('button', { name: '关闭', exact: true }).click()
  await drawer.waitFor({ state: 'hidden' })
  await page.getByRole('button', { name: '发送图片' }).waitFor()
  assert.equal(await composer.isEnabled(), true)
  await composer.fill('恢复站内聊天')
  await page.getByRole('button', { name: '发送消息' }).click()
  await page.getByText('恢复站内聊天', { exact: true }).waitFor()
  assert.deepEqual(await page.getByRole('log', { name: '会话记录' }).locator('.message-row__bubble').allTextContents(),
    ['归属站第一条', '归属站第二条', '来自本站', '恢复站内聊天'])

  federation = { ...base, role: 'mirror', canManage: false, ownerDomain: 'peer.example' }
  await page.setViewportSize({ width: 390, height: 760 })
  await page.reload({ waitUntil: 'commit' })
  const composerTools = page.getByRole('group', { name: '聊天工具' })
  await composerTools.waitFor()
  await page.getByRole('button', { name: '相册，选择图片和视频', exact: true }).waitFor()
  await manage.click()
  await federationEntry.click()
  await panel.getByText('跨站已开启', { exact: true }).waitFor()
  assert.equal(await toggle.count(), 0)
  assert.equal(await drawer.getByRole('button', { name: '管理 远端用户', exact: true }).count(), 0)
  federation = { ...federation, archived: true }
  send('group_event', { groupId: 18, action: 'federation_changed', memberCount: 2 })
  await page.getByText('跨站群聊已归档，仅可查看历史消息。', { exact: true }).waitFor()
  assert.equal(await composer.isDisabled(), true)
  assert.equal(await composerTools.count(), 0)
  assert.equal(await page.getByRole('button', { name: '相册，选择图片和视频', exact: true }).count(), 0)
  await panel.getByText('远端群聊已归档', { exact: true }).waitFor()
  assert.equal(await panel.getByRole('button', { name: '发送邀请' }).count(), 0)
  const bounds = await panel.boundingBox()
  assert.ok(bounds.x >= 0 && bounds.x + bounds.width <= 390, '跨站设置应适配窄屏抽屉宽度')
})
