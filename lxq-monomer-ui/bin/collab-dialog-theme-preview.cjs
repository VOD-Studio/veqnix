// 群协作弹窗主题贴合样张（构建期工具，非生产代码）：
//   抽取四个协作弹窗 + AppModal/AppButton 的真实 <style>，叠加门户真实主题样式表，
//   在「纸墨亮色 / 纸墨暗色 / 科技深空蓝」三套主题下渲染并截图（Edge 无头）。
//   目的：确认日期时间选择器、输入面、按钮、结果条随主题切换，无硬编码色残留。
// 用法：node bin/collab-dialog-theme-preview.cjs   产物 bin/.collab-theme-preview/*.png（不提交）
const fs = require('fs')
const path = require('path')
const { execFileSync } = require('child_process')

const ROOT = path.resolve(__dirname, '..')
const EDGE = 'C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe'
const OUT = path.join(__dirname, '.collab-theme-preview')

const DIALOGS = [
  'src/screen/features/im/GroupTaskCreateDialog.vue',
  'src/screen/features/im/GroupVoteCreateDialog.vue',
  'src/screen/features/im/GroupTaskDetailDialog.vue',
  'src/screen/features/im/GroupVoteDetailDialog.vue',
  'src/screen/shared/ui/AppModal.vue',
  'src/screen/shared/ui/AppButton.vue'
]
const THEME_CSS = [
  'src/screen/app/styles/tokens.css',
  'src/screen/app/styles/motion.css',
  'src/screen/app/styles/base.css',
  'src/screen/app/styles/tech-fonts.css',
  'src/screen/app/styles/tech-theme.css',
  'src/screen/app/styles/tech-fx.css',
  'src/screen/app/styles/portal-editorial.css'
]

function read(rel) { return fs.readFileSync(path.join(ROOT, rel), 'utf8') }

function scopedStyleOf(rel)
{
  const sfc = read(rel)
  const blocks = [...sfc.matchAll(/<style[^>]*scoped[^>]*>([\s\S]*?)<\/style>/g)]
  return blocks.map((m) => m[1]).join('\n')
}

/** scoped 样式靠 [data-v-xxx] 属性选择器生效；样张里统一改写成 .sample 前缀的普通选择器。 */
function unscope(css)
{
  return css.replace(/\[data-v-[0-9a-f]+\]/g, '').replace(/:deep\(([^)]+)\)/g, '$1')
}

/** 静态复刻四个弹窗的内容层结构（与模板一致，仅去掉指令绑定）。 */
const TASK_CREATE = `
<div class="app-modal__sheet">
  <header class="app-modal__header"><h2 class="app-modal__title">发起群任务</h2>
    <button type="button" class="app-modal__close" aria-label="关闭"><span class="app-icon" style="display:inline-block">✕</span></button></header>
  <div class="app-modal__body">
    <label class="collab-dialog__field"><span>任务标题</span>
      <input type="text" placeholder="例如：本周五前提交月度报表（1~60 字）" value="提交季度复盘文档"></label>
    <label class="collab-dialog__field"><span>任务说明<em>可选</em></span>
      <textarea rows="2">补充说明（最多 500 字）</textarea></label>
    <div class="collab-dialog__field"><span>提醒时间<em>可选；到点全员弹提醒</em></span>
      <div class="collab-dialog__remind">
        <input type="checkbox" class="collab-dialog__checkbox" checked>
        <div class="el-date-editor collab-date-editor el-input">
          <div class="el-input__wrapper">
            <span class="el-input__prefix"><i style="font-style:normal">📅</i></span>
            <input class="el-input__inner" value="2026-12-12 09:30">
          </div>
        </div>
      </div></div>
  </div>
  <footer class="app-modal__footer"><div class="collab-dialog__actions">
    <button type="button" class="app-button app-button--plain"><span>取消</span></button>
    <button type="button" class="app-button app-button--primary"><span>发布任务</span></button>
  </div></footer>
</div>`

const VOTE_CREATE = `
<div class="app-modal__sheet">
  <header class="app-modal__header"><h2 class="app-modal__title">发起群投票</h2>
    <button type="button" class="app-modal__close" aria-label="关闭"><span style="display:inline-block">✕</span></button></header>
  <div class="app-modal__body">
    <label class="collab-dialog__field"><span>投票标题</span>
      <input type="text" value="周五团建去哪儿"></label>
    <div class="collab-dialog__field"><span>投票模式</span>
      <div class="collab-dialog__modes">
        <button type="button" class="is-active">单选</button><button type="button">多选</button>
      </div></div>
    <div class="collab-dialog__field"><span>选项（3/10）<em>至少 2 个，每个 ≤60 字</em></span>
      <div class="collab-dialog__options">
        <div class="collab-dialog__option-row"><input type="text" value="火锅"></div>
        <div class="collab-dialog__option-row"><input type="text" value="剧本杀"></div>
        <div class="collab-dialog__option-row"><input type="text" value="露营"></div>
      </div>
      <button type="button" class="collab-dialog__option-add">＋ 添加选项</button></div>
    <div class="collab-dialog__field"><span>截止时间<em>可选；不填则手动截止</em></span>
      <div class="collab-dialog__remind">
        <input type="checkbox" class="collab-dialog__checkbox" checked>
        <div class="el-date-editor collab-date-editor el-input">
          <div class="el-input__wrapper">
            <span class="el-input__prefix"><i style="font-style:normal">📅</i></span>
            <input class="el-input__inner" value="2026-12-11 18:00">
          </div>
        </div>
      </div></div>
  </div>
  <footer class="app-modal__footer"><div class="collab-dialog__actions">
    <button type="button" class="app-button app-button--plain"><span>取消</span></button>
    <button type="button" class="app-button app-button--primary"><span>发起投票</span></button>
  </div></footer>
</div>`

