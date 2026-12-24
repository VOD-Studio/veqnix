// 牛马杀 UI 样张/交互验证（构建期工具，非生产代码）：
//   1) cardpop-static：卡牌详情弹层的静态样张（抽 NmsCards 真实 <style>）
//   2) cardpop-live  ：驱动真实 useDetailPop 组合式函数模拟鼠标悬浮 —— 验证弹层真的会弹出
//   3) room-chat     ：房间页聊天区 + 自己视角倒计时样张（抽 NmsRoomPage 真实 <style>）
// 用法：node bin/nms-ui-preview.cjs [live|chat|all]  产物为同名 .html/.png（Edge 无头截图）
const fs = require('fs')
const path = require('path')
const { execFileSync } = require('child_process')

const root = path.resolve(__dirname, '..')
const EDGE = 'C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe'
const mode = process.argv[2] || 'all'


function styleOf(file)
{
  const sfc = fs.readFileSync(path.join(root, file), 'utf8')
  const block = sfc.match(/<style scoped>([\s\S]*?)<\/style>/)
  return block ? block[1] : ''
}

function composableSource()
{
  // 真实组合式函数源码：去掉 ESM import，改用 Vue 全局变量（仅测试用，逻辑零改动）
  const src = fs.readFileSync(path.join(root, 'src/components/NmsCards/useDetailPop.js'), 'utf8')
  return src
    .replace(/^import[\s\S]*?from 'vue'\s*$/m, 'const { ref, nextTick, onMounted, onBeforeUnmount } = Vue')
    .replace(/^export function useDetailPop/m, 'function useDetailPop')
}

function assertPopupsAreNotFullHeight()
{
  // 弹层由内容撑高：误挂 .screen-scope（min-height:100vh）会撑成整屏高 —— 2026-09-17 踩过的坑，此处固化为断言
  const targets = [
    ['src/components/NmsCards/index.vue', /class="nms-card-pop[^"]*"/],
    ['src/screen/pages/game/NmsRoomPage.vue', /class="nms-room__skill-pop[^"]*"/]
  ]
  for (const [file, pattern] of targets)
  {
    const src = fs.readFileSync(path.join(root, file), 'utf8')
    const hit = src.match(pattern)
    if (hit && hit[0].includes('screen-scope'))
    {
      throw new Error(`弹层误挂 .screen-scope（min-height:100vh 会撑满屏）：${file} → ${hit[0]}`)
    }
  }
}

function ensureVueGlobal()
{
  // 交互样张需要 Vue 全局构建：按需从 node_modules 拷到 bin/（临时产物，用完可删）
  const dest = path.join(__dirname, 'vue.global.js')
  if (!fs.existsSync(dest))
  {
    fs.copyFileSync(path.join(root, 'node_modules/vue/dist/vue.global.js'), dest)
  }
}

function shot(name, html, wait)
{
  ensureVueGlobal()
  const htmlPath = path.join(__dirname, `${name}.html`)
  const pngPath = path.join(__dirname, `${name}.png`)
  fs.writeFileSync(htmlPath, html)
  execFileSync(EDGE, [
    '--headless=new', '--disable-gpu', '--no-first-run', '--no-default-browser-check',
    '--allow-file-access-from-files',
    `--screenshot=${pngPath}`, '--window-size=1000,720', '--hide-scrollbars',
    `--virtual-time-budget=${wait || 1200}`,
    'file:///' + htmlPath.replace(/\\/g, '/')
  ], { stdio: 'ignore', timeout: 60000 })
  console.log('已截图 ' + pngPath)
}

// 真实环境 base.css 的 .screen-scope 规则（带 min-height:100vh）——放进样张以复现/防范"弹层被撑满屏"
const SCREEN_SCOPE_CSS = '.screen-scope { min-height:100vh;background-color:#f4efe4; }'

const CARD_CSS = styleOf('src/components/NmsCards/index.vue')
const ROOM_CSS = styleOf('src/screen/pages/game/NmsRoomPage.vue')

