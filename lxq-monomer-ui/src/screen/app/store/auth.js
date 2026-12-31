import { defineStore } from 'pinia'
import { getToken, setToken as persistToken, clearToken, deviceSession } from '@/screen/shared/api/token'
import { fetchUserInfo } from '@/screen/entities/user/api'
import useUserStore from '@/store/modules/user'

// 门户登录态：平台 JWT + 用户信息/权限（HR 工作台与普通用户共用一套平台账号）
export const useAuthStore = defineStore('auth', {
  state: () => ({
    token: getToken(),
    userInfo: null,
    roles: [],
    permissions: [],
    // 获取账号资料时由服务端返回的密码配置状态。
    hasPassword: true
  }),
  getters: {
    // 设备续签不切换账号，播放队列、聊天通知等按会话身份保持。
    sessionIdentity: state => deviceSession(state.token)?.id || state.token,
    isLoggedIn: (state) => Boolean(state.token),
    hasVerifiedEmail: (state) => Boolean(state.userInfo?.email && String(state.userInfo.emailVerified) === '1'),
    displayName: (state) => state.userInfo?.nickName || state.userInfo?.userName || '',
    /** 权限校验：admin 的 *:*:* 全通；未加载权限信息时返回 false（页面自行处理加载态） */
    hasPermission: (state) => (perm) =>
      state.permissions.includes('*:*:*') || state.permissions.includes(perm),
    /** HR 工作台可操作性：HR人事角色或超级管理员可操作，其余账号只读（按钮禁用） */
    isHrOperable: (state) => state.roles.includes('hr') || state.roles.includes('admin'),
    /** 超级管理员（后台管理入口仅对其可见） */
    isSuperAdmin: (state) => state.roles.includes('admin'),
    /** 全局机器人管理查看权限（仅 AI 管理员与超级管理员可见） */
    canManageGlobalBot: (state) =>
      state.roles.includes('admin')
      || state.permissions.includes('*:*:*')
      || state.permissions.includes('ai:bot:query'),
    /** 全局机器人编辑权限 */
    canEditGlobalBot: (state) =>
      state.roles.includes('admin')
      || state.permissions.includes('*:*:*')
      || state.permissions.includes('ai:bot:edit')
  },
  actions: {
    setToken(token, minutes) {
      if (token !== this.token) {
        if (this.token) useUserStore().$reset()
        this.userInfo = null
        this.roles = []
        this.permissions = []
        this.hasPassword = true
      }
      this.token = token
      persistToken(token, minutes)
    },
    /** 拉取当前用户信息（登录后 / 应用启动有 token 时调用） */
    async fetchUser() {
      const identity = this.sessionIdentity
      const data = await fetchUserInfo()
      if (identity !== this.sessionIdentity) return this.userInfo
      this.userInfo = data?.user || null
      this.roles = data?.roles || []
      this.permissions = data?.permissions || []
      this.hasPassword = data?.hasPassword !== false
      return this.userInfo
    },
    logout() {
      this.token = ''
      this.userInfo = null
      this.roles = []
      this.permissions = []
      this.hasPassword = true
      clearToken()
      useUserStore().$reset()
    }
  }
})
