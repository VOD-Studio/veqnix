import request from '@/utils/request'

// 技能列表（分页）
export function listSkill(query) {
  return request({ url: '/ai/skill/list', method: 'get', params: query })
}

// 技能详情
export function getSkill(id) {
  return request({ url: '/ai/skill/' + id, method: 'get' })
}

// 编辑技能（管理员）
export function updateSkill(data) {
  return request({ url: '/ai/skill', method: 'put', data })
}

// 启用/停用技能（管理员）
export function changeSkillStatus(id, status) {
  return request({ url: `/ai/skill/status/${id}/${status}`, method: 'put' })
}

// 删除技能（管理员）
export function delSkill(id) {
  return request({ url: '/ai/skill/' + id, method: 'delete' })
}
