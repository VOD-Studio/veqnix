import { getMotionTheme } from '@/screen/shared/motion/theme'

/**
 * Portal motion governor.
 *
 * Phase 7 gives every non-reading module one visible IDLE fingerprint while
 * keeping at most 14 visible loops active. Decorative layers exist only in
 * the tech theme and are removed on route/theme teardown.
 *
 * Phase 8（全站覆盖）：
 * - App.vue 以 document.body 挂全局实例，覆盖门户、HR 和各自弹层；
 *   嵌套根（如 SiteLayout 内部再次调用）自动退化为 noop，杜绝重复装饰层。
 * - 可见预算从"完全暂停"改为"慢速档"：超预算的可见模块挂 is-fx-idle-slow
 *   （CSS 拉长 idle 周期），不再让屏幕下半部分静止。
 * - 监听 html[data-portal-theme] 变化：切回水墨立即拆除全部装饰层。
 * - 对已断开节点做周期修剪，长会话不泄漏 detached 引用。
 * - document.hidden 时挂 is-fx-page-hidden 暂停全部循环。
 */

const IDLE_CLASSES = [
  'fx-idle-border-drift',
  'fx-idle-corner-cycle',
  'fx-idle-waterline',
  'fx-idle-icon-halo',
  'fx-idle-title-peak',
  'fx-idle-sheen',
  'fx-idle-grid-pulse',
  'fx-idle-dot-drift',
  'fx-idle-numeric-glint',
  'fx-idle-glow-breathe'
]

const PANEL_SELECTORS = [
  '.app-card',
  '.tech-panel',
  '.agent-card',
  '.position-card',
  '.forum-card',
  '.chart-card',
  '.profile-panel',
  '.resume-card',
  '.moment-card',
  '.job-detail__section',
  '.progress-query__card',
  '.screening-flow__timeline',
  '.subscribe__item',
  '.subscribe__form-card',
  '.subscribe__list-card',
  '.candidates__card',
  '.workbench__lead-section',
  '.workbench__pulse-item',
  '.apply-success__card',
  '.game-history__panel',
  '.flow-result__contact-card',
  '.message-row__game-card',
  '.wechat-bind-card',
  '.home__brief',
  '.assistant-page__examples button',
  '.assistant-page__session.is-active',
  '.conversation-item.is-active',
  '.game-hall__panel',
  '.ddz-hall__panel',
  '.nms-hall__panel',
  '.mahjong-hall__panel',
  '.game-hall__room',
  '.ddz-hall__room',
  '.nms-hall__room',
  '.mahjong-hall__room',
  '.game-hall__rank-row',
  '.ddz-hall__rank-row',
  '.nms-hall__rank-row',
  '.mahjong-hall__rank-row',
  '.game-hall__stats',
  '.ddz-hall__stats',
  '.nms-hall__stats',
  '.mahjong-hall__stats',
  '.game-room__board-wrap',
  '.ddz-room__table',
  '.nms-room__table',
  '.mahjong-room__table',
  '.auth-card',
  '.user-login__card',
  '.hr-login__card'
]

const ROW_SELECTORS = [
  '.forum-card',
  '.position-card',
  '.resume-card',
  '.moment-card',
  '.subscribe__item',
  '.candidates__card',
  '.game-hall__room',
  '.ddz-hall__room',
  '.nms-hall__room',
  '.mahjong-hall__room',
  '.game-hall__rank-row',
  '.ddz-hall__rank-row',
  '.nms-hall__rank-row',
  '.mahjong-hall__rank-row',
  '.assistant-page__examples button',
  '.assistant-page__session.is-active',
  '.conversation-item.is-active'
]

const DEDICATED_LOOP_SELECTOR = [
  '.home__entry-grid .entry-card',
  '.home__workspace-card',
  '.game-center__card',
  '.game-center__quick-banner',
  '.tech-hero-overlay__holo-stage',
  '.game-room__board-wrap',
  '.ddz-room__table',
  '.nms-room__table',
  '.mahjong-room__table',
  '.auth-card',
  '.user-login__card',
  '.hr-login__card'
].join(',')

const PANEL_SELECTOR = PANEL_SELECTORS.join(',')
const ROW_SELECTOR = ROW_SELECTORS.join(',')
const PAUSE_ONLY_SELECTOR = [
  '.site-header.fx-idle-waterline',
  '.site-footer.fx-idle-waterline',
  '.site-header__theme-btn.fx-idle-glow-breathe',
  '.chat-window__group-manage.fx-idle-glow-breathe',
  '.home__title.fx-idle-title-peak',
  '.profile-hero__avatar.fx-idle-icon-halo'
].join(',')
const OBSERVE_SELECTOR = `${PANEL_SELECTOR},${DEDICATED_LOOP_SELECTOR},${PAUSE_ONLY_SELECTOR}`
/* 超过该序位的可见模块进入慢速档（周期×1.6），不再完全静止。 */
const MAX_VISIBLE_IDLE = 14
/* 断连节点修剪的最小间隔（ms）：路由切换/长列表滚动频繁触发扫描时也不至于每次全量遍历。 */
const PRUNE_INTERVAL = 4000

