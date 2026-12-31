<template>
  <PageShell title="用户管理" :class="{ 'cloud-users': cloudWeb && !yundu, 'yd-users': yundu }"
             :description="cloudWeb ? '' : '按部门查找成员，分配角色和管理账号状态。'">
    <template #title="{ title: pageTitle }">
      {{ pageTitle }}
      <span v-if="cloudWeb && !loading && !loadError" class="cloud-users__count" :aria-hidden="yundu || undefined">{{ total }} 个账号</span>
    </template>
    <template #actions>
      <el-button v-hasPermi="['system:user:add']" type="primary" plain icon="Plus" :loading="openingEditor" @click="openEditor(undefined, $event)">{{ cloudWeb && !yundu ? '新增用户' : '新增' }}</el-button>
      <el-button type="info" plain icon="Upload" @click="handleImport" v-hasPermi="['system:user:import']">导入</el-button>
      <el-button type="warning" plain icon="Download" @click="handleExport" v-hasPermi="['system:user:export']">导出</el-button>
      <right-toolbar v-if="!cloudWeb" v-model:showSearch="showSearch" :gutter="0" @queryTable="getList" :columns="columns" storageKey="xxxxxxxx" />
    </template>
    <div class="app-container tree-sidebar-manage-wrap">
      <div v-if="compactUsers && !cloudWeb" class="user-mobile-tools">
        <el-button @click="showDepartments = !showDepartments" :aria-expanded="showDepartments">组织机构</el-button>
        <el-button @click="showSearch = !showSearch" :aria-expanded="showSearch">筛选</el-button>
        <el-button @click="assistant.emit()">智能助手</el-button>
      </div>
      <tree-panel v-if="!cloudWeb" v-show="!compactUsers || showDepartments" title="组织机构" :tree-data="deptOptions" search-placeholder="请输入部门名称" storage-key="dept-sidebar-width" :defaultExpandAll="true" @node-click="handleNodeClick" @refresh="getDeptTree" ref="deptTreeRef" />
      <div class="tree-sidebar-content">
        <div class="content-inner">
          <el-form :model="queryParams" ref="queryRef" :inline="true" v-show="showSearch" label-width="68px">
            <el-form-item label="用户名称" prop="userName">
              <el-input v-model="queryParams.userName" placeholder="请输入用户名称" clearable style="width: 240px" @keyup.enter="handleQuery" />
            </el-form-item>
            <el-form-item label="手机号码" prop="phonenumber">
              <el-input v-model="queryParams.phonenumber" placeholder="请输入手机号码" clearable style="width: 240px" @keyup.enter="handleQuery" />
            </el-form-item>
            <el-form-item v-if="cloudWeb" label="所属部门" prop="deptId">
              <el-tree-select v-model="queryParams.deptId" :data="deptOptions" node-key="id"
                              placeholder="全部部门" check-strictly filterable clearable
                              :props="{ value: 'id', label: 'label', children: 'children' }"
                              @visible-change="refreshDepartments" />
            </el-form-item>
            <el-form-item label="状态" prop="status">
              <el-select v-model="queryParams.status" placeholder="用户状态" clearable style="width: 240px">
                <el-option v-for="dict in sys_normal_disable" :key="dict.value" :label="dict.label" :value="dict.value" />
              </el-select>
            </el-form-item>
            <el-form-item label="创建时间" style="width: 308px">
              <el-date-picker v-model="dateRange" value-format="YYYY-MM-DD" type="daterange" range-separator="-" start-placeholder="开始日期" end-placeholder="结束日期"></el-date-picker>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" icon="Search" @click="handleQuery">搜索</el-button>
              <el-button icon="Refresh" @click="resetQuery">重置</el-button>
            </el-form-item>
          </el-form>

          <div v-if="cloudWeb" class="cloud-users__heading">
            <h2>用户列表</h2>
            <span v-if="!cardMode">已选 {{ ids.length }} 项</span>
            <label v-if="cardMode && userList.length && !loadError">
              <input type="checkbox" :checked="ids.length === userList.length" :disabled="loading"
                     @change="ids = $event.target.checked ? userList.map(user => user.userId) : []" />全选本页
            </label>
            <el-button v-if="compactUsers" circle icon="MagicStick" aria-label="智能助手" title="智能助手" @click="assistant.emit()" />
            <right-toolbar :key="cardMode ? 'cards' : 'table'" v-model:showSearch="showSearch" :gutter="0" @queryTable="getList"
                           :columns="cardMode ? {} : columns" storageKey="xxxxxxxx" />
          </div>
          <AdminTableState ref="tableState" role="region" aria-label="用户列表" tabindex="-1"
                           :loading="loading" :error="loadError" :rows="userList" :selected="ids.length"
                           empty-text="没有符合条件的用户" @retry="getList">
            <template #batch>
              <el-button v-if="canOpenUserEditor" plain icon="Edit" :disabled="ids.length !== 1 || openingEditor" @click="openEditor(ids[0], $event)">修改</el-button>
              <el-button type="danger" plain icon="Delete" @click="handleDelete()"
                         v-hasPermi="['system:user:remove']">删除</el-button>
            </template>
            <div v-if="cardMode" class="cloud-users__cards">
              <article v-for="row in userList" :key="row.userId" class="cloud-user" @click="previewYunduRow(row, null, $event)" :class="{ 'is-selected': selectedIds.has(row.userId) }"
                       :aria-label="row.userName">
                <header>
                  <input v-model="ids" type="checkbox" :value="row.userId" :aria-label="`选择用户 ${row.userName}`" />
                  <el-avatar :size="38" :src="adminAvatar(row.avatar)">{{ userInitial(row) }}</el-avatar>
                  <div class="cloud-user__name">
                    <button v-if="canQueryUser" type="button" @click="handleViewData(row)">{{ row.nickName || row.userName }}</button>
                    <strong v-else>{{ row.nickName || row.userName }}</strong>
                    <small v-if="row.nickName">{{ row.userName }}</small>
                  </div>
                  <el-switch v-model="row.status" :aria-label="`启用用户 ${row.userName}`" active-value="0" inactive-value="1"
                             :disabled="!canEditUser || row.userId === 1" @change="handleStatusChange(row)" />
                  <span>{{ row.status === '0' ? '正常' : '停用' }}</span>
                </header>
                <p>{{ row.dept?.deptName || '未分配部门' }}<span v-if="row.phonenumber"> · {{ row.phonenumber }}</span></p>
                <footer>
                  <details>
                    <summary>账号信息</summary>
                    <p>用户编号 {{ row.userId }}</p>
                    <p>创建于 {{ parseTime(row.createTime) || '—' }}</p>
                  </details>
                  <el-button v-if="yundu" link type="primary" aria-label="快速查看" icon="View" @click="previewYunduRow(row)" />
                  <div v-if="row.userId !== 1" class="cloud-user__actions">
                    <el-button v-if="canOpenUserEditor" link type="primary" icon="Edit" aria-label="修改" @click="openEditor(row.userId, $event)" />
                    <el-button v-if="canOpenUserEditor" link type="primary" icon="CircleCheck" aria-label="分配角色" @click="handleAuthRole(row)" />
                    <el-button v-hasPermi="['system:user:resetPwd']" link type="primary" icon="Key" aria-label="重置密码" @click="handleResetPwd(row)" />
                    <el-button v-hasPermi="['system:user:remove']" link type="danger" icon="Delete" aria-label="删除" @click="handleDelete(row)" />
                  </div>
                </footer>
              </article>
            </div>
            <el-table @row-click="previewYunduRow" v-else ref="userTable" :data="userList" max-height="max(300px, calc(100dvh - 260px))"
                      :row-class-name="rowClassName" @selection-change="handleSelectionChange">
              <el-table-column :fixed="isMobile ? 'left' : false" type="selection" width="50" align="center" />
              <el-table-column label="用户编号" align="center" key="userId" prop="userId" v-if="columns.userId.visible" :width="yundu ? 84 : undefined" />
              <el-table-column label="用户名称" :align="cloudWeb ? 'left' : 'center'" :min-width="cloudWeb ? 140 : 80"
                               key="userName" v-if="columns.userName.visible" :show-overflow-tooltip="true">
                <template #default="scope">
                  <el-avatar v-if="cloudWeb" :size="34" :src="adminAvatar(scope.row.avatar)">{{ userInitial(scope.row) }}</el-avatar>
                  <button v-if="yundu" class="yd-user-name" type="button" @click="previewYunduRow(scope.row)">
                    <strong>{{ (columns.nickName.visible && scope.row.nickName) || scope.row.userName }}</strong>
                    <small v-if="columns.nickName.visible && scope.row.nickName">{{ scope.row.userName }}</small>
                  </button>
                  <el-button v-else-if="canQueryUser" link type="primary" @click="handleViewData(scope.row)">{{ scope.row.userName }}</el-button>
                  <span v-else>{{ scope.row.userName }}</span>
                </template>
              </el-table-column>
              <el-table-column label="用户昵称" align="center" key="nickName" prop="nickName" v-if="columns.nickName.visible && (!yundu || !columns.userName.visible)" :show-overflow-tooltip="true" />
              <el-table-column label="部门" align="center" key="deptName" prop="dept.deptName" v-if="columns.deptName.visible" :show-overflow-tooltip="true" />
              <el-table-column label="手机号码" align="center" key="phonenumber" prop="phonenumber" v-if="columns.phonenumber.visible" width="120" />
              <el-table-column label="状态" :min-width="yundu ? 96 : undefined" align="center" key="status" v-if="columns.status.visible">
                <template #default="scope">
                  <el-switch
                    v-model="scope.row.status"
                    :aria-label="`启用用户 ${scope.row.userName}`"
                    active-value="0"
                    inactive-value="1"
                    :disabled="!canEditUser || scope.row.userId === 1"
                    @change="handleStatusChange(scope.row)"
                  ></el-switch>
                  <span v-if="yundu" class="yd-user-status">{{ scope.row.status === '0' ? '正常' : '停用' }}</span>
                </template>
              </el-table-column>
              <el-table-column label="创建时间" align="center" prop="createTime" v-if="columns.createTime.visible" width="160">
                <template #default="scope">
                  <span>{{ parseTime(scope.row.createTime) }}</span>
                </template>
              </el-table-column>
              <el-table-column :fixed="isMobile ? 'right' : false" label="操作" align="center" :width="yundu ? 174 : 150" class-name="small-padding fixed-width">
                <template #default="scope">
                  <el-button v-if="yundu" link type="primary" icon="View" aria-label="快速查看" @click="previewYunduRow(scope.row)" />
                  <el-tooltip content="修改" placement="top" v-if="scope.row.userId !== 1 && canOpenUserEditor">
                    <el-button link type="primary" icon="Edit" aria-label="修改" @click="openEditor(scope.row.userId, $event)" />
                  </el-tooltip>
                  <el-tooltip content="删除" placement="top" v-if="scope.row.userId !== 1">
                    <el-button link type="primary" icon="Delete" aria-label="删除" @click="handleDelete(scope.row)" v-hasPermi="['system:user:remove']" />
                  </el-tooltip>
                  <el-tooltip content="重置密码" placement="top" v-if="scope.row.userId !== 1">
                    <el-button link type="primary" icon="Key" aria-label="重置密码" @click="handleResetPwd(scope.row)" v-hasPermi="['system:user:resetPwd']" />
                  </el-tooltip>
                  <el-tooltip content="分配角色" placement="top" v-if="scope.row.userId !== 1 && canOpenUserEditor">
                    <el-button link type="primary" icon="CircleCheck" aria-label="分配角色" @click="handleAuthRole(scope.row)" />
                  </el-tooltip>
                </template>
              </el-table-column>
            </el-table>
          </AdminTableState>
          <pagination v-show="!loadError && total > 0" :total="total" :auto-scroll="false"
                      v-model:page="queryParams.pageNum" v-model:limit="queryParams.pageSize" @pagination="handlePageChange" />
        </div>
      </div>

      <!-- 添加或修改用户配置对话框 -->
      <el-dialog :title="title" v-model="open" width="600px" append-to-body :before-close="beforeEditorClose" @closed="restoreEditorFocus">
        <el-form id="admin-user-form" :model="form" :rules="rules" ref="userRef" label-width="80px"
                 :disabled="saving" :aria-busy="saving" @submit.prevent="submitForm">
          <el-row>
            <el-col :span="12">
              <el-form-item label="用户昵称" prop="nickName">
                <el-input v-model="form.nickName" placeholder="请输入用户昵称" maxlength="30" />
              </el-form-item>
            </el-col>
            <el-col :span="12">
              <el-form-item label="归属部门" prop="deptId">
                <el-tree-select v-model="form.deptId" :data="enabledDeptOptions" :props="{ value: 'id', label: 'label', children: 'children' }" value-key="id" placeholder="请选择归属部门" clearable check-strictly />
              </el-form-item>
            </el-col>
          </el-row>
          <el-row>
            <el-col :span="12">
              <el-form-item label="手机号码" prop="phonenumber">
                <el-input v-model="form.phonenumber" placeholder="请输入手机号码" maxlength="11" />
              </el-form-item>
            </el-col>
            <el-col :span="12">
              <el-form-item label="邮箱" prop="email">
                <el-input v-model="form.email" placeholder="请输入邮箱" maxlength="50" />
              </el-form-item>
            </el-col>
          </el-row>
          <el-row>
            <el-col :span="12">
              <el-form-item v-if="form.userId == undefined" label="用户名称" prop="userName">
                <el-input v-model="form.userName" placeholder="请输入用户名称" maxlength="30" />
              </el-form-item>
            </el-col>
            <el-col :span="12">
              <el-form-item v-if="form.userId == undefined" label="用户密码" prop="password" :rules="pwdValidator">
                <el-input v-model="form.password" placeholder="请输入用户密码" type="password" maxlength="20" show-password />
              </el-form-item>
            </el-col>
          </el-row>
          <el-row>
            <el-col :span="12">
              <el-form-item label="用户性别">
                <el-select v-model="form.sex" placeholder="请选择">
                  <el-option v-for="dict in sys_user_sex" :key="dict.value" :label="dict.label" :value="dict.value"></el-option>
                </el-select>
              </el-form-item>
            </el-col>
            <el-col :span="12">
              <el-form-item label="状态">
                <el-radio-group v-model="form.status">
                  <el-radio v-for="dict in sys_normal_disable" :key="dict.value" :value="dict.value">{{ dict.label }}</el-radio>
                </el-radio-group>
              </el-form-item>
            </el-col>
          </el-row>
          <el-row>
            <el-col :span="12">
              <el-form-item label="岗位">
                <el-select v-model="form.postIds" multiple placeholder="请选择">
                  <el-option v-for="item in postOptions" :key="item.postId" :label="item.postName" :value="item.postId" :disabled="item.status == 1"></el-option>
                </el-select>
              </el-form-item>
            </el-col>
            <el-col :span="12">
              <el-form-item label="角色">
                <el-select v-model="form.roleIds" multiple placeholder="请选择">
                  <el-option v-for="item in roleOptions" :key="item.roleId" :label="item.roleName" :value="item.roleId" :disabled="item.status == 1"></el-option>
                </el-select>
              </el-form-item>
            </el-col>
          </el-row>
          <el-row>
            <el-col :span="24">
              <el-form-item label="备注">
                <el-input v-model="form.remark" type="textarea" placeholder="请输入内容"></el-input>
              </el-form-item>
            </el-col>
          </el-row>
        </el-form>
        <template #footer>
          <div class="dialog-footer">
            <el-button type="primary" :loading="saving" native-type="submit" form="admin-user-form">确 定</el-button>
            <el-button :disabled="saving" @click="open = false">取 消</el-button>
          </div>
        </template>
      </el-dialog>

      <!-- 用户详情抽屉 -->
      <user-view-drawer ref="userViewRef" />
      <!-- 用户导入对话框 -->
      <excel-import-dialog ref="importUserRef" title="用户导入" action="/system/user/importData" template-action="/system/user/importTemplate" template-file-name="user_template" update-support-label="是否更新已经存在的用户数据" @success="getList" />
    </div>
  </PageShell>
