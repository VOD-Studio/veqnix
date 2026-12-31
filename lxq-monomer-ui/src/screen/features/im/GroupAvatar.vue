<template>
  <!-- 群头像：自定义头像优先；未设置时用成员头像九宫格（微信式：1 张单图 / 2-4 张 2x2 / 5-9 张 3x3）；
       连成员头像都没有时回退首字渐变头像（AppAvatar） -->
  <span v-if="src && !failed" class="group-avatar group-avatar--single fx-resource-host"
        :class="{ 'has-resource-loading': !singleLoaded }" :style="boxStyle">
    <img :src="avatarPreviewUrl(src)" alt="" loading="lazy" decoding="async" class="fx-resource-image"
         :class="singleLoaded ? 'is-resource-loaded' : 'is-resource-loading'"
         @load="singleLoaded = true" @error="onSingleError" />
  </span>
  <span v-else-if="tiles.length" class="group-avatar group-avatar--grid fx-resource-host"
        :class="[`is-${cols}`, { 'has-resource-error': failed }]"
        :style="boxStyle" aria-hidden="true">
    <span v-for="(tile, index) in tiles" :key="index" class="group-avatar__tile">
      <img v-resource-image :src="avatarPreviewUrl(tile)" alt="" loading="lazy" decoding="async" />
    </span>
  </span>
  <AppAvatar v-else :name="name" :size="size" />
</template>

<script setup>
import { useYundu } from '@/screen/shared/theme/yundu'
import { avatarPreviewUrl } from '@/screen/shared/media/avatarUrl'
import { computed, ref, watch } from 'vue'
import AppAvatar from '@/screen/shared/ui/AppAvatar.vue'

const props = defineProps({
  /** 群名（回退首字头像时用） */
  name: { type: String, default: '' },
  /** 自定义群头像（设置后单图展示，优先级最高） */
  src: { type: String, default: '' },
  /** 成员头像集合（九宫格数据源，最多取 9 个） */
  members: { type: Array, default: () => [] },
  size: { type: Number, default: 45 }
})

const failed = ref(false)
const singleLoaded = ref(false)

function onSingleError() {
  singleLoaded.value = false
  failed.value = true
}

watch(() => props.src, () => {
  failed.value = false
  singleLoaded.value = false
})

const yundu = useYundu()
const tiles = computed(() =>
  (props.members || []).filter(Boolean).slice(0, yundu.value ? 3 : 9))

// 微信式网格：1 张单图（放大）；2-4 张 2 列；5-9 张 3 列
const cols = computed(() => {
  const count = tiles.value.length
  if (count <= 1) return 1
  if (count <= 4) return 2
  return 3
})

const boxStyle = computed(() => ({
  width: props.size + 'px',
  height: props.size + 'px'
}))
</script>

<style scoped>
.group-avatar { display:inline-grid;flex:0 0 auto;overflow:hidden;border-radius:50%;background:var(--screen-bg-wash);box-shadow:inset 0 0 0 1px var(--screen-border-hairline);user-select:none; }
/* 单图（自定义头像）：与 AppAvatar img 行为一致 */
.group-avatar--single img { width:100%;height:100%;object-fit:cover; }
/* 九宫格 */
.group-avatar--grid { gap:1px;padding:2px;grid-template-columns:repeat(3, 1fr);align-content:stretch; }
.group-avatar--grid.is-1 { grid-template-columns:1fr;padding:0; }
.group-avatar--grid.is-2 { grid-template-columns:repeat(2, 1fr); }
.group-avatar__tile { position:relative;overflow:hidden;border-radius:2px;background:var(--screen-bg-soft);min-width:0;min-height:0; }
.group-avatar__tile img { position:absolute;inset:0;width:100%;height:100%;object-fit:cover; }
/* 管理端暗黑模式（html.dark）：底色与描边跟随深色主题 */
html.dark .group-avatar { background:var(--screen-bg-soft); }
html.dark .group-avatar__tile { background:var(--screen-bg-wash); }
</style>
