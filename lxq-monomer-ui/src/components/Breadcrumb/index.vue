<template>
  <el-breadcrumb class="app-breadcrumb" separator="/" aria-label="当前位置">
    <el-breadcrumb-item><RouterLink to="/admin/index">概览</RouterLink></el-breadcrumb-item>
    <el-breadcrumb-item v-for="item in levels" :key="item.path">{{ item.meta.title }}</el-breadcrumb-item>
  </el-breadcrumb>
</template>

<script setup>
const route = useRoute()
const levels = computed(() => route.matched.filter(item => item.meta.title && item.meta.breadcrumb !== false))
</script>

<style scoped>
.app-breadcrumb {
  font-size: 13px;
  line-height: 1.5;
  text-overflow: ellipsis;
}

.app-breadcrumb a { color: var(--admin-muted); }
.app-breadcrumb a:hover { color: var(--admin-accent); }
</style>
