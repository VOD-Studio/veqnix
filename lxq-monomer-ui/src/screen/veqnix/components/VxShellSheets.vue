<template>
  <VxSheet fullscreen :open="isPolicy" :title="menu === 'privacy' ? '隐私政策' : '用户服务协议'" @close="menu = ''">
    <VxLegalUpdatesPage v-if="isPolicy" :key="menu" :policy-key="menu" />
  </VxSheet>

  <!-- 站内通知抽屉（顶栏铃铛唤起，复用 notify store） -->
  <VxNotifySheet :open="menu === 'notify'" @close="menu = ''" />

  <!-- 全部服务抽屉（游客与登录态共用，支持别名搜索与分类筛选） -->
  <VxAllServicesSheet :open="menu === 'navigation'" @close="menu = ''" />

  <!-- 通知冲突提醒（沿用原生通道状态，标题与验收文案一致） -->
  <VxSheet :open="alerts.showConflict" :title="alerts.channelBlocked ? '聊天消息提醒已关闭' : '系统通知已关闭'" @close="alerts.showConflict = false">
    <p class="vx-body" style="margin: 0 0 18px; color: var(--sub);">
      {{ alerts.channelBlocked ? '「聊天消息」分类已被关闭，新消息不会响铃或显示在锁屏上。' : '系统关闭了 veqnix 的通知权限，新消息将无法提醒你。' }}
    </p>
    <div style="display: flex; flex-direction: column; gap: 10px;">
      <button type="button" class="vx-btn-solid" style="width: 100%;" @click="messageSettings">去系统设置</button>
      <button type="button" class="vx-btn-soft lg" style="width: 100%;" @click="alerts.showConflict = false">稍后再说</button>
    </div>
  </VxSheet>
</template>

<script setup>
import { computed, defineAsyncComponent, inject } from 'vue'
import { mobileNotifications as alerts, messageSettings } from '@/screen/features/im/mobileNotifications'
import VxSheet from './VxSheet.vue'
import VxNotifySheet from './VxNotifySheet.vue'
import VxAllServicesSheet from './VxAllServicesSheet.vue'

const VxLegalUpdatesPage = defineAsyncComponent(() => import('../pages/VxLegalUpdatesPage.vue'))
const menu = inject('vx-menu')
const isPolicy = computed(() => menu.value === 'privacy' || menu.value === 'terms')
</script>
