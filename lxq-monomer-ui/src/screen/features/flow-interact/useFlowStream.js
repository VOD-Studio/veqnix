import { onUnmounted, ref } from 'vue'
import { flowEventsUrl } from '@/screen/entities/flow/api'

/**
 * 订阅流程 SSE 事件流（匿名白名单接口，用 EventSource）
 * 事件：node → {flowId, nodeKey, nodeName, status, detail, durationMs}
 *       flow → {flowId, flowStatus}
 *
 * 注意：必须在 setup 顶层调用（内部注册 onUnmounted），手动 connect() 开始订阅，
 * 组件卸载自动断开。
 */
export function useFlowStream({ onNode, onFlow }) {
  const connected = ref(false)
  let source = null

  function connect(flowId) {
    if (source || !flowId) return
    source = new EventSource(flowEventsUrl(flowId))
    source.addEventListener('node', (e) => {
      try { onNode?.(JSON.parse(e.data)) } catch { /* 忽略非 JSON 心跳 */ }
    })
    source.addEventListener('flow', (e) => {
      try { onFlow?.(JSON.parse(e.data)) } catch { /* 同上 */ }
    })
    source.onopen = () => { connected.value = true }
    source.onerror = () => { connected.value = false }
  }

  function close() {
    source?.close()
    source = null
    connected.value = false
  }

  onUnmounted(close)

  return { connected, connect, close }
}
