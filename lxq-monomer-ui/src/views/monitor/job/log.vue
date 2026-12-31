<template>
   <div class="app-container">
      <el-form :model="queryParams" ref="queryRef" :inline="true" v-show="showSearch" label-width="68px">
         <el-form-item label="任务名称" prop="jobName">
            <el-input
               v-model="queryParams.jobName"
               placeholder="请输入任务名称"
               clearable
               style="width: 240px"
               @keyup.enter="handleQuery"
            />
         </el-form-item>
         <el-form-item label="任务组名" prop="jobGroup">
            <el-select
               v-model="queryParams.jobGroup"
               placeholder="请选择任务组名"
               clearable
               style="width: 240px"
            >
               <el-option
                  v-for="dict in sys_job_group"
                  :key="dict.value"
                  :label="dict.label"
                  :value="dict.value"
               />
            </el-select>
         </el-form-item>
         <el-form-item label="执行状态" prop="status">
            <el-select
               v-model="queryParams.status"
               placeholder="请选择执行状态"
               clearable
               style="width: 240px"
            >
               <el-option
                  v-for="dict in sys_common_status"
                  :key="dict.value"
                  :label="dict.label"
                  :value="dict.value"
               />
            </el-select>
         </el-form-item>
         <el-form-item label="执行时间" style="width: 308px">
            <el-date-picker
               v-model="dateRange"
               value-format="YYYY-MM-DD"
               type="daterange"
               range-separator="-"
               start-placeholder="开始日期"
               end-placeholder="结束日期"
            ></el-date-picker>
         </el-form-item>
         <el-form-item>
            <el-button type="primary" icon="Search" @click="handleQuery">搜索</el-button>
            <el-button icon="Refresh" @click="resetQuery">重置</el-button>
         </el-form-item>
      </el-form>

      <el-row :gutter="10" class="mb8">
         <el-col :span="1.5">
            <el-button
               type="danger"
               plain
               icon="Delete"
               :disabled="multiple"
               @click="handleDelete"
               v-hasPermi="['monitor:job:remove']"
            >删除</el-button>
         </el-col>
         <el-col :span="1.5">
            <el-button
               type="danger"
               plain
               icon="Delete"
               @click="handleClean"
               v-hasPermi="['monitor:job:remove']"
            >清空</el-button>
         </el-col>
         <el-col :span="1.5">
            <el-button
               type="warning"
               plain
               icon="Download"
               @click="handleExport"
               v-hasPermi="['monitor:job:export']"
            >导出</el-button>
         </el-col>
         <el-col :span="1.5">
            <el-button 
               type="warning" 
               plain 
               icon="Close"
               @click="handleClose"
            >关闭</el-button>
         </el-col>
         <right-toolbar v-model:showSearch="showSearch" @queryTable="getList"></right-toolbar>
      </el-row>

      <el-table @row-click="previewYunduRow" v-loading="loading" :data="jobLogList" @selection-change="handleSelectionChange">
         <el-table-column :fixed="isMobile ? 'left' : false" type="selection" width="55" align="center" />
         <el-table-column label="日志编号" width="80" align="center" prop="jobLogId" />
         <el-table-column label="任务名称" align="center" prop="jobName" :show-overflow-tooltip="true" />
         <el-table-column label="任务组名" align="center" prop="jobGroup" :show-overflow-tooltip="true">
            <template #default="scope">
               <dict-tag :options="sys_job_group" :value="scope.row.jobGroup" />
            </template>
         </el-table-column>
         <el-table-column label="调用目标字符串" align="center" prop="invokeTarget" :show-overflow-tooltip="true" />
         <el-table-column label="日志信息" align="center" prop="jobMessage" :show-overflow-tooltip="true" />
         <el-table-column label="执行状态" align="center" prop="status">
            <template #default="scope">
               <dict-tag :options="sys_common_status" :value="scope.row.status" />
            </template>
         </el-table-column>
         <el-table-column label="执行时间" align="center" prop="createTime" width="180">
            <template #default="scope">
               <span>{{ parseTime(scope.row.createTime) }}</span>
            </template>
         </el-table-column>
         <el-table-column :fixed="isMobile ? 'right' : false" label="操作" align="center" class-name="small-padding fixed-width">
            <template #default="scope">
               <el-button link type="primary" icon="View" @click="handleView(scope.row)" v-hasPermi="['monitor:job:query']">详细</el-button>
            </template>
         </el-table-column>
      </el-table>

      <pagination
         v-show="total > 0"
         :total="total"
         v-model:page="queryParams.pageNum"
         v-model:limit="queryParams.pageSize"
         @pagination="getList"
      />

      <!-- 调度日志详细 -->
      <job-detail v-model:visible="open" :row="form" type="log" />
   </div>
</template>

