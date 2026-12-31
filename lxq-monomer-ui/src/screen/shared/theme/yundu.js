import { computed } from 'vue'
import { useThemeStore } from '@/screen/app/store/theme'
import { inApp } from '@/screen/shared/native'

// The web edition has its own artwork. Native shells retain their existing ink components.
export function useYundu() {
  const theme = useThemeStore()
  return computed(() => !inApp && theme.isInk)
}
