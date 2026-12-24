import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'

const user = { userId: 7, userName: 'alice', nickName: '测试超管', email: 'alice@example.com', emailVerified: '1' }
const identity = {
  user,
  roles: ['admin'],
  permissions: ['*:*:*'],
}

let run
before(async () => { run = await startBrowserTestServer('hr-resume-chat-ux') })
after(async () => {
  await run?.browser.close()
  await run?.server.close()
})

test('desktop More menu aligns beneath the More button instead of pinning far right', async (t) => {
  const page = await run.browser.newPage({ viewport: { width: 1440, height: 900 } })
  t.after(() => page.close())
  await page.route('https://fonts.googleapis.com/**', (r) => r.abort())
  await page.routeWebSocket('**/ws/**', (ws) => ws.close())
  await page.route(/\/(?:screen-api|dev-api)\//, (route) => {
    const path = new URL(route.request().url()).pathname
    const data = path.endsWith('/getInfo') ? identity : { records: [], hasMore: false, total: 0 }
    return route.fulfill({ json: { code: 200, data } })
  })

  await page.goto(`${run.baseUrl}/`, { waitUntil: 'commit' })
  await page.locator('header.site-header .site-header__brand').waitFor({ timeout: 45_000 })
  await page.locator('#lxq-boot').waitFor({ state: 'detached' })

  const moreBtn = page.getByRole('button', { name: '更多服务', exact: true })
  await moreBtn.click()
  const panel = page.locator('#site-more-services')
  await panel.waitFor()

  const [btnBox, panelBox] = await Promise.all([moreBtn.boundingBox(), panel.boundingBox()])
  const btnCenter = btnBox.x + btnBox.width / 2
  const panelCenter = panelBox.x + panelBox.width / 2
  assert.ok(Math.abs(btnCenter - panelCenter) < 24,
    `Expected More panel center (${panelCenter}) near More button center (${btnCenter})`)
  assert.ok(panelBox.x + panelBox.width < 1200,
    `Expected More panel not pinned to far right edge, got right=${panelBox.x + panelBox.width}`)
})

test('HR Workbench and Candidates support row click and View Detail button', async (t) => {
  const page = await run.browser.newPage({ viewport: { width: 1440, height: 900 } })
  t.after(() => page.close())
  await page.route('https://fonts.googleapis.com/**', (r) => r.abort())
  await page.routeWebSocket('**/ws/**', (ws) => ws.close())

  const flowRows = [
    {
      candidateId: 101, name: '黄浩', targetPosition: 'Java高级开发',
      status: 'FINISHED_REJECTED', finalGrade: 'D', finalScore: 30.5,
      flowId: 'flow-101', createdAt: '2026-11-24T17:13:00'
    },
    {
      candidateId: 102, name: '林清歌', targetPosition: '全栈工程师',
      status: null, finalGrade: null, finalScore: null,
      flowId: null, createdAt: '2026-12-12T10:00:00'
    }
  ]

  await page.route(/\/(?:screen-api|dev-api)\//, (route) => {
    const path = new URL(route.request().url()).pathname
    if (path.endsWith('/getInfo')) return route.fulfill({ json: { code: 200, data: identity } })
    if (path.endsWith('/resume/api/candidates/flows')) {
      return route.fulfill({ json: { total: flowRows.length, page: 1, size: 12, records: flowRows } })
    }
    if (path.endsWith('/resume/api/candidates/102/detail')) {
      return route.fulfill({
        json: {
          id: 102, name: '林清歌', targetPosition: '全栈工程师',
          phone: '13800138000', email: 'lin@example.com', school: '浙江大学',
          education: '本科', workYears: 4, techStack: 'Vue,Java',
          workExperience: '星云科技 全栈研发', hasResume: false
        }
      })
    }
    if (path.endsWith('/resume/api/flow/flow-101')) {
      return route.fulfill({
        json: {
          flow: { flowId: 'flow-101', status: 'FINISHED_REJECTED', finalGrade: 'D', finalScore: 30.5 },
          candidate: { id: 101, name: '黄浩', targetPosition: 'Java高级开发', workYears: 3 },
          hasResume: true,
          nodes: [], scores: [], questions: []
        }
      })
    }
    return route.fulfill({ json: { code: 200, data: [] } })
  })
  await page.context().addCookies([{ name: 'Admin-Token', value: 'hr-test', url: run.baseUrl }])

  // 1. HR 工作台：无流程候选人点击“查看详情”打开详情弹窗
  await page.goto(`${run.baseUrl}/hr`, { waitUntil: 'commit' })
  await page.getByRole('heading', { name: '工作台' }).waitFor({ timeout: 45_000 })
  await page.getByRole('button', { name: '查看 林清歌 详情' }).click()
  await page.getByText('星云科技 全栈研发').waitFor()
  await page.getByRole('button', { name: '关闭' }).last().click()

  // 2. 候选人列表：操作列同时有“查看详情”与“进度链接”，点击“查看详情”跳转档案页并显示查看原始简历按钮
  await page.goto(`${run.baseUrl}/hr/candidates`, { waitUntil: 'commit' })
  await page.getByRole('button', { name: '查看 黄浩 详情' }).waitFor({ timeout: 30_000 })
  await page.getByRole('button', { name: '查看 黄浩 详情' }).click()
  await page.waitForURL('**/hr/flow/flow-101')
  await page.getByRole('button', { name: '查看原始简历' }).waitFor()
})

