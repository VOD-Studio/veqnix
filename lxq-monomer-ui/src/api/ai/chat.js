import request from '@/utils/request'

// 2026-09-09 起门户与后台 AI 统一走 /ai/assistant/v1（同一后端、同一批会话数据；
// 原 /ai/chat 对话端点已下线，仅 /ai/chat/inner 保留给 resume 模块内部直调）
const ROOT = '/ai/assistant/v1'

// 我的会话列表
export function listMySessions() {
  return request({ url: `${ROOT}/sessions`, method: 'get' })
}

// 会话内完整消息记录（只读）
export function listMessages(sessionId) {
  return request({ url: `${ROOT}/sessions/${sessionId}/messages`, method: 'get' })
}

// 会话内全部 Agent 操作（含已执行/取消/超时/失败终态），历史对话回放确认卡片用
export function listSessionActions(sessionId) {
  return request({ url: `${ROOT}/sessions/${sessionId}/actions`, method: 'get' })
}

const GENERATIONS = `${ROOT}/generations`

function readGeneration(url) {
  return request({ url, method: 'get', silentError: true, includeBusinessErrorCode: true }).then(response => response.data)
}

function writeGeneration(url, data) {
  return request({ url, method: 'post', data, headers: { repeatSubmit: false },
    silentError: true, includeBusinessErrorCode: true }).then(response => response.data)
}

export const chatGenerationApi = {
  async create(payload) {
    try {
      return await writeGeneration(GENERATIONS, payload)
    } catch (error) {
      if ([400, 403, 409, 422].includes(error.response?.status ?? error.code)) error.generationRejected = true
      throw error
    }
  },
  get: (jobId) => readGeneration(`${GENERATIONS}/${jobId}`),
  state: (sessionId) => readGeneration(`${ROOT}/sessions/${sessionId}/generations`),
  async byRequest(clientRequestId) {
    const job = await readGeneration(`${GENERATIONS}/by-request/${encodeURIComponent(clientRequestId)}`)
    return job?.jobId ? job : null
  },
  cancel: (jobId) => writeGeneration(`${GENERATIONS}/${jobId}/cancel`),
  retry: (jobId, version) => writeGeneration(`${GENERATIONS}/${jobId}/retry`, { version })
}

// 会话中尚未确认的 Agent 操作（刷新后恢复确认卡倒计时）
export function fetchPendingAction(sessionId) {
  return request({ url: `${ROOT}/sessions/${sessionId}/pending-action`, method: 'get' })
}

// 修改会话名称
export function renameSession(sessionId, name) {
  return request({ url: `${ROOT}/sessions/${sessionId}`, method: 'put', data: { name } })
}

// 从自己的会话列表删除，后台保留会话和消息记录。
export function delSession(sessionId) {
  return request({ url: `${ROOT}/sessions/${sessionId}`, method: 'delete' })
}

// 读取自己发起的 Agent 操作预览
export function fetchAgentAction(token) {
  return request({ url: `${ROOT}/actions/${token}`, method: 'get' })
}

// 明确确认并执行 Agent 操作（跨用户操作需传管理员二次密码）
export function confirmAgentAction(token, adminPassword = '') {
  return request({
    url: `${ROOT}/actions/${token}/confirm`,
    method: 'post',
    data: { confirmation: 'CONFIRM', adminPassword }
  })
}

// 取消 Agent 操作，不写入业务数据
export function cancelAgentAction(token) {
  return request({ url: `${ROOT}/actions/${token}/cancel`, method: 'post' })
}

// 旧 SSE 对话地址，供兼容客户端使用。
export const chatCompletionsUrl = `${ROOT}/stream`