</template>

<style scoped>
.user-mobile-tools { display: flex; flex-wrap: wrap; gap: 6px; padding: 10px 12px; }
.user-mobile-tools .el-button { margin: 0; min-height: 38px; }
</style>

<script setup name="User">
import { useYunduRows } from '@/layout/components/useYunduRows'
import { useYundu } from '@/screen/shared/theme/yundu'
import { useEventBus, useMediaQuery } from '@vueuse/core'
import TreePanel from "@/components/TreePanel"
import ExcelImportDialog from "@/components/ExcelImportDialog"
import PageShell from "@/components/PageShell"
import AdminTableState from "@/components/AdminTableState"
import UserViewDrawer from "./view"
import { useAdminCreate } from '@/layout/components/adminCreate'
import { usePasswordRule } from "@/utils/passwordRule"
import { focusFirstInvalidField } from '@/utils/adminForm'
import { changeUserStatus, listUser, resetUserPwd, delUser, getUser, updateUser, addUser, deptTreeSelect } from "@/api/system/user"
import { useDevice } from '@/composables/useDevice'
import { useThemeStore } from '@/screen/app/store/theme'
import { inApp } from '@/screen/shared/native'
import { adminAvatar } from '@/utils/adminImage'

const router = useRouter()
const { proxy } = getCurrentInstance()
const canQueryUser = computed(() => proxy.$auth.hasPermi('system:user:query'))
const canEditUser = computed(() => proxy.$auth.hasPermi('system:user:edit'))
const canOpenUserEditor = computed(() => canQueryUser.value && canEditUser.value)
const { isMobile } = useDevice()
const { pwdValidator, pwdPromptValidator } = usePasswordRule()
const { sys_normal_disable, sys_user_sex } = useDict("sys_normal_disable", "sys_user_sex")

