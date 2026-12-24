import request from '@/utils/request'

// MCP 工具列表（分页）
export function listMcpTool(query) {
  return request({ url: '/ai/mcp/list', method: 'get', params: query })
}

// MCP 工具详情
export function getMcpTool(id) {
  return request({ url: '/ai/mcp/' + id, method: 'get' })
}

// 新增 MCP 工具
export function addMcpTool(data) {
  return request({ url: '/ai/mcp', method: 'post', data })
}

// 修改 MCP 工具
export function updateMcpTool(data) {
  return request({ url: '/ai/mcp', method: 'put', data })
}

// 启用/禁用 MCP 工具（0启用 1禁用）
export function changeMcpToolStatus(id, status) {
  return request({ url: `/ai/mcp/status/${id}/${status}`, method: 'put' })
}
