import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import { ackReleaseNote, fetchReleaseNotes } from '@/screen/entities/release/api'

export const useReleaseStore = defineStore('release', () => {
  const notes = ref([])
  const currentVersion = ref('')
  const latestVersion = ref('')
  const loading = ref(false)
  const loaded = ref(false)
  const error = ref('')
  const unreadCount = computed(() => notes.value.filter((note) => !note.read).length)
  const latestUnread = computed(() => notes.value.find((note) => note.read === false))
  const pendingAcks = new Map()
  let pendingLoad

  function load({ force = false } = {}) {
    if (pendingLoad) return pendingLoad.promise
    if (loaded.value && !force) return Promise.resolve()

    // 正在读取时，确认过的记录不能被较早的服务器快照改回未读。
    const reads = new Set([...pendingAcks.values()].flat())
    const request = { reads, promise: null }
    pendingLoad = request
    loading.value = true
    error.value = ''
    request.promise = fetchReleaseNotes().then((payload) => {
      if (pendingLoad !== request) return
      notes.value = (payload?.notes || []).map((note) => reads.has(note.version) ? { ...note, read: true } : note)
      currentVersion.value = payload?.currentVersion || ''
      latestVersion.value = payload?.latestVersion || ''
      loaded.value = true
    }).catch((failure) => {
      if (pendingLoad === request) error.value = failure.message || '更新日志暂时无法加载'
    }).finally(() => {
      if (pendingLoad !== request) return
      pendingLoad = undefined
      loading.value = false
    })
    return request.promise
  }

  async function ack(version) {
    const index = notes.value.findIndex((note) => note.version === version)
    if (index < 0 || pendingAcks.has(version)) return

    const versions = notes.value.slice(index).map((note) => note.version)
    for (const acknowledged of versions) pendingLoad?.reads.add(acknowledged)
    notes.value = notes.value.map((note, position) => position >= index ? { ...note, read: true } : note)
    pendingAcks.set(version, versions)
    try {
      await ackReleaseNote(version)
    } catch (failure) {
      if (pendingAcks.get(version) === versions) console.warn('更新公告已读状态暂未同步', failure.message)
    } finally {
      if (pendingAcks.get(version) === versions) pendingAcks.delete(version)
    }
  }

  function reset() {
    pendingLoad = undefined
    pendingAcks.clear()
    notes.value = []
    currentVersion.value = ''
    latestVersion.value = ''
    loading.value = false
    loaded.value = false
    error.value = ''
  }

  return { notes, currentVersion, latestVersion, unreadCount, latestUnread, loading, loaded, error, load, ack, reset }
})