const userList = ref([])
const open = ref(false)
const openingEditor = ref(false)
const saving = ref(false)
const userRef = ref(null)
const userTable = ref(null)
const tableState = ref(null)
let editorTrigger
const loading = ref(true)
const loadError = ref('')
const compactUsers = useMediaQuery('(max-width: 700px)')
const theme = useThemeStore()
const yundu = useYundu()
const cloudWeb = computed(() => (!inApp && theme.isCloud) || yundu.value)
const cardMode = computed(() => cloudWeb.value && isMobile.value)
const assistant = useEventBus('portal:assistant-toggle')
const showDepartments = ref(false)
const showSearch = ref(cloudWeb.value || !compactUsers.value)
const ids = ref([])
const selectedIds = computed(() => new Set(ids.value))
watch(cardMode, () => { ids.value = [] })
const total = ref(0)
let listRequest = 0
const title = ref("")
const dateRange = ref([])
const deptOptions = ref(undefined)
const enabledDeptOptions = ref(undefined)
const initPassword = ref(undefined)
const postOptions = ref([])
const roleOptions = ref([])
// 列显隐信息
const columns = ref({
  userId: { label: '用户编号', visible: true },
  userName: { label: '用户名称', visible: true },
  nickName: { label: '用户昵称', visible: true },
  deptName: { label: '部门', visible: true },
  phonenumber: { label: '手机号码', visible: true },
  status: { label: '状态', visible: true },
  createTime: { label: '创建时间', visible: true }
})

