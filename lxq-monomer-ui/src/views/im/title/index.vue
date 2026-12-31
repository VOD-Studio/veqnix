<template>
  <div class="app-container im-title-admin">
    <el-tabs v-model="tab">
      <el-tab-pane name="directory" label="头衔目录">
        <el-form :inline="true" :model="directoryQuery" @submit.prevent="searchDirectory">
          <el-form-item label="头衔">
            <el-input v-model="directoryQuery.keyword" clearable maxlength="32" placeholder="搜索头衔编码或名称" />
          </el-form-item>
          <el-form-item>
            <el-button type="primary" icon="Search" native-type="submit">搜索</el-button>
            <el-button icon="Refresh" @click="resetDirectory">重置</el-button>
          </el-form-item>
          <el-form-item>
            <el-button v-hasPermi="['im:title:add']" type="primary" plain icon="Plus" @click="openEditor()">
              新增头衔
            </el-button>
          </el-form-item>
        </el-form>

        <el-table v-loading="directoryLoading" :data="directory" row-key="titleCode"
                  :empty-text="directoryFailed ? '头衔加载失败，请重试' : '暂无头衔'">
          <el-table-column label="头衔" min-width="230">
            <template #default="{ row }"><ImTitleStrip :titles="[row]" :max="1" /></template>
          </el-table-column>
          <el-table-column label="编码" prop="titleCode" min-width="130" show-overflow-tooltip />
          <el-table-column label="配色" prop="colorKey" width="86" />
          <el-table-column label="图标" min-width="106">
            <template #default="{ row }">
              <span class="title-admin-icon"><AppIcon :name="row.iconKey" :size="14" /> {{ row.iconKey }}</span>
            </template>
          </el-table-column>
          <el-table-column label="排序" prop="sortNo" width="72" align="center" />
          <el-table-column label="状态" width="88">
            <template #default="{ row }">
              <el-tag :type="row.status === 0 ? 'success' : 'info'" size="small" effect="plain">
                {{ row.status === 0 ? '启用' : '停用' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="描述" prop="description" min-width="165" show-overflow-tooltip />
          <el-table-column v-if="canEdit || canRemove" label="操作" width="118">
            <template #default="{ row }">
              <el-button v-hasPermi="['im:title:edit']" link type="primary" @click="openEditor(row)">编辑</el-button>
              <el-button v-hasPermi="['im:title:remove']" link type="danger" :disabled="deleting"
                         @click="removeTitle(row)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>
        <pagination v-show="directoryTotal > 0" v-model:page="directoryQuery.pageNum"
                    v-model:limit="directoryQuery.pageSize" :total="directoryTotal" @pagination="loadDirectory" />
      </el-tab-pane>

      <el-tab-pane v-if="canGrant" name="grants" label="授予管理" lazy>
        <p class="title-admin-help">
          最多佩戴 3 枚，授予数量不限。撤销后，用户重新进入会话或刷新页面后不再展示。
        </p>
        <div class="title-grants-layout">
          <section aria-label="选择授予对象" class="title-grants-users">
            <el-form :inline="true" :model="userQuery" @submit.prevent="searchUsers">
              <el-form-item label="用户">
                <el-input v-model="userQuery.keyword" clearable maxlength="32" placeholder="搜索昵称或账号" />
              </el-form-item>
              <el-form-item>
                <el-button type="primary" icon="Search" native-type="submit">搜索用户</el-button>
              </el-form-item>
            </el-form>
            <ul v-loading="userLoading" class="title-grants-user-list">
              <li v-for="user in users" :key="user.userId">
                <button type="button" class="title-grants-user" :aria-pressed="selectedUser?.userId === user.userId"
                        :aria-label="`选择用户 ${user.nickName || user.userName} (${user.userName})`"
                        :disabled="Boolean(mutatingCode)" @click="selectUser(user)">
                  <el-avatar :src="user.avatar ? adminAvatar(user.avatar) : undefined" :size="32">
                    {{ (user.nickName || user.userName || '用户').slice(0, 1) }}
                  </el-avatar>
                  <span class="title-grants-user__label">
                    <strong>{{ user.nickName || user.userName }}</strong>
                    <small>{{ user.userName }}</small>
                  </span>
                </button>
              </li>
            </ul>
            <el-empty v-if="!userLoading && !users.length" :image-size="48"
                      :description="userFailed ? '用户加载失败，请重试' : '没有匹配的用户'" />
            <pagination v-show="userTotal > 0" v-model:page="userQuery.pageNum" v-model:limit="userQuery.pageSize"
                        :total="userTotal" layout="prev, pager, next" :auto-scroll="false"
                        @pagination="loadUsers" />
          </section>

          <section aria-label="管理用户头衔" class="title-grant-panel">
            <el-empty v-if="!selectedUser" :image-size="56" description="选择用户后管理头衔" />
            <template v-else>
              <header class="title-grant-panel__header">
                <h3><YunduAvatar :src="selectedUser.avatar" :name="selectedUser.nickName || selectedUser.userName" :account="selectedUser.userName" /> {{ selectedUser.nickName || selectedUser.userName }}</h3>
                <span v-if="grantsReady">已授予 {{ heldTitles.length }} 枚</span>
              </header>
              <div v-if="grantError || grantCatalogError" class="title-grant-panel__notice" role="alert">
                <span>{{ grantError || grantCatalogError }}</span>
                <el-button link type="primary" @click="refreshSelectedUser">重试</el-button>
              </div>
              <div v-loading="grantLoading || grantCatalogLoading" class="title-grant-panel__body">
                <el-empty v-if="grantsReady && grantCatalogReady && !grantTitlesForGrid.length" :image-size="48"
                          description="暂无头衔" />
                <ul class="title-grant-grid">
                  <li v-for="title in grantTitlesForGrid" :key="title.titleCode"
                      :class="{ 'is-held': heldCodes.has(title.titleCode) }">
                    <ImTitleStrip :titles="[title]" :max="1" />
                    <small v-if="heldCodes.has(title.titleCode) || title.status !== 0">
                      {{ heldCodes.has(title.titleCode) ? '已持有' : '' }}
                      {{ title.status !== 0 ? '停用' : '' }}
                    </small>
                    <el-button v-hasPermi="['im:title:grant']" link
                               :type="heldCodes.has(title.titleCode) ? 'danger' : 'primary'"
                               :loading="mutatingCode === title.titleCode"
                               :disabled="!grantsReady || !grantCatalogReady || Boolean(mutatingCode) ||
                                 (title.status !== 0 && !heldCodes.has(title.titleCode))"
                               :aria-label="`${heldCodes.has(title.titleCode) ? '撤销' : '授予'} ${title.titleName}`"
                               @click="toggleGrant(title)">
                      {{ heldCodes.has(title.titleCode) ? '撤销' : '授予' }}
                    </el-button>
                  </li>
                </ul>
              </div>
            </template>
          </section>
        </div>
      </el-tab-pane>
    </el-tabs>

    <el-dialog v-model="editorOpen" :title="editing ? '编辑头衔' : '新增头衔'" width="min(520px, 94vw)"
               :close-on-click-modal="!saving" :close-on-press-escape="!saving" :show-close="!saving"
               destroy-on-close @opened="editorRef?.clearValidate()">
      <el-form ref="editorRef" :model="editor" :rules="editorRules" label-width="68px" @submit.prevent="saveTitle">
        <el-form-item label="编码" prop="titleCode">
          <el-input v-model.trim="editor.titleCode" maxlength="32" :readonly="editing"
                    placeholder="例如 community-helper" />
        </el-form-item>
        <el-form-item label="名称" prop="titleName"><el-input v-model.trim="editor.titleName" /></el-form-item>
        <el-form-item label="配色" prop="colorKey">
          <el-select v-model="editor.colorKey" placeholder="选择配色">
            <el-option v-for="color in titleColorKeys" :key="color" :label="color" :value="color" />
          </el-select>
        </el-form-item>
        <el-form-item label="图标" prop="iconKey">
          <el-select v-model="editor.iconKey" placeholder="选择图标">
            <el-option v-for="icon in titleIconKeys" :key="icon" :label="icon" :value="icon">
              <span class="title-admin-icon"><AppIcon :name="icon" :size="16" /> {{ icon }}</span>
            </el-option>
          </el-select>
        </el-form-item>
        <el-form-item label="排序" prop="sortNo">
          <el-input-number v-model="editor.sortNo" :min="0" :max="9999" :precision="0" />
        </el-form-item>
        <el-form-item label="状态" prop="status">
          <el-radio-group v-model="editor.status">
            <el-radio :value="0">启用</el-radio><el-radio :value="1">停用</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="描述" prop="description">
          <el-input v-model.trim="editor.description" type="textarea" :rows="3" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button :disabled="saving" @click="editorOpen = false">取消</el-button>
        <el-button v-if="!editing" v-hasPermi="['im:title:add']" type="primary" :loading="saving"
                   @click="saveTitle">确定</el-button>
        <el-button v-else v-hasPermi="['im:title:edit']" type="primary" :loading="saving"
                   @click="saveTitle">确定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import YunduAvatar from '@/layout/components/YunduAvatar.vue'
import { computed, onMounted, reactive, ref, shallowRef, watch } from 'vue'
import { addTitle, delTitle, grantTitles, listTitles, listUserGrants, revokeTitle, searchTitleUsers, updateTitle } from '@/api/im/title'
import auth from '@/plugins/auth'
import modal from '@/plugins/modal'
import { titleColorKeys, titleIconKeys } from '@/screen/entities/im/appearance'
import ImTitleStrip from '@/screen/features/im/ImTitleStrip.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import { adminAvatar } from '@/utils/adminImage'

const tab = ref('directory')
const canEdit = computed(() => auth.hasPermi('im:title:edit'))
const canRemove = computed(() => auth.hasPermi('im:title:remove'))
const canGrant = computed(() => auth.hasPermi('im:title:grant'))

const directoryQuery = reactive({ keyword: '', pageNum: 1, pageSize: 10 })
const directory = shallowRef([])
const directoryTotal = ref(0)
const directoryLoading = ref(false)
const directoryFailed = ref(false)
let directoryRequest = 0

const userQuery = reactive({ keyword: '', pageNum: 1, pageSize: 12 })
const users = shallowRef([])
const userTotal = ref(0)
const userLoading = ref(false)
const userFailed = ref(false)
let userRequest = 0

const selectedUser = shallowRef(null)
const heldTitles = shallowRef([])
const grantCatalog = shallowRef([])
const grantsReady = ref(false)
const grantCatalogReady = ref(false)
const grantLoading = ref(false)
const grantCatalogLoading = ref(false)
const grantError = ref('')
const grantCatalogError = ref('')
const mutatingCode = ref('')
let grantRequest = 0
let grantCatalogRequest = 0

const heldCodes = computed(() => new Set(heldTitles.value.map((title) => title.titleCode)))
const grantTitlesForGrid = computed(() => {
  const byCode = new Map([...grantCatalog.value, ...heldTitles.value].map((title) => [title.titleCode, title]))
  return [...byCode.values()].sort((a, b) => a.sortNo - b.sortNo || a.titleCode.localeCompare(b.titleCode))
})

const editorOpen = ref(false)
const editorRef = ref()
const editing = ref(false)
const saving = ref(false)
const deleting = ref(false)
const defaults = { titleCode: '', titleName: '', colorKey: 'gold', iconKey: 'star', sortNo: 0, status: 0, description: '' }
const editor = reactive({ ...defaults })
const editorRules = {
  titleCode: [
    { required: true, pattern: /^[a-z][a-z0-9-]{1,31}$/, message: '请输入 2 至 32 位小写编码，以字母开头', trigger: 'blur' }
  ],
  titleName: [
    { required: true, message: '请输入头衔名称', trigger: 'blur' },
    {
      validator: (_rule, value, done) => [...value].length <= 20 ? done() : done(new Error('名称不能超过 20 个字符')),
      trigger: 'blur'
    }
  ],
  description: [{
    validator: (_rule, value, done) => [...value].length <= 120 ? done() : done(new Error('描述不能超过 120 个字符')),
    trigger: 'blur'
  }],
  sortNo: [{ required: true, type: 'integer', min: 0, max: 9999, message: '排序须为 0 至 9999 的整数', trigger: 'change' }]
}

async function loadDirectory() {
  const request = ++directoryRequest
  directoryLoading.value = true
  directoryFailed.value = false
  try {
    const { data } = await listTitles({ ...directoryQuery })
    if (request !== directoryRequest) return
    directory.value = data.records
    directoryTotal.value = data.total
  } catch {
    if (request !== directoryRequest) return
    directory.value = []
    directoryTotal.value = 0
    directoryFailed.value = true
  } finally {
    if (request === directoryRequest) directoryLoading.value = false
  }
}

function searchDirectory() {
  directoryQuery.pageNum = 1
  loadDirectory()
}

function resetDirectory() {
  directoryQuery.keyword = ''
  searchDirectory()
}

async function loadUsers() {
  const request = ++userRequest
  userLoading.value = true
  userFailed.value = false
  try {
    const { data } = await searchTitleUsers({ ...userQuery })
    if (request !== userRequest) return
    users.value = data.records
    userTotal.value = data.total
  } catch {
    if (request !== userRequest) return
    users.value = []
    userTotal.value = 0
    userFailed.value = true
  } finally {
    if (request === userRequest) userLoading.value = false
  }
}

function searchUsers() {
  userQuery.pageNum = 1
  loadUsers()
}

async function loadGrantCatalog() {
  const request = ++grantCatalogRequest
  grantCatalogLoading.value = true
  grantCatalogReady.value = false
  grantCatalogError.value = ''
  const pageSize = 100
  try {
    const { data: firstPage } = await listTitles({ pageNum: 1, pageSize })
    const remainingPages = Array.from({ length: Math.max(0, Math.ceil(firstPage.total / pageSize) - 1) },
      (_, index) => listTitles({ pageNum: index + 2, pageSize }))
    const remaining = await Promise.all(remainingPages)
    if (request !== grantCatalogRequest) return
    grantCatalog.value = firstPage.records.concat(remaining.flatMap(({ data }) => data.records))
    grantCatalogReady.value = true
  } catch {
    if (request === grantCatalogRequest) grantCatalogError.value = '头衔目录加载失败'
  } finally {
    if (request === grantCatalogRequest) grantCatalogLoading.value = false
  }
}

async function loadGrants(userId) {
  const request = ++grantRequest
  grantLoading.value = true
  grantsReady.value = false
  grantError.value = ''
  try {
    const { data } = await listUserGrants(userId)
    if (request !== grantRequest) return
    heldTitles.value = data
    grantsReady.value = true
  } catch {
    if (request === grantRequest) grantError.value = '已授予头衔加载失败'
  } finally {
    if (request === grantRequest) grantLoading.value = false
  }
}

function selectUser(user) {
  selectedUser.value = user
  heldTitles.value = []
  refreshSelectedUser()
}

function refreshSelectedUser() {
  if (!selectedUser.value) return
  loadGrants(selectedUser.value.userId)
  if (!grantCatalogReady.value && !grantCatalogLoading.value) loadGrantCatalog()
}

async function toggleGrant(title) {
  const userId = selectedUser.value?.userId
  if (!userId || mutatingCode.value || !grantsReady.value || !grantCatalogReady.value) return
  const code = title.titleCode
  const revoke = heldCodes.value.has(code)
  if (!revoke && title.status !== 0) return
  mutatingCode.value = code
  try {
    if (revoke) await revokeTitle(userId, code)
    else await grantTitles(userId, [code])
    modal.msgSuccess(revoke ? '头衔已撤销' : '头衔已授予')
    if (selectedUser.value?.userId === userId) await loadGrants(userId)
  } catch {
    // 通用请求层提示失败并保留当前授予状态。
  } finally {
    mutatingCode.value = ''
  }
}

function openEditor(row) {
  editing.value = Boolean(row)
  for (const key of Object.keys(defaults)) editor[key] = row?.[key] ?? defaults[key]
  editorOpen.value = true
}

async function saveTitle() {
  if (saving.value) return
  saving.value = true
  try {
    if (!await editorRef.value.validate().catch(() => false)) return
    if (editing.value) await updateTitle(editor.titleCode, { ...editor })
    else await addTitle({ ...editor })
    modal.msgSuccess(editing.value ? '头衔已更新' : '头衔已新增')
    editorOpen.value = false
    grantCatalogReady.value = false
    await loadDirectory()
  } catch {
    // 请求失败时保留表单供修改和重试。
  } finally {
    saving.value = false
  }
}

async function removeTitle(row) {
  if (deleting.value) return
  deleting.value = true
  try {
    await modal.confirm(`确认删除头衔“${row.titleName}”？删除后已授予记录一并移除，用户下次刷新或进入会话后不再展示。`)
    await delTitle(row.titleCode)
    modal.msgSuccess('头衔已删除')
    grantCatalogReady.value = false
    if (directory.value.length === 1 && directoryQuery.pageNum > 1) directoryQuery.pageNum--
    await loadDirectory()
  } catch {
    // 取消确认或删除失败时保留目录。
  } finally {
    deleting.value = false
  }
}

watch(tab, (value) => {
  if (value !== 'grants') return
  loadUsers()
  loadGrantCatalog()
  if (selectedUser.value) loadGrants(selectedUser.value.userId)
})
onMounted(loadDirectory)
</script>

<style scoped>
.title-admin-icon {
  display: inline-flex;
  align-items: center;
  gap: 5px;
}

.title-admin-help {
  margin: 0 0 16px;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}

.title-grants-layout {
  display: grid;
  grid-template-columns: minmax(270px, 1fr) minmax(0, 2fr);
  align-items: start;
  gap: 16px;
}

.title-grants-users,
.title-grant-panel {
  min-width: 0;
  padding: 12px;
  border: 1px solid var(--el-border-color-light);
  border-radius: var(--el-border-radius-base);
}

.title-grants-user-list,
.title-grant-grid {
  display: grid;
  gap: 6px;
  padding: 0;
  margin: 0;
  list-style: none;
}

.title-grants-user {
  display: flex;
  width: 100%;
  min-height: 48px;
  align-items: center;
  gap: 9px;
  padding: 5px 8px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: var(--el-border-radius-base);
  background: var(--el-bg-color);
  color: var(--el-text-color-primary);
  cursor: pointer;
  text-align: start;
}

.title-grants-user :deep(.el-avatar) { flex: none; }
.title-grants-user:enabled:hover,
.title-grants-user[aria-pressed='true'] { border-color: var(--el-color-primary); }
.title-grants-user[aria-pressed='true'] { background: var(--el-color-primary-light-9); }
.title-grants-user:disabled { cursor: wait; }

.title-grants-user__label { display: grid; min-width: 0; gap: 3px; }
.title-grants-user__label strong,
.title-grants-user__label small { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.title-grants-user__label small,
.title-grant-panel__header span,
.title-grant-grid small { color: var(--el-text-color-secondary); font-size: 11px; }

.title-grant-panel__header {
  display: flex;
  align-items: baseline;
  gap: 9px;
  margin-bottom: 12px;
}
.title-grant-panel__header h3 { margin: 0; font-size: 14px; overflow-wrap: anywhere; }
.title-grant-panel__notice { margin-bottom: 8px; color: var(--el-color-danger); }
.title-grant-panel__body { min-height: 38px; }

.title-grant-grid { grid-template-columns: repeat(auto-fit, minmax(min(100%, 220px), 1fr)); }
.title-grant-grid li {
  display: flex;
  min-width: 0;
  min-height: 40px;
  align-items: center;
  flex-wrap: wrap;
  gap: 3px 5px;
  padding: 4px 6px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: var(--el-border-radius-base);
}
.title-grant-grid li.is-held {
  border-color: var(--el-color-primary-light-5);
  background: var(--el-color-primary-light-9);
}
.title-grant-grid .el-button { margin-inline-start: auto; }

@media (max-width: 820px) {
  .title-grants-layout { grid-template-columns: minmax(0, 1fr); }
}
</style>
