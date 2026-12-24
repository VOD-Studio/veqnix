import { ref } from 'vue'

// 快速切换或折叠记录后，旧请求不应覆盖当前回放。
export function useGameReplay(fetchMoves) {
  const expanded = ref(null)
  const moves = ref([])
  const loadingMoves = ref(false)
  const failed = ref(false)
  let request = 0

  async function load(roomId) {
    const token = ++request
    expanded.value = roomId
    loadingMoves.value = true
    failed.value = false
    moves.value = []
    try {
      const result = await fetchMoves(roomId)
      if (request === token) moves.value = [...(result || [])].sort((a, b) => a.moveNo - b.moveNo)
    } catch {
      if (request === token) failed.value = true
    } finally {
      if (request === token) loadingMoves.value = false
    }
  }

  function toggle(roomId) {
    if (expanded.value !== roomId) return load(roomId)
    request++
    expanded.value = null
  }

  return { expanded, moves, loadingMoves, failed, load, toggle }
}
