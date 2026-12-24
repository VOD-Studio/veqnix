<template>
  <div
    ref="surface"
    class="image-reveal"
    data-image-reveal
    :data-image-state="state"
    :data-image-in-view="inView || undefined"
    :style="{ '--image-ratio': ratio }"
    :aria-busy="state === 'loading' || undefined"
  >
    <div v-if="state === 'idle' || state === 'loading'" class="image-reveal__placeholder" data-image-placeholder>
      <SkeletonBlock height="100%" />
    </div>
    <div v-else-if="state === 'error'" class="image-reveal__fallback">
      <slot name="fallback">图片无法加载</slot>
    </div>

    <svg v-if="reveal === 'tech'" class="image-reveal__definitions" width="0" height="0" aria-hidden="true" focusable="false">
      <defs>
        <clipPath :id="clipId" clipPathUnits="objectBoundingBox">
          <rect v-for="cell in cells" :key="cell.index" :x="cell.x" :y="cell.y" width=".25" height=".25"
                :style="{ '--tile-delay': cell.delay }" class="image-reveal__tile" />
        </clipPath>
      </defs>
    </svg>

    <img
      v-if="requested && src"
      :key="src"
      ref="photo"
      v-shared="shared"
      :src="src"
      :alt="alt"
      :style="{ objectFit: fit, '--image-grid': `url(#${clipId})` }"
      class="image-reveal__photo"
      data-image-photo
      :data-reveal="reveal || undefined"
      :aria-hidden="state !== 'loaded' || undefined"
      decoding="async"
      draggable="false"
      @load="onLoad"
      @error="onError"
      @animationend.self="reveal = ''"
    />
  </div>
</template>

<script setup>
import { computed, onMounted, ref, useId, watch } from 'vue'
import { useIntersectionObserver, usePreferredReducedMotion } from '@vueuse/core'
import { useThemeStore } from '@/screen/app/store/theme'
import { useSharedIntent } from '@/screen/shared/motion/viewTransition/intent'
import { vShared } from '@/screen/shared/motion/viewTransition/sharedElement'
import SkeletonBlock from './SkeletonBlock.vue'

const props = defineProps({
  src: { type: String, default: '' },
  alt: { type: String, default: '' },
  ratio: { type: [Number, String], default: 1 },
  fit: { type: String, default: 'cover' },
  shared: { type: Object, default: null }
})
const emit = defineEmits(['load', 'error'])
const surface = ref(null)
const photo = ref(null)
const requested = ref(false)
const inView = ref(false)
const state = ref(props.src ? 'idle' : 'error')
const reveal = ref('')
const theme = useThemeStore()
const motion = usePreferredReducedMotion()
const activeIntent = useSharedIntent()
const clipId = `image-reveal-${useId()}`

const cells = Array.from({ length: 16 }, (_, index) => {
  const column = index % 4
  const row = Math.floor(index / 4)
  return { index, x: column / 4, y: row / 4, delay: `${(column + row) * 22}ms` }
})

const isShared = computed(() => {
  const intent = activeIntent.value
  const candidate = props.shared
  return Boolean(intent && candidate && !candidate.optOut && intent.name === candidate.name &&
    intent.id === String(candidate.id) && (candidate.instance == null || intent.instance === String(candidate.instance)))
})

function requestImage() {
  if (requested.value) return
  requested.value = true
  if (props.src) state.value = 'loading'
}

const { isSupported } = useIntersectionObserver(surface, ([entry]) => {
  inView.value = Boolean(entry?.isIntersecting)
  if (inView.value) requestImage()
  else reveal.value = ''
}, { threshold: 0 })

onMounted(() => {
  if (isSupported.value) return
  inView.value = true
  requestImage()
})

// A shared snapshot may wait for its destination image before intersection callbacks run.
watch(isShared, (active) => {
  if (!active) return
  reveal.value = ''
  requestImage()
}, { immediate: true })

watch(() => props.src, (src) => {
  requested.value = false
  reveal.value = ''
  state.value = src ? 'idle' : 'error'
  if (inView.value || isShared.value) requestImage()
}, { flush: 'sync' })

watch([motion, () => theme.theme], () => { reveal.value = '' })

function onLoad(event) {
  if (event.currentTarget !== photo.value) return
  state.value = 'loaded'
  if (inView.value && motion.value !== 'reduce' && !isShared.value) reveal.value = theme.theme
  emit('load', event)
}

function onError(event) {
  if (event.currentTarget !== photo.value) return
  state.value = 'error'
  reveal.value = ''
  emit('error', event)
}
</script>

<style scoped>
.image-reveal {
  position: relative;
  width: 100%;
  aspect-ratio: var(--image-ratio, 1);
  overflow: hidden;
  background: var(--screen-bg-wash);
}

.image-reveal__placeholder,
.image-reveal__fallback,
.image-reveal__photo {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
}

.image-reveal__placeholder :deep(.skeleton-block) {
  border-radius: 0;
  background-image: none;
  animation: none;
}

.image-reveal__placeholder :deep(.skeleton-block__tech-sweep) {
  display: none;
  animation: none;
}

.image-reveal__fallback {
  display: grid;
  place-items: center;
  color: var(--screen-text-secondary);
  font-size: var(--screen-font-xs);
}

.image-reveal__definitions { position: absolute; }
.image-reveal__photo { display: block; opacity: 0; }
.image-reveal[data-image-state='loaded'] .image-reveal__photo { opacity: 1; }

@media (prefers-reduced-motion: no-preference) {
  .image-reveal[data-image-state='loading'] {
    background: var(--screen-bg-page);
  }

  .image-reveal[data-image-state='loading'][data-image-in-view] .image-reveal__placeholder {
    animation: image-skeleton-breathe 1.8s ease-in-out infinite;
  }

  .image-reveal__photo[data-reveal='ink'] {
    mask-image: radial-gradient(ellipse, #000 31%, rgb(0 0 0 / 78%) 47%, transparent 73%);
    mask-repeat: no-repeat;
    mask-position: 50% 54%;
    animation: image-ink-reveal 450ms var(--motion-ease, ease-out) both;
  }

  .image-reveal__photo[data-reveal='tech'] {
    clip-path: var(--image-grid);
    animation: image-grid-reveal 450ms var(--motion-ease, ease-out) both;
  }

  html[data-portal-theme='porcelain'] .image-reveal__photo[data-reveal='porcelain'] {
    animation: image-porcelain-reveal var(--motion-duration-180ms) var(--motion-ease-standard) both;
  }

  .image-reveal__tile {
    transform-box: fill-box;
    transform-origin: center;
    animation: image-tile-reveal 300ms var(--motion-ease, ease-out) var(--tile-delay) both;
  }

  @keyframes image-skeleton-breathe {
    0%, 100% { opacity: 1; }
    50% { opacity: .55; }
  }

  @keyframes image-ink-reveal {
    from { opacity: .28; mask-size: 41% 40%; }
    to { opacity: 1; mask-size: 430% 430%; }
  }

  @keyframes image-grid-reveal { from { opacity: .45; } }

  @keyframes image-porcelain-reveal { from { opacity: .45; } }

  @keyframes image-tile-reveal {
    from { transform: scale(.18); }
    to { transform: none; }
  }
}
</style>
