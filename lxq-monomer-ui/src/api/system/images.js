import request from '@/utils/request'

export function getImageStatus() {
  return request({ url: '/file/images/status', method: 'get', silentError: true })
}

export function manageImages(action) {
  return request({ url: '/file/images/' + action, method: 'post' })
}