test('MyResumes supports create, delete, password-protected share and public unlock', async (t) => {
  const page = await run.browser.newPage({ viewport: { width: 1440, height: 900 } })
  t.after(() => page.close())
  await page.route('https://fonts.googleapis.com/**', (r) => r.abort())
  await page.routeWebSocket('**/ws/**', (ws) => ws.close())

  let resumes = [
    {
      id: 1, name: '张明远', targetPosition: 'Java高级开发', phone: '13800138000', email: 'z@example.com',
      techStack: 'Java,Spring', workExperience: '星云科技 负责交易中台', projectExperience: '能源平台',
      extractStatus: 'SUCCESS', hasResume: true, fileName: '张明远.pdf',
      share: { enabled: false, shareToken: null, hasPassword: false, allowAttachment: true, viewCount: 0 }
    }
  ]
  let shareConfig = { enabled: false, shareToken: '', hasPassword: false, password: '', allowAttachment: true, viewCount: 0 }

  await page.route(/\/(?:screen-api|dev-api)\//, async (route) => {
    const req = route.request()
    const path = new URL(req.url()).pathname
    const method = req.method()
    if (path.endsWith('/getInfo')) return route.fulfill({ json: { code: 200, data: identity } })
    if (path.endsWith('/resume/api/candidates/mine') && method === 'GET') {
      return route.fulfill({ json: resumes })
    }
    if (path.endsWith('/resume/api/candidates/mine/manual') && method === 'POST') {
      const body = req.postDataJSON()
      const created = {
        ...body, id: 2, extractStatus: 'SUCCESS', hasResume: false,
        share: { enabled: false, shareToken: null, hasPassword: false, allowAttachment: true, viewCount: 0 }
      }
      resumes = [created, ...resumes]
      return route.fulfill({ json: created })
    }
    if (path.endsWith('/resume/api/candidates/2') && method === 'DELETE') {
      resumes = resumes.filter((r) => r.id !== 2)
      return route.fulfill({ json: { deleted: true, id: 2 } })
    }
    if (path.endsWith('/resume/api/candidates/1/share') && method === 'GET') {
      return route.fulfill({ json: { ...shareConfig, password: undefined } })
    }
    if (path.endsWith('/resume/api/candidates/1/share') && method === 'PUT') {
      const body = req.postDataJSON()
      shareConfig = {
        enabled: Boolean(body.enabled),
        shareToken: shareConfig.shareToken || 'share-tok-2026',
        hasPassword: Boolean(body.password) || (shareConfig.hasPassword && !body.clearPassword),
        password: body.password || shareConfig.password,
        allowAttachment: body.allowAttachment !== false,
        viewCount: 0
      }
      resumes[0].share = { ...shareConfig, password: undefined }
      return route.fulfill({ json: { ...shareConfig, password: undefined } })
    }
    if (path.endsWith('/resume/api/share/share-tok-2026') && method === 'GET') {
      return route.fulfill({
        json: {
          shareToken: 'share-tok-2026', requiresPassword: true, ownerHint: '张**',
          targetPosition: 'Java高级开发', allowAttachment: true, hasAttachment: true
        }
      })
    }
    if (path.endsWith('/resume/api/share/share-tok-2026/unlock') && method === 'POST') {
      const body = req.postDataJSON()
      if (body.password !== 'pass2026') {
        return route.fulfill({ status: 200, json: { code: 403, msg: '访问密码不正确' } })
      }
      return route.fulfill({
        json: {
          shareToken: 'share-tok-2026', requiresPassword: false, unlockToken: 'unlock-ok',
          allowAttachment: true, hasAttachment: true, viewCount: 1, resume: resumes[0]
        }
      })
    }
    return route.fulfill({ json: { code: 200, data: [] } })
  })
  await page.context().addCookies([{ name: 'Admin-Token', value: 'resume-test', url: run.baseUrl }])

  await page.goto(`${run.baseUrl}/my-resumes`, { waitUntil: 'commit' })
  await page.getByRole('button', { name: '上传附件生成' }).waitFor({ timeout: 45_000 })

  // 新建简历
  await page.getByRole('button', { name: '新建简历' }).click()
  await page.getByLabel('姓名 *').fill('李知秋')
  await page.getByLabel('目标岗位 *').fill('前端架构师')
  await page.getByRole('button', { name: '创建简历' }).click()
  await page.getByRole('heading', { name: '李知秋' }).waitFor()

  // 删除刚创建的简历
  const createdCard = page.locator('.resume-card', { hasText: '李知秋' })
  await createdCard.getByRole('button', { name: '删除' }).click()
  await page.getByRole('button', { name: '确认删除' }).click()
  await createdCard.waitFor({ state: 'detached' })

  // 设置密码分享
  const firstCard = page.locator('.resume-card', { hasText: '张明远' })
  await firstCard.getByRole('button', { name: '分享' }).click()
  await page.getByPlaceholder(/访问密码/).fill('pass2026')
  await page.getByRole('button', { name: '保存分享设置' }).click()
  await page.getByRole('textbox', { name: '简历分享链接' }).waitFor()
  const shareUrl = await page.getByRole('textbox', { name: '简历分享链接' }).inputValue()
  assert.ok(shareUrl.includes('/resume/share/share-tok-2026'))

  // 访问公开分享页：先拦截密码门禁 -> 错密码报错 -> 对密码解锁
  await page.goto(shareUrl, { waitUntil: 'commit' })
  await page.getByRole('heading', { name: '该简历已启用密码保护' }).waitFor({ timeout: 30_000 })
  const accessPassword = page.getByLabel('简历访问密码', { exact: true })
  await accessPassword.click()
  await accessPassword.fill('wrong')
  await page.getByRole('button', { name: '解锁查看简历' }).click()
  await page.getByText('访问密码不正确').waitFor()

  await accessPassword.fill('pass2026')
  await page.getByRole('button', { name: '解锁查看简历' }).click()
  await page.getByRole('heading', { name: '张明远' }).waitFor()
  await page.getByText('星云科技 负责交易中台').waitFor()

  await page.getByRole('button', { name: '切换深色模式' }).click()
  const appearanceKey = 'lxq-portal-appearance:v1'
  assert.deepEqual(await page.evaluate((key) => JSON.parse(localStorage.getItem(key)), appearanceKey),
    { theme: 'porcelain', appearance: 'dark' })
  await page.evaluate((key) => localStorage.setItem(key, JSON.stringify({ theme: 'tech', appearance: 'light' })), appearanceKey)
  await page.reload({ waitUntil: 'commit' })
  const fixedAppearance = page.getByRole('button', { name: '科技终端固定为深色视图' })
  await fixedAppearance.waitFor()
  assert.equal(await fixedAppearance.isDisabled(), true)
  assert.equal(await page.locator('html').getAttribute('data-resolved-appearance'), 'dark')
})

