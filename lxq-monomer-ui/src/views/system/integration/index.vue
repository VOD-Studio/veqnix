<template>
  <div class="app-container integration-settings">
    <header class="page-head">
      <div>
        <h1>站点与集成配置</h1>
        <p class="subtitle">
          集中管理公开站点信息、SMTP 邮件与 AI / 外部服务功能开关。所有 API 密钥、端点与模型标识已统一收口至「<strong>门户管理 → 模型配置</strong>」维护，保存后热生效无需重启。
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
      description="当前可以正常保存非敏感配置（如站点名称、SMTP 地址、功能开关），但无法在后台保存 SMTP 授权码等密文项。请先在部署环境注入 APP_CONFIG_ENCRYPTION_KEY 后重启服务。"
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

      <!-- 3. 功能开关（原和风天气与群机器人 API 设置统一迁至模型配置，此处仅保留各能力是否开启） -->
      <el-tab-pane label="功能开关" name="features">
        <div class="two-col">
          <section class="panel">
            <div class="panel-head panel-head-row">
              <div>
                <h2>AI 与外部扩展功能开关</h2>
                <span>按需开启或关闭各项能力；关闭后立即对群机器人、聊天语音转写与天气订阅生效。API 密钥与端点请在「模型配置」中管理。</span>
              </div>
              <div class="panel-head-actions">
                <el-button type="primary" plain @click="goGlobalBot">前往全局机器人</el-button>
                <el-button type="primary" plain @click="goModelConfig">前往模型配置</el-button>
              </div>
            </div>

            <div class="feature-grid">
              <div
                v-for="item in FEATURE_ITEMS"
                :key="item.key"
                class="feature-card"
                :class="{ 'is-off': forms.features[item.key] !== 'true' }"
              >
                <div class="feature-card-top">
                  <div class="feature-card-title">
                    <strong>{{ item.title }}</strong>
                    <el-tag size="small" :type="item.ready ? 'success' : 'info'" effect="light">
                      {{ item.statusText }}
                    </el-tag>
                  </div>
                  <el-switch
                    v-model="forms.features[item.key]"
                    active-value="true"
                    inactive-value="false"
                    :aria-label="item.title"
                  />
                </div>
                <p class="feature-card-desc">{{ item.desc }}</p>
              </div>
            </div>

            <div v-hasPermi="['system:integration:edit']" class="form-footer feature-footer">
              <el-button type="primary" :loading="savingGroup === 'features'" @click="handleSave('features')">保存功能开关</el-button>
              <el-button text type="primary" @click="goModelConfig">配置 API 密钥与模型 →</el-button>
            </div>
          </section>

          <section v-hasPermi="['system:integration:test']" class="panel side-panel">
            <div class="panel-head">
              <h2>快捷验收：天气查询</h2>
              <span>验证当前在「模型配置」中维护的和风天气凭据与开关状态。</span>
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
    </el-tabs>
  </div>
</template>

<script setup name="SystemIntegration">
import { useRouter } from 'vue-router'
import { Refresh } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import {
  getIntegrationCapabilities,
  getIntegrationConfig,
  saveIntegrationGroup,
  testIntegrationMail,
  testIntegrationWeather
} from '@/api/system/integration'

const router = useRouter()
const activeTab = ref('site')
const loading = ref(false)
const loaded = ref(false)
const encryptionConfigured = ref(false)
const savingGroup = ref('')
const meta = reactive({ site: {}, mail: {}, features: {} })
const forms = reactive({ site: {}, mail: {}, features: {} })
const capabilities = ref({ searchProviders: [], weatherReady: false, mediaActive: {} })
const clearSet = ref(new Set())

const mailTestTo = ref('')
const testingMail = ref(false)
const mailTestResult = ref(null)

const weatherTest = reactive({ province: '北京', city: '北京' })
const testingWeather = ref(false)
const weatherTestResult = ref(null)

