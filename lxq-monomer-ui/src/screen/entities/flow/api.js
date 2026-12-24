import { anonApi } from '@/screen/shared/api/request'

// 筛选流程（网关白名单 /resume/api/flow/**，候选人匿名可用）

/** 流程完整快照 → { flow, candidate, nodes, scores, questions, offer, hasResume } */
export const fetchFlowSnapshot = (flowId) => anonApi.get(`/resume/api/flow/${flowId}`)

/** SSE 事件流地址（EventSource 用，匿名白名单接口） */
export const flowEventsUrl = (flowId) =>
  `${import.meta.env.VITE_SCREEN_BASE_API}/resume/api/flow/${flowId}/events`

/** HITL：候选人确认 AI 提取的简历信息 */
export const confirmExtract = (flowId, data) => anonApi.post(`/resume/api/flow/${flowId}/extract/confirm`, data)

/** HITL：候选人在线答题提交 */
export const submitExamAnswers = (flowId, data) => anonApi.post(`/resume/api/flow/${flowId}/exam/answers`, data)
