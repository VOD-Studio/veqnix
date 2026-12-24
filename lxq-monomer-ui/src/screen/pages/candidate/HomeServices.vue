<template>
  <section class="home-services" aria-labelledby="home-services-title">
    <header>
      <h2 id="home-services-title">常用服务</h2>
      <button type="button" aria-label="编辑常用服务" aria-haspopup="dialog" @click="edit">
        <AppIcon name="edit" :size="15" />编辑
      </button>
    </header>
    <nav aria-label="常用服务">
      <router-link v-for="item in shortcuts" :key="item.name" :to="item.path">
        <ServiceIcon :name="item.icon" />
        <span>{{ item.title }}</span>
      </router-link>
      <button type="button" aria-label="更多服务" @click="more.emit($event.currentTarget)">
        <ServiceIcon name="grid" />
        <span>全部</span>
      </button>
    </nav>
    <AppModal v-model="open" dialog-id="home-shortcut-editor" placement="sheet" title="编辑常用服务" focus-title>
      <p class="editor-tip">先选位置，再点下方服务替换或交换位置</p>
      <div class="slots" role="group" aria-label="首页位置">
        <button
          v-for="(item, i) in draft"
          :key="i"
          type="button"
          :aria-pressed="i === slotIndex"
          :aria-label="`第 ${i + 1} 位，${item.title}`"
          @click="slotIndex = i"
        >
          <ServiceIcon :key="item.name" :name="item.icon" />
          <span>{{ item.title }}</span>
        </button>
      </div>
      <div class="choices" role="group" aria-label="可选服务">
        <button
          v-for="item in phoneServices"
          :key="item.name"
          type="button"
          :aria-pressed="item === draft[slotIndex]"
          @click="replace(item)"
        >
          <ServiceIcon :name="item.icon" />
          <span>{{ item.title }}</span>
          <AppIcon v-if="item === draft[slotIndex]" name="check-circle" :size="18" variant="filled" />
        </button>
      </div>
      <template #footer>
        <button type="button" class="reset" @click="draft = defaults.slice(); slotIndex = 0">恢复默认</button>
        <button type="button" class="save" @click="save">完成</button>
      </template>
    </AppModal>
  </section>
</template>

<script setup>
import { ref, shallowRef } from 'vue'
import { useEventBus } from '@vueuse/core'
import { phoneServices } from '@/screen/shared/data/mobileNav'
import { readStorage, writeStorage } from '@/screen/shared/theme/appearance'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import AppModal from '@/screen/shared/ui/AppModal.vue'
import ServiceIcon from '@/screen/shared/ui/ServiceIcon.vue'

const storageKey = 'lxq-home-services:v1'
const more = useEventBus('portal:more')
const service = (name) => phoneServices.find((item) => item.name === name)
const defaults = ['PortalMusic', 'PositionList', 'Subscribe', 'AiAssistant'].map(service)
const saved = readStorage(storageKey)?.split(',').map(service)
const shortcuts = shallowRef(
  saved?.length === defaults.length && saved.every(Boolean) && new Set(saved).size === saved.length
    ? saved
    : defaults
)
const draft = shallowRef([])
const slotIndex = ref(0)
const open = ref(false)

function edit() {
  draft.value = shortcuts.value.slice()
  slotIndex.value = 0
  open.value = true
}

function replace(item) {
  const next = draft.value.slice()
  const from = next.indexOf(item)
  if (from >= 0) next[from] = next[slotIndex.value]
  next[slotIndex.value] = item
  draft.value = next
}

function save() {
  shortcuts.value = draft.value
  writeStorage(storageKey, shortcuts.value.map((item) => item.name).join(','))
  open.value = false
}
</script>

<style scoped>
.home-services {
  position: relative;
  background: var(--glass-card-bg);
  border-radius: 24px;
  border: 1px solid var(--glass-card-border);
  box-shadow: var(--glass-card-shadow);
  backdrop-filter: var(--glass-card-filter);
  padding: 5px 8px 13px;
}

header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding-inline: 8px;
}

h2 {
  font-family: var(--ark-sans, var(--portal-sans));
  font-size: 17px;
  font-weight: 680;
  line-height: 1.35;
  letter-spacing: .15px;
  color: var(--ink, var(--portal-text));
}

