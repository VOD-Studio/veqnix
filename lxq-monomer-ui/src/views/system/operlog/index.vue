<template>
   <PageShell title="操作日志">
      <template #sticky>
         <el-button
            ref="cleanTrigger"
            type="danger"
            plain
            icon="Delete"
            :disabled="!!mutation"
            :loading="mutation === 'clean'"
            @click="handleClean"
            v-hasPermi="['system:operlog:remove']"
         >清空</el-button>
         <el-button
            type="warning"
            plain
            icon="Download"
            @click="handleExport"
            v-hasPermi="['system:operlog:export']"
         >导出</el-button>
         <right-toolbar v-model:showSearch="showSearch" :gutter="0" @queryTable="getList" />
      </template>
      <div class="app-container">
         <el-form class="operlog-query" :model="queryParams" ref="queryRef" :inline="true" v-show="showSearch" label-width="68px">
            <el-form-item label="操作地址" prop="operIp">
               <el-input
                  v-model="queryParams.operIp"
                  placeholder="请输入操作地址"
                  clearable
                  style="width: 240px;"
                  @keyup.enter="handleQuery"
               />
            </el-form-item>
            <el-form-item label="系统模块" prop="title">
               <el-input
                  v-model="queryParams.title"
                  placeholder="请输入系统模块"
                  clearable
                  style="width: 240px;"
                  @keyup.enter="handleQuery"
               />
            </el-form-item>
            <el-form-item label="操作人员" prop="operName">
               <el-input
                  v-model="queryParams.operName"
                  placeholder="请输入操作人员"
                  clearable
                  style="width: 240px;"
                  @keyup.enter="handleQuery"
               />
            </el-form-item>
            <el-form-item label="类型" prop="businessType">
               <el-select
                  v-model="queryParams.businessType"
                  placeholder="操作类型"
                  clearable
                  style="width: 240px"
               >
                  <el-option
                     v-for="dict in sys_oper_type"
                     :key="dict.value"
                     :label="dict.label"
                     :value="dict.value"
                  />
               </el-select>
            </el-form-item>
            <el-form-item label="状态" prop="status">
               <el-select
                  v-model="queryParams.status"
                  placeholder="操作状态"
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
            <el-form-item label="操作时间" style="width: 308px">
               <el-date-picker
                  v-model="dateRange"
                  value-format="YYYY-MM-DD HH:mm:ss"
                  type="daterange"
                  range-separator="-"
                  start-placeholder="开始日期"
                  end-placeholder="结束日期"
                  :default-time="[new Date(2000, 1, 1, 0, 0, 0), new Date(2000, 1, 1, 23, 59, 59)]"
               ></el-date-picker>
            </el-form-item>
            <el-form-item>
               <el-button type="primary" icon="Search" @click="handleQuery">搜索</el-button>
               <el-button icon="Refresh" @click="resetQuery">重置</el-button>
            </el-form-item>
         </el-form>

         <AdminTableState :loading="loading" :error="loadError" :rows="operlogList" :selected="ids.length" @retry="getList">
            <template #batch>
               <el-button
                  v-hasPermi="['system:operlog:remove']"
                  type="danger"
                  plain
                  icon="Delete"
                  :disabled="!!mutation"
                  :loading="mutation === 'delete'"
                  @click="handleDelete"
               >删除</el-button>
            </template>
            <el-table @row-click="previewYunduRow" ref="operlogRef" :data="operlogList" row-key="operId"
                      max-height="max(300px, calc(100dvh - 250px))" :row-class-name="rowClassName"
                      :default-sort="defaultSort" @selection-change="handleSelectionChange" @sort-change="handleSortChange">
               <el-table-column :fixed="isMobile ? 'left' : false" type="selection" width="50" align="center" />
               <el-table-column label="日志编号" align="center" prop="operId" />
               <el-table-column label="系统模块" align="center" prop="title" :show-overflow-tooltip="true" />
               <el-table-column label="操作类型" align="center" prop="businessType">
                  <template #default="scope">
                     <dict-tag :options="sys_oper_type" :value="scope.row.businessType" />
                  </template>
               </el-table-column>
               <el-table-column label="请求方式" align="center" prop="requestMethod" />
               <el-table-column label="操作人员" align="center" prop="operName" width="110" :show-overflow-tooltip="true" sortable="custom" :sort-orders="['descending', 'ascending']">
               <template #default="{ row }"><YunduAvatar v-if="row.operName != null" :name="row.operName" :account="row.operName" :src="row.avatar" />{{ row.operName }}</template>
            </el-table-column>
               <el-table-column label="操作地址" align="center" prop="operIp" width="130" :show-overflow-tooltip="true" />
               <el-table-column label="操作状态" align="center" prop="status">
                  <template #default="scope">
                     <dict-tag :options="sys_common_status" :value="scope.row.status" />
                  </template>
               </el-table-column>
               <el-table-column label="操作日期" align="center" prop="operTime" width="180" sortable="custom" :sort-orders="['descending', 'ascending']">
                  <template #default="scope">
                     <span>{{ parseTime(scope.row.operTime) }}</span>
                  </template>
               </el-table-column>
               <el-table-column label="消耗时间" align="center" prop="costTime" width="110" :show-overflow-tooltip="true" sortable="custom" :sort-orders="['descending', 'ascending']">
                  <template #default="scope">
                     <span>{{ scope.row.costTime }}毫秒</span>
                  </template>
               </el-table-column>
               <el-table-column :fixed="isMobile ? 'right' : false" label="操作" align="center" class-name="small-padding fixed-width">
                  <template #default="scope">
                     <el-button link type="primary" icon="View" @click="handleDetail(scope.row)" v-hasPermi="['system:operlog:query']">详细</el-button>
                  </template>
               </el-table-column>
            </el-table>
         </AdminTableState>

         <pagination
            v-show="total > 0"
            :total="total"
            v-model:page="queryParams.pageNum"
            v-model:limit="queryParams.pageSize"
            :auto-scroll="false"
            @pagination="handlePagination"
         />

         <operlog-detail v-model:visible="detailVisible" :row="detailRow" />
      </div>
   </PageShell>
