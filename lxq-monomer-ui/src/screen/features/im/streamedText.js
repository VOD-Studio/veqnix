import { onScopeDispose, ref, watch } from 'vue'

/** 约 25 帧，正文每一步都要重新排版，更密没有意义。 */
const STEP_MS = 40
/** 每秒至少写出的字数。 */
const MIN_RATE = 30
/** 按这个时长追上积压，比草稿约 0.8 秒一次的更新略快，不会越落越远。 */
const CATCH_UP_SECONDS = 0.6
/** 消息到达后多久内挂载的气泡算刚到，切换会话再回来不重新播放。 */
const JUST_ARRIVED_MS = 3000

/** 网址和表情名要整个出现，写到一半会露出原始标记或指向错误的链接。 */
const WHOLE = /https?:\/\/\S+|:[\w.+-]+:/g

/** 不在网址、表情名或代理对中间截断。 */
export function visibleLength(text, length) {
  if (length >= text.length) return text.length
  for (const match of text.matchAll(WHOLE)) {
    if (match.index >= length) break
    const end = match.index + match[0].length
    if (end > length) return end
  }
  const code = text.charCodeAt(length - 1)
  return code >= 0xd800 && code <= 0xdbff ? length + 1 : length
}

/** 下一步应写到的位置。 */
export function nextPosition(position, total, elapsedMs) {
  const rate = Math.max(MIN_RATE, (total - position) / CATCH_UP_SECONDS)
  return Math.min(total, position + rate * elapsedMs / 1000)
}

export function isJustArrived(message, now = Date.now()) {
  return Boolean(message?.arrivedAt && now - message.arrivedAt < JUST_ARRIVED_MS)
}

/**
 * 把一段段到达的机器人正文平滑写出来。历史消息和减少动态效果时直接显示全文。
 *
 * @param text      到目前为止的全文（getter）
 * @param live      后面还会有更新（getter）
 * @param fromStart 从头写出；为 false 时已有部分直接显示，只写后面新增的
 * @returns { shown, writing } shown 为当前应显示的部分，writing 表示还没写完
 */
export function useStreamedText({ text, live, fromStart, reducedMotion }) {
  const active = live() || fromStart
  let position = fromStart ? 0 : text().length
  const shown = ref(active && !reducedMotion.value ? text().slice(0, visibleLength(text(), Math.floor(position))) : text())
  const writing = ref(shown.value.length < text().length)
  let streaming = active
  let timer
  let last = 0

  function step() {
    timer = undefined
    const full = text()
    const now = Date.now()
    position = nextPosition(position, full.length, now - last)
    last = now
    shown.value = full.slice(0, visibleLength(full, Math.floor(position)))
    writing.value = shown.value.length < full.length
    if (position < full.length) timer = setTimeout(step, STEP_MS)
    else if (!live()) streaming = false
  }

  watch([text, live, reducedMotion], ([full, isLive, reduced]) => {
    if (isLive) streaming = true
    if (!streaming || reduced || !full.startsWith(shown.value)) {
      // 正文被编辑或重写时不逐字回放。
      clearTimeout(timer)
      timer = undefined
      position = full.length
      shown.value = full
      writing.value = false
      if (!isLive) streaming = false
      return
    }
    writing.value = shown.value.length < full.length
    if (timer === undefined) {
      last = Date.now()
      timer = setTimeout(step, STEP_MS)
    }
  }, { immediate: true, flush: 'sync' })

  onScopeDispose(() => clearTimeout(timer))
  return { shown, writing }
}
