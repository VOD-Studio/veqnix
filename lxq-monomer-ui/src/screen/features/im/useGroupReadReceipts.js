import { computed, ref, shallowReactive, watch } from 'vue'
import { fetchImGroupReadSummaries, fetchImGroupReaders } from '@/screen/entities/im/api'

const BATCH_SIZE = 50
const REFRESH_DELAY = 180

export function useGroupReadReceipts(groupId, messages, accountId, readVersion, connectionState) {
  const summaries = shallowReactive(new Map())
  let refreshedVersion
  let refreshedConnection
  const selectedId = ref(null)
  const readers = ref([])
  const readersLoading = ref(false)
  const readersError = ref(false)
  const readersRetry = ref(0)
  const messageIds = computed(() => {
    if (!groupId() || accountId() == null) return ''
    return messages().filter((message) => message.msgId && !message.pending && !message.failed
      && String(message.senderId) === String(accountId()) && ![4, 8].includes(Number(message.msgType)))
      .map((message) => message.msgId).join(',')
  })

  watch([groupId, accountId], () => {
    summaries.clear()
    selectedId.value = null
  })

  watch([groupId, messageIds, readVersion, connectionState], ([id, keys, version, connection], _, onCleanup) => {
    if (!id || !keys) {
      summaries.clear()
      selectedId.value = null
      return
    }
    const ids = keys.split(',')
    // 单纯翻页只补查新进入窗口的消息。重连和已读事件仍刷新整个可见窗口。
    const visible = new Set(ids)
    for (const key of summaries.keys()) if (!visible.has(key)) summaries.delete(key)
    const missing = version === refreshedVersion && connection === refreshedConnection
      ? ids.filter(key => !summaries.has(key)) : ids
    if (selectedId.value && !visible.has(String(selectedId.value))) selectedId.value = null
    if (!missing.length) return
    const controller = new AbortController()
    const timer = setTimeout(async () => {
      const next = new Map()
      try {
        for (let offset = 0; offset < missing.length && !controller.signal.aborted; offset += BATCH_SIZE) {
          const batch = await fetchImGroupReadSummaries(id, missing.slice(offset, offset + BATCH_SIZE), controller.signal)
          batch.forEach((summary) => next.set(String(summary.msgId), summary))
        }
        if (controller.signal.aborted) return
        for (const key of missing) {
          const summary = next.get(key)
          const previous = summaries.get(key)
          if (!summary) summaries.delete(key)
          else if (previous?.readCount !== summary.readCount || previous?.recipientCount !== summary.recipientCount) {
            summaries.set(key, summary)
          }
        }
        refreshedVersion = version
        refreshedConnection = connection
      } catch { /* Keep the last successful counts through a transient network failure. */ }
    }, REFRESH_DELAY)
    onCleanup(() => {
      clearTimeout(timer)
      controller.abort()
    })
  }, { immediate: true })

  watch([groupId, selectedId, readVersion, connectionState, readersRetry],
    async ([id, messageId], previous, onCleanup) => {
      if (messageId !== previous[1] || id !== previous[0]) readers.value = []
      readersError.value = false
      readersLoading.value = Boolean(id && messageId)
      if (!readersLoading.value) return
      const controller = new AbortController()
      onCleanup(() => controller.abort())
      try {
        const result = await fetchImGroupReaders(id, messageId, controller.signal)
        if (!controller.signal.aborted) readers.value = result
      } catch {
        if (!controller.signal.aborted) readersError.value = true
      } finally {
        if (!controller.signal.aborted) readersLoading.value = false
      }
    })

  return { summaries, selectedId, readers, readersLoading, readersError, retryReaders: () => { readersRetry.value += 1 } }
}
