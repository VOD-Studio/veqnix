<template>
  <svg aria-hidden="true" width="0" height="0" class="yd-defs">
    <defs>
      <filter id="yd-stroke" x="-22%" y="-22%" width="144%" height="144%" color-interpolation-filters="sRGB">
        <feTurbulence baseFrequency=".31" numOctaves="2" seed="7" result="bristles" />
        <feDisplacementMap in="SourceGraphic" in2="bristles" scale="1.15" xChannelSelector="R" yChannelSelector="G"/>
      </filter>
    </defs>
  </svg>
  <Teleport to="body">
    <div aria-hidden="true" class="yd-canvas" :class="{ 'yd-canvas--quiet': quiet }">
      <YunduArt v-if="!quiet" :key="scene" :scene="scene" />
      <canvas v-if="!quiet" ref="mountains" class="yd-mountains"></canvas>
    </div>
    <i v-for="point in pulses" :key="point.id" class="yd-ripple" aria-hidden="true"
       :style="{left: point.x + 'px', top: point.y + 'px'}" @animationend.self="remove(point.id)"></i>
  </Teleport>
</template>

<script setup>
import { computed, onBeforeUnmount, ref, watch, watchPostEffect } from 'vue'
import { useRoute } from 'vue-router'
import { usePreferredReducedMotion, useEventListener, useDocumentVisibility } from '@vueuse/core'
import { useThemeStore } from '@/screen/app/store/theme'
import YunduArt from './YunduArt.vue'

const theme = useThemeStore()
const route = useRoute()
const reduce = usePreferredReducedMotion()
const visibility = useDocumentVisibility()
const paused = computed(() => theme.ambientPaused || theme.decoration === 'off' || reduce.value === 'reduce' || visibility.value !== 'visible')
const quiet = computed(() => route.name === 'Home' || route.meta.immersiveGame || route.path.startsWith('/admin'))
const scenes = {
  PortalDownload: 'boats', PositionList: 'mountain', JobDetail: 'pine', ProgressQuery: 'boats', ApplySuccess: 'crane',
  ScreeningFlow: 'river', MyResumes: 'books', ResumeShare: 'plum', Workbench: 'pagoda',
  CandidateManage: 'crane', FlowResult: 'willow', RuleManage: 'bamboo', PositionManage: 'bridge',
  UserLogin: 'bamboo', UserRegister: 'crane', ForgotPassword: 'willow', HrLogin: 'pagoda',
  PortalQqInvite: 'crane', SocialCallback: 'bridge', PortalMusic: 'guqin', Subscribe: 'pagoda',
  PortalChat: 'bamboo', AiAssistant: 'boats', UserCenter: 'crane', PortalForum: 'pavilion',
  PortalForumDetail: 'willow', PortalUserMoments: 'lotus', PortalGame: 'chess'
}
const mountains = ref(null)
watchPostEffect(() => {
  if (mountains.value) drawHills(mountains.value, route.path)
})

// 每条路径的山脊固定，路由切换时才绘制，不使用逐帧动画。
function drawHills(canvas, path) {
  let seed = 72
  for (const char of path) seed = (Math.imul(seed, 31) + char.charCodeAt(0)) >>> 0
  const random = () => ((seed = (Math.imul(seed, 1664525) + 1013904223) >>> 0) / 4294967296)
  const noise = () => random() - .5
  const ctx = canvas.getContext('2d')
  if (!ctx) return
  const width = canvas.width = 1560
  const height = canvas.height = 350
  const wash = ctx.createLinearGradient(0, 110, 0, height)
  wash.addColorStop(0, 'rgba(63,102,93,.28)')
  wash.addColorStop(1, 'rgba(96,146,135,0)')
  for (let layer = 0; layer < 3; layer++) {
    const frequency = 20 + random() * 18
    const phase = random() * 5
    const grove = .1 + random() * .8
    const ridge = []
    ctx.fillStyle = wash
    ctx.beginPath()
    ctx.moveTo(0, height)
    for (let x = 0; x <= width; x += 3) {
      const scale = .6 + Math.cos(x / 320 + phase) * .23
      const slope = (1 - layer * .17) * (.6 + Math.cos(x / 120 + phase) * .3) * 145
      const y = .77 * height + layer * 37 - scale * (slope + Math.sin(x / frequency) * 10 + Math.sin(x / 12) * 4) + noise() * 6
      ctx.lineTo(x, y)
      if (Math.abs(x / width - grove) <= .16) ridge.push([x, y])
    }
    ctx.lineTo(width, height)
    ctx.closePath()
    ctx.fill()
    ctx.fillStyle = 'rgba(40,67,61,.095)'
    for (const [x, y] of ridge) {
      if (random() < .37) continue
      const size = random() * 13
      for (let j = 0; j < 4; j++) {
        ctx.beginPath()
        ctx.ellipse(x + noise() * 6, y - j * size / 4, 1 + random() * 4, 1 + random() * 3, noise(), 0, Math.PI * 2)
        ctx.fill()
      }
    }
  }
}
const scene = computed(() => scenes[route.name] || 'river')
const pulses = ref([])
let seq = 0
function remove(id) { pulses.value = pulses.value.filter(p => p.id !== id) }
watch(paused, value => {
  document.documentElement.toggleAttribute('data-yd-paused', value)
  if (value) pulses.value = []
}, { immediate: true })
useEventListener(document, 'pointerdown', event => {
  if (paused.value || !event.isPrimary || event.button !== 0 || event.target.closest?.('textarea,input,select,[contenteditable="true"],video,canvas')) return
  pulses.value = [...pulses.value.slice(-4), { id: ++seq, x: event.clientX, y: event.clientY }]
}, { passive:true, capture:true })
onBeforeUnmount(() => document.documentElement.removeAttribute('data-yd-paused'))
</script>