// ============ 1. 静态样张（与之前一致） ============
const staticCards = [
  ['is-basic', '上强度', '基本', false, '♠7', '攻击范围 2', '对攻击范围内一名玩家造成 1 点伤害，其可打出【无所d谓】抵消；每回合限使用 1 张（基础攻击范围 1）'],
  ['is-instant', '工作不饱和', '锦囊', false, '♣9', '', '所有其他存活玩家各摸 1 张牌（出牌者自己不摸）'],
  ['is-delay', '背锅', '延时', true, '♥Q', '', '置于目标判定区：其判定阶段翻牌，黑桃 A~5 则扣 2 点体力（无来源）；无论结果都转移至下家判定区'],
  ['is-equipment', '企业微信', '武器', true, '♥A', '攻击范围 3', '攻击范围 3：你的【上强度】无视目标防具']
]
const staticHtml = `<!doctype html><html><head><meta charset="utf-8"><style>
body { margin:0;padding:24px;background:#f4efe4;font-family:'Segoe UI',system-ui,sans-serif; }
h4 { margin:0 0 14px;color:#5a5248;font-size:13px;letter-spacing:1px; }
.grid { display:flex;flex-wrap:wrap;gap:18px; }
${CARD_CSS}
${SCREEN_SCOPE_CSS}
.nms-card-pop { position:relative !important;left:auto !important;top:auto !important;width:240px !important; }
.nms-card-pop::after { display:none; }
</style></head><body><h4>卡牌详情弹层 · 静态样张</h4><div class="grid">
${staticCards.map(([cls, title, badge, red, suit, meta, text]) => `<div class="nms-card-pop ${cls}">
  <header class="nms-card-pop__head"><strong>${title}</strong><em class="nms-card-pop__badge">${badge}</em></header>
  <p class="nms-card-pop__meta"><span class="nms-card-pop__suit${red ? ' is-red' : ''}">${suit}</span>${meta ? `<span>${meta}</span>` : ''}</p>
  <p class="nms-card-pop__desc">${text}</p></div>`).join('\n')}
</div></body></html>`

// ============ 2. 交互验证：驱动真实 useDetailPop ============
const liveHtml = `<!doctype html><html><head><meta charset="utf-8"><style>
body { margin:0;padding:24px;background:#f4efe4;font-family:'Segoe UI',system-ui,sans-serif; }
h4 { margin:0 0 12px;color:#5a5248;font-size:13px;letter-spacing:1px; }
${CARD_CSS}
${SCREEN_SCOPE_CSS}
.nms-card-pop { position:relative !important;left:auto !important;top:auto !important;width:240px !important; }
.nms-card-pop::after { display:none; }
</style>
<script src="vue.global.js"></script>
</head><body><h4>交互验证 · 真实 useDetailPop（自动模拟鼠标悬浮第一张牌）</h4>
<pre id="err" style="color:#b3342a;font-size:12px;white-space:pre-wrap"></pre>
<div id="app"></div>
<script>
window.onerror = (msg, src, line, col) => { document.getElementById('err').textContent += msg + ' @' + line + ':' + col + '\\n' }
window.addEventListener('error', (e) => { document.getElementById('err').textContent += (e.message || e.error) + '\\n' })
${composableSource()}

const SUIT = { SPADE: '♠', HEART: '♥', CLUB: '♣', DIAMOND: '♦' }
const TYPE = { BASIC: '基本', INSTANT: '锦囊', DELAY: '延时', EQUIPMENT: '装备' }
const cards = [
  { uid: 1, name: '上强度', type: 'BASIC', suit: 'SPADE', rank: 7, code: 'SHANG_QIANG',
    description: '对攻击范围内一名玩家造成 1 点伤害，其可打出【无所d谓】抵消；每回合限使用 1 张（基础攻击范围 1）' },
  { uid: 2, name: '请假', type: 'BASIC', suit: 'HEART', rank: 12, code: 'QING_JIA',
    description: '出牌阶段回复 1 点体力；也可在任意玩家濒死时打出救回其 1 点体力（救老板强制获公账 1000 元）' }
]
const app = Vue.createApp({
  setup()
  {
    const pop = useDetailPop()
    const info = (card) => ({ title: card.name, badge: TYPE[card.type], type: card.type,
      red: card.suit === 'HEART' || card.suit === 'DIAMOND',
      suitText: SUIT[card.suit] + (card.rank === 1 ? 'A' : card.rank), text: card.description })
    return { pop, cards, info, TYPE, SUIT }
  },
  template: \`
  <div class="nms-cards nms-cards--hand">
    <button v-for="(card, index) in cards" :key="card.uid" type="button" class="nms-cards__card"
      :class="['is-' + card.type.toLowerCase(), { 'is-selectable': true }]" :style="{ zIndex: index }"
      @pointerenter="pop.onEnter($event, info(card))" @pointerleave="pop.onLeave($event)"
      @pointerdown="pop.onPress($event, info(card))" @pointermove="pop.onPressMove($event)"
      @pointerup="pop.onRelease()" @pointercancel="pop.onRelease()">
      <span class="nms-cards__corner"><em class="nms-cards__rank">{{ card.rank === 1 ? 'A' : card.rank }}</em><i class="nms-cards__suit">{{ ['SPADE','HEART','CLUB','DIAMOND'].includes(card.suit) ? { SPADE:'♠',HEART:'♥',CLUB:'♣',DIAMOND:'♦' }[card.suit] : '' }}</i></span>
      <span class="nms-cards__name">{{ card.name }}</span>
      <span class="nms-cards__type">{{ TYPE[card.type] }}</span>
    </button>
  </div>
  <Teleport to="body">
    <div v-if="pop.detail.value" ref="panelRef" class="nms-card-pop"
         :class="['is-' + (pop.detail.value.data.type || '').toLowerCase(), { 'is-below': !pop.detail.value.above }]"
         :style="{ position: 'fixed', zIndex: 9100 }">
      <header class="nms-card-pop__head"><strong>{{ pop.detail.value.data.title }}</strong><em class="nms-card-pop__badge">{{ pop.detail.value.data.badge }}</em></header>
      <p class="nms-card-pop__meta"><span class="nms-card-pop__suit" :class="{ 'is-red': pop.detail.value.data.red }">{{ pop.detail.value.data.suitText }}</span></p>
      <p class="nms-card-pop__desc">{{ pop.detail.value.data.text }}</p>
    </div>
  </Teleport>\`
})
app.mount('#app')

// 自动模拟鼠标悬浮第一张牌（真实 pointerenter 事件，验证 currentTarget 捕获修复）
setTimeout(() =>
{
  const btn = document.querySelector('.nms-cards__card')
  btn.dispatchEvent(new PointerEvent('pointerenter', { pointerType: 'mouse', bubbles: false }))
  document.title = 'hovered'
}, 200)
</script></body></html>`

