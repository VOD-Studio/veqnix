<template>
   <div class="app-container">
      <el-form class="role-query" :model="queryParams" ref="queryRef" v-show="showSearch" :inline="true" label-width="68px">
         <el-form-item label="角色名称" prop="roleName">
            <el-input
               v-model="queryParams.roleName"
               placeholder="请输入角色名称"
               clearable
               style="width: 240px"
               @keyup.enter="handleQuery"
            />
         </el-form-item>
         <el-form-item label="权限字符" prop="roleKey">
            <el-input
               v-model="queryParams.roleKey"
               placeholder="请输入权限字符"
               clearable
               style="width: 240px"
               @keyup.enter="handleQuery"
            />
         </el-form-item>
         <el-form-item label="状态" prop="status">
            <el-select
               v-model="queryParams.status"
               placeholder="角色状态"
               clearable
               style="width: 240px"
            >
               <el-option
                  v-for="dict in sys_normal_disable"
                  :key="dict.value"
                  :label="dict.label"
                  :value="dict.value"
               />
            </el-select>
         </el-form-item>
         <el-form-item label="创建时间" style="width: 308px">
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
               type="primary"
               plain
               icon="Plus"
               :loading="openingEditor"
               @click="openEditor(undefined, $event)"
               v-hasPermi="['system:role:add']"
            >新增</el-button>
         </el-col>
         <el-col :span="1.5">
            <el-button
               type="warning"
               plain
               icon="Download"
               @click="handleExport"
               v-hasPermi="['system:role:export']"
            >导出</el-button>
         </el-col>
         <right-toolbar v-model:showSearch="showSearch" @queryTable="getList"></right-toolbar>
      </el-row>

      <!-- 表格数据 -->
      <AdminTableState ref="tableState" role="region" aria-label="角色列表" tabindex="-1"
                        :loading="loading" :error="loadError" :rows="roleList" :selected="ids.length"
                        empty-text="没有符合条件的角色" @retry="getList">
         <template #batch>
            <el-button v-if="canOpenRoleEditor" plain icon="Edit" :disabled="ids.length !== 1 || openingEditor" @click="openEditor(ids[0], $event)">修改</el-button>
            <el-button type="danger" plain icon="Delete" @click="handleDelete()"
                       v-hasPermi="['system:role:remove']">删除</el-button>
         </template>
         <el-table @row-click="previewYunduRow" ref="roleTable" :data="roleList" max-height="max(300px, calc(100dvh - 260px))"
                   :row-class-name="rowClassName" @selection-change="handleSelectionChange">
            <el-table-column :fixed="isMobile ? 'left' : false" type="selection" width="55" align="center" />
            <el-table-column label="角色编号" prop="roleId" width="120" />
            <el-table-column label="角色名称" prop="roleName" :show-overflow-tooltip="true" width="150" />
            <el-table-column label="权限字符" prop="roleKey" :show-overflow-tooltip="true" width="150" />
            <el-table-column label="显示顺序" prop="roleSort" width="100" />
            <el-table-column label="状态" align="center" width="100">
               <template #default="scope">
                  <el-switch
                     v-model="scope.row.status"
                     :aria-label="`启用角色 ${scope.row.roleName}`"
                     active-value="0"
                     inactive-value="1"
                     :disabled="!canEditRole || scope.row.roleId === 1"
                     @change="handleStatusChange(scope.row)"
                  ></el-switch>
               </template>
            </el-table-column>
            <el-table-column label="创建时间" align="center" prop="createTime">
               <template #default="scope">
                  <span>{{ parseTime(scope.row.createTime) }}</span>
               </template>
            </el-table-column>
            <el-table-column :fixed="isMobile ? 'right' : false" label="操作" align="center" class-name="small-padding fixed-width">
               <template #default="scope">
                 <el-tooltip content="修改" placement="top" v-if="scope.row.roleId !== 1 && canOpenRoleEditor">
                   <el-button link type="primary" icon="Edit" aria-label="修改" @click="openEditor(scope.row.roleId, $event)" />
                 </el-tooltip>
                 <el-tooltip content="删除" placement="top" v-if="scope.row.roleId !== 1">
                   <el-button link type="primary" icon="Delete" aria-label="删除" @click="handleDelete(scope.row)" v-hasPermi="['system:role:remove']" />
                 </el-tooltip>
                 <el-tooltip content="数据权限" placement="top" v-if="scope.row.roleId !== 1 && canOpenRoleEditor">
                   <el-button link type="primary" icon="CircleCheck" aria-label="数据权限" @click="handleDataScope(scope.row, $event)" />
                 </el-tooltip>
                 <el-tooltip content="分配用户" placement="top" v-if="scope.row.roleId !== 1">
                   <el-button link type="primary" icon="User" aria-label="分配用户" @click="handleAuthUser(scope.row)" v-hasPermi="['system:role:edit']" />
                 </el-tooltip>
               </template>
            </el-table-column>
         </el-table>
      </AdminTableState>

      <pagination
         v-show="!loadError && total > 0"
         :total="total"
         :auto-scroll="false"
         v-model:page="queryParams.pageNum"
         v-model:limit="queryParams.pageSize"
         @pagination="handlePageChange"
      />

      <!-- 添加或修改角色配置对话框 -->
      <el-dialog :title="title" v-model="open" width="500px" append-to-body :before-close="beforeEditorClose" @closed="restoreEditorFocus">
         <el-form id="admin-role-form" ref="roleRef" :model="form" :rules="rules" label-width="100px"
                  :disabled="saving" :aria-busy="saving" @submit.prevent="submitForm">
            <el-form-item label="角色名称" prop="roleName">
               <el-input v-model="form.roleName" placeholder="请输入角色名称" />
            </el-form-item>
            <el-form-item prop="roleKey">
               <template #label>
                  <span>
                     <el-tooltip content="控制器中定义的权限字符，如：@PreAuthorize(`@ss.hasRole('admin')`)" placement="top">
                        <el-icon><question-filled /></el-icon>
                     </el-tooltip>
                     权限字符
                  </span>
               </template>
               <el-input v-model="form.roleKey" placeholder="请输入权限字符" />
            </el-form-item>
            <el-form-item label="角色顺序" prop="roleSort">
               <el-input-number v-model="form.roleSort" controls-position="right" :min="0" />
            </el-form-item>
            <el-form-item label="状态">
               <el-radio-group v-model="form.status">
                  <el-radio
                     v-for="dict in sys_normal_disable"
                     :key="dict.value"
                     :value="dict.value"
                  >{{ dict.label }}</el-radio>
               </el-radio-group>
            </el-form-item>
            <el-form-item label="菜单权限">
               <el-checkbox v-model="menuExpand" @change="handleCheckedTreeExpand($event, 'menu')">展开/折叠</el-checkbox>
               <el-checkbox v-model="menuNodeAll" @change="handleCheckedTreeNodeAll($event, 'menu')">全选/全不选</el-checkbox>
               <el-checkbox v-model="form.menuCheckStrictly" @change="handleCheckedTreeConnect($event, 'menu')">父子联动</el-checkbox>
               <el-tree
                  class="tree-border admin-sliding-tree"
                  v-sliding-highlight="roleTreeHighlight"
                  :data="menuOptions"
                  show-checkbox
                  ref="menuRef"
                  node-key="id"
                  :check-strictly="!form.menuCheckStrictly"
                  empty-text="加载中，请稍候"
                  :props="{ label: 'label', children: 'children' }"
               ></el-tree>
            </el-form-item>
            <el-form-item label="备注">
               <el-input v-model="form.remark" type="textarea" placeholder="请输入内容"></el-input>
            </el-form-item>
         </el-form>
         <template #footer>
            <div class="dialog-footer">
               <el-button type="primary" :loading="saving" native-type="submit" form="admin-role-form">确 定</el-button>
               <el-button :disabled="saving" @click="open = false">取 消</el-button>
            </div>
         </template>
      </el-dialog>

      <!-- 分配角色数据权限对话框 -->
      <el-dialog :title="title" v-model="openDataScope" width="500px" append-to-body :before-close="beforeEditorClose" @closed="restoreEditorFocus">
         <el-form id="admin-role-scope-form" :model="form" label-width="80px"
                  :disabled="saving" :aria-busy="saving" @submit.prevent="submitDataScope">
            <el-form-item label="角色名称">
               <el-input v-model="form.roleName" :disabled="true" />
            </el-form-item>
            <el-form-item label="权限字符">
               <el-input v-model="form.roleKey" :disabled="true" />
            </el-form-item>
            <el-form-item label="权限范围">
               <el-select v-model="form.dataScope" @change="dataScopeSelectChange">
                  <el-option
                     v-for="item in dataScopeOptions"
                     :key="item.value"
                     :label="item.label"
                     :value="item.value"
                  ></el-option>
               </el-select>
            </el-form-item>
            <el-form-item label="数据权限" v-show="form.dataScope == 2">
               <el-checkbox v-model="deptExpand" @change="handleCheckedTreeExpand($event, 'dept')">展开/折叠</el-checkbox>
               <el-checkbox v-model="deptNodeAll" @change="handleCheckedTreeNodeAll($event, 'dept')">全选/全不选</el-checkbox>
               <el-checkbox v-model="form.deptCheckStrictly" @change="handleCheckedTreeConnect($event, 'dept')">父子联动</el-checkbox>
               <el-tree
                  class="tree-border admin-sliding-tree"
                  v-sliding-highlight="roleTreeHighlight"
                  :data="deptOptions"
                  show-checkbox
                  default-expand-all
                  ref="deptRef"
                  node-key="id"
                  :check-strictly="!form.deptCheckStrictly"
                  empty-text="加载中，请稍候"
                  :props="{ label: 'label', children: 'children' }"
               ></el-tree>
            </el-form-item>
         </el-form>
         <template #footer>
            <div class="dialog-footer">
               <el-button type="primary" :loading="saving" native-type="submit" form="admin-role-scope-form">确 定</el-button>
               <el-button :disabled="saving" @click="openDataScope = false">取 消</el-button>
            </div>
         </template>
      </el-dialog>
   </div>
