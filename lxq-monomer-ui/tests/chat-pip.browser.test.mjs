// 置顶小窗（Document Picture-in-Picture）浏览器测试：
// 覆盖"切到别的网站/标签页后小窗仍可收发、收回后状态不丢"的核心场景。
// 使用支持 Document PiP 的无头浏览器。小窗拥有独立页面，可以用它的 locator 操作；
// 从主标签页等待小窗状态时，用 pollUntil 避免依赖后台标签页的 rAF 或定时器。
import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { chromium } from 'playwright'
import { startBrowserTestServer } from './browser-test-server.mjs'

const desktop = { width: 1440, height: 900 }
const draft = '弹出置顶小窗前写下的草稿'
const user = { userId: 501, userName: 'fixture', nickName: '测试账号', emailVerified: '1' }
const contact = { conversationId: 101, peerUserId: 701, peerNickName: '林清', peerUserName: 'lin' }
const contactB = { conversationId: 102, peerUserId: 702, peerNickName: '叶蓝', peerUserName: 'yelan' }
const group = { groupId: 18, groupName: '协作测试群', memberCount: 2, myRole: 3 }
const sticker = { name: '测试贴纸', url: '/file/statics/stickers/fixture.png' }
const members = [
  { userId: 501, nickName: '测试账号', role: 3, status: '0' },
  { userId: 701, nickName: '林清', role: 3, status: '0' }
]

let run
let browser

before(async () => {
  run = await startBrowserTestServer('chat-pip', { launch: false })
  browser = await launchPipCapableBrowser(run.baseUrl)
})

after(async () => {
  await browser?.close()
  await run?.server.close()
})

/** 通过真实点击探测无头浏览器能否在安全上下文里打开 Document PiP。 */
async function launchPipCapableBrowser(baseUrl) {
  const candidate = await chromium.launch({
    headless: true,
    channel: process.env.LXQ_BROWSER_CHANNEL || 'msedge',
    executablePath: process.env.LXQ_BROWSER_EXECUTABLE || undefined
  })
  try {
    const probe = await candidate.newPage()
    try {
      await probe.route('**/__pip_probe__', (route) => route.fulfill({ contentType: 'text/html; charset=utf-8', body: '<button>打开测试小窗</button>' }))
      await probe.goto(`${baseUrl}/__pip_probe__`)
      assert.equal(await probe.evaluate(() => 'documentPictureInPicture' in window), true,
        '无头浏览器需要支持 Document Picture-in-Picture')
      await probe.evaluate(() => {
        document.querySelector('button').onclick = () => {
          window.pipProbe = documentPictureInPicture.requestWindow({ width: 240, height: 160 }).then((win) => win.close())
        }
      })
      await probe.getByRole('button', { name: '打开测试小窗' }).click()
      await probe.evaluate(() => window.pipProbe)
    } finally {
      await probe.close()
    }
    return candidate
  } catch (error) {
    await candidate.close()
    throw error
  }
}

/** Node 侧轮询等待页面内谓词为真（谓词须自包含，不得捕获 Node 变量）。 */
async function pollUntil(page, predicate, label, { timeout = 12_000, interval = 200 } = {}) {
  const deadline = Date.now() + timeout
  while (Date.now() < deadline) {
    if (await page.evaluate(predicate)) return
    await new Promise((resolve) => setTimeout(resolve, interval))
  }
  throw new Error(`pollUntil 超时: ${label}`)
}

function messages(first) {
  return Array.from({ length: 30 }, (_, index) => {
    const msgId = first + index
    return {
      msgId, conversationId: 101, senderId: 701, receiverId: user.userId, msgType: 1, status: 1,
      content: `置顶小窗历史消息 ${msgId}。${'协作记录，核对弹出置顶小窗后的阅读位置。'.repeat(msgId % 3)}`,
      sendTime: new Date(Date.UTC(2026, 11, 5, 9, msgId)).toISOString()
    }
  })
}

