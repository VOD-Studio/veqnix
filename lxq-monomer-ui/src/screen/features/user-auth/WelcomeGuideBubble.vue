<template>
  <aside class="profile-guide" :class="{ 'profile-guide--floating': floating }" :aria-labelledby="titleId">
    <div class="profile-guide__title">
      <AppIcon name="sparkles" :size="17" aria-hidden="true" />
      <strong :id="titleId">{{ title }}</strong>
    </div>
    <p :id="hintId">{{ hint }}</p>
    <div class="profile-guide__actions">
      <button type="button" class="profile-guide__skip" @click="$emit('dismiss')">跳过</button>
      <slot />
    </div>
  </aside>
</template>

<script setup>
import { useId } from 'vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'

defineProps({
  floating: Boolean,
  hint: { type: String, required: true },
  title: { type: String, required: true },
  hintId: { type: String, required: true }
})
defineEmits(['dismiss'])
const titleId = useId()
</script>

<style scoped>
.profile-guide {
  --guide-border: var(--portal-line, var(--screen-border-color));
  --guide-surface: var(--portal-surface, var(--screen-bg-card));
  --guide-accent: var(--portal-accent, var(--screen-color-primary));
  position: relative;
  box-sizing: border-box;
  width: min(100%, 310px);
  margin-block: 8px 14px;
  padding: 13px 14px 10px;
  color: var(--portal-text, var(--screen-text-primary));
  background: var(--guide-surface);
  border: 1px solid var(--guide-border);
  border-radius: 9px;
  box-shadow: var(--screen-shadow-subtle);
  font-family: var(--portal-sans, var(--screen-font-sans));
  text-align: start;
}
.profile-guide--floating {
  position: absolute;
  z-index: 2;
  inset-block-start: calc(100% + 10px);
  inset-inline-end: 0;
  width: min(310px, calc(100vw - 28px));
  margin: 0;
  box-shadow: var(--screen-shadow-md, 0 8px 24px #191b1f26);
}
.profile-guide::before {
  position: absolute;
  inset-block-start: -5px;
  inset-inline-start: 21px;
  width: 9px;
  height: 9px;
  content: '';
  transform: rotate(45deg);
  border-block-start: 1px solid var(--guide-border);
  border-inline-start: 1px solid var(--guide-border);
  background: var(--guide-surface);
}
.profile-guide--floating::before { inset-inline: auto 14px; }
.profile-guide__title { display: flex; gap: 7px; align-items: center; }
.profile-guide__title > svg { flex: none; color: var(--guide-accent); }
.profile-guide__title strong { min-width: 0; overflow-wrap: anywhere; }
.profile-guide p {
  margin: 6px 0 8px;
  color: var(--portal-muted, var(--screen-text-secondary));
  font-size: .83rem;
  line-height: 1.55;
}
.profile-guide__actions { display: flex; flex-wrap: wrap; gap: 6px 10px; justify-content: flex-end; }
.profile-guide__skip,
.profile-guide__actions :deep(.profile-guide__next) {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-height: 44px;
  padding: 0 11px;
  border: 1px solid transparent;
  border-radius: 6px;
  font-size: .82rem;
  text-decoration: none;
  cursor: pointer;
}
.profile-guide__skip { color: var(--portal-muted, var(--screen-text-secondary)); }
.profile-guide__skip:hover { color: var(--portal-text, var(--screen-text-primary)); }
.profile-guide__actions :deep(.profile-guide__next) {
  background: var(--screen-ink-charcoal);
  color: var(--screen-text-on-primary);
}
.profile-guide__actions :deep(.profile-guide__next:hover) { background: var(--screen-ink-deep); }
.profile-guide__skip:focus-visible,
.profile-guide__actions :deep(.profile-guide__next:focus-visible) { outline: 2px solid var(--guide-accent); outline-offset: 2px; }
</style>
