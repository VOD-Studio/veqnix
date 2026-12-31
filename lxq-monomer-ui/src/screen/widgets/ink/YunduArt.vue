<template>
  <span class="yundu-art" :class="{ 'yundu-art--mark': mark }" :style="tile" aria-hidden="true"></span>
</template>

<script>
const scenes = 'bamboo pavilion lotus mountain moon bridge crane waterfall boats river plum chess tea guqin books willow pagoda pine'.split(' ')
const marks = 'case talk form download brush boat music game letter book fan tea hall crane scroll cat'.split(' ')
</script>

<script setup>
import { computed } from 'vue'
const props = defineProps({ scene: { type: String, default: 'mountain' }, mark: String })
const tile = computed(() => {
  if (props.mark) {
    const id = Math.max(0, marks.indexOf(props.mark))
    return { '--yd-x': [4.6,35.25,66.1,96.45][id % 4] + '%', '--yd-y': [4.6,35.2,66.5,97][id >> 2] + '%' }
  }
  const id = Math.max(0, scenes.indexOf(props.scene))
  return {
    '--yd-scene': id < 9 ? 'url(/images/yundu/a.webp)' : 'url(/images/yundu/b.webp)',
    '--yd-x': id % 3 * 50 + '%', '--yd-y': (Math.floor(id / 3) % 3) * 50 + '%'
  }
})
</script>

<style scoped>
.yundu-art {
  display: inline-block;
  pointer-events: none;
  flex: none;
  width: 100%;
  aspect-ratio: 3/2;
  overflow: hidden;
  container-type: size;
  mix-blend-mode: multiply;
  vertical-align: middle;
}
.yundu-art::before {
  content: '';
  position: relative;
  display: block;
  top: 50%;
  transform: translateY(-50%);
  width: min(100cqw,150cqh);
  aspect-ratio: 3/2;
  margin: auto;
  background: var(--yd-scene) var(--yd-x) var(--yd-y) / 300% 300% no-repeat;
  mask-image: linear-gradient(90deg,transparent,#000 5%,#000 95%,transparent), linear-gradient(transparent,#000 8%,#000 92%,transparent);
  mask-composite: intersect;
}
.yundu-art--mark { width: 1.6em; aspect-ratio: 1; }
.yundu-art--mark::before {
  width: min(100cqw,100cqh);
  aspect-ratio: 1;
  background: url('/images/yundu/marks.webp') var(--yd-x) var(--yd-y) / 462% 462% no-repeat;
  mask-image: none;
}
html[data-resolved-appearance=dark] .yundu-art { mix-blend-mode: screen; }
html[data-resolved-appearance=dark] .yundu-art::before { filter: invert(.99) grayscale(.45) sepia(.18) contrast(1.1); }
</style>
