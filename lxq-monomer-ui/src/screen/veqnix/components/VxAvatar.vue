<template>
  <span class="vx-avatar" :class="{ 'is-floating': floating }" :style="boxStyle">
    <img v-if="resolved && !broken" :src="resolved" :alt="name" @error="broken = true" />
    <span v-else class="vx-avatar__initial" :style="initialStyle">{{ initial }}</span>
    <span v-if="online" class="vx-avatar__dot" aria-label="在线"></span>
  </span>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { resolveAvatarUrl } from '@/screen/shared/media/avatarUrl'

const props = defineProps({
  src: { type: String, default: '' },
  name: { type: String, default: '' },
  size: { type: Number, default: 44 },
  online: { type: Boolean, default: false },
  floating: { type: Boolean, default: false }
})

const broken = ref(false)
watch(() => props.src, () => { broken.value = false })

const resolved = computed(() => resolveAvatarUrl(props.src || ''))
const initial = computed(() => {
  const s = String(props.name || '?').trim()
  return s ? s.slice(0, 1).toUpperCase() : '?'
})

const boxStyle = computed(() => ({
  width: `${props.size}px`,
  height: `${props.size}px`
}))

const initialStyle = computed(() => ({
  fontSize: `${Math.max(12, Math.round(props.size * 0.4))}px`
}))
</script>

<style scoped>
.vx-avatar {
  position: relative;
  display: inline-flex;
  flex: none;
  border-radius: 50%;
  background: var(--btn);
  color: var(--btnT);
  align-items: center;
  justify-content: center;
  user-select: none;
}

.vx-avatar.is-floating {
  box-shadow: var(--vx-sh-avatar);
}

.vx-avatar img {
  width: 100%;
  height: 100%;
  border-radius: 50%;
  object-fit: cover;
  display: block;
}

.vx-avatar__initial {
  font-weight: 600;
  line-height: 1;
}

.vx-avatar__dot {
  position: absolute;
  right: 0;
  bottom: 0;
  width: 11px;
  height: 11px;
  border-radius: 50%;
  background: var(--ok);
  box-shadow: 0 0 0 2px var(--bg);
}
</style>