</template>

<script setup name="Role">
import { useYunduRows } from '@/layout/components/useYunduRows'
import AdminTableState from '@/components/AdminTableState'
import { addRole, changeRoleStatus, dataScope, delRole, getRole, listRole, updateRole, deptTreeSelect } from "@/api/system/role"
import { roleMenuTreeselect, treeselect as menuTreeselect } from "@/api/system/menu"
import { useDevice } from '@/composables/useDevice'
import { focusFirstInvalidField } from '@/utils/adminForm'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'

const roleTreeHighlight = { items: '.el-tree-node__content', focusWithin: '.el-tree-node' }

const router = useRouter()
const { proxy } = getCurrentInstance()
const canEditRole = computed(() => proxy.$auth.hasPermi('system:role:edit'))
const canOpenRoleEditor = computed(() => canEditRole.value && proxy.$auth.hasPermi('system:role:query'))
const { isMobile } = useDevice()
const { sys_normal_disable } = useDict("sys_normal_disable")

const roleList = ref([])
const open = ref(false)
const openingEditor = ref(false)
const saving = ref(false)
const roleRef = ref(null)
const roleTable = ref(null)
const tableState = ref(null)
let editorTrigger
const loading = ref(true)
const loadError = ref('')
const showSearch = ref(true)
const ids = ref([])
const selectedIds = computed(() => new Set(ids.value))
const total = ref(0)
let listRequest = 0
const title = ref("")
const dateRange = ref([])
const menuOptions = ref([])
const menuExpand = ref(false)
const menuNodeAll = ref(false)
const deptExpand = ref(true)
const deptNodeAll = ref(false)
const deptOptions = ref([])
const openDataScope = ref(false)
const menuRef = ref(null)
const deptRef = ref(null)

