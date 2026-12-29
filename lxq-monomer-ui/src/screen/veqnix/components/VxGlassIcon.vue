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
      <clipPath :id="clipId">
        <path :d="icon.g" />
      </clipPath>
    </defs>
    <image v-if="art" :href="art" width="64" height="64" />
    <g v-else>
    <path
      :d="icon.b"
      transform="translate(0 3)"
      filter="url(#vxgi-g)"
      style="fill: var(--glow, #4995F3); opacity: var(--go, .32)"
    />
    <path :d="icon.b" fill="url(#vxgi-b)" />
    <path :d="icon.h" style="fill: var(--f1, #C7E4FD); opacity: var(--fo, .55)" />
    <path :d="icon.g" fill="url(#vxgi-f)" />
    <g :clip-path="`url(#${clipId})`">
      <path :d="icon.b" fill="url(#vxgi-b)" filter="url(#vxgi-g)" />
    </g>
    <path :d="icon.r" fill="url(#vxgi-r)" style="opacity: var(--rim, 1)" />
    <path v-if="icon.d" :d="icon.d" style="fill: var(--det, #FFFFFF)" />
    </g>
  </svg>
</template>

<script>
import { shallowRef } from 'vue'
import { CORE_GLASS_ICONS } from '../design/icons-core'

const extraGlassIcons = shallowRef(null)
let extraPromise = null

function ensureExtraGlassIcons() {
  if (extraGlassIcons.value || extraPromise) return
  extraPromise = import('../design/icons-glass-extra').then((mod) => {
    extraGlassIcons.value = mod.EXTRA_GLASS_ICONS
  }).catch(() => {
    extraPromise = null
  })
}

let sharedDefsMounted = false
function ensureSharedDefs() {
  if (sharedDefsMounted || typeof document === 'undefined') return
  if (document.getElementById('vx-glass-shared-defs')) {
    sharedDefsMounted = true
    return
  }
  const ns = 'http://www.w3.org/2000/svg'
  const svg = document.createElementNS(ns, 'svg')
  svg.id = 'vx-glass-shared-defs'
  svg.setAttribute('aria-hidden', 'true')
  svg.setAttribute('width', '0')
  svg.setAttribute('height', '0')
  svg.style.cssText = 'position:absolute;width:0;height:0;overflow:hidden;pointer-events:none'
  svg.innerHTML = `<defs>
    <linearGradient id="vxgi-b" x1="0" y1="24" x2="0" y2="58" gradientUnits="userSpaceOnUse">
      <stop offset="0" style="stop-color: var(--a1, #5CABFD)" />
      <stop offset="1" style="stop-color: var(--a2, #1E6FE8)" />
    </linearGradient>
    <linearGradient id="vxgi-f" x1="8" y1="6" x2="44" y2="50" gradientUnits="userSpaceOnUse">
      <stop offset="0" style="stop-color: var(--f1, #C7E4FD)" />
      <stop offset="1" style="stop-color: var(--f2, #91C6FE)" />
    </linearGradient>
    <linearGradient id="vxgi-r" x1="6" y1="6" x2="46" y2="50" gradientUnits="userSpaceOnUse">
      <stop offset="0" stop-color="#FFFFFF" />
      <stop offset="0.45" stop-color="#FFFFFF" stop-opacity="0.25" />
      <stop offset="1" stop-color="#FFFFFF" stop-opacity="0.85" />
    </linearGradient>
    <filter id="vxgi-g" x="0" y="0" width="80" height="80" filterUnits="userSpaceOnUse">
      <feGaussianBlur stdDeviation="5" />
    </filter>
  </defs>`
  document.body.appendChild(svg)
  sharedDefsMounted = true
}
</script>

<script setup>
import { computed, onMounted, useId } from 'vue'

const props = defineProps({
  name: { type: String, required: true },
  size: { type: [Number, String], default: 30 }
})

const serviceArt = { job:'jobs', mail:'subscribe', bot:'assistant', grid:'all', progress:'progress', resume:'resume', music:'music' }
const art = computed(() => {
  const file = serviceArt[props.name]
  return file ? '/img/service-icons/' + file + '.webp' : ''
})
const clipId = `vxgi-c-${useId()}`

onMounted(ensureSharedDefs)

const icon = computed(() => {
  if (CORE_GLASS_ICONS[props.name]) return CORE_GLASS_ICONS[props.name]
  const extra = extraGlassIcons.value
  if (extra) return extra[props.name] || CORE_GLASS_ICONS.home
  ensureExtraGlassIcons()
  return CORE_GLASS_ICONS.home
})
</script>

<style scoped>
.vx-glass-icon {
  display: block;
  flex: none;
  overflow: visible;
}
</style>
