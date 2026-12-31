<template>
  <div class="app-container">
    <el-form :inline="true" @submit.prevent>
      <el-form-item label="用户ID">
        <el-input v-model="queryParams.userId" placeholder="执行用户" clearable style="width: 140px" @keyup.enter="handleQuery" />
      </el-form-item>
      <el-form-item label="状态">
        <el-select v-model="queryParams.status" placeholder="全部" clearable style="width: 110px">
          <el-option label="成功" value="0" />
          <el-option label="失败" value="1" />
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-button type="primary" icon="Search" @click="handleQuery">搜索</el-button>
        <el-button icon="Refresh" @click="resetQuery">重置</el-button>
      </el-form-item>
    </el-form>

    <el-table @row-click="previewYunduRow" v-loading="loading" :data="logList">
      <el-table-column label="编号" prop="id" width="80" />
      <el-table-column label="用户ID" prop="userId" width="90">
               <template #default="{ row }"><YunduAvatar v-if="row.userId != null" :name="row.userId" :src="row.avatar" />{{ row.userId }}</template>
            </el-table-column>
      <el-table-column label="会话ID" prop="sessionId" width="90" />
      <el-table-column label="SQL" prop="sqlText" :show-overflow-tooltip="true" />
      <el-table-column label="行数" prop="rowCount" width="70" />
      <el-table-column label="耗时(ms)" prop="execTime" width="90" />
      <el-table-column label="状态" width="80">
        <template #default="{ row }">
          <el-tag :type="row.status === '0' ? 'success' : 'danger'">{{ row.status === '0' ? '成功' : '失败' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="执行时间" prop="createTime" width="170">
        <template #default="{ row }">{{ parseTime(row.createTime) }}</template>
      </el-table-column>
      <el-table-column :fixed="isMobile ? 'right' : false" label="操作" width="100">
        <template #default="{ row }">
          <el-button link type="primary" icon="View" @click="handleDetail(row)">详情</el-button>
        </template>
      </el-table-column>
    </el-table>
    <pagination v-show="total > 0" :total="total" v-model:page="queryParams.pageNum"
                v-model:limit="queryParams.pageSize" @pagination="getList" />

    <el-dialog v-model="dialogVisible" title="SQL 执行详情" width="640px">
      <el-descriptions :column="1" border>
        <el-descriptions-item label="SQL"><pre class="sql-pre">{{ detail.sqlText }}</pre></el-descriptions-item>
        <el-descriptions-item label="结果摘要">{{ detail.resultSummary || '—' }}</el-descriptions-item>
        <el-descriptions-item label="失败原因">{{ detail.errorMsg || '—' }}</el-descriptions-item>
        <el-descriptions-item label="行数 / 耗时">{{ detail.rowCount }} 行 / {{ detail.execTime }} ms</el-descriptions-item>
      </el-descriptions>
    </el-dialog>
  </div>
</template>

<script setup name="AiSqlLog">
import YunduAvatar from '@/layout/components/YunduAvatar.vue'
import { useYunduRows } from '@/layout/components/useYunduRows'
import { listSqlLog, getSqlLog } from '@/api/ai/sqllog'
import { useDevice } from '@/composables/useDevice'

const { isMobile } = useDevice()

const loading = ref(false)
const logList = ref([])
const total = ref(0)
const dialogVisible = ref(false)
const detail = ref({})
const queryParams = reactive({ pageNum: 1, pageSize: 10, userId: undefined, status: undefined })

onMounted(getList)

async function getList() {
  loading.value = true
  try {
    const res = await listSqlLog(queryParams)
    logList.value = res.rows
    total.value = res.total
  } finally {
    loading.value = false
  }
}

function handleQuery() { queryParams.pageNum = 1; getList() }
function resetQuery() { queryParams.userId = undefined; queryParams.status = undefined; handleQuery() }

async function handleDetail(row) {
  const res = await getSqlLog(row.id)
  detail.value = res.data
  dialogVisible.value = true
}

const previewYunduRow = useYunduRows({
  rows: () => logList.value,
  fields: { 编号: 'id', 用户编号: 'userId', 会话编号: 'sessionId', 行数: 'rowCount', 耗时毫秒: 'execTime', 执行时间: 'createTime' },
  person: row => ({ name: row.nickName || row.userName || row.userId, src: row.avatar }),
  detail: () => handleDetail,
})
</script>

<style scoped>
.sql-pre { white-space: pre-wrap; word-break: break-all; margin: 0; font-size: 12px; }
</style>