a,
button {
  text-decoration: none;
  color: inherit;
  font-family: var(--ark-sans, system-ui, sans-serif);
  font-size: 12.5px;
  font-weight: 550;
  line-height: 1.35;
  background: none;
  border: 0;
  padding: 0;
}

header button {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  min-height: 44px;
  padding-inline: 0;
  font-size: 13px;
  font-weight: 550;
  color: var(--ink3);
}

nav,
.slots,
.choices {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
}

nav {
  gap: 4px;
  padding-top: 3px;
}

nav > *,
.slots button {
  display: grid;
  justify-items: center;
  align-content: start;
  gap: 7px;
  padding: 2px 0 3px;
  border-radius: 18px;
}

nav > * span {
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--ink, var(--portal-text));
}

@media (max-width: 350px) {
  nav > * {
    font-size: 11.5px;
  }
  nav { gap: 1px; }
}

.editor-tip {
  font-size: 13px;
  color: var(--ink3);
  margin-bottom: 14px;
}

.slots {
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 8px;
}

.slots button {
  padding: 12px 4px 10px;
  border-radius: 20px;
  position: relative;
  background: var(--glass-card-bg);
  box-shadow: var(--shadow-seg-thumb);
}

.slots :deep(.service-icon) {
  width: 40px;
  height: 40px;
}

.slots button[aria-pressed='true'] {
  background: var(--brand-soft, var(--portal-accent-soft));
  box-shadow: inset 0 0 0 1.5px var(--brand, var(--portal-accent));
  color: var(--brand, var(--app-tint));
}

.choices {
  margin-top: 16px;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
}

.choices button {
  display: flex;
  align-items: center;
  gap: 9px;
  border-radius: 18px;
  min-height: 54px;
  padding-inline: 10px;
  font-size: 14px;
  font-weight: 550;
  position: relative;
  background: var(--glass-card-bg);
  box-shadow: var(--shadow-seg-thumb);
}

.choices :deep(.service-icon) {
  width: 34px;
  height: 34px;
}

.choices .app-icon {
  margin-left: auto;
  color: var(--brand, var(--portal-accent));
}

.choices button[aria-pressed='true'] {
  background: var(--brand-soft, var(--portal-accent-soft));
  color: var(--brand, var(--app-tint));
  box-shadow: inset 0 0 0 1px color-mix(in srgb, var(--brand, #015EC8) 32%, transparent);
}

.save,
.reset {
  min-height: 48px;
  border-radius: 24px;
  font-size: 15.5px;
  font-weight: 650;
  flex: 1;
}

.reset {
  background: var(--glass-card-bg);
  color: var(--ink, var(--portal-text));
}

.save {
  background: var(--glass-primary);
  box-shadow: var(--glass-primary-shadow);
  color: var(--onbrand, var(--portal-accent-on, var(--portal-on-primary)));
}

@media (max-width: 360px) {
  .choices button { padding-inline: 6px; gap: 5px; font-size: 13px; }
  .slots { gap: 5px; }
  .slots button { padding-inline: 1px; font-size: 12px; }
}

@media (prefers-reduced-motion: no-preference) {
  .slots :deep(.service-icon), .choices .app-icon {
    animation: ark-svc-pop var(--motion-duration-360ms) var(--motion-ark-ease-jelly);
  }
  .slots [aria-pressed=true]::after {
    position: absolute;
    content: '';
    inset: 0;
    border-radius: inherit;
    pointer-events: none;
    border: 2px solid var(--brand);
    animation: slot-pulse var(--motion-duration-1200ms) var(--motion-ark-ease-fluid) 2 forwards;
  }
  @keyframes slot-pulse {
    from { transform: scale(.9); opacity: .48; }
    to { transform: scale(1); opacity: 0; }
  }
  nav > * span, button {
    transition: transform var(--motion-duration-360ms) var(--motion-ark-ease-jelly), background-color var(--motion-duration-180ms) var(--motion-ark-ease);
  }
  button:active:not(nav button) {
    transform: scale(.96);
  }
  button:active, nav > :active span {
    transition-duration: var(--motion-duration-90ms);
    transition-timing-function: var(--motion-ark-ease-press);
  }
  nav > :active span { transform: translateY(1px); }

  @keyframes ark-svc-pop {
    0% { transform: scale(.68); opacity: .6; }
    60% { transform: scale(1.08); opacity: 1; }
    100% { transform: scale(1); }
  }
}
</style>
