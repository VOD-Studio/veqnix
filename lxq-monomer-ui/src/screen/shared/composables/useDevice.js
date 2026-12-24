import { computed, onMounted, onUnmounted, ref } from 'vue'

// 断点约定（移动优先）：<768 移动 / ≥768 平板 / ≥1024 桌面，见 tokens.css 头注释
export function useDevice() {
  const width = ref(window.innerWidth)

  const onResize = () => {
    width.value = window.innerWidth
  }

  onMounted(() => window.addEventListener('resize', onResize))
  onUnmounted(() => window.removeEventListener('resize', onResize))

  const isMobile = computed(() => width.value < 768)
  const isTablet = computed(() => width.value >= 768 && width.value < 1024)
  const isDesktop = computed(() => width.value >= 1024)

  return { width, isMobile, isTablet, isDesktop }
}
