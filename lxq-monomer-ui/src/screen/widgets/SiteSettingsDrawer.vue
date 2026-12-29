<template>
  <Teleport to="body">
    <Transition name="site-settings">
      <div v-if="visible" class="screen-scope site-settings__mask" @pointerdown="onMaskPointerdown">
        <aside ref="drawerEl" class="site-settings" role="dialog" aria-modal="true" aria-label="系统设置" tabindex="-1">
          <header class="site-settings__header">
            <DrawerLandscape compact />
            <div class="site-settings__title-group">
              <AppIcon name="settings" :size="21" />
              <span class="site-settings__tech-prefix" aria-hidden="true">&gt;&gt;&gt;</span>
              <h2>系统设置</h2>
            </div>
            <button ref="closeBtn" type="button" class="site-settings__close" aria-label="关闭系统设置" @click="close">
              <AppIcon name="close" :size="15" />
            </button>
          </header>

          <div class="site-settings__body">
            <!-- 外观与页面风格 -->
            <section class="site-settings__section" aria-label="外观与页面风格">
              <h3 class="site-settings__heading">页面风格</h3>
              <div class="site-settings__swatches" :class="{ 'has-cloud': !inApp }" role="radiogroup" aria-label="选择页面风格">
                <button v-if="!inApp" type="button" role="radio" :aria-checked="theme.isCloud"
                        class="site-settings__swatch site-settings__swatch--cloud"
                        :class="{ 'is-active': theme.isCloud }" @click="selectTheme('cloud', $event)">
                  <span class="site-settings__swatch-stage" aria-hidden="true"></span>
                  <span class="site-settings__swatch-meta">
                    <strong>云朵物语</strong>
                    <small>天空蓝 · 微卡通</small>
                  </span>
                </button>
                <button type="button" role="radio" :aria-checked="theme.isPorcelain"
                        class="site-settings__swatch site-settings__swatch--porcelain"
                        :class="{ 'is-active': theme.isPorcelain }"
                        @click="selectTheme('porcelain', $event)">
                  <span class="site-settings__swatch-stage" aria-hidden="true"></span>
                  <span class="site-settings__swatch-meta">
                    <strong>轻白简约</strong>
                    <small>近白纸面 · 紫罗兰点缀</small>
                  </span>
                </button>
                <button type="button" role="radio" :aria-checked="theme.theme === 'ink'"
                        class="site-settings__swatch site-settings__swatch--ink"
                        :class="{ 'is-active': theme.theme === 'ink' }"
                        @click="selectTheme('ink', $event)">
                  <span class="site-settings__swatch-stage" aria-hidden="true">
                    <i class="swatch-ink__bar"></i>
                    <i class="swatch-ink__line"></i>
                    <i class="swatch-ink__seal"></i>
                  </span>
                  <span class="site-settings__swatch-meta">
                    <strong>水墨宣纸</strong>
                    <small>素笺温润 · 支持明暗切换</small>
                  </span>
                </button>

                <button type="button" role="radio" :aria-checked="theme.theme === 'tech'"
                        class="site-settings__swatch site-settings__swatch--tech"
                        :class="{ 'is-active': theme.theme === 'tech' }"
                        @click="selectTheme('tech', $event)">
                  <span class="site-settings__swatch-stage" aria-hidden="true">
                    <i class="swatch-tech__grid"></i>
                    <i class="swatch-tech__bar"></i>
                    <i class="swatch-tech__line"></i>
                  </span>
                  <span class="site-settings__swatch-meta">
                    <strong>科技终端</strong>
                    <small>深海极光 · 固定深色模式</small>
                  </span>
                </button>
              </div>

              <div class="site-settings__subblock">
                <span class="site-settings__sublabel">明暗模式</span>
                <AppSegmented label="明暗模式" :items="appearanceModes" :model-value="theme.isTech ? 'dark' : theme.appearance"
                              equal :variant="theme.isTech ? 'line' : 'ink'" @update:model-value="selectAppearance" />
                <p v-if="theme.isTech" class="site-settings__note">科技终端固定为深色视图，切换到其他风格后可自由调整明暗。</p>
              </div>

              <div v-if="motionPreference !== 'reduce'" class="site-settings__row">
                <div class="site-settings__row-copy">
                  <strong>背景环境动效</strong>
                  <small>控制页面水墨波纹与科技星尘等装饰动画</small>
                </div>
                <button type="button" role="switch" :aria-checked="!theme.ambientPaused"
                        class="site-settings__switch" :class="{ 'is-on': !theme.ambientPaused }"
                        aria-label="背景环境动效" @click="theme.toggleAmbient()">
                  <span></span>
                </button>
              </div>

              <div v-if="theme.isInk" class="site-settings__row">
                <div class="site-settings__row-copy">
                  <strong>首页季节装饰</strong>
                  <small>水墨风格下首页的节气装饰元素</small>
                </div>
                <select class="site-settings__select" aria-label="首页季节装饰"
                        :value="theme.decoration" @change="theme.setDecoration($event.target.value)">
                  <option value="auto">自动</option>
                  <option value="on">始终开启</option>
                  <option value="off">关闭</option>
                </select>
              </div>
            </section>

            <hr class="site-settings__divider" />

            <!-- 用户级权限 -->
            <section class="site-settings__section" aria-label="权限控制">
              <h3 class="site-settings__heading">应用权限</h3>

              <!-- 浏览器通知 -->
              <DesktopNotifications v-if="desktopAlerts" class="site-settings__perm" />

              <MicrophoneSettings class="site-settings__perm" />
            </section>
          </div>
        </aside>
      </div>
    </Transition>
  </Teleport>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { usePreferredReducedMotion } from '@vueuse/core'
