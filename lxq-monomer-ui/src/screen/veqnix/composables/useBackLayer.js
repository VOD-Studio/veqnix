import { inject, onBeforeUnmount, reactive, toValue, watch } from 'vue'
import { onBeforeRouteLeave } from 'vue-router'

export const BACK_STACK_KEY = Symbol('vx-back-stack')
export const LEAVE_GUARD_KEY = Symbol('vx-leave-guard')

let nextLayerId = 0

/**
 * 壳层统一返回键与浮层栈（LIFO）。
 * 所有弹层（VxSheet、灯箱、表情/附件面板、搜索覆盖层、步骤回退等）通过 useBackLayer 注册，
 * 按原生返回键或 Escape 时严格按后进先出只关闭最上层。
 */
export function createBackStack() {
  const stack = []

  function register(close) {
    const id = ++nextLayerId
    stack.push({ id, close })
    return () => {
      const idx = stack.findIndex((item) => item.id === id)
      if (idx >= 0) stack.splice(idx, 1)
    }
  }

  function hasLayers() {
    return stack.length > 0
  }

  function handleTop() {
    if (!stack.length) return false
    const top = stack[stack.length - 1]
    try {
      top.close()
    } catch { /* ignore layer close error */ }
    return true
  }

  return { register, hasLayers, handleTop }
}

/**
 * 壳层统一的离开确认控制器，供 useLeaveGuard 弹窗确认。
 */
export function createLeaveConfirmController() {
  const state = reactive({
    open: false,
    title: '放弃当前编辑？',
    desc: '离开后未保存的内容将会丢失。',
    confirmLabel: '放弃并离开',
    cancelLabel: '继续编辑'
  })
  let pendingResolve = null

  function ask(options = {}) {
    if (pendingResolve) {
      pendingResolve(false)
      pendingResolve = null
    }
    state.title = options.title || '放弃当前编辑？'
    state.desc = options.desc || '离开后未保存的内容将会丢失。'
    state.confirmLabel = options.confirmLabel || '放弃并离开'
    state.cancelLabel = options.cancelLabel || '继续编辑'
    state.open = true
    return new Promise((resolve) => {
      pendingResolve = resolve
    })
  }

  function resolve(allow) {
    state.open = false
    const fn = pendingResolve
    pendingResolve = null
    fn?.(Boolean(allow))
  }

  return { state, ask, resolve }
}

/**
 * 注册一个返回键浮层。当 active 为真时入栈，为假或组件卸载时出栈。
 * @param {import('vue').MaybeRefOrGetter<boolean>} active
 * @param {() => void} onClose
 */
export function useBackLayer(active, onClose, explicitStack = null) {
  const stack = explicitStack || inject(BACK_STACK_KEY, null)
  let unregister = null

  const sync = (isOpen) => {
    if (isOpen) {
      if (!unregister && stack) unregister = stack.register(onClose)
    } else if (unregister) {
      unregister()
      unregister = null
    }
  }

  watch(() => Boolean(toValue(active)), sync, { immediate: true, flush: 'sync' })

  onBeforeUnmount(() => {
    unregister?.()
    unregister = null
  })
}

/**
 * 路由离开守卫：当 shouldBlock() 返回 true 时，弹出壳层 VxSheet 确认；
 * 用户确认后执行 onConfirm 回调并放行，否则留在当前页面。
 */
export function useLeaveGuard(shouldBlock, options = {}) {
  const controller = inject(LEAVE_GUARD_KEY, null)

  onBeforeRouteLeave(async () => {
    if (!shouldBlock || !shouldBlock()) return true
    if (!controller) return true
    const ok = await controller.ask(options)
    if (ok) options.onConfirm?.()
    return ok
  })
}
