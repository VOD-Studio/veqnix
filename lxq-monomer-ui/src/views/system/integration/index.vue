<template>
  <div class="app-container integration-settings">
    <header class="page-head">
      <div>
        <h1>站点与集成配置</h1>
        <p class="subtitle">
          集中管理公开站点信息、SMTP 邮件、和风天气与群机器人外部服务。优先级：<strong>后台已保存值 &gt; 环境变量兜底</strong>，保存后热生效无需重启。
        </p>
      </div>
      <div class="head-actions">
        <el-tag :type="encryptionConfigured ? 'success' : 'warning'" effect="light">
          {{ encryptionConfigured ? 'AES-256-GCM 密文主密钥已就绪' : '未配置 APP_CONFIG_ENCRYPTION_KEY（仅可改非密文项）' }}
        </el-tag>
        <el-button :icon="Refresh" :loading="loading" @click="loadConfig">刷新</el-button>
      </div>
    </header>

    <el-alert
      v-if="loaded && !encryptionConfigured"
      type="warning"
      show-icon
      :closable="false"
      title="未检测到服务端环境变量 APP_CONFIG_ENCRYPTION_KEY（至少 16 位字符）"
      description="当前可以正常保存非敏感配置（如站点名称、SMTP 地址、模型名称），但无法在后台保存密码、授权码、私钥或 API Key。请先在部署环境注入 APP_CONFIG_ENCRYPTION_KEY 后重启服务。"
    />

    <el-skeleton v-if="!loaded && loading" animated :rows="8" />

    <el-tabs v-if="loaded" v-model="activeTab" class="integration-tabs">
      <!-- 1. 站点信息 -->
      <el-tab-pane label="站点信息" name="site">
        <section class="panel">
          <div class="panel-head">
            <h2>公开站点展示信息</h2>
            <span>匿名可读，仅包含对外公开展示字段，不含任何密钥。</span>
          </div>
          <el-form label-position="top" class="setting-form">
            <div class="field-grid">
              <el-form-item>
                <template #label>
                  <span class="label-row">
                    <span>站点名称</span>
                    <el-tag size="small" :type="sourceTagType('site', 'site.name')">{{ sourceLabel('site', 'site.name') }}</el-tag>
                  </span>
                </template>
                <el-input v-model="forms.site['site.name']" placeholder="例如：LXQ 云门户" clearable />
                <p class="hint">用于门户页脚、隐私政策与用户服务协议的页面标题和品牌展示。</p>
              </el-form-item>

              <el-form-item>
                <template #label>
                  <span class="label-row">
                    <span>公开访问地址（HTTPS Origin）</span>
                    <el-tag size="small" :type="sourceTagType('site', 'site.public_origin')">{{ sourceLabel('site', 'site.public_origin') }}</el-tag>
                  </span>
                </template>
                <el-input v-model="forms.site['site.public_origin']" placeholder="https://example.com（不带末尾斜杠）" clearable />
                <p class="hint">用于站内链接预览识别与下载页域名展示；留空则回退部署环境变量。</p>
              </el-form-item>

              <el-form-item>
                <template #label>
                  <span class="label-row">
                    <span>公开联系邮箱（隐私政策 / 服务协议）</span>
                    <el-tag size="small" :type="sourceTagType('site', 'site.contact_email')">{{ sourceLabel('site', 'site.contact_email') }}</el-tag>
                  </span>
                </template>
                <el-input v-model="forms.site['site.contact_email']" placeholder="contact@example.com" clearable />
                <p class="hint">
                  自动同步展示在
                  <a class="hint-link" href="/privacy#rights" target="_blank" rel="noopener">隐私政策</a> 与
                  <a class="hint-link" href="/terms#contact" target="_blank" rel="noopener">用户服务协议</a>
                  页面，保存后刷新即生效；留空则回退环境变量 <code>SITE_CONTACT_EMAIL</code>。
                </p>
              </el-form-item>

              <el-form-item>
                <template #label>
                  <span class="label-row">
                    <span>首页落款无障碍文案</span>
                    <el-tag size="small" :type="sourceTagType('site', 'site.signature_label')">{{ sourceLabel('site', 'site.signature_label') }}</el-tag>
                  </span>
                </template>
                <el-input v-model="forms.site['site.signature_label']" placeholder="站长签名" clearable />
              </el-form-item>
            </div>
            <div v-hasPermi="['system:integration:edit']" class="form-footer">
              <el-button type="primary" :loading="savingGroup === 'site'" @click="handleSave('site')">保存站点信息</el-button>
            </div>
          </el-form>
        </section>
      </el-tab-pane>

      <!-- 2. 邮件服务 -->
      <el-tab-pane label="邮件服务 (SMTP)" name="mail">
        <div class="two-col">
          <section class="panel">
            <div class="panel-head">
              <h2>SMTP 发信与通知设置</h2>
              <span>同时服务于验证码、邮件订阅、每日天气及 HR 招聘通知。</span>
            </div>
            <el-form label-position="top" class="setting-form">
              <div class="field-grid">
                <el-form-item>
                  <template #label>
                    <span class="label-row">
                      <span>SMTP 服务器</span>
                      <el-tag size="small" :type="sourceTagType('mail', 'mail.smtp.host')">{{ sourceLabel('mail', 'mail.smtp.host') }}</el-tag>
                    </span>
                  </template>
                  <el-input v-model="forms.mail['mail.smtp.host']" placeholder="smtp.qq.com" clearable />
                </el-form-item>

                <el-form-item>
                  <template #label>
                    <span class="label-row">
                      <span>SMTP 端口</span>
                      <el-tag size="small" :type="sourceTagType('mail', 'mail.smtp.port')">{{ sourceLabel('mail', 'mail.smtp.port') }}</el-tag>
                    </span>
                  </template>
                  <el-input v-model="forms.mail['mail.smtp.port']" placeholder="465（SSL）或 587（STARTTLS）" clearable />
                </el-form-item>

                <el-form-item>
                  <template #label>
                    <span class="label-row">
                      <span>发件人邮箱账号</span>
                      <el-tag size="small" :type="sourceTagType('mail', 'mail.smtp.username')">{{ sourceLabel('mail', 'mail.smtp.username') }}</el-tag>
                    </span>
                  </template>
                  <el-input v-model="forms.mail['mail.smtp.username']" placeholder="noreply@example.com" clearable />
                </el-form-item>

                <el-form-item>
                  <template #label>
                    <span class="label-row">
                      <span>SMTP 授权码 / 密码（密文存储）</span>
                      <el-tag size="small" :type="sourceTagType('mail', 'mail.smtp.password')">{{ sourceLabel('mail', 'mail.smtp.password') }}</el-tag>
                    </span>
                  </template>
                  <div class="secret-row">
                    <el-input
                      v-model="forms.mail['mail.smtp.password']"
                      type="password"
                      show-password
                      autocomplete="new-password"
                      :disabled="clearSet.has('mail.smtp.password')"
                      :placeholder="secretPlaceholder('mail', 'mail.smtp.password', '输入新的 SMTP 授权码')"
                    />
                    <el-button
                      v-if="hasDbOverride('mail', 'mail.smtp.password')"
                      text
                      type="danger"
                      @click="toggleClear('mail.smtp.password')"
                    >
                      {{ clearSet.has('mail.smtp.password') ? '取消清除' : '清除已存密文' }}
                    </el-button>
                  </div>
                </el-form-item>

                <el-form-item label="启用 SSL 加密">
                  <el-switch v-model="forms.mail['mail.smtp.ssl']" active-value="true" inactive-value="false" />
                </el-form-item>

                <el-form-item label="启用 SMTP 认证">
                  <el-switch v-model="forms.mail['mail.smtp.auth']" active-value="true" inactive-value="false" />
                </el-form-item>

                <el-form-item label="HR 招聘邮件通知">
                  <el-switch v-model="forms.mail['mail.hr.enabled']" active-value="true" inactive-value="false" />
                </el-form-item>

                <el-form-item>
                  <template #label>
                    <span class="label-row">
                      <span>HR 抄送邮箱</span>
                      <el-tag size="small" :type="sourceTagType('mail', 'mail.hr.address')">{{ sourceLabel('mail', 'mail.hr.address') }}</el-tag>
                    </span>
                  </template>
                  <el-input v-model="forms.mail['mail.hr.address']" placeholder="hr@example.com（可选）" clearable />
                </el-form-item>

                <el-form-item label="邮件调试重定向模式">
                  <el-switch v-model="forms.mail['mail.debug.enabled']" active-value="true" inactive-value="false" />
                  <p class="hint">开启后所有外发邮件统一重定向到下方调试邮箱，防止测试误发真实用户。</p>
                </el-form-item>

                <el-form-item>
                  <template #label>
                    <span class="label-row">
                      <span>调试重定向目标邮箱</span>
                      <el-tag size="small" :type="sourceTagType('mail', 'mail.debug.target')">{{ sourceLabel('mail', 'mail.debug.target') }}</el-tag>
                    </span>
                  </template>
                  <el-input v-model="forms.mail['mail.debug.target']" placeholder="debug@example.com" clearable />
                </el-form-item>
              </div>
              <div v-hasPermi="['system:integration:edit']" class="form-footer">
                <el-button type="primary" :loading="savingGroup === 'mail'" @click="handleSave('mail')">保存邮件配置</el-button>
              </div>
            </el-form>
          </section>

          <section v-hasPermi="['system:integration:test']" class="panel side-panel">
            <div class="panel-head">
              <h2>发送测试邮件</h2>
              <span>保存配置后立即验证当前 SMTP 账号与授权码是否可用。</span>
            </div>
            <el-form label-position="top">
              <el-form-item label="测试收件人邮箱">
                <el-input v-model="mailTestTo" placeholder="输入用于接收测试邮件的邮箱" clearable />
              </el-form-item>
              <el-button type="primary" plain :loading="testingMail" @click="handleTestMail">发送测试邮件</el-button>
            </el-form>
            <el-alert
              v-if="mailTestResult"
              class="test-result"
              :type="mailTestResult.ok ? 'success' : 'error'"
              :title="mailTestResult.message"
              show-icon
              :closable="false"
            />
          </section>
        </div>
      </el-tab-pane>

      <!-- 3. 和风天气 -->
      <el-tab-pane label="和风天气" name="weather">
        <div class="two-col">
          <section class="panel">
            <div class="panel-head">
              <h2>和风天气 EdDSA (JWT) 凭据</h2>
              <span>用于每日天气订阅邮件与群机器人实时天气查询，支持保存后立即生效。</span>
            </div>
            <el-form label-position="top" class="setting-form">
              <el-form-item>
                <template #label>
                  <span class="label-row">
                    <span>专属 API Host</span>
                    <el-tag size="small" :type="sourceTagType('weather', 'weather.hf.host')">{{ sourceLabel('weather', 'weather.hf.host') }}</el-tag>
                  </span>
                </template>
                <el-input v-model="forms.weather['weather.hf.host']" placeholder="https://xxxx.re.qweatherapi.com" clearable />
                <p class="hint">仅允许公网 HTTPS 域名，服务端自动校验防内网 SSRF。</p>
              </el-form-item>

              <div class="field-grid">
                <el-form-item>
                  <template #label>
                    <span class="label-row">
                      <span>凭据 ID（Kid）</span>
                      <el-tag size="small" :type="sourceTagType('weather', 'weather.hf.kid')">{{ sourceLabel('weather', 'weather.hf.kid') }}</el-tag>
                    </span>
                  </template>
                  <el-input v-model="forms.weather['weather.hf.kid']" placeholder="和风天气控制台 Key ID" clearable />
                </el-form-item>

                <el-form-item>
                  <template #label>
                    <span class="label-row">
                      <span>项目/账号标识（Sub）</span>
                      <el-tag size="small" :type="sourceTagType('weather', 'weather.hf.sub')">{{ sourceLabel('weather', 'weather.hf.sub') }}</el-tag>
                    </span>
                  </template>
                  <el-input v-model="forms.weather['weather.hf.sub']" placeholder="和风天气控制台 Project/Account ID" clearable />
                </el-form-item>
              </div>

              <el-form-item>
                <template #label>
                  <span class="label-row">
                    <span>Ed25519 私钥 PEM（密文存储）</span>
                    <el-tag size="small" :type="sourceTagType('weather', 'weather.hf.private_key')">{{ sourceLabel('weather', 'weather.hf.private_key') }}</el-tag>
                  </span>
                </template>
                <el-input
                  v-model="forms.weather['weather.hf.private_key']"
                  type="textarea"
                  :rows="4"
                  class="mono-input"
                  :disabled="clearSet.has('weather.hf.private_key')"
                  :placeholder="secretPlaceholder('weather', 'weather.hf.private_key', '粘贴完整 PKCS#8 PEM 私钥（-----BEGIN PRIVATE KEY----- ...）')"
                />
                <div v-if="hasDbOverride('weather', 'weather.hf.private_key')" class="secret-footer">
                  <el-button text type="danger" @click="toggleClear('weather.hf.private_key')">
                    {{ clearSet.has('weather.hf.private_key') ? '取消清除私钥' : '清除已存私钥' }}
                  </el-button>
                </div>
              </el-form-item>

              <div v-hasPermi="['system:integration:edit']" class="form-footer">
                <el-button type="primary" :loading="savingGroup === 'weather'" @click="handleSave('weather')">保存天气配置</el-button>
              </div>
            </el-form>
          </section>

          <section v-hasPermi="['system:integration:test']" class="panel side-panel">
            <div class="panel-head">
              <h2>测试天气查询</h2>
              <span>使用当前生效的私钥与 Host 查询实况天气。</span>
            </div>
            <el-form label-position="top">
              <el-form-item label="省份">
                <el-input v-model="weatherTest.province" placeholder="例如：北京" />
              </el-form-item>
              <el-form-item label="城市">
                <el-input v-model="weatherTest.city" placeholder="例如：北京" />
              </el-form-item>
              <el-button type="primary" plain :loading="testingWeather" @click="handleTestWeather">测试天气查询</el-button>
            </el-form>
            <el-alert
              v-if="weatherTestResult"
              class="test-result"
              :type="weatherTestResult.ok ? 'success' : 'error'"
              :title="weatherTestResult.message"
              :description="weatherTestResult.detail"
              show-icon
              :closable="false"
            />
          </section>
        </div>
      </el-tab-pane>

      <!-- 4. 群机器人能力 -->
      <el-tab-pane label="群机器人能力" name="group_bot">
        <section class="panel">
          <div class="panel-head">
            <h2>联网搜索与多模态媒体服务</h2>
            <span>主对话/视觉/向量模型请在「AI助手 → 模型配置」中维护；此处配置群机器人联网搜索与音视频/生图扩展。</span>
          </div>
          <el-form label-position="top" class="setting-form">
            <div class="field-grid">
              <el-form-item>
                <template #label>
                  <span class="label-row">
                    <span>Tavily 联网搜索 Key（密文）</span>
                    <el-tag size="small" :type="sourceTagType('group_bot', 'group_bot.search_key')">{{ sourceLabel('group_bot', 'group_bot.search_key') }}</el-tag>
                  </span>
                </template>
                <div class="secret-row">
                  <el-input
                    v-model="forms.group_bot['group_bot.search_key']"
                    type="password"
                    show-password
                    autocomplete="new-password"
                    :disabled="clearSet.has('group_bot.search_key')"
                    :placeholder="secretPlaceholder('group_bot', 'group_bot.search_key', 'tvly-...')"
                  />
                  <el-button
                    v-if="hasDbOverride('group_bot', 'group_bot.search_key')"
                    text
                    type="danger"
                    @click="toggleClear('group_bot.search_key')"
                  >
                    {{ clearSet.has('group_bot.search_key') ? '取消清除' : '清除' }}
                  </el-button>
                </div>
              </el-form-item>

              <el-form-item>
                <template #label>
                  <span class="label-row">
                    <span>DeepSeek Search 兜底 Key（密文）</span>
                    <el-tag size="small" :type="sourceTagType('group_bot', 'group_bot.deepseek_search_key')">{{ sourceLabel('group_bot', 'group_bot.deepseek_search_key') }}</el-tag>
                  </span>
                </template>
                <div class="secret-row">
                  <el-input
                    v-model="forms.group_bot['group_bot.deepseek_search_key']"
                    type="password"
                    show-password
                    autocomplete="new-password"
                    :disabled="clearSet.has('group_bot.deepseek_search_key')"
                    :placeholder="secretPlaceholder('group_bot', 'group_bot.deepseek_search_key', 'Tavily 额度耗尽时自动回退')"
                  />
                  <el-button
                    v-if="hasDbOverride('group_bot', 'group_bot.deepseek_search_key')"
                    text
                    type="danger"
                    @click="toggleClear('group_bot.deepseek_search_key')"
                  >
                    {{ clearSet.has('group_bot.deepseek_search_key') ? '取消清除' : '清除' }}
                  </el-button>
                </div>
              </el-form-item>

              <el-form-item>
                <template #label>
                  <span class="label-row">
                    <span>多模态媒体服务地址（OpenAI 兼容）</span>
                    <el-tag size="small" :type="sourceTagType('group_bot', 'group_bot.media_base')">{{ sourceLabel('group_bot', 'group_bot.media_base') }}</el-tag>
                  </span>
                </template>
                <el-input v-model="forms.group_bot['group_bot.media_base']" placeholder="https://api.example.com/v1" clearable />
              </el-form-item>

              <el-form-item>
                <template #label>
                  <span class="label-row">
                    <span>多模态媒体 API Key（密文）</span>
                    <el-tag size="small" :type="sourceTagType('group_bot', 'group_bot.media_key')">{{ sourceLabel('group_bot', 'group_bot.media_key') }}</el-tag>
                  </span>
                </template>
                <div class="secret-row">
                  <el-input
                    v-model="forms.group_bot['group_bot.media_key']"
                    type="password"
                    show-password
                    autocomplete="new-password"
                    :disabled="clearSet.has('group_bot.media_key')"
                    :placeholder="secretPlaceholder('group_bot', 'group_bot.media_key', '输入媒体服务 API Key')"
                  />
                  <el-button
                    v-if="hasDbOverride('group_bot', 'group_bot.media_key')"
                    text
                    type="danger"
                    @click="toggleClear('group_bot.media_key')"
                  >
                    {{ clearSet.has('group_bot.media_key') ? '取消清除' : '清除' }}
                  </el-button>
                </div>
              </el-form-item>

              <el-form-item label="生图模型（IMAGE_MODEL）">
                <el-input v-model="forms.group_bot['group_bot.image_model']" placeholder="可选" clearable />
              </el-form-item>

              <el-form-item label="生视频模型（VIDEO_MODEL）">
                <el-input v-model="forms.group_bot['group_bot.video_model']" placeholder="可选" clearable />
              </el-form-item>

              <el-form-item label="语音合成模型（VOICE_MODEL）">
                <el-input v-model="forms.group_bot['group_bot.voice_model']" placeholder="可选" clearable />
              </el-form-item>

              <el-form-item label="语音合成音色（VOICE）">
                <el-input v-model="forms.group_bot['group_bot.voice']" placeholder="默认 alloy" clearable />
              </el-form-item>

              <el-form-item label="语音转文字模型（TRANSCRIBE_MODEL）">
                <el-input v-model="forms.group_bot['group_bot.transcribe_model']" placeholder="同时用于聊天语音转文字" clearable />
              </el-form-item>

              <el-form-item label="视频理解模型（VISION_MODEL）">
                <el-input v-model="forms.group_bot['group_bot.vision_model']" placeholder="可选" clearable />
              </el-form-item>
            </div>

            <div v-hasPermi="['system:integration:edit']" class="form-footer">
              <el-button type="primary" :loading="savingGroup === 'group_bot'" @click="handleSave('group_bot')">保存群机器人配置</el-button>
            </div>
          </el-form>
        </section>
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<script setup name="SystemIntegration">
import { Refresh } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import {
  getIntegrationConfig,
  saveIntegrationGroup,
  testIntegrationMail,
  testIntegrationWeather
} from '@/api/system/integration'