test('Chat keeps appearance permanently in sidebar, shows federated online in sidebar, and supports history search', async (t) => {
  const page = await run.browser.newPage({ viewport: { width: 1440, height: 900 } })
  t.after(() => page.close())
  await page.route('https://fonts.googleapis.com/**', (r) => r.abort())
  await page.routeWebSocket('**/ws/**', (ws) => ws.close())

  const federatedDirect = {
    chatType: 'group',
    groupId: 901,
    groupName: 'Peer_Alice',
    groupAvatar: '',
    memberCount: 2,
    myRole: 1,
    online: true,
    directPeerUserId: 8000000000000001,
    directPeerFederationId: 'alice@peer.example',
    federation: { enabled: true, kind: 'direct', archived: false, ownerDomain: 'peer.example', role: 'member' },
    lastMessageId: 5002,
    lastMessageType: 1,
    lastMessageContent: '我看看这显示啥',
    lastMessageTime: '2026-12-13T10:00:00',
    unreadCount: 0
  }
  const groupMessages = [
    { msgId: 5001, groupId: 901, senderId: 8000000000000001, remoteAuthor: 'Peer_Alice', msgType: 1, content: '历史暗号 Alpha2026 找到了', sendTime: '2026-12-13T09:50:00' },
    { msgId: 5002, groupId: 901, senderId: 7, msgType: 1, content: '我看看这显示啥', sendTime: '2026-12-13T10:00:00' }
  ]

  await page.route(/\/(?:screen-api|dev-api)\//, (route) => {
    const url = new URL(route.request().url())
    const path = url.pathname
    if (path.endsWith('/getInfo')) return route.fulfill({ json: { code: 200, data: identity } })
    if (path.endsWith('/api/im/conversations')) return route.fulfill({ json: { code: 200, data: [] } })
    if (path.endsWith('/api/im/groups/conversations') || path.endsWith('/api/im/groups')) return route.fulfill({ json: { code: 200, data: [federatedDirect] } })
    if (path.endsWith('/api/im/unread/count')) return route.fulfill({ json: { code: 200, data: { total: 0, conversations: {}, groups: {} } } })
    if (path.endsWith('/api/im/users/remarks')) return route.fulfill({ json: { code: 200, data: [] } })
    if (path.endsWith('/api/im/appearances')) return route.fulfill({ json: { code: 200, data: {} } })
    if (path.endsWith('/api/im/appearance/me')) return route.fulfill({ json: { code: 200, data: {} } })
    if (path.endsWith('/api/im/groups/901/members')) {
      return route.fulfill({
        json: {
          code: 200,
          data: [
            { userId: 7, nickName: '测试超管', role: 1, online: true },
            { userId: 8000000000000001, nickName: 'Peer_Alice', federationId: 'alice@peer.example', role: 3, online: true }
          ]
        }
      })
    }
    if (path.endsWith('/api/im/groups/901/pins')) return route.fulfill({ json: { code: 200, data: [] } })
    if (path.endsWith('/api/im/groups/901/messages')) {
      return route.fulfill({ json: { code: 200, data: { records: groupMessages, total: 2, pageNum: 1, pageSize: 30, hasMore: false } } })
    }
    if (path.endsWith('/api/im/groups/901/messages/search')) {
      const kw = url.searchParams.get('keyword') || ''
      const matched = groupMessages.filter((m) => !kw || m.content.includes(kw))
      return route.fulfill({ json: { code: 200, data: { records: matched, total: matched.length, pageNum: 1, pageSize: 20, hasMore: false } } })
    }
    if (path.endsWith('/api/im/groups/901/read')) return route.fulfill({ json: { code: 200, data: { groupId: 901, lastReadMessageId: 5002 } } })
    return route.fulfill({ json: { code: 200, data: [] } })
  })
  await page.context().addCookies([{ name: 'Admin-Token', value: 'chat-test', url: run.baseUrl }])

  await page.goto(`${run.baseUrl}/chat`, { waitUntil: 'commit' })
  const sidebar = page.locator('.chat-sidebar')
  const federatedRow = sidebar.locator('.conversation-item', { hasText: 'Peer_Alice' })
  await federatedRow.waitFor({ timeout: 45_000 })

  // 1. 跨站私聊在左侧会话列表显示在线状态
  await federatedRow.getByText('在线').waitFor()

  // 2. 打开会话后，「聊天外观」按钮依然永久留在左侧“即时协作”栏，不会移到右侧聊天窗头部
  await federatedRow.click()
  await page.locator('.chat-window__header').getByText('Peer_Alice').waitFor()
  assert.equal(await sidebar.getByRole('button', { name: '聊天外观' }).count(), 1)
  assert.equal(await page.locator('.chat-window__header').getByRole('button', { name: '聊天外观' }).count(), 0)

  // 3. 点击聊天窗右上角「查找聊天记录」按钮，搜索关键词并点击结果跳转
  await page.locator('.chat-window__header').getByRole('button', { name: '查找聊天记录' }).click()
  const searchInput = page.getByLabel('搜索聊天记录')
  await searchInput.waitFor()
  await searchInput.fill('Alpha2026')
  const resultBtn = page.locator('.chat-search__item', { hasText: 'Alpha2026' })
  await resultBtn.waitFor()
  await resultBtn.click()
  await page.locator('.chat-search').waitFor({ state: 'detached' })
  await page.locator('[data-msg-id="5001"]').waitFor()
})

