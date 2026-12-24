import './slidingHighlight.css'

const highlights = new WeakMap()
const rootAttribute = 'data-sliding-highlight'
const rootSelector = `[${rootAttribute}]`
const hoverLayer = 'sliding-highlight'
const selectedLayer = 'sliding-selected'
const disabledItem = ':disabled, [aria-disabled="true"], [inert]'
const interactive = 'a, button, input, select, textarea, [role="button"], [role="menuitem"]'
const selectionAttributes = ['class', 'hidden', 'aria-current', 'aria-selected', 'aria-checked', 'aria-pressed', 'aria-expanded', 'data-active', 'data-selected']

function measureItem(root, item) {
  // 布局坐标不受行入场位移和浮层缩放影响。
  let x = item.offsetLeft
  let y = item.offsetTop
  let offsetParent = item.offsetParent
  while (offsetParent && offsetParent !== root && root.contains(offsetParent)) {
    x += offsetParent.offsetLeft + offsetParent.clientLeft
    y += offsetParent.offsetTop + offsetParent.clientTop
    offsetParent = offsetParent.offsetParent
  }
  if (offsetParent === root) {
    // 滚动容器不一定是定位祖先，例如列表包装层和表格正文。
    for (let ancestor = item.parentElement; ancestor !== root; ancestor = ancestor.parentElement) {
      x -= ancestor.scrollLeft
      y -= ancestor.scrollTop
    }
    return { x, y, width: item.offsetWidth, height: item.offsetHeight }
  }

  const bounds = root.getBoundingClientRect()
  const target = item.getBoundingClientRect()
  const scaleX = bounds.width / root.offsetWidth || 1
  const scaleY = bounds.height / root.offsetHeight || 1
  return {
    x: (target.left - bounds.left) / scaleX + root.scrollLeft - root.clientLeft,
    y: (target.top - bounds.top) / scaleY + root.scrollTop - root.clientTop,
    width: target.width / scaleX,
    height: target.height / scaleY
  }
}

