import { authApi } from '@/screen/shared/api/request'

/** 查询站内通知（用户数据被他人修改提醒）未读数量。 */
export const fetchNotifyUnread = () => authApi.get('/api/im/notify/unread/count')

/** 分页查询当前用户的站内通知（按时间倒序）。 */
export const fetchNotifyList = (params) => authApi.get('/api/im/notify/list', { params })

/** 标记单条站内通知已读。 */
export const readNotify = (id) => authApi.put(`/api/im/notify/read/${id}`)

/** 标记全部站内通知已读。 */
export const readAllNotify = () => authApi.put('/api/im/notify/read-all')
