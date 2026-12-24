import { defineStore } from 'pinia'
import { fetchNotifyUnread, fetchNotifyList, readNotify, readAllNotify } from '@/screen/entities/notify/api'

let sessionRevision = 0
let unreadRequest = 0
let arrivalsDuringLoad = null
const seenPushes = new Set()

/**
 * 站内通知状态（门户铃铛）：用户数据被他人修改的定向提醒。
 * 未读角标独立于 IM 私信未读（im store 的 unreadTotal）；实时推送经 im store 的
 * handleSocketEnvelope 转发 type='notify' 到本 store 的 handleIncoming。
 */
export const useNotifyStore = defineStore('notify', {
  state: () => ({
    unreadCount: 0,
    unreadLoaded: false,
    items: [],
    pageNum: 0,
    hasMore: false,
    loading: false,
    listError: '',
    /** 是否已拉取过首页：未拉取时 WS 推送只加角标不插列表，避免混入无上下文数据 */
    loaded: false
  }),
  actions: {
    async loadUnread() {
      const revision = sessionRevision
      const request = ++unreadRequest
      const result = await fetchNotifyUnread()
      if (revision !== sessionRevision || request !== unreadRequest) return this.unreadCount
      this.unreadCount = Number(result?.total || 0)
      this.unreadLoaded = true
      return this.unreadCount
    },
    async loadList(reset = true) {
      if (this.loading) return this.items
      const revision = sessionRevision
      const pageNum = reset ? 1 : this.pageNum + 1
      this.loading = true
      this.listError = ''
      arrivalsDuringLoad = new Map()
      try {
        const result = await fetchNotifyList({ pageNum, pageSize: 20 })
        if (revision !== sessionRevision) return []
        this.pageNum = Number(result?.pageNum || pageNum)
        this.hasMore = Boolean(result?.hasMore)
        const records = (result?.records || []).map((item) => ({ ...item, read: Boolean(item.read) }))
        const items = new Map((reset ? [...arrivalsDuringLoad.values()].reverse() : this.items)
          .map((item) => [String(item.id), item]))
        for (const item of records) {
          const id = String(item.id)
          if (!items.has(id)) items.set(id, item)
        }
        this.items = [...items.values()]
        this.loaded = true
        return this.items
      } catch (error) {
        if (revision === sessionRevision) {
          this.listError = navigator.onLine
            ? '暂时无法同步通知'
            : '当前离线，联网后可重试'
        }
        throw error
      } finally {
        if (revision === sessionRevision) {
          arrivalsDuringLoad = null
          this.loading = false
        }
      }
    },
    async markRead(id) {
      const target = this.items.find((item) => String(item.id) === String(id))
      if (target?.read) return true
      const revision = sessionRevision
      await readNotify(id)
      if (revision !== sessionRevision) return false
      const current = this.items.find((item) => String(item.id) === String(id))
      if (current && !current.read) {
        unreadRequest += 1
        current.read = true
        this.unreadCount = Math.max(0, this.unreadCount - 1)
      }
      return true
    },
    async markAllRead() {
      const revision = sessionRevision
      const unreadCount = this.unreadCount
      const marked = new Set(this.items.map((item) => String(item.id)))
      await readAllNotify()
      if (revision !== sessionRevision) return
      unreadRequest += 1
      this.items.forEach((item) => {
        if (marked.has(String(item.id))) item.read = true
      })
      this.unreadCount = Math.max(0, this.unreadCount - unreadCount)
      this.loadUnread().catch(() => {})
    },
    /** WS 实时通知到达：角标 +1；面板列表已加载过则置顶插入 */
    handleIncoming(view) {
      if (!view) return
      const id = String(view.id)
      if (seenPushes.has(id) || this.items.some((item) => String(item.id) === id)) return
      seenPushes.add(id)
      const item = { ...view, read: Boolean(view.read) }
      if (!item.read) this.unreadCount += 1
      arrivalsDuringLoad?.set(id, item)
      if (this.loaded) this.items.unshift(item)
    },
    resetState() {
      sessionRevision += 1
      unreadRequest += 1
      arrivalsDuringLoad = null
      seenPushes.clear()
      this.$reset()
    }
  }
})
