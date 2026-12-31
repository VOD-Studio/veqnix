import assert from 'node:assert/strict'
import { mkdirSync } from 'node:fs'
import { after, before, test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'

// 微信式合并图片：接收端（叠图轮播/手势/展开/灯箱）与发送端（合并/逐张、9 张上限、批次标记）端到端验证。
// 运行：LXQ_BROWSER_CHANNEL=msedge node --test tests/chat-image-stack.test.mjs
// 截图落 SHOT_DIR（默认系统临时目录）供肉眼复核。

let browser
let server
let baseUrl
const SHOT_DIR = process.env.SHOT_DIR || `${process.env.TMPDIR || process.env.TEMP || '/tmp'}/lxq-stack-shots`
mkdirSync(SHOT_DIR, { recursive: true })

const ONE_PX_PNG = Buffer.from(
  'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==', 'base64')

const COLORS = ['#c0392b', '#2e86c1', '#27ae60', '#8e44ad', '#d68910']
const svgOf = (name) => {
  const color = COLORS[Math.abs([...name].reduce((sum, ch) => sum + ch.charCodeAt(0), 0)) % COLORS.length]
  return `<svg xmlns="http://www.w3.org/2000/svg" width="300" height="400"><rect width="300" height="400" fill="${color}"/>`
    + `<text x="150" y="215" font-size="72" fill="#fff" text-anchor="middle" font-family="sans-serif">${name}</text></svg>`
}

const iso = (minute) => new Date(Date.UTC(2026, 10, 23, 9, minute)).toISOString()
const imageMsg = (msgId, senderId, name, batch) => ({
  msgId,
  conversationId: 101,
  senderId,
  receiverId: senderId === 501 ? 701 : 501,
  msgType: 2,
  status: 1,
  content: JSON.stringify(batch ? { url: `/file/statics/t/${name}.png`, ...batch } : { url: `/file/statics/t/${name}.png` }),
  sendTime: iso(msgId)
})

// 对方三张合并图（故意乱序：msgId 11/12/13 对应 i=2/0/1，封面应是 i=0 即 c0）+ 一张单图 + 己方两张合并图
const HISTORY = [
  imageMsg(11, 701, 'c2', { batch: 'peerbatch01', i: 2, n: 3 }),
  imageMsg(12, 701, 'c0', { batch: 'peerbatch01', i: 0, n: 3 }),
  imageMsg(13, 701, 'c1', { batch: 'peerbatch01', i: 1, n: 3 }),
  imageMsg(14, 701, 'solo'),
  imageMsg(15, 501, 'm0', { batch: 'ownbatch001', i: 0, n: 2 }),
  imageMsg(16, 501, 'm1', { batch: 'ownbatch001', i: 1, n: 2 })
]

before(async () => {
  ({ browser, server, baseUrl } = await startBrowserTestServer('chat-image-stack'))
})

after(async () => {
  await browser?.close()
  await server?.close()
})

async function openChat(page, { theme = 'ink', history = HISTORY, hasMore = false, conversations = null, hold = null, passthrough = null } = {}) {
  const frames = []
  let uploadSeq = 0
  await page.route('https://fonts.googleapis.com/**', route => route.fulfill({ contentType: 'text/css', body: '' }))
  await page.context().addCookies([{ url: baseUrl, name: 'Admin-Token', value: 'stack-fixture' }])
  await page.addInitScript((currentTheme) => {
    const key = navigator.userAgent.includes('YunmenhuApp') ? 'lxq-portal-appearance:v1' : 'lxq-portal-appearance:v2'
    localStorage.setItem(key, JSON.stringify({ theme: currentTheme, appearance: 'system' }))
    localStorage.setItem('im-desktop-notify-dismissed', '1')
  }, theme)
  await page.route(/\/(?:screen-api|dev-api|statics)\//, (route) => {
    const url = new URL(route.request().url())
    if (passthrough?.test(url.pathname)) return route.fallback()
    const reply = (data) => route.fulfill({ json: { code: 200, data } })
    if (/^\/screen-api\/file\/(thumb|statics)\//.test(url.pathname)) {
      const name = url.pathname.split('/').pop().replace(/\.\w+$/, '')
      return route.fulfill({ contentType: 'image/svg+xml', body: svgOf(name) })
    }
    switch (url.pathname) {
      case '/screen-api/system/user/getInfo':
        return reply({ user: { userId: 501, nickName: '测试账号', emailVerified: '1' }, roles: ['common'], permissions: [] })
      case '/screen-api/api/im/conversations':
        return reply(conversations ?? [{ conversationId: 101, peerUserId: 701, peerNickName: '林清', peerUserName: 'lin' }])
      case '/screen-api/api/im/messages':
        return reply({ records: history, pageNum: 1, hasMore })
      case '/screen-api/file/upload':
        uploadSeq += 1
        return reply({ url: `/statics/up/u${uploadSeq}.png` })
      default:
        return reply([])
    }
  })
  await page.routeWebSocket('**/ws/chat', (socket) => {
    socket.send(JSON.stringify({ type: 'ready', data: { userId: 501 } }))
    let msgId = 100
    socket.onMessage(async (raw) => {
      const frame = JSON.parse(String(raw))
      frames.push(frame)
      if (!['message', 'group_message'].includes(frame.type)) return
      if (hold) await hold
      const target = conversations?.find(c => c.peerUserId === frame.data.receiverId)
      msgId += 1
      socket.send(JSON.stringify({
        type: frame.type + '_ack',
        data: { ...frame.data, msgId, conversationId: target?.conversationId ?? 101, senderId: 501, status: 0, sendTime: new Date().toISOString() }
      }))
    })
  })
  await page.routeWebSocket('**/ws/game', () => {})
  await page.goto(`${baseUrl}/chat?conversationId=101`)
  if (history.length) await page.locator('.message-row').first().waitFor()
  else await page.locator('.chat-window__composer').waitFor()
  // 聊天页进入后有一段"初次触底"（定时器 + 图片加载补滚）会把滚动位置拽回底部，
  // 等它收尾后再滚动/取坐标，否则叠图可能被拽出视口、测的是屏幕外的点
  await page.waitForTimeout(1500)
  return frames
}

/** 轮询等待条件成立（WS 帧、上传都是异步到达） */
async function until(check, what, timeout = 10_000) {
  const end = Date.now() + timeout
  while (Date.now() < end) {
    if (await check()) return
    await new Promise((resolve) => setTimeout(resolve, 50))
  }
  assert.fail(`等待超时：${what}`)
}

/** 把元素滚到聊天区中部并确认在视口内（返回最新的 boundingBox，坐标可直接喂给鼠标/触摸） */
async function inView(locator) {
  await locator.evaluate((el) => el.scrollIntoView({ block: 'center' }))
  await locator.page().waitForTimeout(250)
  const box = await locator.boundingBox()
  assert.ok(box && box.y >= 0, `元素应在视口内：${JSON.stringify(box)}`)
  return box
}

