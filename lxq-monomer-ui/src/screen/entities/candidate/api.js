import { anonApi, authApi } from '@/screen/shared/api/request'
import { getToken } from '@/screen/shared/api/token'

// ========== 候选人侧（网关白名单，匿名） ==========

/**
 * 投递简历并启动筛选流程
 * @param {FormData} formData 字段：name / phone / email / targetPosition / file(简历附件)
 * @returns {{ candidateId, flowId }} flowId 是后续进度查询与筛选流程交互的唯一凭证
 */
export const submitCandidate = (formData) => {
  const client = getToken() ? authApi : anonApi
  const path = getToken() ? '/resume/api/candidates/mine' : '/resume/api/candidates'
  return client.post(path, formData, {
    headers: { 'Content-Type': 'multipart/form-data' },
    timeout: 60000
  })
}

// ========== HR 侧（鉴权，P3 候选人管理使用） ==========

export const fetchCandidates = () => authApi.get('/resume/api/candidates')
export const fetchCandidate = (id) => authApi.get(`/resume/api/candidates/${id}`)
export const fetchCandidateDetail = (id) => authApi.get(`/resume/api/candidates/${id}/detail`)
/** 流程提交记录分页，params: { page, size, position, status, grade } */
export const fetchCandidateFlows = (params) => authApi.get('/resume/api/candidates/flows', { params })

// ========== 个人简历空间（新增 / 删除 / 附件生成 / 分享） ==========

export const fetchMyResumes = () => authApi.get('/resume/api/candidates/mine')
export const createMyResume = (data) => authApi.post('/resume/api/candidates/mine/manual', data)
export const uploadMyResume = (formData) => authApi.post('/resume/api/candidates/mine/upload', formData, {
  headers: { 'Content-Type': 'multipart/form-data' },
  timeout: 60000
})
export const uploadResumeAttachment = (id, formData) => authApi.post(`/resume/api/candidates/${id}/attachment`, formData, {
  headers: { 'Content-Type': 'multipart/form-data' },
  timeout: 60000
})
export const updateMyResume = (id, data) => authApi.put(`/resume/api/candidates/${id}`, data)
export const deleteMyResume = (id) => authApi.delete(`/resume/api/candidates/${id}`)
export const fetchResumeAttachment = (id) => authApi.get(`/resume/api/candidates/${id}/resume`, {
  responseType: 'blob', timeout: 30000
})

export const fetchResumeShare = (id) => authApi.get(`/resume/api/candidates/${id}/share`)
export const saveResumeShare = (id, data) => authApi.put(`/resume/api/candidates/${id}/share`, data)
export const clearResumeShareCooldown = (id) => authApi.post(`/resume/api/candidates/${id}/share/unlock-cooldown`)
export const revokeResumeShare = (id) => authApi.delete(`/resume/api/candidates/${id}/share`)

// ========== 简历公开分享页（匿名，可选密码保护） ==========

export const fetchSharedResume = (token) => anonApi.get(`/resume/api/share/${encodeURIComponent(token)}`)
export const unlockSharedResume = (token, password) => anonApi.post(
  `/resume/api/share/${encodeURIComponent(token)}/unlock`,
  { password }
)
export const fetchSharedResumeAttachment = (token, unlockToken) => anonApi.get(
  `/resume/api/share/${encodeURIComponent(token)}/attachment`,
  {
    responseType: 'blob',
    timeout: 30000,
    headers: unlockToken ? { 'X-Resume-Unlock': unlockToken } : {}
  }
)