import DrawerLandscape from '@/screen/shared/ui/DrawerLandscape.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import AppSegmented from '@/screen/shared/ui/AppSegmented.vue'
import MicrophoneSettings from '@/screen/features/im/MicrophoneSettings.vue'
import { useThemeStore } from '@/screen/app/store/theme'
import { inApp } from '@/screen/shared/native'
import { useSitePreferencesStore } from '@/screen/app/store/sitePreferences'
import DesktopNotifications from '@/screen/features/im/DesktopNotifications.vue'
import { desktopAlerts } from '@/screen/features/im/notify'

const theme = useThemeStore()
const prefs = useSitePreferencesStore()
const motionPreference = usePreferredReducedMotion()

const visible = computed(() => prefs.settingsOpen)
const drawerEl = ref(null)
const closeBtn = ref(null)

const appearanceModes = computed(() => [
  { value: 'light', label: '浅色', disabled: theme.isTech },
  { value: 'dark', label: '深色', disabled: theme.isTech },
  { value: 'system', label: '跟随系统', disabled: theme.isTech }
])

function selectTheme(value, event) {
  theme.setThemeAnimated(value, event)
}

function selectAppearance(value, button) {
  theme.setAppearanceAnimated(value, { currentTarget: button })
}

function close() {
  prefs.closeSettings()
}

function onMaskPointerdown(event) {
  if (event.target === event.currentTarget) close()
}

function onKeydown(event) {
  if (event.key === 'Escape' && visible.value) {
    event.preventDefault()
    close()
  }
}

watch(visible, async (open) => {
  if (open) {
    window.addEventListener('keydown', onKeydown)
    await nextTick()
    closeBtn.value?.focus({ preventScroll: true })
  } else {
    window.removeEventListener('keydown', onKeydown)
  }
})

onBeforeUnmount(() => {
  window.removeEventListener('keydown', onKeydown)
})
</script>

<style scoped>
.site-settings__mask {
  position: fixed;
  inset: 0;
  z-index: 1900;
  display: flex;
  justify-content: flex-end;
  background: var(--screen-bg-mask, rgb(15 14 15 / 45%));
}