const stacks = (page) => page.locator('.imgstack')
const peerStack = (page) => stacks(page).nth(0)
const ownStack = (page) => stacks(page).nth(1)
const countText = (stack) => stack.locator('.imgstack__count').innerText()

async function newPage(opts = {}) {
  const page = await browser.newPage({ viewport: { width: 1440, height: 900 }, ...opts })
  return page
}

test('同批次相邻图片折叠成叠图：按序号取封面、单图不受影响、非批次不误叠', async () => {
  const page = await newPage()
  try {
    await openChat(page)
    await stacks(page).first().waitFor()
    assert.equal(await stacks(page).count(), 2, '对方 3 张一组、己方 2 张一组，共两个叠图')
    assert.equal(await page.locator('.message-row__image').count(), 1, '单张图仍走原图片气泡')

    for (const image of [page.locator('.message-row__image img'), peerStack(page).locator('.is-front img')]) {
      await image.scrollIntoViewIfNeeded()
      await until(() => image.evaluate(el => el.naturalHeight === 400), '图片载入')
      const box = await image.boundingBox()
      assert.ok(Math.abs(box.width / box.height - .75) < .01, JSON.stringify(box))
      assert.equal(await image.evaluate(el => getComputedStyle(el).objectFit), 'contain')
    }
    const stack = peerStack(page)
    assert.equal((await stack.locator('.imgstack__toggle').innerText()).replace(/\s+/g, ''), '展开3')
    assert.equal(await stack.locator('.imgstack__card').count(), 3)
    const frontSrc = await stack.locator('.imgstack__card.is-front img').getAttribute('src')
    assert.match(frontSrc, /\/c0\.png/, '封面应是 i=0 的那张（msgId 乱序也按序号排）')
    assert.equal(await countText(stack), '1/3')
    assert.equal((await ownStack(page).locator('.imgstack__toggle').innerText()).replace(/\s+/g, ''), '展开2')
    await page.screenshot({ path: `${SHOT_DIR}/01-collapsed.png` })
  } finally {
    await page.close()
  }
})

test('展开胶囊与头像反向：对方发的在叠图右侧，自己发的在左侧', async () => {
  const page = await newPage()
  try {
    await openChat(page)
    await stacks(page).first().waitFor()
    const box = async (loc) => loc.boundingBox()
    const peerDeck = await box(peerStack(page).locator('.imgstack__deck'))
    const peerToggle = await box(peerStack(page).locator('.imgstack__toggle'))
    const ownDeck = await box(ownStack(page).locator('.imgstack__deck'))
    const ownToggle = await box(ownStack(page).locator('.imgstack__toggle'))
    assert.ok(peerToggle.x > peerDeck.x + peerDeck.width - 1, '对方：胶囊在叠图右侧')
    assert.ok(ownToggle.x + ownToggle.width < ownDeck.x + 1, '自己：胶囊在叠图左侧（贴聊天区中间）')
    // 叠图与同列单图左缘对齐（叠图自身不加内边距，邻卡露边落在头像↔气泡间距里）
    const solo = await box(page.locator('.message-row__image').first())
    assert.ok(Math.abs(peerDeck.x - solo.x) < 1, `叠图左缘 ${peerDeck.x} 应与单图左缘 ${solo.x} 对齐`)
    const peerMid = peerToggle.y + peerToggle.height / 2
    assert.ok(Math.abs(peerMid - (peerDeck.y + peerDeck.height / 2)) < 3, '收起态胶囊垂直居中于叠图')
  } finally {
    await page.close()
  }
})

test('轮播：箭头 / 方向键 / 鼠标拖动切换，首尾有边界，点按进灯箱可翻整组', async () => {
  const page = await newPage()
  try {
    await openChat(page)
    const stack = peerStack(page)
    const deck = stack.locator('.imgstack__deck')
    await deck.waitFor()
    await deck.hover()

    await stack.locator('.imgstack__nav.is-next').click()
    assert.equal(await countText(stack), '2/3')
    assert.match(await stack.locator('.imgstack__card.is-front img').getAttribute('src'), /\/c1\.png/)

    await deck.focus()
    await page.keyboard.press('ArrowLeft')
    assert.equal(await countText(stack), '1/3')
    await page.keyboard.press('ArrowLeft')
    assert.equal(await countText(stack), '1/3', '首张再往左不越界')

    // 鼠标拖动：向左拖过 22% 宽度翻到下一张
    const rect = await deck.boundingBox()
    const cx = rect.x + rect.width / 2
    const cy = rect.y + rect.height / 2
    await page.mouse.move(cx, cy)
    await page.mouse.down()
    await page.mouse.move(cx - 40, cy, { steps: 4 })
    await page.mouse.move(cx - 140, cy, { steps: 6 })
    await page.screenshot({ path: `${SHOT_DIR}/02-dragging.png` })
    await page.mouse.up()
    assert.equal(await countText(stack), '2/3', '拖动超过阈值应翻页')
    assert.equal(await page.locator('dialog.image-lightbox[open]').count(), 0, '拖动结束的补发 click 不能误开灯箱')

    // 拖不够不翻
    await page.mouse.move(cx, cy)
    await page.mouse.down()
    await page.mouse.move(cx - 20, cy, { steps: 3 })
    await page.mouse.up()
    assert.equal(await countText(stack), '2/3', '拖动不足阈值回弹')

    // 点按进灯箱，序号与当前卡一致，可翻整组
    await deck.click({ position: { x: rect.width / 2, y: rect.height / 3 } })
    const box = page.locator('dialog.image-lightbox[open]')
    await box.waitFor()
    assert.equal((await box.locator('.image-lightbox__count').innerText()).replace(/\s+/g, ''), '2/6')
    await page.keyboard.press('ArrowRight')
    assert.equal((await box.locator('.image-lightbox__count').innerText()).replace(/\s+/g, ''), '3/6')
    await page.keyboard.press('Escape')
    await box.waitFor({ state: 'detached' }).catch(() => {})
    assert.equal(await page.locator('dialog.image-lightbox[open]').count(), 0)
    assert.equal(await countText(stack), '3/3', '灯箱里翻到哪张，关闭后叠图就停在哪张')
  } finally {
    await page.close()
  }
})

