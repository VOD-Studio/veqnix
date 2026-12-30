// 置顶小窗（Document PiP）内的窄窗 compact 面板工作流：
// 群资料卡 / 建群 / 成员邀请都必须留在小窗内部，不向页面泄漏遮罩。
// 小窗内容活在另一份 document 里，主文档 locator 够不着——交互与断言统一走 page.evaluate。
import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'

const user = { userId: 501, userName: 'fixture', nickName: '测试账号', emailVerified: '1' }
const group = { groupId: 18, groupName: '协作项目组', memberCount: 2, myRole: 1, announcement: '小窗协作公告' }
const person = { userId: 702, userName: 'yelan', nickName: '叶蓝' }

let run
before(async () => { run = await startBrowserTestServer('chat-compact-workflows') })
after(async () => {
  await run?.browser.close()
  await run?.server.close()
})

/** Node 侧轮询等待（PiP 状态相关等待不依赖页面内 rAF）。 */
async function pollUntil(page, predicate, label, { timeout = 12_000, interval = 200 } = {}) {
  const deadline = Date.now() + timeout
  while (Date.now() < deadline) {
    if (await page.evaluate(predicate)) return
    await new Promise((resolve) => setTimeout(resolve, interval))
  }
  throw new Error(`pollUntil 超时: ${label}`)
}

async function openGroup(t, { role = 1 } = {}) {
  const page = await run.browser.newPage({ viewport: { width: 1440, height: 900 }, reducedMotion: 'reduce' })
  t.after(() => page.close())
  await page.addInitScript(() => {
    localStorage.setItem('im-desktop-notify-dismissed', '1')
  })
  await page.context().addCookies([{ name: 'Admin-Token', value: 'chat-compact-fixture', url: run.baseUrl }])
  await page.route('https://fonts.googleapis.com/**', (route) => route.fulfill({ contentType: 'text/css', body: '' }))
  const requests = []
  const groups = [{ ...group, myRole: role }]
  const members = [{ ...user, role, status: '0' }, { userId: 701, nickName: '林清', role: role === 1 ? 3 : 1, status: '0' }]
  let groupSocket
  await page.routeWebSocket('**/ws/chat', (socket) => {
    groupSocket = socket
    socket.send(JSON.stringify({ type: 'ready', data: { userId: user.userId } }))
  })
  await page.routeWebSocket('**/ws/game', () => {})
  await page.route(/\/(?:screen-api|dev-api)\//, (route) => {
    const request = route.request()
    const { pathname } = new URL(request.url())
    const reply = (data) => route.fulfill({ json: { code: 200, data } })
    if (pathname.endsWith('/getInfo')) return reply({ user, roles: ['common'], permissions: [] })
    if (pathname.endsWith('/api/im/users/501/profile')) return reply(user)
    if (pathname.endsWith('/api/im/federation/me')) return reply({ available: true, myAddress: '501@lxq.example' })
    if (pathname.endsWith('/api/im/groups/conversations')) return reply(groups)
    if (pathname.endsWith('/api/im/favorites')) return reply({ records: [], total: 0, pageNum: 1, pageSize: 20, hasMore: false })
    if (pathname.endsWith('/api/im/groups/18')) {
      if (request.method() === 'PUT') {
        const patch = request.postDataJSON()
        requests.push({ operation: 'update', ...patch })
        if (patch.name !== undefined) groups[0].groupName = patch.name
        if (patch.avatar !== undefined) groups[0].groupAvatar = patch.avatar
      }
      return reply(groups[0])
    }
    if (pathname.endsWith('/api/im/groups/18/announcement')) return reply({ groupId: 18, content: group.announcement })
    if (pathname.endsWith('/api/im/groups/18/members')) {
      if (request.method() === 'POST') {
        requests.push({ operation: 'invite', ...request.postDataJSON() })
        members.push({ ...person, role: 3, status: '0' })
      }
      return reply(members)
    }
    if (pathname.endsWith('/api/im/groups') && request.method() === 'POST') {
      const data = request.postDataJSON()
      requests.push({ operation: 'create', ...data })
      const created = { ...group, groupId: 19, groupName: data.name }
      groups.push(created)
      return reply(created)
    }
    if (pathname.endsWith('/file/upload') && request.method() === 'POST') {
      return reply({ url: '/statics/compact-group-avatar.png' })
    }
    if (pathname.endsWith('/api/im/users')) return reply({ records: [person], pageNum: 1, hasMore: false })
    if (pathname.endsWith('/messages')) return reply({ records: [], pageNum: 1, hasMore: false })
    return reply([])
  })
  await page.goto(`${run.baseUrl}/chat?groupId=18`, { waitUntil: 'commit' })
  const input = page.getByRole('textbox', { name: '消息内容' })
  await input.waitFor({ timeout: 45_000 })
  await input.fill('暂存草稿')
  const originalInput = await input.elementHandle()
  await page.getByRole('button', { name: '切换为小窗' }).click()
  await pollUntil(page, () => documentPictureInPicture.window?.document
    ?.querySelector('.im-workspace[data-mode="pip"]') != null, '置顶小窗应打开')

  /** 在小窗文档内执行脚本；fn 须自包含，不得捕获 Node 侧变量（需要参数经 arg 传入）。 */
  const inPip = (fn, arg) => page.evaluate(({ src, value }) => {
    const doc = documentPictureInPicture.window?.document
    if (!doc) return null
    return new Function('doc', 'arg', `return (${src})(doc, arg)`)(doc, value)
  }, { src: fn.toString(), value: arg })
  /** 点小窗内按钮：按 aria-label 或可见文本匹配。 */
  const clickButton = (text) => inPip((doc, label) => {
    const button = [...doc.querySelectorAll('button')]
      .find((item) => (item.getAttribute('aria-label') || item.textContent.trim()).includes(label))
    button?.click()
    return Boolean(button)
  }, text)
  function updateRemoteGroup(action, fields) {
    Object.assign(groups[0], fields)
    groupSocket.send(JSON.stringify({ type: 'group_event', data: { groupId: group.groupId, action, ...fields } }))
  }
  return { page, input, originalInput, requests, inPip, clickButton, updateRemoteGroup }
}