</template>

<script setup name="Operlog">
import YunduAvatar from '@/layout/components/YunduAvatar.vue'
import { useYunduRows } from '@/layout/components/useYunduRows'
import OperlogDetail from './detail'
import AdminTableState from '@/components/AdminTableState'
import PageShell from '@/components/PageShell'
import { list, delOperlog, cleanOperlog } from "@/api/system/operlog"
import { useDevice } from '@/composables/useDevice'

const { proxy } = getCurrentInstance()
const { isMobile } = useDevice()
const { sys_oper_type, sys_common_status } = useDict("sys_oper_type", "sys_common_status")

const operlogList = ref([])
const detailVisible = ref(false)
const loading = ref(true)
const loadError = ref('')
const operlogRef = ref(null)
const cleanTrigger = ref(null)
const mutation = ref('')
let actionPending = false
let listRequest = 0
const detailRow = ref({})
const showSearch = ref(true)
const ids = ref([])
const total = ref(0)
const dateRange = ref([])
const defaultSort = { prop: "operTime", order: "descending" }
const queryParams = reactive({
  pageNum: 1,
  pageSize: 50,
  operIp: undefined,
  title: undefined,
  operName: undefined,
  businessType: undefined,
  status: undefined
})

/** 查询操作日志 */
async function getList() {
  const request = ++listRequest
  loading.value = true
  loadError.value = ''
  const params = proxy.addDateRange(queryParams, dateRange.value)
  try {
    const response = await list({ ...params, params: { ...params.params } })
    if (request !== listRequest) return
    operlogList.value = response.rows || []
    total.value = Number(response.total || 0)
  } catch {
    if (request === listRequest) loadError.value = '操作日志加载失败'
  } finally {
    if (request === listRequest) loading.value = false
  }
}

function handlePagination() {
  operlogRef.value?.setScrollTop(0)
  return getList()
}

/** 搜索按钮操作 */
function handleQuery() {
  queryParams.pageNum = 1
  handlePagination()
}

/** 重置按钮操作 */
function resetQuery() {
  dateRange.value = []
  proxy.resetForm("queryRef")
  queryParams.pageNum = 1
  if (operlogRef.value) {
    operlogRef.value.sort(defaultSort.prop, defaultSort.order)
  } else {
    handleSortChange(defaultSort)
  }
}

/** 多选框选中数据 */
function handleSelectionChange(selection) {
  ids.value = selection.map(item => item.operId)
}

function rowClassName({ row }) {
  return ids.value.includes(row.operId) ? 'admin-table-row--selected' : ''
}

/** 排序触发事件 */
function handleSortChange({ prop, order }) {
  queryParams.orderByColumn = prop
  queryParams.isAsc = order
  handlePagination()
}

/** 详细按钮操作 */
function handleDetail(row) {
  detailRow.value = row
  detailVisible.value = true
}

/** 删除按钮操作 */
async function handleDelete(event) {
  if (actionPending || !ids.value.length) return
  const opener = event.currentTarget
  const operIds = [...ids.value]
  actionPending = true
  try {
    await proxy.$modal.confirm('是否确认删除日志编号为"' + operIds + '"的数据项?')
    mutation.value = 'delete'
    await delOperlog(operIds)
    await getList()
    proxy.$modal.msgSuccess("删除成功")
  } catch {
    // 请求层反馈失败，取消确认则保留当前选择。
  } finally {
    actionPending = false
    mutation.value = ''
    await restoreActionFocus(opener)
  }
}

/** 清空按钮操作 */
async function handleClean(event) {
  if (actionPending) return
  const opener = event.currentTarget
  actionPending = true
  try {
    await proxy.$modal.confirm("是否确认清空所有操作日志数据项?")
    mutation.value = 'clean'
    await cleanOperlog()
    await getList()
    proxy.$modal.msgSuccess("清空成功")
  } catch {
    // 请求层反馈失败，取消确认则保留现有日志。
  } finally {
    actionPending = false
    mutation.value = ''
    await restoreActionFocus(opener)
  }
}

async function restoreActionFocus(opener) {
  await nextTick()
  if (document.activeElement !== document.body) return
  const target = opener?.isConnected ? opener : cleanTrigger.value?.$el
  target?.focus({ preventScroll: true })
}

/** 导出按钮操作 */
function handleExport() {
  proxy.download("system/operlog/export", {
    ...queryParams,
  }, `config_${new Date().getTime()}.xlsx`)
}

getList()

const previewYunduRow = useYunduRows({
  rows: () => operlogList.value,
  fields: { 操作编号: 'operId', 模块: 'title', 请求方式: 'requestMethod', 操作地址: 'operIp', 状态: row => String(row.status) === '0' ? '正常' : '异常', 操作日期: 'operTime', 耗时毫秒: 'costTime' },
  person: row => ({ name: row.operName, account: row.operName, src: row.avatar }),
  detail: () => proxy.$auth.hasPermi('system:operlog:query') ? handleDetail : null,
})
</script>

<style scoped>
@media (max-width: 991px) {
   .operlog-query :deep(.el-form-item) {
      margin-inline-end: 0;
   }
}
</style>
