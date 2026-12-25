<template>
  <div class="vx-page vx-notice-page">
    <VxTopBar mode="detail" title="消息通知" :edge-fade="edgeFade" />

    <!-- 实时锁屏通知效果预览（AppNotice 1:1 复刻） -->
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
        <template v-else-if="alerts.preview">
          <div class="vx-lock-banner">
            <span class="vx-lb-av">知</span>
            <div class="vx-lb-copy">
              <div class="vx-lb-top"><strong>许知夏</strong><span>现在</span></div>
              <p>给你发了 2 张照片</p>
            </div>
          </div>
          <div class="vx-lock-banner">
            <span class="vx-lb-av is-alt">山</span>
            <div class="vx-lb-copy">
              <div class="vx-lb-top"><strong>周末去爬山</strong><span>2 分钟前</span></div>
              <p>阿柚：我带咖啡</p>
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

    <!-- 三个核心开关 -->
    <div class="vx-card vx-group-card">
      <div class="vx-notice-row">
        <VxGlassIcon name="bell" :size="40" />
        <div class="vx-nr-copy">
          <strong class="vx-row-title">新消息通知</strong>
          <span class="vx-caption">来了消息就提醒</span>
        </div>
        <VxSwitch
          :model-value="alerts.wanted"
          :disabled="alerts.busy"
          @update:model-value="onToggleNotifications"
        />
      </div>

      <div class="vx-notice-row">
        <VxGlassIcon name="chat" :size="40" />
        <div class="vx-nr-copy">
          <strong class="vx-row-title">显示内容</strong>
          <span class="vx-caption">锁屏上能看到谁说了什么</span>
        </div>
        <VxSwitch
          :model-value="alerts.preview"
          :disabled="!alerts.wanted || alerts.busy"
          @update:model-value="onTogglePreview"
        />
      </div>

      <div class="vx-notice-row">
        <VxGlassIcon name="cloud" :size="40" />
        <div class="vx-nr-copy">
          <strong class="vx-row-title">备用推送</strong>
          <span class="vx-caption">后台断开时也能收到，不带内容</span>
        </div>
        <VxSwitch
          :model-value="alerts.vendorEnabled"
          :disabled="!alerts.wanted || alerts.busy || !(alerts.vendorAvailable || alerts.vendorEnabled)"
          @update:model-value="changeVendor"
        />
      </div>
    </div>

    <!-- 系统级设置快捷入口 -->
    <div class="vx-card vx-group-card" style="margin-top: 16px;">
      <button type="button" class="vx-nav-row vx-tap" @click="messageSettings">
        <span class="vx-row-title">锁屏和声音</span>
        <span class="vx-nav-right">
          <span class="vx-caption">{{ alerts.blocked ? '被系统拦截' : '去系统设置' }}</span>
          <VxIcon name="chevron-right" :size="18" />
        </span>
      </button>

      <button type="button" class="vx-nav-row vx-tap" @click="backgroundSettings">
        <span class="vx-row-title">允许后台运行</span>
        <span class="vx-nav-right">
          <span class="vx-caption">{{ alerts.batteryExempt ? '已允许' : '建议开启' }}</span>
          <VxIcon name="chevron-right" :size="18" />
        </span>
      </button>
    </div>

    <p v-if="alerts.error" class="vx-caption vx-notice-err">{{ alerts.error }}</p>
    <p v-else-if="alerts.backgroundReport" class="vx-caption vx-notice-note">{{ alerts.backgroundReport }}</p>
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
  mobileNotifications as alerts
} from '@/screen/features/im/mobileNotifications'
import VxTopBar from '../components/VxTopBar.vue'
import VxGlassIcon from '../components/VxGlassIcon.vue'
import VxIcon from '../components/VxIcon.vue'
import VxSwitch from '../components/VxSwitch.vue'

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

function onToggleNotifications() {
  if (alerts.supported) changeNotifications()
  else alerts.wanted = !alerts.wanted
}

function onTogglePreview() {
  if (alerts.supported && alerts.previewSupported) changePreview()
  else alerts.preview = !alerts.preview
}

onMounted(() => {
  timer = setInterval(() => { now.value = new Date() }, 30000)
})
onBeforeUnmount(() => clearInterval(timer))
</script>

<style scoped>
/* 锁屏效果实时卡片 */
.vx-lock-preview {
  position: relative;
  border-radius: 30px;
  min-height: 296px;
  padding: 24px 18px 18px;
  overflow: hidden;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  margin-bottom: 18px;
  background: linear-gradient(155deg, #b89882 0%, #e0b77c 44%, #685c6b 100%);
  box-shadow: var(--vx-shadow-hero);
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
  font-size: 62px;
  line-height: 68px;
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
  backdrop-filter: blur(12px);
}

.vx-lock-banner {
  padding: 12px 14px;
  border-radius: 22px;
  background: rgba(255, 255, 255, 0.84);
  backdrop-filter: blur(14px);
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
  color: #5b3a24;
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

.vx-lb-top strong { font-size: 14px; font-weight: 700; }
.vx-lb-top span { font-size: 11px; color: #5b6370; }
.vx-lb-copy p { margin: 2px 0 0; font-size: 13px; color: #2b3340; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }

.vx-group-card {
  padding: 8px 18px;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.vx-notice-row {
  padding: 10px 0;
  display: flex;
  align-items: center;
  gap: 14px;
}

.vx-nr-copy {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.vx-nav-row {
  width: 100%;
  min-height: 52px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  text-align: left;
}

.vx-nav-right {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  color: var(--sub);
}

.vx-notice-err {
  margin: 14px 4px 0;
  color: var(--err);
}

.vx-notice-note {
  margin: 14px 4px 0;
  color: var(--sub);
}
</style>
