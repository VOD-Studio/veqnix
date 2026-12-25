<template>
  <svg
    v-if="icon"
    :width="size"
    :height="size"
    viewBox="0 0 64 64"
    fill="none"
    aria-hidden="true"
    class="vx-glass-icon"
  >
    <defs>
      <linearGradient :id="`b${uid}`" x1="0" y1="24" x2="0" y2="58" gradientUnits="userSpaceOnUse">
        <stop offset="0" style="stop-color: var(--a1, #5CABFD)" />
        <stop offset="1" style="stop-color: var(--a2, #1E6FE8)" />
      </linearGradient>
      <linearGradient :id="`f${uid}`" x1="8" y1="6" x2="44" y2="50" gradientUnits="userSpaceOnUse">
        <stop offset="0" style="stop-color: var(--f1, #C7E4FD)" />
        <stop offset="1" style="stop-color: var(--f2, #91C6FE)" />
      </linearGradient>
      <linearGradient :id="`r${uid}`" x1="6" y1="6" x2="46" y2="50" gradientUnits="userSpaceOnUse">
        <stop offset="0" stop-color="#FFFFFF" />
        <stop offset="0.45" stop-color="#FFFFFF" stop-opacity="0.25" />
        <stop offset="1" stop-color="#FFFFFF" stop-opacity="0.85" />
      </linearGradient>
      <clipPath :id="`c${uid}`">
        <path :d="icon.g" />
      </clipPath>
      <filter :id="`g${uid}`" x="0" y="0" width="80" height="80" filterUnits="userSpaceOnUse">
        <feGaussianBlur stdDeviation="5" />
      </filter>
    </defs>
    <path
      :d="icon.b"
      transform="translate(0 3)"
      :filter="`url(#g${uid})`"
      style="fill: var(--glow, #4995F3); opacity: var(--go, .32)"
    />
    <path :d="icon.b" :fill="`url(#b${uid})`" />
    <path :d="icon.h" style="fill: var(--f1, #C7E4FD); opacity: var(--fo, .55)" />
    <path :d="icon.g" :fill="`url(#f${uid})`" />
    <g :clip-path="`url(#c${uid})`">
      <path :d="icon.b" :fill="`url(#b${uid})`" :filter="`url(#g${uid})`" />
    </g>
    <path :d="icon.r" :fill="`url(#r${uid})`" style="opacity: var(--rim, 1)" />
    <path v-if="icon.d" :d="icon.d" style="fill: var(--det, #FFFFFF)" />
  </svg>
</template>

<script setup>
import { computed } from 'vue'
import { GLASS_ICONS } from '../design/icons-data'

let seq = 0

const props = defineProps({
  name: { type: String, required: true },
  size: { type: [Number, String], default: 30 }
})

const uid = `vxgi${++seq}`
const icon = computed(() => GLASS_ICONS[props.name] || GLASS_ICONS.home)
</script>

<style scoped>
.vx-glass-icon {
  display: block;
  flex: none;
  overflow: visible;
}
</style>