const FEATURE_ITEMS = computed(() => {
  const cap = capabilities.value || {}
  const searchList = cap.searchProviders || []
  const media = cap.mediaActive || {}
  return [
    {
      key: 'feature.global_bot.enabled',
      title: '全局机器人总开关',
      desc: '总控全站全局机器人（私聊 + 群聊）；关闭后暂停全部机器人自动回复。',
      ready: true,
      statusText: '内置能力'
    },
    {
      key: 'feature.global_bot.private_chat.enabled',
      title: '全局机器人 1v1 私聊',
      desc: '控制用户直接给全局机器人发私聊消息时是否自动回复。',
      ready: true,
      statusText: '内置能力'
    },
    {
      key: 'feature.global_bot.group_chat.enabled',
      title: '全局机器人群聊响应',
      desc: '控制全局机器人在全站群聊中是否响应 @提及。',
      ready: true,
      statusText: '内置能力'
    },
    {
      key: 'feature.global_bot.auto_friend.enabled',
      title: '全员默认好友与欢迎会话',
      desc: '为全站用户自动建立全局机器人默认私聊会话并发送欢迎语。',
      ready: true,
      statusText: '内置能力'
    },
    {
      key: 'feature.global_bot.style_memory.enabled',
      title: '用户性格与说话风格学习',
      desc: '持续从私聊与群聊发言中记忆每位用户的性格与说话习惯。',
      ready: true,
      statusText: '内置能力'
    },
    {
      key: 'feature.global_bot.style_mirror.enabled',
      title: '「以彼之道还施彼身」风格模仿',
      desc: '回复时自动按照对应用户的说话风格与语气对话。',
      ready: true,
      statusText: '内置能力'
    },
    {
      key: 'feature.group_bot.collab.enabled',
      title: '群协作能力（投票/任务/公告/置顶）',
      desc: '控制机器人是否协助群成员创建与管理投票、任务、公告和置顶。',
      ready: true,
      statusText: '群机器人'
    },
    {
      key: 'feature.group_bot.admin.enabled',
      title: '群管理辅助（改名/禁言/移出/邀请）',
      desc: '控制管理员是否能通过机器人确认流执行群管理操作。',
      ready: true,
      statusText: '群机器人'
    },
    {
      key: 'feature.group_bot.game.enabled',
      title: '代开游戏房间',
      desc: '控制机器人是否允许在私聊与群聊中代开五子棋/斗地主/牛马杀/麻将/狼人杀房间。',
      ready: true,
      statusText: '群机器人'
    },
    {
      key: 'feature.group_bot.activity.enabled',
      title: '群自动行为（欢迎/审核/接话/定时）',
      desc: '总控入群欢迎语、违规提醒、主动接话及每日小结与提醒任务。',
      ready: true,
      statusText: '群机器人'
    },
    {
      key: 'feature.group_bot.personal_query.enabled',
      title: '个人偏好与跨会话私密查询',
      desc: '控制群设置内的个人回复偏好及跨会话私密检索分析面板。',
      ready: true,
      statusText: '群机器人'
    },
    {
      key: 'feature.group_bot.public_tools.enabled',
      title: '公共资料检索（知识库/论坛/岗位）',
      desc: '控制机器人是否可检索平台公开知识库、公开论坛帖子与公开在招岗位。',
      ready: true,
      statusText: '全站工具'
    },
    {
      key: 'feature.web_search.enabled',
      title: '联网搜索与实时新闻',
      desc: '控制群机器人是否允许通过 Tavily / DeepSeek Search 检索网页信息与实时新闻。',
      ready: searchList.length > 0,
      statusText: searchList.length ? `已就绪 · ${searchList.join(' / ')}` : '未配置密钥'
    },
    {
      key: 'feature.weather.enabled',
      title: '和风天气查询与预报',
      desc: '控制每日天气邮件推送、订阅城市明早天气预览以及群机器人实时天气查询。',
      ready: Boolean(cap.weatherReady),
      statusText: cap.weatherReady ? '已就绪 · 和风天气' : '未配置凭据'
    },
    {
      key: 'feature.image_gen.enabled',
      title: 'AI 生成图片',
      desc: '控制群机器人是否允许响应群成员请求调用生图模型生成图片。',
      ready: Boolean(media.image),
      statusText: media.image ? `已就绪 · ${media.image}` : '未配置模型'
    },
    {
      key: 'feature.video_gen.enabled',
      title: 'AI 生成视频',
      desc: '控制群机器人是否允许调用生视频模型生成短视频并发送到群聊。',
      ready: Boolean(media.video),
      statusText: media.video ? `已就绪 · ${media.video}` : '未配置模型'
    },
    {
      key: 'feature.voice_tts.enabled',
      title: '语音合成（TTS）',
      desc: '控制群机器人是否允许将文字合成为语音消息发送到群聊。',
      ready: Boolean(media.voice),
      statusText: media.voice ? `已就绪 · ${media.voice}` : '未配置模型'
    },
    {
      key: 'feature.voice_transcribe.enabled',
      title: '语音转文字（STT）',
      desc: '控制单聊/群聊语音消息转文字以及群机器人音频附件识别能力。',
      ready: Boolean(media.transcribe),
      statusText: media.transcribe ? `已就绪 · ${media.transcribe}` : '未配置模型'
    },
    {
      key: 'feature.video_vision.enabled',
      title: '视频内容理解',
      desc: '控制群机器人是否允许分析群内发送的视频附件画面与声音。',
      ready: Boolean(media.video_vision),
      statusText: media.video_vision ? `已就绪 · ${media.video_vision}` : '未配置模型'
    }
  ]
})

function applyView(data) {
  encryptionConfigured.value = Boolean(data?.encryptionConfigured)
  const groups = data?.groups || {}
  for (const group of ['site', 'mail', 'features']) {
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
    const [cfgRes, capRes] = await Promise.all([
      getIntegrationConfig(),
      getIntegrationCapabilities().catch(() => ({ data: {} }))
    ])
    applyView(cfgRes.data)
    capabilities.value = capRes?.data || {}
  } finally {
    loading.value = false
  }
}

function goGlobalBot() {
  const matched = router.getRoutes().find((r) => r.path?.endsWith('/ai/bot') || r.name === 'AiGlobalBot')
  router.push(matched ? matched.path : '/admin/ai/bot')
}

function goModelConfig() {
  const matched = router.getRoutes().find((r) => r.path?.endsWith('/ai/model') || r.name === 'AiModel')
  router.push(matched ? matched.path : '/admin/forum/ai/model')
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
.panel-head-row {
  flex-direction: row;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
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
.feature-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 14px;
}
.feature-card {
  border: 1px solid var(--admin-divider);
  border-radius: 10px;
  padding: 14px 16px;
  background: var(--admin-bg, transparent);
  transition: border-color .18s ease, opacity .18s ease;
}
.feature-card.is-off {
  opacity: .72;
}
.feature-card-top {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 12px;
}
.feature-card-title {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 6px;
}
.feature-card-title strong {
  font-size: 14.5px;
  font-weight: 600;
}
.feature-card-desc {
  margin: 10px 0 0;
  font-size: 12.5px;
  color: var(--admin-muted);
  line-height: 1.55;
}
.feature-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 10px;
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
  margin-top: 16px;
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
  .field-grid,
  .feature-grid {
    grid-template-columns: 1fr;
  }
}
</style>