/** 数据范围选项*/
const dataScopeOptions = ref([
  { value: "1", label: "全部数据权限" },
  { value: "2", label: "自定数据权限" },
  { value: "3", label: "本部门数据权限" },
  { value: "4", label: "本部门及以下数据权限" },
  { value: "5", label: "仅本人数据权限" }
])

const data = reactive({
  form: {},
  queryParams: {
    pageNum: 1,
    pageSize: 50,
    roleName: undefined,
    roleKey: undefined,
    status: undefined
  },
  rules: {
    roleName: [{ required: true, message: "角色名称不能为空", trigger: "blur" }],
    roleKey: [{ required: true, message: "权限字符不能为空", trigger: "blur" }],
    roleSort: [{ required: true, message: "角色顺序不能为空", trigger: "blur" }]
  },
})

const { queryParams, form, rules } = toRefs(data)

/** 查询角色列表 */
async function getList() {
  const request = ++listRequest
  loading.value = true
  loadError.value = ''
  try {
    const response = await listRole(proxy.addDateRange({ ...queryParams.value }, dateRange.value))
    if (request !== listRequest) return
    roleList.value = response.rows ?? []
    total.value = response.total ?? 0
  } catch {
    if (request === listRequest) loadError.value = '暂时无法加载角色列表'
  } finally {
    if (request === listRequest) loading.value = false
  }
}

