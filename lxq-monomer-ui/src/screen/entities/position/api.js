import { anonApi, authApi } from '@/screen/shared/api/request'

// ========== 候选人侧（网关白名单，匿名） ==========

/** 在招职位列表 → List<JobPosition> */
export const fetchEnabledPositions = (limit) => anonApi.get('/resume/api/positions/enabled', { params: { limit } })
export const fetchEnabledPosition = (id, signal) => anonApi.get(`/resume/api/positions/enabled/${encodeURIComponent(id)}`, { signal })
export const fetchPopularPositions = () => anonApi.get('/resume/api/positions/popular')

// ========== HR 侧（鉴权，P3 建立筛选使用） ==========

export const fetchAllPositions = () => authApi.get('/resume/api/positions/admin')
export const createPosition = (data) => authApi.post('/resume/api/positions/admin', data)
export const updatePosition = (id, data) => authApi.put(`/resume/api/positions/admin/${id}`, data)
export const removePosition = (id) => authApi.delete(`/resume/api/positions/admin/${id}`)