const activeTab = ref('site')
const loading = ref(false)
const loaded = ref(false)
const encryptionConfigured = ref(false)
const savingGroup = ref('')
const meta = reactive({ site: {}, mail: {}, weather: {}, group_bot: {} })
const forms = reactive({ site: {}, mail: {}, weather: {}, group_bot: {} })
const clearSet = ref(new Set())

const mailTestTo = ref('')
const testingMail = ref(false)
const mailTestResult = ref(null)

const weatherTest = reactive({ province: '北京', city: '北京' })
const testingWeather = ref(false)
const weatherTestResult = ref(null)

function applyView(data) {
  encryptionConfigured.value = Boolean(data?.encryptionConfigured)
  const groups = data?.groups || {}
  for (const group of ['site', 'mail', 'weather', 'group_bot']) {
    const entries = groups[group] || {}
    meta[group] = entries
    const nextForm = {}
    for (const [key, item] of Object.entries(entries)) {
      nextForm[key] = item.secret ? '' : String(item.value ?? '')
    }
    forms[group] = nextForm
  }
  clearSet.value = new Set()
  loaded.value = true
}

async function loadConfig() {
  loading.value = true
  try {
    const res = await getIntegrationConfig()
    applyView(res.data)
  } finally {
    loading.value = false
  }
}

