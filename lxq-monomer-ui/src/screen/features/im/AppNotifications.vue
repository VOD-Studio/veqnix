<template>
  <section class="chat-settings" aria-label="应用通知设置">
    <div class="chat-settings__row">
      <strong>新消息通知</strong>
      <button role="switch" aria-label="新消息通知" :aria-checked="alerts.wanted" type="button"
              :disabled="alerts.busy" @click="changeNotifications"><span></span></button>
    </div>
    <button v-if="alerts.blocked && alerts.wanted" class="chat-settings__blocked" type="button" @click="messageSettings">
      <AppIcon name="warning" />
      <span>{{ alerts.channelBlocked ? '系统已关闭「聊天消息」分类' : '系统通知已关闭，暂时收不到提醒' }}</span><strong>去设置</strong>
    </button>
    <p v-else>点击通知可进入会话。后台接收时会保留一条静默通知。</p>
    <template v-if="alerts.enabled && alerts.previewSupported">
      <div class="chat-settings__row">
        <strong>消息预览</strong>
        <button role="switch" aria-label="消息预览" :aria-checked="alerts.preview" type="button"
                :disabled="alerts.busy" @click="changePreview"><span></span></button>
      </div>
      <p>{{ alerts.preview ? '显示发送者和内容' : '隐藏内容' }}。锁屏是否显示内容由系统隐私设置决定。</p>
    </template>
    <template v-if="alerts.enabled && (alerts.vendorAvailable || alerts.vendorEnabled)">
      <div class="chat-settings__row">
        <strong>备用推送</strong>
        <button role="switch" aria-label="备用推送" :aria-checked="alerts.vendorEnabled" type="button"
                :disabled="alerts.busy" @click="changeVendor"><span></span></button>
      </div>
      <p>当后台连接中断时，极光和已开通的手机厂商通道可代发通知。只提示有新消息，不发送聊天内容。</p>
      <p v-if="alerts.vendorEnabled" role="status">{{ !alerts.vendorAvailable ? '服务器暂未开通此通道。'
        : alerts.vendorBound ? '本机已注册，离线送达取决于手机系统和通道权限。' : '正在等待设备注册，联网后可重新进入此页。' }}</p>
    </template>
    <details v-if="alerts.enabled && alerts.backgroundReport" class="chat-settings__receipt">
      <summary>上次后台接收记录</summary>
      <p>{{ alerts.backgroundReport }}</p>
      <p>记录仅保存在本机。通知提交后，锁屏显示和声音由系统控制。</p>
    </details>
    <template v-if="alerts.guide && (alerts.enabled || alerts.blocked)">
      <button class="chat-settings__row" type="button" @click="messageSettings">
        锁屏与声音设置<AppIcon name="chevron-right" :size="17" />
      </button>
      <p>在「聊天消息」中允许锁屏提醒。若希望来消息时亮屏，请在手机设置中搜索「锁屏通知」。</p>
    </template>
    <template v-if="alerts.background">
      <button class="chat-settings__row" type="button" @click="backgroundSettings">
        后台运行设置<AppIcon name="chevron-right" :size="17" />
      </button>
      <p v-if="alerts.restricted">系统已限制云门户后台运行，可能收不到消息。请在应用设置中允许后台运行。</p>
      <p v-else>划掉应用可能中断接收。可在最近任务中锁定云门户，并允许自启动。{{ alerts.batteryExempt ? '已允许忽略电池优化。' : '放宽电池限制可能增加耗电。' }}</p>
    </template>
    <p v-if="alerts.blocked && !alerts.wanted" role="status">系统未允许通知，请在系统设置中开启后重试。</p>
    <p v-if="alerts.error" role="alert">{{ alerts.error }}</p>
    <button class="chat-settings__row" type="button" @click="notificationSettings">
      系统通知设置<AppIcon name="chevron-right" :size="17" />
    </button>
  </section>
</template>

<script setup>
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import { mobileNotifications as alerts, changeNotifications, changePreview, changeVendor, backgroundSettings, notificationSettings, messageSettings } from '@/screen/features/im/mobileNotifications'
</script>

<style scoped>
.chat-settings { display:grid; align-content:start; }
.chat-settings__row { display:flex; align-items:center; justify-content:space-between; width:100%; min-height:54px; font-size:16px; color:var(--portal-text); }
.chat-settings__row .app-icon { color:var(--portal-muted); }
.chat-settings p { margin:0 0 14px; color:var(--portal-muted); font-size:14px; line-height:1.6; }
.chat-settings p + p { margin-top:-8px; }
.chat-settings__receipt { border-top:1px solid var(--portal-border); }
.chat-settings__receipt summary { padding:15px 0; cursor:pointer; font-size:16px; color:var(--portal-text); }
.chat-settings__receipt p:first-of-type { white-space:pre-line; font-variant-numeric:tabular-nums; color:var(--portal-text); }
.chat-settings [role=alert] { color:var(--screen-color-danger); }
.chat-settings .chat-settings__row:not(:first-child) { border-top:1px solid var(--portal-border); padding:0; }
.chat-settings__blocked { display:flex; align-items:center; gap:10px; width:100%; margin:0 0 14px; padding:12px; border:0; border-radius:14px; color:var(--portal-text); background:var(--portal-accent-soft); text-align:left; font-size:14px; line-height:1.5; }
.chat-settings__blocked :is(.app-icon,strong) { color:var(--portal-ember); white-space:nowrap; }
.chat-settings__blocked strong { margin-left:auto; }
.chat-settings button.chat-settings__row:active { color:var(--portal-accent); }
.chat-settings [role=switch] { display:grid; place-items:center; flex:none; height:44px; width:50px; padding:0; border:0; background:transparent; }
.chat-settings [role=switch] span { display:flex; box-sizing:border-box; width:50px; background:var(--portal-control-border,#777); padding:3px; border-radius:16px; }
.chat-settings [role=switch] span::before { display:block; content:''; height:24px; width:24px; background:white; border-radius:50%; }
.chat-settings [aria-checked=true] span { background:#00855b; justify-content:flex-end; }
.chat-settings [role=switch]:disabled { opacity:.6; }
</style>