export function mountSlidingHighlight(root, options) {
  let frame = null
  let frameDocument = null
  let pointer = null
  let hoveredItem = null
  let pointerOnItem = false
  let pointerPriority = false
  let activePriority = false
  let previousActive = null
  let previousHover = null
  let previousSelection = null
  let observedItems = new Set()
  let selectionObserver
  const resize = new ResizeObserver(schedule)
  const listeners = new AbortController()

  function findItem(element, fromFocus = false) {
    if (element?.closest?.(rootSelector) !== root) return null
    const item = element.closest(options.items)
      || (fromFocus && options.focusWithin && element.matches(options.focusWithin) ? element.querySelector(options.items) : null)
    return usable(item) ? item : null
  }

  function visibleInGroup(item) {
    return item && item.closest(rootSelector) === root && item.getClientRects().length > 0
  }

  function usable(item) {
    return visibleInGroup(item) && !item.closest(disabledItem)
  }

  function inItemBounds({ x, y }) {
    let left = Infinity, right = -Infinity, top = Infinity, bottom = -Infinity
    for (const item of root.querySelectorAll(options.items)) {
      if (!usable(item)) continue
      const bounds = item.getBoundingClientRect()
      left = Math.min(left, bounds.left)
      right = Math.max(right, bounds.right)
      top = Math.min(top, bounds.top)
      bottom = Math.max(bottom, bounds.bottom)
    }
    return x >= left && x <= right && y >= top && y <= bottom
  }

  function getTarget() {
    const tree = root.getRootNode()
    if (pointer) {
      const hit = (tree.elementFromPoint ? tree : root.ownerDocument).elementFromPoint(pointer.x, pointer.y)
      const item = findItem(hit)
      pointerOnItem = Boolean(item)
      if (item) hoveredItem = item
      else if (!usable(hoveredItem) || hit?.closest(rootSelector) !== root
        || hit.closest(interactive) || !inItemBounds(pointer)) hoveredItem = null
    }
    const focus = tree.activeElement
    const focusedItem = hasKeyboardFocus(focus) ? findItem(focus, true) : null
    const interaction = pointerPriority ? hoveredItem || focusedItem : focusedItem || hoveredItem
    const active = options.active ? [...root.querySelectorAll(options.active)].find(usable) : null
    if (options.prioritizeActive && active !== previousActive) activePriority = Boolean(active)
    previousActive = active
    if (activePriority && usable(active)) return active
    return interaction || (usable(active) ? active : null)
  }

  function render() {
    frame = null
    const hovered = getTarget()
    const selected = options.selected && [...root.querySelectorAll(options.selected)].find(visibleInGroup)
    const items = new Set([hovered, selected].filter(Boolean))
    for (const item of observedItems) {
      if (!items.has(item)) resize.unobserve(item)
    }
    for (const item of items) {
      if (!observedItems.has(item)) resize.observe(item)
    }
    observedItems = items

    paint(hoverLayer, hovered, previousHover)
    if (options.selected) paint(selectedLayer, selected, previousSelection)
    previousHover = hovered
    previousSelection = selected
  }

  function paint(layer, item, previous) {
    // 首次显示直接对齐项目，同一组内切换时才移动底板。
    if (item && item !== previous) root.toggleAttribute(`data-${layer}-moving`, Boolean(visibleInGroup(previous)))
    root.toggleAttribute(`data-${layer}-visible`, Boolean(item))
    if (!item) return

    const { x, y, width, height } = measureItem(root, item)
    root.style.setProperty(`--${layer}-x`, `${x}px`)
    root.style.setProperty(`--${layer}-y`, `${y}px`)
    root.style.setProperty(`--${layer}-width`, `${width}px`)
    root.style.setProperty(`--${layer}-height`, `${height}px`)
  }

  function clearLayer(layer) {
    root.removeAttribute(`data-${layer}-visible`)
    root.removeAttribute(`data-${layer}-moving`)
    for (const property of ['x', 'y', 'width', 'height']) root.style.removeProperty(`--${layer}-${property}`)
  }

  function observeSelection() {
    if (options.selected && !selectionObserver) {
      root.setAttribute(`data-${selectedLayer}`, '')
      // 框架菜单可独立更新 aria-current 或选中样式，变化不一定经过指令的 updated。
      selectionObserver = new MutationObserver(schedule)
      selectionObserver.observe(root, { subtree: true, childList: true, attributeFilter: selectionAttributes })
    } else if (!options.selected && selectionObserver) {
      selectionObserver.disconnect()
      selectionObserver = undefined
      root.removeAttribute(`data-${selectedLayer}`)
      clearLayer(selectedLayer)
    }
  }

  function schedule() {
    const doc = root.ownerDocument
    if (frameDocument !== doc) {
      // 小窗聊天通过 Teleport 移动到另一个浏览器文档。
      cancelFrame()
      frameDocument?.removeEventListener('visibilitychange', onVisibilityChange)
      frameDocument = doc
      doc.addEventListener('visibilitychange', onVisibilityChange, { signal: listeners.signal })
    }
    if (frame === null && !doc.hidden && doc.defaultView) frame = doc.defaultView.requestAnimationFrame(render)
  }

  function cancelFrame() {
    if (frame !== null) frameDocument?.defaultView?.cancelAnimationFrame(frame)
    frame = null
  }

  function onVisibilityChange() {
    if (root.ownerDocument.hidden) {
      cancelFrame()
      clearPointer()
    } else schedule()
  }

  function movePointer(event) {
    if (options.pointer === false || event.pointerType === 'touch') return
    pointer = { x: event.clientX, y: event.clientY }
    if (!activePriority && pointerPriority && pointerOnItem && event.type === 'pointermove') return
    activePriority = false
    pointerPriority = true
    schedule()
  }

  function clearPointer() {
    pointer = null
    hoveredItem = null
    pointerOnItem = false
    pointerPriority = false
    schedule()
  }

  function hasKeyboardFocus(element) {
    return root.ownerDocument.documentElement.dataset.appInput !== 'touch' && element?.matches(':focus-visible')
  }

  function onFocus(event) {
    if (hasKeyboardFocus(event.target)) {
      pointerPriority = false
      activePriority = false
    }
    schedule()
  }

  const { signal } = listeners
  root.setAttribute(rootAttribute, '')
  root.addEventListener('pointerover', movePointer, { passive: true, signal })
  root.addEventListener('pointermove', movePointer, { passive: true, signal })
  root.addEventListener('pointerleave', clearPointer, { passive: true, signal })
  root.addEventListener('pointercancel', clearPointer, { passive: true, signal })
  root.addEventListener('pointerdown', (event) => {
    if (event.pointerType === 'touch') clearPointer()
  }, { passive: true, signal })
  root.addEventListener('focusin', onFocus, { signal })
  root.addEventListener('focusout', schedule, { signal })
  root.addEventListener('scroll', schedule, { capture: true, passive: true, signal })
  resize.observe(root)
  observeSelection()
  schedule()

  return {
    update(value) {
      options = value
      observeSelection()
      if (value.pointer === false && pointer) clearPointer()
      else schedule()
    },
    destroy() {
      listeners.abort()
      resize.disconnect()
      selectionObserver?.disconnect()
      cancelFrame()
      root.removeAttribute(rootAttribute)
      root.removeAttribute(`data-${selectedLayer}`)
      clearLayer(hoverLayer)
      clearLayer(selectedLayer)
    }
  }
}

export const vSlidingHighlight = {
  mounted(root, { value }) {
    highlights.set(root, mountSlidingHighlight(root, value))
  },
  updated(root, { value }) {
    highlights.get(root)?.update(value)
  },
  beforeUnmount(root) {
    highlights.get(root)?.destroy()
    highlights.delete(root)
  }
}