async function checkPanel(page, kind) {
  // 谓词须自包含：把面板选择器烘进函数体，避免捕获 Node 侧变量
  const waitOpen = new Function(`return () => documentPictureInPicture.window?.document
    ?.querySelector('[data-compact-chat-panel="${kind}"]') != null`)()
  await pollUntil(page, waitOpen, `操作面板 ${kind} 应在小窗内打开`)
  const contained = await page.evaluate((panelKind) => {
    const doc = documentPictureInPicture.window?.document
    const panel = doc?.querySelector(`[data-compact-chat-panel="${panelKind}"]`)
    const frame = doc?.querySelector('.im-workspace')
    if (!panel || !frame) return false
    const a = panel.getBoundingClientRect()
    const b = frame.getBoundingClientRect()
    return a.x >= b.x && a.y >= b.y && a.x + a.width <= b.x + b.width + 1 && a.y + a.height <= b.y + b.height + 1
  }, kind)
  assert.equal(contained, true, '操作面板必须完整位于小窗中')
  assert.equal(await page.locator('.group-create__mask, .group-drawer__mask, .group-profile-card').count(), 0,
    '页面（主文档）不应残留整页弹层')
}

test('pip window keeps group information and group creation inside the floating frame', async (t) => {
  const { page, originalInput, requests, clickButton, inPip } = await openGroup(t)

  assert.equal(await inPip((doc) => {
    const trigger = doc.querySelector('.chat-window [aria-label="消息收藏"]')
    trigger?.click()
    return Boolean(trigger)
  }), true)
  await pollUntil(page, () => documentPictureInPicture.window?.document
    ?.querySelector('dialog[open][data-placement="drawer"]')?.textContent.includes('还没有收藏消息'), '收藏抽屉应在小窗内部')
  assert.equal(await page.locator('dialog[open][data-placement="drawer"]').count(), 0)
  assert.equal(await inPip((doc) => {
    const close = doc.querySelector('dialog[open][data-placement="drawer"] button[aria-label="关闭"]')
    close?.click()
    return Boolean(close)
  }), true)
  await pollUntil(page, () => documentPictureInPicture.window?.document
    ?.activeElement?.getAttribute('aria-label') === '消息收藏', '关闭后应恢复小窗书签按钮焦点')

  assert.equal(await clickButton('查看群资料'), true, '应找到"查看群资料"按钮')
  await checkPanel(page, 'group')
  await pollUntil(page, () => Array.from(documentPictureInPicture.window?.document
    ?.querySelectorAll('[data-compact-chat-panel="group"] .compact-chat-panel__person-name') ?? [])
    .some(node => node.textContent.trim() === '林清'), '小窗群资料应加载并显示群成员姓名')
  await pollUntil(page, () => documentPictureInPicture.window?.document
    ?.querySelector('[data-compact-chat-panel="group"]')?.textContent.includes('小窗协作公告'), '群资料应显示公告预览')
  assert.equal(await clickButton('查看全文'), true)
  await pollUntil(page, () => documentPictureInPicture.window?.document
    ?.querySelector('dialog[open] article')?.textContent.includes('小窗协作公告'), '公告阅读应在小窗内打开')
  assert.equal(await page.locator('dialog[open]').count(), 0)
  assert.equal(await inPip((doc) => {
    const scale = [...doc.querySelectorAll('dialog[open] button')].find((button) => button.textContent.trim() === '全屏阅读')
    const rect = scale?.getBoundingClientRect()
    return Boolean(rect && scale.contains(doc.elementFromPoint(rect.x + rect.width / 2, rect.y + rect.height / 2))
      && doc.querySelector('[data-compact-chat-panel="group"]').inert)
  }), true, '公告操作应覆盖小窗内的群资料')
  assert.equal(await clickButton('全屏阅读'), true)
  await pollUntil(page, () => documentPictureInPicture.window?.document
    ?.querySelector('dialog[open]')?.textContent.includes('退出全屏'), '小窗内应能全屏阅读')
  assert.equal(await clickButton('我知道了'), true)
  await pollUntil(page, () => documentPictureInPicture.window?.document
    ?.activeElement?.textContent.trim() === '查看全文', '关闭公告应恢复群资料中的查看按钮焦点')
  assert.equal(await clickButton('返回聊天'), true)
  await pollUntil(page, () => documentPictureInPicture.window?.document
    ?.querySelector('[data-compact-chat-panel="group"]') == null, '群资料面板应关闭')
  assert.equal(await originalInput.evaluate((el) => el.value), '暂存草稿')

  assert.equal(await clickButton('返回会话列表'), true)
  await pollUntil(page, () => documentPictureInPicture.window?.document
    ?.querySelector('.chat-page__sidebar') != null, '应回到会话列表')
  assert.equal(await clickButton('发起群聊'), true)
  await checkPanel(page, 'create')
  assert.equal(await inPip((doc) => {
    const field = doc.querySelector('[data-compact-chat-panel="create"] input:not([type="file"])')
    if (!field) return false
    field.value = '小窗新群'
    field.dispatchEvent(new Event('input', { bubbles: true }))
    return true
  }), true, '应能填写群名称')
  assert.equal(await inPip((doc) => {
    const item = [...doc.querySelectorAll('[data-compact-chat-panel="create"] input[type="checkbox"]')]
      .find((node) => node.closest('label')?.textContent.includes('叶蓝'))
    item?.click()
    return Boolean(item)
  }), true, '应能勾选成员叶蓝')
  assert.equal(await clickButton('创建群聊'), true)
  await page.waitForURL('**/chat?groupId=19')
  await pollUntil(page, () => {
    const header = documentPictureInPicture.window?.document?.querySelector('.chat-window__header')
    return header?.textContent?.includes('小窗新群') === true
  }, '新群会话标题应出现在小窗内')
  assert.deepEqual(requests, [{ operation: 'create', name: '小窗新群', memberIds: [702] }])
})

