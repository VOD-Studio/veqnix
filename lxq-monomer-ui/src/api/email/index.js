import request from '@/utils/request'

// 查询邮件系统调试模式状态
export function getDebugStatus() {
  return request({
    url: '/email/api/email/debugStatus',
    method: 'get'
  })
}

// 发送订阅邮箱验证码（网关白名单接口，scene=SUBSCRIBE，60 秒冷却）
export function sendSubscribeCode(email) {
  return request({
    url: '/auth/email/code',
    method: 'post',
    data: { email, scene: 'SUBSCRIBE' }
  })
}

// 查询收件人列表
export function listRecipient() {
  return request({
    url: '/email/api/recipient/list',
    method: 'get'
  })
}

// 新增收件人
export function addRecipient(data) {
  return request({
    url: '/email/api/recipient/add',
    method: 'post',
    data: data
  })
}

// 修改收件人
export function updateRecipient(data) {
  return request({
    url: '/email/api/recipient/update',
    method: 'post',
    data: data
  })
}

// 删除收件人
export function delRecipient(id) {
  return request({
    url: '/email/api/recipient/delete/' + id,
    method: 'post'
  })
}

// 启用/停用收件人
export function toggleRecipient(id) {
  return request({
    url: '/email/api/recipient/toggle/' + id,
    method: 'post'
  })
}

// 发送自定义邮件（multipart/form-data：recipientId/to/subject/content/images[]）
export function sendEmail(data) {
  return request({
    url: '/email/api/email/send',
    method: 'post',
    data: data,
    headers: { 'Content-Type': 'multipart/form-data', repeatSubmit: false }
  })
}

// 给指定收件人发送天气邮件
export function sendWeather(id) {
  return request({
    url: '/email/api/email/sendWeather/' + id,
    method: 'post'
  })
}

// 给所有启用的收件人发送天气邮件
export function sendWeatherAll() {
  return request({
    url: '/email/api/email/sendWeatherAll',
    method: 'post'
  })
}

// 查询发送日志（分页，返回 TableDataInfo：{ total, rows }）
export function listLogs(query) {
  return request({
    url: '/email/api/email/logs',
    method: 'get',
    params: query
  })
}