const data = reactive({
  form: {},
  queryParams: {
    pageNum: 1,
    pageSize: 50,
    userName: undefined,
    phonenumber: undefined,
    status: undefined,
    deptId: undefined
  },
  rules: {
    userName: [{ required: true, message: "用户名称不能为空", trigger: "blur" }, { min: 2, max: 20, message: "用户名称长度必须介于 2 和 20 之间", trigger: "blur" }],
    nickName: [{ required: true, message: "用户昵称不能为空", trigger: "blur" }],
    email: [{ type: "email", message: "请输入正确的邮箱地址", trigger: ["blur", "change"] }],
    phonenumber: [{ pattern: /^1[3|4|5|6|7|8|9][0-9]\d{8}$/, message: "请输入正确的手机号码", trigger: "blur" }]
  }
})

const { queryParams, form, rules } = toRefs(data)

function userInitial(row) {
  return Array.from(row.nickName || row.userName || '用')[0]
}

function refreshDepartments(opened) {
  if (opened) getDeptTree()
}

/** 查询用户列表 */
async function getList() {
  const request = ++listRequest
  loading.value = true
  loadError.value = ''
  try {
    const response = await listUser(proxy.addDateRange({ ...queryParams.value }, dateRange.value))
    if (request !== listRequest) return
    userList.value = response.rows ?? []
    if (cardMode.value) ids.value = []
    total.value = response.total ?? 0
  } catch {
    if (request === listRequest) loadError.value = '暂时无法加载用户列表'
  } finally {
    if (request === listRequest) loading.value = false
  }
}

