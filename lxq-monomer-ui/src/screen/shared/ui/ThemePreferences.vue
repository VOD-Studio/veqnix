<template>
  <div class="theme-preferences">
    <div>
      <p class="theme-preferences__label">配色</p>
      <AppSegmented label="配色" :items="PORTAL_THEMES" :model-value="theme.theme" equal
                    :variant="theme.isTech ? 'line' : 'ink'" @update:model-value="setScheme" />
    </div>
    <div>
      <p class="theme-preferences__label">明暗</p>
      <AppSegmented label="明暗" :items="modes" :model-value="theme.isTech ? 'dark' : theme.appearance" equal
                    :variant="theme.isTech ? 'line' : 'ink'" @update:model-value="setAppearance" />
      <p v-if="theme.isTech" class="theme-preferences__hint">科技终端固定为深色视图，切换回轻白或水墨后可自由调整明暗。</p>
    </div>
  </div>
</template>

<script setup>
import { computed } from 'vue'
import { useThemeStore } from '@/screen/app/store/theme'
import { PORTAL_THEMES } from '@/screen/shared/theme/appearance'
import AppSegmented from './AppSegmented.vue'

const theme = useThemeStore()
const appearanceModes = [
  { value: 'light', label: '浅色' },
  { value: 'dark', label: '深色' },
  { value: 'system', label: '跟随系统' }
]
const modes = computed(() => appearanceModes.map((option) => ({ ...option, disabled: theme.isTech })))

function setScheme(value, button) {
  theme.setThemeAnimated(value, { currentTarget: button })
}

function setAppearance(value, button) {
  theme.setAppearanceAnimated(value, { currentTarget: button })
}
</script>

<style scoped>
.theme-preferences {
  display: grid;
  gap: 10px;
  margin: 4px 4px 6px;
  padding: 6px;
}

.theme-preferences__label {
  margin: 0 0 4px;
  color: var(--portal-text, var(--el-text-color-primary, var(--screen-text-primary)));
  font-size: 13px;
  font-weight: 600;
}

.theme-preferences__hint {
  margin: 5px 0 0;
  color: var(--portal-muted, var(--el-text-color-regular, var(--screen-text-secondary)));
  font-size: 12px;
}

:global(html.admin-editorial-shell .theme-preferences .app-segmented__item) {
  font: inherit;
  font-size: 13px;
  border: 0;
  background: transparent;
  cursor: pointer;
}

:global(html.admin-editorial-shell .theme-preferences) {
  --screen-bg-soft: var(--admin-header);
  --screen-bg-card: var(--admin-surface);
  --screen-color-accent: var(--admin-accent);
  --screen-color-accent-soft: var(--admin-selected);
  --screen-text-secondary: var(--admin-muted);
}

:global(html.admin-editorial-shell .theme-preferences .app-segmented__item:focus-visible) {
  outline: 2px solid var(--admin-accent);
}
</style>
