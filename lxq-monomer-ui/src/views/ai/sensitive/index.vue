<template>
  <div class="app-container">
    <el-form :inline="true" @submit.prevent>
      <el-form-item label="敏感词">
        <el-input v-model="queryParams.word" placeholder="敏感词" clearable style="width: 180px" @keyup.enter="handleQuery" />
      </el-form-item>
      <el-form-item label="状态">
        <el-select v-model="queryParams.status" placeholder="全部" clearable style="width: 110px">
          <el-option label="启用" value="0" />
          <el-option label="停用" value="1" />
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-button type="primary" icon="Search" @click="handleQuery">搜索</el-button>
        <el-button icon="Refresh" @click="resetQuery">重置</el-button>
      </el-form-item>
    </el-form>

    <!-- 操作按钮独立一行 -->
    <el-row :gutter="10" class="mb8">
      <el-col :span="1.5">
        <el-button v-hasPermi="['ai:sensitive:add']" type="primary" plain icon="Plus" @click="handleAdd">新增</el-button>
      </el-col>
      <el-col :span="1.5">
        <el-button v-hasPermi="['ai:sensitive:remove']" type="danger" plain icon="Delete"
                   :disabled="multiple" @click="handleDelete()">删除</el-button>
      </el-col>
    </el-row>

    <el-table v-loading="loading" :data="wordList" @selection-change="handleSelectionChange">
      <el-table-column type="selection" :fixed="isMobile ? 'left' : false" width="50" />
      <el-table-column label="编号" prop="id" width="80" />
      <el-table-column label="敏感词" prop="word" />
      <el-table-column label="备注" prop="remark" :show-overflow-tooltip="true" />
      <el-table-column label="状态" width="90">
        <template #default="{ row }">
          <el-tag :type="row.status === '0' ? 'success' : 'info'">{{ row.status === '0' ? '启用' : '停用' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="创建时间" prop="createTime" width="170">
        <template #default="{ row }">{{ parseTime(row.createTime) }}</template>
      </el-table-column>
      <el-table-column :fixed="isMobile ? 'right' : false" label="操作" width="150">
        <template #default="{ row }">
          <el-button v-hasPermi="['ai:sensitive:edit']" link type="primary" icon="Edit" @click="handleEdit(row)">修改</el-button>
          <el-button v-hasPermi="['ai:sensitive:remove']" link type="danger" icon="Delete" @click="handleDelete(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>
    <pagination v-show="total > 0" :total="total" v-model:page="queryParams.pageNum"
                v-model:limit="queryParams.pageSize" @pagination="getList" />

    <el-dialog v-model="dialogVisible" :title="form.id ? '修改敏感词' : '新增敏感词'" width="min(480px, 94%)">
      <el-form :model="form" label-width="80px">
        <el-form-item label="敏感词" required><el-input v-model="form.word" maxlength="128" /></el-form-item>
        <el-form-item label="状态">
          <el-radio-group v-model="form.status">
            <el-radio value="0">启用</el-radio>
            <el-radio value="1">停用</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="备注"><el-input v-model="form.remark" type="textarea" :rows="2" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取 消</el-button>
        <el-button type="primary" @click="submitForm">确 定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup name="AiSensitive">
import feedback from '@/utils/feedback'
import { listSensitiveWord, addSensitiveWord, updateSensitiveWord, delSensitiveWord } from '@/api/ai/sensitive'
import { ElMessageBox } from 'element-plus'
import { useDevice } from '@/composables/useDevice'

const { isMobile } = useDevice()

const loading = ref(false)
const wordList = ref([])
const total = ref(0)
const ids = ref([])
const multiple = ref(true)
const dialogVisible = ref(false)
const form = ref({})
const queryParams = reactive({ pageNum: 1, pageSize: 10, word: undefined, status: undefined })

onMounted(getList)

async function getList() {
  loading.value = true
  try {
    const res = await listSensitiveWord(queryParams)
    wordList.value = res.rows
    total.value = res.total
  } finally {
    loading.value = false
  }
}

function handleQuery() { queryParams.pageNum = 1; getList() }
function resetQuery() { queryParams.word = undefined; queryParams.status = undefined; handleQuery() }
function handleSelectionChange(selection) {
  ids.value = selection.map(i => i.id)
  multiple.value = !selection.length
}

function handleAdd() {
  form.value = { word: '', status: '0', remark: '' }
  dialogVisible.value = true
}

function handleEdit(row) {
  form.value = { ...row }
  dialogVisible.value = true
}

async function submitForm() {
  if (!form.value.word || !form.value.word.trim()) {
    feedback.warning('敏感词不能为空')
    return
  }
  if (form.value.id) {
    await updateSensitiveWord(form.value)
  } else {
    await addSensitiveWord(form.value)
  }
  feedback.success('保存成功')
  dialogVisible.value = false
  getList()
}

function handleDelete(row) {
  const delIds = row ? [row.id] : ids.value
  ElMessageBox.confirm(`确认删除 ${delIds.length} 个敏感词？`, '提示', { type: 'warning' }).then(async () => {
    await delSensitiveWord(delIds.join(','))
    feedback.success('删除成功')
    getList()
  })
}
</script>