test('聊天小窗内的图片菜单和预览受窗口边界约束', async () => {
  const page = await newPage({ reducedMotion: 'reduce' })
  try {
    await openChat(page)
    await page.getByRole('button', { name: '切换为小窗' }).click()
    const inPip = (fn) => page.evaluate((src) => {
      const doc = documentPictureInPicture.window?.document
      if (!doc) return null
      return new Function('doc', `return (${src})(doc)`)(doc)
    }, fn.toString())
    const pollPip = async (fn, label) => {
      const deadline = Date.now() + 12_000
      while (Date.now() + 200 < deadline) {
        if (await inPip(fn)) return true
        await new Promise((resolve) => setTimeout(resolve, 200))
      }
      throw new Error(`pollPip 超时: ${label}`)
    }
    await pollPip((doc) => doc.querySelector('.im-workspace[data-mode="pip"]') != null, '置顶小窗应打开')
    const overflow = await inPip((doc) => getComputedStyle(doc.documentElement).overflow)
    assert.equal(await pollPip((doc) => doc.querySelector('.imgstack__deck') != null, '叠图应存在'), true)

    // 右键叠图 → 受约束菜单出现在小窗内；Esc（经事件转发）关闭
    await inPip((doc) => {
      const deck = doc.querySelector('.imgstack__deck')
      deck.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true, button: 2 }))
      deck.dispatchEvent(new MouseEvent('contextmenu', { bubbles: true, cancelable: true, button: 2 }))
    })
    await pollPip((doc) => doc.querySelector('.message-menu[data-contained]') != null, '菜单应打开')
    assert.equal(await pollPip((doc) => {
      const menu = doc.querySelector('.message-menu[data-contained]')
      if (!menu) return false
      return [...menu.querySelectorAll('button')].some((item) => item.textContent.trim() === '引用')
    }, '菜单应有引用项'), true)
    assert.equal(await inPip((doc) => {
      const menu = doc.querySelector('.message-menu[data-contained]')
      const frame = doc.querySelector('.im-workspace')
      if (!menu || !frame) return false
      const a = menu.getBoundingClientRect()
      const b = frame.getBoundingClientRect()
      return a.x >= b.x && a.y >= b.y && a.x + a.width <= b.x + b.width + 1 && a.y + a.height <= b.y + b.height + 1
    }), true, '菜单不可超出小窗边缘')
    await inPip((doc) => doc.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true })))
    await pollPip((doc) => doc.querySelector('.message-menu[data-contained]') == null, 'Esc 后菜单应关闭')

    // 点叠图 → 受约束灯箱；方向键翻页、Esc 关闭均经小窗文档事件转发生效
    await inPip((doc) => { doc.querySelector('.imgstack__deck').click() })
    await pollPip((doc) => doc.querySelector('dialog.image-lightbox[data-contained][open]') != null, '灯箱应打开')
    assert.equal(await inPip((doc) => getComputedStyle(doc.documentElement).overflow), overflow, '灯箱不得锁整页滚动')
    assert.equal(await inPip((doc) => {
      const box = doc.querySelector('dialog.image-lightbox[data-contained][open]')
      const frame = doc.querySelector('.im-workspace')
      if (!box || !frame) return false
      const a = box.getBoundingClientRect()
      const b = frame.getBoundingClientRect()
      return a.x >= b.x && a.y >= b.y && a.x + a.width <= b.x + b.width + 1 && a.y + a.height <= b.y + b.height + 1
    }), true, '灯箱不可超出小窗边缘')
    await inPip((doc) => doc.querySelector('dialog.image-lightbox[data-contained][open]')
      ?.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true })))
    await pollPip((doc) => {
      const count = doc.querySelector('dialog.image-lightbox[data-contained][open] .image-lightbox__count')
      return count && count.textContent.replace(/\s+/g, '') === '2/6'
    }, '方向键应翻到第 2 张')
    await inPip((doc) => doc.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true })))
    await pollPip((doc) => doc.querySelector('dialog.image-lightbox[data-contained][open]') == null, 'Esc 后灯箱应关闭')
  } finally {
    await page.close()
  }
})

async function assertInside(workspace, overlay) {
  const [frame, popup] = await Promise.all([workspace.boundingBox(), overlay.boundingBox()])
  assert.ok(popup.x >= frame.x && popup.y >= frame.y, '弹层不可超出小窗左上边缘')
  assert.ok(popup.x + popup.width <= frame.x + frame.width && popup.y + popup.height <= frame.y + frame.height,
    '弹层不可超出小窗右下边缘')
}

test('单条消息里的图集同样折叠成叠图：可滑动、展开，引用指向当前这张', async () => {
  const page = await newPage({ reducedMotion: 'reduce' })
  try {
    const images = ['c0', 'c1', 'c2'].map((name) => ({ url: `/file/statics/t/${name}.png` }))
    const gallery = { ...imageMsg(21, 701, 'c0'), content: JSON.stringify({ url: images[0].url, images }) }
    await openChat(page, { history: [gallery] })
    const stack = stacks(page).first()
    assert.equal(await stacks(page).count(), 1)
    assert.equal(await countText(stack), '1/3')
    await inView(stack)
    await stack.locator('.imgstack__deck').hover()
    await stack.locator('.imgstack__nav.is-next').click()
    assert.equal(await countText(stack), '2/3')
    await page.screenshot({ path: `${SHOT_DIR}/09-gallery-collapsed.png` })

    const quote = async (target, label) => {
      await target.click({ button: 'right' })
      await page.getByRole('group', { name: '消息操作' }).getByRole('button', { name: '引用', exact: true }).click()
      await page.locator('.chat-window__composer').getByText(label).first().waitFor()
      await page.getByRole('button', { name: '取消引用' }).click()
    }
    await quote(stack.locator('.imgstack__deck'), '图片 第 2 张')

    await stack.locator('.imgstack__toggle').click()
    const cells = stack.locator('.imgstack__cell')
    await cells.nth(2).waitFor()
    assert.equal(await cells.count(), 3)
    await page.screenshot({ path: `${SHOT_DIR}/10-gallery-expanded.png` })
    await quote(cells.nth(2), '图片 第 3 张')
    await cells.nth(2).locator('button').click()
    const box = page.locator('dialog.image-lightbox[open]')
    await box.waitFor()
    assert.equal((await box.locator('.image-lightbox__count').innerText()).replace(/\s+/g, ''), '3/3')
  } finally {
    await page.close()
  }
})

test('展开成九宫格：列数、胶囊切换、点格子进灯箱定位到对应张、可再收起', async () => {
  const page = await newPage()
  try {
    await openChat(page)
    const stack = peerStack(page)
    await stack.locator('.imgstack__toggle').click()
    const grid = stack.locator('.imgstack__grid')
    await grid.waitFor()
    assert.equal(await stack.locator('.imgstack__cell').count(), 3)
    assert.equal((await stack.locator('.imgstack__toggle').innerText()).replace(/\s+/g, ''), '收起')
    assert.equal(await grid.evaluate((el) => getComputedStyle(el).gridTemplateColumns.split(' ').length), 3, '3 张走三列')
    assert.equal(await ownStack(page).locator('.imgstack__deck').count(), 1, '展开只影响本组，另一组保持收起')
    await page.waitForTimeout(500)
    await page.screenshot({ path: `${SHOT_DIR}/03-expanded.png` })

    await stack.locator('.imgstack__cell').nth(2).click()
    const box = page.locator('dialog.image-lightbox[open]')
    await box.waitFor()
    assert.equal((await box.locator('.image-lightbox__count').innerText()).replace(/\s+/g, ''), '3/6')
    await page.keyboard.press('Escape')

    await stack.locator('.imgstack__toggle').click()
    await stack.locator('.imgstack__deck').waitFor()
    assert.equal((await stack.locator('.imgstack__toggle').innerText()).replace(/\s+/g, ''), '展开3')
  } finally {
    await page.close()
  }
})