function fieldMeta(group, key) {
  return meta[group]?.[key] || { source: 'none', configured: false, hasDbOverride: false, masked: '', secret: false }
}

function sourceLabel(group, key) {
  const src = fieldMeta(group, key).source
  if (src === 'db') return '后台配置'
  if (src === 'env') return '环境变量'
  if (src === 'broken') return '密文不可读'
  return '未配置'
}

function sourceTagType(group, key) {
  const src = fieldMeta(group, key).source
  if (src === 'db') return 'primary'
  if (src === 'env') return 'info'
  if (src === 'broken') return 'danger'
  return 'info'
}

function hasDbOverride(group, key) {
  return Boolean(fieldMeta(group, key).hasDbOverride)
}

function secretPlaceholder(group, key, fallback) {
  if (clearSet.value.has(key)) return '本次保存将清除后台密文，恢复环境变量兜底'
  const m = fieldMeta(group, key)
  if (m.broken) return '主密钥已变化导致旧密文不可读，请重新输入新值'
  if (m.configured && m.masked) return `已配置（${m.masked}），留空保留原值`
  return fallback
}

function toggleClear(key) {
  const next = new Set(clearSet.value)
  if (next.has(key)) next.delete(key)
  else next.add(key)
  clearSet.value = next
}

async function handleSave(group) {
  savingGroup.value = group
  try {
    const groupKeys = Object.keys(meta[group] || {})
    const clearKeys = groupKeys.filter((key) => clearSet.value.has(key))
    const values = {}
    for (const key of groupKeys) {
      if (clearSet.value.has(key)) continue
      values[key] = String(forms[group]?.[key] ?? '')
    }
    const res = await saveIntegrationGroup(group, { values, clearKeys })
    applyView(res.data)
    ElMessage.success('配置已保存并立即生效')
  } finally {
    savingGroup.value = ''
  }
}