const TASK_DETAIL = `
<div class="app-modal__sheet">
  <header class="app-modal__header"><h2 class="app-modal__title">群任务详情</h2>
    <button type="button" class="app-modal__close" aria-label="close"><span style="display:inline-block">✕</span></button></header>
  <div class="app-modal__body">
    <section class="task-detail__head">
      <h3>提交季度复盘文档</h3>
      <div class="task-detail__meta"><span>张三 发起</span><span>提醒 2026-12-12 09:30</span>
        <em class="task-detail__chip is-active">进行中</em></div>
      <div class="task-detail__progress"><i style="width:40%"></i></div>
      <p class="task-detail__stats">已确认 2/5 · 待确认 3 人</p>
    </section>
    <div class="task-detail__tabs"><button type="button" class="is-active">未确认（3）</button><button type="button">已确认（2）</button></div>
    <ul class="task-detail__list">
      <li><span class="task-detail__name">李四</span><i class="task-detail__me">我</i></li>
      <li><span class="task-detail__name">王五</span></li>
      <li><span class="task-detail__name">赵六</span></li>
    </ul>
  </div>
  <footer class="app-modal__footer"><div class="collab-dialog__actions">
    <button type="button" class="app-button app-button--danger"><span>取消任务</span></button>
    <button type="button" class="app-button app-button--plain"><span>完结任务</span></button>
    <button type="button" class="app-button app-button--primary"><span>我确认</span></button>
  </div></footer>
</div>`

const VOTE_DETAIL = `
<div class="app-modal__sheet">
  <header class="app-modal__header"><h2 class="app-modal__title">群投票详情</h2>
    <button type="button" class="app-modal__close"><span style="display:inline-block">✕</span></button></header>
  <div class="app-modal__body">
    <section class="vote-detail__head"><h3>周五团建去哪儿</h3>
      <div class="vote-detail__meta"><em class="vote-detail__chip">单选</em><em class="vote-detail__chip is-active">投票中</em>
        <span>张三 发起</span><span>4 人已投</span></div>
      <p class="vote-detail__hint">请选择一个选项，再次提交即改票</p></section>
    <ul class="vote-detail__options">
      <li><div class="vote-detail__option" aria-pressed="true"><i class="vote-detail__mark is-single">✓</i>
        <span class="vote-detail__option-main"><span class="vote-detail__option-label">火锅</span>
          <span class="vote-detail__bar"><i style="width:50%"></i></span></span><span class="vote-detail__count">2票 · 50%</span></div></li>
      <li><div class="vote-detail__option"><i class="vote-detail__mark is-single"></i>
        <span class="vote-detail__option-main"><span class="vote-detail__option-label">剧本杀</span>
          <span class="vote-detail__bar"><i style="width:25%"></i></span></span><span class="vote-detail__count">1票 · 25%</span></div></li>
      <li><div class="vote-detail__option is-static"><i class="vote-detail__mark is-static-mark"></i>
        <span class="vote-detail__option-main"><span class="vote-detail__option-label">露营</span>
          <span class="vote-detail__bar"><i style="width:25%"></i></span></span><span class="vote-detail__count">1票 · 25%</span></div></li>
    </ul>
  </div>
  <footer class="app-modal__footer"><div class="collab-dialog__actions">
    <button type="button" class="app-button app-button--plain"><span>截止投票</span></button>
    <button type="button" class="app-button app-button--primary"><span>改票</span></button>
  </div></footer>
</div>`

