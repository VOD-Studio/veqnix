// 移动端禁止程序化聚焦输入框：软键盘只应在用户点击输入框时弹出。
// 进入页面/切换会话/回复完成等场景的自动聚焦，仅保留在精确指针设备（桌面）上。
export function focusIfDesktop(element) {
  if (element && window.matchMedia('(pointer: fine)').matches) {
    element.focus()
  }
}