// Each fingerprint keeps its own semantic cadence. Repeated variants alternate
// duration tiers and are phase-shifted by 37%, so adjacent peers never march in
// lockstep even when a long list reuses the same fingerprint.
const IDLE_TIMINGS = {
  'fx-idle-border-drift': [18, 20],
  'fx-idle-corner-cycle': [4.8, 6],
  'fx-idle-waterline': [8.4, 11.6],
  'fx-idle-icon-halo': [6.4, 8],
  'fx-idle-title-peak': [10, 14],
  'fx-idle-sheen': [15, 20],
  'fx-idle-grid-pulse': [10, 13.5],
  'fx-idle-dot-drift': [12, 16],
  'fx-idle-numeric-glint': [9, 13],
  'fx-idle-glow-breathe': [7.2, 9.6]
}

function idleVariant(element, index) {
  if (element.matches('.home__brief')) return 'fx-idle-border-drift'
  if (element.matches('.tech-panel, .game-history__panel')) return 'fx-idle-grid-pulse'
  if (element.matches('.agent-card, .apply-success__card, .flow-result__contact-card')) return 'fx-idle-glow-breathe'
  if (element.matches('.message-row__game-card, .wechat-bind-card')) return 'fx-idle-border-drift'
  if (element.matches('.assistant-page__examples button')) {
    return index % 2 ? 'fx-idle-icon-halo' : 'fx-idle-border-drift'
  }
  if (element.matches('.position-card')) return 'fx-idle-border-drift'
  if (element.matches('.forum-card:first-child')) return 'fx-idle-sheen'
  if (element.matches('.forum-card')) return 'fx-idle-waterline'
  if (element.matches('.game-hall__rank-row.is-podium, .ddz-hall__rank-row.is-podium, .nms-hall__rank-row.is-podium, .mahjong-hall__rank-row.is-podium')) return 'fx-idle-sheen'
  if (element.matches('.game-hall__rank-row, .ddz-hall__rank-row, .nms-hall__rank-row, .mahjong-hall__rank-row')) return 'fx-idle-waterline'
  if (element.matches('.game-hall__room.is-playing, .ddz-hall__room.is-playing, .ddz-hall__room.is-bidding, .nms-hall__room.is-playing, .mahjong-hall__room.is-playing')) return 'fx-idle-border-drift'
  if (element.matches('.game-hall__room, .ddz-hall__room, .nms-hall__room, .mahjong-hall__room')) return 'fx-idle-dot-drift'
  if (element.matches('.assistant-page__session.is-active, .conversation-item.is-active')) return 'fx-idle-corner-cycle'
  if (element.matches('.progress-query__card, .screening-flow__timeline')) return 'fx-idle-waterline'
  if (element.matches('.profile-panel, .resume-card, .subscribe__item')) {
    return index % 2 ? 'fx-idle-glow-breathe' : 'fx-idle-border-drift'
  }
  if (element.matches('.subscribe__form-card, .subscribe__list-card')) {
    return index % 2 ? 'fx-idle-glow-breathe' : 'fx-idle-border-drift'
  }
  if (element.matches('.app-card')) {
    return ['fx-idle-border-drift', 'fx-idle-grid-pulse', 'fx-idle-glow-breathe'][index % 3]
  }
  if (element.matches('.moment-card, .candidates__card')) return 'fx-idle-waterline'
  if (element.matches('.chart-card')) return 'fx-idle-waterline'
  if (element.matches('.workbench__lead-section')) return 'fx-idle-sheen'
  if (element.matches('.workbench__pulse-item')) return index % 2 ? 'fx-idle-numeric-glint' : 'fx-idle-waterline'
  return index % 2 ? 'fx-idle-corner-cycle' : 'fx-idle-border-drift'
}

function idlePriority(element) {
  if (element.matches('.site-header, .site-header__theme-btn')) return 0
  if (element.matches('.game-room__board-wrap, .ddz-room__table, .nms-room__table, .mahjong-room__table')) return 0
  if (element.matches(DEDICATED_LOOP_SELECTOR)) return 1
  if (element.matches('.home__title, .profile-hero__avatar, .chat-window__group-manage')) return 2
  if (element.matches('.game-hall__stats, .ddz-hall__stats, .nms-hall__stats, .mahjong-hall__stats')) return 2
  if (element.matches('.is-playing, .is-bidding, .is-podium, .is-active')) return 3
  if (element.matches('.position-card, .forum-card, .profile-panel, .resume-card')) return 4
  return 5
}