async function handleTestMail() {
  const to = mailTestTo.value.trim()
  if (!to) {
    ElMessage.warning('请先填写测试收件人邮箱')
    return
  }
  testingMail.value = true
  mailTestResult.value = null
  try {
    const res = await testIntegrationMail(to)
    mailTestResult.value = { ok: true, message: res.msg || '测试邮件发送成功' }
  } catch (err) {
    mailTestResult.value = { ok: false, message: err?.message || '测试邮件发送失败' }
  } finally {
    testingMail.value = false
  }
}

async function handleTestWeather() {
  testingWeather.value = true
  weatherTestResult.value = null
  try {
    const res = await testIntegrationWeather(weatherTest.province, weatherTest.city)
    const d = res.data || {}
    weatherTestResult.value = {
      ok: true,
      message: `${d.location || weatherTest.city}：${d.text || ''} ${d.temp || ''}℃`,
      detail: `体感 ${d.feelsLike || '-'}℃，相对湿度 ${d.humidity || '-'}%，观测时间 ${d.obsTime || '-'}`
    }
  } catch (err) {
    weatherTestResult.value = { ok: false, message: err?.message || '和风天气查询失败', detail: '' }
  } finally {
    testingWeather.value = false
  }
}

onMounted(loadConfig)
</script>

