<template>
  <Teleport to="body">
    <dialog ref="dialog" class="notification-conflict" aria-labelledby="notification-conflict-title"
            aria-describedby="notification-conflict-detail" @cancel.prevent="dismiss" @click.self="dismiss">
      <div class="notification-conflict__content">
        <svg viewBox="0 0 72 64" width="72" height="64" fill="none" aria-hidden="true">
          <circle cx="36" cy="32" r="32" fill="var(--portal-accent-soft)" />
          <g stroke="currentColor" stroke-width="2.8" stroke-linecap="round" stroke-linejoin="round">
            <path d="M26 21a12 12 0 0 0-2 7c0 6-1 8-4 12q-1 2 2 2h24M32 48q4 5 8 0M32 16.7a12 12 0 0 1 16 11.4q0 4 1 6M19 14l34 36" />
          </g>
          <path d="M60 2q1.5 8.5 10 10-8.5 1.5-10 10-1.5-8.5-10-10Q58.5 10.5 60 2" fill="#ffb23f" />
        </svg>
        <h2 id="notification-conflict-title">{{ mobileNotifications.channelBlocked ? '聊天消息提醒已关闭' : '系统通知已关闭' }}</h2>
        <p id="notification-conflict-detail">{{ mobileNotifications.channelBlocked
          ? '这个账号已开启新消息通知。请在手机设置中打开「聊天消息」，才能收到私聊和群聊提醒。'
          : '这个账号已开启新消息通知。请在手机设置中允许云门户发送通知，才能收到私聊和群聊提醒。' }}</p>
        <div class="notification-conflict__actions">
          <button type="button" @click="dismiss">稍后再说</button>
          <button type="button" @click="messageSettings">去系统设置</button>
        </div>
      </div>
    </dialog>
  </Teleport>
</template>

<script setup>
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { mobileNotifications, messageSettings } from './mobileNotifications'

const dialog = ref(null)
function dismiss() { mobileNotifications.showConflict = false }
onMounted(() => dialog.value.showModal())
onBeforeUnmount(() => dialog.value.close())
</script>

<style scoped>
:global(html:has(.notification-conflict[open])) { overflow:hidden; }
.notification-conflict {
  margin:auto;
  padding:0;
  border:0;
  border-radius:26px;
  width:min(354px, calc(100vw - 40px));
  max-height:calc(100dvh - 32px);
  color:var(--portal-text);
  background:var(--portal-surface);
  font-family:var(--portal-sans);
  box-shadow:0 18px 64px #100b2a2b;
  overscroll-behavior:contain;
}
.notification-conflict::backdrop { background:rgb(13 10 30 / .46); }
.notification-conflict__content { padding:28px 22px 22px; text-align:center; }
svg { display:block; margin:auto; color:var(--portal-ember); }
h2 { margin:16px 0 9px; font:700 21px/1.35 var(--portal-sans); }
p { margin:0; font-size:15px; line-height:1.65; color:var(--portal-muted); text-align:left; }
.notification-conflict__actions { display:grid; grid-template-columns:1fr 1.25fr; gap:10px; margin-top:22px; }
button {
  border:0;
  border-radius:15px;
  padding:10px 4px;
  min-height:48px;
  font:600 15px/1.4 var(--portal-sans);
  color:var(--portal-text);
  background:var(--portal-soft);
  cursor:pointer;
}
button:last-child { color:var(--portal-surface); background:var(--portal-ember); }
button:focus-visible { outline:2px solid var(--portal-ember); outline-offset:3px; }
button:active { filter:brightness(.9); }
@media (prefers-reduced-motion:no-preference) {
  dialog[open] { animation:notification-in .2s ease-out; }
  @keyframes notification-in { from { opacity:0; transform:translateY(8px) scale(.97); } }
}
@media (max-height:380px) {
  svg { display:none; }
  h2 { margin-top:0; }
}
</style>
