<template>
  <div class="skeleton-block" :style="{ height }" aria-hidden="true">
    <span class="skeleton-block__tech-sweep"></span>
  </div>
</template>

<script setup>
defineProps({
  height: { type: String, default: '120px' }
})
</script>

<style scoped>
.skeleton-block {
  position: relative;
  overflow: hidden;
  border-radius: var(--screen-radius-md);
  background-color: var(--screen-bg-wash);
  background-image: linear-gradient(
    90deg,
    transparent 22%,
    rgba(252, 250, 245, 0.78) 38%,
    transparent 56%
  ), var(--screen-paper-noise);
  background-size: 400% 100%, 60px 60px;
  background-position: 100% 50%, 0 0;
  animation: skeleton-wave 1.4s ease infinite;
}

.skeleton-block__tech-sweep {
  display: none;
}

html:is(.portal-shell, .hr-editorial) .skeleton-block {
  background-image: none;
  animation: none;
}

@media (prefers-reduced-motion: no-preference) {
  html:is(.portal-shell, .hr-editorial) .skeleton-block__tech-sweep {
    position: absolute;
    inset: 0;
    display: block;
    background: linear-gradient(100deg, transparent 24%, color-mix(in srgb, var(--portal-accent) 16%, transparent) 50%, transparent 74%);
    animation: portal-skeleton-sweep 1.25s ease-in-out 4 backwards;
    transform: translateX(-110%);
  }

  @keyframes portal-skeleton-sweep {
    to { transform: translateX(110%); }
  }
}

@keyframes skeleton-wave {
  0% {
    background-position: 100% 50%, 0 0;
  }

  100% {
    background-position: 0 50%, 0 0;
  }
}

@media (max-width: 767px) {
  html.portal-shell[data-app-input] .skeleton-block {
    border-radius: 14px;
    background: var(--seg-track);
    box-shadow: inset 0 1px 1px var(--glass-card-border);
    & .skeleton-block__tech-sweep {
      background: linear-gradient(110deg, transparent 26%, var(--glass-card-border) 50%, transparent 74%);
      animation-duration: var(--motion-duration-1200ms);
    }
  }
  html.portal-shell[data-app-input]:is([data-ambient-paused], [data-ambient-inactive]) .skeleton-block__tech-sweep { animation: none; }
}
</style>
