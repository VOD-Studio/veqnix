<template>
  <div class="release-body" :class="{ 'release-body--compact': compact }">
    <p v-if="note.summary" class="release-body__summary">{{ note.summary }}</p>
    <div v-for="(section, index) in sections" :key="index" class="release-body__group" :data-type="section.type">
      <h4 class="release-body__label">{{ section.title }}</h4>
      <ul class="release-body__items">
        <li v-for="(item, itemIndex) in section.items" :key="itemIndex" class="release-body__item">{{ item }}</li>
      </ul>
    </div>
    <p v-if="!sections.length" class="release-body__empty">本次更新没有更多说明</p>
  </div>
</template>

<script setup>
import { computed } from 'vue'

const props = defineProps({
  note: { type: Object, required: true },
  compact: { type: Boolean, default: false }
})
const sections = computed(() => (props.note.sections || []).filter((section) => section.items?.length))
</script>

<style scoped>
.release-body {
  display: grid;
  gap: 16px;
  color: var(--screen-text-regular);
  font-size: var(--screen-font-sm);
  line-height: 1.75;
  overflow-wrap: anywhere;
}

.release-body--compact { gap: 12px; }

.release-body__summary {
  display: -webkit-box;
  overflow: hidden;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 3;
}

.release-body--compact .release-body__summary { display: block; }

.release-body__group {
  --release-section-color: var(--screen-text-secondary);
  position: relative;
  padding-inline-start: 16px;
  border-inline-start: 1px solid var(--screen-border-color);
}

.release-body__group[data-type='feature'] { --release-section-color: var(--screen-color-cinnabar); }
.release-body__group[data-type='improve'] { --release-section-color: var(--screen-color-indigo); }
.release-body__group[data-type='fix'] { --release-section-color: var(--screen-text-regular); }
.release-body__group[data-type='security'] { --release-section-color: var(--screen-color-warning); }

.release-body__group::before {
  position: absolute;
  inset-block-start: .55em;
  inset-inline-start: -4px;
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: var(--release-section-color);
  content: '';
}

.release-body__label {
  margin: 0 0 4px;
  color: var(--release-section-color);
  font-size: var(--screen-font-xs);
  font-weight: 700;
  letter-spacing: .09em;
}

.release-body__items { margin: 0; padding: 0; list-style: none; }
.release-body__item { display: flex; gap: 8px; }
.release-body__item::before { flex: none; color: var(--screen-text-secondary); content: '–'; }
.release-body__empty { color: var(--screen-text-secondary); }
</style>
