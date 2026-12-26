import { computed, onBeforeMount, onBeforeUnmount, ref } from 'vue'
import { useEventListener, useMediaQuery } from '@vueuse/core'
import { inApp } from '@/screen/shared/native'

// 浏览器自己处理安全区；App 的系统栏和 IME 已由原生容器扣除。
export function usePortalViewport() {
  const phone = useMediaQuery('(max-width: 767px)')
  const viewport = document.querySelector('meta[name="viewport"]')
  const initial = viewport?.content
  const ime = ref(false)
  const editing = ref(false)
  // 浮动播放器在 768–820px 仍使用紧凑模式，输入时也要避让。
  const compact = useMediaQuery('(max-width: 820px)')
  const keyboard = computed(() => ime.value || (compact.value && editing.value))
  const syncFocus = () => {
    editing.value = Boolean(document.activeElement?.matches(
      'textarea, input:not([type]), input:is([type=text],[type=password],[type=search],[type=email],[type=tel],[type=number],[type=url]), [contenteditable=true]'
    ))
  }
  useEventListener(document, 'focusin', syncFocus)
  // Android 浏览器可通过系统返回收起输入法而保持输入焦点。
  // 只在实际观察到视口缩小后才解除避让，忽略地址栏与缩放带来的微小高度变化。
  const visual = window.visualViewport
  if (visual && !inApp) {
    let width = window.innerWidth
    let baseline = visual.height * visual.scale
    let resizedForInput = false
    useEventListener(visual, 'resize', () => {
      const height = visual.height * visual.scale
      if (width !== window.innerWidth) {
        width = window.innerWidth
        baseline = height
        resizedForInput = false
      } else if (baseline - height > 96 && compact.value) {
        syncFocus()
        resizedForInput = editing.value
      } else {
        if (resizedForInput) editing.value = false
        resizedForInput = false
        baseline = height
      }
    })
  }
  useEventListener(document, 'focusout', () => { editing.value = false })
  useEventListener(window, 'yunmenhu:keyboard', event => {
    ime.value = Boolean(event.detail?.visible)
    if (!ime.value) editing.value = false
  })
  onBeforeMount(() => {
    if (viewport && !inApp) viewport.content = initial + ', viewport-fit=cover'
  })
  onBeforeUnmount(() => {
    if (viewport) viewport.content = initial
  })
  // App 已先交给输入法。仅在旧门户布局挂载时复用网页弹层 cancel/Escape 和焦点恢复逻辑。
  useEventListener(window, 'yunmenhu:back', event => {
    if (event.defaultPrevented) return
    if (inApp && !document.querySelector('.site-layout.screen-scope')) return
    const current = document.activeElement
    const dialog = current?.closest('dialog[open]') || document.querySelector('dialog[open]:not([data-contained])')
    if (dialog) {
      event.preventDefault()
      dialog.dispatchEvent(new Event('cancel', { cancelable: true }))
      return
    }
    // 旧牌桌中的聊天抽屉和邀请/建房窗口都属于当前页面浮层，先关闭浮层再考虑离开牌桌。
    const overlay = document.querySelector('.site-layout .opponent-picker__mask, .site-layout .lobby__focus-mask')
    if (overlay) {
      event.preventDefault()
      overlay.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true }))
      return
    }
    const drawer = document.querySelector('.site-layout .table-room__drawer')
    if (drawer) {
      event.preventDefault()
      drawer.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true }))
      return
    }
    // AI 助手有未发送内容时由页面自己的确认框接管返回。
    if (document.querySelector('.site-layout .assistant-page')) {
      const assistantBack = new CustomEvent('veqnix:assistant-back-confirm', { cancelable: true })
      if (!window.dispatchEvent(assistantBack)) {
        event.preventDefault()
        return
      }
    }
    const escape = new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true })
    const compact = document.querySelector('.site-layout .compact-chat-panel')
    const target = compact || current || document.body
    if (!target.dispatchEvent(escape) || compact) {
      event.preventDefault()
      return
    }
    const player = document.querySelector('.site-music-player')?.shadowRoot
    const layer = player?.querySelector('.kp[data-sheet] .sheet') || player?.querySelector('.kp[data-mode="open"] .stage')
    if (layer) {
      event.preventDefault()
      layer.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }))
      return
    }
    const back = document.querySelector('.site-layout .chat-page.is-chat-open .chat-window__back, .site-layout .chat-window__recovery')
    if (back && phone.value) {
      event.preventDefault()
      back.click()
      return
    }
    if (inApp) {
      const activeGame = document.querySelector('.site-layout .match-stage.is-running, .site-layout .match-stage.is-playing, .site-layout .nms-room .nms-room__plays')
      if (activeGame) {
        event.preventDefault()
        const game = activeGame.closest('[data-game]')?.dataset?.game || ''
        window.dispatchEvent(new CustomEvent('veqnix:game-back-confirm', { detail: { game } }))
      }
    }
  })
  return { keyboard }
}