test('展开叠图后右键第三格，发送引用和跳转都指向该格的消息 ID', async t => {
  const page = await newPage({ reducedMotion: 'reduce' })
  t.after(() => page.close())
  const frames = await openChat(page)
  const stack = peerStack(page)
  await stack.locator('.imgstack__toggle').click()
  await stack.locator('.imgstack__cell-image').nth(2).click({ button: 'right' })
  await page.getByRole('button', { name: '引用', exact: true }).click()
  assert.match(await page.locator('.chat-window__quote-thumb').getAttribute('src'), /c2\.png/)
  await page.getByRole('textbox', { name: '消息内容' }).fill('最后这张')
  await page.getByRole('button', { name: '发送消息', exact: true }).click()
  await until(() => frames.some(f => f.data?.msgType === 5), '引用帧')
  assert.equal(JSON.parse(frames.find(f => f.data?.msgType === 5).data.content).quoteId, 11)
  await page.locator('.message-row__quoted').click()
  await stack.locator('.imgstack__deck').waitFor()
  assert.match(await countText(stack), /3\/3/)
})

test('右键菜单作用于当前这张：撤回这张 / 引用的是当前卡', async () => {
  const page = await newPage()
  try {
    await openChat(page)
    const stack = ownStack(page)
    // 己方消息是 2025 年 11 月的固定时间，已超 2 分钟撤回窗口：菜单不应出现撤回项，但引用仍在
    await stack.locator('.imgstack__deck').click({ button: 'right' })
    const menu = page.locator('.message-menu')
    await menu.waitFor()
    const labels = await menu.locator('button').allInnerTexts()
    assert.ok(labels.includes('引用'))
    assert.ok(!labels.some((label) => label.startsWith('撤回')), `超窗口不应有撤回：${labels}`)
  } finally {
    await page.close()
  }
})

for (const { width, theme } of [{ width: 390, theme: 'ink' }, { width: 390, theme: 'tech' }, { width: 768, theme: 'ink' }]) {
  test(`窄屏 ${width}px / ${theme}：叠图 + 胶囊不溢出视口、手指滑动翻页`, async () => {
    const page = await newPage({ viewport: { width, height: 844 }, hasTouch: true, isMobile: true })
    try {
      await openChat(page, { theme })
      const stack = peerStack(page)
      await stack.locator('.imgstack__deck').waitFor()
      const fits = await page.evaluate(() => ({
        scrollWidth: document.documentElement.scrollWidth,
        innerWidth: window.innerWidth,
        stacks: [...document.querySelectorAll('.imgstack')].map((el) => el.getBoundingClientRect().right)
      }))
      assert.ok(fits.scrollWidth <= fits.innerWidth, `页面不应横向滚动：${JSON.stringify(fits)}`)
      fits.stacks.forEach((right) => assert.ok(right <= fits.innerWidth + 0.5, `叠图右缘 ${right} 超出视口 ${fits.innerWidth}`))
      await page.screenshot({ path: `${SHOT_DIR}/04-mobile-${width}-${theme}.png` })

      // 触屏横向滑动翻页（CDP 触摸事件）
      const rect = await inView(stack.locator('.imgstack__deck'))
      assert.equal(await stack.locator('.imgstack__nav').count() === 0
        || await stack.locator('.imgstack__nav').first().isVisible(), false, '触屏不应出现悬停箭头（会截走从边缘起手的滑动）')
      const client = await page.context().newCDPSession(page)
      const y = rect.y + rect.height / 2
      const x0 = rect.x + rect.width * 0.85 // 靠右缘起手：旧版本这里是看不见的"下一张"按钮，会截走手势
      const touch = (type, x) => client.send('Input.dispatchTouchEvent', {
        type, touchPoints: type === 'touchEnd' ? [] : [{ x, y }]
      })
      await touch('touchStart', x0)
      for (const dx of [20, 60, 110, 150]) await touch('touchMove', x0 - dx)
      await touch('touchEnd', x0 - 150)
      await page.waitForTimeout(450)
      assert.equal(await countText(stack), '2/3', '触屏左滑翻到下一张')
    } finally {
      await page.close()
    }
  })
}

test('手机聊天大图跟随双指中心缩放、拖动，切图和取消手势后可继续操作', async t => {
  const page = await newPage({ viewport: { width: 390, height: 844 }, hasTouch: true, isMobile: true,
    userAgent: 'Android YunmenhuApp/1.4.1', reducedMotion: 'reduce' })
  t.after(() => page.close())
  await openChat(page, { theme: 'porcelain' })
  const stack = peerStack(page)
  await inView(stack)
  await stack.locator('.imgstack__toggle').tap()
  await stack.locator('.imgstack__cell').first().tap()
  const box = page.locator('dialog.image-lightbox[open]')
  const image = box.locator('.chat-original')
  await image.waitFor()
  await image.evaluate(img => img.decode())
  const before = await image.boundingBox()
  const client = await page.context().newCDPSession(page)
  const touch = (type, ...xs) => client.send('Input.dispatchTouchEvent', {
    type, touchPoints: xs.map((x, id) => ({ x, y: 400, id }))
  })
  const zoom = () => image.evaluate(el => Math.round(new DOMMatrixReadOnly(getComputedStyle(el).transform).a * 100) + '%')
  await touch('touchStart', 110, 190)
  await touch('touchMove', 70, 230)
  await touch('touchEnd')
  await until(async () => await zoom() === '200%', '双指张开放大到 200%')
  const enlarged = await image.boundingBox()
  assert.ok(Math.abs(enlarged.x - (150 + (before.x - 150) * 2)) < 2, '缩放锚点应保持在两指中心')
  assert.equal(await page.evaluate(() => visualViewport.scale), 1)
  await touch('touchStart', 180)
  await touch('touchMove', 220)
  await touch('touchEnd')
  assert.ok(Math.abs((await image.boundingBox()).x - enlarged.x - 40) < 2)
  await touch('touchStart', 80, 320)
  await touch('touchMove', 185, 215)
  await touch('touchCancel')
  assert.equal(await zoom(), '100%')
  await touch('touchStart', 180, 210)
  await touch('touchMove', 35, 355)
  await touch('touchEnd')
  assert.equal(await zoom(), '500%')
  assert.equal(await box.getByRole('button', { name: '下一张' }).isVisible(), false)
  await page.keyboard.press('ArrowRight')
  assert.equal(await zoom(), '100%')
  assert.equal(await box.locator('.image-lightbox__zoom').isVisible(), false)
  await box.tap({position:{x:140,y:380}})
  await box.tap({position:{x:140,y:380}})
  await until(async () => await zoom() === '200%', '双击放大到 200%')
  await box.tap({position:{x:140,y:380}})
  await box.tap({position:{x:140,y:380}})
  await until(async () => await zoom() === '100%', '再次双击复位')
})