async function openConversation(t, { groupChat = false } = {}) {
  const page = await browser.newPage({ viewport: desktop })
  t.after(() => page.close())
  page.on('pageerror', (error) => console.log('[pageerror]', String(error).slice(0, 400)))
  page.on('console', (message) => {
    if (message.type() === 'error') console.log('[console.error]', message.text().slice(0, 400))
  })
  await page.addInitScript(() => {
    localStorage.setItem('lxq-portal-appearance:v2', JSON.stringify({ theme: 'ink', appearance: 'system' }))
    localStorage.setItem('im-desktop-notify-dismissed', '1')
  })
  await page.context().addCookies([{ name: 'Admin-Token', value: 'chat-pip-fixture', url: run.baseUrl }])
  await page.route('https://fonts.googleapis.com/**', (route) => route.fulfill({ contentType: 'text/css', body: '' }))
  const sentFrames = []
  const sentWaiters = []
  const readFrames = []
  let unread = 0
  let connectSocket
  const live = new Promise((resolve) => { connectSocket = resolve })
  await page.routeWebSocket('**/ws/chat', (socket) => {
    socket.send(JSON.stringify({ type: 'ready', data: { userId: user.userId } }))
    socket.onMessage((raw) => {
      const frame = JSON.parse(String(raw))
      if (frame.type === 'read') {
        unread = 0
        readFrames.push(frame.data.conversationId)
      }
      if (frame.type === 'message' || frame.type === 'group_message') {
        sentFrames.push(frame.data)
        sentWaiters.splice(0).forEach((resolve) => resolve(frame.data))
      }
    })
    connectSocket(socket)
  })
  await page.routeWebSocket('**/ws/game', () => {})
  await page.route(/\/(?:screen-api|dev-api)\//, (route) => {
    const { pathname } = new URL(route.request().url())
    const reply = (data) => route.fulfill({ json: { code: 200, data } })
    if (pathname.endsWith('/getInfo')) return reply({ user, roles: ['common'], permissions: [] })
    if (pathname.endsWith('/api/im/conversations')) return reply([{ ...contact, unreadCount: unread }, { ...contactB, unreadCount: 0 }])
    if (pathname.endsWith('/api/im/groups/conversations')) return reply([group])
    if (pathname.endsWith(`/api/im/groups/${group.groupId}/members`)) return reply(members)
    if (pathname.endsWith(`/api/im/groups/${group.groupId}/messages`)) {
      const [message] = messages(31)
      return reply({ records: [{ ...message, groupId: group.groupId }], pageNum: 1, hasMore: false })
    }
    if (pathname.endsWith('/api/im/stickers')) return reply([sticker])
    if (pathname.endsWith('/api/im/unread/count')) return reply({ total: unread, conversations: { 101: unread }, groups: {} })
    if (pathname.endsWith('/api/im/messages')) {
      const pageNum = Number(new URL(route.request().url()).searchParams.get('pageNum')) || 1
      return reply({ records: messages(pageNum === 1 ? 31 : 1), pageNum, hasMore: pageNum === 1 })
    }
    return reply([])
  })
  await page.goto(`${run.baseUrl}/chat?${groupChat ? `groupId=${group.groupId}` : 'conversationId=101'}`, { waitUntil: 'commit' })
  const input = page.getByRole('textbox', { name: '消息内容' })
  await input.waitFor({ timeout: 45_000 })
  await page.locator('.im-workspace[data-mode="full"]').waitFor({ state: 'attached' })
  await page.locator('.chat-window__connection.is-connected').waitFor()

  const nextSentFrame = () => new Promise((resolve) => sentWaiters.push(resolve))
  const receiveMessage = async (message) => {
    const socket = await live
    unread += 1
    socket.send(JSON.stringify({ type: 'message', data: message }))
  }
  /** 在置顶小窗文档内执行断言脚本（元素已搬进另一份 document，主文档 locator 够不着）。 */
  const inPip = (fn) => page.evaluate((src) => {
    const doc = documentPictureInPicture.window?.document
    if (!doc) return { pip: false, value: null }
    return { pip: true, value: new Function('doc', `return (${src})(doc)`)(doc) }
  }, fn.toString())
  return { page, input, sentFrames, readFrames, receiveMessage, nextSentFrame, inPip }
}

