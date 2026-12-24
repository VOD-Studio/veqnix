<template>
  <!-- 原型：白发猫耳兜帽 + 星空紫瞳 + 双马尾 + 软糯围巾 + 招手动作 2D 灵动卡通形象 -->
  <div class="ai-mascot" :class="[`is-${mood}`, { 'is-orb': orb }]" :style="{ width: `${size}px`, height: `${size}px` }">
    <svg class="ai-mascot__svg" viewBox="0 0 140 140" fill="none" xmlns="http://www.w3.org/2000/svg" aria-hidden="true">
      <defs>
        <radialGradient :id="`${uid}-aura`" cx="50%" cy="50%" r="50%">
          <stop offset="0%" stop-color="#c084fc" stop-opacity="0.38" />
          <stop offset="65%" stop-color="#818cf8" stop-opacity="0.14" />
          <stop offset="100%" stop-color="#818cf8" stop-opacity="0" />
        </radialGradient>
        <linearGradient :id="`${uid}-hood`" x1="20" y1="10" x2="120" y2="122" gradientUnits="userSpaceOnUse">
          <stop offset="0%" stop-color="#ffffff" />
          <stop offset="55%" stop-color="#f7f4fc" />
          <stop offset="100%" stop-color="#e5def5" />
        </linearGradient>
        <linearGradient :id="`${uid}-hair`" x1="70" y1="24" x2="70" y2="122" gradientUnits="userSpaceOnUse">
          <stop offset="0%" stop-color="#ffffff" />
          <stop offset="52%" stop-color="#f3effb" />
          <stop offset="100%" stop-color="#dcd4f0" />
        </linearGradient>
        <linearGradient :id="`${uid}-skin`" x1="70" y1="52" x2="70" y2="108" gradientUnits="userSpaceOnUse">
          <stop offset="0%" stop-color="#fff7f3" />
          <stop offset="100%" stop-color="#fde8e1" />
        </linearGradient>
        <radialGradient :id="`${uid}-eye`" cx="50%" cy="46%" r="54%">
          <stop offset="0%" stop-color="#d8b4fe" />
          <stop offset="36%" stop-color="#9333ea" />
          <stop offset="76%" stop-color="#581c87" />
          <stop offset="100%" stop-color="#3b0764" />
        </radialGradient>
        <linearGradient :id="`${uid}-scarf`" x1="36" y1="98" x2="106" y2="132" gradientUnits="userSpaceOnUse">
          <stop offset="0%" stop-color="#ffffff" />
          <stop offset="60%" stop-color="#f1ecf9" />
          <stop offset="100%" stop-color="#dcd5ec" />
        </linearGradient>
        <filter :id="`${uid}-shadow`" x="-18%" y="-18%" width="136%" height="136%">
          <feDropShadow dx="0" dy="4" stdDeviation="4" flood-color="#4c1d95" flood-opacity="0.22" />
        </filter>
      </defs>

      <!-- 背景柔和紫光光晕 -->
      <circle class="ai-mascot__aura" cx="70" cy="72" r="62" :fill="`url(#${uid}-aura)`" />

      <!-- 背景星芒 -->
      <g>
        <path d="M22 30 L24 35 L29 37 L24 39 L22 44 L20 39 L15 37 L20 35 Z" fill="#e9d5ff" />
        <path d="M119 26 L120.7 30.3 L125 32 L120.7 33.7 L119 38 L117.3 33.7 L113 32 L117.3 30.3 Z" fill="#f5d0fe" />
        <circle cx="122" cy="86" r="2.6" fill="#c4b5fd" />
        <circle cx="18" cy="74" r="2.2" fill="#fbcfe8" />
      </g>

      <!-- 角色主体（呼吸微浮动） -->
      <g class="ai-mascot__body" :filter="`url(#${uid}-shadow)`">
        <!-- 双马尾 -->
        <path d="M37 82 C23 94, 18 112, 26 128 C33 125, 40 112, 43 96 Z"
              :fill="`url(#${uid}-hair)`" stroke="#d5cce8" stroke-width="1.2" />
        <path d="M103 80 C118 93, 123 111, 114 128 C106 125, 99 112, 97 96 Z"
              :fill="`url(#${uid}-hair)`" stroke="#d5cce8" stroke-width="1.2" />

        <!-- 猫耳兜帽外轮廓 -->
        <g>
          <!-- 左猫耳 -->
          <path d="M34 45 L25 14 C24 10, 29 8, 34 11 L57 28 Z"
                :fill="`url(#${uid}-hood)`" stroke="#d9d1ea" stroke-width="1.5" stroke-linejoin="round" />
          <path d="M35 37 L30 18 L47 30 Z" fill="#f5d0fe" opacity="0.52" />
          <!-- 右猫耳 -->
          <path d="M106 45 L115 14 C116 10, 111 8, 106 11 L83 28 Z"
                :fill="`url(#${uid}-hood)`" stroke="#d9d1ea" stroke-width="1.5" stroke-linejoin="round" />
          <path d="M105 37 L110 18 L93 30 Z" fill="#f5d0fe" opacity="0.52" />
        </g>

        <!-- 兜帽主体与荷叶花边 -->
        <path d="M27 64 C27 34, 46 21, 70 21 C94 21, 113 34, 113 64 C113 88, 105 104, 96 110 L44 110 C35 104, 27 88, 27 64 Z"
              :fill="`url(#${uid}-hood)`" stroke="#d9d1ea" stroke-width="1.5" />
        <!-- 兜帽内侧阴影 -->
        <ellipse cx="70" cy="68" rx="35" ry="37" fill="#dfd7ef" opacity="0.45" />

        <!-- 后侧银白长发 -->
        <path d="M36 66 C36 42, 51 31, 70 31 C89 31, 104 42, 104 66 C104 88, 96 104, 88 110 L52 110 C44 104, 36 88, 36 66 Z"
              :fill="`url(#${uid}-hair)`" />

        <!-- 脸颊轮廓 -->
        <path d="M43 66 C43 52, 54 45, 70 45 C86 45, 97 52, 97 66 C97 86, 86 99, 70 101 C54 99, 43 86, 43 66 Z"
              :fill="`url(#${uid}-skin)`" />

        <!-- 柔和腮红 -->
        <ellipse cx="52" cy="83" rx="7.2" ry="4.1" fill="#fda4af" opacity="0.55" />
        <ellipse cx="88" cy="83" rx="7.2" ry="4.1" fill="#fda4af" opacity="0.55" />

        <!-- 星空紫眸 -->
        <g>
          <!-- 左眼 -->
          <g>
            <ellipse cx="56" cy="73" rx="8.6" ry="9.4" fill="#ffffff" />
            <ellipse cx="56.5" cy="73.5" rx="6.8" ry="7.8" :fill="`url(#${uid}-eye)`" />
            <circle cx="56.5" cy="74.5" r="2.9" fill="#2e1065" />
            <!-- 下半月紫光反射 -->
            <path d="M52 78.2 Q56.5 81.4 61 78.2" stroke="#e9d5ff" stroke-width="1.6" stroke-linecap="round" opacity="0.88" />
            <!-- 大星光高光 -->
            <circle cx="53.4" cy="69.8" r="2.5" fill="#ffffff" />
            <circle cx="59.6" cy="76.2" r="1.2" fill="#f5d0fe" />
            <!-- 上睫毛 -->
            <path d="M46.5 68.5 C49.5 63.6, 59.5 63.4, 64.8 68.2" stroke="#4a3358" stroke-width="2.5" stroke-linecap="round" fill="none" />
          </g>
          <!-- 右眼 -->
          <g>
            <ellipse cx="84" cy="73" rx="8.6" ry="9.4" fill="#ffffff" />
            <ellipse cx="83.5" cy="73.5" rx="6.8" ry="7.8" :fill="`url(#${uid}-eye)`" />
            <circle cx="83.5" cy="74.5" r="2.9" fill="#2e1065" />
            <path d="M79 78.2 Q83.5 81.4 88 78.2" stroke="#e9d5ff" stroke-width="1.6" stroke-linecap="round" opacity="0.88" />
            <circle cx="80.6" cy="69.8" r="2.5" fill="#ffffff" />
            <circle cx="86.8" cy="76.2" r="1.2" fill="#f5d0fe" />
            <path d="M75.2 68.2 C80.5 63.4, 90.5 63.6, 93.5 68.5" stroke="#4a3358" stroke-width="2.5" stroke-linecap="round" fill="none" />
          </g>
        </g>

        <!-- 表情嘴巴（根据状态切换：待机乖巧小嘴 / 悬停开心微笑 / 思考俏皮小o） -->
        <path v-if="mood === 'happy'" d="M65.5 87.5 Q70 92.4 74.5 87.5" stroke="#d9778b" stroke-width="2" stroke-linecap="round" fill="none" />
        <ellipse v-else-if="mood === 'thinking'" cx="70" cy="89" rx="2.8" ry="3.2" fill="#f48fb1" stroke="#c86b85" stroke-width="0.9" />
        <ellipse v-else cx="70" cy="88.5" rx="2.7" ry="1.8" fill="#f598aa" stroke="#cf7588" stroke-width="0.8" />

        <!-- 轻盈银白空气刘海 -->
        <path d="M40 59 C43 41, 56 32, 70 32 C84 32, 97 41, 100 59
                 C95 52, 91 54, 88 64 C84 54, 80 51, 76 63
                 C73 51, 69 51, 66 64 C63 52, 58 51, 54 63
                 C50 53, 45 52, 40 59 Z"
              :fill="`url(#${uid}-hair)`" stroke="#e1d9f0" stroke-width="1.1" stroke-linejoin="round" />
        <!-- 侧面鬓发 -->
        <path d="M42 58 C39 73, 40 88, 46 101 C49 93, 48 80, 47 68 Z" :fill="`url(#${uid}-hair)`" />
        <path d="M98 58 C101 73, 100 88, 94 101 C91 93, 92 80, 93 68 Z" :fill="`url(#${uid}-hair)`" />

        <!-- 软糯白色围巾与小肩领 -->
        <path d="M44 101 C53 96, 87 96, 96 101 C102 106, 100 120, 91 124 C78 129, 62 129, 49 124 C40 120, 38 106, 44 101 Z"
              :fill="`url(#${uid}-scarf)`" stroke="#d8d0ea" stroke-width="1.4" />
        <path d="M48 108 Q70 116 92 108" stroke="#d5cce8" stroke-width="1.5" stroke-linecap="round" fill="none" />
        <!-- 围巾装饰小蝴蝶结/粉色珠点 -->
        <circle cx="70" cy="117" r="2.6" fill="#f9a8d4" />
        <circle cx="64" cy="116" r="1.7" fill="#c4b5fd" />
        <circle cx="76" cy="116" r="1.7" fill="#c4b5fd" />

        <!-- 招手的小手（还原参考图左下招手姿态，带灵动摆动） -->
        <g class="ai-mascot__hand">
          <path d="M29 108 C24 104, 18 96, 16 90 C15 88, 18 87, 19.5 89 L23 94
                   L20 85 C19.5 83, 22.5 82, 23.5 84.5 L26 92
                   L25 83 C25 81, 28 81, 28.5 83.5 L29.5 92
                   L31 85 C31.5 83, 34 84, 33.5 86.5 L32 95
                   C35 94, 37.5 96, 36.5 99 C35.5 103, 33 108, 29 108 Z"
                :fill="`url(#${uid}-skin)`" stroke="#e4c3bc" stroke-width="1.15" stroke-linejoin="round" />
        </g>
      </g>
    </svg>
  </div>
