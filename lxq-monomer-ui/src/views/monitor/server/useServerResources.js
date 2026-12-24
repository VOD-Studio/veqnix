import { useDocumentVisibility } from '@vueuse/core'
import { computed, onActivated, onBeforeUnmount, onDeactivated, onMounted, reactive, ref, shallowRef, watch } from 'vue'
import request from '@/utils/request'

const retryDelay = 5000

export function useServerResources({ checkAccess = () => true, refreshDelay = 5000 } = {}) {
  const allowed = computed(checkAccess)
  const source = reactive({ status: allowed.value ? 'loading' : 'denied', value: null })
  const updatedAt = shallowRef(null)
  const loading = ref(false)
  const active = ref(false)
  const visibility = useDocumentVisibility()
  const canPoll = computed(() => active.value && allowed.value && visibility.value === 'visible')
  let timer
  let pending

  async function sample(controller) {
    try {
      const { data } = await request({
        url: '/system/monitor/server',
        method: 'get',
        signal: controller.signal,
        silentError: true,
        includeBusinessErrorCode: true
      })
      if (controller.signal.aborted) return false
      if (!data?.cpu || !data?.mem) throw new Error('接口未返回服务器资源统计')
      source.value = data
      source.status = 'ready'
      updatedAt.value = new Date()
      return true
    } catch (error) {
      if (controller.signal.aborted) return false
      if (error?.code === 403 || error?.response?.status === 403) {
        clearSample()
      } else {
        source.status = 'error'
      }
      return false
    } finally {
      if (!controller.signal.aborted) {
        pending = undefined
        loading.value = false
        if (canPoll.value && source.status !== 'denied') {
          timer = setTimeout(refresh, source.status === 'error' ? retryDelay : refreshDelay)
        }
      }
    }
  }

  function refresh(manual = false) {
    if (!canPoll.value) return Promise.resolve(false)
    if (manual) loading.value = true
    if (pending) return pending.result
    clearTimeout(timer)
    if (source.status === 'denied') source.status = 'loading'
    loading.value = manual || source.status === 'loading'
    const requestState = { controller: new AbortController() }
    pending = requestState
    requestState.result = sample(requestState.controller)
    return requestState.result
  }

  function stop() {
    clearTimeout(timer)
    pending?.controller.abort()
    pending = undefined
    loading.value = false
  }

  function clearSample() {
    source.value = null
    source.status = 'denied'
    updatedAt.value = null
  }

  watch(canPoll, (enabled) => {
    if (enabled) refresh()
    else stop()
  }, { flush: 'sync' })
  watch(allowed, (granted) => { if (!granted) clearSample() })

  const activate = () => { active.value = true }
  const deactivate = () => { active.value = false }
  onMounted(activate)
  onActivated(activate)
  onDeactivated(deactivate)
  onBeforeUnmount(deactivate)

  return { source, updatedAt, loading, refresh }
}
