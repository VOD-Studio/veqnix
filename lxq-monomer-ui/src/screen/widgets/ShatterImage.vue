<template>
  <!-- 碎裂图片：5×5 切片平铺同一张图，桌面 hover / 手机按住时碎片散开，离开复原。
       每片的位移/旋转/延迟在挂载时用确定性伪随机生成一次，避免每次渲染抖动 -->
  <div
    ref="root"
    class="shatter-image"
    :class="{ 'is-shattered': shattered }"
    :style="{ gridTemplateColumns: `repeat(${grid}, 1fr)`, gridTemplateRows: `repeat(${grid}, 1fr)` }"
    role="img"
    :aria-label="alt"
    @mouseenter="shatterNow"
    @mouseleave="restoreNow"
    @touchstart.passive="shatterNow"
    @touchend.passive="restoreNow"
    @touchcancel.passive="restoreNow"
  >
    <span
      v-for="tile in tiles"
      :key="tile.key"
      class="shatter-image__tile"
      :style="tile.style"
      aria-hidden="true"
    ></span>
  </div>
</template>

<script setup>
import { imageVariant } from '@/utils/imageVariant'
import { computed, onBeforeUnmount, ref } from 'vue'

const props = defineProps({
  src: { type: String, required: true },
  alt: { type: String, default: '' },
  /** 每边切片数：4 = 16 片 */
  grid: { type: Number, default: 4 }
})

const shattered = ref(false)

/* 碎裂后自动平滑复原：触发 0.9s 后自行回弹，无须等移开/松手 */
let restoreTimer

function shatterNow() {
  shattered.value = true
  window.clearTimeout(restoreTimer)
  restoreTimer = window.setTimeout(() => {
    shattered.value = false
  }, 900)
}

function restoreNow() {
  window.clearTimeout(restoreTimer)
  shattered.value = false
}

onBeforeUnmount(() => {
  window.clearTimeout(restoreTimer)
})

/* 确定性伪随机（种子固定，刷新页面碎片轨迹一致） */
function seededRandom(seed) {
  let s = seed
  return () => {
    s = (s * 9301 + 49297) % 233280
    return s / 233280
  }
}

const tiles = computed(() => {
  const n = props.grid
  const background = 'url(' + JSON.stringify(imageVariant(props.src, 'l')) + ')'
  const rand = seededRandom(20260908)
  const list = []
  for (let row = 0; row < n; row++) {
    for (let col = 0; col < n; col++) {
      const angle = rand() * Math.PI * 2
      const distance = 26 + rand() * 54
      const tx = Math.cos(angle) * distance
      const ty = Math.sin(angle) * distance
      const rot = (rand() - 0.5) * 50
      const delay = rand() * 0.12
      /* 四角切片补圆角（拼缝由外层圆角裁不出，逐角指定） */
      const r = 'var(--screen-radius-lg)'
      let borderRadius
      if (row === 0 && col === 0) borderRadius = `${r} 0 0 0`
      else if (row === 0 && col === n - 1) borderRadius = `0 ${r} 0 0`
      else if (row === n - 1 && col === 0) borderRadius = `0 0 0 ${r}`
      else if (row === n - 1 && col === n - 1) borderRadius = `0 0 ${r} 0`
      list.push({
        key: `${row}-${col}`,
        style: {
          'background-image': background,
          'background-size': `${n * 100}% ${n * 100}%`,
          'background-position': `${(col / (n - 1)) * 100}% ${(row / (n - 1)) * 100}%`,
          borderRadius,
          '--tx': `${tx.toFixed(1)}px`,
          '--ty': `${ty.toFixed(1)}px`,
          '--rot': `${rot.toFixed(1)}deg`,
          '--delay': `${delay.toFixed(2)}s`
        }
      })
    }
  }
  return list
})
</script>

<style scoped>
.shatter-image {
  display: grid;
  aspect-ratio: 1;
  overflow: visible;
  border-radius: var(--screen-radius-lg);
  cursor: pointer;
  user-select: none;
  -webkit-tap-highlight-color: transparent;
}

.shatter-image__tile {
  display: block;
  background-repeat: no-repeat;
  transition: transform 0.4s var(--screen-ease) var(--delay),
    opacity 0.4s var(--screen-ease) var(--delay);
  will-change: transform;
}

/* 复原路径：更慢 + 带回弹的缓动，碎片"落回原位" */
.shatter-image:not(.is-shattered) .shatter-image__tile {
  transition-duration: 0.65s;
  transition-timing-function: cubic-bezier(0.34, 1.35, 0.64, 1);
}

.is-shattered .shatter-image__tile {
  transform: translate(var(--tx), var(--ty)) rotate(var(--rot)) scale(0.86);
  opacity: 0.4;
}

@media (prefers-reduced-motion: reduce) {
  .shatter-image__tile {
    transition: none;
  }

  .is-shattered .shatter-image__tile {
    transform: none;
    opacity: 1;
  }
}
</style>
