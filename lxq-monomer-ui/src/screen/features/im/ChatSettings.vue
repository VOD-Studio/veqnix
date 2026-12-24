<template>
  <div class="chat-preferences">
    <section v-if="desktopAlerts || (inApp && alerts.supported)" aria-label="消息通知">
      <h3 class="chat-preferences__title"><AppIcon name="bell" :size="19" />消息通知</h3>
      <DesktopNotifications v-if="desktopAlerts" />
      <AppNotifications v-else />
    </section>

    <FederationProfile settings>
      <template #heading>
        <span class="chat-preferences__title"><AppIcon name="globe" :size="19" />跨站通信</span>
      </template>
    </FederationProfile>

    <section aria-label="语音消息">
      <h3 class="chat-preferences__title"><AppIcon name="mic" :size="19" />语音消息</h3>
      <MicrophoneSettings />
    </section>
  </div>
</template>

<script setup>
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import { inApp } from '@/screen/shared/native'
import { desktopAlerts } from './notify'
import { mobileNotifications as alerts } from './mobileNotifications'
import AppNotifications from './AppNotifications.vue'
import DesktopNotifications from './DesktopNotifications.vue'
import FederationProfile from './FederationProfile.vue'
import MicrophoneSettings from './MicrophoneSettings.vue'
</script>

<style scoped>
.chat-preferences {
  height:100%;
  overflow:auto;
  overscroll-behavior:contain;
  padding:14px;
  background:var(--portal-bg);
  color:var(--screen-text-primary);
}
.chat-preferences > :is(section, .federation-profile) {
  margin:0 0 12px;
  padding:14px 16px;
  background:var(--portal-surface);
  border:1px solid var(--portal-hairline);
  border-radius:16px;
}
.chat-preferences__title {
  display:flex;
  align-items:center;
  gap:9px;
  margin:0 0 10px;
  font-size:16px;
  font-weight:650;
  line-height:1.5;
}
.chat-preferences__title svg { color:var(--portal-ember); background:var(--portal-accent-soft); padding:6px; width:31px; height:31px; border-radius:10px; }
.chat-preferences :deep(.federation-profile__title label) { font-weight:600; }
.chat-preferences :deep(.federation-profile h2) { margin-bottom:14px; }
.chat-preferences :deep(.federation-profile h3) { border:0; font-size:14px; padding:0; margin:14px 0 4px; font-weight:600; }
.chat-preferences :deep(.federation-profile [role=switch] span) { width:44px; height:26px; background:var(--portal-control-border); }
.chat-preferences :deep(.federation-profile [role=switch] span::before) { width:20px; height:20px; background:white; }
.chat-preferences :deep(.federation-profile [aria-checked=true] span) { background:var(--screen-color-primary); }
.chat-preferences :deep(.federation-profile [aria-checked=true] span::before) { background:var(--screen-text-on-primary); }
.chat-preferences :deep(.desktop-prefs) { gap:4px; }
.chat-preferences :deep(.desktop-prefs [role=switch]) { width:44px; height:44px; }
.chat-preferences :deep(.desktop-prefs__row + .desktop-prefs__row) { margin-top:-4px; }
.chat-preferences :deep(.desktop-prefs__row small) { font-size:13px; }
.chat-preferences :deep(.desktop-prefs__row button:not([role=switch])),
.chat-preferences :deep(.mic-settings__action) {
  color:var(--portal-accent);
  font-weight:600;
}
.chat-preferences :deep(.federation-profile__address button) {
  color:color-mix(in srgb, var(--portal-accent) 78%, var(--screen-text-primary));
  font-weight:600;
}
.chat-preferences :deep(.desktop-prefs__row button:not([role=switch]):hover),
.chat-preferences :deep(.mic-settings__action:hover) { text-decoration:underline; text-underline-offset:3px; }
.chat-preferences :deep(.desktop-prefs__action) { min-height:36px; }
.chat-preferences :deep(.desktop-prefs fieldset) { margin:4px 0 0; }
.chat-preferences :deep(.desktop-prefs__preview) { line-height:1.55; }
@media (max-width:767px) {
  .chat-preferences { padding-inline:10px; }
}
</style>
