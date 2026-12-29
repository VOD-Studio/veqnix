import { inApp, nativeRequest, supports } from './native'
import feedback from '@/utils/feedback'

export async function openAlbum(input, count) {
  if (count < 1) return feedback.warning('已达到添加上限')
  if (inApp && await supports('albumLimit')) {
    await nativeRequest('albumLimit', { count }).catch(() => {})
  }
  if (input?.isConnected) input.click()
}
