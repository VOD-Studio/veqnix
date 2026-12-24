<template>
  <div :class="{ 'hidden': hidden }" class="pagination-container"
       v-sliding-highlight="{ items: '.el-pager li.number', selected: background ? '.el-pager li.number.is-active' : undefined }">
    <el-pagination
      :background="background"
      v-model:current-page="currentPage"
      v-model:page-size="pageSize"
      :layout="layout"
      :page-sizes="pageSizes"
      :pager-count="pagerCount"
      :total="total"
      @size-change="handleSizeChange"
      @current-change="handleCurrentChange"
    />
  </div>
</template>

<script setup>
import { scrollTo } from '@/utils/scroll-to'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'

const props = defineProps({
  total: {
    required: true,
    type: Number
  },
  page: {
    type: Number,
    default: 1
  },
  limit: {
    type: Number,
    default: 50
  },
  pageSizes: {
    type: Array,
    default() {
      return [10, 20, 30, 50, 100]
    }
  },
  // 移动端页码按钮的数量端默认值5
  pagerCount: {
    type: Number,
    default: document.body.clientWidth < 992 ? 5 : 7
  },
  layout: {
    type: String,
    default: 'total, sizes, prev, pager, next, jumper'
  },
  background: {
    type: Boolean,
    default: true
  },
  autoScroll: {
    type: Boolean,
    default: true
  },
  hidden: {
    type: Boolean,
    default: false
  }
})

const emit = defineEmits(['update:page', 'update:limit', 'pagination'])
let changingSize = false
const currentPage = computed({
  get() {
    return props.page
  },
  set(val) {
    emit('update:page', val)
  }
})
const pageSize = computed({
  get() {
    return props.limit
  },
  set(val){
    emit('update:limit', val)
  }
})

function handleSizeChange(val) {
  changingSize = true
  currentPage.value = 1
  emit('pagination', { page: 1, limit: val })
  nextTick(() => { changingSize = false })
  if (props.autoScroll) {
    scrollTo(0, 800)
  }
}

function handleCurrentChange(val) {
  if (changingSize) return
  emit('pagination', { page: val, limit: pageSize.value })
  if (props.autoScroll) {
    scrollTo(0, 800)
  }
}
</script>

<style scoped>
.pagination-container {
  --sliding-highlight-background: var(--admin-hover);
  --sliding-highlight-radius: var(--el-border-radius-small);
  --sliding-selected-background: var(--admin-selected);
  --sliding-selected-radius: var(--el-border-radius-small);
  background: var(--el-bg-color, #fff);
}
.pagination-container[data-sliding-highlight] :deep(.el-pagination.is-background .el-pager li.number:not(.is-active)) {
  background: color-mix(in srgb, var(--el-pagination-button-bg-color) 50%, transparent);
}
.pagination-container[data-sliding-selected] :deep(.el-pagination.is-background .el-pager li.number.is-active) {
  background-color: transparent;
  color: var(--admin-accent);
}
.pagination-container.hidden {
  display: none;
}
</style>
