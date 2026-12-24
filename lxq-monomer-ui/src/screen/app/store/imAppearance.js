import { defineStore } from 'pinia'
import { fetchImAppearance, fetchImAppearances, fetchImTitles, saveImAppearance } from '@/screen/entities/im/api'
import { isKnownBubbleTheme, isKnownTitle, MAX_EQUIPPED_TITLES } from '@/screen/entities/im/appearance'
import { isKnownAvatarFrame } from '@/screen/features/im/pendantStyles'
import { useAuthStore } from './auth'

const MAX_BATCH_USERS = 50
const PEER_TTL = 15_000
const CATALOG_TTL = 60_000
const DEFAULT_PUBLIC = Object.freeze({ avatarFrameId: '', bubbleThemeId: '', titles: Object.freeze([]) })
const DEFAULT_MINE = Object.freeze({ ...DEFAULT_PUBLIC, titleCodes: Object.freeze([]), revision: 0 })

// 请求队列绑定 store 实例。换账号后，旧请求即使返回也无法写入新状态。
const requests = new WeakMap()

function runtimeFor(store) {
  if (!requests.has(store)) {
    requests.set(store, { queued: null, activeBatches: 0, peers: new Map(), mine: null, catalog: null })
  }
  return requests.get(store)
}

function normalizeAppearance(value) {
  if (!value) return DEFAULT_PUBLIC
  return {
    avatarFrameId: isKnownAvatarFrame(value.avatarFrameId) ? value.avatarFrameId || '' : '',
    bubbleThemeId: isKnownBubbleTheme(value.bubbleThemeId) ? value.bubbleThemeId : '',
    titles: (Array.isArray(value.titles) ? value.titles : []).filter(isKnownTitle).slice(0, MAX_EQUIPPED_TITLES)
  }
}

function normalizeMine(value) {
  const appearance = normalizeAppearance(value)
  return { ...appearance, titleCodes: appearance.titles.map(({ titleCode }) => titleCode), revision: value?.revision ?? 0 }
}

async function flushPeers(store, runtime) {
  const queued = runtime.queued
  runtime.queued = null
  store.batchTimer = null
  runtime.activeBatches++
  store.loadingPeers = true
  const entries = [...queued.entries]

  try {
    const chunks = []
    for (let start = 0; start < entries.length; start += MAX_BATCH_USERS) {
      chunks.push(entries.slice(start, start + MAX_BATCH_USERS))
    }
    await Promise.all(chunks.map(async (chunk) => {
      try {
        const result = await fetchImAppearances(chunk.map(([id]) => id))
        if (requests.get(store) !== runtime) return
        const loadedAt = Date.now()
        for (const [id, sequence] of chunk) {
          if (runtime.peers.get(id) !== sequence) continue
          store.peers[id] = normalizeAppearance(result?.[id])
          store.peersAt[id] = loadedAt
        }
      } catch {
        // 外观读取失败时保留已缓存的样式，聊天本身继续工作。
      } finally {
        for (const [id, sequence] of chunk) {
          if (runtime.peers.get(id) === sequence) runtime.peers.delete(id)
        }
      }
    }))
  } finally {
    runtime.activeBatches--
    if (requests.get(store) === runtime) store.loadingPeers = runtime.activeBatches > 0
    queued.finish()
  }
}

