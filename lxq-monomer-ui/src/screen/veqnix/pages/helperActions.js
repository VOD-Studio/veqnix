const known = new Set(['PENDING', 'EXECUTING', 'EXECUTED', 'FAILED', 'EXPIRED', 'CANCELLED'])

/** 仅处理服务端返回的同一操作，未核实的响应不能解锁确认按钮。 */
export function applyHelperAction(message, action) {
  const previous = message.action
  if (!action?.actionToken || (previous && previous.actionToken !== action.actionToken)) return false
  if (previous?.sessionId != null && action.sessionId != null && String(previous.sessionId) !== String(action.sessionId)) return false
  const status = String(action.status || '').toUpperCase()
  const raw = action.changes ?? previous?.changes
  const changes = Array.isArray(raw) && raw.every(change => change?.field) ? raw : []
  message.action = { ...previous, ...action, changes, status }
  message.actionUncertain = !known.has(status) || (status === 'PENDING' && !changes.length)
  message.actionError = message.actionUncertain ? '操作状态或预览不完整，请查询最新状态。' : ''
  return !message.actionUncertain
}

/** 请求超时、返回无效等情况下只回查，不自动重发确认或取消请求。 */
export async function syncHelperAction(message, read, submit) {
  const action = message.action
  if (!action?.actionToken || message.actionBusy) return
  if (submit && (message.actionUncertain || action.status !== 'PENDING')) return
  message.actionBusy = true
  message.actionError = ''
  let expected = action
  try {
    let pendingError = ''
    if (submit) {
      try {
        const response = await submit(action.actionToken)
        if (message.action !== expected) return
        if (applyHelperAction(message, response)) {
          if (message.action.status === 'PENDING') message.actionError = '服务端仍在等待确认，请核对后继续。'
          return
        }
        expected = message.action
      } catch (error) {
        if (message.action !== expected) return
        pendingError = error?.message || '请求未完成，请核对后重试。'
      }
    }
    const latest = await read(action.actionToken)
    // 文字确认的流式回执可能先一步到达，迟到的 PENDING 响应不能让按钮重新可点。
    if (message.action !== expected) return
    if (!applyHelperAction(message, latest)) {
      message.actionUncertain = true
      message.actionError = '操作状态或预览不完整，请查询最新状态。'
      return
    }
    if (message.action.status === 'PENDING') message.actionError = pendingError
  } catch {
    if (message.action !== expected) return
    message.actionUncertain = true
    message.actionError = '暂时无法核实操作结果，请先查询状态。'
  } finally {
    message.actionBusy = false
  }
}
