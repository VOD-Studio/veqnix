<template>
  <div class="app-container game-quick-admin">
    <el-form ref="queryRef" :model="queryParams" :inline="true" @submit.prevent>
      <el-form-item label="所属游戏" prop="gameType">
        <el-select v-model="queryParams.gameType" placeholder="全部游戏" clearable style="width: 150px"
                   @change="handleQuery">
          <el-option v-for="game in gameOptions" :key="game.value" :label="game.label" :value="game.value" />
        </el-select>
      </el-form-item>
      <el-form-item label="消息内容" prop="content">
        <el-input v-model="queryParams.content" placeholder="输入常用语关键词" clearable style="width: 240px"
                  @keyup.enter="handleQuery" />
      </el-form-item>
      <el-form-item label="状态" prop="enabled">
        <el-select v-model="queryParams.enabled" placeholder="全部" clearable style="width: 110px"
                   @change="handleQuery">
          <el-option label="启用" :value="1" />
          <el-option label="停用" :value="0" />
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-button type="primary" icon="Search" @click="handleQuery">搜索</el-button>
        <el-button icon="Refresh" @click="resetQuery">重置</el-button>
      </el-form-item>
    </el-form>

    <el-row :gutter="10" class="mb8">
      <el-col :span="1.5">
        <el-button v-hasPermi="['game:quick:add']" type="primary" plain icon="Plus" @click="handleAdd">
          新增
        </el-button>
      </el-col>
      <el-col :span="1.5">
        <el-button v-hasPermi="['game:quick:remove']" type="danger" plain icon="Delete"
                   :disabled="!selectedIds.length" @click="handleDelete()">
          删除
        </el-button>
      </el-col>
      <el-col :span="1.5" class="game-quick-admin__summary">
        斗地主和牛马杀分别配置，房间中只展示当前游戏已启用的内容
      </el-col>
    </el-row>

    <el-table v-loading="loading" :data="messageList" row-key="id" @selection-change="handleSelectionChange">
      <el-table-column type="selection" width="50" align="center" />
      <el-table-column label="编号" prop="id" width="80" align="center" />
      <el-table-column label="所属游戏" width="120" align="center">
        <template #default="{ row }">
          <el-tag :type="row.gameType === 'ddz' ? 'warning' : 'danger'" effect="plain">
            {{ row.gameName || gameLabel(row.gameType) }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="快捷消息" prop="content" min-width="320" show-overflow-tooltip />
      <el-table-column label="排序" prop="sort" width="90" align="center" />
      <el-table-column label="状态" width="90" align="center">
        <template #default="{ row }">
          <el-tag :type="row.enabled === 1 ? 'success' : 'info'">
            {{ row.enabled === 1 ? '启用' : '停用' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="更新时间" width="170" align="center">
        <template #default="{ row }">{{ parseTime(row.updateTime || row.createTime) }}</template>
      </el-table-column>
      <el-table-column label="操作" width="160" align="center" fixed="right">
        <template #default="{ row }">
          <el-button v-hasPermi="['game:quick:edit']" link type="primary" icon="Edit" @click="handleEdit(row)">
            修改
          </el-button>
          <el-button v-hasPermi="['game:quick:remove']" link type="danger" icon="Delete"
                     @click="handleDelete(row)">
            删除
          </el-button>
        </template>
      </el-table-column>
    </el-table>

    <pagination v-show="total > 0" v-model:page="queryParams.pageNum" v-model:limit="queryParams.pageSize"
                :total="total" @pagination="getList" />

    <el-dialog v-model="dialogVisible" :title="form.id ? '修改快捷消息' : '新增快捷消息'"
               width="min(560px, 94%)" append-to-body>
      <el-form ref="messageFormRef" :model="form" :rules="rules" label-width="90px">
        <el-form-item label="所属游戏" prop="gameType">
          <el-select v-model="form.gameType" placeholder="请选择游戏" style="width: 100%">
            <el-option v-for="game in gameOptions" :key="game.value" :label="game.label" :value="game.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="消息内容" prop="content">
          <el-input v-model="form.content" type="textarea" :rows="3" maxlength="200" show-word-limit
                    placeholder="玩家点击后会直接发送这条消息" />
        </el-form-item>
        <el-form-item label="展示排序" prop="sort">
          <el-input-number v-model="form.sort" :min="0" :max="9999" controls-position="right" />
          <span class="game-quick-admin__tip">数值越小越靠前</span>
        </el-form-item>
        <el-form-item label="是否启用" prop="enabled">
          <el-switch v-model="form.enabled" :active-value="1" :inactive-value="0"
                     active-text="启用" inactive-text="停用" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitForm">确定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup name="GameQuickMessage">
import feedback from '@/utils/feedback'
import { ElMessageBox } from 'element-plus'
import {
  addGameQuickMessage,
  deleteGameQuickMessages,
  listGameQuickMessages,
  updateGameQuickMessage
} from '@/api/game/quickmessage'

const { proxy } = getCurrentInstance()
const { parseTime } = proxy

const gameOptions = [
  { label: '斗地主', value: 'ddz' },
  { label: '牛马杀', value: 'nms' },
  { label: '红中麻将', value: 'mahjong' },
  { label: '狼人杀', value: 'werewolf' }
]

const loading = ref(false)
const submitting = ref(false)
const messageList = ref([])
const total = ref(0)
const selectedIds = ref([])
const dialogVisible = ref(false)
const queryRef = ref(null)
const messageFormRef = ref(null)
const form = ref(defaultForm())
const queryParams = reactive({
  pageNum: 1,
  pageSize: 10,
  gameType: undefined,
  content: undefined,
  enabled: undefined
})

const rules = {
  gameType: [{ required: true, message: '请选择所属游戏', trigger: 'change' }],
  content: [
    { required: true, message: '请输入快捷消息', trigger: 'blur' },
    { max: 200, message: '快捷消息不能超过 200 个字符', trigger: 'blur' }
  ]
}

onMounted(getList)

function defaultForm() {
  return { id: undefined, gameType: 'ddz', content: '', sort: 10, enabled: 1 }
}

function gameLabel(gameType) {
  return gameOptions.find((game) => game.value === gameType)?.label || gameType
}

async function getList() {
  loading.value = true
  try {
    const response = await listGameQuickMessages(queryParams)
    messageList.value = response.data?.records || []
    total.value = Number(response.data?.total || 0)
  } finally {
    loading.value = false
  }
}

function handleQuery() {
  queryParams.pageNum = 1
  getList()
}

function resetQuery() {
  queryRef.value?.resetFields()
  queryParams.pageNum = 1
  getList()
}

function handleSelectionChange(selection) {
  selectedIds.value = selection.map((item) => item.id)
}

function handleAdd() {
  form.value = defaultForm()
  dialogVisible.value = true
  nextTick(() => messageFormRef.value?.clearValidate())
}

function handleEdit(row) {
  form.value = {
    id: row.id,
    gameType: row.gameType,
    content: row.content,
    sort: row.sort ?? 0,
    enabled: row.enabled ?? 1
  }
  dialogVisible.value = true
  nextTick(() => messageFormRef.value?.clearValidate())
}

async function submitForm() {
  await messageFormRef.value?.validate()
  const payload = {
    gameType: form.value.gameType,
    content: form.value.content.trim(),
    sort: form.value.sort,
    enabled: form.value.enabled
  }
  submitting.value = true
  try {
    if (form.value.id) {
      await updateGameQuickMessage(form.value.id, payload)
    } else {
      await addGameQuickMessage(payload)
    }
    feedback.success('保存成功')
    dialogVisible.value = false
    await getList()
  } finally {
    submitting.value = false
  }
}

function handleDelete(row) {
  const ids = row ? [row.id] : selectedIds.value
  if (!ids.length) return
  ElMessageBox.confirm(`确认删除选中的 ${ids.length} 条快捷消息吗？`, '删除确认', {
    type: 'warning',
    confirmButtonText: '删除',
    cancelButtonText: '取消'
  }).then(async () => {
    await deleteGameQuickMessages(ids.join(','))
    feedback.success('删除成功')
    if (messageList.value.length === ids.length && queryParams.pageNum > 1) {
      queryParams.pageNum -= 1
    }
    await getList()
  }).catch(() => {})
}
</script>

<style scoped>
.game-quick-admin__summary {
  display:flex;
  align-items:center;
  width:auto;
  color:var(--el-text-color-secondary);
  font-size:13px;
  line-height:32px;
}
.game-quick-admin__tip { margin-left:12px;color:var(--el-text-color-secondary);font-size:12px; }
</style>
