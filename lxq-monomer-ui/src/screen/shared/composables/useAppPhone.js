import { computed } from 'vue'
import { createSharedComposable, useMediaQuery } from '@vueuse/core'
import { inApp } from '@/screen/shared/native'

// 一个页面的消息、附件和操作按钮共用同一条媒体查询。
export const useAppPhone = createSharedComposable(() => {
  const phone = useMediaQuery('(max-width: 767px)')
  return computed(() => inApp && phone.value)
})
