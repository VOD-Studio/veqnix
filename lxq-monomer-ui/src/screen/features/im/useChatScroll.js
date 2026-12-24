import { computed, onBeforeUnmount, onMounted, ref, shallowRef, watch } from 'vue'
import { useResizeObserver } from '@vueuse/core'
import { chatRenderWindow, isChatPipActive, onChatPipChange } from './chatPip.js'

const NEAR_BOTTOM_PX = 96
const OLDER_EDGE_PX = 24
const MAX_ENTERING_ROWS = 3
// Give the 200ms CSS effect a frame before removing its marker.
const ENTERING_TTL_MS = 220
const ANIMATED_TYPES = new Set([1, 2, 3, 5, 6])

function scrollPosition(element) {
  return { top: element.scrollTop, height: element.scrollHeight, viewport: element.clientHeight, width: element.clientWidth }
}

function firstVisibleRow(log, { top, bottom }, scale) {
  const children = log?.children
  let low = 0
  let high = children?.length ?? 0
  while (low < high) {
    const middle = Math.floor((low + high) / 2)
    if (children[middle].getBoundingClientRect().bottom <= top) low = middle + 1
    else high = middle
  }
  const row = children?.[low]
  const rowTop = row?.getBoundingClientRect().top
  return row && rowTop < bottom ? { row, offset: (rowTop - top) / scale } : null
}

function viewportScale(element, bounds) {
  // The shell scales during the transition. Keep offsets in the scroll area's layout pixels.
  return (element.offsetHeight && bounds.height / element.offsetHeight) || 1
}

