<template>
  <!-- 水墨笔触分割线：飞白毛笔笔触，进入视口从左向右如挥毫勾勒 -->
  <div ref="root" class="ink-divider" :class="{ 'is-revealed': revealed }" aria-hidden="true">
    <svg class="ink-divider__svg" viewBox="0 0 1200 32" preserveAspectRatio="none">
      <!-- 手绘水墨枯笔飞白主线 -->
      <path
        class="ink-divider__stroke ink-divider__stroke--main"
        d="M 10 16 Q 180 8 380 18 T 760 14 T 1190 16"
      />
      <!-- 伴随淡墨渗润线 -->
      <path
        class="ink-divider__stroke ink-divider__stroke--halo"
        d="M 12 17 Q 210 12 420 19 T 820 15 T 1188 17"
      />
      <!-- 点点飞白水墨落星 -->
      <circle cx="260" cy="11" r="1.5" class="ink-divider__dot" />
      <circle cx="580" cy="22" r="1.2" class="ink-divider__dot" />
      <circle cx="920" cy="10" r="1.8" class="ink-divider__dot" />
    </svg>
  </div>
</template>

<script setup>
import { ref, onMounted, onBeforeUnmount } from 'vue'

const root = ref(null)
const revealed = ref(false)
let observer = null

onMounted(() => {
  if (window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches) {
    revealed.value = true
    return
  }

  if ('IntersectionObserver' in window && root.value) {
    observer = new IntersectionObserver((entries) => {
      entries.forEach(entry => {
        if (entry.isIntersecting) {
          revealed.value = true
          observer?.disconnect()
        }
      })
    }, { threshold: 0.15 })
    observer.observe(root.value)
  } else {
    revealed.value = true
  }
})

onBeforeUnmount(() => {
  if (observer) {
    observer.disconnect()
    observer = null
  }
})
</script>

<style scoped>
.ink-divider {
  position: relative;
  width: min(100%, var(--screen-max-width, 1200px));
  height: 24px;
  margin: 32px auto;
  opacity: 0.85;
  overflow: visible;
  pointer-events: none;
}

.ink-divider__svg {
  width: 100%;
  height: 100%;
}

.ink-divider__stroke {
  fill: none;
  stroke-linecap: round;
  stroke-linejoin: round;
  stroke-dasharray: 1200;
  stroke-dashoffset: 1200;
  transition: stroke-dashoffset 1.4s cubic-bezier(0.22, 1, 0.36, 1);
}

.ink-divider__stroke--main {
  stroke: var(--screen-ink-charcoal);
  stroke-width: 2.2;
  opacity: 0.22;
}

.ink-divider__stroke--halo {
  stroke: var(--screen-color-indigo);
  stroke-width: 4.5;
  opacity: 0.08;
  filter: blur(2px);
  transition-delay: 0.1s;
}

.ink-divider__dot {
  fill: var(--screen-ink-deep);
  opacity: 0;
  transition: opacity 0.5s ease 0.8s;
}

.ink-divider.is-revealed .ink-divider__stroke {
  stroke-dashoffset: 0;
}

.ink-divider.is-revealed .ink-divider__dot {
  opacity: 0.25;
}

@media (prefers-reduced-motion: reduce) {
  .ink-divider__stroke {
    stroke-dashoffset: 0 !important;
    transition: none !important;
  }
  .ink-divider__dot {
    opacity: 0.25 !important;
    transition: none !important;
  }
}
</style>
