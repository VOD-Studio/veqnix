<template>
  <el-drawer title="用户信息详情" v-model="visible" :direction="isMobile ? 'btt' : 'rtl'"
             :size="isMobile ? 'min(84dvh, 660px)' : '68%'" append-to-body class="detail-drawer">
    <div v-loading="loading" class="drawer-content user-detail">
      <el-alert v-if="detailError" :title="detailError" type="error" :closable="false" />
      <!-- 基本信息 -->
      <h4 class="section-header">基本信息</h4>
      <el-row :gutter="20" class="mb8">
        <el-col :span="12">
          <div class="info-item">
            <label class="info-label">用户名称：</label>
            <span class="info-value plaintext"><YunduAvatar v-if="info.nickName || info.userName" :name="info.nickName || info.userName" :account="info.userName" :src="info.avatar" :size="42" />{{ info.nickName }}</span>
          </div>
        </el-col>
        <el-col :span="12">
          <div class="info-item">
            <label class="info-label">归属部门：</label>
            <span class="info-value plaintext">{{ (info.dept && info.dept.deptName) }}</span>
          </div>
        </el-col>
      </el-row>
      <el-row :gutter="20" class="mb8">
        <el-col :span="12">
          <div class="info-item">
            <label class="info-label">手机号码：</label>
            <span class="info-value plaintext">{{ info.phonenumber }}</span>
          </div>
        </el-col>
        <el-col :span="12">
          <div class="info-item">
            <label class="info-label">邮箱：</label>
            <span class="info-value plaintext">{{ info.email }}</span>
          </div>
        </el-col>
      </el-row>
      <el-row :gutter="20" class="mb8">
        <el-col :span="12">
          <div class="info-item">
            <label class="info-label">登录账号：</label>
            <span class="info-value plaintext">{{ info.userName }}</span>
          </div>
        </el-col>
        <el-col :span="12">
          <div class="info-item">
            <label class="info-label">用户状态：</label>
            <span class="info-value plaintext">
              <el-tag size="small" :type="info.status === '0' ? 'success' : 'danger'">{{ info.status === '0' ? '正常' : '停用' }}</el-tag>
            </span>
          </div>
        </el-col>
      </el-row>
      <el-row :gutter="20" class="mb8">
        <el-col :span="12">
          <div class="info-item">
            <label class="info-label">岗位：</label>
            <span class="info-value plaintext">{{ postNames || '无岗位' }}</span>
          </div>
        </el-col>
        <el-col :span="12">
          <div class="info-item">
            <label class="info-label">用户性别：</label>
            <span class="info-value plaintext">{{ sexLabel }}</span>
          </div>
        </el-col>
      </el-row>
      <el-row :gutter="20" class="mb8">
        <el-col :span="24">
          <div class="info-item full-width">
            <label class="info-label">角色：</label>
            <span class="info-value plaintext">{{ roleNames || '无角色' }}</span>
          </div>
        </el-col>
      </el-row>
      <section aria-labelledby="login-methods-title" :aria-busy="bindingLoading">
        <h4 id="login-methods-title" class="section-header">登录方式与绑定</h4>
        <el-skeleton v-if="bindingLoading" :rows="3" animated />
        <div v-else-if="bindingError" class="binding-error" role="alert">
          {{ bindingError }}
          <el-button link type="primary" @click="loadBindings(currentUserId)">重试</el-button>
        </div>
        <template v-else-if="bindings">
          <el-row :gutter="20">
            <el-col :span="12">
              <div class="info-item">
                <span class="info-label">登录密码</span>
                <span class="info-value plaintext">{{ bindings.hasPassword ? '已设置' : '未设置' }}</span>
              </div>
            </el-col>
            <el-col :span="12">
              <div class="info-item">
                <span class="info-label">手机号</span>
                <span class="info-value plaintext">{{ bindings.phonenumber || '无' }}</span>
              </div>
            </el-col>
          </el-row>
          <div class="info-item">
            <span class="info-label">邮箱</span>
            <span class="info-value plaintext">
              {{ bindings.email || '无' }}
              <el-tag v-if="bindings.email" size="small" :type="bindings.emailVerified ? 'success' : 'warning'">
                {{ bindings.emailVerified ? '已验证' : '未验证' }}
              </el-tag>
            </span>
          </div>
          <div class="info-item">
            <span class="info-label">第三方登录</span>
            <div class="info-value">
              <span v-if="!bindingRows.length">无第三方绑定</span>
              <div v-for="row in bindingRows" :key="row.key" class="binding-row">
                <div>
                  <strong>{{ row.name }}</strong>
                  <span v-if="row.nickname"> · {{ row.nickname }}</span>
                  <span class="binding-mask">{{ row.mask }}</span>
                  <div class="binding-date">绑定于 {{ row.time }}</div>
                </div>
                <el-button v-if="Number(currentUserId) !== 1" v-hasPermi="['system:user:edit']" link type="danger"
                           :aria-label="'解绑' + row.name" :loading="pending === row.key"
                           :disabled="!!pending || !info.userName" @click="confirmUnbind(row)">解绑</el-button>
              </div>
            </div>
          </div>
        </template>
      </section>

      <!-- 其他信息 -->
      <h4 class="section-header">其他信息</h4>
      <el-row :gutter="20" class="mb8">
        <el-col :span="12">
          <div class="info-item">
            <label class="info-label">创建者：</label>
            <span class="info-value plaintext"><YunduAvatar v-if="info.createBy" :name="info.createBy" :account="info.createBy" />{{ info.createBy }}</span>
          </div>
        </el-col>
        <el-col :span="12">
          <div class="info-item">
            <label class="info-label">创建时间：</label>
            <span class="info-value plaintext">{{ info.createTime }}</span>
          </div>
        </el-col>
      </el-row>
      <el-row :gutter="20" class="mb8">
        <el-col :span="12">
          <div class="info-item">
            <label class="info-label">更新者：</label>
            <span class="info-value plaintext">{{ info.updateBy }}</span>
          </div>
        </el-col>
        <el-col :span="12">
          <div class="info-item">
            <label class="info-label">更新时间：</label>
            <span class="info-value plaintext">{{ info.updateTime }}</span>
          </div>
        </el-col>
      </el-row>
      <el-row :gutter="20" class="mb8">
        <el-col :span="12">
          <div class="info-item">
            <label class="info-label">最后登录IP：</label>
            <span class="info-value plaintext">{{ info.loginIp }}</span>
          </div>
        </el-col>
        <el-col :span="12">
          <div class="info-item">
            <label class="info-label">最后登录时间：</label>
            <span class="info-value plaintext">{{ info.loginDate }}</span>
          </div>
        </el-col>
      </el-row>
      <el-row :gutter="20" class="mb8">
        <el-col :span="24">
          <div class="info-item full-width">
            <label class="info-label">备注：</label>
            <span class="info-value plaintext">{{ info.remark }}</span>
          </div>
        </el-col>
      </el-row>
    </div>
  </el-drawer>
