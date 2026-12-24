<template>
  <div class="app-container">
    <!-- 调试模式横幅 -->
    <el-alert v-if="debugMode" type="warning" :closable="false" show-icon class="debug-banner">
      <template #title>
        当前为调试模式，邮件会发送到<b>{{ debugTarget || '配置的调试邮箱' }}</b>
      </template>
    </el-alert>

    <el-form :model="sendForm" label-width="100px" class="send-form">
      <el-row>
        <el-col :xs="24" :span="canSendToAnyAddress ? 12 : 24">
          <el-form-item label="选择收件人">
            <el-select v-model="sendForm.recipientId" :placeholder="canSendToAnyAddress ? '不选则使用手动输入的邮箱' : '请选择已启用的收件人'" clearable filterable @change="onRecipientChange" style="width: 100%">
              <el-option v-for="item in enabledRecipients" :key="item.id" :label="item.name + '（' + item.email + '）'" :value="item.id" />
            </el-select>
          </el-form-item>
        </el-col>
        <el-col v-if="canSendToAnyAddress" :xs="24" :span="12">
          <el-form-item label="或手动输入邮箱">
            <el-input v-model="sendForm.to" placeholder="someone@qq.com" />
          </el-form-item>
        </el-col>
      </el-row>
      <el-form-item label="邮件主题">
        <el-input v-model="sendForm.subject" placeholder="不填则使用默认主题" />
      </el-form-item>
      <el-form-item label="邮件内容">
        <el-input v-model="sendForm.content" type="textarea" :rows="8" placeholder="支持 HTML 标签，例如：<p>你好！</p>" />
        <div class="hint">上传图片后，可在内容中用 <b>{img0}</b>、<b>{img1}</b>… 指定图片插入位置；不写占位符则自动追加到内容末尾。图片会同时作为附件发送，防止邮箱客户端拦截内嵌图片。</div>
      </el-form-item>
      <el-form-item label="上传图片">
        <el-upload
          v-model:file-list="imageList"
          action="#"
          :auto-upload="false"
          accept="image/*"
          list-type="picture"
          multiple
          class="image-upload"
        >
          <el-button icon="Plus">选择图片</el-button>
          <template #tip>
            <div class="hint">可多选，图片将嵌入正文并作为附件发送。</div>
            <div class="hint">当前可用占位符：<el-tag v-for="(file, index) in imageList" :key="index" size="small" class="ph-tag">{img{{ index }}}</el-tag><span v-if="!imageList.length">未选择图片</span></div>
          </template>
        </el-upload>
      </el-form-item>
      <el-form-item>
        <el-button type="primary" :loading="sendLoading" @click="handleSend">发 送</el-button>
      </el-form-item>
    </el-form>
  </div>
</template>

<script setup name="EmailSend">
import { getDebugStatus, listRecipient, sendEmail } from "@/api/email/index"
import useUserStore from '@/store/modules/user'

const { proxy } = getCurrentInstance()
const user = useUserStore()
const canSendToAnyAddress = computed(() => String(user.id) === '1')

// 调试模式
const debugMode = ref(false)
const debugTarget = ref("")
// 收件人（发送下拉框数据源）
const recipients = ref([])
// 发送邮件
const imageList = ref([])
const sendLoading = ref(false)

const sendForm = ref({
  recipientId: undefined,
  to: "",
  subject: "",
  content: ""
})

/** 启用中的收件人（发送邮件下拉框数据源） */
const enabledRecipients = computed(() => recipients.value.filter(item => item.enabled))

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
  listRecipient().then(res => {
    recipients.value = res.data || []
  }).catch(() => {})
}

/** 选中收件人后清空手动输入的邮箱 */
function onRecipientChange(value) {
  if (value) {
    sendForm.value.to = ""
  }
}

/** 发送自定义邮件 */
function handleSend() {
  const to = canSendToAnyAddress.value ? sendForm.value.to.trim() : ''
  if (!sendForm.value.recipientId && !to) {
    proxy.$modal.msgError(canSendToAnyAddress.value ? '请选择收件人或输入邮箱' : '请选择收件人')
    return
  }
  const target = sendForm.value.recipientId ? recipients.value.find(item => item.id === sendForm.value.recipientId) : null
  const targetDesc = target ? `${target.name}（${target.email}）` : to
  const imgCount = imageList.value.length
  proxy.$modal.confirm(`确认发送邮件？收件人：${targetDesc}；主题：${sendForm.value.subject || '（默认主题）'}；图片：${imgCount} 张${debugTip()}`).then(function () {
    const fd = new FormData()
    if (sendForm.value.recipientId) {
      fd.append("recipientId", sendForm.value.recipientId)
    }
    if (to) {
      fd.append("to", to)
    }
    fd.append("subject", sendForm.value.subject || "")
    fd.append("content", sendForm.value.content || "")
    imageList.value.forEach(file => {
      if (file.raw) {
        fd.append("images", file.raw)
      }
    })
    sendLoading.value = true
    sendEmail(fd).then(() => {
      sendLoading.value = false
      proxy.$modal.msgSuccess(`发送成功${debugTip()}`)
    }).catch(() => {
      sendLoading.value = false
    })
  }).catch(() => {})
}

onMounted(() => {
  loadDebugStatus()
  getRecipients()
})
</script>

<style scoped lang="scss">
.debug-banner {
  margin-bottom: 12px;
}

.send-form {
  max-width: 880px;
}

.image-upload {
  width: 100%;

  .ph-tag {
    margin-right: 6px;
  }
}

.hint {
  width: 100%;
  font-size: 12px;
  color: var(--el-text-color-secondary, #909399);
  line-height: 1.8;
}

/* 发送表单在移动端 label 上置堆叠 */
@media (max-width: 991px) {
  .send-form {
    :deep(.el-form-item) {
      display: block;
    }
    :deep(.el-form-item__label) {
      display: flex;
      justify-content: flex-start;
      width: auto !important;
      height: auto;
      line-height: 1.6;
      padding: 0 0 4px 0;
    }
    :deep(.el-form-item__content) {
      margin-left: 0 !important;
    }
  }
}
</style>