<style scoped>
.integration-settings {
  --gap: clamp(14px, 2vw, 22px);
  display: grid;
  gap: var(--gap);
  color: var(--admin-text);
}
.page-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  flex-wrap: wrap;
  gap: 12px;
}
.page-head h1 {
  margin: 0;
  font-size: 22px;
}
.subtitle {
  margin: 6px 0 0;
  font-size: 13px;
  color: var(--admin-muted);
  line-height: 1.6;
}
.head-actions {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.two-col {
  display: grid;
  grid-template-columns: minmax(0, 1.55fr) minmax(260px, 0.85fr);
  gap: var(--gap);
  align-items: start;
}
.panel {
  min-width: 0;
  background: var(--admin-surface);
  border: 1px solid var(--admin-divider);
  border-radius: 10px;
  padding: var(--gap);
}
.panel-head {
  display: flex;
  flex-direction: column;
  gap: 4px;
  margin-bottom: 18px;
  padding-bottom: 12px;
  border-bottom: 1px solid var(--admin-divider);
}
.panel-head h2 {
  margin: 0;
  font-size: 16px;
}
.panel-head span {
  font-size: 12.5px;
  color: var(--admin-muted);
}
.field-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 4px 20px;
}
.label-row {
  display: inline-flex;
  align-items: center;
  gap: 8px;
}
.secret-row {
  display: flex;
  width: 100%;
  gap: 8px;
  align-items: center;
}
.secret-footer {
  margin-top: 4px;
}
.mono-input :deep(textarea) {
  font-family: var(--admin-mono);
  font-size: 12.5px;
}
.hint {
  margin: 4px 0 0;
  font-size: 12px;
  color: var(--admin-muted);
  line-height: 1.5;
}
.hint-link {
  color: var(--admin-accent, var(--el-color-primary));
  text-decoration: underline;
  text-underline-offset: 2px;
}
.form-footer {
  margin-top: 12px;
  padding-top: 14px;
  border-top: 1px solid var(--admin-divider);
}
.test-result {
  margin-top: 14px;
}
@media (max-width: 1024px) {
  .two-col {
    grid-template-columns: 1fr;
  }
}
@media (max-width: 720px) {
  .field-grid {
    grid-template-columns: 1fr;
  }
}
</style>