function createIdleLayer() {
  const layer = document.createElement('i')
  layer.className = 'fx-idle-layer'
  layer.setAttribute('aria-hidden', 'true')
  layer.innerHTML = '<i class="fx-idle-motion"></i><i class="fx-idle-hover-beam"><i></i></i><i class="fx-idle-hover-spot"></i><i class="fx-idle-hover-corners"></i>'
  return layer
}

function shouldActivatePanel(element) {
  if (element.matches(ROW_SELECTOR)) return true
  if (element.matches('.auth-card, .user-login__card, .hr-login__card')) return false
  return !element.querySelector('form, input, textarea, select, [contenteditable="true"]')
}

/* 活跃治理根登记：body 级实例存在时，其内部任何嵌套挂载（如 SiteLayout 的旧入口）直接 noop。 */
const activeGovernorRoots = new Set()

export function setupViewportAnimationPause(root) {
  if (!root || !('IntersectionObserver' in window)) return () => {}
  for (const active of activeGovernorRoots) {
    if (active === root || active.contains(root)) return () => {}
  }
  activeGovernorRoots.add(root)
  let stop
  function syncTheme() {
    if (getMotionTheme() === 'tech') stop ??= observeTechMotion(root)
    else if (stop) {
      stop()
      stop = undefined
    }
  }
  const themeObserver = new MutationObserver(syncTheme)
  themeObserver.observe(document.documentElement, { attributes: true, attributeFilter: ['data-portal-theme'] })
  syncTheme()
  return () => {
    themeObserver.disconnect()
    stop?.()
    activeGovernorRoots.delete(root)
  }
}

