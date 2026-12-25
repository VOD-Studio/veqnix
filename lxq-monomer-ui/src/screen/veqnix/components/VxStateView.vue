<template>
  <!-- 空状态 / 错误状态标准页（SPEC §6.7：200px 玻璃图标 + 一句话 + 1~2 按钮） -->
  <div class="vx-state">
    <div class="vx-state__art">
      <VxGlassIcon :name="icon" :size="iconSize" />
    </div>
    <h2 class="vx-headline vx-state__title">{{ title }}</h2>
    <p v-if="desc" class="vx-callout vx-state__desc">{{ desc }}</p>
    <div v-if="primaryLabel || secondaryLabel || $slots.actions" class="vx-state__actions">
      <slot name="actions">
        <button v-if="primaryLabel" type="button" class="vx-btn-solid" @click="emit('primary')">
          {{ primaryLabel }}
        </button>
        <button v-if="secondaryLabel" type="button" class="vx-btn-soft lg" @click="emit('secondary')">
          {{ secondaryLabel }}
        </button>
      </slot>
    </div>
    <slot />
  </div>
</template>

<script setup>
import VxGlassIcon from './VxGlassIcon.vue'

defineProps({
  icon: { type: String, default: 'chat' },
  iconSize: { type: Number, default: 160 },
  title: { type: String, required: true },
  desc: { type: String, default: '' },
  primaryLabel: { type: String, default: '' },
  secondaryLabel: { type: String, default: '' }
})

const emit = defineEmits(['primary', 'secondary'])
</script>

<style scoped>
.vx-state {
  display: flex;
  flex-direction: column;
  align-items: center;
  text-align: center;
  padding: 56px 24px 32px;
}

.vx-state__art {
  margin-bottom: 24px;
}

.vx-state__title {
  margin: 0 0 8px;
}

.vx-state__desc {
  margin: 0 0 28px;
  color: var(--sub);
  max-width: 280px;
}

.vx-state__actions {
  display: flex;
  flex-direction: column;
  gap: 12px;
  width: 100%;
  max-width: 260px;
}

.vx-state__actions > button {
  width: 100%;
}
</style>