export const useImAppearanceStore = defineStore('imAppearance', {
  state: () => ({
    catalog: [],
    catalogAt: 0,
    mine: null,
    mineAt: 0,
    peers: {},
    peersAt: {},
    loadingPeers: false,
    batchTimer: null,
    requestSeq: 0,
    titlesRevision: 0
  }),

  getters: {
    mineOrDefault: (state) => state.mine ?? DEFAULT_MINE,
    appearanceFor: (state) => (userId) => {
      const id = String(userId ?? '')
      if (id && id === String(useAuthStore().userInfo?.userId)) return state.mine ?? DEFAULT_MINE
      return state.peers[id] ?? DEFAULT_PUBLIC
    }
  },

  actions: {
    handleChange({ userId, catalog } = {}, selfId, visibleUserIds = []) {
      const runtime = runtimeFor(this)
      const pending = runtime.peers
      if (userId != null) {
        const id = String(userId)
        if (id === String(selfId)) {
          this.titlesRevision++
          this.loadMine(true).catch(() => {})
        }
        if (Object.hasOwn(this.peers, id) || pending.has(id)) this.loadPeers([id], true)
        return
      }
      if (catalog !== true) return
      this.catalogAt = 0
      runtime.catalog = null
      this.titlesRevision++
      if (this.mine || runtime.mine) this.loadMine(true).catch(() => {})
      // 刷新正在显示的人，其他人在下一次显示时重新取值。
      this.peersAt = {}
      const visiblePeers = visibleUserIds.map(String).filter((id) => id !== String(selfId)
        && (Object.hasOwn(this.peers, id) || pending.has(id)))
      this.loadPeers([...visiblePeers, ...pending.keys()], true)
    },

    refreshAfterReconnect() {
      this.catalogAt = 0
      runtimeFor(this).catalog = null
      this.titlesRevision++
      this.loadMine(true).catch(() => {})
      this.loadPeers([...Object.keys(this.peers), ...runtimeFor(this).peers.keys()], true)
    },

    async loadCatalog(force = false) {
      const runtime = runtimeFor(this)
      if (!force && Date.now() - this.catalogAt < CATALOG_TTL) return this.catalog
      if (runtime.catalog && !force) return runtime.catalog
      const pending = fetchImTitles().then((result) => (Array.isArray(result) ? result : []).filter(isKnownTitle))
      runtime.catalog = pending
      try {
        const catalog = await pending
        if (requests.get(this) === runtime && runtime.catalog === pending) {
          this.catalog = catalog
          this.catalogAt = Date.now()
        }
        return catalog
      } finally {
        if (runtime.catalog === pending) runtime.catalog = null
      }
    },

    async loadMine(force = false) {
      const runtime = runtimeFor(this)
      if (!force && this.mine && Date.now() - this.mineAt < PEER_TTL) return this.mine
      if (runtime.mine && !force) return runtime.mine
      const pending = fetchImAppearance().then(normalizeMine)
      runtime.mine = pending
      try {
        const appearance = await pending
        if (this.mine && appearance.revision < this.mine.revision) return this.mine
        if (requests.get(this) === runtime && runtime.mine === pending) {
          this.mine = appearance
          this.mineAt = Date.now()
        }
        return appearance
      } finally {
        if (runtime.mine === pending) runtime.mine = null
      }
    },

    loadPeers(userIds = [], force = false) {
      const runtime = runtimeFor(this)
      const now = Date.now()
      const ids = [...new Set(userIds.map(String).filter((id) => /^[1-9]\d*$/.test(id)))].filter((id) =>
        force || (!runtime.peers.has(id) && now - (this.peersAt[id] ?? 0) >= PEER_TTL))
      if (!ids.length) return runtime.queued?.promise ?? Promise.resolve()

      if (!runtime.queued) {
        let finish
        const promise = new Promise((resolve) => { finish = resolve })
        runtime.queued = { entries: new Map(), promise, finish }
      }
      const sequence = ++this.requestSeq
      for (const id of ids) {
        runtime.peers.set(id, sequence)
        runtime.queued.entries.set(id, sequence)
      }
      clearTimeout(this.batchTimer)
      this.batchTimer = setTimeout(() => flushPeers(this, runtime), 300)
      return runtime.queued.promise
    },

    async save(payload) {
      const runtime = runtimeFor(this)
      const userId = useAuthStore().userInfo?.userId
      const appearance = normalizeMine(await saveImAppearance(payload))
      if (requests.get(this) !== runtime) return appearance
      // 较早的保存响应不能覆盖另一台设备更新后的版本，正在读取时再取一次已提交的数据。
      if (!this.mine || appearance.revision > this.mine.revision) {
        this.mine = appearance
        this.mineAt = Date.now()
        if (userId) {
          this.invalidateUser(userId)
          this.peers[userId] = normalizeAppearance(appearance)
          this.peersAt[userId] = this.mineAt
        }
      }
      if (runtime.mine) this.loadMine(true).catch(() => {})
      return appearance
    },

    invalidateUser(userId) {
      const id = String(userId)
      const runtime = runtimeFor(this)
      runtime.peers.delete(id)
      runtime.queued?.entries.delete(id)
      delete this.peers[id]
      delete this.peersAt[id]
    },

    reset() {
      clearTimeout(this.batchTimer)
      requests.get(this)?.queued?.finish()
      requests.delete(this)
      this.$reset()
    }
  }
})