/** 搜索按钮操作 */
function handleQuery() {
  queryParams.value.pageNum = 1
  handlePageChange()
}

function handlePageChange() {
  roleTable.value?.setScrollTop(0)
  getList()
}

/** 重置按钮操作 */
function resetQuery() {
  dateRange.value = []
  proxy.resetForm("queryRef")
  handleQuery()
}

/** 删除按钮操作 */
function handleDelete(row) {
  if (!row && !ids.value.length) return
  const roleIds = row?.roleId ?? ids.value
  proxy.$modal.confirm('是否确认删除角色编号为"' + roleIds + '"的数据项?').then(function () {
    return delRole(roleIds)
  }).then(() => {
    getList()
    proxy.$modal.msgSuccess("删除成功")
  }).catch(() => {})
}

/** 导出按钮操作 */
function handleExport() {
  const params = proxy.addDateRange({ ...queryParams.value }, dateRange.value)
  proxy.download("system/role/export", params, `role_${new Date().getTime()}.xlsx`)
}

/** 多选框选中数据 */
function handleSelectionChange(selection) {
  ids.value = selection.map(item => item.roleId)
}

function rowClassName({ row }) {
  return selectedIds.value.has(row.roleId) ? 'admin-table-row--selected' : ''
}

/** 角色状态修改 */
function handleStatusChange(row) {
  let text = row.status === "0" ? "启用" : "停用"
  proxy.$modal.confirm('确认要"' + text + '""' + row.roleName + '"角色吗?').then(function () {
    return changeRoleStatus(row.roleId, row.status)
  }).then(() => {
    proxy.$modal.msgSuccess(text + "成功")
  }).catch(function () {
    row.status = row.status === "0" ? "1" : "0"
  })
}

/** 分配用户 */
function handleAuthUser(row) {
  router.push("/admin/system/role-auth/user/" + row.roleId)
}

/** 所有部门节点数据 */
function getDeptAllCheckedKeys() {
  // 目前被选中的部门节点
  let checkedKeys = deptRef.value.getCheckedKeys()
  // 半选中的部门节点
  let halfCheckedKeys = deptRef.value.getHalfCheckedKeys()
  checkedKeys.unshift.apply(checkedKeys, halfCheckedKeys)
  return checkedKeys
}

/** 重置新增的表单以及其他数据  */
function reset() {
  if (menuRef.value != undefined) {
    menuRef.value.setCheckedKeys([])
  }
  menuExpand.value = false
  menuNodeAll.value = false
  deptExpand.value = true
  deptNodeAll.value = false
  form.value = {
    roleId: undefined,
    roleName: undefined,
    roleKey: undefined,
    roleSort: 0,
    status: "0",
    menuIds: [],
    deptIds: [],
    menuCheckStrictly: true,
    deptCheckStrictly: true,
    remark: undefined
  }
  roleRef.value?.clearValidate()
}

function beginEditor(event) {
  if (open.value || openDataScope.value || openingEditor.value) return false
  editorTrigger = event.currentTarget
  openingEditor.value = true
  return true
}

function endEditor() {
  openingEditor.value = false
  if (!open.value && !openDataScope.value) nextTick(restoreEditorFocus)
}

function beforeEditorClose(done) {
  if (!saving.value) done()
}

function restoreEditorFocus() {
  const target = editorTrigger?.isConnected ? editorTrigger : tableState.value?.$el
  editorTrigger = undefined
  if (target?.isConnected) target.focus({ preventScroll: true })
}

/** 加载角色及菜单权限后打开表单 */
async function openEditor(roleId, event) {
  if (!beginEditor(event)) return
  const currentRoute = router.currentRoute.value
  try {
    const editing = roleId != null
    const [role, menu] = await Promise.all([
      editing ? getRole(roleId) : null,
      editing ? roleMenuTreeselect(roleId) : menuTreeselect()
    ])
    if (router.currentRoute.value !== currentRoute) return
    reset()
    menuOptions.value = (editing ? menu.menus : menu.data) ?? []
    if (editing) {
      form.value = { ...role.data, roleSort: Number(role.data.roleSort) }
    }
    title.value = editing ? "修改角色" : "添加角色"
    open.value = true
    await nextTick()
    for (const key of menu.checkedKeys ?? []) {
      menuRef.value?.setChecked(key, true, false)
    }
  } catch {
    // 请求拦截器已显示错误。
  } finally {
    endEditor()
  }
}