test('群管理员在小窗中可修改群名和群头像', async (t) => {
  const { page, requests, clickButton, inPip, updateRemoteGroup } = await openGroup(t, { role: 2 })
  assert.equal(await clickButton('查看群资料'), true)
  await checkPanel(page, 'group')
  assert.equal(await clickButton('群管理'), true)
  await checkPanel(page, 'manage')
  await pollUntil(page, () => documentPictureInPicture.window?.document
    .querySelector('[data-compact-chat-panel="manage"] .compact-chat-panel__roster li'), '群管理面板先加载成员')
  updateRemoteGroup('renamed', { groupName: '小窗实时改名' })
  await pollUntil(page, () => documentPictureInPicture.window?.document
    .querySelector('[data-compact-chat-panel="manage"] .compact-chat-panel__identity-copy strong')
    ?.textContent === '小窗实时改名', '群管理面板应实时显示群名')
  assert.equal(await clickButton('修改群名'), true)
  assert.equal(await inPip((doc) => {
    const panel = doc.querySelector('[data-compact-chat-panel="manage"]')
    return panel.querySelector('[aria-label="更换群头像"]') !== null && !panel.textContent.includes('解散群聊')
  }), true)
  assert.equal(await inPip((doc) => {
    const field = doc.querySelector('[data-compact-chat-panel="manage"] input[maxlength="30"]')
    if (!field) return false
    field.value = '小窗改名'
    field.dispatchEvent(new Event('input', { bubbles: true }))
    return true
  }), true)
  assert.equal(await clickButton('保存群名'), true)
  await pollUntil(page, () => documentPictureInPicture.window?.document
    .querySelector('[data-compact-chat-panel="manage"] .compact-chat-panel__identity-copy strong')
    ?.textContent === '小窗改名', '群管理面板应显示修改后的群名')
  assert.equal(await inPip((doc) => {
    const fileInput = doc.querySelector('[data-compact-chat-panel="manage"] input[aria-label="更换群头像"]')
    const view = doc.defaultView
    const files = new view.DataTransfer()
    files.items.add(new view.File(['avatar'], 'group.png', { type: 'image/png' }))
    fileInput.files = files.files
    fileInput.dispatchEvent(new view.Event('change', { bubbles: true }))
    return true
  }), true)
  await pollUntil(page, () => {
    const doc = documentPictureInPicture.window?.document
    return doc?.querySelector('.feedback-stack')?.textContent.includes('群头像已更新')
  }, '头像更新结果应在置顶小窗内显示')
  assert.equal(await inPip(doc => {
    const stack = doc.querySelector('.feedback-stack')
    const box = stack.getBoundingClientRect()
    return Math.abs(box.x + box.width / 2 - doc.defaultView.innerWidth / 2) < 2 &&
      Math.abs(box.y + box.height / 2 - doc.defaultView.innerHeight / 2) < 2 &&
      doc.defaultView.getComputedStyle(stack.lastElementChild).opacity === '1'
  }), true)
  assert.equal(await page.getByRole('region', { name: '操作提示' }).getByText('群头像已更新').count(), 0)
  assert.deepEqual(requests, [
    { operation: 'update', name: '小窗改名' },
    { operation: 'update', avatar: '/statics/compact-group-avatar.png' },
  ])
})

