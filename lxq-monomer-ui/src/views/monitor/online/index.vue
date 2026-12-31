<template>
   <div class="app-container">
      <el-form :model="queryParams" ref="queryRef" :inline="true">
         <el-form-item label="登录地址" prop="ipaddr">
            <el-input
               v-model="queryParams.ipaddr"
               placeholder="请输入登录地址"
               clearable
               style="width: 200px"
               @keyup.enter="handleQuery"
            />
         </el-form-item>
         <el-form-item label="用户名称" prop="userName">
            <el-input
               v-model="queryParams.userName"
               placeholder="请输入用户名称"
               clearable
               style="width: 200px"
               @keyup.enter="handleQuery"
            />
         </el-form-item>
         <el-form-item>
            <el-button type="primary" icon="Search" @click="handleQuery">搜索</el-button>
            <el-button icon="Refresh" @click="resetQuery">重置</el-button>
         </el-form-item>
      </el-form>
      <AdminTableState :loading="loading" :error="loadError" :rows="visibleRows" @retry="getList">
      <el-table @row-click="previewYunduRow"
         ref="tableRef"
         :data="visibleRows"
         max-height="max(300px, calc(100dvh - 235px))"
         style="width: 100%;"
      >
         <el-table-column label="序号" width="50" type="index" align="center">
            <template #default="scope">
               <span>{{ (pageNum - 1) * pageSize + scope.$index + 1 }}</span>
            </template>
         </el-table-column>
         <el-table-column label="会话编号" align="center" prop="tokenId" :show-overflow-tooltip="true" />
         <el-table-column label="登录名称" align="center" prop="userName" :show-overflow-tooltip="true">
               <template #default="{ row }"><YunduAvatar v-if="row.userName != null" :name="row.nickName || row.userName" :account="row.userName" :src="row.avatar" />{{ row.userName }}</template>
            </el-table-column>
         <el-table-column label="主机" align="center" prop="ipaddr" :show-overflow-tooltip="true" />
         <el-table-column label="登录时间" align="center" prop="loginTime" width="180">
            <template #default="scope">
               <span>{{ parseTime(scope.row.loginTime) }}</span>
            </template>
         </el-table-column>
         <el-table-column :fixed="isMobile ? 'right' : false" label="操作" align="center" class-name="small-padding fixed-width">
            <template #default="scope">
               <el-button link type="primary" icon="Delete" @click="handleForceLogout(scope.row)" v-hasPermi="['monitor:online:forceLogout']">强退</el-button>
            </template>
         </el-table-column>
      </el-table>
      </AdminTableState>

      <pagination v-show="!loadError && total > 0" :total="total" v-model:page="pageNum" v-model:limit="pageSize"
                  :auto-scroll="false" @pagination="resetTableScroll" />
   </div>
</template>

<script setup name="Online">
import YunduAvatar from '@/layout/components/YunduAvatar.vue'
import { useYunduRows } from '@/layout/components/useYunduRows'
import { forceLogout, list as initData } from "@/api/monitor/online"
import { useDevice } from '@/composables/useDevice'
import AdminTableState from '@/components/AdminTableState'

const { proxy } = getCurrentInstance()
const { isMobile } = useDevice()

const onlineList = ref([])
const loading = ref(true)
const loadError = ref(false)
const tableRef = ref(null)
const total = ref(0)
const pageNum = ref(1)
const pageSize = ref(50)
const visibleRows = computed(() => onlineList.value.slice((pageNum.value - 1) * pageSize.value, pageNum.value * pageSize.value))
let listRequest = 0

const queryParams = ref({
  ipaddr: undefined,
  userName: undefined
})

/** 查询在线用户列表 */
function getList() {
  const request = ++listRequest
  loading.value = true
  loadError.value = false
  initData(queryParams.value).then(response => {
    if (request !== listRequest) return
    onlineList.value = response.rows ?? []
    total.value = response.total ?? 0
  }).catch(() => {
    if (request === listRequest) loadError.value = true
  }).finally(() => {
    if (request === listRequest) loading.value = false
  })
}

function resetTableScroll() {
  tableRef.value?.setScrollTop(0)
}

/** 搜索按钮操作 */
function handleQuery() {
  pageNum.value = 1
  resetTableScroll()
  getList()
}

/** 重置按钮操作 */
function resetQuery() {
  proxy.resetForm("queryRef")
  handleQuery()
}

/** 强退按钮操作 */
function handleForceLogout(row) {
  proxy.$modal.confirm('是否确认强退名称为"' + row.userName + '"的用户?').then(function () {
    return forceLogout(row.tokenId)
  }).then(() => {
    getList()
    proxy.$modal.msgSuccess("删除成功")
  }).catch(() => {})
}

getList()

const previewYunduRow = useYunduRows({
  rows: () => visibleRows.value,
  fields: { 登录名称: 'userName', 主机: 'ipaddr', 登录时间: 'loginTime' },
  person: row => ({ name: row.nickName || row.userName, src: row.avatar, account: row.userName }),
})
</script>