/** 完整走一遍：整页 → 点"小窗"直达置顶小窗（返回输入框原始 handle 供 DOM 身份断言）。 */
async function switchToPip(t) {
  const opened = await openConversation(t)
  const { page, input } = opened
  await input.fill(draft)
  const originalInput = await input.elementHandle()
  assert.equal(await originalInput.evaluate((el) => el.value), draft, 'fill 后应先有草稿')
  await page.getByRole('button', { name: '切换为小窗' }).click()
  await pollUntil(page, () => documentPictureInPicture.window?.document
    ?.querySelector('.im-workspace[data-mode="pip"]') != null, '点小窗应直接弹出置顶小窗')
  assert.equal(await originalInput.evaluate((el) => el.value), draft, '弹出到置顶小窗后草稿应在')
  return { ...opened, originalInput }
}

test('pinned pip window survives switching sites and keeps the chat fully usable', async (t) => {
  const { page, originalInput, sentFrames, readFrames, receiveMessage, nextSentFrame, inPip } = await switchToPip(t)

  // 内容整体搬走：主文档不再持有工作区，输入框等 DOM 身份不变（同批节点被 adoption 进 PiP 文档）
  assert.equal(await page.locator('.im-workspace').count(), 0)
  assert.equal(await originalInput.evaluate((el) => el.isConnected
    && el.ownerDocument !== document && el.ownerDocument.defaultView !== window), true)
  assert.equal(await originalInput.evaluate((el) => el.value), draft)
  // 样式搬运生效：小窗文档拿到了重置样式、组件样式与标题条
  const styled = await inPip((doc) => {
    const workspace = doc.querySelector('.im-workspace')
    return {
      margin: getComputedStyle(doc.body).margin,
      bar: Boolean(doc.querySelector('.im-workspace__bar--pip')),
      painted: getComputedStyle(workspace).backgroundColor !== 'rgba(0, 0, 0, 0)'
    }
  })
  assert.ok(styled.pip, 'PiP 窗口应存在')
  assert.equal(styled.value.margin, '0px')
  // 自定义介绍栏已按需求删除：小窗内只剩原生栏与聊天内容
  assert.equal(styled.value.bar, false)
  assert.equal(styled.value.painted, true)

  // 切到"别的网站"（同浏览器新标签页置前）。注：开着 PiP 时 Chromium 可能让原标签保持 visible，
  // 也可能转 hidden——两种都合法，小窗可用性不依赖它（isChatForeground 对 PiP 单独判真）
  const otherSite = await browser.newPage()
  t.after(() => otherSite.close())
  await otherSite.setContent('<h1>别的网站</h1>')
  await otherSite.bringToFront()
  assert.deepEqual(await inPip((doc) => doc.querySelector('.im-workspace[data-mode="pip"]') != null),
    { pip: true, value: true })

  const readCount = readFrames.length
  const incoming = { ...messages(61)[0], content: '切走网站后经小窗收到的新消息' }
  await receiveMessage(incoming)
  await pollUntil(page, () => documentPictureInPicture.window?.document
    ?.querySelector('[data-msg-id="61"]') != null, '小窗应收到新消息')
  assert.ok(readFrames.length > readCount && readFrames.includes('101'),
    `小窗可见即前台：应自动上报已读。实际 readFrames=${JSON.stringify(readFrames)}`)
  await page.getByRole('region', { name: '即时提醒' }).getByText(incoming.content).waitFor({ state: 'detached' })

  const sending = nextSentFrame()
  await originalInput.evaluate((el, text) => {
    el.value = text
    el.dispatchEvent(new Event('input', { bubbles: true }))
  }, '从小窗里发出去的消息')
  await pollUntil(page, () => {
    const button = documentPictureInPicture.window?.document.querySelector('.chat-window__send')
    return button != null && !button.disabled
  }, '发送按钮应随输入解锁')
  await page.evaluate(() => documentPictureInPicture.window.document.querySelector('.chat-window__send').click())
  assert.equal((await sending)?.content, '从小窗里发出去的消息')
  assert.equal(sentFrames.length, 1)

  // 发送会按设计清空编辑区；重新写一份草稿，验证它能跨"收回小窗"保留
  await originalInput.evaluate((el, text) => {
    el.value = text
    el.dispatchEvent(new Event('input', { bubbles: true }))
  }, draft)

  // 主标签页在站内换页面（SPA 路由），小窗不受影响；期间不应出现"后台标签"标题闪烁
  await page.bringToFront()
  await page.getByRole('link', { name: '门户论坛', exact: true }).first().click()
  await page.waitForURL('**/forum')
  assert.equal((await page.title()).startsWith('【'), false)
  assert.deepEqual(await inPip((doc) => doc.querySelector('.im-workspace[data-mode="pip"]') != null),
    { pip: true, value: true })
  // 收回（原生关闭回落页内小窗）与最小化路径由后两个用例单独覆盖
})