// ============ 3. 房间页聊天 + 倒计时样张 ============
const roomHtml = `<!doctype html><html><head><meta charset="utf-8"><style>
body { margin:0;padding:20px;background:#f4efe4;font-family:'Segoe UI',system-ui,sans-serif; }
.wrap { display:flex;gap:16px;align-items:flex-start; }
.col { width:320px;background:#fcfaf5;border:1px solid #e6ded0;border-radius:12px;overflow:hidden; }
${ROOM_CSS}
/* 样张内联替换：AppAvatar 用简单圆形占位 */
.avatar-stub { flex:0 0 auto;width:28px;height:28px;border-radius:50%;background:#cdd9e6;color:#33506e;
  display:grid;place-items:center;font-size:12px;font-weight:700; }
.nms-room__chat-list, .nms-room__mine { max-height:none; }
</style></head><body>
<div class="wrap">
  <div class="col" style="display:flex;flex-direction:column;gap:10px;height:560px;padding:10px">
    <div class="nms-room__chat">
      <header><strong>聊天</strong></header>
      <div class="nms-room__chat-list">
        <div class="nms-room__chat-item">
          <div class="nms-room__chat-body">
            <span class="nms-room__chat-meta"><b>AI·摸鱼侠</b><i>22:31</i></span>
            <div class="nms-room__chat-row"><span class="avatar-stub">摸</span><p>谁在打我？</p></div>
          </div>
        </div>
        <div class="nms-room__chat-item">
          <div class="nms-room__chat-body">
            <span class="nms-room__chat-meta"><b>AI·卷卷</b><i>22:31</i></span>
            <div class="nms-room__chat-row"><span class="avatar-stub">卷</span>
              <p>今晚加班，全员陪我熬着（这是一条比较长的消息，用来看换行后的对齐）</p></div>
          </div>
        </div>
        <div class="nms-room__chat-item is-mine">
          <div class="nms-room__chat-body">
            <span class="nms-room__chat-meta"><b>我</b><i>22:32</i></span>
            <div class="nms-room__chat-row"><span class="avatar-stub">超</span><p>我先把公账掏空</p></div>
          </div>
        </div>
      </div>
      <div class="nms-room__chat-form"><input placeholder="说点什么…" /><button type="button">发送</button></div>
    </div>
    <div class="nms-room__logs">
      <header><strong>战报</strong></header>
      <div class="nms-room__log-list">
        <p class="is-system">—— AI·卷卷 的回合（第 5 轮）——</p>
        <p class="is-money">AI·卷卷 对 AI·摸鱼侠 使用【上强度】</p>
        <p class="is-action">AI·摸鱼侠 打出【无所d谓】抵消了攻击</p>
        <p class="is-damage">超管 受到 1 点伤害（上强度）</p>
        <p class="is-heal">AI·PPT战神 用【摸鱼】回复 1 点体力</p>
        <p class="is-death">AI·加班狂魔 出局，身份是【牛马员工】</p>
      </div>
    </div>
  </div>
  <div class="col" style="padding:12px">
    <div class="nms-room__mine is-turn">
      <div class="nms-room__mine-bar">
        <strong>我 <em class="nms-room__role is-spy">商业间谍</em></strong>
        <span>❤ 3 <template></template>· 存款 ¥1800</span>
        <span class="nms-room__myskills"><i>摸鱼圣手</i><i>卷王</i></span>
        <span class="nms-room__count is-mine">27s</span>
      </div>
      <div class="nms-room__mine-bar">
        <strong>我 <em class="nms-room__role is-boss">老板</em></strong>
        <span>❤ 6 · 公账 ¥4200</span>
        <span class="nms-room__count is-mine is-urgent">4s</span>
      </div>
    </div>
  </div>
</div></body></html>`

assertPopupsAreNotFullHeight()

if (mode === 'all' || mode === 'static') shot('nms-cardpop-static', staticHtml, 800)
if (mode === 'all' || mode === 'live') shot('nms-cardpop-live', liveHtml, 2500)
if (mode === 'all' || mode === 'chat') shot('nms-room-chat', roomHtml, 800)
