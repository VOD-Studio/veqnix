import request from '@/utils/request'

// ========== 候选人（提交/看板，匿名端点已在网关白名单） ==========

// 提交候选人信息 + 简历附件，启动智能筛选流程
// data 为 FormData：name / phone / email / targetPosition / file
export function submitCandidate(data) {
  return request({
    url: '/resume/api/candidates',
    method: 'post',
    data: data,
    headers: { 'Content-Type': 'multipart/form-data', repeatSubmit: false },
    timeout: 60000
  })
}

// 候选人全量列表（后端无鉴权注解，未加网关白名单 → 事实需登录）
export function listCandidates() {
  return request({
    url: '/resume/api/candidates',
    method: 'get'
  })
}

// 查询单个候选人
export function getCandidate(id) {
  return request({
    url: '/resume/api/candidates/' + id,
    method: 'get'
  })
}

// 流程提交记录分页（params: page/size/position/status/grade，需登录）
export function listCandidateFlows(query) {
  return request({
    url: '/resume/api/candidates/flows',
    method: 'get',
    params: query
  })
}

// ========== 流程（快照 / SSE / HITL） ==========

// 流程完整快照：{ flow, candidate, nodes, scores, questions, offer, hasResume }
export function getFlowSnapshot(flowId) {
  return request({
    url: '/resume/api/flow/' + flowId,
    method: 'get'
  })
}

// SSE 订阅地址（原生 EventSource 使用；无法携带 Authorization 头，
// /resume/api/flow/** 已配置网关白名单，dev 环境走 /dev-api 前缀由 Vite 代理转发）
export function flowEventsUrl(flowId) {
  return import.meta.env.VITE_APP_BASE_API + '/resume/api/flow/' + flowId + '/events'
}

// HITL：确认简历提取信息（body: { 字段: 最终值 }），确认后流程恢复
export function confirmExtract(flowId, data) {
  return request({
    url: '/resume/api/flow/' + flowId + '/extract/confirm',
    method: 'post',
    data: data,
    headers: { repeatSubmit: false }
  })
}

// 候选人提交笔试作答（body: { answers: [{ questionId, answer }] }），全部答完自动恢复流程
export function submitExamAnswers(flowId, data) {
  return request({
    url: '/resume/api/flow/' + flowId + '/exam/answers',
    method: 'post',
    data: data,
    headers: { repeatSubmit: false }
  })
}

// ========== 岗位 ==========

// 公开的启用岗位列表（求职者下拉框，匿名）
export function listEnabledPositions() {
  return request({
    url: '/resume/api/positions/enabled',
    method: 'get'
  })
}

// 管理端岗位全量列表（需登录）
export function listAllPositions() {
  return request({
    url: '/resume/api/positions/admin',
    method: 'get'
  })
}

// 新增岗位（需登录）
export function addPosition(data) {
  return request({
    url: '/resume/api/positions/admin',
    method: 'post',
    data: data
  })
}

// 修改岗位（需登录；也用于启停开关，body 可只传 { enabled }）
export function updatePosition(id, data) {
  return request({
    url: '/resume/api/positions/admin/' + id,
    method: 'put',
    data: data
  })
}

// 删除岗位（需登录）
export function delPosition(id) {
  return request({
    url: '/resume/api/positions/admin/' + id,
    method: 'delete'
  })
}

// ========== 筛选规则（需登录） ==========

// 规则全量列表（初筛阈值 / 评分权重 / 等级映射）
export function listRules() {
  return request({
    url: '/resume/api/config/rules',
    method: 'get'
  })
}

// 保存单条规则
export function updateRule(ruleKey, data) {
  return request({
    url: '/resume/api/config/rules/' + encodeURIComponent(ruleKey),
    method: 'put',
    data: data
  })
}

// ========== IP 管理（需登录） ==========

// 来访 IP 分页列表（params: page/size/banned/ip）
export function listIps(query) {
  return request({
    url: '/resume/api/admin/ips',
    method: 'get',
    params: query
  })
}

// 某 IP 下的求职者明细
export function listIpCandidates(ip) {
  return request({
    url: '/resume/api/admin/ips/candidates',
    method: 'get',
    params: { ip }
  })
}

// 封禁 IP（body: { ip, reason }）
export function banIp(data) {
  return request({
    url: '/resume/api/admin/ips/ban',
    method: 'post',
    data: data
  })
}

// 解封 IP（body: { ip }）
export function unbanIp(data) {
  return request({
    url: '/resume/api/admin/ips/unban',
    method: 'post',
    data: data
  })
}

// ========== URL 拼接辅助（a 标签直接打开，不走 axios） ==========

// 简历附件预览地址（内联预览/下载，端点 /resume/api/candidates/*/resume 已在网关白名单）
export function resumeFileUrl(candidateId) {
  return import.meta.env.VITE_APP_BASE_API + '/resume/api/candidates/' + candidateId + '/resume'
}