/** 查询部门下拉树结构 */
function getDeptTree() {
  deptTreeSelect().then(response => {
    deptOptions.value = response.data
    enabledDeptOptions.value = filterDisabledDept(JSON.parse(JSON.stringify(response.data)))
  })
}

/** 过滤禁用的部门 */
function filterDisabledDept(deptList) {
  return deptList.filter(dept => {
    if (dept.disabled) {
      return false
    }
    if (dept.children && dept.children.length) {
      dept.children = filterDisabledDept(dept.children)
    }
    return true
  })
}

/** 节点单击事件 */
function handleNodeClick(data) {
  queryParams.value.deptId = data.id
  handleQuery()
}

/** 搜索按钮操作 */
function handleQuery() {
  queryParams.value.pageNum = 1
  handlePageChange()
}

function handlePageChange() {
  userTable.value?.setScrollTop(0)
  getList()
}

/** 重置按钮操作 */
function resetQuery() {
  dateRange.value = []
  proxy.resetForm("queryRef")
  queryParams.value.deptId = undefined
  proxy.$refs.deptTreeRef?.setCurrentKey(null)
  handleQuery()
}

/** 删除按钮操作 */
function handleDelete(row) {
  if (!row && !ids.value.length) return
  const userIds = row?.userId ?? ids.value
  proxy.$modal.confirm('是否确认删除用户编号为"' + userIds + '"的数据项？').then(function () {
    return delUser(userIds)
  }).then(() => {
    getList()
    proxy.$modal.msgSuccess("删除成功")
  }).catch(() => {})
}

