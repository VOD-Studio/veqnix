<template>
  <div class="app-container">
    <el-row :gutter="10" class="mb8">
      <el-col :span="1.5">
        <el-button icon="Refresh" @click="getLogs">刷新</el-button>
      </el-col>
    </el-row>

    <el-table @row-click="previewYunduRow" v-loading="logLoading" :data="logList">
      <el-table-column label="编号" align="center" prop="id" width="60" />
      <el-table-column label="收件邮箱" align="center" prop="email" :show-overflow-tooltip="true">
        <template #default="scope">
          <YunduAvatar :name="scope.row.name || scope.row.email" :src="scope.row.avatar" /><span class="email-text">{{ scope.row.email }}</span>
        </template>
      </el-table-column>
      <el-table-column label="主题" align="center" prop="subject" :show-overflow-tooltip="true" />
      <el-table-column label="类型" align="center" width="80">
        <template #default="scope">
          <el-tag :type="scope.row.sendType === 'SCHEDULED' ? 'warning' : 'primary'">{{ scope.row.sendType === 'SCHEDULED' ? '定时' : '手动' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="结果" align="center" prop="status" width="90">
        <template #default="scope">
          <el-tag :type="scope.row.status === 'SUCCESS' ? 'success' : 'danger'">{{ scope.row.status }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="失败原因" align="center" prop="errorMsg" :show-overflow-tooltip="true">
        <template #default="scope">
          <span class="error-text">{{ scope.row.errorMsg || '' }}</span>
        </template>
      </el-table-column>
      <el-table-column label="发送时间" align="center" width="160">
        <template #default="scope">
          <span>{{ formatSendTime(scope.row.sendTime) }}</span>
        </template>
      </el-table-column>
    </el-table>
    <pagination v-show="logTotal > 0" :total="logTotal" v-model:page="logQuery.pageNum" v-model:limit="logQuery.pageSize" @pagination="getLogs" />
  </div>
</template>

<script setup name="EmailLogs">
import YunduAvatar from '@/layout/components/YunduAvatar.vue'
import { useYunduRows } from '@/layout/components/useYunduRows'
import { listLogs } from "@/api/email/index"

const logList = ref([])
const logLoading = ref(false)
const logTotal = ref(0)

const logQuery = reactive({
  pageNum: 1,
  pageSize: 10
})

/** 查询发送日志（分页：TableDataInfo { total, rows }；兼容 R<Page> 即 data.records/data.total） */
function getLogs() {
  logLoading.value = true
  listLogs(logQuery).then(res => {
    logList.value = res.rows || (res.data && res.data.records) || []
    logTotal.value = res.total != null ? res.total : ((res.data && res.data.total) || 0)
    logLoading.value = false
  }).catch(() => {
    logLoading.value = false
  })
}

/** 发送时间格式化（LocalDateTime 的 T 分隔符替换为空格） */
function formatSendTime(time) {
  return time ? String(time).replace("T", " ") : ""
}

onMounted(getLogs)

const previewYunduRow = useYunduRows({
  rows: () => logList.value,
  fields: { 收件邮箱: 'email', 主题: 'subject', 失败原因: 'errorMsg' },
  person: row => ({ name: row.name || row.email, src: row.avatar }),
})
</script>

<style scoped lang="scss">
.email-text {
  color: var(--el-text-color-secondary, #909399);
  font-size: 13px;
}

.error-text {
  color: var(--el-color-danger);
  font-size: 12px;
  word-break: break-all;
}
</style>