.site-settings {
  display: flex;
  flex-direction: column;
  width: min(408px, 100vw);
  height: 100dvh;
  background: var(--portal-surface, var(--screen-bg-card, #fffaf0));
  background-image: var(--portal-paper-texture, none), var(--portal-ink-wash, none);
  color: var(--portal-text, var(--screen-text-primary, #2c2b24));
  border-inline-start: 1px solid var(--portal-border, var(--screen-border-base, #d4c4ad));
  box-shadow: var(--portal-shadow, 0 12px 36px rgb(0 0 0 / 16%));
  outline: 0;
  overflow:hidden;
}

.site-settings__header {
  display: flex;
  flex: none;
  align-items: center;
  justify-content: space-between;
  position:relative;
  isolation:isolate;
  padding:12px 18px;
  border-bottom: 1px solid var(--portal-hairline, var(--screen-border-light, #e3d8c6));
}

.site-settings__title-group {
  display: flex;
  align-items: center;
  color: var(--portal-ember);
  gap: 8px;
}

.site-settings__tech-prefix {
  display: none;
  color: var(--portal-accent, #64e8da);
  font-family: var(--portal-mono, monospace);
  font-size: 12px;
  font-weight: 700;
}

.site-settings__header h2 {
  margin: 0;
  font-family: var(--portal-serif, var(--screen-font-serif, serif));
  font-size: 17px;
  font-weight: 700;
  letter-spacing: 0.04em;
  color: var(--portal-text, var(--screen-text-primary));
}

.site-settings__close {
  display: grid;
  width:44px;
  height:44px;
  background:var(--portal-surface);
  background-clip:content-box;
  padding:6px;
  place-items: center;
  color: var(--portal-muted, var(--screen-text-secondary));
  border: 1px solid transparent;
  border-radius:50%;
  cursor: pointer;
}

.site-settings__close:hover {
  color:var(--portal-ember);
}

.site-settings__close:focus-visible {
  outline: 2px solid var(--portal-accent, #913d30);
  outline-offset: 1px;
}

.site-settings__body {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  overscroll-behavior: contain;
  padding: 18px 20px 28px;
}

.site-settings__section {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.site-settings__heading {
  margin: 0;
  font-size: 15px;
  font-weight: 700;
  color: var(--portal-text, var(--screen-text-primary));
  letter-spacing: 0.04em;
}

.site-settings__swatches {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 8px;
}

.site-settings__swatch {
  display: flex;
  flex-direction: column;
  min-width: 0;
  overflow-wrap: anywhere;
  gap: 8px;
  padding: 8px;
  text-align: left;
  color: var(--portal-text, var(--screen-text-primary));
  background: var(--portal-soft, var(--screen-bg-soft));
  border: 1.5px solid var(--portal-hairline, var(--screen-border-light));
  border-radius: var(--screen-radius-md, 10px);
  cursor: pointer;
  transition: border-color 160ms ease, box-shadow 160ms ease;
}
.site-settings__swatches.has-cloud {
  grid-template-columns: repeat(2, minmax(0, 1fr));
}
.site-settings__swatch--cloud .site-settings__swatch-stage {
  background: #b8deff url('/images/cloud/hero.webp') center right / cover;
}

.site-settings__swatch:hover {
  border-color: var(--portal-control-border, var(--portal-border));
}

.site-settings__swatch.is-active {
  border-color: var(--portal-accent, #913d30);
  box-shadow: 0 0 0 1px var(--portal-accent, #913d30);
}

.site-settings__swatch:focus-visible {
  outline: 2px solid var(--portal-accent, #913d30);
  outline-offset: 2px;
}

.site-settings__swatch-stage {
  position: relative;
  display: block;
  height: 54px;
  overflow: hidden;
  border-radius: 6px;
}

.site-settings__swatch--porcelain .site-settings__swatch-stage {
  background: #f7f7fa;
  border: 1px solid #e6e4ee;
}

.site-settings__swatch--porcelain .site-settings__swatch-stage::before,
.site-settings__swatch--porcelain .site-settings__swatch-stage::after {
  position: absolute;
  content: '';
}

.site-settings__swatch--porcelain .site-settings__swatch-stage::before {
  inset: 8px 8px 8px 28%;
  background: #fff;
  border: 1px solid #e6e4ee;
  border-radius: 6px;
}

.site-settings__swatch--porcelain .site-settings__swatch-stage::after {
  inset: 16px auto auto calc(28% + 8px);
  width: 22%;
  height: 6px;
  border-radius: 999px;
  background: #7357f6;
  box-shadow: 0 12px #eeeaff;
}

.site-settings__swatch--ink .site-settings__swatch-stage {
  background: linear-gradient(145deg, #faf6ec 0%, #efe6d6 100%);
  border: 1px solid #dfd2be;
}

.swatch-ink__bar {
  position: absolute;
  top: 9px;
  left: 10px;
  width: 58%;
  height: 7px;
  border-radius: 99px;
  background: #35372e;
  opacity: 0.78;
}

.swatch-ink__line {
  position: absolute;
  top: 23px;
  left: 10px;
  width: 72%;
  height: 5px;
  border-radius: 99px;
  background: #8b7760;
  opacity: 0.45;
}

.swatch-ink__seal {
  position: absolute;
  right: 10px;
  bottom: 9px;
  width: 14px;
  height: 14px;
  border-radius: 3px;
  background: #913d30;
}

.site-settings__swatch--tech .site-settings__swatch-stage {
  background: linear-gradient(145deg, #08131e 0%, #102435 100%);
  border: 1px solid #2a4d61;
}

.swatch-tech__grid {
  position: absolute;
  inset: 0;
  background-image:
    linear-gradient(to right, rgb(100 232 218 / 12%) 1px, transparent 1px),
    linear-gradient(to bottom, rgb(100 232 218 / 12%) 1px, transparent 1px);
  background-size: 14px 14px;
}

.swatch-tech__bar {
  position: absolute;
  top: 10px;
  left: 10px;
  width: 54%;
  height: 6px;
  border-radius: 2px;
  background: #64e8da;
  box-shadow: 0 0 8px rgb(100 232 218 / 45%);
}

.swatch-tech__line {
  position: absolute;
  top: 23px;
  left: 10px;
  width: 72%;
  height: 4px;
  border-radius: 2px;
  background: #8accf2;
  opacity: 0.45;
}

.site-settings__swatch-meta {
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: 0 2px;
}

.site-settings__swatch-meta strong {
  font-size: 13px;
  font-weight: 650;
}

.site-settings__swatch-meta small {
  color: var(--portal-muted, var(--screen-text-secondary));
  font-size: 11px;
  line-height: 1.35;
}

.site-settings__subblock {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.site-settings__sublabel {
  font-size: 12px;
  font-weight: 600;
  color: var(--portal-muted, var(--screen-text-secondary));
}

.site-settings__note {
  margin: 2px 0 0;
  font-size: 11.5px;
  color: var(--portal-muted, var(--screen-text-secondary));
  line-height: 1.45;
}

.site-settings__divider {
  margin: 18px 0;
  border: 0;
  border-top: 1px solid var(--portal-hairline, var(--screen-border-light));
}

.site-settings__row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
}

.site-settings__row-copy {
  display: flex;
  flex: 1;
  min-width: 0;
  flex-direction: column;
  gap: 3px;
}

.site-settings__row-copy strong {
  font-size: 13px;
  font-weight: 600;
  color: var(--portal-text, var(--screen-text-primary));
}

.site-settings__row-copy small {
  font-size: 11.5px;
  color: var(--portal-muted, var(--screen-text-secondary));
  line-height: 1.45;
}

.site-settings__switch {
  position: relative;
  flex: 0 0 auto;
  width: 42px;
  height: 24px;
  padding: 2px;
  background: var(--portal-border, #cfc1ad);
  border: 0;
  border-radius: 999px;
  cursor: pointer;
  transition: background-color 160ms ease;
}

.site-settings__switch span {
  display: block;
  width: 20px;
  height: 20px;
  border-radius: 50%;
  background: var(--portal-surface, #fffaf0);
  box-shadow: 0 1px 3px rgb(0 0 0 / 18%);
  transition: transform 160ms ease;
}

.site-settings__switch.is-on {
  background: var(--portal-accent, #913d30);
}

.site-settings__switch.is-on span {
  transform: translateX(18px);
}

.site-settings__switch:focus-visible {
  outline: 2px solid var(--portal-accent, #913d30);
  outline-offset: 2px;
}

.site-settings__select {
  flex: 0 0 auto;
  min-height: 32px;
  padding: 0 10px;
  color: var(--portal-text, var(--screen-text-primary));
  background: var(--portal-soft, var(--screen-bg-soft));
  border: 1px solid var(--portal-border, var(--screen-border-base));
  border-radius: var(--screen-radius-sm, 7px);
  font-size: 12px;
  cursor: pointer;
}

.site-settings__perm {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 12px 0;
  border-top: 1px solid var(--portal-hairline, var(--screen-border-light));
}

.site-settings__perm:first-of-type {
  padding-top: 4px;
  border-top: 0;
}

/* 科技风专属适配 */
html[data-portal-theme='tech'] .site-settings {
  box-shadow: 0 0 0 1px var(--portal-border), 0 0 28px rgb(100 232 218 / 12%);
}

html[data-portal-theme='tech'] .site-settings__tech-prefix {
  display: inline;
}

html[data-portal-theme='tech'] .site-settings__header h2 {
  font-family: var(--portal-sans, sans-serif);
  letter-spacing: 0.06em;
}

html[data-portal-theme='tech'] .site-settings__switch.is-on span {
  background: #061e25;
}

html[data-portal-theme='porcelain'] .site-settings__switch:not(.is-on) {
  background: var(--portal-soft);
  box-shadow: inset 0 0 0 1px var(--portal-control-border);
}

html[data-portal-theme='porcelain'] .site-settings__switch:not(.is-on) span {
  background: var(--portal-muted);
}

html[data-portal-theme='porcelain'] .site-settings__switch.is-on span {
  background: var(--portal-accent-on);
}

/* 出入场过渡 */
.site-settings-enter-active,
.site-settings-leave-active {
  transition: opacity 220ms ease;
}
.site-settings-enter-active .site-settings,
.site-settings-leave-active .site-settings {
  transition: transform 220ms cubic-bezier(0.22, 1, 0.36, 1);
}
.site-settings-enter-from,
.site-settings-leave-to {
  opacity: 0;
}
.site-settings-enter-from .site-settings,
.site-settings-leave-to .site-settings {
  transform: translateX(100%);
}

@media (max-width: 767px) {
  .site-settings__mask {
    align-items: flex-end;
    justify-content: center;
  }

  .site-settings {
    width: 100%;
    height: min(86dvh, 620px);
    border-inline-start: 0;
    border-top: 1px solid var(--portal-border, var(--screen-border-base));
    border-radius: 16px 16px 0 0;
  }

  .site-settings-enter-from .site-settings,
  .site-settings-leave-to .site-settings {
    transform: translateY(100%);
  }
}

@media (prefers-reduced-motion: reduce) {
  .site-settings-enter-active,
  .site-settings-leave-active,
  .site-settings-enter-active .site-settings,
  .site-settings-leave-active .site-settings {
    transition: opacity 100ms ease;
    transform: none;
  }
}
</style>
