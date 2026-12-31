<template>
  <div ref="shell" class="page-shell">
    <header class="page-shell__header" :data-scrolled="scrolled">
      <div class="page-shell__heading">
        <YunduAdminScene v-if="yundu" />
        <div class="page-shell__copy">
          <h1 class="page-shell__title" :aria-label="yundu ? title : undefined"><slot name="title" :title="title">{{ title }}</slot></h1>
          <p v-if="description || $slots.description" class="page-shell__description">
            <slot name="description">{{ description }}</slot>
          </p>
        </div>
        <div v-if="$slots.actions" class="page-shell__actions">
          <slot name="actions" />
        </div>
      </div>
      <div v-if="$slots.sticky" class="page-shell__sticky">
        <slot name="sticky" />
      </div>
    </header>
    <div ref="content" class="page-shell__content">
      <slot />
    </div>
  </div>
</template>

<script setup>
import { useYundu } from '@/screen/shared/theme/yundu'
import YunduAdminScene from '@/layout/components/YunduAdminScene.vue'
import { onActivated, onDeactivated, onMounted, onUnmounted, ref, watch } from 'vue'
import useSettingsStore from '@/store/modules/settings'

defineProps({
  title: { type: String, required: true },
  description: { type: String, default: '' }
})

const yundu = useYundu()
const settingsStore = useSettingsStore()
const shell = ref(null)
const content = ref(null)
const scrolled = ref(false)
let scrollTarget
let resizeObserver
let frame

function measureScroll() {
  const offset = scrollTarget === window ? window.scrollY : scrollTarget.scrollTop
  scrolled.value = offset > 8
}

function queueMeasure() {
  if (!scrollTarget || document.hidden || frame !== undefined) return
  frame = requestAnimationFrame(() => {
    frame = undefined
    measureScroll()
  })
}

function cancelMeasure() {
  if (frame === undefined) return
  cancelAnimationFrame(frame)
  frame = undefined
}

function updateVisibility() {
  if (document.hidden) cancelMeasure()
  else queueMeasure()
}

function connect() {
  if (!shell.value?.isConnected) return
  const main = shell.value.closest('.app-main')
  const target = main && settingsStore.fixedHeader ? main : window
  if (scrollTarget === target) return
  disconnect()
  scrollTarget = target
  scrollTarget.addEventListener('scroll', queueMeasure, { passive: true })
  document.addEventListener('visibilitychange', updateVisibility)
  resizeObserver = new ResizeObserver(queueMeasure)
  resizeObserver.observe(main ?? shell.value)
  resizeObserver.observe(content.value)
  queueMeasure()
}

function disconnect() {
  scrollTarget?.removeEventListener('scroll', queueMeasure)
  scrollTarget = undefined
  document.removeEventListener('visibilitychange', updateVisibility)
  resizeObserver?.disconnect()
  resizeObserver = undefined
  cancelMeasure()
}

onMounted(connect)
onActivated(connect)
onDeactivated(disconnect)
onUnmounted(disconnect)
watch(() => settingsStore.fixedHeader, connect, { flush: 'post' })
</script>

<style scoped>
:global(.app-main:not(.fixed-header + .app-main, .admin-workbench-fixed .app-main):has(.page-shell)) {
  overflow: clip;
}

.page-shell {
  --page-shell-gutter: 20px;
  min-width: 0;
}

.page-shell__header {
  position: sticky;
  top: 0;
  z-index: 10;
  display: grid;
  gap: 8px;
  padding: 12px var(--page-shell-gutter);
  border-bottom: 1px solid transparent;
  background: var(--admin-bg);
}

.page-shell__header[data-scrolled="true"] {
  border-bottom-color: var(--admin-divider);
}

.page-shell__heading,
.page-shell__actions,
.page-shell__sticky {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  min-width: 0;
}

.page-shell__heading {
  justify-content: space-between;
  gap: 8px 16px;
}

.page-shell__copy {
  min-width: 0;
  overflow-wrap: anywhere;
}

.page-shell__actions,
.page-shell__sticky {
  gap: 6px 8px;
}

.page-shell__actions > :deep(.el-button + .el-button),
.page-shell__sticky > :deep(.el-button + .el-button) {
  margin-inline-start: 0;
}

.page-shell__title {
  margin: 0;
  color: var(--admin-text);
  font-size: 22px;
  font-weight: 650;
  line-height: 1.3;
}

.page-shell__description {
  margin: 4px 0 0;
  color: var(--admin-muted);
  font-size: 13px;
  line-height: 1.5;
}

.page-shell__content {
  min-width: 0;
}

@media (max-width: 991px) {
  .page-shell {
    --page-shell-gutter: 12px;
  }

  .page-shell__header {
    padding-block: 9px;
  }

  .page-shell__title {
    font-size: 19px;
  }
}
</style>