test('发送大图时上传文件保留原始字节', async t => {
  const page = await newPage()
  t.after(() => page.close())
  await openChat(page, { history: [] })
  // 保持图片可解码，在末尾添加足以触发旧版客户端重编码的测试数据。
  const buffer = Buffer.concat([ONE_PX_PNG, Buffer.alloc(1100 * 1024, 7)])
  const upload = page.waitForRequest('**/file/upload')
  await page.locator('input[type="file"][accept="image/*"][multiple]').setInputFiles({
    name: 'original.png', mimeType: 'image/png', buffer
  })
  await page.getByRole('button', { name: '发送消息' }).click()
  assert.ok((await upload).postDataBuffer().includes(buffer))
})

test('发送端：≥2 张出现合并/逐张开关；合并发送共用批次标记，逐张不带；偏好持久化', async () => {
  const page = await newPage()
  try {
    const frames = await openChat(page, { history: [] })
    const imageInput = page.locator('input[type="file"][accept="image/*"][multiple]')
    const files = (n) => Array.from({ length: n }, (_, i) => ({ name: `p${i}.png`, mimeType: 'image/png', buffer: ONE_PX_PNG }))
    const imageFrames = () => frames.filter((f) => f.type === 'message' && f.data?.msgType === 2)

    // 1 张：没有方式开关
    await imageInput.setInputFiles(files(1))
    await page.locator('.chat-window__staging-item').first().waitFor()
    assert.equal(await page.locator('.chat-window__stage-mode').count(), 0, '单张无需选择发送方式')
    await page.locator('.chat-window__staging-remove').click()

    // 一次选 10 张：封顶 9 张
    await imageInput.setInputFiles(files(10))
    await page.locator('.chat-window__staging-item').nth(8).waitFor()
    await page.waitForTimeout(300)
    assert.equal(await page.locator('.chat-window__staging-item').count(), 9, '一次最多 9 张')
    assert.equal((await page.locator('.chat-window__staging-count').innerText()).replace(/\s+/g, ''), '9/9')
    await page.screenshot({ path: `${SHOT_DIR}/05-staging.png` })
    // 清空
    while (await page.locator('.chat-window__staging-remove').count() > 3) await page.locator('.chat-window__staging-remove').first().click()

    // 默认逐张，主动选择合并展示也保留逐条消息
    assert.equal(await page.locator('.chat-window__stage-mode button.is-active').innerText(), '逐张发送')
    await page.getByRole('radio', { name: '合并展示' }).click()
    assert.equal(await page.locator('.chat-window__stage-mode button.is-active').innerText(), '合并展示')
    await page.getByRole('button', { name: '发送消息' }).click()
    await until(() => imageFrames().length === 3, '三张合并图的 WS 帧')
    const merged = imageFrames().map((f) => JSON.parse(f.data.content))
    assert.equal(merged.length, 3)
    assert.equal(new Set(merged.map((c) => c.batch)).size, 1, '三张共用同一个批次 ID')
    assert.deepEqual(merged.map((c) => c.i).sort(), [0, 1, 2])
    merged.forEach((c) => { assert.equal(c.n, 3); assert.match(c.batch, /^[A-Za-z0-9_-]{6,40}$/) })
    assert.equal(await page.locator('.imgstack__card').count(), 3, '己方发出的三张也叠成一组')
    await page.screenshot({ path: `${SHOT_DIR}/06-sent-merged.png` })

    // 切到逐张发送，偏好持久化
    await imageInput.setInputFiles(files(3))
    await page.locator('.chat-window__stage-mode').waitFor()
    await page.getByRole('radio', { name: '逐张发送' }).click()
    assert.equal(await page.evaluate(() => localStorage.getItem('lxq:im-stack-media')), '0')
    const before = imageFrames().length
    await page.getByRole('button', { name: '发送消息' }).click()
    await until(() => imageFrames().length === before + 3, '三张逐张图的 WS 帧')
    const solo = imageFrames().slice(before).map((f) => JSON.parse(f.data.content))
    assert.equal(solo.length, 3)
    solo.forEach((c) => { assert.equal(c.batch, undefined); assert.deepEqual(Object.keys(c), ['url']) })
    assert.equal(await page.locator('.imgstack').count(), 1, '逐张发的不叠，原合并组不受影响')

    // 刷新后偏好仍是逐张
    await page.reload()
    await page.locator('.message-row').first().waitFor().catch(() => {})
    await imageInput.setInputFiles(files(2))
    await page.locator('.chat-window__stage-mode').waitFor()
    assert.equal(await page.locator('.chat-window__stage-mode button.is-active').innerText(), '逐张发送')
  } finally {
    await page.close()
  }
})

test('accept=image/* 放宽后：不适合内联的图片按原文件暂存', async () => {
  const page = await newPage()
  try {
    await openChat(page, { history: [] })
    const imageInput = page.locator('input[type="file"][accept="image/*"][multiple]')
    assert.equal(await imageInput.getAttribute('accept'), 'image/*', '用 image/* 才能让安卓浏览器进相册多选')
    await imageInput.setInputFiles([
      { name: 'a.png', mimeType: 'image/png', buffer: ONE_PX_PNG },
      { name: 'b.bmp', mimeType: 'image/bmp', buffer: ONE_PX_PNG },
      { name: 'c.heic', mimeType: 'image/heic', buffer: ONE_PX_PNG },
      { name: 'd.png', mimeType: 'image/png', buffer: ONE_PX_PNG }
    ])
    await page.locator('.chat-window__staging-item').nth(1).waitFor()
    await page.waitForTimeout(300)
    assert.equal(await page.locator('.chat-window__staging-item').count(), 2, '只有 2 张 png 进暂存区')
    const staged = page.getByRole('list', { name: '待发送文件' })
    await staged.getByText('b.bmp').waitFor()
    await staged.getByText('c.heic').waitFor()
  } finally {
    await page.close()
  }
})