test('pip lets the user select emoji, stickers and group mentions while the opener is idle', { timeout: 40_000 }, async (t) => {
  const { page, nextSentFrame } = await openConversation(t, { groupChat: true })
  const [pip] = await Promise.all([
    page.waitForEvent('popup'),
    page.getByRole('button', { name: '切换为小窗' }).click()
  ])
  await pip.locator('.im-workspace[data-mode="pip"]').waitFor()
  await page.evaluate(() => { window.requestAnimationFrame = () => 0 })

  const input = pip.getByRole('textbox', { name: '消息内容' })
  const emojiToggle = pip.getByRole('button', { name: '选择表情', exact: true })
  const emojiPicker = pip.getByRole('dialog', { name: '选择表情' })
  await input.fill('前后')
  await input.press('ArrowLeft')
  await emojiToggle.click()
  await emojiPicker.getByRole('tab', { name: 'Emoji' }).click()
  await emojiPicker.getByRole('button', { name: '插入 😀', exact: true }).first().click()
  assert.equal(await input.inputValue(), '前😀后')
  assert.deepEqual(await input.evaluate((el) => [el.selectionStart, el.selectionEnd, el.ownerDocument.activeElement === el]),
    [3, 3, true])

  await input.press('Escape')
  await emojiPicker.waitFor({ state: 'hidden' })
  assert.equal(await emojiToggle.evaluate((el) => el.ownerDocument.activeElement === el), true)

  await input.fill('请 @林')
  const mentionPicker = pip.getByRole('dialog', { name: '选择要提醒的成员' })
  await mentionPicker.getByRole('option', { name: '林清' }).click()
  assert.equal(await input.inputValue(), '请 @林清 ')
  assert.equal(await input.evaluate((el) => el.selectionStart === el.value.length && el.ownerDocument.activeElement === el), true)

  await emojiToggle.click()
  await emojiPicker.waitFor()
  await pip.locator('.chat-window__header').click({ position: { x: 10, y: 10 } })
  await emojiPicker.waitFor({ state: 'hidden' })

  const sending = nextSentFrame()
  await input.press('Enter')
  const mentionFrame = await sending
  assert.deepEqual(mentionFrame.mentionUserIds, [701])
  assert.equal(mentionFrame.content, '请 @林清')

  await emojiToggle.click()
  await emojiPicker.getByRole('tab', { name: '大表情' }).click()
  const sendingSticker = nextSentFrame()
  await emojiPicker.getByRole('button', { name: `发送表情 ${sticker.name}` }).click()
  const stickerFrame = await sendingSticker
  assert.equal(stickerFrame.msgType, 2)
  assert.equal(JSON.parse(stickerFrame.content).url, sticker.url)

  await pip.getByRole('button', { name: '查看林清资料' }).click({ button: 'right' })
  await pip.getByRole('button', { name: '@ 林清', exact: true }).click()
  assert.equal(await input.inputValue(), '@林清 ')
})

test('closing the pip window natively collapses the chat to the hidden state', async (t) => {
  const { page, originalInput } = await switchToPip(t)

  // 模拟用户点 PiP 窗口原生右上角 ❌：pagehide 清理链应把内容收回页面隐藏态
  await page.evaluate(() => documentPictureInPicture.window.close())
  await pollUntil(page, () => documentPictureInPicture.window == null
    && document.querySelector('.im-workspace[data-mode="hidden"]') != null, '原生关闭后应收回到页面隐藏态')
  assert.equal(await originalInput.evaluate((el) => el.isConnected && el.ownerDocument === document), true)
  assert.equal(await originalInput.evaluate((el) => el.value), draft)
})

