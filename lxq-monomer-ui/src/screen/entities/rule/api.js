import { authApi } from '@/screen/shared/api/request'

// 筛选规则配置（HR 侧，鉴权；P3 建立筛选使用）

export const fetchRules = () => authApi.get('/resume/api/config/rules')
export const updateRule = (ruleKey, data) => authApi.put(`/resume/api/config/rules/${ruleKey}`, data)
