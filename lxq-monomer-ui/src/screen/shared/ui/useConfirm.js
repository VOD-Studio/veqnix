import { onScopeDispose, ref } from 'vue'

/**
 * 二次确认弹窗状态管理：const { confirmState, confirm, settle } = useConfirm()
 * await confirm({ title, message, danger, confirmText }) → Promise<boolean>
 * 模板中挂载：<AppConfirm :state="confirmState" @settle="settle" />
 */
export function useConfirm() {
  const confirmState = ref({ open: false, title: '', message: '', danger: false, loading: false, confirmText: '', resolve: null })

  function confirm(options = {}) {
    if (confirmState.value.open) return Promise.resolve(false)
    return new Promise((resolve) => {
      confirmState.value = {
        open: true,
        title: options.title || '请确认',
        message: options.message || '确定执行该操作吗？',
        danger: Boolean(options.danger),
        confirmText: options.confirmText || '',
        cancelText: options.cancelText || '',
        loading: false,
        resolve
      }
    })
  }

  function settle(ok) {
    if (!confirmState.value.open) return
    const resolve = confirmState.value.resolve
    confirmState.value.open = false
    confirmState.value.resolve = null
    resolve?.(ok)
  }

  onScopeDispose(() => settle(false))

  return { confirmState, confirm, settle }
}
