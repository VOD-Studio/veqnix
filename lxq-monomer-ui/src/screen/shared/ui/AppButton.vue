<template>
  <button
    class="app-button"
    :class="[`app-button--${type}`, { 'is-loading': loading, 'is-block': block }]"
    :type="nativeType"
    :disabled="disabled || loading"
    :aria-busy="loading"
  >
    <span v-if="loading" class="app-button__loading-bars" aria-hidden="true">
      <i></i><i></i><i></i>
    </span>
    <slot />
  </button>
</template>

<script setup>
defineProps({
  type: {
    type: String,
    default: 'primary',
    validator: (v) => ['primary', 'plain', 'danger'].includes(v)
  },
  nativeType: { type: String, default: 'button' },
  disabled: { type: Boolean, default: false },
  loading: { type: Boolean, default: false },
  block: { type: Boolean, default: false }
})
</script>

<style scoped>
.app-button {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: var(--screen-space-sm);
  min-height: var(--screen-touch-min); /* 触控目标 ≥44px */
  padding: 0 var(--screen-space-lg);
  border-radius: var(--screen-radius-md);
  font-size: var(--screen-font-sm);
  transition: background var(--screen-transition-fast), color var(--screen-transition-fast);
}

.app-button--primary {
  background: var(--screen-ink-charcoal);
  color: var(--screen-text-on-primary);
  box-shadow: 0 2px 6px rgba(26, 26, 26, 0.18);
  transition: background var(--screen-transition-fast),
              transform var(--screen-transition-fast),
              box-shadow var(--screen-transition-fast);
}

.app-button--primary:hover:not(:disabled) {
  background: var(--screen-ink-deep);
  transform: translateY(-1px);
  box-shadow: 0 4px 12px rgba(26, 26, 26, 0.22);
}

.app-button--primary:active:not(:disabled) {
  background: #0d0d0d;
  transform: translateY(1px) scale(0.99);
}

.app-button--plain {
  background-color: var(--screen-bg-card);
  background-image: var(--screen-paper-noise);
  color: var(--screen-text-regular);
  border: 1px solid var(--screen-border-color);
  transition: border-color var(--screen-transition-fast),
              box-shadow var(--screen-transition-fast);
}

.app-button--plain:hover:not(:disabled) {
  border-color: var(--screen-ink-charcoal);
  color: var(--screen-ink-charcoal);
  box-shadow: var(--screen-shadow-subtle);
}

.app-button--danger {
  background: var(--screen-color-cinnabar);
  color: var(--screen-text-on-primary);
  box-shadow: 0 2px 8px rgba(179, 52, 42, 0.3);
}

.app-button--danger:hover:not(:disabled) {
  background: var(--screen-color-cinnabar-hover);
  transform: translateY(-1px);
  box-shadow: 0 4px 14px rgba(179, 52, 42, 0.4);
}
.app-button:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

.app-button.is-block {
  width: 100%;
}

.app-button__loading-bars {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  height: 14px;
}

.app-button__loading-bars i {
  width: 3px;
  height: 7px;
  background: currentColor;
  border-radius: 2px;
  animation: app-loading-wave var(--motion-duration-900ms) var(--motion-ease-standard-in-out) infinite;
}

.app-button__loading-bars i:nth-child(2) { animation-delay: var(--motion-duration-120ms); }
.app-button__loading-bars i:nth-child(3) { animation-delay: var(--motion-duration-240ms); }

@media (prefers-reduced-motion: reduce) {
  .app-button__loading-bars i { animation: none; }
}

@keyframes app-loading-wave {
  0%, 100% { opacity: 0.35; transform: scaleY(0.65); }
  50% { opacity: 1; transform: scaleY(1.2); }
}

@media (max-width: 767px) {
  html.portal-shell[data-app-input] :is(.screen-scope, .portal-overlay) .app-button {
    min-width: 44px;
    min-height: 48px;
    border-radius: 24px;
    font-family: var(--ark-sans);
    font-weight: 600;
    &:hover:not(:disabled), &:active:not(:disabled) { transform: none; }
    &.app-button--primary, &.app-button--primary:is(:hover, :active):not(:disabled) {
      color: var(--onbrand);
      background: var(--glass-primary);
      box-shadow: var(--glass-primary-shadow);
      border: 0;
    }
    &.app-button--plain { background: var(--glass-card-bg); color: var(--ink); border-color: var(--line); }
    &.app-button--danger, &.app-button--danger:hover:not(:disabled) { background: #bb3d50; color: white; }
    & .app-button__loading-bars i { animation: none; }
    & .app-button__loading-bars i:nth-child(2) { height: 12px; }
    @media (prefers-reduced-motion: no-preference) {
      transition: transform var(--motion-duration-360ms) var(--motion-ark-ease-jelly),
                  box-shadow var(--motion-duration-180ms) var(--motion-ark-ease);
      &:active:not(:disabled) {
        transform: scale(.96);
        box-shadow: inset 0 1px 3px rgba(20, 45, 98, .18);
        transition-duration: var(--motion-duration-90ms);
        transition-timing-function: var(--motion-ark-ease-press);
      }
      & .app-button__loading-bars { animation: app-loading-wave var(--motion-duration-900ms) var(--motion-ease-standard-in-out) 4; }
    }
  }
}
</style>