/** 树权限（展开/折叠）*/
function handleCheckedTreeExpand(value, type) {
  if (type == "menu") {
    let treeList = menuOptions.value
    for (let i = 0; i < treeList.length; i++) {
      menuRef.value.store.nodesMap[treeList[i].id].expanded = value
    }
  } else if (type == "dept") {
    let treeList = deptOptions.value
    for (let i = 0; i < treeList.length; i++) {
      deptRef.value.store.nodesMap[treeList[i].id].expanded = value
    }
  }
}

/** 树权限（全选/全不选） */
function handleCheckedTreeNodeAll(value, type) {
  const tree = type === 'menu' ? menuRef.value : deptRef.value
  const options = type === 'menu' ? menuOptions.value : deptOptions.value
  tree?.setCheckedKeys(value ? collectTreeIds(options) : [])
}

function collectTreeIds(nodes) {
  return nodes.flatMap(node => [node.id, ...collectTreeIds(node.children ?? [])])
}

/** 树权限（父子联动） */
function handleCheckedTreeConnect(value, type) {
  if (type == "menu") {
    form.value.menuCheckStrictly = value ? true : false
  } else if (type == "dept") {
    form.value.deptCheckStrictly = value ? true : false
  }
}

/** 所有菜单节点数据 */
function getMenuAllCheckedKeys() {
  // 目前被选中的菜单节点
  let checkedKeys = menuRef.value.getCheckedKeys()
  // 半选中的菜单节点
  let halfCheckedKeys = menuRef.value.getHalfCheckedKeys()
  checkedKeys.unshift.apply(checkedKeys, halfCheckedKeys)
  return checkedKeys
}

/** 提交按钮 */
async function submitForm() {
  if (saving.value || openingEditor.value || !roleRef.value) return
  saving.value = true
  try {
    const result = await roleRef.value.validate().catch(fields => fields)
    if (result !== true) {
      saving.value = false
      await focusFirstInvalidField(roleRef.value, result)
      return
    }
    const editing = form.value.roleId != null
    const data = { ...form.value, menuIds: getMenuAllCheckedKeys() }
    await (editing ? updateRole(data) : addRole(data))
    proxy.$modal.msgSuccess(editing ? "修改成功" : "新增成功")
    open.value = false
    getList()
  } catch {
    // 请求拦截器已显示错误，保留表单以便重试。
  } finally {
    saving.value = false
  }
}

/** 选择角色权限范围触发 */
function dataScopeSelectChange(value) {
  if (value !== "2") {
    deptRef.value.setCheckedKeys([])
  }
}

/** 分配数据权限操作 */
async function handleDataScope(row, event) {
  if (!beginEditor(event)) return
  const currentRoute = router.currentRoute.value
  try {
    const [role, tree] = await Promise.all([getRole(row.roleId), deptTreeSelect(row.roleId)])
    if (router.currentRoute.value !== currentRoute) return
    reset()
    form.value = role.data
    deptOptions.value = tree.depts ?? []
    title.value = "分配数据权限"
    openDataScope.value = true
    await nextTick()
    deptRef.value?.setCheckedKeys(tree.checkedKeys ?? [])
  } catch {
    // 请求拦截器已显示错误。
  } finally {
    endEditor()
  }
}

/** 提交按钮（数据权限） */
async function submitDataScope() {
  if (saving.value || openingEditor.value || form.value.roleId == null) return
  saving.value = true
  try {
    await dataScope({ ...form.value, deptIds: getDeptAllCheckedKeys() })
    proxy.$modal.msgSuccess("修改成功")
    openDataScope.value = false
    getList()
  } catch {
    // 请求拦截器已显示错误，保留表单以便重试。
  } finally {
    saving.value = false
  }
}

getList()

const previewYunduRow = useYunduRows({
  rows: () => roleList.value,
  fields: { 角色编号: 'roleId', 角色名称: 'roleName', 权限字符: 'roleKey', 顺序: 'roleSort', 状态: row => row.status === '0' ? '正常' : '停用', 创建时间: 'createTime' },
})
</script>

<style scoped>
@media (max-width: 991px) {
   .role-query :deep(.el-form-item) {
      margin-inline-end: 0;
   }
}
</style>