</template>

<script setup>
import { useId } from 'vue'

defineProps({
  size: { type: Number, default: 74 },
  /** idle | happy | thinking */
  mood: { type: String, default: 'idle' },
  orb: Boolean
})

const uid = `mascot-${useId().replace(/[^a-zA-Z0-9_-]/g, '')}`
</script>

<style scoped>
.ai-mascot {
  position: relative;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  user-select: none;
  pointer-events: none;
}

.ai-mascot__svg {
  width: 100%;
  height: 100%;
  overflow: visible;
}

@media (prefers-reduced-motion: no-preference) {
  /* 门户各页已有自己的环境动效，后台吉祥物只保留一条待机循环。 */
  html.admin-editorial-shell:not([data-ambient-paused], [data-ambient-inactive]) .ai-mascot.is-orb.is-idle .ai-mascot__body {
    animation: mascot-float var(--motion-duration-3400ms) ease-in-out infinite;
  }

  html:not([data-ambient-paused], [data-ambient-inactive]) .ai-mascot.is-orb.is-happy .ai-mascot__hand,
  html:not([data-ambient-paused], [data-ambient-inactive]) .floating-ai-orb:focus-visible .ai-mascot.is-orb .ai-mascot__hand {
    transform-origin: 31px 104px;
    animation: mascot-wave var(--motion-duration-900ms) ease-in-out;
  }

  html:not([data-ambient-paused], [data-ambient-inactive]) .ai-mascot.is-orb.is-thinking .ai-mascot__body {
    transform-origin: 70px 76px;
    animation: mascot-think var(--motion-duration-1600ms) ease-in-out 2;
  }
}

@keyframes mascot-float {
  0%, 100% { transform: translateY(0px); }
  50% { transform: translateY(-4px); }
}

@keyframes mascot-think {
  0%, 100% { transform: translateY(0px) rotate(-2deg); }
  50% { transform: translateY(-5px) rotate(2.5deg); }
}

@keyframes mascot-wave {
  0%, 100% { transform: rotate(0deg); }
  25% { transform: rotate(-12deg); }
  50% { transform: rotate(10deg); }
  75% { transform: rotate(-6deg); }
}
</style>