/** 导出按钮操作 */
function handleExport() {
  const params = proxy.addDateRange({ ...queryParams.value }, dateRange.value)
  proxy.download("system/user/export", params, `user_${new Date().getTime()}.xlsx`)
}

/** 用户状态修改  */
function handleStatusChange(row) {
  let text = row.status === "0" ? "启用" : "停用"
  proxy.$modal.confirm('确认要"' + text + '""' + row.userName + '"用户吗?').then(function () {
    return changeUserStatus(row.userId, row.status)
  }).then(() => {
    proxy.$modal.msgSuccess(text + "成功")
  }).catch(function () {
    row.status = row.status === "0" ? "1" : "0"
  })
}

/** 跳转角色分配 */
function handleAuthRole(row) {
  const userId = row.userId
  router.push("/admin/system/user-auth/role/" + userId)
}

/** 重置密码按钮操作 */
function handleResetPwd(row) {
  proxy.$prompt(`请输入「${row.userName}」的新密码`, "重置密码", {
    confirmButtonText: "确定",
    cancelButtonText: "取消",
    closeOnClickModal: false,
    inputValidator: pwdPromptValidator
  }).then(({ value }) => {
    resetUserPwd(row.userId, value).then(() => {
      proxy.$modal.msgSuccess("修改成功，新密码是：" + value)
    })
  }).catch(() => {})
}

