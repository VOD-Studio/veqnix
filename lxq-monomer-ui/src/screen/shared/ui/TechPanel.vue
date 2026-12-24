<template>
  <section class="tech-panel" :class="{ 'is-featured': featured }">
    <div class="tech-panel__inner">
      <header v-if="title || $slots.extra" class="tech-panel__header">
        <h2 v-if="title" class="tech-panel__title">{{ title }}</h2>
        <div v-if="$slots.extra" class="tech-panel__extra">
          <slot name="extra" />
        </div>
      </header>
      <div class="tech-panel__body">
        <slot />
      </div>
    </div>
  </section>
</template>

<script setup>
defineProps({
  title: {
    type: String,
    default: ''
  },
  featured: {
    type: Boolean,
    default: false
  }
})
</script>

<style>
.screen-scope .tech-panel {
  --tech-panel-cut: 15px;
  position: relative;
  isolation: isolate;
  padding: 1px;
  background: rgba(0, 228, 255, 0.45);
  clip-path: polygon(var(--tech-panel-cut) 0, 100% 0, 100% calc(100% - var(--tech-panel-cut)), calc(100% - var(--tech-panel-cut)) 100%, 0 100%, 0 var(--tech-panel-cut));
  filter: drop-shadow(0 0 10px rgba(0, 228, 255, 0.24));
}

.screen-scope .tech-panel::before {
  position: absolute;
  inset: 0;
  z-index: -1;
  content: '';
  background: linear-gradient(135deg, rgba(190, 248, 255, 0.58), transparent 28%, transparent 72%, rgba(0, 122, 255, 0.44));
  opacity: 0.42;
}

.screen-scope .tech-panel:hover::before,
.screen-scope .tech-panel.is-featured::before {
  opacity: 0.72;
}

.screen-scope .tech-panel.is-featured {
  filter: drop-shadow(0 0 13px rgba(0, 228, 255, 0.3));
}

.screen-scope .tech-panel__inner {
  position: relative;
  z-index: 1;
  min-height: 100%;
  color: var(--screen-text-regular);
  background:
    linear-gradient(135deg, rgba(0, 228, 255, 0.055), transparent 38%),
    var(--screen-bg-card);
  clip-path: inherit;
  box-shadow: inset 0 0 28px rgba(0, 228, 255, 0.05);
}

.screen-scope .tech-panel__inner::before,
.screen-scope .tech-panel__inner::after {
  position: absolute;
  z-index: 3;
  width: 10px;
  height: 10px;
  content: '';
  pointer-events: none;
}

.screen-scope .tech-panel__inner::before {
  top: 7px;
  left: 7px;
  border-top: 2px solid var(--screen-color-cinnabar);
  border-left: 2px solid var(--screen-color-cinnabar);
}

.screen-scope .tech-panel__inner::after {
  right: 7px;
  bottom: 7px;
  border-right: 2px solid var(--screen-color-cinnabar);
  border-bottom: 2px solid var(--screen-color-cinnabar);
}

.screen-scope .tech-panel__header {
  display: flex;
  align-items: center;
  min-height: 40px;
  padding: 0 16px;
  background: linear-gradient(90deg, rgba(0, 228, 255, 0.28), rgba(0, 122, 255, 0.06) 55%, transparent);
  border-bottom: 1px solid rgba(0, 228, 255, 0.5);
  box-shadow: 0 5px 16px rgba(0, 228, 255, 0.04);
}

.screen-scope .tech-panel__title {
  display: flex;
  align-items: center;
  gap: 9px;
  margin: 0;
  color: var(--screen-text-primary);
  font-size: 14px;
  font-weight: 600;
  letter-spacing: 0.08em;
}

.screen-scope .tech-panel__title::before {
  content: '>>>';
  color: var(--screen-color-cinnabar);
  font-family: var(--screen-font-numeric);
  font-size: 12px;
  letter-spacing: -2px;
  text-shadow: 0 0 8px rgba(0, 228, 255, 0.72);
}

.screen-scope .tech-panel__extra {
  margin-left: auto;
  color: var(--screen-color-cinnabar);
  font-family: var(--screen-font-numeric);
  font-size: 11px;
  letter-spacing: 0.06em;
}

.screen-scope .tech-panel__body {
  padding: 16px;
}

@media (max-width: 767.98px) {
  .screen-scope .tech-panel { --tech-panel-cut: 10px; }
}

</style>