<script setup name="JobLog">
import { useYunduRows } from '@/layout/components/useYunduRows'
import JobDetail from './detail'
import { getJob } from "@/api/monitor/job"
import { listJobLog, delJobLog, cleanJobLog } from "@/api/monitor/jobLog"
import { useDevice } from '@/composables/useDevice'

const { proxy } = getCurrentInstance()
const { isMobile } = useDevice()
const { sys_common_status, sys_job_group } = useDict("sys_common_status", "sys_job_group")

const jobLogList = ref([])
const open = ref(false)
const loading = ref(true)
const showSearch = ref(true)
const ids = ref([])
const multiple = ref(true)
const total = ref(0)
const dateRange = ref([])
const route = useRoute()
const router = useRouter()
const pagePath = route.path
let listRequest = 0
let hadLinkedFilters = false

const data = reactive({
  form: {},
  queryParams: {
    pageNum: 1,
    pageSize: 10,
    dictName: undefined,
    dictType: undefined,
    status: undefined
  }
})

const { queryParams, form, rules } = toRefs(data)

/** 查询调度日志列表 */
async function getList() {
  const request = ++listRequest
  loading.value = true
  try {
    const response = await listJobLog(proxy.addDateRange({ ...queryParams.value }, dateRange.value))
    if (request !== listRequest) return
    jobLogList.value = response.rows
    total.value = response.total
  } catch {
    // The request interceptor reports the failure.
  } finally {
    if (request === listRequest) loading.value = false
  }
}

// 返回按钮
function handleClose() {
  proxy.$tab.closeOpenPage({ path: route.query.from === 'overview' ? '/admin/index' : '/admin/monitor/job' })
}

/** 搜索按钮操作 */
function handleQuery() {
  queryParams.value.pageNum = 1
  getList()
}

/** 重置按钮操作 */
function resetQuery() {
  dateRange.value = []
  proxy.resetForm("queryRef")
  queryParams.value.status = undefined
  if (['status', 'beginTime', 'endTime'].some(key => route.query[key] !== undefined)) {
    router.replace({ query: { ...route.query, status: undefined, beginTime: undefined, endTime: undefined } })
    if (hadLinkedFilters) return
  }
  handleQuery()
}

// 多选框选中数据
function handleSelectionChange(selection) {
  ids.value = selection.map(item => item.jobLogId)
  multiple.value = !selection.length
}

/** 详细按钮操作 */
function handleView(row) {
  open.value = true
  form.value = row
}

/** 删除按钮操作 */
function handleDelete(row) {
  proxy.$modal.confirm('是否确认删除调度日志编号为"' + ids.value + '"的数据项?').then(function () {
    return delJobLog(ids.value)
  }).then(() => {
    getList()
    proxy.$modal.msgSuccess("删除成功")
  }).catch(() => {})
}

/** 清空按钮操作 */
function handleClean() {
  proxy.$modal.confirm("是否确认清空所有调度日志数据项?").then(function () {
    return cleanJobLog()
  }).then(() => {
    getList()
    proxy.$modal.msgSuccess("清空成功")
  }).catch(() => {})
}

/** 导出按钮操作 */
function handleExport() {
  proxy.download("schedule/job/log/export", proxy.addDateRange({ ...queryParams.value }, dateRange.value),
    `job_log_${new Date().getTime()}.xlsx`)
}

function isDate(value) {
  return typeof value === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(value)
    && new Date(value).toJSON()?.slice(0, 10) === value
}

function applyLinkedFilters() {
  if (route.path !== pagePath) return false
  const { status, beginTime, endTime } = route.query
  const linkedStatus = status === '0' || status === '1' ? status : undefined
  const linkedDates = isDate(beginTime) && isDate(endTime) && beginTime <= endTime ? [beginTime, endTime] : []
  const hasFilters = Boolean(linkedStatus || linkedDates.length)
  if (!hasFilters && !hadLinkedFilters) return false
  hadLinkedFilters = hasFilters
  queryParams.value.status = linkedStatus
  dateRange.value = linkedDates
  return true
}

watch([() => route.path, () => route.query.status, () => route.query.beginTime, () => route.query.endTime], () => {
  if (applyLinkedFilters()) handleQuery()
})

applyLinkedFilters()
const jobId = route.params.jobId
if (jobId && jobId !== '0' && proxy.$auth.hasPermi('monitor:job:query')) {
  getJob(jobId).then(response => {
    queryParams.value.jobName = response.data.jobName
    queryParams.value.jobGroup = response.data.jobGroup
    getList()
  }).catch(() => { loading.value = false })
} else {
  getList()
}

const previewYunduRow = useYunduRows({
  rows: () => jobLogList.value,
  fields: { 任务名称: 'jobName', 任务分组: 'jobGroup', 日志信息: 'jobMessage', 执行时间: 'createTime' },
  detail: () => proxy.$auth.hasPermi('monitor:job:query') ? handleView : null,
})
</script>
