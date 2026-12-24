import { isReducedMotion } from '@/screen/shared/motion/reducedMotion'

/**
 * 现代水墨风：滚动展卷动效（IntersectionObserver）
 * 区块/卡片进入视口时：内容上移 30px + 淡入 + 模糊收束 (6px -> 0)
 * 同区块内的子元素可按 staggerMs 递增延迟错开呈现
 */

export function setupInkReveal(containerEl, options = {}) {
  const {
    selector = '.ink-reveal-item',
    threshold = 0.1,
    rootMargin = '0px 0px -50px 0px',
    staggerMs = 100,
    once = true
  } = options

  if (!containerEl) return () => {}

  // 减弱动效偏好：立即全部显现
  if (isReducedMotion()) {
    const items = containerEl.querySelectorAll(selector)
    items.forEach(el => el.classList.add('is-revealed'))
    return () => {}
  }

  if (!('IntersectionObserver' in window)) {
    const items = containerEl.querySelectorAll(selector)
    items.forEach(el => el.classList.add('is-revealed'))
    return () => {}
  }

  const items = Array.from(containerEl.querySelectorAll(selector))
  if (!items.length) {
    // 若容器自身就是 reveal 目标
    if (containerEl.matches(selector)) {
      items.push(containerEl)
    }
  }

  // 设置错开延迟
  items.forEach((item, index) => {
    item.style.transitionDelay = `${index * staggerMs}ms`
  })

  const observer = new IntersectionObserver((entries) => {
    entries.forEach(entry => {
      if (entry.isIntersecting) {
        entry.target.classList.add('is-revealed')
        if (once) {
          observer.unobserve(entry.target)
        }
      }
    })
  }, { threshold, rootMargin })

  items.forEach(item => observer.observe(item))

  return () => {
    observer.disconnect()
  }
}
