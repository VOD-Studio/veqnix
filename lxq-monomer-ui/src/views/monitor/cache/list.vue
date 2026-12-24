<template>
  <div class="app-container">
    <!-- 缓存列表（左侧缓存名称 → 右侧键列表 → 查看/清理） -->
    <el-row :gutter="16" class="admin-panel-row">
      <el-col :span="24" :lg="5">
        <el-card shadow="hover">
          <template #header><span>缓存名称</span></template>
          <div v-loading="namesLoading" class="cache-name-list"
               v-sliding-highlight="{ items: '.cache-name-item', selected: '.cache-name-item[aria-pressed=true]' }">
            <button
              v-for="item in cacheNames"
              :key="item.cacheName"
              type="button"
              class="cache-name-item"
              :class="{ 'is-active': item.cacheName === nowCacheName }"
              :aria-pressed="item.cacheName === nowCacheName"
              @click="handleCacheName(item)"
            >
              <span class="cache-name-item__name">{{ item.cacheName }}</span>
              <span class="cache-name-item__remark">{{ item.remark }}</span>
            </button>
            <div v-if="!cacheNames.length && !namesLoading" class="cache-empty">暂无缓存名称</div>
          </div>
        </el-card>
      </el-col>

      <el-col :span="24" :lg="19">
        <el-card shadow="hover">
          <template #header>
            <div class="cache-keys-header">
              <span>缓存键列表{{ nowCacheName ? '（' + nowCacheName + '）' : '' }}</span>
              <div class="cache-keys-actions">
                <el-input
                  v-model="keyFilter"
                  placeholder="按键名过滤"
                  clearable
                  size="small"
                  style="width:180px"
                />
                <el-button size="small" icon="Refresh" @click="handleRefresh">刷新</el-button>
                <el-button
                  size="small"
                  type="danger"
                  icon="Delete"
                  :disabled="!nowCacheName"
                  v-hasPermi="['monitor:cache:clearCacheName']"
                  @click="handleClearName"
                >清理当前缓存</el-button>
                <el-button
                  size="small"
                  type="danger"
                  icon="Delete"
                  v-hasPermi="['monitor:cache:clearAllCache']"
                  @click="handleClearAll"
                >清空全部缓存</el-button>
              </div>
            </div>
          </template>
          <el-table v-loading="keysLoading" :data="filteredKeys" size="small" border max-height="480">
            <el-table-column label="序号" type="index" width="60" align="center" />
            <el-table-column label="键名" prop="cacheKey" min-width="280" :show-overflow-tooltip="true" />
            <el-table-column label="操作" width="130" align="center">
              <template #default="scope">
                <el-button link type="primary" icon="View" @click="handleKeyValue(scope.row)">查看</el-button>
                <el-button
                  link
                  type="danger"
                  icon="Delete"
                  v-hasPermi="['monitor:cache:clearCacheKey']"
                  @click="handleClearKey(scope.row)"
                >清理</el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-card>
      </el-col>
    </el-row>

    <!-- 缓存内容详情 -->
    <el-dialog v-model="valueVisible" title="缓存内容" width="720px" append-to-body>
      <el-descriptions :column="1" border size="small">
        <el-descriptions-item label="缓存名称">{{ detail.cacheName }}</el-descriptions-item>
        <el-descriptions-item label="键名">{{ detail.cacheKey }}</el-descriptions-item>
        <el-descriptions-item label="过期时间">{{ expireText }}</el-descriptions-item>
        <el-descriptions-item label="值">
          <pre class="cache-value-pre">{{ detail.cacheValueText }}</pre>
        </el-descriptions-item>
      </el-descriptions>
    </el-dialog>
  </div>
</template>

<script setup name="CacheList">
import { getNames, getKeys, getValue, clearCacheName, clearCacheKey, clearAllCache } from '@/api/monitor/cache'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'

const { proxy } = getCurrentInstance()

const cacheNames = ref([])
const nowCacheName = ref('')
const cacheKeys = ref([])
const keyFilter = ref('')
const namesLoading = ref(false)
const keysLoading = ref(false)
const valueVisible = ref(false)
const detail = ref({})

const filteredKeys = computed(() => {
  if (!keyFilter.value) return cacheKeys.value
  return cacheKeys.value.filter(row => row.cacheKey.includes(keyFilter.value))
})

