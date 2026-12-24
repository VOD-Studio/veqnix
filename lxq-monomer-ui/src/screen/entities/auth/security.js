import { authApi } from '@/screen/shared/api/request'

export const fetchSignInMethods = () => authApi.get('/auth/social/methods')

export const startSocialBinding = (provider, password) =>
  authApi.post(`/auth/social/${encodeURIComponent(provider)}/bind-start`, { password })

export const unlinkSocial = (provider, password) =>
  authApi.post(`/auth/social/${encodeURIComponent(provider)}/unlink`, { password })

export const removePassword = (password) =>
  authApi.post('/auth/password/remove', { password })
