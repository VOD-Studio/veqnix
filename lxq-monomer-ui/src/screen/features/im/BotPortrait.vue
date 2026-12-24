<template>
  <AvatarPendant v-if="src" :src="src" :name="name" :size="size" />
  <svg v-else class="bot-portrait" aria-hidden="true" :width="size" :height="size" viewBox="0 0 80 80">
    <g transform="rotate(-7 40 40)">
      <path d="M40 22V10" stroke="currentColor" stroke-width="3.5"/>
      <circle cx="40" cy="8" r="5.4" fill="#ff9159" />
      <circle cx="38.6" cy="6.4" r="1.8" fill="#fff4cf" />
      <rect x="2" y="34" width="76" height="20" rx="8" fill="currentColor" />
      <rect x="9" y="17" width="62" height="49" rx="22" fill="#f6f7ff" stroke="currentColor" stroke-width="1.6" />
      <path d="M13 53q5 12 19 12h16q14 0 19-12-6 8-19 8H32q-13 0-19-8" fill="#cdd2ee" />
      <rect x="15" y="28" width="50" height="31" rx="14" fill="#201e40" />
      <path d="M21 36q5-5 12-5h14" fill="none" stroke="#504d78" stroke-width="2.5" stroke-linecap="round" />
      <g class="eyes" fill="none" stroke="#78f7f2" stroke-width="5" stroke-linecap="round">
        <path d="M29 40v6m22-6v6" />
        <path d="M37 48q3 4 6 0" stroke-width="2" />
      </g>
      <path d="M22 49h3m30 0h3" stroke="#ff9cba" stroke-width="2.5" stroke-linecap="round" />
    </g>
  </svg>
</template>

<script setup>
import AvatarPendant from './AvatarPendant.vue'
defineProps({ name:String, src:String, size:{ type:Number, default:48 } })
</script>

<style scoped>
.bot-portrait { color:var(--portal-accent); flex:none;  }
@media (prefers-reduced-motion:no-preference) {
  html:not([data-ambient-paused],[data-ambient-inactive]) .eyes { animation:blink 3.8s steps(1,end) 2; }
  @keyframes blink { 0%,38%,100% { transform:none; } 35% { transform:translateY(39px) scaleY(.1); } }
}
</style>
