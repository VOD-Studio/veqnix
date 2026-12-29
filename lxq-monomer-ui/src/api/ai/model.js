import request from '@/utils/request'

export function modelUsage(refresh = false) {
  return request({ url: '/ai/model/usage', method: 'get', params: { refresh }, timeout: 30000 })
}

export function saveUsageLimits(data) {
  return request({ url: '/ai/model/usage/limits', method: 'put', data })
}

// 模型配置列表（分页）
export function listModel(query) {
  return request({ url: '/ai/model/list', method: 'get', params: query })
}

// 当前生效模型（横幅展示）
export function currentModel() {
  return request({ url: '/ai/model/current', method: 'get' })
}

// 模型配置详情
export function getModel(id) {
  return request({ url: '/ai/model/' + id, method: 'get' })
}

// 新增模型配置
export function addModel(data) {
  return request({ url: '/ai/model', method: 'post', data })
}

// 修改模型配置（API Key 保持掩码值则沿用原密钥）
export function updateModel(data) {
  return request({ url: '/ai/model', method: 'put', data })
}

// 互斥启用（其余模型自动停用）
export function enableModel(id) {
  return request({ url: '/ai/model/enable/' + id, method: 'put' })
}

// 停用（回退内置 Nacos 兜底配置）
export function disableModel(id) {
  return request({ url: '/ai/model/disable/' + id, method: 'put' })
}

// 删除模型配置
export function delModel(id) {
  return request({ url: '/ai/model/' + id, method: 'delete' })
}

// 只对当前生效的机器人模型执行无副作用工具测试
export function testBotModel() {
  return request({ url: '/ai/model/test-bot', method: 'post', timeout: 90000 })
}

// 测试连接（真实调用一次，返回耗时与回复）
export function testModel(data) {
  return request({ url: '/ai/model/test', method: 'post', data })
}
