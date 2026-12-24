// IM 置顶小窗（Document Picture-in-Picture，Edge/Chrome 116+）：
// 把聊天工作区整体搬进操作系统级置顶小窗——浏览器最小化、切到别的网站/应用都不受影响，
// 可以继续收发消息。生命周期绑定原标签页：关掉标签页或整页导航时小窗随之关闭。
// 本模块只管窗口与样式搬运，不依赖 store；chatForeground 经 isChatPipActive 感知前台状态。
const state = { win: null, observer: null, stopForward: null }
const listeners = new Set()

export function isChatPipActive() {
  return state.win != null && !state.win.closed
}

/** 当前承载聊天渲染的窗口：置顶小窗开着时是小窗（其 document/rAF 始终活着），否则是主窗口。
 * 滚动调度等渲染逻辑必须用它——主文档隐藏时主窗口 rAF 停摆，会把小窗内的滚动一起卡死。 */
export function chatRenderWindow() {
  return isChatPipActive() ? state.win : window
}

export function chatPipSupported() {
  return typeof window !== 'undefined' && 'documentPictureInPicture' in window
}

/** 小窗开/关时回调（visibilitychange 的同伴事件，通知/已读等前台判断依赖它）。 */
export function onChatPipChange(listener) {
  listeners.add(listener)
  return () => listeners.delete(listener)
}

function publish() {
  for (const listener of listeners) {
    try { listener() } catch { /* 单个监听方异常不波及其他 */ }
  }
}

function adoptSheet(target, sheet) {
  try {
    const style = target.createElement('style')
    style.textContent = Array.from(sheet.cssRules, (rule) => rule.cssText).join('')
    target.head.appendChild(style)
  } catch {
    // 跨域样式表读不到 cssRules，回退为链接引用（同源加载一次走缓存）
    if (sheet.href) {
      const link = target.createElement('link')
      link.rel = 'stylesheet'
      link.href = sheet.href
      target.head.appendChild(link)
    }
  }
}

const themeAttributes = ['class', 'data-portal-theme', 'data-appearance', 'data-resolved-appearance']

function syncTheme(target) {
  for (const name of themeAttributes) {
    const value = document.documentElement.getAttribute(name)
    if (value === null) target.documentElement.removeAttribute(name)
    else target.documentElement.setAttribute(name, value)
  }
}

function observeLateStyles(win) {
  // 懒加载组件（如 CompactChatPanel）的 CSS 在小窗打开之后才注入主文档 head，需同步搬运
  const observer = new MutationObserver((records) => {
    const head = win.document?.head
    if (!head) return
    for (const record of records) {
      if (record.type === 'attributes') {
        syncTheme(win.document)
        continue
      }
      for (const node of record.addedNodes) {
        if (node.tagName === 'STYLE') {
          const style = head.ownerDocument.createElement('style')
          style.textContent = node.textContent
          head.appendChild(style)
        } else if (node.tagName === 'LINK' && node.rel === 'stylesheet') {
          const link = head.ownerDocument.createElement('link')
          link.rel = 'stylesheet'
          link.href = node.href
          head.appendChild(link)
        }
      }
    }
  })
  observer.observe(document.head, { childList: true })
  observer.observe(document.documentElement, { attributeFilter: themeAttributes })
  return () => observer.disconnect()
}

function adoptDocument(win) {
  const target = win.document
  target.title = '即时协作'
  syncTheme(target)
  const reset = target.createElement('style')
  reset.textContent = 'html,body{margin:0;padding:0;overflow:hidden;}'
  target.head.appendChild(reset)
  for (const sheet of document.styleSheets) adoptSheet(target, sheet)
}

/** 小窗文档的关键事件转发到主文档：浮层（消息菜单/灯箱/表情面板/资料卡）的
 * Esc 与"点外部关闭"监听都绑在主 document 上，不转发的话小窗里的浮层关不掉。
 * 转发为合成事件（目标=主文档 document），监听方按"目标不在浮层内"判定为外部点击。 */
function forwardDocumentEvents(win) {
  const stops = []
  for (const type of ['pointerdown', 'click', 'keydown']) {
    const handler = (event) => {
      if (event.defaultPrevented) return
      const modifiers = {
        bubbles: true, cancelable: true,
        altKey: event.altKey, ctrlKey: event.ctrlKey, metaKey: event.metaKey, shiftKey: event.shiftKey
      }
      let relay
      if (type === 'keydown') {
        relay = new KeyboardEvent('keydown', { ...modifiers, key: event.key, code: event.code })
      } else if (type === 'pointerdown') {
        relay = new PointerEvent('pointerdown', { ...modifiers, button: event.button, clientX: event.clientX, clientY: event.clientY })
      } else {
        relay = new MouseEvent('click', { ...modifiers, button: event.button, clientX: event.clientX, clientY: event.clientY })
      }
      document.dispatchEvent(relay)
    }
    win.document.addEventListener(type, handler, true)
    stops.push(() => win.document.removeEventListener(type, handler, true))
  }
  return () => stops.forEach((stop) => stop())
}

/**
 * 打开置顶小窗（须由用户手势触发）。已开着时聚焦现有窗口。
 * 返回 PiP 窗口的 window，调用方负责把内容 Teleport 进 win.document.body。
 */
export async function openChatPip(options = {}) {
  if (!chatPipSupported()) throw new Error('当前浏览器不支持置顶小窗（需 Edge/Chrome 116+）')
  if (isChatPipActive()) {
    state.win.focus()
    return state.win
  }
  const win = await window.documentPictureInPicture.requestWindow({
    width: options.width ?? 340,
    height: options.height ?? 628,
  })
  adoptDocument(win)
  state.win = win
  state.observer = observeLateStyles(win)
  state.stopForward = forwardDocumentEvents(win)
  win.addEventListener('pagehide', () => {
    if (state.win !== win) return
    state.win = null
    state.observer?.()
    state.observer = null
    state.stopForward?.()
    state.stopForward = null
    publish()
  })
  publish()
  return win
}

/** 关闭置顶小窗（幂等）。原生右上角关闭走同一条 pagehide 清理路径。 */
export function closeChatPip() {
  if (!isChatPipActive()) return
  state.win.close()
}
