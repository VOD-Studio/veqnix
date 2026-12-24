<template>
  <section class="app-card">
    <header v-if="title || $slots.extra" class="app-card__header">
      <h2 class="app-card__title">{{ title }}</h2>
      <div class="app-card__extra">
        <slot name="extra" />
      </div>
    </header>
    <div class="app-card__body">
      <slot />
    </div>
  </section>
</template>

<script setup>
defineProps({
  title: { type: String, default: '' }
})
</script>

<style scoped>
.app-card {
  background-color: var(--screen-bg-card);
  background-image: var(--screen-paper-noise);
  border: 1px solid var(--screen-border-hairline);
  border-radius: var(--screen-radius-md);
  box-shadow: var(--screen-shadow-card);
}
.app-card__header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: var(--screen-space-md); /* 面板留白 15px */
  border-bottom: 1px solid var(--screen-border-color-light);
}

.app-card__title {
  font-size: var(--screen-font-md);
  font-weight: 600;
}

.app-card__body {
  padding: var(--screen-space-md);
}
</style>
