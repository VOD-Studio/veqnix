import { isVNode, shallowReactive } from 'vue'

const capacity = 3
const durations = { success: 2400, info: 3000, warning: 4000, error: 5200 }

function readingTime(type, message) {
  const extra = typeof message === 'string' ? Math.max(0, message.length - 20) * 90 : 0
  return Math.min(10000, durations[type] + extra)
}

export function createFeedbackQueue(mount, {
  now = () => performance.now(),
  setTimer = setTimeout,
  clearTimer = clearTimeout,
} = {}) {
  const active = []

  function show(type, message, duration = readingTime(type, message)) {
    const duplicate = active.find(item => item.type === type && item.message === message)
    if (duplicate) {
      duplicate.refresh(duration)
      return duplicate.handle
    }

    if (active.length === capacity) active[0].close()

    const pauses = new Set()
    let remaining = duration
    let expiresAt
    let timer
    let rendered

    function remove() {
      const index = active.indexOf(entry)
      if (index === -1) return false
      active.splice(index, 1)
      clearTimer(timer)
      timer = undefined
      return true
    }

    function close() {
      if (remove()) rendered?.close()
    }

    function startTimer() {
      if (duration <= 0 || pauses.size || !active.includes(entry)) return
      expiresAt = now() + remaining
      timer = setTimer(close, remaining)
    }

    function refresh(nextDuration) {
      clearTimer(timer)
      timer = undefined
      duration = nextDuration
      remaining = duration
      rendered?.refresh?.(duration)
      startTimer()
    }

    function pause(reason) {
      if (!pauses.size && timer !== undefined) {
        remaining = Math.max(0, expiresAt - now())
        clearTimer(timer)
        timer = undefined
      }
      pauses.add(reason)
      rendered?.setPaused?.(true)
    }

    function resume(reason) {
      if (pauses.delete(reason) && !pauses.size) {
        rendered?.setPaused?.(false)
        startTimer()
      }
    }

    const handle = { close }
    const entry = { type, message, refresh, handle, close }
    active.push(entry)
    try {
      rendered = mount(type, message, { pause, resume, duration, close: handle.close })
    } catch (error) {
      remove()
      throw error
    }
    startTimer()
    return handle
  }

  function closeAll() {
    for (const entry of [...active]) entry.close()
  }

  return { show, closeAll }
}

// 聊天置顶小窗拥有独立文档。只在操作所在的窗口显示，两个窗口各自计时。
function createFeedback() {
  const messages = shallowReactive([])
  let sequence = 0
  const queue = createFeedbackQueue((type, message, controls) => {
    const item = shallowReactive({ id: ++sequence, type, message, ...controls, paused: false, revision: 0 })
    messages.push(item)
    return {
      setPaused(paused) { item.paused = paused },
      refresh(duration) {
        item.duration = duration
        item.revision++
      },
      close() { messages.splice(messages.indexOf(item), 1) },
    }
  })

  function show(type, content, duration) {
    const value = typeof content === 'object' ? content?.message ?? content?.title : content
    const message = isVNode(content) ? content : String(value ?? '').trim()
    if (!message && type === 'error') return queue.show(type, '操作失败，请稍后重试', duration)
    if (!message) return
    return queue.show(type, message, duration)
  }

  return {
    messages,
    success: (message, duration) => show('success', message, duration),
    error: (message, duration) => show('error', message, duration),
    warning: (message, duration) => show('warning', message, duration),
    info: (message, duration) => show('info', message, duration),
    closeAll: queue.closeAll,
  }
}

const feedback = createFeedback()
const windows = new WeakMap()

export function feedbackFor(ownerDocument) {
  if (!ownerDocument || ownerDocument === document) return feedback
  if (!windows.has(ownerDocument)) windows.set(ownerDocument, createFeedback())
  return windows.get(ownerDocument)
}

export default feedback
