import { authApi } from '@/screen/shared/api/request'

const BASE = '/api/im/global-bot/admin'

export const fetchAppGlobalBotConfig = () => authApi.get(`${BASE}/config`)
export const saveAppGlobalBotConfig = (payload) => authApi.put(`${BASE}/config`, payload)
export const saveAppGlobalBotFeatures = (toggles) => authApi.put(`${BASE}/features`, toggles)

export const fetchAppKeywordGroups = () => authApi.get(`${BASE}/keyword-groups`)
export const createAppKeywordGroup = (payload) => authApi.post(`${BASE}/keyword-groups`, payload)
export const updateAppKeywordGroup = (id, payload) => authApi.put(`${BASE}/keyword-groups/${id}`, payload)
export const deleteAppKeywordGroup = (id) => authApi.delete(`${BASE}/keyword-groups/${id}`)

export const fetchAppGroupOverrides = () => authApi.get(`${BASE}/group-overrides`)
export const searchAppCandidateGroups = (keyword) =>
  authApi.get(`${BASE}/groups/search`, { params: { keyword: keyword || undefined } })
export const saveAppGroupOverride = (payload) => authApi.put(`${BASE}/group-overrides`, payload)
export const deleteAppGroupOverride = (groupId) => authApi.delete(`${BASE}/group-overrides/${groupId}`)

export const simulateAppBotTrigger = (payload) => authApi.post(`${BASE}/simulate`, payload)
export const fetchAppBotLogs = (params) => authApi.get(`${BASE}/logs`, { params })
export const markAppBotLogFeedback = (id, feedback) =>
  authApi.put(`${BASE}/logs/${id}/feedback`, { feedback })
