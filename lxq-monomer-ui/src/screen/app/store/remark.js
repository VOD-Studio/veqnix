import { defineStore } from 'pinia'
import { hasCustomRemark } from '@/screen/entities/im/mentions'
import { fetchImFriendRemarks } from '@/screen/entities/im/api'

/**
 * 好友备注全局映射（userId → 备注文本，仅本人视角可见）。
 * 登录后经 SiteLayout 加载一次，门户所有"他人展示名"统一走 displayNameOf：
 * 有备注用备注，无备注回退调用方给的昵称/账号名；资料卡保存后单点热更新。
 */
export const useRemarkStore = defineStore('friend-remark', {
  state: () => ({
    /** String(userId) → 备注文本 */
    map: {},
    loaded: false,
    loading: false,
    pendingChanges: {},
    ownerId: null,
    revision: 0
  }),
  getters: {
    // 资料接口的 remark 在未设置时也可能是昵称，编辑框只回填真实备注。
    friendRemarkOf: (state) => (person) => state.map[String(person?.userId ?? '')]
      || (hasCustomRemark(person) ? person.remark.trim() : ''),
    contactNameOf() {
      return (person, fallback = '联系人') => this.friendRemarkOf(person)
        || person?.nickName || person?.userName || fallback
    },
    peerNameOf() {
      return (conversation, fallback = '联系人') => this.displayNameOf(conversation?.peerUserId,
        conversation?.peerRemark || conversation?.peerNickName || conversation?.peerUserName || conversation?.peerUsername || fallback)
    },
    /** 展示名解析：模板/计算属性里直接调用即随 map 加载与更新自动重渲染 */
    displayNameOf(state) {
      return (userId, fallback = '') => state.map[String(userId ?? '')] || fallback
    }
  },
  actions: {
    /** 登录后加载全量备注；默认加载过即跳过，force 用于备注可能外部变更时重拉 */
    async load(userId, force = false) {
      const ownerId = String(userId)
      if (this.ownerId !== ownerId) {
        this.reset()
        this.ownerId = ownerId
      }
      if (this.loaded && !force) return this.map
      if (this.loading) return this.map
      this.loading = true
      const revision = this.revision
      try {
        const list = await fetchImFriendRemarks() || []
        if (revision !== this.revision) return this.map
        const map = {}
        list.forEach((item) => {
          if (item?.userId && item.remark?.trim()) map[String(item.userId)] = item.remark.trim()
        })
        // 请求在途时保存或清空的备注优先于旧快照。
        for (const [key, value] of Object.entries(this.pendingChanges)) {
          if (value) map[key] = value
          else delete map[key]
        }
        this.map = map
        this.loaded = true
        return map
      } finally {
        if (revision === this.revision) {
          this.loading = false
          this.pendingChanges = {}
        }
      }
    },
    applyProfile(profile) {
      if (!profile?.userId || !Object.hasOwn(profile, 'remark')) return
      const key = String(profile.userId)
      const value = hasCustomRemark(profile) ? profile.remark.trim() : ''
      if (this.loading) this.pendingChanges[key] = value
      if (value) this.map[key] = value
      else delete this.map[key]
    },
    /** 退出登录清空（备注是登录用户私有视角数据） */
    reset() {
      this.map = {}
      this.loaded = false
      this.loading = false
      this.pendingChanges = {}
      this.ownerId = null
      this.revision += 1
    }
  }
})
