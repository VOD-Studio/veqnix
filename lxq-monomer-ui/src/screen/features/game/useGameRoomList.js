import { onScopeDispose, ref } from 'vue'

export function gameListIssue(error) {
  const status = Number(error?.response?.status || error?.code)
  if (status === 401 || status === 403) return 'forbidden'
  return navigator.onLine ? 'failed' : 'offline'
}

export function useGameRoomList(fetchList) {
  const rows = ref([])
  const loading = ref(true)
  const issue = ref('')
  let generation = 0

  async function load() {
    const request = ++generation
    issue.value = ''
    if (!navigator.onLine) {
      issue.value = 'offline'
      loading.value = false
      return
    }
    loading.value = true
    try {
      const result = await fetchList()
      if (request === generation) rows.value = result || []
    } catch (error) {
      if (request !== generation) return
      issue.value = gameListIssue(error)
      if (issue.value === 'forbidden') rows.value = []
    } finally {
      if (request === generation) loading.value = false
    }
  }

  onScopeDispose(() => { generation++ })
  return { rows, loading, issue, load }
}
