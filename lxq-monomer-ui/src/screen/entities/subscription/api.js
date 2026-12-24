import { authApi } from '@/screen/shared/api/request'

// 邮件订阅：后端按当前登录用户强制隔离，前端不依赖邮箱过滤权限。

export const fetchRecipients = () => authApi.get('/email/api/recipient/list')

/** 新增订阅：{ name, email, province, city, remark } */
export const addRecipient = (data) => authApi.post('/email/api/recipient/add', data)

/** 更新订阅：需带 id */
export const updateRecipient = (data) => authApi.post('/email/api/recipient/update', data)

export const deleteRecipient = (id) => authApi.post(`/email/api/recipient/delete/${id}`)

/** 启停切换（订阅/退订） */
export const toggleRecipient = (id) => authApi.post(`/email/api/recipient/toggle/${id}`)
