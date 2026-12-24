<template>
  <AppIcon class="dock-icon" :name="iconName" :size="24" :stroke-width="1.8" :variant="active ? 'filled' : 'line'" />
</template>

<script setup>
import { computed } from 'vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'

const props = defineProps({
  tab: { type: String, default: 'Home' },
  active: { type: Boolean, default: false }
})

const TAB_ICONS = {
  Home: 'home',
  PortalForum: 'file',
  PortalChat: 'message',
  PortalGame: 'gamepad',
  UserCenter: 'user'
}

const iconName = computed(() => TAB_ICONS[props.tab] || 'home')
</script>

<style scoped>
@media (max-width: 767px) {
  html.portal-shell[data-app-input] .site-header__dock .dock-icon.app-icon--filled {
    fill: url(#portal-dock-tint) currentColor;
  }
}
</style>