test('the chat reopens as a pip window from the empty state with the draft kept', async (t) => {
  const { page, originalInput } = await switchToPip(t)

  await page.evaluate(() => documentPictureInPicture.window.close())
  await pollUntil(page, () => documentPictureInPicture.window == null
    && document.querySelector('.im-workspace[data-mode="hidden"]') != null, '关闭后应收回到页面隐藏态')
  assert.equal(await originalInput.evaluate((el) => el.isConnected && el.ownerDocument === document), true)
  assert.equal(await originalInput.evaluate((el) => el.value), draft)

  // 空态"重新打开置顶小窗"应再次弹出 PiP，草稿继续保留
  await page.getByRole('button', { name: '重新打开置顶小窗' }).click()
  await pollUntil(page, () => documentPictureInPicture.window?.document
    ?.querySelector('.im-workspace[data-mode="pip"]') != null, '应能重新打开置顶小窗')
  assert.equal(await originalInput.evaluate((el) => el.value), draft)
})

test('pip window sends back to the bottom and opens conversations at the bottom', async (t) => {
  const { page, input, nextSentFrame } = await openConversation(t)
  const originalInput = await input.elementHandle()

  // 1) 整页翻到中部后弹出置顶小窗：应直接落到最底部
  const fullScroller = await page.getByRole('region', { name: '聊天消息' }).elementHandle()
  await fullScroller.evaluate((element) => { element.scrollTop = Math.floor(element.scrollHeight / 2) })
  await page.getByRole('button', { name: '切换为小窗' }).click()
  await pollUntil(page, () => documentPictureInPicture.window?.document
    ?.querySelector('.im-workspace[data-mode="pip"]') != null, '置顶小窗应打开')
  await pollUntil(page, () => {
    const element = documentPictureInPicture.window?.document?.querySelector('[aria-label="聊天消息"]')
    return element && element.scrollHeight - element.scrollTop - element.clientHeight <= 1
  }, '打开置顶小窗应位于最底部')

  // 2) 切到"别的网站"（主标签页隐藏、主窗口 rAF 停摆）后在小窗中部发消息：应回到最底部
  const otherSite = await browser.newPage()
  t.after(() => otherSite.close())
  await otherSite.setContent('<h1>别的网站</h1>')
  await otherSite.bringToFront()
  await originalInput.evaluate((el) => {
    el.closest('.chat-window')?.querySelector('[aria-label="聊天消息"]')
      ?.scrollTo({ top: Math.floor(el.closest('.chat-window').querySelector('[aria-label="聊天消息"]').scrollHeight / 2) })
  })
  const sending = nextSentFrame()
  await originalInput.evaluate((el, text) => {
    el.value = text
    el.dispatchEvent(new Event('input', { bubbles: true }))
  }, '小窗中部发出的消息')
  await pollUntil(page, () => {
    const button = documentPictureInPicture.window?.document.querySelector('.chat-window__send')
    return button != null && !button.disabled
  }, '发送按钮应随输入解锁')
  await page.evaluate(() => documentPictureInPicture.window.document.querySelector('.chat-window__send').click())
  assert.equal((await sending)?.content, '小窗中部发出的消息')
  await pollUntil(page, () => {
    const element = documentPictureInPicture.window?.document?.querySelector('[aria-label="聊天消息"]')
    return element && element.scrollHeight - element.scrollTop - element.clientHeight <= 1
  }, '发送后小窗应回到最底部')

  // 3) 小窗内切换会话（101 → 102）：新会话应从最底部开始
  await page.evaluate(() => {
    documentPictureInPicture.window.document
      .querySelector('.conversation-item[data-conversation-id="102"]')?.click()
  })
  await pollUntil(page, () => {
    const doc = documentPictureInPicture.window?.document
    return doc?.querySelector('.im-workspace[data-mode="pip"]') != null
      && doc.querySelector('[data-msg-id="60"]') != null
      && doc.querySelector('.chat-window__header')?.textContent?.includes('叶蓝') === true
  }, '应切换到会话 102')
  await pollUntil(page, () => {
    const element = documentPictureInPicture.window?.document?.querySelector('[aria-label="聊天消息"]')
    return element && element.scrollHeight - element.scrollTop - element.clientHeight <= 1
  }, '切换会话后应位于最底部')
})
