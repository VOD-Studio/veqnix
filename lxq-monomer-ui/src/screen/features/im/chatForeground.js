import { isChatPipActive, onChatPipChange } from './chatPip.js'

export function isChatForeground() {
  // 置顶小窗开着即视为前台：PiP 恒置顶不可最小化，原标签页隐藏时聊天依然可见可操作
  if (isChatPipActive()) return true
  return document.visibilityState === 'visible'
}

export function watchChatVisibility(listener) {
  document.addEventListener('visibilitychange', listener)
  const stopPip = onChatPipChange(listener)
  return () => {
    document.removeEventListener('visibilitychange', listener)
    stopPip()
  }
}
