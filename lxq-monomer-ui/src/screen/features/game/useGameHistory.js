import { onScopeDispose, ref } from 'vue'
import { gameListIssue } from './useGameRoomList'

export function useGameHistory(fetchPage) {
  const records = ref([])
  const loading = ref(true)
  const issue = ref('')
  const hasMore = ref(false)
  const total = ref(null)
  let nextPage = 1
  let pending = false
  let disposed = false

  async function loadNext() {
    if (pending) return
    issue.value = ''
    if (!navigator.onLine) {
      issue.value = 'offline'
      loading.value = false
      return
    }

    pending = true
    loading.value = true
    try {
      const result = await fetchPage(nextPage)
      if (disposed) return
      records.value.push(...(result?.records || []))
      hasMore.value = Boolean(result?.hasMore ?? result?.hasNext)
      if (result?.total != null) total.value = Number(result.total)
      nextPage++
    } catch (error) {
      if (disposed) return
      issue.value = gameListIssue(error)
      if (issue.value === 'forbidden') {
        records.value = []
        total.value = null
        hasMore.value = false
      }
    } finally {
      pending = false
      if (!disposed) loading.value = false
    }
  }

  onScopeDispose(() => { disposed = true })
  return { records, loading, issue, hasMore, total, loadNext }
}
