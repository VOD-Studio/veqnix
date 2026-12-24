import { computed, ref } from 'vue'
import { useDocumentVisibility, useIntersectionObserver, usePreferredReducedMotion } from '@vueuse/core'
import { useThemeStore } from '@/screen/app/store/theme'

export function useContentAtmosphere(target) {
  const inView = ref(false)
  const visibility = useDocumentVisibility()
  const preference = usePreferredReducedMotion()
  const theme = useThemeStore()
  const motionAllowed = computed(() => inView.value && visibility.value === 'visible' && preference.value !== 'reduce')
  const ambient = computed(() => motionAllowed.value && !theme.ambientPaused)

  useIntersectionObserver(target, ([entry]) => {
    inView.value = Boolean(entry?.isIntersecting && entry.intersectionRatio >= .15)
  }, { threshold: .15, rootMargin: '0px 0px -24px' })

  return { motionAllowed, ambient }
}
