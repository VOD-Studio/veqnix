<template>
  <!-- 门户公共区域（排行榜/论坛/游戏等）的资料卡宿主：单例状态渲染 + 轻量提示条
       elevated=true（z-index 9100）：从对手选择器(9000)/大厅邀请弹层(9050)等高层级浮层里点头像时卡片不被遮住 -->
  <ProfileCard :visible="state.visible" :loading="state.loading" :profile="state.profile"
               :self-id="auth.userInfo?.userId" :x="state.x" :y="state.y" :trigger="state.trigger" elevated
               @close="state.visible = false" @saved="onSaved" @message="onMessage"
               @error="feedback.error" />
</template>

<script setup>
import { useRouter } from 'vue-router'
import ProfileCard from '@/screen/features/im/ProfileCard.vue'
import feedback from '@/utils/feedback'
import { usePortalProfileCard } from '@/screen/features/im/profileCard'
import { useAuthStore } from '@/screen/app/store/auth'
import { useImStore } from '@/screen/app/store/im'
import { useRemarkStore } from '@/screen/app/store/remark'
import { useBackLayer } from '@/screen/veqnix/composables/useBackLayer'

const state = usePortalProfileCard()
const auth = useAuthStore()
const im = useImStore()
const remarks = useRemarkStore()
const router = useRouter()

// 资料卡属于当前页面上的浮层。原生返回键优先关闭它，避免直接离开论坛、动态或牌桌。
useBackLayer(() => state.visible, () => {
  state.visible = false
  state.trigger = null
})

/** 资料卡保存（备注/签名/头像）：卡片与 IM 本地缓存、全局备注映射三处同步 */
function onSaved(profile, message) {
  state.profile = profile
  im.applyUserProfile(profile)
  remarks.applyProfile(profile)
  feedback.success(message || '资料已保存')
}

/** 「发消息」：跳聊天页并自动创建/切换与该用户的单聊会话 */
function onMessage(userId) {
  state.visible = false
  router.push({ name: 'PortalChat', query: { userId } })
}

</script>
