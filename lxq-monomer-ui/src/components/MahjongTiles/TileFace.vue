<template>
  <svg viewBox="0 0 72 96" aria-hidden="true" focusable="false">
    <g v-if="tile[1] === 'm'" text-anchor="middle">
      <text x="36" y="40" font-size="48" :fill="ink">{{ '一二三四五六七八九'[rank - 1] }}</text>
      <text x="36" y="87" font-size="52" :fill="red">萬</text>
    </g>
    <!-- 一筒：双层花轮 -->
    <g v-else-if="tile === '1p'" transform="translate(36 48)">
      <circle r="30" :stroke="blue" stroke-width="4" fill="none" />
      <g v-for="n in 12" :key="n" :transform="`rotate(${n * 30})`">
        <path d="M0 -27 Q10 -20 0 -14 Q-10 -20 0 -27" :fill="green" />
        <circle cy="-21" r="1.6" fill="ivory" />
      </g>
      <circle r="13" :fill="red" />
      <circle r="8" fill="none" stroke="ivory" stroke-width="2" />
      <circle r="3" fill="ivory" />
    </g>
    <g v-else-if="tile[1] === 'p'">
      <g v-for="([x,y,color], i) in dots[rank]" :key="i" :transform="`translate(${x} ${y}) scale(${radius[rank] / 10})`">
        <circle r="10" :fill="color" />
        <circle r="6.1" stroke="ivory" stroke-width="1.6" fill="none" />
        <circle r="2" fill="ivory" />
      </g>
    </g>
    <!-- 幺鸡 -->
    <g v-else-if="tile === '1s'">
      <path d="M32 65 26 79H15M39 64 36 79H28M10 81H59" fill="none" :stroke="red" stroke-width="3" stroke-linecap="round" />
      <path d="M17 28 4 33 18 35M18 25Q10 9 22 18Q26 3 30 17Q48 4 36 23" :fill="red" />
      <path d="M14 29C21 19 37 18 39 32Q40 40 50 40L68 22Q66 47 48 63C33 77 8 64 16 45Q22 37 14 29" :fill="green" />
      <path d="M30 40Q43 47 61 36Q48 69 26 59Q19 51 30 40Z" :fill="blue" stroke="ivory" stroke-width="2" />
      <path d="M30 48Q42 51 53 44Q43 57 30 55" :fill="red" stroke="ivory" stroke-width="1.5" />
      <circle cx="24" cy="29" r="4" fill="white" /><circle cx="23" cy="29" r="2.4" :fill="ink" />
      <path d="M19 40Q9 48 12 57Q24 50 19 40" :fill="red" />
    </g>
    <g v-else-if="tile[1] === 's'">
      <g v-for="([x,y,color,angle = 0], i) in bamboo[rank]" :key="i"
         :transform="`translate(${x} ${y}) rotate(${angle}) scale(${stickScale[rank]})`" :fill="color">
        <rect x="-5" y="-16" width="10" height="32" rx="4" />
        <path d="M-1.5 -11V11" stroke="#fff" stroke-opacity=".75" stroke-width="2.2" />
        <rect v-for="joint in [-13,0,13]" :key="joint" x="-7.5" :y="joint - 2.5" width="15" height="5" rx="2.5" />
      </g>
    </g>
    <g v-else-if="tile === 'bai'" :stroke="blue" fill="none">
      <rect x="11" y="10" width="50" height="76" rx="4" stroke-width="6" />
      <rect x="17" y="16" width="38" height="64" rx="2" stroke-width="2.5" />
    </g>
    <text v-else x="36" y="71" font-size="68" text-anchor="middle"
          :fill="tile === 'zhong' ? red : tile === 'fa' ? green : ink">{{ honors[tile] }}</text>
  </svg>
</template>

<script>
const [ink, red, blue, green] = ['#141e31', '#d42019', '#134393', '#007748']
const honors = { east: '東', south: '南', west: '西', north: '北', zhong: '中', fa: '發' }
const row = (y, ...colors) => colors.map((color, i) => [14 + i * 22, y, color])
const pair = (y, color) => [[19, y, color], [53, y, color]]
const radius = { 2: 18, 3: 13, 4: 14, 5: 13, 6: 12, 7: 10, 8: 10, 9: 10 }
const dots = {
  2: [[36, 27, blue], [36, 69, green]],
  3: [[17, 20, blue], [36, 48, red], [55, 76, green]],
  4: [[19, 28, blue], [53, 28, green], [19, 68, green], [53, 68, blue]],
  5: [...pair(18, blue), [36, 48, red], ...pair(78, blue)],
  6: [...pair(17, green), ...pair(48, red), ...pair(78, red)],
  7: [[14, 14, green], [36, 24, green], [58, 34, green], ...pair(55, red), ...pair(79, red)],
  8: [14, 37, 59, 82].flatMap(y => pair(y, blue)),
  9: [...row(19, green, green, green), ...row(48, red, red, red), ...row(77, blue, blue, blue)]
}
const stickScale = { 2: 1.2, 3: 1.17, 4: 1.17, 5: 1.05, 6: 1.13, 7: .84, 8: .82, 9: .87 }
const bamboo = {
  2: [[36, 26, green], [36, 70, green]],
  3: [[36, 26, green], ...pair(70, green)],
  4: [...pair(26, green), ...pair(70, green)],
  5: [[14, 24, green], [58, 24, green], [36, 48, red], [14, 72, green], [58, 72, green]],
  6: [...row(26, green, green, green), ...row(70, green, green, green)],
  7: [[36, 17, red], ...row(48, green, green, green), ...row(79, green, green, green)],
  8: [26, 70].flatMap(y => [12, 28, 44, 60].map((x, i) => [x, y, green, (i % 2 ? -1 : 1) * (y === 26 ? 17 : -17)])),
  9: [17, 48, 79].flatMap(y => row(y, green, red, green))
}
</script>

<script setup>
import { computed } from 'vue'

const props = defineProps({ tile: { type: String, required: true } })
const rank = computed(() => Number(props.tile[0]))
</script>

<style scoped>
svg { display: block; width: 100%; height: 100%; pointer-events: none; }
text { font-family: 'KaiTi', 'STKaiti', 'Kaiti SC', 'Noto Serif CJK SC', serif; font-weight: 900; }
</style>
