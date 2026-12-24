<template>
  <div class="app-container">
    <el-form :inline="true" @submit.prevent>
      <el-form-item label="工具名">
        <el-input v-model="queryParams.toolName" placeholder="工具名称" clearable style="width: 180px" @keyup.enter="handleQuery" />
      </el-form-item>
      <el-form-item label="状态">
        <el-select v-model="queryParams.status" placeholder="全部" clearable style="width: 110px">
          <el-option label="启用" value="0" />
          <el-option label="禁用" value="1" />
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
        <el-button v-hasPermi="['ai:mcp:add']" type="primary" plain icon="Plus" @click="handleAdd">新增</el-button>
      </el-col>
    </el-row>

    <el-alert type="info" :closable="false" style="margin-bottom: 12px"
              title="MCP Server 连接在服务端 application.yml 配置（spring.ai.mcp.client）；此处登记工具名并控制启用状态，仅启用的工具会注入对话。" />

    <el-table v-loading="loading" :data="toolList">
      <el-table-column label="编号" prop="id" width="70" />
      <el-table-column label="工具名称" prop="toolName" :show-overflow-tooltip="true" />
      <el-table-column label="所属Server" prop="serverName" width="130" :show-overflow-tooltip="true" />
      <el-table-column label="描述" prop="description" :show-overflow-tooltip="true" />
      <el-table-column label="端点" prop="endpoint" :show-overflow-tooltip="true" />
      <el-table-column label="启用" width="80">
        <template #default="{ row }">
          <el-switch v-model="row.status" active-value="0" inactive-value="1"
                     :disabled="!hasStatusPerm" @change="handleStatusChange(row)" />
        </template>
      </el-table-column>
      <el-table-column :fixed="isMobile ? 'right' : false" label="操作" width="120">
        <template #default="{ row }">
          <el-button v-hasPermi="['ai:mcp:edit']" link type="primary" icon="Edit" @click="handleEdit(row)">修改</el-button>
        </template>
      </el-table-column>
    </el-table>
    <pagination v-show="total > 0" :total="total" v-model:page="queryParams.pageNum"
                v-model:limit="queryParams.pageSize" @pagination="getList" />

    <el-dialog v-model="dialogVisible" :title="form.id ? '修改工具' : '新增工具'" width="min(560px, 94%)">
      <el-form :model="form" label-width="100px">
        <el-form-item label="工具名称" required>
          <el-input v-model="form.toolName" placeholder="与 MCP Server 暴露的工具名一致" />
        </el-form-item>
        <el-form-item label="所属Server"><el-input v-model="form.serverName" /></el-form-item>
        <el-form-item label="描述"><el-input v-model="form.description" /></el-form-item>
        <el-form-item label="端点"><el-input v-model="form.endpoint" placeholder="SSE/HTTP 地址，可空" /></el-form-item>
        <el-form-item label="鉴权配置">
          <el-input v-model="form.authConfig" type="textarea" :rows="3" placeholder='{"header":"Authorization","value":"Bearer xxx"}' />
        </el-form-item>
        <el-form-item label="状态">
          <el-radio-group v-model="form.status">
            <el-radio value="0">启用</el-radio>
            <el-radio value="1">禁用</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="备注"><el-input v-model="form.remark" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取 消</el-button>
        <el-button type="primary" @click="submitForm">确 定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup name="AiMcp">
import feedback from '@/utils/feedback'
import { listMcpTool, addMcpTool, updateMcpTool, changeMcpToolStatus } from '@/api/ai/mcp'
import auth from '@/plugins/auth'
import { useDevice } from '@/composables/useDevice'

const { isMobile } = useDevice()

const loading = ref(false)
const toolList = ref([])
const total = ref(0)
const dialogVisible = ref(false)
const form = ref({})
const queryParams = reactive({ pageNum: 1, pageSize: 10, toolName: undefined, status: undefined })
const hasStatusPerm = computed(() => auth.hasPermi('ai:mcp:status'))

onMounted(getList)

async function getList() {
  loading.value = true
  try {
    const res = await listMcpTool(queryParams)
    toolList.value = res.rows
    total.value = res.total
  } finally {
    loading.value = false
  }
}

function handleQuery() { queryParams.pageNum = 1; getList() }
function resetQuery() { queryParams.toolName = undefined; queryParams.status = undefined; handleQuery() }

function handleAdd() {
  form.value = { toolName: '', serverName: '', description: '', endpoint: '', authConfig: '', status: '1', remark: '' }
  dialogVisible.value = true
}

function handleEdit(row) {
  form.value = { ...row }
  dialogVisible.value = true
}

async function submitForm() {
  if (!form.value.toolName || !form.value.toolName.trim()) {
    feedback.warning('工具名称不能为空')
    return
  }
  if (form.value.id) {
    await updateMcpTool(form.value)
  } else {
    await addMcpTool(form.value)
  }
  feedback.success('保存成功')
  dialogVisible.value = false
  getList()
}

async function handleStatusChange(row) {
  try {
    await changeMcpToolStatus(row.id, row.status)
    feedback.success(row.status === '0' ? '已启用' : '已禁用')
  } catch (e) {
    row.status = row.status === '0' ? '1' : '0'
  }
}
</script>
