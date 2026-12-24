<template>
  <img
    class="app-logo"
    :src="portalLogo"
    :width="size"
    :height="size"
    alt="云门户"
  />
</template>

<script setup>
import { portalLogo } from '@/screen/shared/brand'

defineProps({
  size: { type: Number, default: 32 }
})
</script>

<style scoped>
.app-logo {
  display: inline-block;
  flex-shrink: 0;
  border-radius: 23%;
  object-fit: cover;
  user-select: none;
}
</style>