function observeTechMotion(root) {
  const observed = new WeakSet()
  const touched = new Set()
  const decorated = new Set()
  const visible = new Set()
  const pendingNodes = new Set()
  let scanFrame = 0
  let pointerFrame = 0
  let pointerTarget = null
  let pointerBounds = null
  let pointerX = 0
  let pointerY = 0
  let panelIndex = 0
  let pruneTimer
  const variantCounts = new Map()

  /** 可见预算：优先级排序后，序位超过上限的进入慢速档（is-fx-idle-slow），不再静止。 */
  function enforceBudget() {
    const ordered = [...visible]
      .filter((element) => element.isConnected)
      .sort((left, right) => idlePriority(left) - idlePriority(right))
    ordered.forEach((element, index) => {
      element.classList.toggle('is-fx-idle-slow', index >= MAX_VISIBLE_IDLE)
      element.classList.remove('is-fx-budget-paused')
    })
  }

  const observer = new IntersectionObserver((entries) => {
    entries.forEach((entry) => {
      entry.target.classList.toggle('is-offscreen', !entry.isIntersecting)
      if (entry.isIntersecting) visible.add(entry.target)
      else {
        visible.delete(entry.target)
        entry.target.classList.remove('is-fx-budget-paused', 'is-fx-idle-slow')
      }
    })
    enforceBudget()
  }, { rootMargin: '120px 0px', threshold: 0 })

  function decorate(element) {
    if (element.closest('[data-quiet-motion]')) return
    if (!element.matches(PANEL_SELECTOR) || decorated.has(element) || element.matches(DEDICATED_LOOP_SELECTOR)) return
    const variant = idleVariant(element, panelIndex)
    const occurrence = variantCounts.get(variant) || 0
    const durationTiers = IDLE_TIMINGS[variant] || [10, 14]
    const duration = durationTiers[occurrence % durationTiers.length]
    const phase = (0.13 + occurrence * 0.37) % 1
    const delay = -(duration * phase)
    const layer = createIdleLayer()

    element.classList.add('fx-idle-panel', variant)
    if (shouldActivatePanel(element)) element.classList.add('fx-idle-interactive')
    element.style.setProperty('--fx-duration', `${duration}s`)
    element.style.setProperty('--fx-hover-duration', `${Math.max(2.1, duration * 0.44).toFixed(2)}s`)
    element.style.setProperty('--fx-delay', `${delay.toFixed(2)}s`)
    element.insertBefore(layer, element.lastElementChild)
    decorated.add(element)
    variantCounts.set(variant, occurrence + 1)
    panelIndex += 1
  }

  function clearDecoration(element) {
    if (!decorated.has(element)) return
    element.classList.remove('fx-idle-panel', 'fx-idle-interactive', 'fx-mobile-idle-keep', ...IDLE_CLASSES)
    element.style.removeProperty('--fx-duration')
    element.style.removeProperty('--fx-hover-duration')
    element.style.removeProperty('--fx-delay')
    element.querySelector(':scope > .fx-idle-layer')?.remove()
    element.classList.remove('is-fx-budget-paused', 'is-fx-idle-slow')
    decorated.delete(element)
  }

  function observeElement(element) {
    if (!(element instanceof Element) || element.closest('.admin-editorial')) return
    if (!observed.has(element)) {
      observed.add(element)
      touched.add(element)
      observer.observe(element)
    }
    decorate(element)
  }

  function scan(scope = root) {
    if (scope instanceof Element && scope.matches(OBSERVE_SELECTOR)) observeElement(scope)
    scope.querySelectorAll?.(OBSERVE_SELECTOR).forEach(observeElement)
  }

  /** 断连节点修剪：装饰层随 DOM 消亡，这里只回收集合引用与 CSS 变量残留。 */
  function pruneDetached() {
    pruneTimer = undefined
    touched.forEach((element) => {
      if (element.isConnected) return
      observer.unobserve(element)
      observed.delete(element)
      clearDecoration(element)
      visible.delete(element)
      touched.delete(element)
    })
  }

  function onPointerMove(event) {
    if (document.hidden) return
    const target = event.target instanceof Element ? event.target.closest('.fx-idle-interactive') : null
    if (!target || !root.contains(target)) return
    if (target !== pointerTarget) {
      pointerTarget = target
      pointerBounds = target.getBoundingClientRect()
    }
    pointerX = event.clientX
    pointerY = event.clientY
    if (pointerFrame) return
    pointerFrame = requestAnimationFrame(() => {
      pointerFrame = 0
      if (document.hidden || !pointerTarget || !pointerBounds) return
      const x = Math.max(0, Math.min(100, ((pointerX - pointerBounds.left) / Math.max(pointerBounds.width, 1)) * 100))
      const y = Math.max(0, Math.min(100, ((pointerY - pointerBounds.top) / Math.max(pointerBounds.height, 1)) * 100))
      pointerTarget.style.setProperty('--mx', `${x.toFixed(1)}%`)
      pointerTarget.style.setProperty('--my', `${y.toFixed(1)}%`)
    })
  }

  function onPointerOut(event) {
    if (!pointerTarget || (event.relatedTarget instanceof Node && pointerTarget.contains(event.relatedTarget))) return
    pointerTarget = null
    pointerBounds = null
  }

  function schedulePendingScan() {
    if (scanFrame || document.hidden || !pendingNodes.size) return
    scanFrame = requestAnimationFrame(() => {
      scanFrame = 0
      if (document.hidden) return
      pendingNodes.forEach((node) => scan(node))
      pendingNodes.clear()
    })
  }

  const mutationObserver = new MutationObserver((records) => {
    records.forEach((record) => {
      if (record.type === 'attributes') {
        const element = record.target
        if (element.matches('.assistant-page__session, .conversation-item')) {
          if (element.classList.contains('is-active')) observeElement(element)
          else clearDecoration(element)
        }
        return
      }
      record.addedNodes.forEach((node) => {
        if (node instanceof Element && !node.classList.contains('fx-idle-layer')) pendingNodes.add(node)
      })
      if (!pruneTimer && Array.from(record.removedNodes).some((node) => node instanceof Element)) {
        pruneTimer = window.setTimeout(pruneDetached, PRUNE_INTERVAL)
      }
    })
    schedulePendingScan()
  })

  function onVisibilityChange() {
    root.classList.toggle('is-fx-page-hidden', document.hidden)
    if (document.hidden) {
      if (scanFrame) {
        cancelAnimationFrame(scanFrame)
        scanFrame = 0
      }
      if (pointerFrame) {
        cancelAnimationFrame(pointerFrame)
        pointerFrame = 0
      }
      return
    }
    schedulePendingScan()
  }

  scan()
  mutationObserver.observe(root, { childList: true, subtree: true, attributes: true, attributeFilter: ['class'] })
  document.addEventListener('visibilitychange', onVisibilityChange)
  root.addEventListener('pointermove', onPointerMove, { passive: true })
  root.addEventListener('pointerout', onPointerOut, { passive: true })
  onVisibilityChange()

  return () => {
    if (scanFrame) cancelAnimationFrame(scanFrame)
    if (pointerFrame) cancelAnimationFrame(pointerFrame)
    window.clearTimeout(pruneTimer)
    mutationObserver.disconnect()
    observer.disconnect()
    document.removeEventListener('visibilitychange', onVisibilityChange)
    root.removeEventListener('pointermove', onPointerMove)
    root.removeEventListener('pointerout', onPointerOut)
    pendingNodes.clear()
    visible.clear()
    touched.forEach((element) => {
      clearDecoration(element)
      element.classList.remove('is-offscreen', 'is-fx-budget-paused', 'is-fx-idle-slow')
      element.style.removeProperty('--mx')
      element.style.removeProperty('--my')
    })
    root.classList.remove('is-fx-page-hidden')
    decorated.clear()
    touched.clear()
  }
}