function themeHtml(name, htmlAttrs)
{
  const theme = THEME_CSS.map(read).join('\n')
  const epCss = [
    'node_modules/element-plus/theme-chalk/base.css',
    'node_modules/element-plus/theme-chalk/el-input.css',
    'node_modules/element-plus/theme-chalk/el-button.css',
    'node_modules/element-plus/theme-chalk/el-date-picker.css',
    'src/screen/features/im/collab-date-theme.css'
  ].map(read).join('\n')
  const dialogCss = DIALOGS.map((f) => unscope(scopedStyleOf(f))).join('\n')
  return `<!doctype html><html ${htmlAttrs}><head><meta charset="utf-8">
<style>${theme}</style><style>${epCss}</style><style>${dialogCss}</style>
<style>
  /* 样张编排样式：仅用于把四个弹窗平铺在一页里截图，不属于被验证的组件样式 */
  body.sample { margin:0; padding:20px; background:var(--portal-bg); min-height:auto; }
  .sample__grid { display:grid; grid-template-columns:repeat(2, auto); gap:24px; justify-content:center; align-items:start; }
  .sample__cell { display:flex; flex-direction:column; gap:8px; }
  .sample__label { color:var(--portal-muted); font:12px/1 var(--portal-mono); letter-spacing:.5px; }
  /* 真实层级：语义变量挂在 .screen-scope 上（AppModal 的 dialog 自带该类）。
     样张用 .app-modal__dialog.screen-scope 承载每个弹窗，保证变量解析与线上一致；
     这里只去掉原生 dialog 的居中定位/遮罩，让它作为普通块级容器平铺 */
  .sample .app-modal__dialog { position:relative; inset:auto; display:block; width:auto; max-width:none; max-height:none; margin:0; padding:0; border:0; background:transparent; min-height:auto; overflow:visible; color:inherit; }
  .sample .app-modal__dialog::backdrop { display:none; }
  /* AppModal 的 sheet 默认 opacity:0，由 dialog[open][data-state='open'] 点亮（入场动画用）。
     上面已带 open + data-state='open'，此处无需再强制 */
  .sample input, .sample textarea { box-sizing:border-box; }
  .sample__cell:nth-child(1) .app-modal__sheet { width:420px; }
  .sample__cell:nth-child(2) .app-modal__sheet { width:440px; }
  .sample__cell:nth-child(3) .app-modal__sheet { width:400px; }
  .sample__cell:nth-child(4) .app-modal__sheet { width:440px; }
</style></head>
<body class="sample">
<div class="sample__grid">
${[['task create', TASK_CREATE], ['vote create', VOTE_CREATE], ['task detail', TASK_DETAIL], ['vote detail', VOTE_DETAIL]]
    .map(([label, inner]) => `  <div class="sample__cell"><span class="sample__label">${label}</span>
    <div class="app-modal__dialog screen-scope" open data-state="open">${inner}</div></div>`).join('\n')}
</div>
<script>
(function () {
  // 绑定断言：EP 日期输入框（--el-* 映射）与弹窗自研文本输入的底色必须一致——
  // 两套控件底色不同步就是"切换主题时弹窗样式不一"的病灶（2026-12-10），固化为断言。
  var wrapper = document.querySelector('.collab-date-editor .el-input__wrapper')
  var plain = document.querySelector('.collab-dialog__field input[type="text"]')
  var epBg = getComputedStyle(wrapper).backgroundColor
  var plainBg = getComputedStyle(plain).backgroundColor
  var popperVar = getComputedStyle(document.querySelector('.collab-date-editor'))
    .getPropertyValue('--el-fill-color-blank')
  var report = 'ep=[' + epBg + '] plain=[' + plainBg + '] var=[' + popperVar.trim()
    + '] SAME=' + (epBg === plainBg)
  document.title = report
})()
</script></body></html>`
}

const THEMES = [
  // [文件名, html 属性] —— 与 portal-editorial.css / tech-theme.css 的选择器对应。
  // 科技主题的语义变量挂在 html[data-portal-theme='tech'] .screen-scope 上，无需额外类
  ['ink-light', `class="portal-shell" data-resolved-appearance='light'`],
  ['ink-dark', `class="portal-shell dark" data-resolved-appearance='dark'`],
  ['tech', `class="portal-shell" data-portal-theme='tech'`]
]

fs.mkdirSync(OUT, { recursive: true })
for (const [name, htmlAttrs] of THEMES)
{
  const file = path.join(OUT, `${name}.html`)
  fs.writeFileSync(file, themeHtml(name, htmlAttrs), 'utf8')
  const shot = path.join(OUT, `${name}.png`)
  try
  {
    execFileSync(EDGE, ['--headless=new', '--disable-gpu', '--hide-scrollbars', '--force-device-scale-factor=1',
      '--window-size=1040,1180', `--screenshot=${shot}`, 'file:///' + file.replace(/\\/g, '/')],
      { stdio: 'ignore', timeout: 60000 })
  }
  catch (error)
  {
    console.error('FAIL ' + name + ': ' + error.message)
    process.exitCode = 1
  }

  // 绑定断言：dump-dom 读回验证报告，EP 日期输入与自研文本输入底色必须一致
  const dom = execFileSync(EDGE, ['--headless=new', '--disable-gpu', '--window-size=800,600',
    '--virtual-time-budget=2000', '--dump-dom', 'file:///' + file.replace(/\\/g, '/')],
    { encoding: 'utf8', timeout: 60000, maxBuffer: 16 * 1024 * 1024 })
  const report = (dom.match(/<title>([^<]*SAME=[^<]*)<\/title>/) || [])[1] || ''
  if (!report.includes('SAME=true'))
  {
    console.error('FAIL ' + name + ' 绑定断言: ' + report)
    process.exitCode = 1
  }
  else console.log('OK  ' + name + ' → ' + shot + '  ' + report)
}
