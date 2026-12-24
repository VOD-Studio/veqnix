<template>
  <el-image
    :src="adminPreview(realSrc)" loading="lazy"
    fit="cover"
    :style="`width:${realWidth};height:${realHeight};`"
    :preview-src-list="realSrcList"
    preview-teleported
  >
    <template #error>
      <div class="image-slot">
        <el-icon><picture-filled /></el-icon>
      </div>
    </template>
  </el-image>
</template>

<script setup>
import { adminOriginal, adminPreview } from '@/utils/adminImage'
const props = defineProps({
  src: {
    type: String,
    default: ""
  },
  width: {
    type: [Number, String],
    default: ""
  },
  height: {
    type: [Number, String],
    default: ""
  }
})

const realSrcList = computed(() => {
  if (!props.src) return []
  const urls = props.src.startsWith('data:') ? [props.src] : props.src.split(',')
  return urls.map(adminOriginal)
})
const realSrc = computed(() => realSrcList.value[0])

const realWidth = computed(() =>
  typeof props.width == "string" ? props.width : `${props.width}px`
)

const realHeight = computed(() =>
  typeof props.height == "string" ? props.height : `${props.height}px`
)
</script>

<style lang="scss" scoped>
.el-image {
  border-radius: 5px;
  background-color: var(--el-fill-color);
  box-shadow: 0 0 0 1px var(--el-border-color-light);
  :deep(.el-image__inner) {
    transition: transform var(--motion-duration-300ms) var(--motion-ease-standard);
    cursor: pointer;
    &:hover {
      transform: scale(1.2);
    }
  }
  :deep(.image-slot) {
    display: flex;
    justify-content: center;
    align-items: center;
    width: 100%;
    height: 100%;
    color: var(--el-text-color-secondary);
    font-size: 30px;
  }
}
</style>
