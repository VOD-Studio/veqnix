<template>
  <!-- 水墨朱砂印章组件（纯矢量高性能，刻「云」或自定义字） -->
  <div
    class="ink-seal"
    :class="[
      `ink-seal--${type}`,
      `ink-seal--${variant}`,
      { 'is-interactive': interactive }
    ]"
    :style="{ width: `${size}px`, height: `${size}px` }"
    role="img"
    :aria-label="`印章：${text}`"
  >
    <svg
      class="ink-seal__svg"
      viewBox="0 0 100 100"
      xmlns="http://www.w3.org/2000/svg"
      aria-hidden="true"
    >
      <!-- 白文/阴刻：朱砂底，白文字 -->
      <template v-if="variant === 'intaglio'">
        <rect
          v-if="type === 'square'"
          x="6"
          y="6"
          width="88"
          height="88"
          rx="8"
          fill="var(--screen-color-cinnabar)"
        />
        <circle
          v-else
          cx="50"
          cy="50"
          r="44"
          fill="var(--screen-color-cinnabar)"
        />
        <!-- 边框内细边 -->
        <rect
          v-if="type === 'square'"
          x="12"
          y="12"
          width="76"
          height="76"
          rx="4"
          fill="none"
          stroke="var(--screen-text-on-primary)"
          opacity="0.35"
          stroke-width="1.8"
          stroke-dasharray="8 2"
        />
        <text
          x="50"
          y="68"
          fill="var(--screen-text-on-primary)"
          font-family="'Ma Shan Zheng', 'Zhi Mang Xing', 'STKaiti', 'KaiTi', serif"
          :font-size="fontSize"
          font-weight="bold"
          text-anchor="middle"
          letter-spacing="1"
        >
          {{ text }}
        </text>
      </template>

      <!-- 朱文/阳刻：宣纸底，朱砂红线框与红字 -->
      <template v-else>
        <rect
          v-if="type === 'square'"
          x="8"
          y="8"
          width="84"
          height="84"
          rx="8"
          fill="none"
          stroke="var(--screen-color-cinnabar)"
          stroke-width="5"
        />
        <circle
          v-else
          cx="50"
          cy="50"
          r="42"
          fill="none"
          stroke="var(--screen-color-cinnabar)"
          stroke-width="5"
        />
        <text
          x="50"
          y="68"
          fill="var(--screen-color-cinnabar)"
          font-family="'Ma Shan Zheng', 'Zhi Mang Xing', 'STKaiti', 'KaiTi', serif"
          :font-size="fontSize"
          font-weight="bold"
          text-anchor="middle"
          letter-spacing="1"
        >
          {{ text }}
        </text>
      </template>
    </svg>
  </div>
</template>

<script setup>
import { computed } from 'vue'

const props = defineProps({
  text: { type: String, default: '云' },
  size: { type: Number, default: 28 },
  type: { type: String, default: 'square', validator: v => ['square', 'circle'].includes(v) },
  variant: { type: String, default: 'intaglio', validator: v => ['intaglio', 'relief'].includes(v) },
  interactive: { type: Boolean, default: false }
})

const fontSize = computed(() => {
  if (props.text.length === 1) return 56
  if (props.text.length === 2) return 36
  return 24
})
</script>

<style scoped>
.ink-seal {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  user-select: none;
  vertical-align: middle;
  transform: rotate(-1.5deg);
  transition: transform var(--screen-transition-fast), box-shadow var(--screen-transition-fast);
}

.ink-seal__svg {
  width: 100%;
  height: 100%;
  overflow: visible;
}

.ink-seal.is-interactive:hover {
  transform: rotate(0deg) translateY(1px) scale(0.98);
  box-shadow: 0 0 10px rgba(179, 52, 42, 0.4);
}
</style>