test('收到 AVIF 原图时单图和图集都直接显示，不请求缩略图', async t => {
  const avif = Buffer.from('AAAAIGZ0eXBhdmlmAAAAAGF2aWZtaWYxbWlhZk1BMUIAAADrbWV0YQAAAAAAAAAhaGRscgAAAAAAAAAAcGljdAAAAAAAAAAAAAAAAAAAAAAOcGl0bQAAAAAAAQAAAB5pbG9jAAAAAEQAAAEAAQAAAAEAAAETAAAASQAAAChpaW5mAAAAAAABAAAAGmluZmUCAAAAAAEAAGF2MDFDb2xvcgAAAABqaXBycAAAAEtpcGNvAAAAFGlzcGUAAAAAAAABQAAAAUAAAAAQcGl4aQAAAAADCAgIAAAADGF2MUOBAAwAAAAAE2NvbHJuY2x4AAEADQAGgAAAABdpcG1hAAAAAAAAAAEAAQQBAoMEAAAAUW1kYXQSAAoKGCIn8/aICGg0IDI5ETHh4ZlAgggnlAAAAMIRaNaU+W/ZQ+WwXcTEFFbOycCgIC6WfIHmssOYyXs86YwPdLlDw6OF1XSC', 'base64')
  const photo = { url: '/file/statics/kizuna/photo.avif', width: 1280, height: 960 }
  const history = [photo, { ...photo, images: [photo, photo] }]
    .map((content, index) => ({ ...imageMsg(index + 1, 701, ''), content: JSON.stringify(content) }))
  const page = await newPage()
  t.after(() => page.close())
  const requested = []
  page.on('request', request => { if (request.url().includes('photo.avif')) requested.push(new URL(request.url()).pathname) })
  await page.context().route('**/file/statics/kizuna/photo.avif', route => route.fulfill({ contentType: 'image/avif', body: avif }))
  await page.context().route('**/file/thumb/kizuna/photo.avif*', route => route.fulfill({ status: 404 }))
  await openChat(page, { history, passthrough: /\/kizuna\// })
  const images = page.locator('.message-row__image img, .imgstack__card img')
  await until(() => images.evaluateAll(list => list.length === 3
    && list.every(el => el.complete && el.naturalWidth === 320)), '三处 AVIF 都应显示')
  assert.equal(await page.getByText('加载失败').count(), 0)
  assert.deepEqual([...new Set(requested)], ['/screen-api/file/statics/kizuna/photo.avif'])
})

test('隐私模式在通知、标签、站内悬浮卡片中都不泄露消息', async t => {
  const page = await newPage()
  t.after(() => page.close())
  await openChat(page)
  const result = await page.evaluate(async () => {
    const { notifyIncomingMessage, notifyState } = await import('/src/screen/features/im/notify.js')
    const { useSitePreferencesStore } = await import('/src/screen/app/store/sitePreferences.js')
    const prefs = useSitePreferencesStore()
    const desktop = []
    window.Notification = class {
      static permission = 'granted'
      constructor(title, opts) { desktop.push({ title, ...opts }) }
    }
    Object.defineProperty(document, 'visibilityState', { configurable: true, value: 'hidden' })
    const send = () => notifyIncomingMessage({ conversations: [{ conversationId: 90, peerRemark: '私密姓名', peerAvatar: '/private.jpg' }] },
      { conversationId: 90, msgType: 1, content: '私密正文' }, { mentioned: true })
    prefs.setDesktopNotifyDetailMode('full')
    send()
    prefs.setDesktopNotifyDetailMode('hidden')
    send()
    await new Promise(resolve => setTimeout(resolve, 1350))
    return { desktop, title: document.title, toast: document.querySelector('.im-toast-stack').textContent,
      avatar: notifyState.toasts[0].avatar }
  })
  const full = result.desktop.shift()
  assert.match(full.body, /私密正文/)
  assert.doesNotMatch(JSON.stringify(result), /私密|private.jpg/)
  assert.match(result.title, /你有新消息/)
  assert.equal(result.desktop[0].title, '云门户 · 新消息')
  assert.match(result.toast, /点击查看/)
})

test('手机从单条视频横滑至跨日图片、跨页加载更早视频，批量保存原件', {timeout:45000}, async t => {
  const page = await newPage({ viewport:{ width:390, height:844 }, isMobile:true, hasTouch:true,
    userAgent:'Android YunmenhuApp/1.9.0', reducedMotion:'reduce' })
  t.after(() => page.close())
  page.setDefaultTimeout(15000)
  await page.addInitScript(() => {
    window.saves = []
    window.Yunmenhu = { postMessage(raw) {
      const msg = JSON.parse(raw)
      if (msg.type.startsWith('save')) saves.push(msg)
      this.onmessage({data: JSON.stringify({...msg, ok:true, protocol:1, capabilities:['ready','saveFile','saveAlbum']})})
    } }
  })
  const videoBytes = Buffer.from(
    'GkXfo59ChoEBQveBAULygQRC84EIQoKEd2VibUKHgQJChYECGFOAZwH/////////EU2bdKtNu4tTq4QVSalmU6yBoU27i1OrhBZUrmtTrIHLTbuMU6uEElTDZ1OsggEc7AEAAAAAAABoAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAVSalmpSrXsYMPQkBNgIxMYXZmNjEuMS4xMDBXQYxMYXZmNjEuMS4xMDAWVK5rzK4BAAAAAAAAQ9eBAXPFiGmQb07QJt6enIEAIrWcg3VuZIiBAIaFVl9WUDmDgQEj44OEBfXhAOCUsIEguoEgmoECVbCIVbeBAlW4gQISVMNn2nNzn2PAgGfImUWjh0VOQ09ERVJEh4xMYXZmNjEuMS4xMDBzc7VjwItjxYhpkG9O0CbenmfIpEWjh0VOQ09ERVJEh5dMYXZjNjEuMy4xMDAgbGlidnB4LXZwOR9DtnVAveeBAKNAjYEAAICCSYNCAAHwAfYAOCQcGEoAAPB8sXEeMfrLth0Z3prwAAB+lxcML/D1P6gBrbzKlv/ns5m1w7wLM7EwlSomUCRuVHOxh8dpuEII1TPlqijuzqP5bToNSBJHPQCRdkTpdT2JH1nPcuikJL5z+S1rCwj9kw3dnMty5Z4/5QQhXurdfSQgnu9LBUHAAKOTgQBkAIYAQJKcAFAAAAMgAABDQKOTgQDIAIYAQJKcAE7gAAMgAABDQA==', 'base64')
  const movie = id => ({...imageMsg(id,701,'v'), sendTime:id===2?'2026-10-01T10:00:00Z':iso(id), msgType:6, content:JSON.stringify({url:'/file/statics/t/film.webm'})})
  const photo = {...imageMsg(9,501,'older'),sendTime:'2026-11-18T09:00:00Z'}
  const history = [photo, {...imageMsg(10,701,'text'),msgType:1,content:'你好'}, movie(11), imageMsg(12,701,'last')]
  await openChat(page,{history, hasMore:true})
  let cursor
  await page.route('**/messages?*mediaOnly=true*', route => {
    cursor = new URL(route.request().url()).searchParams
    return route.fulfill({json:{code:200,data:{records:[movie(2)],hasMore:false}}})
  })
  await page.route('**/statics/t/film.webm', route => route.fulfill({contentType:'video/webm',body:videoBytes}))
  await page.route('**/statics/t/older.png', route => route.fulfill({contentType:'image/png',body:ONE_PX_PNG}))
  await page.evaluate(() => document.addEventListener('playing', event => {
    if (event.target.closest('.image-lightbox')) window.lastPlayer = event.target
  },true))
  await page.locator('.message-row__video-frame button').first().tap()
  const box = page.locator('dialog.image-lightbox[open]')
  await page.waitForFunction(() => !!window.lastPlayer)
  await box.getByRole('button', { name: '转发' }).tap()
  const picker = page.getByRole('dialog', { name: '选择聊天' })
  await picker.getByText('林清', { exact: true }).tap()
  const confirm = page.getByRole('dialog', { name: '确认转发' })
  await confirm.getByText('确认发送视频').waitFor()
  assert.equal(await page.evaluate(() => lastPlayer.paused), true)
  await confirm.getByRole('button', { name: '取消' }).tap()
  await picker.getByRole('button', { name: '取消' }).tap()
  const cdp = await page.context().newCDPSession(page)
  async function swipe(from,to,y = 380) {
    for (const [type, x] of [['touchStart',from],['touchMove',to],['touchEnd',null]]) {
      await cdp.send('Input.dispatchTouchEvent',{ type, touchPoints:x ? [{x,y}] : [] })
    }
  }
  await swipe(70,300)
  await box.locator('.chat-original[src*="older"]').waitFor()
  assert.equal(await page.evaluate(() => lastPlayer.paused && !lastPlayer.isConnected),true)
  await swipe(70,300)
  await box.locator('video').waitFor({state:'attached'})
  assert.equal(cursor.get('cursor'),'before')
  assert.equal(cursor.get('anchorId'),'9')
  await swipe(300,70)
  await box.locator('.chat-original[src*="older"]').waitFor()
  await swipe(300,70)
  await box.locator('video').waitFor({state:'attached'})
  await page.waitForFunction(() => lastPlayer.isConnected)
  await box.getByRole('button',{name:'全部图片与视频'}).tap()
  const grid = page.locator('dialog.media-album[open]')
  await grid.getByText('多选').tap()
  await grid.locator('.tiles button').nth(1).tap()
  await grid.locator('.tiles button').nth(2).tap()
  await grid.getByText('保存 (2)').tap()
  await page.waitForFunction(() => saves.filter(item => item.type==='saveEnd').length === 2)
  const saves = await page.evaluate(() => window.saves)
  assert.deepEqual(saves.filter(item => item.type==='saveBegin').map(item => item.album), [true,true])
  const parts = saves.filter(item => item.type==='saveChunk').map(item => Buffer.from(item.base64,'base64'))
  assert.ok(parts.some(bytes => bytes.equals(videoBytes)))
  assert.ok(parts.some(bytes => bytes.equals(ONE_PX_PNG)))
})

test('网页按方向键跨消息查看重复图片，下载原件并定位原消息', async t => {
  const page = await newPage()
  t.after(() => page.close())
  page.setDefaultTimeout(7000)
  await openChat(page, {history:[imageMsg(61,501,'same'),imageMsg(62,701,'same')]})
  await page.route('**/statics/t/same.png', route => route.fulfill({contentType:'image/png',body:ONE_PX_PNG}))
  await page.locator('[data-msg-id="62"] .message-row__image').click()
  const box = page.locator('dialog.image-lightbox[open]')
  await box.waitFor()
  await page.keyboard.press('ArrowLeft')
  await box.getByText('1 / 2').waitFor()
  const downloaded = page.waitForEvent('download')
  await box.getByText('下载',{exact:true}).click()
  assert.equal((await downloaded).suggestedFilename(),'聊天_61_1.png')
  await box.getByText('定位',{exact:true}).click()
  await box.waitFor({state:'detached'})
})

test('跟手翻页同时呈现相邻两页，反拖回弹、原件保存和下拉退出', {timeout:60000}, async t => {
  const page = await newPage({viewport:{width:390,height:844}, isMobile:true, hasTouch:true, userAgent:'Android YunmenhuApp/1.10.0'})
  t.after(() => page.close())
  await page.addInitScript(() => {
    window.sent = []
    window.Yunmenhu = { postMessage(raw) {
      const msg = JSON.parse(raw)
      sent.push(msg)
      this.onmessage({data:JSON.stringify({...msg,ok:true,protocol:1,capabilities:['ready','saveFile','chatSave','mediaFullscreen']})})
    } }
  })
  await openChat(page,{history:[imageMsg(31,701,'A'),imageMsg(32,501,'B'),imageMsg(33,701,'C')]})
  await page.route('**/statics/t/A.png', route => route.fulfill({contentType:'image/png',body:ONE_PX_PNG}))
  await page.locator('[data-msg-id="32"] .message-row__image').tap()
  const box = page.locator('.image-lightbox[open]')
  await box.locator('.chat-original[src*="B.png"]').waitFor()
  const cdp = await page.context().newCDPSession(page)
  const touch = (type,x,y=380) => cdp.send('Input.dispatchTouchEvent',{type,touchPoints:x ? [{x,y}] : []})
  const left = offset => box.locator('[data-offset="'+offset+'"]').evaluate(el => el.getBoundingClientRect().left)
  await touch('touchStart',60)
  await touch('touchMove',255)
  await until(async () => Math.abs(await left(0) - 195) < 2, '右拖半屏')
  assert.ok(Math.abs(await left(-1) + 195) < 2)
  await page.screenshot({path:SHOT_DIR+'/half.png'})
  await touch('touchMove',65)
  await touch('touchEnd')
  await until(async () => await left(0) === 0, '原位回弹')
  await box.locator('.chat-original[src*="B.png"]').waitFor()
  await touch('touchStart',60)
  await touch('touchMove',244)
  await box.evaluate(el => {
    el.addEventListener('pointerup', () => {
      const track = el.querySelector('.chat-track')
      const animation = track.getAnimations()[0]
      window.releaseFrames = animation?.effect.getKeyframes().map(frame => frame.transform)
    }, { once:true })
  })
  await touch('touchEnd')
  const release = await page.evaluate(() => window.releaseFrames)
  assert.match(release[0], /184px/)
  assert.match(release[1], /390px/)
  await box.locator('.chat-original[src*="A.png"]').waitFor()
  await box.getByRole('button',{name:'保存',exact:true}).tap()
  await box.getByText('已保存到系统相册').waitFor()
  await page.locator('.hud').evaluate(el => Promise.all(el.getAnimations().map(a => a.finished)))
  await page.screenshot({path:SHOT_DIR+'/saved.png'})
  const calls = await page.evaluate(() => sent.map(msg => msg.type))
  assert.ok(calls.includes('chatSave') && calls.includes('saveEnd') && !calls.includes('saveBegin'))
  await box.getByRole('button',{name:'转发'}).tap()
  const picker = page.getByRole('dialog', {name:'选择聊天'})
  await picker.getByText('林清',{exact:true}).tap()
  const confirm = page.getByRole('dialog', {name:'确认转发'})
  await confirm.getByText('确认发送图片').waitFor()
  await confirm.getByText('取消',{exact:true}).tap()
  await picker.getByRole('button',{name:'取消',exact:true}).tap()
  await touch('touchStart',150)
  await touch('touchMove',150,570)
  await touch('touchEnd')
  await box.waitFor({state:'detached'})
  assert.equal(await page.evaluate(() => sent.filter(m => m.type === 'mediaFullscreen').at(-1).enabled),false)
})

test('APP 看图转发可搜索、多选和确认，只重试失败对象，最近转发按账号记录', { timeout: 90000 }, async t => {
  const page = await newPage({ viewport: { width: 360, height: 800 }, isMobile: true, hasTouch: true,
    userAgent: 'Android YunmenhuApp/1.11.0', reducedMotion: 'reduce' })
  t.after(() => page.close())
  page.setDefaultTimeout(12000)
  await page.addInitScript(() => {
    localStorage.setItem('veqnix-theme:v1', JSON.stringify({ mode: 'light' }))
    localStorage.setItem('im-media-forward:v1:502', JSON.stringify(['101']))
  })
  const conversations = ['林清', '雁南', '周明', '小满', '陶然', '宋远', '萧雨', '杨帆', '江夏', '长名字测试用的聊天对象']
    .map((name, i) => ({ conversationId: 101 + i, peerUserId: 701 + i, peerNickName: name, peerUserName: 'friend' + i }))
  const frames = await openChat(page, { conversations, history: [imageMsg(14, 701, 'solo')] })
  const sends = () => frames.filter(f => f.type === 'message').map(f => f.data.receiverId)
  await page.route('**/statics/t/solo.png', route => route.fulfill({contentType:'image/png',body:ONE_PX_PNG}))
  let uploads = 0
  await page.route('**/file/upload', route => {
    uploads++
    return uploads === 2 ? route.fulfill({ json: { code: 500, msg: '上传失败' } }) : route.fallback()
  })
  await page.locator('.message-row__image').first().tap()
  const toolbar = page.locator('.tools.mobile')
  const sizes = await toolbar.locator(':scope > button').evaluateAll(buttons => buttons.map(el => {
    const { width, height, left } = el.getBoundingClientRect()
    return { width, height, left, disc: getComputedStyle(el, '::before').width, ink: getComputedStyle(el).color }
  }))
  assert.equal(sizes.length, 4)
  for (const [i, s] of sizes.entries()) {
    assert.ok(s.width >= 44 && s.height >= 44 && s.disc === '32px', JSON.stringify(s))
    assert.equal(s.ink, 'rgb(255, 255, 255)')
    if (i) assert.ok(s.left - sizes[i-1].left >= 44)
  }
  const forward = toolbar.getByRole('button', { name: '转发' })
  await forward.tap()
  const picker = page.locator('.media-forward[open]')
  const confirm = picker.locator('.confirm[open]')
  await picker.getByText('当前聊天').waitFor()
  assert.equal(await picker.getByText('最近转发').count(), 0)
  await picker.getByText('多选').tap()
  await picker.locator('.chat').filter({hasText:'林清'}).tap()
  const search = picker.getByRole('searchbox')
  await search.fill('不存在的名字')
  await picker.getByText('没有找到匹配的聊天').waitFor()
  await search.fill('FRIEND1')
  await picker.locator('.chat').filter({hasText:'雁南'}).tap()
  await search.fill('')
  await picker.getByText('下一步 (2)').tap()
  await confirm.getByText('确认发送图片').waitFor()
  assert.deepEqual(sends(), [])
  const back = () => page.evaluate(() => window.dispatchEvent(new CustomEvent('yunmenhu:back', { cancelable: true })))
  await back()
  await confirm.waitFor({ state:'hidden' })
  assert.equal(await picker.locator('.chat[aria-pressed=true]').count(), 2)
  await picker.getByText('下一步 (2)').tap()
  await confirm.getByText('确认发送图片').tap()
  await confirm.getByRole('alert').filter({hasText:'仅重试'}).waitFor()
  assert.deepEqual(sends(), [701])
  await confirm.getByText('确认发送图片').tap()
  await picker.waitFor({ state:'detached' })
  assert.deepEqual(sends(), [701, 702])
  await forward.tap()
  await picker.getByText('最近转发').waitFor()
  assert.deepEqual(await picker.locator('.recent .name').allTextContents(), ['雁南','林清'])
  await back()
  await picker.waitFor({ state:'detached' })
  await forward.waitFor()
})

test('APP 群聊转发等待服务端确认，禁言群不可选，取消后保留原图', {timeout:60000}, async t => {
  const page = await newPage({ viewport: {width:320,height:640}, isMobile:true, hasTouch:true,
    userAgent:'Android YunmenhuApp/1.11.0', reducedMotion:'reduce' })
  t.after(() => page.close())
  page.setDefaultTimeout(15000)
  await page.addInitScript(() => localStorage.setItem('veqnix-theme:v1', JSON.stringify({mode:'dark',solidGlass:true})))
  await page.route('**/api/im/groups/conversations**', route => route.fulfill({json:{code:200,data:[
    {groupId:18,groupName:'周末徒步小队',memberCount:12},
    {groupId:19,groupName:'只读群',muted:true}
  ]}}))
  let release
  const hold = new Promise(resolve => { release = resolve })
  const frames = await openChat(page, { history:[imageMsg(14,701,'solo')], passthrough:/groups\/conversations/, hold })
  await page.route('**/statics/t/solo.png', route => route.fulfill({contentType:'image/png',body:ONE_PX_PNG}))
  await page.locator('.message-row__image').first().tap()
  const forward = page.locator('.tools.mobile').getByRole('button', {name:'转发'})
  await forward.tap()
  const picker = page.locator('.media-forward[open]')
  assert.equal(await picker.locator('.chat').filter({hasText:'只读群'}).isDisabled(), true)
  await picker.getByText('周末徒步小队').tap()
  const confirm = picker.locator('.confirm[open]')
  await confirm.getByRole('button',{name:'取消'}).tap()
  await picker.locator('header').getByText('取消').tap()
  await forward.tap()
  await picker.getByText('周末徒步小队').tap()
  await confirm.getByText('确认发送图片').tap()
  await until(() => frames.some(f => f.type === 'group_message'), '群消息发出')
  assert.equal(await confirm.getByText('发送中…').isDisabled(), true)
  assert.equal(await page.evaluate(() => localStorage.getItem('im-media-forward:v1:501')), null)
  release()
  await picker.waitFor({state:'detached'})
  assert.deepEqual(frames.filter(f=>f.type==='group_message').map(f=>f.data.groupId),[18])
  assert.deepEqual(await page.evaluate(() => JSON.parse(localStorage.getItem('im-media-forward:v1:501'))), ['g18'])
  await forward.waitFor()
})
