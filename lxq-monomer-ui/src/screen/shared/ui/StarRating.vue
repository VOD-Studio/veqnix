<template>
  <span class="star-rating" role="img" :aria-label="`匹配度 ${value.toFixed(1)} 星（满分 5 星）`">
    <span
      v-for="i in 5"
      :key="i"
      class="star-rating__star"
      :class="{ 'is-full': i <= fullStars, 'is-half': i === fullStars + 1 && hasHalf }"
    ></span>
    <span v-if="showText" class="star-rating__text">{{ value.toFixed(1) }}</span>
  </span>
</template>

<script setup>
import { computed } from 'vue'

// 星标匹配度：替代裸百分比（0-100 分 → 0-5 星，四舍五入到半星）
const props = defineProps({
  score: { type: Number, default: null }, // 0-100；null 表示暂无评分
  showText: { type: Boolean, default: false }
})

const value = computed(() => {
  if (props.score == null || Number.isNaN(props.score)) return 0
  return Math.round((props.score / 20) * 2) / 2
})

const fullStars = computed(() => Math.floor(value.value))
const hasHalf = computed(() => value.value % 1 !== 0)
</script>

<style scoped>
.star-rating {
  display: inline-flex;
  align-items: center;
  gap: 2px;
}

.star-rating__star {
  position: relative;
  width: 14px;
  height: 14px;
  background: var(--hr-line-strong, #e0dbd3);
  clip-path: polygon(50% 0%, 61% 35%, 98% 35%, 68% 57%, 79% 91%, 50% 70%, 21% 91%, 32% 57%, 2% 35%, 39% 35%);
}

.star-rating__star.is-full {
  background: var(--hr-sand, #b99c5e);
}

.star-rating__star.is-half {
  background: linear-gradient(90deg, var(--hr-sand, #b99c5e) 50%, var(--hr-line-strong, #e0dbd3) 50%);
}

.star-rating__text {
  margin-left: 6px;
  font-size: 12px;
  color: var(--hr-muted, #8a8580);
}
</style>
