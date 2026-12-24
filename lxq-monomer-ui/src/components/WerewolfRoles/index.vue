<template>
  <!-- 狼人杀中立身份牌组件（游戏中心预览/房间页说明共用；纯展示，零业务逻辑） -->
  <div class="wf-roles" :class="{ 'is-compact': compact }">
    <div v-for="role in ROLES" :key="role.code" class="wf-roles__card"
      :class="[`is-${role.tone}`, { 'is-compact': compact }]">
      <span class="wf-roles__icon" aria-hidden="true">{{ role.icon }}</span>
      <span class="wf-roles__name">{{ role.name }}</span>
      <span v-if="!compact" class="wf-roles__desc">{{ role.desc }}</span>
    </div>
  </div>
</template>

<script setup>
defineProps({
  /** 紧凑模式（只显示图标+名字，预览卡用） */
  compact: { type: Boolean, default: false }
})

const ROLES = [
  { code: 'WEREWOLF', name: '狼人', icon: '🐺', tone: 'wolf', desc: '夜晚与同伴袭击一名玩家' },
  { code: 'SEER', name: '预言家', icon: '🔮', tone: 'god', desc: '每晚查验一名玩家的阵营' },
  { code: 'WITCH', name: '女巫', icon: '⚗️', tone: 'god', desc: '一瓶解药一瓶毒药,一晚一瓶' },
  { code: 'HUNTER', name: '猎人', icon: '🎯', tone: 'god', desc: '出局时可开枪带走一人' },
  { code: 'GUARD', name: '守卫', icon: '🛡️', tone: 'god', desc: '守护一人免受袭击,不可连守' },
  { code: 'VILLAGER', name: '平民', icon: '🌾', tone: 'good', desc: '靠发言与投票找出狼人' }
]
</script>

<style scoped>
.wf-roles { display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:10px; }
.wf-roles.is-compact { grid-template-columns:repeat(6,minmax(0,1fr));gap:6px; }
.wf-roles__card { display:flex;flex-direction:column;align-items:center;gap:4px;padding:10px 6px;background:var(--screen-bg-card,#1a2030);border:1px solid var(--screen-border-color,#2a3242);border-radius:10px;text-align:center; }
.wf-roles__card.is-wolf { border-color:var(--screen-color-cinnabar,#d9534f); }
.wf-roles__card.is-god { border-color:var(--screen-color-jade,#3f8f5f); }
.wf-roles__icon { font-size:20px;line-height:1; }
.wf-roles__name { color:var(--screen-text-primary,#e8edf4);font-size:12px;font-weight:700; }
.wf-roles__desc { color:var(--screen-text-secondary,#8a94a4);font-size:10px;line-height:1.4; }
@media (max-width:640px){ .wf-roles,.wf-roles.is-compact { grid-template-columns:repeat(2,minmax(0,1fr)); } }
</style>