</template>

<script setup>
import YunduAvatar from '@/layout/components/YunduAvatar.vue'
import feedback from '@/utils/feedback'
import { ElMessageBox } from 'element-plus'
import { getUser, getUserBindings, unbindUserSocial, unbindUserWechat } from '@/api/system/user'
import { useDevice } from '@/composables/useDevice'

const { isMobile } = useDevice()

const visible = ref(false)
const loading = ref(false)
const info = ref({})
const detailError = ref('')
const currentUserId = ref()
const bindings = ref(null)
const bindingLoading = ref(false)
const bindingError = ref('')
const pending = ref('')
let generation = 0

const bindingRows = computed(() => {
  const { social = [], wechat = [] } = bindings.value || {}
  return [
    ...social.map((item, index) => ({
      key: 'social-' + index, name: ({ qq: 'QQ', google: 'Google' })[item.provider] || item.provider,
      provider: item.provider, mask: item.maskedSubject, time: item.boundAt,
      count: social.filter(other => other.provider === item.provider).length
    })),
    ...wechat.map(item => ({
      key: 'wechat-' + item.id, name: item.platform === 'OA' ? '微信公众平台' : '微信开放平台',
      bindId: item.id, nickname: item.nickname, mask: item.maskedOpenid, time: item.bindTime
    }))
  ]
})

