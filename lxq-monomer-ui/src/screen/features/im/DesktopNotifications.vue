<template>
  <section class="desktop-prefs" aria-label="桌面通知设置">
    <div class="desktop-prefs__row">
      <strong>浏览器桌面通知</strong>
      <button type="button" role="switch" aria-label="允许浏览器桌面通知"
              :aria-checked="prefs.desktopNotifyEnabled" :disabled="busy" @click="toggle"><span /></button>
    </div>
    <div class="desktop-prefs__row">
      <small role="status">{{ status }}</small>
      <button v-if="prefs.desktopNotifyEnabled && permission === 'default'" type="button" class="desktop-prefs__action"
              :disabled="busy" @click="authorize">{{ busy ? '请求中…' : '立即授权' }}</button>
      <button v-if="permission === 'denied'" class="desktop-prefs__action" type="button" @click="refresh">刷新状态</button>
    </div>
    <fieldset :key="modeRevision">
      <legend>通知内容显示</legend>
      <label v-for="option in modes" :key="option.value">
        <input type="radio" :name="name" :value="option.value" :checked="prefs.desktopNotifyDetailMode === option.value"
               @change="changeMode(option.value)" />
        {{ option.label }}
      </label>
    </fieldset>
    <div v-if="prefs.privacyUnsaved" class="desktop-prefs__row">
      <small role="alert">仅本页已隐藏内容，其他页面可能仍显示消息。</small>
      <button type="button" class="desktop-prefs__action" @click="changeMode('hidden')">重新保存</button>
    </div>
    <div class="desktop-prefs__preview" aria-live="polite">
      <AppLogo :size="30" alt="" />
      <span>
        <strong>{{ hidden ? '云门户 · 新消息' : '即时协作 · 项目群' }}</strong>
        {{ hidden ? '你收到一条新消息' : '小云：下午三点见' }}
      </span>
      <small>示例</small>
    </div>
  </section>
</template>

<script setup>
import { computed, ref, useId } from 'vue'
import { useEventListener } from '@vueuse/core'
import { useSitePreferencesStore } from '@/screen/app/store/sitePreferences'
import AppLogo from '@/screen/shared/ui/AppLogo.vue'
import { desktopPermission, requestDesktopPermission } from './notify'

const prefs = useSitePreferencesStore()
const name = useId()
const modes = [{ value: 'hidden', label: '隐藏内容' }, { value: 'full', label: '显示发送者和内容' }]
const hidden = computed(() => prefs.desktopNotifyDetailMode === 'hidden')
const permission = ref(desktopPermission())
const busy = ref(false)
const modeRevision = ref(0)
function changeMode(mode) {
  // 失败时隐私档位可能保持不变，重建单选组以还原浏览器先行切换的选中项。
  if (!prefs.setDesktopNotifyDetailMode(mode)) modeRevision.value++
}
const status = computed(() => !prefs.desktopNotifyEnabled ? '已关闭系统提醒，站内提醒仍生效' : ({
  granted: '已授权，切到后台时会收到系统提醒',
  default: '浏览器尚未授权桌面通知',
  denied: '请在浏览器站点设置中允许通知，再刷新状态',
  insecure: '请通过 HTTPS 访问后开启通知',
  unsupported: '当前浏览器不支持桌面通知'
})[permission.value])

function refresh() { permission.value = desktopPermission() }
useEventListener(window, 'focus', refresh)
async function authorize() {
  busy.value = true
  try { permission.value = await requestDesktopPermission() }
  finally { busy.value = false }
}
function toggle() {
  prefs.setDesktopNotifyEnabled(!prefs.desktopNotifyEnabled)
  refresh()
  if (prefs.desktopNotifyEnabled && permission.value === 'default') authorize()
}
</script>

<style scoped>
.desktop-prefs { display:grid;gap:8px;color:var(--screen-text-primary);font-size:14px; }
.desktop-prefs__row,.desktop-prefs__preview { display:flex;align-items:center;justify-content:space-between;gap:10px; }
.desktop-prefs small { color:var(--screen-text-secondary);font-size:12px; }
.desktop-prefs [role=switch] { display:grid;place-items:center;width:48px;height:40px;cursor:pointer; }
.desktop-prefs [role=switch] span { display:flex;padding:3px;width:44px;box-sizing:border-box;background:var(--portal-control-border,#777);border-radius:99px; }
.desktop-prefs [role=switch] span::after { content:'';width:20px;height:20px;background:white;border-radius:50%; }
.desktop-prefs [aria-checked=true] span { justify-content:flex-end;background:var(--screen-color-primary); }
.desktop-prefs [aria-checked=true] span::after { background:var(--screen-text-on-primary); }
.desktop-prefs__action { flex:none;color:var(--screen-color-primary);min-height:36px;cursor:pointer; }
.desktop-prefs fieldset { display:flex;flex-wrap:wrap;column-gap:16px;padding:0;min-width:0;border:0;margin:10px 0 0; }
.desktop-prefs legend { font-weight:600;padding:0; }
.desktop-prefs label { display:flex;align-items:center;gap:6px;min-height:40px;cursor:pointer;font-size:13px; }
.desktop-prefs input { accent-color:var(--screen-color-primary);width:16px;height:16px;margin:0; }
.desktop-prefs__preview { background:var(--screen-bg-soft);padding:12px;border-radius:14px;font-size:13px; }
.desktop-prefs__preview span { flex:1;display:grid;gap:2px; }
</style>