export function useChatScroll({ viewport, log, rows, conversationKey, windowMode, viewing, loading, loadingOlder, hasMore, reducedMotion, loadOlder, hasNewer, loadNewer, markRead }) {
  const followLatest = ref(true)
  const nearBottom = ref(true)
  const showScrollBottom = computed(() => !nearBottom.value && rows.value.length > 0)
  const animateInIds = shallowRef(new Set())
  const pendingArrivals = new Set()
  const entering = new Map()
  let frame = null
  let frameWindow = null
  let entranceTimer
  let initial = true
  let scrollDirty = false
  let followRequested = false
  let returnRequested = null
  let smoothReturn = false
  let lastPosition = null
  let prependAnchor = null
  let restorePrepend = false
  let layoutAnchor = null
  let layoutChanged = false
  let keepFirstRow = false
  let jumpRequested = null
  let flashedRow = null
  let jumpAnchor = null
  let flashTimer
  let readOnReveal = false
  let correctedTop = null

  // 滚动调度用"当前渲染窗口"（置顶小窗开着时为小窗窗口）：主标签页隐藏时主窗口的
  // rAF 会停摆、document.hidden 恒真，若继续用主窗口会把小窗内的滚动（发消息回底、
  // 切会话到底）全部卡死。帧必须登记在调度它的同一窗口上，取消也要回到同一窗口。
  function chatHidden() {
    return chatRenderWindow().document.hidden
  }

  function schedule() {
    if (frame !== null || chatHidden()) return
    frameWindow = chatRenderWindow()
    frame = frameWindow.requestAnimationFrame(flushChatScroll)
  }

  function captureAnchor() {
    const element = viewport.value
    if (!element?.clientHeight || !element.clientWidth) return null
    const bounds = element.getBoundingClientRect()
    const position = scrollPosition(element)
    return { ...position, visible: firstVisibleRow(log.value, bounds, viewportScale(element, bounds)) }
  }

  function restoreAnchor(element, anchor, prepended = false) {
    if (anchor.visible?.row.isConnected) {
      const { row, offset } = anchor.visible
      const bounds = element.getBoundingClientRect()
      const difference = (row.getBoundingClientRect().top - bounds.top) / viewportScale(element, bounds) - offset
      if (Math.abs(difference) > 0.5) element.scrollTo({ top: element.scrollTop + difference, behavior: 'auto' })
    } else {
      const addedHeight = prepended ? element.scrollHeight - anchor.height : 0
      element.scrollTo({ top: anchor.top + addedHeight, behavior: 'auto' })
    }
  }

  function requestOlder() {
    if (!hasMore() || loading() || loadingOlder() || prependAnchor) return
    prependAnchor = captureAnchor()
    loadOlder()
  }

  function preserveLayout({ keepReadingPosition = false } = {}) {
    const element = viewport.value
    // Capture a scroll event that happened just before the layout change.
    if (!layoutAnchor || (scrollDirty && element?.clientWidth === layoutAnchor.width &&
      element.clientHeight === layoutAnchor.viewport)) layoutAnchor = captureAnchor() ?? layoutAnchor
    layoutChanged = true
    keepFirstRow ||= keepReadingPosition
    schedule()
  }

  function jumpToRow(row) {
    jumpRequested = row
    schedule()
  }

  function flashRow(row) {
    window.clearTimeout(flashTimer)
    flashedRow?.classList.remove('is-jump-flash')
    flashedRow = row
    jumpAnchor = row
    row.classList.add('is-jump-flash')
    flashTimer = window.setTimeout(() => {
      row.classList.remove('is-jump-flash')
      flashedRow = null
      jumpAnchor = null
    }, 1700)
  }

  function readPosition(element, preserveFollow = true) {
    const position = scrollPosition(element)
    const distance = position.height - position.top - position.viewport
    if (smoothReturn && distance > 1) return
    smoothReturn = false
    // A resize or a new message can create a gap before the queued follow runs.
    // Preserve follow while the reader has not moved up from the last known position.
    if (preserveFollow && followLatest.value && lastPosition && distance > NEAR_BOTTOM_PX &&
      position.top >= lastPosition.top - 1 &&
      (position.height !== lastPosition.height || position.viewport !== lastPosition.viewport)) return
    lastPosition = position
    nearBottom.value = distance <= NEAR_BOTTOM_PX
    followLatest.value = nearBottom.value && !hasNewer()
  }

  function scrollToBottom(element, smooth) {
    const top = Math.max(0, element.scrollHeight - element.clientHeight)
    smoothReturn = smooth && !reducedMotion.value && top - element.scrollTop > 1
    element.scrollTo({ top, behavior: smoothReturn ? 'smooth' : 'auto' })
    lastPosition = scrollPosition(element)
  }

  function onScroll() {
    const wasCorrection = correctedTop !== null && Math.abs(viewport.value?.scrollTop - correctedTop) <= 1
    correctedTop = null
    if (wasCorrection) return
    jumpAnchor = null
    scrollDirty = true
    schedule()
  }

  function onContentLoad() {
    followRequested = true
    schedule()
  }

  function cancelSmoothFollow() {
    jumpAnchor = null
    if (!smoothReturn) return
    smoothReturn = false
    onScroll()
  }

  function finishSmoothFollow() {
    if (!smoothReturn) return
    smoothReturn = false
    scrollDirty = false
    onContentLoad()
  }

  function queueReturnToLatest(behavior) {
    followLatest.value = true
    nearBottom.value = true
    jumpAnchor = null
    returnRequested = behavior
    schedule()
  }

  function returnToLatest() {
    viewport.value?.focus({ preventScroll: true })
    queueReturnToLatest('smooth')
  }

  function followOutgoing() {
    // Sending supersedes the reading position saved by an in-flight history request.
    prependAnchor = null
    restorePrepend = false
    queueReturnToLatest('auto')
  }

  function settleEntrances() {
    window.clearTimeout(entranceTimer)
    const now = performance.now()
    for (const [id, until] of entering) {
      if (until <= now) entering.delete(id)
    }
    animateInIds.value = new Set(entering.keys())
    if (entering.size) entranceTimer = window.setTimeout(settleEntrances, Math.min(...entering.values()) - now + 1)
  }

  function clearEntrances() {
    window.clearTimeout(entranceTimer)
    pendingArrivals.clear()
    entering.clear()
    animateInIds.value = new Set()
  }

  function animateVisibleArrivals(element) {
    if (!pendingArrivals.size) return
    const bounds = element.getBoundingClientRect()
    const children = log.value?.children ?? []
    const visible = []
    for (let i = children.length - 1; i >= 0 && visible.length < MAX_ENTERING_ROWS; i -= 1) {
      const row = children[i]
      const id = row.dataset.chatRow
      if (!pendingArrivals.has(id)) continue
      const rect = row.getBoundingClientRect()
      if (rect.bottom > bounds.top && rect.top < bounds.bottom) visible.unshift(id)
    }
    pendingArrivals.clear()
    if (!visible.length) return
    const until = performance.now() + ENTERING_TTL_MS
    for (const id of visible) entering.set(id, until)
    while (entering.size > MAX_ENTERING_ROWS) entering.delete(entering.keys().next().value)
    settleEntrances()
  }

  function flushChatScroll() {
    frame = null
    const element = viewport.value
    if (!element?.clientWidth || !element.clientHeight || chatHidden() || !viewing()) return
    const scrolled = scrollDirty
    scrollDirty = false
    const follow = followRequested
    followRequested = false

    const resized = layoutAnchor && (element.clientWidth !== layoutAnchor.width || element.clientHeight !== layoutAnchor.viewport)

    if (jumpRequested && element.contains(jumpRequested)) {
      const row = jumpRequested
      jumpRequested = null
      prependAnchor = null
      restorePrepend = false
      returnRequested = null
      smoothReturn = false
      initial = false
      followLatest.value = false
      element.focus({ preventScroll: true })
      // 只移动会话视口。跨页定位若平滑滚动，中间的 scroll 事件会重新触发跟随最新。
      const bounds = element.getBoundingClientRect()
      const rect = row.getBoundingClientRect()
      const offset = (rect.top - bounds.top - Math.max(0, bounds.height - rect.height) / 2) / viewportScale(element, bounds)
      element.scrollTo({ top: element.scrollTop + offset, behavior: 'instant' })
      correctedTop = element.scrollTop
      readPosition(element, false)
      flashRow(row)
    } else if (restorePrepend && prependAnchor) {
      restoreAnchor(element, prependAnchor, true)
      correctedTop = element.scrollTop
      restorePrepend = false
      prependAnchor = null
      readPosition(element, false)
      if (returnRequested) schedule()
    } else if (returnRequested) {
      const smooth = returnRequested === 'smooth'
      returnRequested = null
      followLatest.value = true
      nearBottom.value = true
      scrollToBottom(element, smooth)
      if (!smoothReturn) markRead()
    } else if (initial) {
      scrollToBottom(element, false)
      initial = loading() || (!rows.value.length && hasMore())
    } else if (layoutAnchor && (layoutChanged || resized)) {
      smoothReturn = false
      const { top, height, viewport: previousHeight } = layoutAnchor
      if (!keepFirstRow && height - top - previousHeight <= 1) scrollToBottom(element, false)
      else restoreAnchor(element, layoutAnchor)
      correctedTop = element.scrollTop
      readPosition(element, false)
    } else {
      if (scrolled) readPosition(element)
      if (follow && followLatest.value && !prependAnchor) scrollToBottom(element, smoothReturn)
      if (scrolled && !smoothReturn && element.scrollTop <= OLDER_EDGE_PX && !nearBottom.value) requestOlder()
      if (scrolled && nearBottom.value && !smoothReturn && !loading() && !loadingOlder() && !prependAnchor) {
        if (hasNewer()) {
          prependAnchor = captureAnchor()
          loadNewer()
        } else markRead()
      }
    }

    layoutChanged = false
    keepFirstRow = false
    jumpRequested = null
    layoutAnchor = captureAnchor()
    if (layoutAnchor && jumpAnchor && element.contains(jumpAnchor)) {
      const bounds = element.getBoundingClientRect()
      layoutAnchor.visible = { row: jumpAnchor, offset: (jumpAnchor.getBoundingClientRect().top - bounds.top) / viewportScale(element, bounds) }
    }
    if (readOnReveal) {
      readOnReveal = false
      if (element.scrollHeight - element.scrollTop - element.clientHeight <= 1) markRead()
    }
    animateVisibleArrivals(element)
  }

  function cancelFrame() {
    if (frame !== null) frameWindow?.cancelAnimationFrame(frame)
    frame = null
    frameWindow = null
  }

  function syncVisibility() {
    if (chatHidden()) {
      cancelFrame()
      clearEntrances()
    } else {
      smoothReturn = false
      onContentLoad()
    }
  }

  watch(conversationKey, () => {
    cancelFrame()
    clearEntrances()
    initial = true
    scrollDirty = false
    returnRequested = null
    smoothReturn = false
    lastPosition = null
    layoutAnchor = null
    layoutChanged = false
    keepFirstRow = false
    jumpRequested = null
    jumpAnchor = null
    readOnReveal = false
    correctedTop = null
    restorePrepend = false
    prependAnchor = null
    followLatest.value = true
    nearBottom.value = true
    onContentLoad()
  })

  watch(rows, (current, previous) => {
    const element = viewport.value
    if (element && !chatHidden() && viewing()) {
      if (scrollDirty && !initial && !restorePrepend) {
        readPosition(element)
        scrollDirty = false
      }
      if (prependAnchor) prependAnchor = captureAnchor() ?? prependAnchor
      if (!initial && !loading() && !loadingOlder()) {
        const prior = new Set(previous.map((row) => row.key))
        const boundary = current.findLastIndex((row) => prior.has(row.key))
        if (boundary >= 0 || !previous.length) {
          for (const row of current.slice(boundary + 1)) {
            if (ANIMATED_TYPES.has(Number(row.message.msgType))) pendingArrivals.add(row.key)
          }
        }
      }
    }
    onContentLoad()
  })

  watch(loadingOlder, (busy, wasBusy) => {
    if (!busy && wasBusy && prependAnchor) {
      restorePrepend = true
      schedule()
    }
  })
  watch(loading, (busy) => {
    if (busy && !rows.value.length) initial = true
    onContentLoad()
  })
  watch(viewport, onContentLoad, { flush: 'post' })
  watch(windowMode, (mode, previous) => {
    if (mode === 'hidden') clearEntrances()
    readOnReveal = previous === 'hidden'
    if (mode === 'pip') {
      // 打开置顶小窗一律落到最底部（用户在整页翻历史后弹出小窗，应看到最新消息）
      cancelFrame()
      clearEntrances()
      initial = true
      scrollDirty = false
      returnRequested = null
      smoothReturn = false
      prependAnchor = null
      restorePrepend = false
      followLatest.value = true
      nearBottom.value = true
      onContentLoad()
      return
    }
    preserveLayout()
  }, { flush: 'sync' })
  watch(viewing, () => preserveLayout())
  useResizeObserver([viewport, log], () => {
    // 字体、图片、已读人数异步改变高度时，保留正在阅读的消息及其相对位置。
    if (!scrollDirty && !initial && !followLatest.value && layoutAnchor?.visible?.row.isConnected) {
      layoutChanged = true
      keepFirstRow = true
    }
    onContentLoad()
  })

  // 小窗关闭时丢掉登记在已关窗口上的待执行帧（其 rAF 永远不会再触发），调度切回主窗口
  const stopPipChange = onChatPipChange(() => {
    cancelFrame()
    if (!isChatPipActive()) onContentLoad()
  })

  onMounted(() => document.addEventListener('visibilitychange', syncVisibility))
  onBeforeUnmount(() => {
    stopPipChange()
    document.removeEventListener('visibilitychange', syncVisibility)
    window.clearTimeout(flashTimer)
    cancelFrame()
    clearEntrances()
  })

  return { followLatest, nearBottom, showScrollBottom, animateInIds, onScroll, onContentLoad,
    cancelSmoothFollow, finishSmoothFollow, requestOlder, returnToLatest, followOutgoing, preserveLayout, jumpToRow }
}