async function loadBindings(userId) {
  const version = generation
  bindingLoading.value = true
  bindingError.value = ''
  try {
    const { data } = await getUserBindings(userId)
    if (version === generation) bindings.value = data
  } catch (error) {
    if (version === generation) bindingError.value = error.message || '登录方式加载失败'
  } finally {
    if (version === generation) bindingLoading.value = false
  }
}

async function confirmUnbind(row) {
  if (pending.value || !info.value.userName) return
  const userId = currentUserId.value
  const version = generation
  const target = row.count > 1 ? '全部 ' + row.count + ' 条 ' + row.name : row.name + ' ' + row.mask
  const message = '确认解除用户 ' + info.value.userName + ' 的 ' + target + ' 绑定？解绑后该用户将不能再使用此方式登录这个账号。'
  pending.value = row.key
  try {
    await ElMessageBox.confirm(message, '确认解绑', {
      type: 'warning', confirmButtonText: '确认解绑', cancelButtonText: '取消', autofocus: false
    })
    if (version !== generation || !visible.value) return
    if (row.provider) await unbindUserSocial(userId, row.provider)
    else await unbindUserWechat(userId, row.bindId)
    feedback.success(row.name + ' 已解绑')
    if (version === generation) await loadBindings(userId)
  } catch {
    // 取消时保留原列表，请求失败时由统一拦截器展示后端业务错误。
  } finally {
    if (version === generation) pending.value = ''
  }
}
const postOptions = ref([])
const roleOptions = ref([])

const { sys_user_sex } = useDict("sys_user_sex")

const sexLabel = computed(() => selectDictLabel(sys_user_sex.value, info.value.sex) || '-')

const postNames = computed(() => {
  if (!postOptions.value.length || !info.value.postIds) return ''
  return postOptions.value.filter(p => info.value.postIds?.includes(p.postId)).map(p => p.postName).join('、') || ''
})

const roleNames = computed(() => {
  if (!roleOptions.value.length || !info.value.roleIds) return ''
  return roleOptions.value.filter(r => info.value.roleIds?.includes(r.roleId)).map(r => r.roleName).join('、') || ''
})

const open = async (userId) => {
  const version = ++generation
  currentUserId.value = userId
  visible.value = true
  loading.value = true
  detailError.value = ''
  info.value = {}
  bindings.value = null
  pending.value = ''
  loadBindings(userId)
  try {
    const res = await getUser(userId)
    if (version !== generation) return
    info.value = { ...res.data, postIds: res.postIds || [], roleIds: res.roleIds || [] }
    postOptions.value = res.posts || []
    roleOptions.value = res.roles || []
  } catch (error) {
    if (version === generation) detailError.value = error.message || '用户详情加载失败'
  } finally {
    if (version === generation) loading.value = false
  }
}

defineExpose({
  open
})
</script>

<style scoped>
.detail-drawer .drawer-content.user-detail .info-label { width: clamp(90px, 9vw, 136px); }
.user-detail .info-value { min-width: 0; }
.binding-row, .binding-error {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding-bottom: 9px;
}
.binding-row + .binding-row { border-top: 1px solid var(--el-border-color-lighter); padding-top: 10px; }
.binding-row strong { font-weight: 600; }
.binding-mask { margin-left: 8px; font-family: monospace; }
.binding-date { color: var(--el-text-color-secondary); font-size: 12px; font-variant-numeric: tabular-nums; }
.binding-row .el-button { min-height: 36px; flex: none; }
.binding-error { color: var(--el-color-danger); }
@media (max-width: 900px) {
  .detail-drawer .drawer-content.user-detail .info-item { flex-direction: column; }
  .detail-drawer .drawer-content.user-detail .info-label { width: auto; text-align: left; margin: 0; }
  .user-detail .info-value { width: 100%; }
  .binding-row .el-button { min-width: 44px; min-height: 44px; }
}
</style>
