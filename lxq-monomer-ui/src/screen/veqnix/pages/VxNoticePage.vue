<template>
  <div class="vx-page vx-notice-page">
    <VxTopBar mode="detail" title="消息通知" back-label="返回我的" :edge-fade="edgeFade" />

    <VxStateView
      v-if="!alerts.supported"
      icon="bell"
      :icon-size="128"
      title="当前客户端不支持系统通知"
      desc="升级到最新版 veqnix 后可开启新消息提醒、锁屏预览与备用推送"
    />

    <section v-else class="chat-settings" aria-label="应用通知设置">
      <!-- 实时锁屏通知效果预览（中性示例，不含写死人名） -->
      <div class="vx-lock-preview">
        <div class="vx-lock-scrim"></div>
        <div class="vx-lock-clock">
          <span class="vx-lock-date">{{ todayDateLabel }}</span>
          <strong class="vx-lock-time">{{ clockText }}</strong>
        </div>

        <div class="vx-lock-notifs">
          <template v-if="!alerts.wanted">
            <div class="vx-lock-muted">新消息通知已关闭，锁屏保持安静</div>
          </template>
          <template v-else-if="alerts.preview && alerts.previewSupported">
            <div class="vx-lock-banner">
              <span class="vx-lb-av">友</span>
              <div class="vx-lb-copy">
                <div class="vx-lb-top"><strong>联系人</strong><span>现在</span></div>
                <p>发来 2 张新照片</p>
              </div>
            </div>
            <div class="vx-lock-banner">
              <span class="vx-lb-av is-alt">群</span>
              <div class="vx-lb-copy">
                <div class="vx-lb-top"><strong>群聊消息</strong><span>2 分钟前</span></div>
                <p>群成员：稍后出发</p>
              </div>
            </div>
          </template>
          <template v-else>
            <div class="vx-lock-banner">
              <span class="vx-lb-av">V</span>
              <div class="vx-lb-copy">
                <div class="vx-lb-top"><strong>veqnix</strong><span>现在</span></div>
                <p>你收到 2 条新消息</p>
              </div>
            </div>
          </template>
        </div>
      </div>

      <!-- 系统拦截提示条 -->
      <button v-if="alerts.blocked && alerts.wanted" class="vx-blocked-bar chat-settings__blocked vx-tap" type="button" @click="messageSettings">
        <VxIcon name="alert-circle" :size="20" class="vx-blocked-ic" />
        <span class="vx-callout">
          {{ alerts.channelBlocked ? '系统已关闭「聊天消息」分类' : '系统通知已关闭，暂时收不到提醒' }}
        </span>
        <strong class="vx-blocked-cta">去设置</strong>
      </button>

      <!-- 核心开关卡片（严格按 alerts.supported / previewSupported / vendorAvailable 显示） -->
      <div class="vx-card vx-group-card">
        <div class="vx-notice-row">
          <VxGlassIcon name="bell" :size="40" />
          <div class="vx-nr-copy">
            <strong class="vx-row-title">新消息通知</strong>
            <span class="vx-caption">点击通知可进入会话，后台接收时保留一条静默通知</span>
          </div>
          <VxSwitch
            label="新消息通知"
            :model-value="alerts.wanted"
            :disabled="alerts.busy"
            @update:model-value="changeNotifications"
          />
        </div>

        <template v-if="alerts.enabled && alerts.previewSupported">
          <div class="vx-notice-row">
            <VxGlassIcon name="chat" :size="40" />
            <div class="vx-nr-copy">
              <strong class="vx-row-title">消息预览</strong>
              <span class="vx-caption">{{ alerts.preview ? '显示发送者和内容' : '隐藏内容' }}，锁屏展示受系统隐私设置控制</span>
            </div>
            <VxSwitch
              label="消息预览"
              :model-value="alerts.preview"
              :disabled="alerts.busy"
              @update:model-value="changePreview"
            />
          </div>
        </template>

        <template v-if="alerts.enabled && (alerts.vendorAvailable || alerts.vendorEnabled)">
          <div class="vx-notice-row">
            <VxGlassIcon name="cloud" :size="40" />
            <div class="vx-nr-copy">
              <strong class="vx-row-title">备用推送</strong>
              <span class="vx-caption">后台连接中断时由厂商通道代发，只提示有新消息、不带内容</span>
              <span v-if="alerts.vendorEnabled" class="vx-caption vx-vendor-status" role="status">
                {{ !alerts.vendorAvailable
                  ? '服务器暂未开通此通道。'
                  : alerts.vendorBound
                    ? '本机已注册，离线送达取决于手机系统和通道权限。'
                    : '正在等待设备注册，联网后可重新进入此页。' }}
              </span>
            </div>
            <VxSwitch
              label="备用推送"
              :model-value="alerts.vendorEnabled"
              :disabled="alerts.busy"
              @update:model-value="changeVendor"
            />
          </div>
        </template>
      </div>

      <!-- 上次后台接收记录 -->
      <details v-if="alerts.enabled && alerts.backgroundReport" class="vx-card vx-receipt-card">
        <summary class="vx-row-title vx-receipt-summary">上次后台接收记录</summary>
        <p class="vx-callout vx-receipt-log">{{ alerts.backgroundReport }}</p>
        <p class="vx-caption" style="margin: 6px 0 0;">记录仅保存在本机。通知提交后，锁屏显示和声音由系统控制。</p>
      </details>

      <!-- 系统级设置快捷入口 -->
      <div class="vx-card vx-group-card" style="margin-top: 16px;">
        <button v-if="alerts.guide && (alerts.enabled || alerts.blocked)" type="button" class="vx-nav-row vx-tap" @click="messageSettings">
          <div class="vx-nav-copy">
            <span class="vx-row-title">锁屏与声音设置</span>
            <span class="vx-caption">在「聊天消息」中允许锁屏提醒和声音</span>
          </div>
          <span class="vx-nav-right">
            <span class="vx-caption">{{ alerts.blocked ? '被拦截' : '去设置' }}</span>
            <VxIcon name="chevron-right" :size="18" />
          </span>
        </button>

        <button v-if="alerts.background" type="button" class="vx-nav-row vx-tap" @click="backgroundSettings">
          <div class="vx-nav-copy">
            <span class="vx-row-title">后台运行设置</span>
            <span class="vx-caption">
              {{ alerts.restricted
                ? '系统已限制云门户后台运行，可能收不到消息。请在应用设置中允许后台运行。'
                : (alerts.batteryExempt ? '已允许忽略电池优化。' : '建议允许自启动与后台运行，防止划掉后断连。') }}
            </span>
          </div>
          <VxIcon name="chevron-right" :size="18" class="vx-nav-arrow" />
        </button>

        <button type="button" class="vx-nav-row vx-tap" @click="notificationSettings">
          <div class="vx-nav-copy">
            <span class="vx-row-title">系统通知设置</span>
            <span class="vx-caption">打开手机系统应用通知管理</span>
          </div>
          <VxIcon name="chevron-right" :size="18" class="vx-nav-arrow" />
        </button>
      </div>

      <p v-if="alerts.blocked && !alerts.wanted" class="vx-caption vx-notice-note" role="status">
        系统未允许通知，请在系统设置中开启后重试。
      </p>
      <p v-if="alerts.error" class="vx-caption vx-notice-err" role="alert">{{ alerts.error }}</p>
    </section>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import {
  backgroundSettings,
  changeNotifications,
  changePreview,
  changeVendor,
  messageSettings,
  mobileNotifications as alerts,
  notificationSettings
} from '@/screen/features/im/mobileNotifications'
import VxTopBar from '../components/VxTopBar.vue'
import VxGlassIcon from '../components/VxGlassIcon.vue'
import VxIcon from '../components/VxIcon.vue'
import VxSwitch from '../components/VxSwitch.vue'
import VxStateView from '../components/VxStateView.vue'

