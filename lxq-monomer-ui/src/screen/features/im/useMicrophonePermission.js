import { appMicrophonePermission, inApp } from '@/screen/shared/native'
import { ref, watch } from 'vue'

const accessErrors = {
  SecurityError: '麦克风被浏览器拦截，请检查网站权限后重试',
  NotFoundError: '未检测到麦克风，请连接或启用麦克风后重试',
  NotReadableError: '麦克风无法读取，请检查系统权限或关闭正在使用麦克风的应用后重试',
  AbortError: '麦克风启动失败，请重试'
}

function unavailablePermission(view) {
  if (view?.isSecureContext === false) return 'insecure'
  if (typeof view?.MediaRecorder !== 'function' ||
    typeof view.navigator.mediaDevices?.getUserMedia !== 'function') return 'unsupported'
  return null
}

export function useMicrophonePermission(element, windowMode) {
  const microphonePermission = ref('checking')
  const microphoneBusy = ref(false)
  let permissionStatus = null

  const revision = ref(0)
  const refresh = () => { revision.value++ }
  watch([element, windowMode ?? (() => 'full'), revision], async ([surface, mode], _, onCleanup) => {
    if (!surface || mode === 'hidden') return
    const view = surface.ownerDocument.defaultView
    if (!view || view.closed) return
    const unavailable = unavailablePermission(view)
    microphonePermission.value = unavailable || 'checking'
    if (unavailable) return

    let active = true
    if (inApp) {
      const refresh = async () => {
        const state = await appMicrophonePermission().catch(() => null)
        if (active && !microphoneBusy.value) microphonePermission.value = state || 'prompt'
      }
      view.addEventListener('yunmenhu:resume', refresh)
      onCleanup(() => {
        active = false
        view.removeEventListener('yunmenhu:resume', refresh)
      })
      await refresh()
      return
    }
    let status
    const syncPermission = () => {
      if (status) microphonePermission.value = status.state
    }
    onCleanup(() => {
      active = false
      permissionStatus = null
      status?.removeEventListener('change', syncPermission)
      view.removeEventListener('focus', syncPermission)
    })
    try {
      status = await view.navigator.permissions?.query({ name: 'microphone' })
    } catch { /* 部分浏览器能够录音，但不支持查询麦克风权限。 */ }
    if (!active) return
    if (!status) {
      if (microphonePermission.value === 'checking') microphonePermission.value = 'prompt'
      return
    }
    permissionStatus = status
    status.addEventListener('change', syncPermission)
    view.addEventListener('focus', syncPermission)
    syncPermission()
  }, { flush: 'post' })

  async function acquireMicrophone(view, { permissionOnly = false } = {}) {
    const unavailable = unavailablePermission(view)
    if (unavailable === 'insecure') throw new Error('请通过 HTTPS 打开本站后使用麦克风')
    if (unavailable === 'unsupported') throw new Error('当前浏览器不支持录音，请更换支持录音的浏览器')

    microphoneBusy.value = true
    try {
      if (inApp) {
        const state = await appMicrophonePermission(true)
        if (state) {
          if (element.value?.ownerDocument.defaultView !== view || view.closed) return null
          microphonePermission.value = state
          // 系统已处理拒绝或弹出设置引导，勿再调用采集或叠加错误提示。
          if (permissionOnly || state !== 'granted') return null
        }
      }
      const stream = await view.navigator.mediaDevices.getUserMedia({ audio: true })
      if (element.value?.ownerDocument.defaultView === view) microphonePermission.value = 'granted'
      return stream
    } catch (error) {
      if (inApp && ['NotAllowedError', 'PermissionDeniedError', 'NotReadableError'].includes(error?.name)) {
        const state = await appMicrophonePermission().catch(() => null)
        if (state && state !== 'granted') {
          microphonePermission.value = state
          return null
        }
        if (state === 'granted' && error.name === 'NotReadableError') {
          throw new Error('麦克风暂时无法使用，请关闭占用麦克风的应用后重试')
        }
      }
      if (error?.name === 'NotAllowedError' || error?.name === 'PermissionDeniedError') {
        const sameView = element.value?.ownerDocument.defaultView === view
        const state = sameView ? permissionStatus?.state : undefined
        if (sameView) microphonePermission.value = state ?? 'denied'
        if (inApp) throw new Error('请在系统设置的「应用 → 云门户 → 权限」中允许使用麦克风，再试一次')
        throw new Error(state === 'granted'
          ? '请在系统设置中允许浏览器使用麦克风，然后重试'
          : '请在地址栏的网站权限中允许麦克风，然后重试')
      }
      throw new Error(accessErrors[error?.name] || '无法访问麦克风，请检查系统麦克风设置后重试')
    } finally {
      microphoneBusy.value = false
    }
  }

  return { microphonePermission, microphoneBusy, acquireMicrophone, refresh }
}
