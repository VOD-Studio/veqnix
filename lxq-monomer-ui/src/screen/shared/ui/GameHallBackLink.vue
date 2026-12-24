<template>
  <nav class="hall-back" aria-label="大厅导航">
    <RouterLink class="hall-back__link" to="/game">
      <AppIcon name="arrow-left" :size="15" />
      <span>返回游戏中心</span>
    </RouterLink>
  </nav>
</template>

<script setup>
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
</script>

<style scoped>
.hall-back {
  display: flex;
  margin-bottom: 12px;
  align-items: center;
}

.hall-back__link {
  display: inline-flex;
  min-height: 44px;
  padding: 0 14px;
  align-items: center;
  gap: 8px;
  color: var(--screen-text-secondary);
  background: var(--screen-bg-card);
  border: 1px solid var(--screen-border-color);
  border-radius: 999px;
  font-size: 13px;
  font-weight: 650;
  text-decoration: none;
}

.hall-back__link:hover {
  color: var(--screen-text-primary);
  background: var(--screen-bg-soft);
  border-color: var(--portal-accent, var(--screen-border-focus));
}

.hall-back__link:focus-visible {
  outline: 2px solid var(--screen-border-focus);
  outline-offset: 2px;
}

html[data-portal-theme='tech'] .hall-back__link { border-radius: 8px; }

@media (prefers-reduced-motion: no-preference) {
  .hall-back__link svg { transition: transform 170ms ease; }
  .hall-back__link:is(:hover, :focus-visible) svg { transform: translateX(-3px); }
}

@media (max-width: 520px) {
  .hall-back { margin-bottom: 9px; }
}
</style>