defineProps({ edgeFade: { type: Number, default: 0 } })

const now = ref(new Date())
let timer = null

const todayDateLabel = computed(() => {
  const d = now.value
  return `${d.getMonth() + 1} 月 ${d.getDate()} 日，星期${['日', '一', '二', '三', '四', '五', '六'][d.getDay()]}`
})

const clockText = computed(() => {
  const d = now.value
  return `${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`
})

onMounted(() => {
  timer = window.setInterval(() => { now.value = new Date() }, 30000)
})
onBeforeUnmount(() => clearInterval(timer))
</script>

<style scoped>
/* 锁屏效果实时卡片 */
.vx-lock-preview {
  position: relative;
  border-radius: 30px;
  min-height: 276px;
  padding: 24px 18px 18px;
  overflow: hidden;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  margin-bottom: 16px;
  background: linear-gradient(#0c163844,#06143880),url("/images/liquid/C2.jpg") center 40%/cover;
  box-shadow: var(--vx-sh-raised);
}

.vx-lock-scrim {
  position: absolute;
  inset: 0;
  background:
    radial-gradient(circle at 78% 42%, rgba(255, 236, 178, 0.52), transparent 52%),
    linear-gradient(180deg, rgba(16, 20, 30, 0.14), rgba(16, 20, 30, 0.34));
  pointer-events: none;
}

.vx-lock-clock {
  position: relative;
  z-index: 2;
  text-align: center;
  color: #fff;
}

.vx-lock-date {
  display: block;
  font-size: 14px;
  font-weight: 500;
  opacity: 0.92;
}

.vx-lock-time {
  display: block;
  font-size: 58px;
  line-height: 64px;
  font-weight: 700;
  letter-spacing: -0.03em;
  font-variant-numeric: tabular-nums;
}

.vx-lock-notifs {
  position: relative;
  z-index: 2;
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin-top: 12px;
}

.vx-lock-muted {
  padding: 14px 16px;
  border-radius: 20px;
  background: rgba(255, 255, 255, 0.22);
  color: #fff;
  font-size: 13px;
  text-align: center;
}

.vx-lock-banner {
  padding: 12px 14px;
  border-radius: 22px;
  background: rgba(255, 255, 255, 0.88);
  display: flex;
  align-items: center;
  gap: 12px;
  color: #161c24;
}

.vx-lb-av {
  width: 38px;
  height: 38px;
  border-radius: 50%;
  background: var(--own);
  color: var(--on);
  font-size: 15px;
  font-weight: 700;
  display: flex;
  align-items: center;
  justify-content: center;
  flex: none;
}

.vx-lb-av.is-alt {
  background: #f0dfd1;
  color: #6b472b;
}

.vx-lb-copy {
  flex: 1;
  min-width: 0;
}

.vx-lb-top {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 8px;
}

.vx-lb-top strong { font-size: 14px; }
.vx-lb-top span { font-size: 11px; color: #5b6472; }
.vx-lb-copy p { margin: 2px 0 0; font-size: 13px; color: #2d3644; }

.vx-blocked-bar {
  width: 100%;
  margin-bottom: 14px;
  padding: 14px 16px;
  border-radius: 20px;
  background: color-mix(in srgb, var(--err) 12%, var(--card));
  color: var(--ink);
  display: flex;
  align-items: center;
  gap: 10px;
  text-align: left;
}

.vx-blocked-ic,
.vx-blocked-cta {
  color: var(--err);
  flex: none;
}

.vx-blocked-cta {
  margin-left: auto;
  font-size: 14px;
}

.vx-group-card {
  padding: 6px 16px;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.vx-notice-row {
  min-height: 68px;
  padding: 8px 0;
  display: flex;
  align-items: center;
  gap: 12px;
}

.vx-nr-copy {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.vx-vendor-status {
  color: var(--on);
  margin-top: 2px;
}

.vx-receipt-card {
  margin-top: 16px;
  padding: 14px 18px;
}

.vx-receipt-summary {
  cursor: pointer;
  min-height: 44px;
  display: flex;
  align-items: center;
}

.vx-receipt-log {
  margin: 8px 0 0;
  white-space: pre-line;
  font-variant-numeric: tabular-nums;
  color: var(--ink);
}

.vx-nav-row {
  width: 100%;
  min-height: 60px;
  padding: 8px 0;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  text-align: left;
}

.vx-nav-copy {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.vx-nav-right {
  display: flex;
  align-items: center;
  gap: 4px;
  color: var(--sub);
  flex: none;
}

.vx-nav-arrow {
  color: var(--sub);
  flex: none;
}

.vx-notice-err {
  margin: 12px 4px 0;
  color: var(--err);
}

.vx-notice-note {
  margin: 12px 4px 0;
  color: var(--sub);
}

@media (max-height: 640px) {
  .vx-lock-preview {
    min-height: 124px;
    padding: 12px 14px;
    margin-bottom: 12px;
    border-radius: 24px;
  }
  .vx-lock-time {
    font-size: 36px;
    line-height: 40px;
  }
  .vx-lock-notifs {
    margin-top: 8px;
    gap: 6px;
  }
  .vx-lock-banner {
    padding: 8px 12px;
    border-radius: 16px;
  }
  .vx-notice-row {
    min-height: 56px;
    padding: 6px 0;
  }
  .vx-nav-row {
    min-height: 50px;
    padding: 6px 0;
  }
}
</style>
