<template>
  <img class="cloud-glyph" :src="'/images/cloud/glyphs/' + glyph + '.svg'" alt="" aria-hidden="true"
       :width="size" :height="size" draggable="false">
</template>

<script setup>
import { computed } from 'vue'

const props = defineProps({
  name: { type: String, required: true },
  size: { type: Number, default: 26 }
})

// 菜单使用路由名区分原来共用文件图标的论坛和简历。
const routes = {
  Home: 'home', PortalChat: 'chat', PortalForum: 'forum', AiAssistant: 'ai',
  PortalMusic: 'music', PortalGame: 'game', PositionList: 'jobs', Subscribe: 'mail',
  ProgressQuery: 'compass', MyResumes: 'book', UserCenter: 'user'
}
const glyph = computed(() => routes[props.name] || props.name)
</script>

<style scoped>
.cloud-glyph { display: inline-block; object-fit: contain; flex: none; vertical-align: middle; }
</style>
