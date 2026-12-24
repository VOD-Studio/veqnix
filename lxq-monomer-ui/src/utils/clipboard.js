export async function copyText(text) {
  try {
    if (navigator.clipboard?.writeText) {
      await navigator.clipboard.writeText(text)
      return true
    }
  } catch {
    // 剪贴板权限受限时继续尝试浏览器原生复制命令。
  }
  return copyTextWithSelection(text)
}

export function copyTextWithSelection(text) {
  const field = document.createElement('textarea')
  const focused = document.activeElement
  const selection = document.getSelection()
  const range = selection?.rangeCount ? selection.getRangeAt(0) : null
  field.value = text
  field.readOnly = true
  Object.assign(field.style, {
    position: 'fixed', top: '0', left: '0', opacity: '0', pointerEvents: 'none', fontSize: '16px'
  })
  // showModal() 打开时，外部节点不可聚焦，回退复制也要在当前弹窗内选中文本。
  const container = focused?.closest('dialog:modal') || document.body
  container.append(field)
  try {
    field.select()
    field.setSelectionRange(0, field.value.length)
    return document.execCommand('copy')
  } catch {
    return false
  } finally {
    field.remove()
    focused?.focus({ preventScroll: true })
    if (range) {
      selection.removeAllRanges()
      selection.addRange(range)
    }
  }
}