test('小窗可保存与个人昵称相同的备注，恢复昵称才清空', async (t) => {
  const { page, clickButton, inPip } = await openGroup(t)
  const profile = { userId: 701, nickName: '林清', remark: '林清', customRemark: false }
  const writes = []
  await page.route('**/api/im/users/701/*', route => {
    if (route.request().method() === 'PUT') {
      const { remark } = route.request().postDataJSON()
      writes.push(remark)
      Object.assign(profile, { remark: remark || profile.nickName, customRemark: Boolean(remark) })
    }
    return route.fulfill({ json: { code: 200, data: profile } })
  })
  await clickButton('查看群资料')
  await checkPanel(page, 'group')
  await clickButton('群管理')
  await checkPanel(page, 'manage')
  await pollUntil(page, () => documentPictureInPicture.window?.document
    .querySelectorAll('[data-compact-chat-panel="manage"] .compact-chat-panel__person').length === 2, '群成员列表')
  await inPip(doc => doc.querySelectorAll('[data-compact-chat-panel="manage"] .compact-chat-panel__person')[1].click())
  await checkPanel(page, 'user')
  await pollUntil(page, () => documentPictureInPicture.window?.document
    .querySelector('[data-compact-chat-panel="user"] form input')?.value === '', '未设置时输入框为空')
  await inPip(doc => {
    const input = doc.querySelector('[data-compact-chat-panel="user"] form input')
    input.value = '林清'
    input.dispatchEvent(new Event('input', { bubbles: true }))
    input.form.requestSubmit()
  })
  await pollUntil(page, () => documentPictureInPicture.window?.document
    .querySelector('[data-compact-chat-panel="user"]').textContent.includes('恢复昵称'), '同名备注保存成功')
  assert.deepEqual(writes, ['林清'])
  await clickButton('恢复昵称')
  await pollUntil(page, () => documentPictureInPicture.window?.document
    .querySelector('[data-compact-chat-panel="user"] form input')?.value === '', '备注已清空')
  assert.deepEqual(writes, ['林清', ''])
})

test('聊天小窗在本人资料卡提供跨站地址和隐私设置入口，群管理不显示个人设置', async (t) => {
  const { page, clickButton, inPip } = await openGroup(t)
  assert.equal(await clickButton('查看群资料'), true)
  await checkPanel(page, 'group')
  assert.equal(await clickButton('群管理'), true)
  await checkPanel(page, 'manage')
  await pollUntil(page, () => documentPictureInPicture.window?.document
    .querySelector('[data-compact-chat-panel="manage"] .compact-chat-panel__person'), '群成员列表')
  assert.equal(await inPip(doc => /我的跨站地址|允许跨站私聊/.test(
    doc.querySelector('[data-compact-chat-panel="manage"]').textContent)), false)
  await inPip(doc => doc.querySelector('[data-compact-chat-panel="manage"] .compact-chat-panel__person').click())
  await checkPanel(page, 'user')
  await pollUntil(page, () => documentPictureInPicture.window?.document
    .querySelector('[data-compact-chat-panel="user"] input[readonly]')?.value === '501@lxq.example', '本人的跨站地址')
  assert.equal(await inPip(doc => doc.querySelector('[data-compact-chat-panel="user"] a[href="/me?tab=profile"]')?.textContent), '隐私设置')
  assert.equal(await inPip(doc => !!doc.querySelector('[data-compact-chat-panel="user"] [aria-label="复制我的跨站地址"]')), true)
})
