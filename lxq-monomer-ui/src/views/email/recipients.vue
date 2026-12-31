<template>
  <div class="app-container">
    <!-- 调试模式横幅 -->
    <el-alert v-if="debugMode" type="warning" :closable="false" show-icon class="debug-banner">
      <template #title>
        当前为调试模式，邮件会发送到<b>{{ debugTarget || '配置的调试邮箱' }}</b>
      </template>
    </el-alert>

    <el-row :gutter="10" class="mb8">
      <el-col :span="1.5">
        <el-button type="primary" plain icon="Plus" @click="handleAdd">新增收件人</el-button>
      </el-col>
      <el-col v-if="canSendWeatherAll" :span="1.5">
        <el-button type="success" plain icon="Sunny" @click="handleSendWeatherAll">给所有启用收件人发天气邮件</el-button>
      </el-col>
      <el-col :span="1.5">
        <el-button icon="Refresh" @click="getRecipients">刷新</el-button>
      </el-col>
      <el-col :span="12" class="stat-col">
        <el-tag class="stat-tag">共 {{ recipients.length }} 人</el-tag>
        <el-tag type="success">启用 {{ enabledCount }} 人</el-tag>
      </el-col>
    </el-row>

    <el-table @row-click="previewYunduRow" v-loading="recipientLoading" :data="recipients" :row-class-name="recipientRowClass">
      <el-table-column label="编号" align="center" prop="id" width="60" />
      <el-table-column label="姓名" align="center" prop="name" :show-overflow-tooltip="true">
               <template #default="{ row }"><YunduAvatar v-if="row.name != null" :name="row.name" :src="row.avatar" />{{ row.name }}</template>
            </el-table-column>
      <el-table-column label="邮箱" align="center" prop="email" :show-overflow-tooltip="true">
        <template #default="scope">
          <span class="email-text">{{ scope.row.email }}</span>
        </template>
      </el-table-column>
      <el-table-column label="省份" align="center" prop="province">
        <template #default="scope">
          <span>{{ scope.row.province || '—' }}</span>
        </template>
      </el-table-column>
      <el-table-column label="城市" align="center" prop="city">
        <template #default="scope">
          <span>{{ scope.row.city || '—' }}</span>
        </template>
      </el-table-column>
      <el-table-column label="状态" align="center" width="90">
        <template #default="scope">
          <el-tag :type="scope.row.enabled ? 'success' : 'info'">{{ scope.row.enabled ? '已启用' : '已停用' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="备注" align="center" prop="remark" :show-overflow-tooltip="true">
        <template #default="scope">
          <span>{{ scope.row.remark || '—' }}</span>
        </template>
      </el-table-column>
      <el-table-column :fixed="isMobile ? 'right' : false" label="操作" align="center" width="240" class-name="small-padding fixed-width">
        <template #default="scope">
          <el-button link type="primary" icon="Edit" @click="handleUpdate(scope.row)">编辑</el-button>
          <el-button link :type="scope.row.enabled ? 'warning' : 'success'" @click="handleToggle(scope.row)">{{ scope.row.enabled ? '停用' : '启用' }}</el-button>
          <el-button link type="success" :disabled="!scope.row.enabled" @click="handleSendWeather(scope.row)">发天气</el-button>
          <el-button link type="danger" icon="Delete" @click="handleDelete(scope.row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>

    <!-- 收件人新增/编辑对话框 -->
    <el-dialog :title="recipientTitle" v-model="recipientOpen" width="560px" append-to-body>
      <el-form ref="recipientRef" :model="recipientForm" :rules="recipientRules" label-width="80px">
        <el-row>
          <el-col :span="12">
            <el-form-item label="姓名" prop="name">
              <el-input v-model="recipientForm.name" placeholder="请输入收件人姓名" maxlength="30" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="邮箱" prop="email">
              <el-input v-model="recipientForm.email" placeholder="someone@qq.com" maxlength="50" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-row>
          <el-col :span="12">
            <el-form-item label="省份">
              <el-input v-model="recipientForm.province" placeholder="如：安徽" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="城市">
              <el-input v-model="recipientForm.city" placeholder="如：合肥" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-row>
          <el-col :span="12">
            <el-form-item label="状态">
              <el-switch v-model="recipientForm.enabled" active-text="启用" inactive-text="停用" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="备注">
              <el-input v-model="recipientForm.remark" placeholder="选填" maxlength="200" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-row v-if="recipientForm.id == undefined">
          <el-col :span="24">
            <el-form-item label="验证码" prop="verifyCode" :rules="[{ required: true, message: '请输入邮箱验证码', trigger: 'blur' }]">
              <div class="code-row">
                <el-input v-model="recipientForm.verifyCode" placeholder="6 位数字验证码" maxlength="6" />
                <el-button :disabled="codeSeconds > 0 || codeSending" @click="sendCode">
                  {{ codeSeconds > 0 ? codeSeconds + 's 后重发' : '获取验证码' }}
                </el-button>
              </div>
              <div class="code-tip">新增订阅须先向该邮箱发送验证码并回填，防止录入无效邮箱</div>
            </el-form-item>
          </el-col>
        </el-row>
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button type="primary" @click="submitRecipient">确 定</el-button>
          <el-button @click="cancelRecipient">取 消</el-button>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<script setup name="EmailRecipients">
import YunduAvatar from '@/layout/components/YunduAvatar.vue'
import { useYunduRows } from '@/layout/components/useYunduRows'
import {
  getDebugStatus, sendSubscribeCode, listRecipient, addRecipient, updateRecipient, delRecipient, toggleRecipient,
  sendWeather, sendWeatherAll
} from "@/api/email/index"
import { useDevice } from '@/composables/useDevice'
import useUserStore from '@/store/modules/user'

const { proxy } = getCurrentInstance()
const { isMobile } = useDevice()
const user = useUserStore()
const canSendWeatherAll = computed(() => String(user.id) === '1')

// 调试模式
const debugMode = ref(false)
const debugTarget = ref("")
// 收件人
const recipients = ref([])
const recipientLoading = ref(false)
const recipientOpen = ref(false)
const recipientTitle = ref("")

const data = reactive({
  form: { id: undefined, name: undefined, email: undefined, province: undefined, city: undefined, enabled: true, remark: undefined },
  rules: {
    name: [{ required: true, message: "姓名不能为空", trigger: "blur" }],
    email: [
      { required: true, message: "邮箱不能为空", trigger: "blur" },
      { type: "email", message: "请输入正确的邮箱地址", trigger: ["blur", "change"] }
    ]
  }
})

const { form: recipientForm, rules: recipientRules } = toRefs(data)

/** 启用人数统计 */
const enabledCount = computed(() => recipients.value.filter(item => item.enabled).length)

/** 发送确认/提示里的调试模式说明 */
function debugTip() {
  return debugMode.value ? `（调试模式下实际发送到 ${debugTarget.value || '配置的调试邮箱'}）` : ""
}

/** 查询调试模式状态 */
function loadDebugStatus() {
  getDebugStatus().then(res => {
    debugMode.value = !!(res.data && res.data.enabled)
    debugTarget.value = (res.data && res.data.target) || ""
  }).catch(() => {})
}

/** 查询收件人列表 */
function getRecipients() {
  recipientLoading.value = true
  listRecipient().then(res => {
    recipients.value = res.data || []
    recipientLoading.value = false
  }).catch(() => {
    recipientLoading.value = false
  })
}

/** 停用行置灰 */
function recipientRowClass({ row }) {
  return row.enabled ? "" : "row-disabled"
}

/** 表单重置 */
function resetRecipient() {
  recipientForm.value = {
    id: undefined,
    name: undefined,
    email: undefined,
    province: undefined,
    city: undefined,
    verifyCode: undefined,
    enabled: true,
    remark: undefined
  }
  proxy.resetForm("recipientRef")
}

/** 发送订阅邮箱验证码（60 秒冷却，5 分钟有效） */
const codeSeconds = ref(0)
const codeSending = ref(false)
let codeTimer = null
function sendCode() {
  const email = recipientForm.value.email
  if (!email || !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) {
    proxy.$modal.msgError("请先填写有效的邮箱地址")
    return
  }
  codeSending.value = true
  sendSubscribeCode(email).then(() => {
    proxy.$modal.msgSuccess("验证码已发送，5 分钟内有效")
    codeSeconds.value = 60
    window.clearInterval(codeTimer)
    codeTimer = window.setInterval(() => {
      codeSeconds.value--
      if (codeSeconds.value <= 0) window.clearInterval(codeTimer)
    }, 1000)
  }).catch(() => {}).finally(() => {
    codeSending.value = false
  })
}

/** 取消按钮 */
function cancelRecipient() {
  recipientOpen.value = false
  resetRecipient()
}

/** 新增按钮操作 */
function handleAdd() {
  resetRecipient()
  recipientOpen.value = true
  recipientTitle.value = "新增收件人"
}

/** 编辑按钮操作 */
function handleUpdate(row) {
  resetRecipient()
  recipientForm.value = {
    id: row.id,
    name: row.name,
    email: row.email,
    province: row.province,
    city: row.city,
    enabled: row.enabled !== false,
    remark: row.remark
  }
  recipientOpen.value = true
  recipientTitle.value = "编辑收件人"
}

/** 提交新增/编辑表单（新增需邮箱验证码，提交前二次确认） */
function submitRecipient() {
  proxy.$refs["recipientRef"].validate(valid => {
    if (valid) {
      if (recipientForm.value.id != undefined) {
        updateRecipient(recipientForm.value).then(() => {
          proxy.$modal.msgSuccess("修改成功")
          recipientOpen.value = false
          getRecipients()
        })
      } else {
        proxy.$modal.confirm('即将向「' + recipientForm.value.email + '」订阅天气邮件（邮箱已通过验证码验证），是否确认提交？').then(() => {
          return addRecipient(recipientForm.value)
        }).then(() => {
          proxy.$modal.msgSuccess("新增成功")
          recipientOpen.value = false
          getRecipients()
        }).catch(() => {})
      }
    }
  })
}

/** 删除按钮操作 */
function handleDelete(row) {
  proxy.$modal.confirm('是否确认删除收件人「' + row.name + '」？删除后将无法恢复。').then(function () {
    return delRecipient(row.id)
  }).then(() => {
    getRecipients()
    proxy.$modal.msgSuccess("删除成功")
  }).catch(() => {})
}

/** 启用/停用按钮操作 */
function handleToggle(row) {
  const action = row.enabled ? "停用" : "启用"
  const tip = row.enabled
    ? `确定停用「${row.name}」吗？停用后定时任务将不再给 TA 发送天气邮件。`
    : `确定启用「${row.name}」吗？启用后定时任务将恢复给 TA 发送天气邮件。`
  proxy.$modal.confirm(tip).then(function () {
    return toggleRecipient(row.id)
  }).then(() => {
    getRecipients()
    proxy.$modal.msgSuccess("已" + action)
  }).catch(() => {})
}

/** 给单个收件人发送天气邮件 */
function handleSendWeather(row) {
  proxy.$modal.confirm(`确定给「${row.name}」发送天气邮件吗？${debugTip()}`).then(function () {
    return sendWeather(row.id)
  }).then(() => {
    proxy.$modal.msgSuccess("天气邮件已触发发送")
  }).catch(() => {})
}

/** 给所有启用收件人发送天气邮件 */
function handleSendWeatherAll() {
  proxy.$modal.confirm(`确定给所有【启用】的 ${enabledCount.value} 位收件人发送天气邮件吗？${debugTip()}`).then(function () {
    return sendWeatherAll()
  }).then(() => {
    proxy.$modal.msgSuccess("已全部触发发送")
  }).catch(() => {})
}

onMounted(() => {
  loadDebugStatus()
  getRecipients()
})

const previewYunduRow = useYunduRows({
  rows: () => recipients.value,
  fields: { 姓名: 'name', 邮箱: 'email', 省份: 'province', 城市: 'city', 备注: 'remark' },
  person: row => ({ name: row.name || row.email, src: row.avatar }),
})
</script>

<style scoped lang="scss">
.debug-banner {
  margin-bottom: 12px;
}

.stat-col {
  text-align: right;
  line-height: 32px;

  .stat-tag {
    margin-right: 8px;
  }
}

:deep(.el-table .row-disabled) {
  opacity: 0.5;
}

.email-text {
  color: var(--el-text-color-secondary, #909399);
  font-size: 13px;
}

@media (max-width: 991px) {
  .stat-col {
    text-align: left;
    line-height: 1.8;
  }
}

/* 新增订阅的验证码行 */
.code-row {
  display: flex;
  gap: 8px;
  width: 100%;
}

.code-tip {
  width: 100%;
  margin-top: 4px;
  color: var(--admin-muted);
  font-size: 12px;
  line-height: 1.4;
}
</style>