/** 选择条数  */
function handleSelectionChange(selection) {
  ids.value = selection.map(item => item.userId)
}

function rowClassName({ row }) {
  return selectedIds.value.has(row.userId) ? 'admin-table-row--selected' : ''
}

/** 详情按钮操作 */
function handleViewData(row) {
  proxy.$refs["userViewRef"].open(row.userId)
}

/** 导入按钮操作 */
function handleImport() {
  proxy.$refs["importUserRef"].open()
}

/** 重置操作表单 */
function reset() {
  form.value = {
    userId: undefined,
    deptId: undefined,
    userName: undefined,
    nickName: undefined,
    password: undefined,
    phonenumber: undefined,
    email: undefined,
    sex: undefined,
    status: "0",
    remark: undefined,
    postIds: [],
    roleIds: []
  }
  userRef.value?.clearValidate()
}

function beforeEditorClose(done) {
  if (!saving.value) done()
}

function restoreEditorFocus() {
  const target = editorTrigger?.isConnected ? editorTrigger : tableState.value?.$el
  editorTrigger = undefined
  if (target?.isConnected) target.focus({ preventScroll: true })
}

/** 加载新增或修改用户所需数据 */
async function openEditor(userId, event) {
  if (open.value || openingEditor.value) return
  editorTrigger = event.currentTarget
  openingEditor.value = true
  const currentRoute = router.currentRoute.value
  try {
    const response = await getUser(userId)
    if (router.currentRoute.value !== currentRoute) return
    reset()
    postOptions.value = response.posts ?? []
    roleOptions.value = response.roles ?? []
    if (userId == null) {
      title.value = "添加用户"
      form.value.password = initPassword.value
    } else {
      title.value = "修改用户"
      form.value = {
        ...response.data,
        postIds: response.postIds,
        roleIds: response.roleIds,
        password: ""
      }
    }
    open.value = true
  } catch {
    // 请求拦截器已显示错误。
  } finally {
    openingEditor.value = false
    if (!open.value) nextTick(restoreEditorFocus)
  }
}

/** 提交按钮 */
async function submitForm() {
  if (saving.value || !userRef.value) return
  saving.value = true
  try {
    const result = await userRef.value.validate().catch(fields => fields)
    if (result !== true) {
      saving.value = false
      await focusFirstInvalidField(userRef.value, result)
      return
    }
    const editing = form.value.userId != null
    await (editing ? updateUser(form.value) : addUser(form.value))
    proxy.$modal.msgSuccess(editing ? "修改成功" : "新增成功")
    open.value = false
    getList()
  } catch {
    // 请求拦截器已显示错误，保留表单以便重试。
  } finally {
    saving.value = false
  }
}

useAdminCreate('user', (trigger) => openEditor(undefined, { currentTarget: trigger }))

onMounted(() => {
  getDeptTree()
  getList()
  proxy.getConfigKey("sys.user.initPassword").then(response => {
    initPassword.value = response.msg
  })
})

const previewYunduRow = useYunduRows({
  rows: () => userList.value,
  fields: { 用户编号: 'userId', 所属部门: row => row.dept?.deptName, 手机号码: 'phonenumber', 状态: row => row.status === '0' ? '正常' : '停用', 创建时间: 'createTime' },
  person: row => ({ name: row.nickName || row.userName, src: row.avatar, account: row.userName }),
  detail: () => canQueryUser.value ? handleViewData : null,
})
</script>