test('390px mobile viewport keeps HR, MyResumes, ResumeShare and Chat cleanly adapted without horizontal overflow', async (t) => {
  const page = await run.browser.newPage({ viewport: { width: 390, height: 844 }, isMobile: true, hasTouch: true })
  t.after(() => page.close())
  await page.route('https://fonts.googleapis.com/**', (r) => r.abort())
  await page.routeWebSocket('**/ws/**', (ws) => ws.close())

  const sampleResume = {
    id: 1, name: '张明远', targetPosition: 'Java高级开发工程师', phone: '13800138000', email: 'z@example.com',
    school: '浙江大学', education: '本科', workYears: 5, techStack: 'Java,Spring Boot,MySQL,Redis,Vue3',
    workExperience: '星云科技 负责交易中台高并发架构演进', projectExperience: '智慧能源管理平台',
    extractStatus: 'SUCCESS', hasResume: true, fileName: '张明远.pdf',
    share: { enabled: true, shareToken: 'mob-tok', hasPassword: false, allowAttachment: true, viewCount: 3 }
  }
  const sampleGroup = {
    chatType: 'group', groupId: 901, groupName: '永无止境跨站大群', groupAvatar: '',
    memberCount: 10, myRole: 1, online: true,
    federation: { enabled: true, kind: 'group', archived: false, ownerDomain: 'home.example', role: 'owner' },
    lastMessageId: 5001, lastMessageType: 1, lastMessageContent: '测试手机端聊天头部不挤占标题',
    lastMessageTime: '2026-12-13T10:00:00', unreadCount: 0
  }

  await page.route(/\/(?:screen-api|dev-api)\//, (route) => {
    const path = new URL(route.request().url()).pathname
    if (path.endsWith('/getInfo')) return route.fulfill({ json: { code: 200, data: identity } })
    if (path.endsWith('/resume/api/candidates/flows')) {
      return route.fulfill({
        json: {
          total: 1, page: 1, size: 12,
          records: [{
            candidateId: 101, name: '黄浩', targetPosition: 'Java高级开发',
            status: 'FINISHED_REJECTED', finalGrade: 'D', finalScore: 30.5,
            flowId: 'flow-101', createdAt: '2026-11-24T17:13:00'
          }]
        }
      })
    }
    if (path.endsWith('/resume/api/candidates/mine')) return route.fulfill({ json: [sampleResume] })
    if (path.endsWith('/resume/api/candidates/1/share')) return route.fulfill({ json: sampleResume.share })
    if (path.endsWith('/resume/api/share/mob-tok')) {
      return route.fulfill({
        json: {
          shareToken: 'mob-tok', requiresPassword: false, allowAttachment: true,
          hasAttachment: true, viewCount: 3, resume: sampleResume
        }
      })
    }
    if (path.endsWith('/api/im/conversations')) return route.fulfill({ json: { code: 200, data: [] } })
    if (path.endsWith('/api/im/groups/conversations')) return route.fulfill({ json: { code: 200, data: [sampleGroup] } })
    if (path.endsWith('/api/im/unread/count')) return route.fulfill({ json: { code: 200, data: { total: 0, conversations: {}, groups: {} } } })
    if (path.endsWith('/api/im/users/remarks')) return route.fulfill({ json: { code: 200, data: [] } })
    if (path.endsWith('/api/im/appearances')) return route.fulfill({ json: { code: 200, data: {} } })
    if (path.endsWith('/api/im/appearance/me')) return route.fulfill({ json: { code: 200, data: {} } })
    if (path.endsWith('/api/im/groups/901/members')) return route.fulfill({ json: { code: 200, data: [{ userId: 7, nickName: '超管', role: 1, online: true }] } })
    if (path.endsWith('/api/im/groups/901/pins')) return route.fulfill({ json: { code: 200, data: [] } })
    if (path.endsWith('/api/im/groups/901/messages')) return route.fulfill({ json: { code: 200, data: { records: [], total: 0, pageNum: 1, pageSize: 30, hasMore: false } } })
    if (path.endsWith('/api/im/groups/901/read')) return route.fulfill({ json: { code: 200, data: { groupId: 901, lastReadMessageId: 5001 } } })
    return route.fulfill({ json: { code: 200, data: [] } })
  })
  await page.context().addCookies([{ name: 'Admin-Token', value: 'mobile-test', url: run.baseUrl }])

  const assertNoHorizontalOverflow = async (label) => {
    const overflow = await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth)
    assert.ok(overflow <= 1, `${label}: expected no horizontal overflow on 390px, got ${overflow}px`)
  }

  // 1. HR 工作台与候选人（390px 无横向溢出且按钮可见）
  await page.goto(`${run.baseUrl}/hr`, { waitUntil: 'commit' })
  await page.getByRole('button', { name: '查看 黄浩 详情' }).waitFor({ timeout: 45_000 })
  await assertNoHorizontalOverflow('HR Workbench')

  await page.goto(`${run.baseUrl}/hr/candidates`, { waitUntil: 'commit' })
  await page.getByRole('button', { name: '查看 黄浩 详情' }).waitFor({ timeout: 30_000 })
  await assertNoHorizontalOverflow('HR Candidates')

  // 2. 我的简历 + 手机端底部抽屉分享弹窗
  await page.goto(`${run.baseUrl}/my-resumes`, { waitUntil: 'commit' })
  await page.getByRole('button', { name: '上传附件生成' }).waitFor({ timeout: 30_000 })
  await assertNoHorizontalOverflow('MyResumes')
  await page.locator('.resume-card').getByRole('button', { name: '分享' }).click()
  const shareDialog = page.locator('dialog.app-modal__dialog[open][data-placement="sheet"]')
  await shareDialog.waitFor()
  await page.keyboard.press('Escape')

  // 3. 公开简历分享页（单行顶栏 + 底部手机快捷栏 + 无横向溢出）
  await page.goto(`${run.baseUrl}/resume/share/mob-tok`, { waitUntil: 'commit' })
  await page.getByRole('heading', { name: '张明远' }).waitFor({ timeout: 30_000 })
  const barBox = await page.locator('.share-page__bar').boundingBox()
  assert.ok(barBox.height <= 64, `Mobile share top bar should stay single-row, got height=${barBox.height}`)
  await page.locator('.share-page__mobile-bar').waitFor()
  await assertNoHorizontalOverflow('ResumeSharePage')

  // 4. 手机端聊天窗口头部（连接状态收敛为点，标题区至少保留 110px 宽度，检索弹出底部 sheet）
  await page.goto(`${run.baseUrl}/chat`, { waitUntil: 'commit' })
  await page.locator('.chat-sidebar .conversation-item', { hasText: '永无止境跨站大群' }).click()
  await page.locator('.chat-window__header').getByText('永无止境跨站大群').waitFor()
  const identityBox = await page.locator('.chat-window__identity').boundingBox()
  assert.ok(identityBox.width >= 100, `Expected readable chat title width on 390px, got ${identityBox.width}px`)
  await page.locator('.chat-window__header').getByRole('button', { name: '查找聊天记录' }).click()
  await page.locator('dialog.app-modal__dialog[open][data-placement="sheet"]').waitFor()
  await assertNoHorizontalOverflow('Mobile Chat')
})
