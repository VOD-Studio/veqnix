<template>
  <div class="app-container">
    <!-- 当前生效模型横幅（文本 + 视觉双链路） -->
    <el-alert :type="current.model ? 'success' : 'info'" :closable="false" style="margin-bottom: 12px">
      <template #title>
        <span v-if="current.model">
          当前生效模型：<b>{{ current.model.modelName }}</b>（{{ current.model.modelCode }}）·
          {{ providerLabel(current.model.provider) }} · 来源：{{ current.source }}
        </span>
        <span v-else>
          当前未配置启用的模型，AI 问答与简历筛选使用各自内置 Nacos 兜底配置（Kimi）；启用下方任一模型即可统一切换
        </span>
        <span v-if="current.visionModel" style="display: block; margin-top: 4px">
          视觉模型：<b>{{ current.visionModel.modelName }}</b>（{{ current.visionModel.modelCode }}）·
          {{ providerLabel(current.visionModel.provider) }} · AI 问答图片附件走此模型识别
        </span>
        <span v-else style="display: block; margin-top: 4px; color: var(--el-color-info)">
          未启用视觉模型：AI 问答中的图片附件将被忽略（仅文字作答）；新增「视觉」类型模型并启用后生效
        </span>
        <span v-if="current.embeddingModel" style="display: block; margin-top: 4px">
          向量模型：<b>{{ current.embeddingModel.modelName }}</b>（{{ current.embeddingModel.modelCode }} · {{ current.embeddingModel.dimensions }} 维）·
          {{ providerLabel(current.embeddingModel.provider) }} · 知识库混合检索走此模型
        </span>
        <span v-else style="display: block; margin-top: 4px; color: var(--el-color-info)">
          未启用向量模型：知识库只做关键词检索；新增「向量」类型模型并启用后升级为混合检索（启用后需在知识库页「全量重建索引」）
        </span>
      </template>
    </el-alert>

    <el-form :inline="true" @submit.prevent>
      <el-form-item label="模型名称">
        <el-input v-model="queryParams.modelName" placeholder="显示名称" clearable style="width: 180px" @keyup.enter="handleQuery" />
      </el-form-item>
      <el-form-item label="服务商">
        <el-select v-model="queryParams.provider" placeholder="全部" clearable style="width: 140px">
          <el-option v-for="(p, key) in providers" :key="key" :label="p.label" :value="key" />
        </el-select>
      </el-form-item>
      <el-form-item label="类型">
        <el-select v-model="queryParams.modelType" placeholder="全部" clearable style="width: 120px">
          <el-option v-for="(t, key) in modelTypes" :key="key" :label="t.label" :value="key" />
        </el-select>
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

    <el-row :gutter="10" class="mb8">
      <el-col :span="1.5">
        <el-button v-hasPermi="['ai:model:add']" :disabled="anyTesting" type="primary" plain icon="Plus" @click="handleAdd">新增</el-button>
      </el-col>
    </el-row>

    <el-table v-loading="loading" :data="modelList">
      <el-table-column label="编号" prop="id" width="70" />
      <el-table-column label="模型名称" prop="modelName" min-width="120" :show-overflow-tooltip="true" />
      <el-table-column label="服务商" width="120">
        <template #default="{ row }">
          <el-tag :type="providerTag(row.provider)">{{ providerLabel(row.provider) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="模型标识" prop="modelCode" width="130" :show-overflow-tooltip="true" />
      <el-table-column label="类型" width="100">
        <template #default="{ row }">
          <el-tag :type="typeOf(row.modelType).tag">{{ typeOf(row.modelType).label }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="接口地址" prop="baseUrl" min-width="200" :show-overflow-tooltip="true" />
      <el-table-column label="接口密钥" prop="apiKey" width="140" :show-overflow-tooltip="true" />
      <el-table-column label="启用" width="80">
        <template #default="{ row }">
          <el-switch v-model="row.status" active-value="0" inactive-value="1"
                     :disabled="!hasStatusPerm || anyTesting" :before-change="() => beforeStatusChange(row)"
                     @change="handleStatusChange(row)" />
        </template>
      </el-table-column>
      <el-table-column label="备注" prop="remark" min-width="100" :show-overflow-tooltip="true" />
      <el-table-column label="创建时间" width="160" :show-overflow-tooltip="true">
        <template #default="{ row }">{{ parseTime(row.createTime) }}</template>
      </el-table-column>
      <el-table-column :fixed="isMobile ? 'right' : false" label="操作" width="210">
        <template #default="{ row }">
          <el-button v-hasPermi="['ai:model:edit']" :disabled="anyTesting" link type="primary" icon="Edit" @click="handleEdit(row)">修改</el-button>
          <el-button v-hasPermi="['ai:model:test']" :disabled="anyTesting" :loading="testingRowId === row.id"
                     :aria-busy="testingRowId === row.id" link type="primary" icon="Connection" @click="handleTest(row)">
            {{ testingRowId === row.id ? '测试中…' : '测试' }}
          </el-button>
          <el-button v-hasPermi="['ai:model:remove']" :disabled="anyTesting" link type="danger" icon="Delete" @click="handleDelete(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>
    <pagination v-show="total > 0" :total="total" v-model:page="queryParams.pageNum"
                v-model:limit="queryParams.pageSize" @pagination="getList" />

    <el-dialog v-model="dialogVisible" :title="form.id ? '修改模型' : '新增模型'" width="min(620px, 94%)"
               :close-on-click-modal="false">
      <el-form v-loading="testingForm" ref="formRef" :model="form" :rules="rules" label-width="100px">
        <el-form-item label="模型名称" prop="modelName">
          <el-input v-model="form.modelName" placeholder="如：百炼 qwen-plus 生产" />
        </el-form-item>
        <el-form-item label="服务商" prop="provider">
          <el-select v-model="form.provider" style="width: 100%" @change="handleProviderChange">
            <el-option v-for="(p, key) in providers" :key="key" :label="p.label" :value="key" />
          </el-select>
        </el-form-item>
        <el-form-item label="接口地址" prop="baseUrl">
          <el-input v-model="form.baseUrl" :placeholder="providers[form.provider]?.baseUrl || 'https://…（OpenAI 兼容端点前缀）'" />
          <div class="form-tip">
            只需填端点前缀，系统自动拼接 {{ isEmbedding ? '/v1/embeddings' : '/v1/chat/completions' }}；结尾多余的 /v1 会自动去除
          </div>
        </el-form-item>
        <el-form-item label="接口密钥" prop="apiKey">
          <el-input v-model="form.apiKey" type="password" show-password autocomplete="new-password"
                    :placeholder="form.id ? '保持掩码值不变则沿用原密钥' : '服务商 接口密钥'" />
        </el-form-item>
        <el-form-item label="模型类型" prop="modelType">
          <el-radio-group v-model="form.modelType" @change="handleTypeChange">
            <el-radio value="chat">文本对话</el-radio>
            <el-radio value="vision">视觉多模态</el-radio>
            <el-radio value="embedding">向量</el-radio>
          </el-radio-group>
          <div class="form-tip" v-if="form.modelType === 'vision'">
            视觉模型用于 AI 问答图片附件识别（与文本模型各启一个，互不影响）；qwen-vl 系列建议「最大词元数」≤ 2048
          </div>
          <div class="form-tip" v-if="isEmbedding">
            向量模型用于知识库检索（与文本/视觉模型各启一个，互不影响）；未启用时知识库只做关键词检索。
            更换向量模型或维度后，已入库文档需在知识库页「全量重建索引」才会按新模型检索
          </div>
        </el-form-item>
        <el-form-item label="模型标识" prop="modelCode">
          <el-select v-model="form.modelCode" style="width: 100%" filterable allow-create default-first-option
                     placeholder="选择或输入模型名">
            <el-option v-for="m in modelCandidates" :key="m" :label="m" :value="m" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="isEmbedding" label="向量维度" prop="dimensions">
          <el-input-number v-model="form.dimensions" :min="64" :max="4096" :step="64" />
          <div class="form-tip">
            须与模型实际输出一致（请求会带 dimensions 参数；text-embedding-v4 支持 64~2048，推荐 512）。「测试连接」会校验实际返回维度
          </div>
        </el-form-item>
        <template v-else>
          <el-form-item label="温度">
            <el-input-number v-model="form.temperature" :min="0" :max="2" :step="0.1" :precision="1" />
          </el-form-item>
          <el-form-item label="最大词元数">
            <el-input-number v-model="form.maxTokens" :min="256" :max="131072" :step="1024" />
          </el-form-item>
          <el-form-item label="核采样阈值">
            <el-input-number v-model="form.topP" :min="0" :max="1" :step="0.05" :precision="2" />
          </el-form-item>
        </template>
        <el-form-item label="备注">
          <el-input v-model="form.remark" type="textarea" :rows="2" />
        </el-form-item>
        <el-alert v-if="testResult" :type="testResult.ok ? 'success' : 'error'" :closable="false"
                  :title="testResult.text" style="margin-bottom: 8px" />
      </el-form>
      <template #footer>
        <el-button :disabled="testingForm" @click="dialogVisible = false">取 消</el-button>
        <el-button v-hasPermi="['ai:model:test']" :loading="testingForm" @click="handleTestForm">测试连接</el-button>
        <el-button type="primary" :loading="saving" :disabled="testingForm" @click="submitForm">确 定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup name="AiModel">
import feedback from '@/utils/feedback'
import { listModel, currentModel, addModel, updateModel, enableModel, disableModel, delModel, testModel } from '@/api/ai/model'
import { ElMessageBox } from 'element-plus'
import { checkPermi } from '@/utils/permission'
import { useDevice } from '@/composables/useDevice'

const { isMobile } = useDevice()

// 服务商预设：切换时自动填默认端点与模型候选
// 注意：baseUrl 只填前缀（系统自动拼 /v1/chat/completions，结尾 /v1 会被自动去除）
const providers = {
  kimi: { label: 'Kimi', tag: 'primary', baseUrl: 'https://api.kimi.com/coding', models: ['kimi-k3'] },
  dashscope: { label: '阿里云百炼', tag: 'success', baseUrl: 'https://dashscope.aliyuncs.com/compatible-mode', models: ['qwen-plus', 'qwen-max', 'qwen-turbo', 'qwen3-max', 'qwen-long', 'qwen-vl-plus', 'qwen-vl-max'] },
  custom: { label: '自定义', tag: 'info', baseUrl: '', models: [] }
}
// 向量模型候选（按服务商）：百炼 text-embedding-v4 支持自定义维度，是默认推荐
const embeddingModels = {
  dashscope: ['text-embedding-v4', 'text-embedding-v3'],
  kimi: [],
  custom: []
}
const modelTypes = {
  chat: { label: '文本', tag: 'primary' },
  vision: { label: '视觉', tag: 'warning' },
  embedding: { label: '向量', tag: 'success' }
}
function typeOf(type) { return modelTypes[type] || modelTypes.chat }

const loading = ref(false)
const modelList = ref([])
const total = ref(0)
const dialogVisible = ref(false)
const saving = ref(false)
const testResult = ref(null)
const formRef = ref(null)
const form = ref({})
const current = ref({})
// 测试进行中状态：行测试记录行ID，对话框测试用布尔；进行中锁定全页操作按钮
const testingRowId = ref(null)
const testingForm = ref(false)
const anyTesting = computed(() => testingRowId.value !== null || testingForm.value)
const queryParams = reactive({ pageNum: 1, pageSize: 10, modelName: undefined, provider: undefined, status: undefined, modelType: undefined })
// 权限判断用 checkPermi（兼容超管 *:*:* 通配，直接 includes 会把 admin 也判为无权限）
const hasStatusPerm = computed(() => checkPermi(['ai:model:status']))
const isEmbedding = computed(() => form.value.modelType === 'embedding')
const modelCandidates = computed(() => (isEmbedding.value
  ? embeddingModels[form.value.provider]
  : providers[form.value.provider]?.models) || [])

const rules = {
  modelName: [{ required: true, message: '模型名称不能为空', trigger: 'blur' }],
  provider: [{ required: true, message: '请选择服务商', trigger: 'change' }],
  baseUrl: [
    { required: true, message: '接口地址不能为空', trigger: 'blur' },
    { pattern: /^https?:\/\//, message: '必须以 http(s):// 开头', trigger: 'blur' }
  ],
  apiKey: [{ required: true, message: '接口密钥 不能为空', trigger: 'blur' }],
  modelCode: [{ required: true, message: '模型标识不能为空', trigger: 'blur' }],
  dimensions: [{ type: 'number', min: 64, max: 4096, message: '向量维度取值范围 64 ~ 4096', trigger: 'blur' }]
}

onMounted(() => { getList(); getCurrent() })

async function getList() {
  loading.value = true
  try {
    const res = await listModel(queryParams)
    modelList.value = res.rows
    total.value = res.total
  } finally {
    loading.value = false
  }
}

async function getCurrent() {
  const res = await currentModel()
  current.value = res.data || {}
}

function handleQuery() { queryParams.pageNum = 1; getList() }
function resetQuery() {
  queryParams.modelName = undefined; queryParams.provider = undefined; queryParams.status = undefined; queryParams.modelType = undefined
  handleQuery()
}

function providerLabel(key) { return providers[key]?.label || key || '-' }
function providerTag(key) { return providers[key]?.tag || 'info' }

function handleAdd() {
  testResult.value = null
  form.value = { modelName: '', provider: 'kimi', baseUrl: providers.kimi.baseUrl, apiKey: '', modelCode: 'kimi-k3',
                 modelType: 'chat', temperature: 1.0, maxTokens: 8192, topP: 0.95, remark: '' }
  dialogVisible.value = true
  nextTick(() => formRef.value?.clearValidate())
}

function handleEdit(row) {
  testResult.value = null
  form.value = { ...row }
  dialogVisible.value = true
  nextTick(() => formRef.value?.clearValidate())
}

// 切换服务商：端点为空或等于其他预设值时自动带入默认端点
function handleProviderChange(key) {
  const preset = providers[key]
  if (!form.value.baseUrl || Object.values(providers).some(p => p.baseUrl === form.value.baseUrl)) {
    form.value.baseUrl = preset.baseUrl
  }
}

// 切换模型类型：视觉 + 百炼时带入视觉模型候选与推荐参数（用户仍可自由修改）
function handleTypeChange() {
  if (form.value.modelType === 'embedding') {
    // 向量模型：带入该服务商的推荐模型与默认维度（用户仍可自由修改）
    const candidates = embeddingModels[form.value.provider] || []
    if (!candidates.includes(form.value.modelCode)) {
      form.value.modelCode = candidates[0] || ''
    }
    if (!form.value.dimensions) {
      form.value.dimensions = 512
    }
    return
  }
  if (form.value.modelType === 'vision' && form.value.provider === 'dashscope') {
    if (!providers.dashscope.models.includes(form.value.modelCode)) {
      form.value.modelCode = 'qwen-vl-plus'
    }
    if (!form.value.maxTokens || form.value.maxTokens > 2048) {
      form.value.maxTokens = 2048
    }
  }
}

async function submitForm() {
  await formRef.value.validate()
  saving.value = true
  try {
    if (form.value.id) {
      await updateModel(form.value)
    } else {
      await addModel(form.value)
    }
    feedback.success('保存成功')
    dialogVisible.value = false
    getList(); getCurrent()
  } finally {
    saving.value = false
  }
}

// 启停确认（before-change 必须 resolve(true) 开关才会翻转；reject/取消则保持原状）
function beforeStatusChange(row) {
  const enabling = row.status === '1'
  const typeLabel = typeOf(row.modelType).label
  let tip
  if (enabling) {
    tip = row.modelType === 'embedding'
      ? `启用【${row.modelName}】后，同类型（向量）的其他模型将被停用，知识库检索立即改用它。已入库的文档需在知识库页「全量重建索引」后才会参与向量检索。确认启用？`
      : `启用【${row.modelName}】后，同类型（${typeLabel}）的其他模型将被停用，对应链路立即切换。确认启用？`
  } else if (row.modelType === 'vision') {
    tip = `停用【${row.modelName}】后，AI 问答将无法识别图片附件（降级为文字作答）。确认停用？`
  } else if (row.modelType === 'embedding') {
    tip = `停用【${row.modelName}】后，知识库将只做关键词检索（已入库的向量保留，重新启用同一模型即恢复）。确认停用？`
  } else {
    tip = `停用【${row.modelName}】后，系统将回退到内置 Nacos 兜底配置。确认停用？`
  }
  return new Promise((resolve, reject) => {
    ElMessageBox.confirm(tip, '提示', { type: 'warning' }).then(() => resolve(true)).catch(() => reject())
  })
}

async function handleStatusChange(row) {
  try {
    if (row.status === '0') {
      await enableModel(row.id)
      feedback.success(row.modelType === 'embedding' ? `已启用【${row.modelName}】，知识库检索已切换（旧文档请「全量重建索引」）` : `已启用【${row.modelName}】，全系统 AI 调用已切换`)
    } else {
      await disableModel(row.id)
      feedback.success(row.modelType === 'embedding' ? `已停用【${row.modelName}】，知识库改为仅关键词检索` : `已停用【${row.modelName}】，回退内置兜底配置`)
    }
    getList(); getCurrent()
  } catch (e) {
    row.status = row.status === '0' ? '1' : '0'
  }
}

async function handleDelete(row) {
  await ElMessageBox.confirm(`确认删除模型配置【${row.modelName}】？`, '提示', { type: 'warning' })
  await delModel(row.id)
  feedback.success('删除成功')
  getList(); getCurrent()
}

// 列表行测试（apiKey 为掩码，后端自动取库存密钥）；进行中提示 + 锁定全页操作按钮
async function handleTest(row) {
  if (anyTesting.value) return
  testingRowId.value = row.id
  try {
    const res = await testModel({ ...row })
    ElMessageBox.alert(`耗时 ${res.data.latencyMs} ms · 模型回复：${res.data.reply || '（空）'}`,
      `【${row.modelName}】连接成功`, { type: 'success' })
  } catch (e) {
    // 失败信息由 request 拦截器统一弹出
  } finally {
    testingRowId.value = null
  }
}

// 对话框内测试（未保存的表单直接按当前填写内容测试）；进行中锁定表单与全部按钮
async function handleTestForm() {
  await formRef.value.validate()
  testingForm.value = true
  testResult.value = null
  try {
    const res = await testModel({ ...form.value })
    testResult.value = { ok: true, text: `连接成功：耗时 ${res.data.latencyMs} ms，模型回复「${res.data.reply || '（空）'}」` }
  } catch (e) {
    testResult.value = { ok: false, text: `连接失败：${e.message || '请检查接口地址 / 接口密钥 / 模型标识'}` }
  } finally {
    testingForm.value = false
  }
}
</script>

<style scoped>
.form-tip {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  line-height: 1.4;
  margin-top: 2px;
}
</style>
