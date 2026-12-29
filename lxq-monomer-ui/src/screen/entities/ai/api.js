import { authApi } from '@/screen/shared/api/request'

const ROOT = '/ai/assistant/v1'
export const rateAnswer = (id, data) => authApi.put(ROOT + '/messages/' + id + '/feedback', data)

// 普通用户只会收到自己的资料；“全部”表示合并个人资料、邮件、简历与公共帮助。
// 管理员是否能访问全域数据仍由后端权限网关决定，标签本身不授予权限。
export const AI_SCOPES = [
  { key: 'all', label: '我的全部', icon: 'fa-layer-group' },
  { key: 'profile', label: '个人资料', icon: 'fa-user' },
  { key: 'email', label: '邮件配置', icon: 'fa-envelope' },
  { key: 'resume', label: '我的简历', icon: 'fa-file-lines' },
  { key: 'public', label: '公共帮助', icon: 'fa-circle-question' }
]

export const fetchChatSessions = () => authApi.get(`${ROOT}/sessions`)
export const createChatSession = (name = '新会话') => authApi.post(`${ROOT}/sessions`, { name })
export const renameChatSession = (sessionId, name) => authApi.put(`${ROOT}/sessions/${sessionId}`, { name })
export const deleteChatSession = (sessionId) => authApi.delete(`${ROOT}/sessions/${sessionId}`)
export const fetchChatMessages = (sessionId) => authApi.get(`${ROOT}/sessions/${sessionId}/messages`)
/** 会话内全部 Agent 操作（含已执行/取消/超时/失败终态），历史会话回放确认卡片用 */
export const fetchChatActions = (sessionId) => authApi.get(`${ROOT}/sessions/${sessionId}/actions`)

const GENERATIONS = `${ROOT}/generations`

export const chatGenerationApi = {
  async create(payload) {
    try {
      return await authApi.post(GENERATIONS, payload)
    } catch (error) {
      if ([400, 403, 409, 422].includes(error.response?.status ?? error.code)) error.generationRejected = true
      throw error
    }
  },
  get: (jobId) => authApi.get(`${GENERATIONS}/${jobId}`),
  state: (sessionId) => authApi.get(`${ROOT}/sessions/${sessionId}/generations`),
  async byRequest(clientRequestId) {
    const job = await authApi.get(`${GENERATIONS}/by-request/${encodeURIComponent(clientRequestId)}`)
    return job?.jobId ? job : null
  },
  cancel: (jobId) => authApi.post(`${GENERATIONS}/${jobId}/cancel`),
  retry: (jobId, version) => authApi.post(`${GENERATIONS}/${jobId}/retry`, { version })
}

export const fetchAgentAction = (token) => authApi.get(`${ROOT}/actions/${token}`)
export const confirmAgentAction = (token, adminPassword = '') => authApi.post(`${ROOT}/actions/${token}/confirm`, {
  confirmation: 'CONFIRM',
  adminPassword
})
export const cancelAgentAction = (token) => authApi.post(`${ROOT}/actions/${token}/cancel`)

/** 上传 AI 问答附件（复用平台文件服务，经网关 /file/upload，需 JWT；返回 {name,url}）。 */
export const uploadAiAttachment = (file) => {
  const formData = new FormData()
  formData.append('file', file)
  return authApi.post('/file/upload', formData, { timeout: 60000 })
}

/** POST SSE 地址（fetch + ReadableStream，便于携带平台 JWT）。 */
export const chatCompletionsUrl = () => `${import.meta.env.VITE_SCREEN_BASE_API}${ROOT}/stream`
