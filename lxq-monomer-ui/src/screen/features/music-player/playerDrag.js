import { nextTick } from 'vue'

// kite-player 悬浮组件自由拖拽（桌面端鼠标，shadow DOM open 直接操纵内部元素内联样式）。
// 0.4.2 起 .stage 的分页/滑动手势仅对 touch 指针生效（onStageDown 对 mouse 直接 return），
// 因此整个面板、队列歌曲列表都能安全作为鼠标拖拽把手，只需避开真正的交互控件。
// 三个独立锚点（互不牵连，各自存档 localStorage `lxq:music-player-offset`）：
//   迷你条 .bar：写 .kp 的 --kite-offset-x/y（左锚 + 底锚，库原生机制）；
//     队列未拖离时跟随该锚，在锚点上方放不下时改顶部锚定（原生 bottom 过度约束按 top+height 解析）
//   展开面板 .stage + 影子 .stage-shadow：拖过即写内联 left/top（内联样式优先于内部样式表，
//     影子无 ::part 暴露只能内联），高度刚体化 min(712px, 100vh - 96px)，可整体平移不"拖上缩小"
//   队列歌曲列表 .sheet：同样内联 left/top，高度刚体化 min(520px, 100vh - 140px)
// 把手排除表与库一致：button/a/input 及 .ctl（进度与播控）/ .seek / .lyr-trans；迷你条另排除 .bar-ctl。
// 展开/收起是 transform 过渡动画，getBoundingClientRect 含动画偏移——面板/队列的拖拽基点用
// 固定定位元素 computed left/top（px）才是稳定锚，抓着动画中的元素拖也不会跳。
// 位移 4px 阈值区分点击与拖拽（碟片/文字/队列行本身可点击），拖后吞 click 防误触。
// 移动端 .bar 位置由库硬编码（忽略 offset 变量），跳过拖拽保持库默认胶囊与上拉手势。

const STORAGE_KEY = 'lxq:music-player-offset'
const EDGE = 8 // 距视口边缘最小留白(px)
const THRESHOLD = 4 // 位移超过该值才算拖拽，未超过放行原有点击
const DEFAULT_BAR = { width: 400, height: 72 }
const PANEL_MARGIN = 96 // 面板拖离锚点后的固定高度上下留白
const SHEET_WIDTH = 400

const INTERACTIVE = 'button, a, input, select, textarea, [role="button"], .ctl, .seek, .lyr-trans'

/** 固定定位元素的稳定锚点：computed left/top（px），读不到时回退矩形 */
function fixedBase(el) {
  const style = el.ownerDocument.defaultView.getComputedStyle(el)
  const x = parseFloat(style.left)
  const y = parseFloat(style.top)
  if (Number.isFinite(x) && Number.isFinite(y)) {
    return { x, y }
  }
  const rect = el.getBoundingClientRect()
  return { x: rect.left, y: rect.top }
}

