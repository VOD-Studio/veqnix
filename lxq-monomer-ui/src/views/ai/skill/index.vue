<template>
  <div class="app-container">
    <el-form :inline="true" @submit.prevent>
      <el-form-item label="名称">
        <el-input v-model="queryParams.name" placeholder="技能名称" clearable style="width: 180px" @keyup.enter="handleQuery" />
      </el-form-item>
      <el-form-item label="类型">
        <el-select v-model="queryParams.type" placeholder="全部" clearable style="width: 120px">
          <el-option label="用户级" value="USER" />
          <el-option label="全局级" value="GLOBAL" />
        </el-select>
      </el-form-item>
      <el-form-item label="用户ID">
        <el-input v-model="queryParams.userId" placeholder="归属用户" clearable style="width: 120px" @keyup.enter="handleQuery" />
      </el-form-item>
      <el-form-item>
        <el-button type="primary" icon="Search" @click="handleQuery">搜索</el-button>
        <el-button icon="Refresh" @click="resetQuery">重置</el-button>
      </el-form-item>
    </el-form>

    <el-table @row-click="previewYunduRow" v-loading="loading" :data="skillList">
      <el-table-column label="编号" prop="id" width="70" />
      <el-table-column label="名称" prop="name" :show-overflow-tooltip="true" />
      <el-table-column label="类型" width="90">
        <template #default="{ row }">
          <el-tag :type="row.type === 'GLOBAL' ? 'warning' : 'success'">{{ row.type === 'GLOBAL' ? '全局' : '用户' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="归属用户" width="110">
        <template #default="{ row }">
          <YunduAvatar v-if="row.userId" :name="row.nickName || row.userId" :src="row.avatar" /><el-tag v-if="row.userId" size="small" effect="plain">{{ row.nickName || ('ID:' + row.userId) }}</el-tag>
          <span v-else>—</span>
        </template>
      </el-table-column>
      <el-table-column label="触发关键词" :show-overflow-tooltip="true">
        <template #default="{ row }">{{ keywordsOf(row) }}</template>
      </el-table-column>
      <el-table-column label="命中次数" prop="hitCount" width="90" />
      <el-table-column label="状态" width="80">
        <template #default="{ row }">
          <el-switch v-model="row.status" active-value="0" inactive-value="1"
                     :disabled="!hasStatusPerm" @change="handleStatusChange(row)" />
        </template>
      </el-table-column>
      <el-table-column label="更新时间" prop="updateTime" width="160">
        <template #default="{ row }">{{ parseTime(row.updateTime) }}</template>
      </el-table-column>
      <el-table-column label="操作" width="190" fixed="right" class-name="op-col">
        <template #default="{ row }">
          <el-button link type="primary" @click="handleDetail(row)">详情</el-button>
          <el-button v-hasPermi="['ai:skill:edit']" link type="primary" @click="handleEdit(row)">编辑</el-button>
          <el-button v-hasPermi="['ai:skill:remove']" link type="danger" @click="handleDelete(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>
    <pagination v-show="total > 0" :total="total" v-model:page="queryParams.pageNum"
                v-model:limit="queryParams.pageSize" @pagination="getList" />

    <!-- 详情/编辑对话框 -->
    <el-dialog v-model="dialogVisible" :title="readOnly ? '技能详情' : '编辑技能'" width="min(640px, 94%)">
      <el-form :model="form" label-width="100px">
        <el-form-item label="名称"><el-input v-model="form.name" :disabled="readOnly" /></el-form-item>
        <el-form-item label="类型">
          <el-tag :type="form.type === 'GLOBAL' ? 'warning' : 'success'">{{ form.type === 'GLOBAL' ? '全局' : '用户' }}</el-tag>
          <span v-if="form.userId" style="margin-left: 8px">用户ID: {{ form.userId }}</span>
        </el-form-item>
        <el-form-item label="触发条件">
          <el-input v-model="form.triggerConditions" type="textarea" :rows="4" :disabled="readOnly"
                    placeholder='{"keywords":["关键词"],"intents":[]}' />
        </el-form-item>
        <el-form-item label="推荐动作">
          <el-input v-model="form.actions" type="textarea" :rows="5" :disabled="readOnly"
                    placeholder='{"preferSql":true,"tables":[],"chartType":"","promptHint":""}' />
        </el-form-item>
        <el-form-item label="备注"><el-input v-model="form.remark" :disabled="readOnly" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">关 闭</el-button>
        <el-button v-if="!readOnly" type="primary" @click="submitForm">保 存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup name="AiSkill">
import YunduAvatar from '@/layout/components/YunduAvatar.vue'
import { useYunduRows } from '@/layout/components/useYunduRows'
import feedback from '@/utils/feedback'
import { listSkill, getSkill, updateSkill, changeSkillStatus, delSkill } from '@/api/ai/skill'
import { ElMessageBox } from 'element-plus'
import auth from '@/plugins/auth'

const loading = ref(false)
const skillList = ref([])
const total = ref(0)
const dialogVisible = ref(false)
const readOnly = ref(true)
const form = ref({})
const queryParams = reactive({ pageNum: 1, pageSize: 10, name: undefined, type: undefined, userId: undefined })

const hasStatusPerm = computed(() => auth.hasPermi('ai:skill:status'))

onMounted(getList)

async function getList() {
  loading.value = true
  try {
    const res = await listSkill(queryParams)
    skillList.value = res.rows
    total.value = res.total
  } finally {
    loading.value = false
  }
}

function keywordsOf(row) {
  try {
    const cond = JSON.parse(row.triggerConditions)
    return (cond.keywords || []).join('、')
  } catch (e) { return row.triggerConditions }
}

function handleQuery() { queryParams.pageNum = 1; getList() }
function resetQuery() { queryParams.name = undefined; queryParams.type = undefined; queryParams.userId = undefined; handleQuery() }

async function handleDetail(row) {
  const res = await getSkill(row.id)
  form.value = res.data
  readOnly.value = true
  dialogVisible.value = true
}

async function handleEdit(row) {
  const res = await getSkill(row.id)
  form.value = res.data
  readOnly.value = false
  dialogVisible.value = true
}

async function submitForm() {
  try { JSON.parse(form.value.triggerConditions); JSON.parse(form.value.actions) } catch (e) {
    feedback.error('触发条件/推荐动作必须是合法 JSON')
    return
  }
  await updateSkill(form.value)
  feedback.success('保存成功')
  dialogVisible.value = false
  getList()
}

async function handleStatusChange(row) {
  try {
    await changeSkillStatus(row.id, row.status)
    feedback.success(row.status === '0' ? '已启用' : '已停用')
  } catch (e) {
    row.status = row.status === '0' ? '1' : '0'
  }
}

function handleDelete(row) {
  ElMessageBox.confirm(`确认删除技能「${row.name}」？`, '提示', { type: 'warning' }).then(async () => {
    await delSkill(row.id)
    feedback.success('删除成功')
    getList()
  })
}

const previewYunduRow = useYunduRows({
  rows: () => skillList.value,
  fields: { 名称: 'name', 命中次数: 'hitCount', 更新时间: 'updateTime' },
  detail: () => handleDetail,
})
</script>

<style scoped>
.op-col :deep(.cell) {
  white-space: nowrap;
}
.op-col :deep(.el-button + .el-button) {
  margin-left: 6px;
}
</style>
