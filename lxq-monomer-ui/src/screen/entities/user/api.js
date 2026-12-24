import { authApi } from '@/screen/shared/api/request'

/** 当前登录用户信息 → { user, roles, permissions }（AjaxResult 解包后取 data） */
export const fetchUserInfo = () => authApi.get('/system/user/getInfo')

export const fetchProfile = () => authApi.get('/system/user/profile')
export const fetchProfileDepartments = () => authApi.get('/system/user/profile/departments')
export const updateProfile = (profile) => authApi.put('/system/user/profile', profile)
export const updateProfileEmail = (payload) => authApi.put('/system/user/profile/email', payload)
export const updatePassword = (payload) => authApi.put('/system/user/profile/updatePwd', payload)
export const uploadAvatar = (file) => {
  const body = new FormData()
  body.append('avatarfile', file, file.name || 'avatar.webp')
  return authApi.post('/system/user/profile/avatar', body, {
    headers: { 'Content-Type': 'multipart/form-data' },
    timeout: 30000
  })
}