export function usePlayerDrag(getHost) {
  let saved = null
  try {
    const raw = JSON.parse(localStorage.getItem(STORAGE_KEY) || 'null')
    if (raw && Number.isFinite(raw.x) && Number.isFinite(raw.y)) saved = raw
  } catch {
    /* 坏数据按未保存处理 */
  }

  let drag = null
  let resizeBound = false
  let observer = null
  let bindToken = 0
  let panelTimer = 0
  let sheetTimer = 0

  const shadow = () => {
    const host = getHost()
    if (!host || !host.shadowRoot) return {}
    return {
      host,
      kp: host.shadowRoot.querySelector('.kp'),
      bar: host.shadowRoot.querySelector('.bar'),
      stage: host.shadowRoot.querySelector('.stage'),
      stageShadow: host.shadowRoot.querySelector('.stage-shadow'),
      sheet: host.shadowRoot.querySelector('.sheet')
    }
  }

  const clamp = (value, min, max) => Math.min(Math.max(value, min), Math.max(min, max))
  const panelHeight = () => Math.min(712, window.innerHeight - PANEL_MARGIN)
  const sheetHeight = () => Math.min(520, window.innerHeight - 140)

  function applyBarOffset(x, y) {
    const { kp, sheet } = shadow()
    if (!kp) return
    kp.style.setProperty('--kite-offset-x', `${Math.round(x)}px`)
    kp.style.setProperty('--kite-offset-y', `${Math.round(y)}px`)
    // 仅队列尚未拖离锚点时做"放不下改顶部锚定"；独立锚点的 sheet 由 applySheetPos 负责
    if (sheet && !sheet.style.left) {
      const fitsAbove = window.innerHeight - EDGE - (y + 84) >= sheetHeight()
      sheet.style.top = fitsAbove ? '' : `${EDGE}px`
    }
  }

  function applyPanelPos(x, y) {
    const { stage, stageShadow } = shadow()
    for (const el of [stage, stageShadow]) {
      if (!el) continue
      el.style.left = `${Math.round(x)}px`
      el.style.top = `${Math.round(y)}px`
      el.style.right = 'auto'
      el.style.bottom = 'auto'
      el.style.height = `${panelHeight()}px`
    }
    if (stage) stage.style.setProperty('--h', `${panelHeight()}px`)
  }

  /**
   * 撤掉面板的拖拽内联定位，交还库自身布局。沉浸模式靠 .kp[data-immersive] .stage{inset:0;width:auto;height:auto}
   * 铺满全屏，内联的 left/top/right:auto/height 优先级更高会把它覆盖成宽度 0——点"沉浸模式"整个播放器消失。
   */
  function clearPanelPos() {
    const { stage, stageShadow } = shadow()
    for (const el of [stage, stageShadow]) {
      if (!el) continue
      for (const prop of ['left', 'top', 'right', 'bottom', 'height']) el.style.removeProperty(prop)
    }
    if (stage) stage.style.removeProperty('--h')
  }

  function applySheetPos(x, y) {
    const { sheet } = shadow()
    if (!sheet) return
    sheet.style.left = `${Math.round(x)}px`
    sheet.style.top = `${Math.round(y)}px`
    sheet.style.right = 'auto'
    sheet.style.bottom = 'auto'
    sheet.style.height = `${sheetHeight()}px`
  }

  /** 命中的拖拽把手：'bar' | 'stage' | 'sheet' | null（沿 composedPath 找 shadow 内的类名） */
  function hitHandle(event, host) {
    let inBar = false
    let inBarCtl = false
    let inStage = false
    let inSheet = false
    let onInteractive = false
    for (const el of event.composedPath()) {
      if (el === host) break
      if (typeof el.matches !== 'function') continue
      if (el.matches(INTERACTIVE)) onInteractive = true
      if (el.matches('.bar')) inBar = true
      if (el.matches('.bar-ctl')) inBarCtl = true
      if (el.matches('.stage')) inStage = true
      if (el.matches('.sheet')) inSheet = true
    }
    if (inSheet && !onInteractive) return 'sheet'
    if (inBar && !inBarCtl) return 'bar'
    if (inStage && !onInteractive) return 'stage'
    return null
  }

  function swallowClick(event) {
    event.stopPropagation()
    event.preventDefault()
  }

  function onPointerDown(event) {
    if (event.pointerType === 'touch' || event.button !== 0 || drag) return
    const host = getHost()
    const parts = shadow()
    if (!host || !parts.kp || parts.kp.dataset.device === 'mobile') return
    const handle = hitHandle(event, host)
    if (!handle) return
    // 沉浸模式铺满全屏，面板不可拖（否则拖动会重新写入内联定位，把全屏又挤回宽度 0）
    if (handle === 'stage' && parts.kp.hasAttribute('data-immersive')) return
    const target = handle === 'bar' ? parts.bar : handle === 'sheet' ? parts.sheet : parts.stage
    if (!target || target.hidden) return
    drag = {
      id: event.pointerId,
      host,
      handle,
      el: target,
      rect: target.getBoundingClientRect(),
      startX: event.clientX,
      startY: event.clientY,
      moved: false
    }
    host.addEventListener('pointermove', onPointerMove)
    host.addEventListener('pointerup', onPointerEnd)
    host.addEventListener('pointercancel', onPointerEnd)
  }

  function onPointerMove(event) {
    if (!drag || event.pointerId !== drag.id) return
    const dx = event.clientX - drag.startX
    const dy = event.clientY - drag.startY
    if (!drag.moved) {
      if (Math.hypot(dx, dy) < THRESHOLD) return
      drag.moved = true
      // 基点只在此时取一次并冻结：computed left/top 与 transform 过渡无关（稳定锚），
      // 每帧重读会把上一帧写入的内联值当新基点，造成位移逐帧累加
      if (drag.handle !== 'bar') drag.base = fixedBase(drag.el)
      try {
        drag.host.setPointerCapture(drag.id)
      } catch {
        /* 捕获失败照样可拖（移出组件区域会丢事件，可接受） */
      }
      // 吃掉松手后补发的 click，避免拖完误触"展开/按钮/队列行"
      drag.host.addEventListener('click', swallowClick, { capture: true, once: true })
      document.body.style.cursor = 'grabbing'
      document.body.style.userSelect = 'none'
    }
    event.preventDefault()
    const { width, height } = drag.rect
    if (drag.handle === 'bar') {
      drag.bar = {
        x: clamp(drag.rect.left + dx, EDGE, window.innerWidth - EDGE - width),
        y: clamp(window.innerHeight - (drag.rect.bottom + dy), EDGE, window.innerHeight - EDGE - height)
      }
      applyBarOffset(drag.bar.x, drag.bar.y)
    } else if (drag.handle === 'sheet') {
      const base = drag.base
      drag.sheet = {
        x: clamp(base.x + dx, EDGE, window.innerWidth - EDGE - width),
        y: clamp(base.y + dy, EDGE, window.innerHeight - EDGE - sheetHeight())
      }
      applySheetPos(drag.sheet.x, drag.sheet.y)
    } else {
      const base = drag.base
      drag.panel = {
        x: clamp(base.x + dx, EDGE, window.innerWidth - EDGE - width),
        y: clamp(base.y + dy, EDGE, window.innerHeight - EDGE - panelHeight())
      }
      applyPanelPos(drag.panel.x, drag.panel.y)
    }
  }

  function onPointerEnd(event) {
    if (!drag) return
    const { host, id, moved, bar, panel, sheet } = drag
    host.removeEventListener('pointermove', onPointerMove)
    host.removeEventListener('pointerup', onPointerEnd)
    host.removeEventListener('pointercancel', onPointerEnd)
    try {
      host.releasePointerCapture(id)
    } catch {
      /* 未捕获 */
    }
    document.body.style.cursor = ''
    document.body.style.userSelect = ''
    drag = null
    // pointercancel（浏览器中途取消手势，如系统手势接管）不会有后续 click 事件，
    // 之前挂的一次性吞击监听永远等不到触发移除，会误伤用户下一次正常点击——这里主动摘掉。
    // pointerup 则不动它：合成的 click 紧随 pointerup 之后触发，这里立即移除会让该次吞击失效。
    if (event?.type === 'pointercancel') {
      host.removeEventListener('click', swallowClick, true)
    }
    if (!moved) return
    if (bar) saved = { ...saved, ...bar }
    if (panel) saved = { ...saved, panel }
    if (sheet) saved = { ...saved, sheet }
    try {
      localStorage.setItem(STORAGE_KEY, JSON.stringify(saved))
    } catch {
      /* 隐私模式等写入失败，仅本次会话生效 */
    }
  }

  /** 应用已存迷你条位置（按当前视口夹取）；.bar 尚未渲染返回 false 供重试。
   *  面板/队列锚点不能在此预写：0.4.2 展开动画会清掉闭态 stage 的内联定位而残留 --kite 自定义属性，
   *  两套几何打架把卡片甩出屏幕（点头像"闪退"）——改由 onOpenApply 在动画结束后套用 */
  function restore() {
    if (!saved) return true
    const { bar } = shadow()
    if (!bar) return false
    let { width, height } = DEFAULT_BAR
    if (!bar.hidden) {
      const rect = bar.getBoundingClientRect()
      width = rect.width || width
      height = rect.height || height
    }
    applyBarOffset(
      clamp(saved.x, EDGE, window.innerWidth - EDGE - width),
      clamp(saved.y, EDGE, window.innerHeight - EDGE - height)
    )
    return true
  }

  /** 展开/收起动效时长约 .36~.48s；套用前确认仍处于展开态且没有拖拽进行中 */
  function applySavedAnchorAfterOpen(kind) {
    clearTimeout(kind === 'sheet' ? sheetTimer : panelTimer)
    const timer = setTimeout(() => {
      if (drag || !saved) return
      const { kp, stage, sheet } = shadow()
      if (!kp) return
      if (kind === 'sheet') {
        if (!saved.sheet || !kp.hasAttribute('data-sheet') || !sheet) return
        applySheetPos(
          clamp(saved.sheet.x, EDGE, window.innerWidth - EDGE - SHEET_WIDTH),
          clamp(saved.sheet.y, EDGE, window.innerHeight - EDGE - sheetHeight())
        )
      } else {
        // 沉浸模式由库铺满全屏，不套拖拽锚点（退出沉浸时再套回）
        if (!saved.panel || !stage || stage.hidden || kp.dataset.mode === 'orb' || kp.hasAttribute('data-immersive')) return
        applyPanelPos(
          clamp(saved.panel.x, EDGE, window.innerWidth - EDGE - 400),
          clamp(saved.panel.y, EDGE, window.innerHeight - EDGE - panelHeight())
        )
      }
    }, 500)
    if (kind === 'sheet') sheetTimer = timer
    else panelTimer = timer
  }

  function onKpAttrChange(mutations) {
    for (const m of mutations) {
      if (m.attributeName === 'data-sheet' && m.target.hasAttribute('data-sheet')) applySavedAnchorAfterOpen('sheet')
      if (m.attributeName === 'data-mode' && (m.target.dataset.mode === 'open' || m.target.dataset.mode === 'immersive')) {
        applySavedAnchorAfterOpen('panel')
      }
      // 当前库版本的沉浸模式是 data-immersive 属性（data-mode 仍为 open）：进入即撤掉内联定位，退出再套回拖动位置
      if (m.attributeName === 'data-immersive') {
        if (m.target.hasAttribute('data-immersive')) {
          clearTimeout(panelTimer)
          clearPanelPos()
        } else if (m.target.dataset.mode === 'open') {
          applySavedAnchorAfterOpen('panel')
        }
      }
    }
  }

  function onResize() {
    restore()
    // 已展开的面板/队列直接按新视口重新夹取；闭态不动（等展开时再套）
    const { kp, stage, sheet } = shadow()
    if (kp && saved?.panel && stage && !stage.hidden && kp.dataset.mode !== 'orb') applySavedAnchorAfterOpen('panel')
    if (kp && saved?.sheet && kp.hasAttribute('data-sheet')) applySavedAnchorAfterOpen('sheet')
  }

  /**
   * 播放器元素就绪后调用；.kp 由 lit 异步渲染，最多重试 2 秒。
   * 退出循环的条件必须是 restore() 的返回值（有存档时要等 .bar 真正渲染出来才能套用位置，
   * 不能提前退出）；但 observer.observe 的门控必须额外独立确认 .kp 已存在——没有存档位置时
   * restore() 在 .kp 还没渲染出来时就直接返回 true（无事可做），若直接拿这个返回值当"已就绪"
   * 去挂 MutationObserver，会在 .kp 仍是 undefined 时调用 observe(undefined, …) 抛错。
   */
  async function bind() {
    const host = getHost()
    if (!host) return
    // 重试循环最长 2 秒，期间若已 unbind（组件卸载）就不能再挂 MutationObserver
    const token = ++bindToken
    host.addEventListener('pointerdown', onPointerDown)
    if (!resizeBound) {
      window.addEventListener('resize', onResize)
      resizeBound = true
    }
    for (let i = 0; i < 20 && !(await onceRendered()); i++) {
      await new Promise((r) => setTimeout(r, 100))
      if (token !== bindToken) return
    }
    if (token !== bindToken) return
    const kp = shadow().kp
    if (!kp) return
    if (observer) observer.disconnect()
    observer = new MutationObserver(onKpAttrChange)
    observer.observe(kp, { attributes: true, attributeFilter: ['data-mode', 'data-sheet', 'data-immersive'] })
  }

  async function onceRendered() {
    await nextTick()
    return restore()
  }

  function unbind() {
    bindToken++
    const host = getHost()
    if (host) host.removeEventListener('pointerdown', onPointerDown)
    if (resizeBound) {
      window.removeEventListener('resize', onResize)
      resizeBound = false
    }
    clearTimeout(panelTimer)
    clearTimeout(sheetTimer)
    if (observer) {
      observer.disconnect()
      observer = null
    }
    onPointerEnd()
  }


  return { bind, unbind }
}
