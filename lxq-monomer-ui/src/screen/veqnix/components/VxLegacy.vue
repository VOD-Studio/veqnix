<template>
  <div class="screen-scope vx-legacy-scope" :class="{ dark: vxTheme.isDark }">
    <slot />
  </div>
</template>

<script setup>
import '../design/legacyBridge.css'
import { useVeqnixThemeStore } from '../store/veqnixTheme'

const vxTheme = useVeqnixThemeStore()
</script>
