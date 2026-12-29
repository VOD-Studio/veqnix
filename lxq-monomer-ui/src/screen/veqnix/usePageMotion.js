import { ref, watch } from 'vue'

// 同一轮路由更新只计算一次，避免组件和标签索引先后变化导致方向反转。
export function usePageMotion(view, tab) {
  const name = ref('')
  let position = history.state?.position
  watch([view, tab], ([key, next], [old, prev]) => {
    const back = history.state?.position < position
    position = history.state?.position
    if (key === old || window.matchMedia?.('(prefers-reduced-motion: reduce)')?.matches) {
      name.value = ''
    } else if (prev >= 0 && next >= 0 && next !== prev) {
      name.value = next > prev ? 'vx-route-forward' : 'vx-route-back'
    } else {
      name.value = (prev < 0 && (next >= 0 || back)) ? 'vx-route-pop' : 'vx-route-push'
    }
  })
  return name
}