const expireText = computed(() => {
  const expire = detail.value.expire
  if (expire === -1) return '永不过期'
  if (expire === -2) return '键已不存在'
  if (expire == null) return '-'
  return `${expire} 秒`
})

function loadNames() {
  namesLoading.value = true
  getNames().then(res => {
    cacheNames.value = res.data || []
  }).finally(() => {
    namesLoading.value = false
  })
}

function loadKeys() {
  if (!nowCacheName.value) return
  keysLoading.value = true
  getKeys(nowCacheName.value).then(res => {
    cacheKeys.value = res.data || []
  }).finally(() => {
    keysLoading.value = false
  })
}

/** 切换左侧缓存名称 → 加载该前缀下的键列表 */
function handleCacheName(item) {
  nowCacheName.value = item.cacheName
  keyFilter.value = ''
  loadKeys()
}

function handleRefresh() {
  nowCacheName.value ? loadKeys() : loadNames()
}

/** 值按 JSON 反序列化回来的对象/集合转缩进文本展示 */
function formatValue(value) {
  if (value === null || value === undefined || value === '') return '（空）'
  if (typeof value === 'string') return value
  return JSON.stringify(value, null, 2)
}

function handleKeyValue(row) {
  getValue(row.cacheName, row.cacheKey).then(res => {
    const data = res.data || {}
    detail.value = { ...data, cacheValueText: formatValue(data.cacheValue) }
    valueVisible.value = true
  })
}

/** 清理单个键 */
function handleClearKey(row) {
  proxy.$modal.confirm('是否确认清理键名为"' + row.cacheKey + '"的缓存？').then(() => {
    return clearCacheKey(row.cacheKey)
  }).then(() => {
    loadKeys()
    proxy.$modal.msgSuccess('清理成功')
  }).catch(() => {})
}

/** 清理当前缓存名称（前缀匹配的全部键） */
function handleClearName() {
  proxy.$modal.confirm('是否确认清理缓存"' + nowCacheName.value + '"下的全部键？').then(() => {
    return clearCacheName(nowCacheName.value)
  }).then(() => {
    loadKeys()
    proxy.$modal.msgSuccess('清理成功')
  }).catch(() => {})
}

/** 清空全部缓存（含在线用户令牌，全员需重新登录） */
function handleClearAll() {
  proxy.$modal.confirm('清空全部缓存将删除 Redis 当前库的所有 key（含在线用户令牌，全员需重新登录），是否继续？').then(() => {
    return clearAllCache()
  }).then(() => {
    loadKeys()
    proxy.$modal.msgSuccess('清空成功')
  }).catch(() => {})
}

loadNames()
</script>

<style scoped>
.cache-name-list {
  --sliding-highlight-background: var(--admin-hover);
  --sliding-highlight-radius: 4px;
  --sliding-selected-background: var(--el-color-primary-light-9);
  --sliding-selected-radius: 4px;
  max-height: 480px;
  overflow-y: auto;
}
.cache-name-item {
  display: block;
  width: 100%;
  padding: 7px 10px;
  border: 0;
  border-radius: 4px;
  text-align: start;
  color: inherit;
  background: transparent;
  cursor: pointer;
}
.cache-name-list:not([data-sliding-selected]) .cache-name-item.is-active {
  background-color: var(--el-color-primary-light-9);
}
.cache-name-item.is-active .cache-name-item__name {
  color: var(--el-color-primary);
}
.cache-name-item__name {
  display: block;
  font-size: 13px;
  font-weight: 600;
  word-break: break-all;
}
.cache-name-item__remark {
  display: block;
  margin-top: 2px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.cache-empty {
  padding: 24px 0;
  text-align: center;
  font-size: 12px;
  color: var(--admin-muted);
}
.cache-keys-header {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  overflow-wrap: anywhere;
  align-items: center;
  justify-content: space-between;
}
.cache-keys-actions { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; }
.cache-keys-actions :deep(.el-button + .el-button) { margin-left: 0; }
@media (max-width: 599px) {
  .cache-keys-actions .el-input { flex: 1 0 100%; }
}
.cache-value-pre {
  margin: 0;
  max-height: 320px;
  overflow: auto;
  font-size: 12px;
  line-height: 1.6;
  white-space: pre-wrap;
  word-break: break-all;
}
</style>
