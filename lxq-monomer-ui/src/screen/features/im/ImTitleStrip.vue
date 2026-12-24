<template>
  <span v-if="visibleTitles.length" class="im-title-strip" aria-label="头衔">
    <span v-for="title in visibleTitles" :key="title.titleCode" class="im-title" :data-color="title.colorKey">
      <AppIcon v-if="title.iconKey" :name="title.iconKey" :size="9" />
      {{ title.titleName }}
    </span>
  </span>
</template>

<script setup>
import { computed } from 'vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import { isKnownTitle } from '@/screen/entities/im/appearance'
import './chat-appearance.css'

const props = defineProps({
  titles: { type: Array, default: () => [] },
  max: { type: Number, default: 3 }
})

const visibleTitles = computed(() => Array.isArray(props.titles)
  ? props.titles.filter(isKnownTitle).slice(0, Math.max(0, props.max))
  : [])
</script>
