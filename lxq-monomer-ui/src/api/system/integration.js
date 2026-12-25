import request from '@/utils/request'

/** 获取站点与外部集成配置视图（密文字段不返回明文） */
export function getIntegrationConfig() {
  return request({
    url: '/system/integration/config',
    method: 'get'
  })
}

/** 获取「模型配置」中外部 API / 多模态能力的当前就绪摘要（供功能开关页展示状态） */
export function getIntegrationCapabilities() {
  return request({
    url: '/system/integration/capabilities',
    method: 'get'
  })
}

/** 按分组保存站点与外部集成配置 */
export function saveIntegrationGroup(groupCode, data) {
  return request({
    url: `/system/integration/config/${groupCode}`,
    method: 'put',
    data
  })
}

/** 发送 SMTP 测试邮件 */
export function testIntegrationMail(to) {
  return request({
    url: '/system/integration/test/mail',
    method: 'post',
    data: { to }
  })
}

/** 测试和风天气查询 */
export function testIntegrationWeather(province, city) {
  return request({
    url: '/system/integration/test/weather',
    method: 'post',
    data: { province, city }
  })
}
