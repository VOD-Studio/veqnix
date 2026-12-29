<template>
  <div class="app-container">
    <UsagePanel v-if="Number(userStore.id) === 1" />
    <!-- 当前生效模型与外部 API 横幅 -->
    <el-alert :type="current.model ? 'success' : 'info'" :closable="false" style="margin-bottom: 12px">
      <template #title>
        <span v-if="current.model">
          当前启用配置：<b>{{ current.model.modelName }}</b>（{{ current.model.modelCode }}）·
          {{ providerLabel(current.model.provider) }} · 来源：{{ current.source }}
        </span>
        <span v-else>
          当前未配置启用的模型，AI 问答与简历筛选使用各自内置 Nacos 兜底配置（Kimi）；启用下方任一模型即可统一切换
        </span>
        <span v-if="current.bot?.error" style="display: block; color: var(--el-color-danger)">全局机器人：{{ current.bot.error }}</span>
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
        <span class="ext-summary-line">
          外部 API 与多模态：联网搜索 <b>{{ searchSummaryText }}</b> · 和风天气 <b>{{ current.extensions?.weatherReady ? '已就绪' : '未配置' }}</b>
          <template v-if="mediaSummaryText"> · 多模态 <b>{{ mediaSummaryText }}</b></template>
          <span class="ext-summary-hint">（系统内置项不可删除，功能总开关在「站点与集成配置 → 功能开关」维护）</span>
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
        <el-select v-model="queryParams.modelType" placeholder="全部" clearable style="width: 130px">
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
      <el-table-column label="模型名称" min-width="155" :show-overflow-tooltip="true">
        <template #default="{ row }">
          <span class="model-name-cell">
            <span>{{ row.modelName }}</span>
            <el-tag v-if="row.isBuiltin" size="small" effect="plain" type="info" class="builtin-tag">系统内置</el-tag>
            <el-tag v-if="row.useProxy" size="small" effect="plain" type="warning" class="flag-tag">代理</el-tag>
            <el-tag v-if="row.isReasoning" size="small" effect="plain" class="flag-tag">推理</el-tag>
          </span>
        </template>
      </el-table-column>
      <el-table-column label="服务商" width="120">
        <template #default="{ row }">
          <el-tag :type="providerTag(row.provider)">{{ providerLabel(row.provider) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="模型标识" prop="modelCode" width="140" :show-overflow-tooltip="true">
        <template #default="{ row }">{{ row.modelCode || '未填写' }}</template>
      </el-table-column>
      <el-table-column label="类型" width="110">
        <template #default="{ row }">
          <el-tag :type="typeOf(row.modelType).tag">{{ typeOf(row.modelType).label }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="接口地址" prop="baseUrl" min-width="200" :show-overflow-tooltip="true">
        <template #default="{ row }">{{ row.baseUrl || '未配置' }}</template>
      </el-table-column>
      <el-table-column label="接口密钥" min-width="165" :show-overflow-tooltip="true">
        <template #default="{ row }">
          <span v-if="row.apiKey" class="key-cell">
            <span>{{ row.apiKey }}</span>
            <el-tag v-if="row.keySource === 'legacy'" size="small" effect="plain" type="warning">继承旧配置</el-tag>
            <el-tag v-else-if="row.keySource === 'env'" size="small" effect="plain" type="info">环境变量</el-tag>
          </span>
          <span v-else class="muted-cell">未配置</span>
        </template>
      </el-table-column>
      <el-table-column label="启用" width="80">
        <template #default="{ row }">
          <el-switch v-model="row.status" active-value="0" inactive-value="1"
                     :disabled="!hasStatusPerm || anyTesting" :before-change="() => beforeStatusChange(row)"
                     @change="handleStatusChange(row)" />
        </template>
      </el-table-column>
      <el-table-column label="备注" prop="remark" min-width="120" :show-overflow-tooltip="true" />
      <el-table-column label="创建时间" width="160" :show-overflow-tooltip="true">
        <template #default="{ row }">{{ parseTime(row.createTime) }}</template>
      </el-table-column>
      <el-table-column :fixed="isMobile ? 'right' : false" label="操作" width="210">
        <template #default="{ row }">
          <el-button v-hasPermi="['ai:model:edit']" :disabled="anyTesting" link type="primary" icon="Edit" @click="handleEdit(row)">
            {{ row.fixedEndpoint ? '修改密钥' : '修改' }}
          </el-button>
          <el-button v-hasPermi="['ai:model:test']" :disabled="anyTesting" :loading="testingRowId === row.id"
                     :aria-busy="testingRowId === row.id" link type="primary" icon="Connection" @click="handleTest(row)">
            {{ testingRowId === row.id ? '测试中…' : '测试' }}
          </el-button>
          <el-button v-if="!row.isBuiltin" v-hasPermi="['ai:model:remove']" :disabled="anyTesting" link type="danger" icon="Delete" @click="handleDelete(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>
    <pagination v-show="total > 0" :total="total" v-model:page="queryParams.pageNum"
                v-model:limit="queryParams.pageSize" @pagination="getList" />

    <el-dialog v-model="dialogVisible" :title="dialogTitle" width="min(640px, 94%)" :close-on-click-modal="false">
      <el-alert
        v-if="form.fixedEndpoint"
        type="info"
        show-icon
        :closable="false"
        style="margin-bottom: 14px"
        title="系统内置固定接口，不可删除，仅支持修改 API Key 与备注"
      />
      <el-alert
        v-else-if="isWeather"
        type="info"
        show-icon
        :closable="false"
        style="margin-bottom: 14px"
        title="系统内置和风天气（EdDSA JWT）接口，不可删除；请维护专属 API Host、Kid、Sub 与 Ed25519 私钥"
      />
      <el-alert
        v-else-if="form.isBuiltin"
        type="info"
        show-icon
        :closable="false"
        style="margin-bottom: 14px"
        title="系统内置多模态槽位，不可删除；可直接在此配置端点、密钥与模型标识，也可「新增」更多同类型模型切换使用"
      />

      <el-form v-loading="testingForm" ref="formRef" :model="form" :rules="formRules" label-width="108px">
        <el-form-item label="模型名称" prop="modelName">
          <el-input v-model="form.modelName" :disabled="Boolean(form.fixedEndpoint || isWeather)" placeholder="如：百炼 qwen-plus 生产" />
        </el-form-item>
        <el-form-item label="服务商" prop="provider">
          <el-select v-model="form.provider" style="width: 100%" :disabled="Boolean(form.fixedEndpoint || isWeather)" @change="handleProviderChange">
            <el-option v-for="(p, key) in selectableProviders" :key="key" :label="p.label" :value="key" />
          </el-select>
        </el-form-item>
        <el-form-item label="类型" prop="modelType">
          <el-select v-if="form.isBuiltin" v-model="form.modelType" disabled style="width: 100%">
            <el-option v-for="(t, key) in modelTypes" :key="key" :label="t.label" :value="key" />
          </el-select>
          <el-radio-group v-else v-model="form.modelType" @change="handleTypeChange">
            <el-radio value="chat">文本对话</el-radio>
            <el-radio value="vision">视觉多模态</el-radio>
            <el-radio value="embedding">向量</el-radio>
            <el-radio value="image">生图</el-radio>
            <el-radio value="video">生视频</el-radio>
            <el-radio value="voice">语音合成</el-radio>
            <el-radio value="transcribe">语音转文字</el-radio>
            <el-radio value="video_vision">视频理解</el-radio>
          </el-radio-group>
          <div class="form-tip" v-if="form.modelType === 'vision'">
            视觉模型用于 AI 问答图片附件识别（与文本模型各启一个，互不影响）；qwen-vl 系列建议「最大词元数」≤ 2048
          </div>
          <div class="form-tip" v-if="isEmbedding">
            向量模型用于知识库检索（与文本/视觉模型各启一个，互不影响）；更换向量模型或维度后，请在知识库页「全量重建索引」
          </div>
        </el-form-item>

        <el-form-item :label="isWeather ? '专属 API Host' : '接口地址'" prop="baseUrl">
          <el-input
            v-model="form.baseUrl"
            :disabled="Boolean(form.fixedEndpoint)"
            :placeholder="isWeather ? 'https://xxxx.re.qweatherapi.com' : (providers[form.provider]?.baseUrl || 'https://api.example.com/v1')"
          />
          <div class="form-tip" v-if="isChatOrVision || isEmbedding">
            只需填端点前缀，系统自动拼接 {{ isEmbedding ? '/v1/embeddings' : '/v1/chat/completions' }}；结尾多余的 /v1 会自动去除
          </div>
          <div class="form-tip" v-else-if="isMediaType">
            填写 OpenAI 兼容端点地址（必须为公网 HTTPS，如 https://api.example.com/v1）
          </div>
          <div class="form-tip" v-else-if="isWeather">
            填写和风天气控制台分配的专属公网 HTTPS 域名（防内网 SSRF 自动校验）
          </div>
        </el-form-item>

        <el-form-item v-if="supportsProxy" label="出站代理">
          <div class="switch-row">
            <el-switch v-model="form.useProxy" :disabled="!current.modelProxyConfigured" aria-label="出站代理" />
            <span class="form-tip">
              {{ current.modelProxyConfigured
                ? `请求（含流式）经站点代理 ${current.modelProxyUrl} 发出，「测试连接」同样走代理`
                : '站点未配置模型出站代理（AI_MODEL_PROXY_URL），暂不可开启' }}
            </span>
          </div>
        </el-form-item>

        <!-- 和风天气专用：Kid / Sub / Ed25519 私钥 -->
        <template v-if="isWeather">
          <el-form-item label="凭据 ID（Kid）">
            <el-input v-model="extraForm.kid" placeholder="和风天气控制台 Key ID" clearable />
          </el-form-item>
          <el-form-item label="项目标识（Sub）">
            <el-input v-model="extraForm.sub" placeholder="和风天气控制台 Project / Account ID" clearable />
          </el-form-item>
          <el-form-item label="Ed25519 私钥" prop="apiKey">
            <el-input
              v-model="form.apiKey"
              type="textarea"
              :rows="4"
              class="mono-input"
              :disabled="clearBuiltinKey"
              :placeholder="builtinKeyPlaceholder('粘贴完整 PKCS#8 PEM 私钥（-----BEGIN PRIVATE KEY----- ...）')"
            />
            <div v-if="form.keySource === 'db'" class="key-clear-row">
              <el-button text type="danger" size="small" @click="toggleClearBuiltinKey">
                {{ clearBuiltinKey ? '取消清除私钥' : '清除模型配置中已存私钥' }}
              </el-button>
            </div>
          </el-form-item>
        </template>

        <!-- 常规接口密钥 -->
        <el-form-item v-else label="接口密钥" prop="apiKey">
          <div class="key-input-row">
            <el-input
              v-model="form.apiKey"
              type="password"
              show-password
              autocomplete="new-password"
              :disabled="clearBuiltinKey"
              :placeholder="form.isBuiltin ? builtinKeyPlaceholder('输入服务商 API Key') : (form.id ? '保持掩码值不变则沿用原密钥' : '服务商 接口密钥')"
            />
            <el-button v-if="form.isBuiltin && form.keySource === 'db'" text type="danger" @click="toggleClearBuiltinKey">
              {{ clearBuiltinKey ? '取消清除' : '清除' }}
            </el-button>
          </div>
          <div v-if="form.builtinCode === 'deepseek_search'" class="form-tip">
            Tavily 额度耗尽时自动回退；留空时将自动复用当前启用的 DeepSeek 对话/视觉模型密钥
          </div>
        </el-form-item>

        <el-form-item v-if="!isWeather" label="模型标识" prop="modelCode">
          <el-select
            v-if="!form.fixedEndpoint && modelCandidates.length"
            v-model="form.modelCode"
            style="width: 100%"
            filterable
            allow-create
            default-first-option
            placeholder="选择或输入模型名"
          >
            <el-option v-for="m in modelCandidates" :key="m" :label="m" :value="m" />
          </el-select>
          <el-input
            v-else
            v-model="form.modelCode"
            :disabled="Boolean(form.fixedEndpoint)"
            placeholder="输入模型标识（如 gpt-image-1 / whisper-1 / tts-1）"
          />
        </el-form-item>

        <el-form-item v-if="form.modelType === 'voice'" label="语音合成音色">
          <el-input v-model="extraForm.voice" placeholder="默认 alloy" clearable />
        </el-form-item>

        <el-form-item v-if="isEmbedding" label="向量维度" prop="dimensions">
          <el-input-number v-model="form.dimensions" :min="64" :max="4096" :step="64" />
          <div class="form-tip">
            须与模型实际输出一致（请求会带 dimensions 参数；text-embedding-v4 支持 64~2048，推荐 512）。「测试连接」会校验实际返回维度
          </div>
        </el-form-item>

        <template v-else-if="isChatOrVision">
          <el-form-item label="推理模型">
            <div class="switch-row">
              <el-switch v-model="form.isReasoning" aria-label="推理模型" />
              <span class="form-tip">
                OpenAI o 系列 / GPT-5 及后续的思考模型需打开：改发 max_completion_tokens，不带温度与核采样阈值（DeepSeek-R1 等不要开）
              </span>
            </div>
          </el-form-item>
          <el-form-item v-if="!form.isReasoning" label="温度">
            <el-input-number v-model="form.temperature" :min="0" :max="2" :step="0.1" :precision="1" />
          </el-form-item>
          <el-form-item label="最大词元数">
            <el-input-number v-model="form.maxTokens" :min="256" :max="131072" :step="1024" />
            <div v-if="form.isReasoning" class="form-tip">
              含推理消耗的词元，推理模型建议调大，否则可见回答可能被截短
            </div>
          </el-form-item>
          <el-form-item v-if="!form.isReasoning" label="核采样阈值">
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
import UsagePanel from './UsagePanel.vue'
import useUserStore from '@/store/modules/user'
import feedback from '@/utils/feedback'
import { listModel, currentModel, addModel, updateModel, enableModel, disableModel, delModel, testModel } from '@/api/ai/model'
import { ElMessageBox } from 'element-plus'
import { checkPermi } from '@/utils/permission'
import { useDevice } from '@/composables/useDevice'

const userStore = useUserStore()
const { isMobile } = useDevice()
const CLEAR_KEY_SENTINEL = '__CLEAR__'

const providers = {
  kimi: { label: 'Kimi', tag: 'primary', baseUrl: 'https://api.kimi.com/coding', models: ['kimi-k3'] },
  dashscope: { label: '阿里云百炼', tag: 'success', baseUrl: 'https://dashscope.aliyuncs.com/compatible-mode', models: ['qwen-plus', 'qwen-max', 'qwen-turbo', 'qwen3-max', 'qwen-long', 'qwen-vl-plus', 'qwen-vl-max'] },
  deepseek: { label: 'DeepSeek', tag: 'primary', baseUrl: 'https://api.deepseek.com', models: ['deepseek-chat', 'deepseek-reasoner'] },
  tavily: { label: 'Tavily', tag: 'warning', baseUrl: 'https://api.tavily.com/search', models: ['tavily-search'] },
  qweather: { label: '和风天气', tag: 'success', baseUrl: '', models: ['qweather-eddsa'] },
  custom: { label: '自定义', tag: 'info', baseUrl: '', models: [] }
}
const embeddingModels = {
  dashscope: ['text-embedding-v4', 'text-embedding-v3'],
  kimi: [],
  deepseek: [],
  custom: []
}
const modelTypes = {
  chat: { label: '文本', tag: 'primary' },
  vision: { label: '视觉', tag: 'warning' },
  embedding: { label: '向量', tag: 'success' },
  search: { label: '联网搜索', tag: 'danger' },
  weather: { label: '天气服务', tag: 'success' },
  image: { label: '生图', tag: 'warning' },
  video: { label: '生视频', tag: 'warning' },
  voice: { label: '语音合成', tag: 'info' },
  transcribe: { label: '语音转文字', tag: 'info' },
  video_vision: { label: '视频理解', tag: 'warning' }
}
const MEDIA_TYPES = new Set(['image', 'video', 'voice', 'transcribe', 'video_vision'])
function typeOf(type) { return modelTypes[type] || modelTypes.chat }

const loading = ref(false)
const modelList = ref([])
const total = ref(0)
const dialogVisible = ref(false)
const saving = ref(false)
const testResult = ref(null)
const formRef = ref(null)
const form = ref({})
const extraForm = reactive({ kid: '', sub: '', voice: 'alloy' })
const clearBuiltinKey = ref(false)
const current = ref({})
const testingRowId = ref(null)
const testingForm = ref(false)
const anyTesting = computed(() => testingRowId.value !== null || testingForm.value)
const queryParams = reactive({ pageNum: 1, pageSize: 20, modelName: undefined, provider: undefined, status: undefined, modelType: undefined })
const hasStatusPerm = computed(() => checkPermi(['ai:model:status']))

const isEmbedding = computed(() => form.value.modelType === 'embedding')
const isWeather = computed(() => form.value.modelType === 'weather')
const isSearch = computed(() => form.value.modelType === 'search')
const isMediaType = computed(() => MEDIA_TYPES.has(form.value.modelType))
const isChatOrVision = computed(() => form.value.modelType === 'chat' || form.value.modelType === 'vision')
/** 「出站代理」只对走统一模型客户端的三类生效；媒体/搜索/天气接口各自直连 */
const supportsProxy = computed(() => isChatOrVision.value || isEmbedding.value)

const dialogTitle = computed(() => {
  if (!form.value.id) return '新增模型'
  if (form.value.fixedEndpoint) return `修改密钥 · ${form.value.modelName}`
  if (form.value.isBuiltin) return `配置系统内置项 · ${form.value.modelName}`
  return '修改模型'
})

const selectableProviders = computed(() => {
  if (form.value.fixedEndpoint || isWeather.value) return providers
  const { tavily, qweather, ...rest } = providers
  return rest
})

const modelCandidates = computed(() => {
  if (isEmbedding.value) return embeddingModels[form.value.provider] || []
  if (isChatOrVision.value) return providers[form.value.provider]?.models || []
  return []
})

const searchSummaryText = computed(() => {
  const list = current.value.extensions?.searchProviders || []
  return list.length ? list.join(' + ') : '未配置'
})

const mediaSummaryText = computed(() => {
  const media = current.value.extensions?.mediaActive || {}
  const labels = Object.keys(media).map((k) => typeOf(k).label)
  return labels.join(' / ')
})

const formRules = computed(() => {
  if (form.value.isBuiltin) {
    return {
      baseUrl: isWeather.value
        ? [{ validator: (_, v, cb) => (!v || /^https:\/\//.test(v) ? cb() : cb(new Error('必须以 https:// 开头'))), trigger: 'blur' }]
        : []
    }
  }
  return {
    modelName: [{ required: true, message: '模型名称不能为空', trigger: 'blur' }],
    provider: [{ required: true, message: '请选择服务商', trigger: 'change' }],
    baseUrl: [
      { required: true, message: '接口地址不能为空', trigger: 'blur' },
      { pattern: isMediaType.value ? /^https:\/\// : /^https?:\/\//, message: isMediaType.value ? '多模态服务必须以 https:// 开头' : '必须以 http(s):// 开头', trigger: 'blur' }
    ],
    apiKey: [{ required: true, message: '接口密钥不能为空', trigger: 'blur' }],
    modelCode: [{ required: true, message: '模型标识不能为空', trigger: 'blur' }],
    dimensions: [{ type: 'number', min: 64, max: 4096, message: '向量维度取值范围 64 ~ 4096', trigger: 'blur' }]
  }
})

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

function parseExtra(raw) {
  if (!raw) return {}
  try { return JSON.parse(raw) || {} } catch { return {} }
}

function syncExtraFromForm(row) {
  const parsed = parseExtra(row?.extraConfig)
  extraForm.kid = parsed.kid || ''
  extraForm.sub = parsed.sub || ''
  extraForm.voice = parsed.voice || 'alloy'
}

function buildPayload() {
  const payload = { ...form.value }
  if (clearBuiltinKey.value) {
    payload.apiKey = CLEAR_KEY_SENTINEL
  }
  if (payload.modelType === 'weather') {
    payload.extraConfig = JSON.stringify({ kid: extraForm.kid.trim(), sub: extraForm.sub.trim() })
  } else if (payload.modelType === 'voice') {
    payload.extraConfig = JSON.stringify({ voice: (extraForm.voice || 'alloy').trim() })
  } else {
    payload.extraConfig = null
  }
  if (!supportsProxy.value) payload.useProxy = false
  if (!isChatOrVision.value) payload.isReasoning = false
  return payload
}

function builtinKeyPlaceholder(fallback) {
  if (clearBuiltinKey.value) return '本次保存将清除模型配置中已存密钥（回退兼容配置或置空）'
  if (form.value.apiKey && (form.value.apiKey.includes('****') || form.value.apiKey.startsWith('已配置私钥'))) {
    const srcText = form.value.keySource === 'legacy' ? '沿用旧站点集成配置' : form.value.keySource === 'env' ? '沿用环境变量' : '留空保留原密钥'
    return `已配置（${form.value.apiKey}），${srcText}`
  }
  return fallback
}

function toggleClearBuiltinKey() {
  clearBuiltinKey.value = !clearBuiltinKey.value
  if (clearBuiltinKey.value) {
    form.value.apiKey = ''
  }
}

function handleAdd() {
  testResult.value = null
  clearBuiltinKey.value = false
  form.value = {
    modelName: '', provider: 'kimi', baseUrl: providers.kimi.baseUrl, apiKey: '', modelCode: 'kimi-k3',
    modelType: 'chat', temperature: 1.0, maxTokens: 8192, topP: 0.95, remark: '', isBuiltin: false, fixedEndpoint: false,
    useProxy: false, isReasoning: false
  }
  syncExtraFromForm(form.value)
  dialogVisible.value = true
  nextTick(() => formRef.value?.clearValidate())
}

function handleEdit(row) {
  testResult.value = null
  clearBuiltinKey.value = false
  form.value = { ...row }
  if (row.isBuiltin && row.modelType === 'weather') {
    // 私钥文本框回显留空，避免将脱敏文本当作明文提交
    form.value.apiKey = ''
  }
  syncExtraFromForm(row)
  dialogVisible.value = true
  nextTick(() => formRef.value?.clearValidate())
}

function handleProviderChange(key) {
  const preset = providers[key]
  if (!preset) return
  if (!form.value.baseUrl || Object.values(providers).some(p => p.baseUrl && p.baseUrl === form.value.baseUrl)) {
    form.value.baseUrl = preset.baseUrl
  }
}

function handleTypeChange() {
  if (!supportsProxy.value) form.value.useProxy = false
  if (!isChatOrVision.value) form.value.isReasoning = false
  if (form.value.modelType === 'embedding') {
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
  if (form.value.modelType === 'voice' && !extraForm.voice) {
    extraForm.voice = 'alloy'
  }
}

async function submitForm() {
  await formRef.value.validate()
  saving.value = true
  try {
    const payload = buildPayload()
    if (payload.id) {
      await updateModel(payload)
    } else {
      await addModel(payload)
    }
    feedback.success('保存成功')
    dialogVisible.value = false
    getList(); getCurrent()
  } finally {
    saving.value = false
  }
}

function beforeStatusChange(row) {
  const enabling = row.status === '1'
  const typeLabel = typeOf(row.modelType).label
  let tip
  if (row.modelType === 'search') {
    tip = enabling
      ? `确认启用【${row.modelName}】？联网搜索主备通道支持同时启用。`
      : `停用【${row.modelName}】后，该搜索通道将不再被群机器人调用。确认停用？`
  } else if (row.modelType === 'weather') {
    tip = enabling ? '确认启用和风天气接口服务？' : '停用后，天气订阅、明早天气与群机器人天气查询将暂停使用该凭据。确认停用？'
  } else if (enabling) {
    tip = row.modelType === 'embedding'
      ? `启用【${row.modelName}】后，同类型（向量）的其他模型将被停用，知识库检索立即改用它。已入库的文档需在知识库页「全量重建索引」后才会参与向量检索。确认启用？`
      : `启用【${row.modelName}】后，同类型（${typeLabel}）的其他模型将被停用，对应链路立即切换。确认启用？`
  } else if (row.modelType === 'vision') {
    tip = `停用【${row.modelName}】后，AI 问答将无法识别图片附件（降级为文字作答）。确认停用？`
  } else if (row.modelType === 'embedding') {
    tip = `停用【${row.modelName}】后，知识库将只做关键词检索（已入库的向量保留，重新启用同一模型即恢复）。确认停用？`
  } else if (MEDIA_TYPES.has(row.modelType)) {
    tip = `停用【${row.modelName}】后，${typeLabel}能力将暂时不可用。确认停用？`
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
      feedback.success(`已启用【${row.modelName}】，配置已立即生效`)
    } else {
      await disableModel(row.id)
      feedback.success(`已停用【${row.modelName}】`)
    }
    getList(); getCurrent()
  } catch (e) {
    row.status = row.status === '0' ? '1' : '0'
  }
}

async function handleDelete(row) {
  if (row.isBuiltin) {
    feedback.warning('系统内置配置不允许删除')
    return
  }
  await ElMessageBox.confirm(`确认删除模型配置【${row.modelName}】？`, '提示', { type: 'warning' })
  await delModel(row.id)
  feedback.success('删除成功')
  getList(); getCurrent()
}

async function handleTest(row) {
  if (anyTesting.value) return
  testingRowId.value = row.id
  try {
    const res = await testModel({ ...row })
    ElMessageBox.alert(`耗时 ${res.data.latencyMs} ms · 返回：${res.data.reply || '（空）'}`,
      `【${row.modelName}】连接成功`, { type: 'success' })
  } catch (e) {
    // 失败信息由 request 拦截器统一弹出
  } finally {
    testingRowId.value = null
  }
}

async function handleTestForm() {
  await formRef.value.validate()
  testingForm.value = true
  testResult.value = null
  try {
    const res = await testModel(buildPayload())
    testResult.value = { ok: true, text: `连接成功：耗时 ${res.data.latencyMs} ms · ${res.data.reply || '（空）'}` }
  } catch (e) {
    testResult.value = { ok: false, text: `连接失败：${e.message || '请检查接口地址 / 接口密钥 / 模型标识'}` }
  } finally {
    testingForm.value = false
  }
}
</script>

<style scoped>
.ext-summary-line {
  display: block;
  margin-top: 6px;
  padding-top: 6px;
  border-top: 1px dashed var(--el-border-color-lighter);
}
.ext-summary-hint {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.model-name-cell {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}
.builtin-tag {
  flex: none;
}
.flag-tag {
  flex: none;
}
.key-cell {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}
.muted-cell {
  color: var(--el-text-color-placeholder);
}
.key-input-row {
  display: flex;
  width: 100%;
  gap: 8px;
  align-items: center;
}
.key-clear-row {
  margin-top: 4px;
}
.mono-input :deep(textarea) {
  font-family: ui-monospace, 'SF Mono', Consolas, monospace;
  font-size: 12.5px;
}
.form-tip {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  line-height: 1.4;
  margin-top: 2px;
}
.switch-row {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
}
.switch-row .form-tip {
  flex: 1;
  min-width: 0;
}
</style>
