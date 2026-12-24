import { nextTick, onBeforeUnmount, onMounted, ref } from 'vue'

/**
 * 悬浮/长按详情弹层（牛马杀卡牌与技能介绍共用）。
 *
 * <p>交互约定：桌面鼠标悬停 120ms 弹出、移出即收；触屏长按 320ms 弹出（松手保留便于阅读），
 * 点击别处/滚动/缩放/Esc 收起。弹层定位锚定触发元素：默认在牌上方，空间不足自动翻到下方，
 * 水平方向夹在视口内并通过 CSS 变量 --pop-caret 让箭头始终指向触发元素。
 *
 * <p>用法：`const pop = useDetailPop()`，把 panelRef 绑到弹层根元素（ref="panelRef"），
 * 触发的元素上绑 onEnter/onLeave/onPress/onPressMove/onRelease 并把展示数据传给 onEnter。
 */
export function useDetailPop()
{
  /** 当前弹层：{ data, above, anchor }（data 由调用方定义：title/meta/text/badge…） */
  const detail = ref(null)

  /** 弹层根元素（模板 ref="panelRef"） */
  const panelRef = ref(null)

  const MARGIN = 10
  const HOVER_DELAY = 120
  const PRESS_DELAY = 320
  const MOVE_TOLERANCE = 8

  let openTimer = null
  let pressTimer = null
  let pressFrom = null
  let mouseMode = false

  function clearTimers()
  {
    if (openTimer)
    {
      window.clearTimeout(openTimer)
      openTimer = null
    }
    if (pressTimer)
    {
      window.clearTimeout(pressTimer)
      pressTimer = null
    }
  }

  function close()
  {
    clearTimers()
    pressFrom = null
    detail.value = null
  }

  async function open(target, data)
  {
    if (!target || data == null)
    {
      return
    }
    clearTimers()
    detail.value = { data, above: true, anchor: target.getBoundingClientRect() }
    await nextTick()
    place()
  }

  /** 定位：优先上方，空间不足翻下方；水平夹进视口并设置箭头偏移 */
  function place()
  {
    const panel = panelRef.value
    const current = detail.value
    if (!panel || !current)
    {
      return
    }
    const rect = current.anchor
    const width = panel.offsetWidth
    const height = panel.offsetHeight
    const centerX = rect.left + rect.width / 2
    const left = Math.min(Math.max(MARGIN, centerX - width / 2), window.innerWidth - width - MARGIN)
    const above = rect.top - height - 12 >= MARGIN
    let top = above ? rect.top - height - 12 : rect.bottom + 12
    if (top + height > window.innerHeight - MARGIN)
    {
      top = Math.max(MARGIN, window.innerHeight - height - MARGIN)
    }
    current.above = above
    panel.style.left = `${left}px`
    panel.style.top = `${top}px`
    panel.style.setProperty('--pop-caret', `${Math.min(Math.max(14, centerX - left), width - 14)}px`)
  }

  // ==================== 触发器事件 ====================

  /** 指针进入（仅鼠标；触屏走长按） */
  function onEnter(event, data)
  {
    if (event.pointerType && event.pointerType !== 'mouse')
    {
      return
    }
    mouseMode = true
    clearTimers()
    // currentTarget 仅在该事件派发期间有效，异步回调里会是 null（必须同步取出——2026-09-17 踩坑）
    const target = event.currentTarget
    openTimer = window.setTimeout(() => open(target, data), HOVER_DELAY)
  }

  /** 指针离开（鼠标）：立即收起 */
  function onLeave(event)
  {
    if (event && event.pointerType && event.pointerType !== 'mouse')
    {
      return
    }
    if (mouseMode)
    {
      close()
    }
  }

  /** 触屏按下：启动长按计时 */
  function onPress(event, data)
  {
    if (event.pointerType !== 'touch')
    {
      return
    }
    mouseMode = false
    pressFrom = { x: event.clientX, y: event.clientY }
    clearTimers()
    const target = event.currentTarget
    pressTimer = window.setTimeout(() => open(target, data), PRESS_DELAY)
  }

  /** 触屏滑动超过阈值：取消长按（让位给滚动） */
  function onPressMove(event)
  {
    if (!pressFrom)
    {
      return
    }
    if (Math.abs(event.clientX - pressFrom.x) > MOVE_TOLERANCE
      || Math.abs(event.clientY - pressFrom.y) > MOVE_TOLERANCE)
    {
      clearTimers()
      pressFrom = null
    }
  }

  /** 触屏松手：仅取消未触发的长按计时，不收起已弹出的说明（便于继续阅读） */
  function onRelease()
  {
    pressFrom = null
    if (pressTimer)
    {
      window.clearTimeout(pressTimer)
      pressTimer = null
    }
  }

  function onDocPointerDown(event)
  {
    const panel = panelRef.value
    if (panel && panel.contains(event.target))
    {
      return
    }
    close()
  }

  function onScrollOrResize()
  {
    if (detail.value)
    {
      close()
    }
  }

  function onKeydown(event)
  {
    if (event.key === 'Escape')
    {
      close()
    }
  }

  onMounted(() =>
  {
    document.addEventListener('pointerdown', onDocPointerDown, true)
    window.addEventListener('scroll', onScrollOrResize, true)
    window.addEventListener('resize', onScrollOrResize)
    document.addEventListener('keydown', onKeydown)
  })

  onBeforeUnmount(() =>
  {
    clearTimers()
    document.removeEventListener('pointerdown', onDocPointerDown, true)
    window.removeEventListener('scroll', onScrollOrResize, true)
    window.removeEventListener('resize', onScrollOrResize)
    document.removeEventListener('keydown', onKeydown)
  })

  return { detail, panelRef, close, onEnter, onLeave, onPress, onPressMove, onRelease }
}
