<template>
  <!-- 群头像（后台审计版，与门户 GroupAvatar 同策略）：自定义头像优先；未设置时用成员头像
       九宫格（微信式：1 张单图 / 2-4 张 2x2 / 5-9 张 3x3）；连成员头像都没有时回退
       群名首字 accent 圆（与单聊审计页头像兜底同风格） -->
  <img v-if="src && !failed" :src="resolve(src)" class="group-avatar group-avatar--single"
       :style="boxStyle" alt="" @error="failed = true" />
  <span v-else-if="tiles.length" class="group-avatar group-avatar--grid" :class="`is-${cols}`"
        :style="boxStyle" aria-hidden="true">
    <span v-for="(tile, index) in tiles" :key="index" class="group-avatar__tile">
      <img :src="resolve(tile)" alt="" loading="lazy" />
    </span>
  </span>
  <span v-else class="group-avatar group-avatar--initial" :style="[boxStyle, { background: `color-mix(in srgb, ${accent} 16%, var(--admin-surface))` }]">
    {{ (name || '?').slice(0, 1) }}
  </span>
</template>

<script setup>
import { adminAvatar } from '@/utils/adminImage'

const props = defineProps({
  /** 群名（回退首字头像时用） */
  name: { type: String, default: '' },
  /** 自定义群头像（设置后单图展示，优先级最高） */
  src: { type: String, default: '' },
  /** 成员头像集合（九宫格数据源，最多取 9 个） */
  members: { type: Array, default: () => [] },
  /** 回退首字头像底色（页面按群 id 配色） */
  accent: { type: String, default: 'var(--admin-accent)' },
  size: { type: Number, default: 46 }
})

const failed = ref(false)
watch(() => props.src, () => { failed.value = false })

const tiles = computed(() =>
  (props.members || []).filter(Boolean).slice(0, 9))

// 微信式网格：1 张单图（放大）；2-4 张 2 列；5-9 张 3 列
const cols = computed(() => {
  const count = tiles.value.length
  if (count <= 1) return 1
  if (count <= 4) return 2
  return 3
})

const boxStyle = computed(() => ({
  width: props.size + 'px',
  height: props.size + 'px',
  fontSize: Math.round(props.size * 0.41) + 'px'
}))

function resolve(rawUrl) {
  return adminAvatar(String(rawUrl || '').trim())
}
</script>

<style scoped>
.group-avatar { flex: 0 0 auto; overflow: hidden; border-radius: 50%; background: var(--admin-selected); user-select: none; }
/* 单图（自定义头像） */
.group-avatar--single { display: block; object-fit: cover; }
/* 九宫格 */
.group-avatar--grid { display: grid; gap: 1px; padding: 2px; grid-template-columns: repeat(3, 1fr); align-content: stretch; }
.group-avatar--grid.is-1 { grid-template-columns: 1fr; padding: 0; }
.group-avatar--grid.is-2 { grid-template-columns: repeat(2, 1fr); }
.group-avatar__tile { position: relative; overflow: hidden; border-radius: 2px; background: var(--admin-hover); min-width: 0; min-height: 0; }
.group-avatar__tile img { position: absolute; inset: 0; width: 100%; height: 100%; object-fit: cover; }
/* 回退首字（accent 随群 id 轮转，与页面卡片/抽屉头兜底同风格） */
.group-avatar--initial { display: grid; place-items: center; color: var(--admin-text); font-weight: 600; }
</style>
