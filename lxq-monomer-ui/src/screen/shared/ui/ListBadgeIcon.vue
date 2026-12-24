<template>
  <span class="list-badge-icon" aria-hidden="true" :style="{ backgroundPosition: positions[name] }"></span>
</template>

<script>
// 4 列 × 3 行，每个 112px 单元含透明留白，28px 下可覆盖 4 倍屏。
const positions = {
  assistant: '0 0', settings: '33.333% 0', appearance: '66.667% 0', privacy: '100% 0',
  terms: '0 50%', about: '33.333% 50%', profile: '66.667% 50%', security: '100% 50%',
  notifications: '0 100%', updates: '33.333% 100%', services: '66.667% 100%', update: '100% 100%'
}
</script>

<script setup>
defineProps({
  name: { type: String, required: true, validator: value => Object.hasOwn(positions, value) }
})
</script>

<style scoped>
@media (max-width: 767px) {
  html.portal-shell[data-app-input] .list-badge-icon {
    display: block;
    flex: none;
    width: 28px;
    height: 28px;
    background: url('/img/service-icons/badges.webp') no-repeat;
    background-size: 400% 300%;
    filter: var(--glass-art-filter) drop-shadow(0 2px 2px rgba(74, 116, 195, .14));
  }
}
</style>
