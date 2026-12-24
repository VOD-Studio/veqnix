import { ref, watch } from 'vue'
import { useEventListener, useMediaQuery } from '@vueuse/core'

/** 桌面并排显示，窄屏和放大模式按需打开侧栏。 */
export function useTableRoom(scrollToLatest) {
  const compact = useMediaQuery('(max-width: 1050px), (max-height: 550px)')
  const expanded = ref(false)
  const chatOpen = ref(!compact.value)
  const unread = ref(0)
  let desktopChatOpen = true
  watch([expanded, compact], ([focus, small], [wasExpanded, wasCompact]) => {
    if (!wasExpanded && !wasCompact) desktopChatOpen = chatOpen.value
    chatOpen.value = !small && !focus && desktopChatOpen
  })
  watch(chatOpen, open => {
    if (open) {
      unread.value = 0
      scrollToLatest()
    }
  }, { flush: 'post' })
  useEventListener('keydown', event => {
    if (event.key !== 'Escape' || event.defaultPrevented) return
    if (chatOpen.value && (compact.value || expanded.value)) chatOpen.value = false
    else if (expanded.value) expanded.value = false
  })
  return { compact, expanded, chatOpen, unread }
}
