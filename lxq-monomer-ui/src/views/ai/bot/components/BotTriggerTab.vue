<template>
  <div class="bot-trigger-tab">
    <!-- 4 张 Porcelain 刻度指标卡 -->
    <section class="kpi-grid" aria-label="运行指标">
      <article class="kpi-card">
        <div class="kpi-top">
          <span>覆盖群聊范围</span>
          <span class="kpi-pill" :class="policyForm.coverAllGroups ? 'is-ok' : 'is-warn'">
            {{ policyForm.coverAllGroups ? '全部生效' : '白名单模式' }}
          </span>
        </div>
        <div class="kpi-val">
          <strong>{{ activeCoveredGroups }}</strong>
          <small>/ {{ stats.totalGroups || 0 }} 个群</small>
        </div>
        <div class="kpi-foot">
          <div class="kpi-meta">
            <span>{{ policyForm.coverAllGroups ? `禁用群 ${stats.disabledGroups || 0}` : `白名单 ${stats.whitelistedGroups || 0}` }}</span>
            <span>降频群 {{ stats.throttledGroups || 0 }}</span>
          </div>
          <div class="kpi-bars" aria-hidden="true">
            <i v-for="n in 16" :key="n" :class="{ filled: n <= groupCoverSegments, toneAccent: true }" />
          </div>
        </div>
      </article>

      <article class="kpi-card">
        <div class="kpi-top">
          <span>今日有效接话</span>
          <span class="kpi-pill is-ok">有用率 {{ stats.helpfulRate ?? 100 }}%</span>
        </div>
        <div class="kpi-val">
          <strong>{{ stats.todayReplies || 0 }}</strong>
          <small>次实际回复</small>
        </div>
        <div class="kpi-foot">
          <div class="kpi-meta">
            <span>直接 {{ Math.max(0, (stats.todayReplies || 0) - (stats.todayProactiveReplies || 0)) }}</span>
            <span>主动/跟进 {{ stats.todayProactiveReplies || 0 }}（跟进 {{ stats.todayFollowupReplies || 0 }}）</span>
          </div>
          <div class="kpi-bars" aria-hidden="true">
            <i v-for="n in 16" :key="n" :class="{ filled: n <= replySegments, toneInk: n <= directSegments, toneAccent: n > directSegments && n <= replySegments }" />
          </div>
        </div>
      </article>

      <article class="kpi-card">
        <div class="kpi-top">
          <span>风格档案沉淀</span>
          <span class="kpi-pill is-neutral">{{ stats.totalSamples || 0 }} 条样本</span>
        </div>
        <div class="kpi-val">
          <strong>{{ stats.profiledUsers || 0 }}</strong>
          <small>/ {{ stats.totalUsers || 0 }} 位活跃用户</small>
        </div>
        <div class="kpi-foot">
          <div class="kpi-meta">
            <span>自动学习 {{ Math.max(0, (stats.profiledUsers || 0) - (stats.lockedUsers || 0)) }}</span>
            <span>人工锁定 {{ stats.lockedUsers || 0 }}</span>
          </div>
          <div class="kpi-bars" aria-hidden="true">
            <i v-for="n in 16" :key="n" :class="{ filled: n <= profileSegments, toneAccent: true }" />
          </div>
        </div>
      </article>

      <article class="kpi-card">
        <div class="kpi-top">
          <span>防刷屏限流保护</span>
          <span class="kpi-pill is-neutral">{{ policyForm.quietHoursEnabled ? '免打扰已设' : '免打扰已关' }}</span>
        </div>
        <div class="kpi-val">
          <strong>{{ policyForm.groupCooldownSeconds === 0 ? '无限制' : `${policyForm.groupCooldownSeconds}s` }}</strong>
          <small>单群冷却</small>
        </div>
        <div class="kpi-foot">
          <div class="kpi-meta">
            <span>10 分钟 {{ policyForm.groupWindowMaxReplies === 0 ? '无限制' : `≤ ${policyForm.groupWindowMaxReplies} 次` }}</span>
            <span>{{ policyForm.quietHoursEnabled ? `${policyForm.quietHoursStart}–${policyForm.quietHoursEnd}` : '全天候' }}</span>
          </div>
          <div class="kpi-bars" aria-hidden="true">
            <i v-for="n in 16" :key="n" :class="{ filled: n <= rateProtectionSegments, toneOk: true }" />
          </div>
        </div>
      </article>
    </section>

    <!-- 主内容双栏 -->
    <div class="trigger-grid">
      <!-- 左栏：接话策略 + 关键词分组库 -->
      <div class="trigger-col">
        <section class="porcelain-card">
          <div class="card-head">
            <div>
              <h2>群聊接话意愿与判断模式</h2>
              <p>关键词只作为候选触发条件，最终结合语境、提问意图与群冷却综合判断是否发言。</p>
            </div>
            <el-select
              v-model="policyForm.replyStyleMode"
              size="small"
              style="width: 144px"
              :disabled="!canEdit"
              aria-label="回复详略策略"
            >
              <el-option value="adaptive" label="回复详略自适应" />
              <el-option value="concise" label="优先简明结论" />
              <el-option value="detailed" label="偏好详细展开" />
            </el-select>
          </div>

          <div class="mode-grid">
            <button
              v-for="mode in TRIGGER_MODES"
              :key="mode.id"
              type="button"
              class="mode-card"
              :class="{ 'is-active': policyForm.triggerMode === mode.id }"
              :disabled="!canEdit"
              @click="canEdit && (policyForm.triggerMode = mode.id)"
            >
              <div class="mode-card__top">
                <strong>{{ mode.title }}</strong>
                <span class="mode-dot" :class="{ 'is-active': policyForm.triggerMode === mode.id }" />
              </div>
              <span>{{ mode.desc }}</span>
            </button>
          </div>

          <div class="policy-list">
            <div class="policy-row">
              <div class="policy-copy">
                <strong>默认覆盖全站全部群聊</strong>
                <span>开启后新群自动接入；关闭后仅右侧「白名单启用」的群聊生效。</span>
              </div>
              <el-switch v-model="policyForm.coverAllGroups" :disabled="!canEdit" aria-label="默认覆盖全站全部群聊" />
            </div>

            <div class="policy-row">
              <div class="policy-copy">
                <strong>提到 AI 但未提问时，允许主动发表观点</strong>
                <span>开启后遇到纯提及 AI 的行业感叹或交流，也会按语境判断是否补充轻量观点。</span>
              </div>
              <el-switch v-model="policyForm.allowAiOpinion" :disabled="!canEdit" aria-label="提到 AI 允许主动发表观点" />
            </div>

            <div class="policy-row">
              <div class="policy-copy">
                <strong>主动总结群聊</strong>
                <span>按约定默认关闭，仅在群成员直接 @机器人 请求总结时按需总结。</span>
              </div>
              <el-switch v-model="policyForm.autoSummaryEnabled" :disabled="!canEdit" aria-label="主动总结群聊" />
            </div>

            <div class="policy-row">
              <div class="policy-copy">
                <strong>响应“回复机器人消息”的上下文延续</strong>
                <span>成员直接引用回复机器人的上一条消息时自动延续上下文作答。</span>
              </div>
              <el-switch v-model="policyForm.replyToBotEnabled" :disabled="!canEdit" aria-label="响应回复机器人消息" />
            </div>

            <div class="followup-box">
              <div class="followup-box__head">
                <div class="policy-copy">
                  <strong>回复后自动监听后续对话（无需反复 @）</strong>
                  <span>机器人回复后自动留意接下来 N 条群消息：若仍是找机器人聊则继续答复并重置监听次数；连续 N 条无关则自动退下。</span>
                </div>
                <span class="meta-pill">
                  {{ policyForm.followupListenMessages > 0 ? `监听 ${policyForm.followupListenMessages} 句 · ${Math.round((policyForm.followupListenTtlSeconds || 180) / 60)} 分钟有效` : '已关闭' }}
                </span>
              </div>
              <div class="followup-controls">
                <div class="rate-pills">
                  <button
                    v-for="opt in FOLLOWUP_OPTIONS"
                    :key="opt.value"
                    type="button"
                    class="rate-pill"
                    :class="{ 'is-active': policyForm.followupListenMessages === opt.value }"
                    :disabled="!canEdit"
                    @click="canEdit && (policyForm.followupListenMessages = opt.value)"
                  >
                    {{ opt.label }}
                  </button>
                </div>
                <div class="followup-custom">
                  <span>自定义句数</span>
                  <el-input-number
                    v-model="policyForm.followupListenMessages"
                    :min="0"
                    :max="20"
                    size="small"
                    :disabled="!canEdit"
                  />
                  <span>窗口时长</span>
                  <el-select
                    v-model="policyForm.followupListenTtlSeconds"
                    size="small"
                    style="width: 108px"
                    :disabled="!canEdit || policyForm.followupListenMessages <= 0"
                  >
                    <el-option :value="60" label="1 分钟" />
                    <el-option :value="180" label="3 分钟" />
                    <el-option :value="300" label="5 分钟" />
                    <el-option :value="600" label="10 分钟" />
                    <el-option :value="1800" label="30 分钟" />
                  </el-select>
                </div>
              </div>
            </div>
          </div>

          <div v-if="canEdit" class="card-footer">
            <span class="footer-note">日志策略：只保存实际回复与管理员配置变更，不记录静默跳过消息。</span>
            <el-button type="primary" :loading="savingPolicy" @click="$emit('save-policy')">保存触发与频控策略</el-button>
          </div>
        </section>

        <!-- 关键词分组库 -->
        <section class="porcelain-card">
          <div class="card-head">
            <div>
              <h2>关键词分组与语义触发词库</h2>
              <p>支持中文、英文、缩写与同义词；按分组设置响应策略，保存即热生效。</p>
            </div>
            <el-button v-hasPermi="['ai:bot:edit']" size="small" @click="openKeywordDialog()">+ 新建词组</el-button>
          </div>

          <div v-if="keywordGroups.length" class="kw-grid">
            <article
              v-for="grp in keywordGroups"
              :key="grp.id"
              class="kw-card"
              :class="{ 'is-disabled': !grp.enabled }"
            >
              <div class="kw-card__head">
                <div class="kw-card__title">
                  <strong>{{ grp.groupName }}</strong>
                  <span class="kw-badge" :data-policy="grp.responsePolicy">{{ policyLabel(grp.responsePolicy) }}</span>
                </div>
                <div class="kw-card__ops">
                  <el-switch
                    :model-value="grp.enabled"
                    size="small"
                    :disabled="!canEdit"
                    :aria-label="grp.groupName"
                    @change="(val) => $emit('toggle-keyword-group', grp, val)"
                  />
                  <el-button v-if="canEdit" link size="small" type="primary" @click="openKeywordDialog(grp)">编辑</el-button>
                  <el-button v-if="canEdit" link size="small" type="danger" @click="$emit('delete-keyword-group', grp)">删除</el-button>
                </div>
              </div>
              <div class="kw-tags">
                <span v-for="w in grp.keywords" :key="w" class="kw-chip">{{ w }}</span>
              </div>
            </article>
          </div>
          <div v-else class="override-empty">
            暂无关键词分组，主动 AI 话题接话已暂停；点击右上角「+ 新建词组」添加语义触发词库。
          </div>
        </section>
      </div>

      <!-- 右栏：实时模拟测试 + 频控（含无限制）与群例外 -->
      <div class="trigger-col">
        <!-- 实时模拟测试沙盒 -->
        <section class="porcelain-card">
          <div class="card-head">
            <div>
              <h2>触发模拟测试</h2>
              <p>输入或点选示例消息，按当前页面策略实时干跑判定理由与预计回复（不写日志）。</p>
            </div>
            <span class="meta-pill">不发真实群</span>
          </div>

          <div class="preset-chips">
            <button
              v-for="sample in simPresets"
              :key="sample.label"
              type="button"
              class="preset-chip"
              :class="{ 'is-active': simInput === sample.message }"
              @click="pickSimSample(sample)"
            >
              {{ sample.label }}
            </button>
          </div>

          <div class="sim-input-row">
            <el-input
              v-model="simInput"
              placeholder="输入一条群聊消息测试机器人为什么接话或保持静默…"
              clearable
              @keyup.enter="runSimulate"
            />
            <el-button type="primary" :loading="simLoading" @click="runSimulate">测试判断</el-button>
          </div>

          <div class="sim-flags">
            <el-checkbox v-model="simMentioned">模拟直接 @机器人</el-checkbox>
            <el-checkbox v-model="simReplyToBot">模拟引用回复机器人</el-checkbox>
            <el-checkbox v-model="simInFollowup">模拟处于回复后监听窗口</el-checkbox>
          </div>

          <div v-if="simResult" class="sim-result">
            <div class="sim-result__top">
              <span class="verdict-pill" :class="simResult.shouldReply ? 'is-yes' : 'is-no'">
                {{ simResult.verdictLabel }}
              </span>
              <span class="sim-meta">
                命中：{{ (simResult.matchedKeywords || []).join('、') || '无命中词' }} · 置信度 {{ simResult.confidence }}%
              </span>
            </div>
            <p class="sim-reason">{{ simResult.reason }}</p>
            <div class="sim-rate">{{ simResult.rateLimitNote }}</div>
            <div v-if="simResult.shouldReply && simResult.predictedReply" class="sim-reply-box">
              <span class="sim-reply-label">{{ botName || '云小助' }} · 预计回复预览</span>
              <p>{{ simResult.predictedReply }}</p>
            </div>
          </div>
        </section>

        <!-- 频率限制（含无限制）、免打扰与群级例外 -->
        <section class="porcelain-card">
          <div class="card-head">
            <div>
              <h2>频率限制、免打扰与群级例外</h2>
              <p>冷却与窗口上限均支持设为「无限制」；全局停用时所有群立即停用。</p>
            </div>
          </div>

          <div class="rate-block">
            <div class="rate-row">
              <div class="rate-row__head">
                <strong>单群回复冷却时间</strong>
                <span>{{ policyForm.groupCooldownSeconds === 0 ? '已关闭冷却限制' : '防刷屏保护' }}</span>
              </div>
              <div class="rate-pills">
                <button
                  v-for="opt in COOLDOWN_OPTIONS"
                  :key="opt.value"
                  type="button"
                  class="rate-pill"
                  :class="{ 'is-active': policyForm.groupCooldownSeconds === opt.value }"
                  :disabled="!canEdit"
                  @click="canEdit && (policyForm.groupCooldownSeconds = opt.value)"
                >
                  {{ opt.label }}
                </button>
              </div>
            </div>

            <div class="rate-row">
              <div class="rate-row__head">
                <strong>单群 10 分钟最大回复次数</strong>
                <span>{{ policyForm.groupWindowMaxReplies === 0 ? '不限回复次数' : '直接 @ 也受上限保护' }}</span>
              </div>
              <div class="rate-pills">
                <button
                  v-for="opt in CAP_OPTIONS"
                  :key="opt.value"
                  type="button"
                  class="rate-pill"
                  :class="{ 'is-active': policyForm.groupWindowMaxReplies === opt.value }"
                  :disabled="!canEdit"
                  @click="canEdit && (policyForm.groupWindowMaxReplies = opt.value)"
                >
                  {{ opt.label }}
                </button>
              </div>
            </div>

            <div class="quiet-row">
              <div class="policy-copy">
                <strong>全局免打扰时段</strong>
                <span>暂停主动接话，直接 @机器人 仍可正常响应</span>
              </div>
              <div class="quiet-controls">
                <el-time-select
                  v-model="policyForm.quietHoursStart"
                  start="00:00"
                  step="00:30"
                  end="23:30"
                  size="small"
                  style="width: 100px"
                  :clearable="false"
                  :disabled="!policyForm.quietHoursEnabled || !canEdit"
                />
                <span class="quiet-sep">–</span>
                <el-time-select
                  v-model="policyForm.quietHoursEnd"
                  start="00:00"
                  step="00:30"
                  end="23:30"
                  size="small"
                  style="width: 100px"
                  :clearable="false"
                  :disabled="!policyForm.quietHoursEnabled || !canEdit"
                />
                <el-switch v-model="policyForm.quietHoursEnabled" :disabled="!canEdit" aria-label="开启全局免打扰时段" />
              </div>
            </div>

            <div v-if="canEdit" class="rate-save-bar">
              <span class="footer-note">调整冷却、上限或免打扰后点击保存立即同步全站</span>
              <el-button size="small" type="primary" :loading="savingPolicy" @click="$emit('save-policy')">
                保存频控与免打扰
              </el-button>
            </div>
          </div>

          <div class="override-block">
            <div class="override-head">
              <strong>群级例外名单（白名单 / 降频 / 禁用）</strong>
              <el-button v-if="canEdit" size="small" text type="primary" @click="openOverrideDialog()">
                + 添加例外群
              </el-button>
            </div>

            <div v-if="groupOverrides.length" class="override-list">
              <div v-for="item in groupOverrides" :key="item.groupId" class="override-row">
                <div class="override-info">
                  <strong>{{ item.groupName }}</strong>
                  <span>{{ overrideDesc(item.overrideMode) }}{{ item.remark ? ` · ${item.remark}` : '' }}</span>
                </div>
                <div class="override-ops">
                  <span class="override-tag" :class="overrideTone(item.overrideMode)">
                    {{ overrideLabel(item.overrideMode) }}
                  </span>
                  <el-button
                    v-if="canEdit"
                    link
                    size="small"
                    type="primary"
                    @click="openOverrideDialog(item)"
                  >
                    编辑
                  </el-button>
                  <el-button
                    v-if="canEdit"
                    link
                    size="small"
                    type="danger"
                    @click="$emit('delete-group-override', item)"
                  >
                    移除
                  </el-button>
                </div>
              </div>
            </div>
            <div v-else class="override-empty">
              {{ policyForm.coverAllGroups
                ? `当前无例外群聊，全站全部 ${stats.totalGroups || 0} 个活跃群均按全局策略运行。`
                : '当前为白名单模式且尚未添加白名单群，请在上方添加设为「白名单启用」的群聊。' }}
            </div>
          </div>

          <div class="log-strip">
            <span>实际回复与配置变更均可追溯</span>
            <el-button link type="primary" @click="$emit('open-logs')">查看回复与变更日志</el-button>
          </div>
        </section>
      </div>
    </div>

    <!-- 新增/编辑关键词组弹窗 -->
    <el-dialog v-model="kwDialogOpen" :title="kwForm.id ? '编辑关键词分组' : '新建关键词分组'" width="520px" destroy-on-close>
      <el-form label-position="top">
        <el-form-item label="分组名称">
          <el-input v-model="kwForm.groupName" maxlength="60" placeholder="例如：公司内部产品词" />
        </el-form-item>
        <el-form-item label="触发响应策略">
          <el-select v-model="kwForm.responsePolicy" style="width: 100%">
            <el-option value="opinion" label="允许主动发表观点（AI 基础话题）" />
            <el-option value="question_or_discuss" label="提问或讨论时接话（应用与架构）" />
            <el-option value="high_priority" label="高优先级提醒与排查（故障与风险）" />
            <el-option value="direct_judge" label="直接进入主动判断（调用词）" />
          </el-select>
        </el-form-item>
        <el-form-item label="关键词与中英同义词（用逗号或换行分隔）">
          <el-input
            v-model="kwForm.keywordsText"
            type="textarea"
            :rows="4"
            placeholder="例如：AI, 人工智能, 大模型, LLM, Prompt, 提示词"
          />
        </el-form-item>
        <el-form-item label="状态">
          <el-switch v-model="kwForm.enabled" active-text="启用" inactive-text="停用" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="kwDialogOpen = false">取消</el-button>
        <el-button type="primary" :loading="kwSaving" @click="submitKeywordGroup">保存词组</el-button>
      </template>
    </el-dialog>

    <!-- 添加/编辑群级例外弹窗 -->
    <el-dialog v-model="overrideDialogOpen" :title="overrideEditing ? '编辑群级例外' : '添加群级例外（白名单 / 降频 / 禁用）'" width="520px" destroy-on-close>
      <el-form label-position="top">
        <el-form-item label="选择群聊">
          <el-select
            v-model="overrideForm.groupId"
            filterable
            remote
            reserve-keyword
            :disabled="overrideEditing"
            placeholder="输入群名称搜索"
            :remote-method="debouncedSearchGroups"
            :loading="searchingGroups"
            style="width: 100%"
          >
            <el-option
              v-for="g in candidateGroups"
              :key="g.groupId"
              :label="`${g.groupName}（${g.memberCount || 0} 人）`"
              :value="g.groupId"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="例外模式">
          <el-radio-group v-model="overrideForm.overrideMode" class="override-radios">
            <el-radio value="enabled">白名单启用（全局覆盖关闭时仍开启该群）</el-radio>
            <el-radio value="explicit_only">单独降频（仅响应直接 @提及）</el-radio>
            <el-radio value="disabled">禁用名单（本群停用机器人）</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="备注（可选）">
          <el-input v-model="overrideForm.remark" maxlength="200" placeholder="例如：全员公告群避免打扰 / 重点测试群白名单" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="overrideDialogOpen = false">取消</el-button>
        <el-button type="primary" :loading="overrideSaving" @click="submitOverride">保存例外</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import {
  searchGlobalBotCandidateGroups,
  simulateGlobalBotTrigger
} from '@/api/ai/bot'

const props = defineProps({
  policyForm: { type: Object, required: true },
  stats: { type: Object, required: true },
  keywordGroups: { type: Array, default: () => [] },
  groupOverrides: { type: Array, default: () => [] },
  botName: { type: String, default: '云小助' },
  savingPolicy: { type: Boolean, default: false },
  canEdit: { type: Boolean, default: true },
  configLoaded: { type: Boolean, default: false }
})

const emit = defineEmits([
  'save-policy',
  'save-keyword-group',
  'toggle-keyword-group',
  'delete-keyword-group',
  'save-group-override',
  'delete-group-override',
  'open-logs'
])

const TRIGGER_MODES = [
  { id: 'explicit', title: '仅响应明确调用', desc: '仅在直接 @机器人、回复机器人消息或明确求助时响应。' },
  { id: 'ai_proactive', title: '调用 + AI 话题主动判断', desc: '响应明确调用；群内提到 AI 话题时按语境判断主动接话。' },
  { id: 'active', title: '高活跃参与讨论', desc: '放宽语义阈值，积极补充观点与建议，适合研讨型群聊。' }
]

const COOLDOWN_OPTIONS = [
  { value: 0, label: '无限制' },
  { value: 15, label: '15 秒' },
  { value: 30, label: '30 秒' },
  { value: 60, label: '60 秒' },
  { value: 120, label: '120 秒' }
]

const CAP_OPTIONS = [
  { value: 0, label: '无限制' },
  { value: 3, label: '最多 3 次' },
  { value: 5, label: '最多 5 次' },
  { value: 8, label: '最多 8 次' }
]

const FOLLOWUP_OPTIONS = [
  { value: 0, label: '关闭监听' },
  { value: 3, label: '3 句（默认）' },
  { value: 5, label: '5 句' },
  { value: 8, label: '8 句' }
]

const simPresets = computed(() => {
  const name = (props.botName || '云小助').trim() || '云小助'
  return [
    { label: '讨论 RAG / Agent', message: '最近大家都在聊 AI，但我还没想好项目先从 RAG 还是 Agent 开始落地。', mentioned: false, replyToBot: false, inFollowup: false },
    { label: '回复后追问', message: '那再帮我开一局斗地主吧', mentioned: false, replyToBot: false, inFollowup: true },
    { label: '普通日常闲聊', message: '中午大家准备吃哪家？楼下那家面馆今天排队人多吗。', mentioned: false, replyToBot: false, inFollowup: false },
    { label: '@提及请求总结', message: `@${name} 帮我们把刚才讨论的接口改造结论整理成三条要点。`, mentioned: true, replyToBot: false, inFollowup: false }
  ]
})

const activeCoveredGroups = computed(() => {
  const total = Number(props.stats.totalGroups || 0)
  const disabled = Number(props.stats.disabledGroups || 0)
  const whitelisted = Number(props.stats.whitelistedGroups || 0)
  return props.policyForm.coverAllGroups ? Math.max(0, total - disabled) : Math.min(total, whitelisted)
})

const groupCoverSegments = computed(() => {
  const total = Number(props.stats.totalGroups || 0)
  return total > 0 ? Math.round((activeCoveredGroups.value / total) * 16) : 0
})

const replySegments = computed(() => Math.min(16, Math.round(((props.stats.todayReplies || 0) / 30) * 16)))
const directSegments = computed(() => {
  const direct = Math.max(0, (props.stats.todayReplies || 0) - (props.stats.todayProactiveReplies || 0))
  return Math.min(replySegments.value, Math.round((direct / 30) * 16))
})
const profileSegments = computed(() => {
  const total = Number(props.stats.totalUsers || 0)
  return total > 0 ? Math.round(((props.stats.profiledUsers || 0) / total) * 16) : 0
})
const rateProtectionSegments = computed(() => {
  let score = 0
  if (props.policyForm.groupCooldownSeconds > 0) {
    score += Math.min(6, Math.max(2, Math.round(props.policyForm.groupCooldownSeconds / 20)))
  }
  if (props.policyForm.groupWindowMaxReplies > 0) {
    score += Math.min(6, Math.max(2, 8 - props.policyForm.groupWindowMaxReplies))
  }
  if (props.policyForm.quietHoursEnabled) score += 4
  return Math.min(16, score)
})

function policyLabel(policy) {
  return {
    opinion: '允许发表观点',
    question_or_discuss: '讨论或提问接话',
    high_priority: '高优先提醒',
    direct_judge: '直接进入判断'
  }[policy] || '讨论或提问接话'
}

function overrideLabel(mode) {
  return { enabled: '白名单', explicit_only: '已降频', disabled: '已禁用' }[mode] || '已降频'
}

function overrideDesc(mode) {
  return {
    enabled: '白名单启用：全局覆盖关闭时仍开启本群机器人',
    explicit_only: '单独降频：仅响应直接 @提及',
    disabled: '已禁用机器人全部响应'
  }[mode] || '单独降频：仅响应直接 @提及'
}

function overrideTone(mode) {
  if (mode === 'disabled') return 'is-danger'
  if (mode === 'enabled') return 'is-ok'
  return 'is-warn'
}

// 模拟测试
const simInput = ref('最近大家都在聊 AI，但我还没想好项目先从 RAG 还是 Agent 开始落地。')
const simMentioned = ref(false)
const simReplyToBot = ref(false)
const simInFollowup = ref(false)
const simLoading = ref(false)
const simResult = ref(null)
let hasAutoSimulated = false

function pickSimSample(sample) {
  simInput.value = sample.message
  simMentioned.value = sample.mentioned
  simReplyToBot.value = sample.replyToBot
  simInFollowup.value = Boolean(sample.inFollowup)
  runSimulate()
}

async function runSimulate() {
  if (!simInput.value.trim()) {
    ElMessage.warning('请先输入一条测试消息')
    return
  }
  simLoading.value = true
  try {
    const res = await simulateGlobalBotTrigger({
      message: simInput.value.trim(),
      mentioned: simMentioned.value,
      replyToBot: simReplyToBot.value,
      inFollowupWindow: simInFollowup.value,
      triggerMode: props.policyForm.triggerMode,
      coverAllGroups: props.policyForm.coverAllGroups,
      allowAiOpinion: props.policyForm.allowAiOpinion,
      replyToBotEnabled: props.policyForm.replyToBotEnabled,
      autoSummaryEnabled: props.policyForm.autoSummaryEnabled,
      replyStyleMode: props.policyForm.replyStyleMode,
      groupCooldownSeconds: props.policyForm.groupCooldownSeconds,
      groupWindowMaxReplies: props.policyForm.groupWindowMaxReplies,
      quietHoursEnabled: props.policyForm.quietHoursEnabled,
      quietHoursStart: props.policyForm.quietHoursStart,
      quietHoursEnd: props.policyForm.quietHoursEnd,
      followupListenMessages: props.policyForm.followupListenMessages,
      followupListenTtlSeconds: props.policyForm.followupListenTtlSeconds
    })
    simResult.value = res?.data || null
  } finally {
    simLoading.value = false
  }
}

watch(
  () => props.configLoaded,
  (loaded) => {
    if (loaded && !hasAutoSimulated) {
      hasAutoSimulated = true
      runSimulate().catch(() => {})
    }
  },
  { immediate: true }
)

// 关键词组弹窗
const kwDialogOpen = ref(false)
const kwSaving = ref(false)
const kwForm = reactive({ id: null, groupName: '', responsePolicy: 'question_or_discuss', keywordsText: '', enabled: true })

function openKeywordDialog(grp) {
  kwForm.id = grp?.id || null
  kwForm.groupName = grp?.groupName || ''
  kwForm.responsePolicy = grp?.responsePolicy || 'question_or_discuss'
  kwForm.keywordsText = grp?.keywords ? grp.keywords.join(', ') : ''
  kwForm.enabled = grp ? Boolean(grp.enabled) : true
  kwDialogOpen.value = true
}

async function submitKeywordGroup() {
  const words = kwForm.keywordsText.split(/[,，、\n]/).map((s) => s.trim()).filter(Boolean)
  if (!kwForm.groupName.trim()) {
    ElMessage.warning('请填写分组名称')
    return
  }
  if (!words.length) {
    ElMessage.warning('请至少填写 1 个关键词')
    return
  }
  const tooLong = words.find((w) => w.length > 40)
  if (tooLong) {
    ElMessage.warning(`关键词「${tooLong.slice(0, 16)}…」超过 40 个字符，请精简`)
    return
  }
  kwSaving.value = true
  try {
    await new Promise((resolve, reject) => {
      emit('save-keyword-group', {
        id: kwForm.id,
        groupName: kwForm.groupName.trim(),
        responsePolicy: kwForm.responsePolicy,
        keywords: words,
        enabled: kwForm.enabled
      }, resolve, reject)
    })
    kwDialogOpen.value = false
  } finally {
    kwSaving.value = false
  }
}

// 群级例外弹窗
const overrideDialogOpen = ref(false)
const overrideEditing = ref(false)
const overrideSaving = ref(false)
const searchingGroups = ref(false)
const candidateGroups = ref([])
const overrideForm = reactive({ groupId: null, overrideMode: 'explicit_only', remark: '' })
let searchTimer = null

async function searchGroups(keyword = '') {
  searchingGroups.value = true
  try {
    const res = await searchGlobalBotCandidateGroups(keyword)
    candidateGroups.value = res?.data || []
  } finally {
    searchingGroups.value = false
  }
}

function debouncedSearchGroups(keyword = '') {
  if (searchTimer) clearTimeout(searchTimer)
  searchTimer = setTimeout(() => searchGroups(keyword), 280)
}

function openOverrideDialog(existing = null) {
  overrideEditing.value = Boolean(existing)
  overrideForm.groupId = existing?.groupId || null
  overrideForm.overrideMode = existing?.overrideMode || (props.policyForm.coverAllGroups ? 'explicit_only' : 'enabled')
  overrideForm.remark = existing?.remark || ''
  overrideDialogOpen.value = true
  if (existing) {
    candidateGroups.value = [{
      groupId: existing.groupId,
      groupName: existing.groupName,
      memberCount: existing.memberCount || 0
    }]
  } else {
    searchGroups('')
  }
}

async function submitOverride() {
  if (!overrideForm.groupId) {
    ElMessage.warning('请选择要配置的群聊')
    return
  }
  overrideSaving.value = true
  try {
    await new Promise((resolve, reject) => {
      emit('save-group-override', { ...overrideForm }, resolve, reject)
    })
    overrideDialogOpen.value = false
  } finally {
    overrideSaving.value = false
  }
}

onBeforeUnmount(() => {
  if (searchTimer) clearTimeout(searchTimer)
})
</script>

<style scoped>
.bot-trigger-tab {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.kpi-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(220px, 1fr));
  gap: 12px;
}

.kpi-card {
  background: var(--admin-surface, var(--el-bg-color));
  border: 1px solid var(--admin-divider, var(--el-border-color-lighter));
  border-radius: 14px;
  padding: 15px 16px;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.kpi-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  font-size: 12px;
  color: var(--admin-muted, var(--el-text-color-secondary));
}

.kpi-pill {
  padding: 2px 8px;
  border-radius: 999px;
  font-size: 11px;
  font-weight: 600;
}

.kpi-pill.is-ok {
  color: #0f7b48;
  background: color-mix(in srgb, #18a957 12%, transparent);
}

.kpi-pill.is-warn {
  color: #9a520a;
  background: color-mix(in srgb, #d97706 14%, transparent);
}

.kpi-pill.is-neutral {
  color: var(--admin-text, var(--el-text-color-primary));
  background: var(--admin-header, var(--el-fill-color-light));
}

.kpi-val {
  display: flex;
  align-items: baseline;
  gap: 6px;
  font-variant-numeric: tabular-nums;
}

.kpi-val strong {
  font-size: 28px;
  font-weight: 700;
  letter-spacing: -0.04em;
  line-height: 1;
  color: var(--admin-text, var(--el-text-color-primary));
}

.kpi-val small {
  font-size: 13px;
  color: var(--admin-muted, var(--el-text-color-secondary));
}

.kpi-foot {
  display: flex;
  flex-direction: column;
  gap: 5px;
}

.kpi-meta {
  display: flex;
  justify-content: space-between;
  font-size: 11px;
  color: var(--admin-muted, var(--el-text-color-secondary));
}

.kpi-bars {
  display: grid;
  grid-template-columns: repeat(16, minmax(0, 1fr));
  gap: 3px;
}

.kpi-bars i {
  height: 8px;
  border-radius: 3px;
  background: var(--admin-header, var(--el-fill-color));
}

.kpi-bars i.filled.toneAccent { background: var(--admin-accent, #5a3fd9); }
.kpi-bars i.filled.toneInk { background: var(--admin-text, #16151d); }
.kpi-bars i.filled.toneOk { background: #18a957; }

.trigger-grid {
  display: grid;
  grid-template-columns: minmax(0, 1.35fr) minmax(0, 1fr);
  gap: 18px;
  align-items: start;
}

@media (max-width: 1120px) {
  .trigger-grid {
    grid-template-columns: 1fr;
  }
}

.trigger-col {
  display: flex;
  flex-direction: column;
  gap: 18px;
  min-width: 0;
}

.porcelain-card {
  background: var(--admin-surface, var(--el-bg-color));
  border: 1px solid var(--admin-divider, var(--el-border-color-lighter));
  border-radius: 16px;
  padding: 18px 20px;
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.card-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.card-head h2 {
  margin: 0;
  font-size: 16px;
  font-weight: 650;
  color: var(--admin-text, var(--el-text-color-primary));
}

.card-head p {
  margin: 4px 0 0;
  font-size: 12px;
  line-height: 1.5;
  color: var(--admin-muted, var(--el-text-color-secondary));
}

.meta-pill {
  font-size: 11px;
  padding: 3px 9px;
  border-radius: 999px;
  color: var(--admin-muted, var(--el-text-color-secondary));
  background: var(--admin-header, var(--el-fill-color-light));
}

.mode-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(175px, 1fr));
  gap: 10px;
}

.mode-card {
  text-align: left;
  padding: 13px 14px;
  border-radius: 12px;
  border: 1.5px solid var(--admin-divider, var(--el-border-color-lighter));
  background: var(--admin-surface, var(--el-bg-color));
  cursor: pointer;
  display: flex;
  flex-direction: column;
  gap: 6px;
  transition: border-color 0.16s ease, background-color 0.16s ease;
}

.mode-card.is-active {
  border-color: var(--admin-accent, #5a3fd9);
  background: var(--admin-selected, #f7f5ff);
}

.mode-card__top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.mode-card strong {
  font-size: 13px;
  font-weight: 650;
  color: var(--admin-text, var(--el-text-color-primary));
}

.mode-card span {
  font-size: 12px;
  line-height: 1.5;
  color: var(--admin-muted, var(--el-text-color-secondary));
}

.mode-dot {
  width: 15px;
  height: 15px;
  border-radius: 50%;
  border: 2px solid var(--admin-control-border, #b8b6c4);
  flex: none;
}

.mode-dot.is-active {
  border-color: var(--admin-accent, #5a3fd9);
  background: var(--admin-accent, #5a3fd9);
  box-shadow: inset 0 0 0 3px var(--admin-surface, #fff);
}

.policy-list {
  border-top: 1px solid var(--admin-divider, var(--el-border-color-lighter));
  padding-top: 14px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.policy-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
}

.policy-copy {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.policy-copy strong {
  font-size: 13px;
  font-weight: 600;
  color: var(--admin-text, var(--el-text-color-primary));
}

.policy-copy span {
  font-size: 12px;
  color: var(--admin-muted, var(--el-text-color-secondary));
}

.card-footer {
  border-top: 1px solid var(--admin-divider, var(--el-border-color-lighter));
  padding-top: 14px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.footer-note {
  font-size: 12px;
  color: var(--admin-muted, var(--el-text-color-secondary));
}

.kw-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(250px, 1fr));
  gap: 10px;
}

.kw-card {
  border: 1px solid var(--admin-divider, var(--el-border-color-lighter));
  border-radius: 12px;
  padding: 13px 14px;
  background: var(--admin-striped, var(--el-fill-color-lighter));
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.kw-card.is-disabled {
  opacity: 0.65;
}

.kw-card__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.kw-card__title {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}

.kw-card__title strong {
  font-size: 13px;
  font-weight: 650;
  color: var(--admin-text, var(--el-text-color-primary));
}

.kw-badge {
  font-size: 11px;
  font-weight: 600;
  padding: 2px 8px;
  border-radius: 999px;
  color: var(--admin-link, #5a3fd9);
  background: var(--admin-selected, #eeeaff);
}

.kw-badge[data-policy='high_priority'] {
  color: #9a520a;
  background: color-mix(in srgb, #d97706 14%, transparent);
}

.kw-badge[data-policy='direct_judge'] {
  color: #0f7b48;
  background: color-mix(in srgb, #18a957 12%, transparent);
}

.kw-card__ops {
  display: flex;
  align-items: center;
  gap: 6px;
  flex: none;
}

.kw-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.kw-chip {
  font-size: 12px;
  color: var(--admin-text, var(--el-text-color-regular));
  background: var(--admin-surface, var(--el-bg-color));
  border: 1px solid var(--admin-divider, var(--el-border-color-lighter));
  padding: 3px 9px;
  border-radius: 8px;
}

.preset-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.preset-chip {
  padding: 5px 12px;
  border-radius: 999px;
  border: 1px solid var(--admin-divider, var(--el-border-color));
  background: var(--admin-surface, var(--el-bg-color));
  color: var(--admin-text, var(--el-text-color-regular));
  font-size: 12px;
  font-weight: 500;
  cursor: pointer;
}

.preset-chip.is-active {
  border-color: var(--admin-action, #16151d);
  background: var(--admin-action, #16151d);
  color: var(--admin-on-color, #ffffff);
}

.sim-input-row {
  display: flex;
  gap: 8px;
}

.sim-flags {
  display: flex;
  gap: 16px;
  flex-wrap: wrap;
}

.sim-result {
  background: var(--admin-striped, var(--el-fill-color-lighter));
  border: 1px solid var(--admin-divider, var(--el-border-color-lighter));
  border-radius: 12px;
  padding: 14px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.sim-result__top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  flex-wrap: wrap;
}

.verdict-pill {
  font-size: 12px;
  font-weight: 650;
  padding: 3px 10px;
  border-radius: 999px;
}

.verdict-pill.is-yes {
  color: #0f7b48;
  background: color-mix(in srgb, #18a957 14%, transparent);
}

.verdict-pill.is-no {
  color: var(--admin-muted, var(--el-text-color-secondary));
  background: var(--admin-header, var(--el-fill-color));
}

.sim-meta {
  font-size: 12px;
  color: var(--admin-muted, var(--el-text-color-secondary));
  font-variant-numeric: tabular-nums;
}

.sim-reason {
  margin: 0;
  font-size: 12px;
  line-height: 1.6;
  color: var(--admin-text, var(--el-text-color-regular));
}

.sim-rate {
  font-size: 12px;
  color: var(--admin-muted, var(--el-text-color-secondary));
}

.sim-reply-box {
  background: var(--admin-surface, var(--el-bg-color));
  border: 1px solid var(--admin-divider, var(--el-border-color-lighter));
  border-radius: 10px;
  padding: 10px 12px;
}

.sim-reply-label {
  font-size: 11px;
  font-weight: 600;
  color: var(--admin-link, #5a3fd9);
}

.sim-reply-box p {
  margin: 4px 0 0;
  font-size: 13px;
  line-height: 1.55;
  color: var(--admin-text, var(--el-text-color-primary));
}

.rate-block {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.rate-row {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.rate-row__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  font-size: 12px;
}

.rate-row__head strong {
  font-size: 13px;
  font-weight: 600;
  color: var(--admin-text, var(--el-text-color-primary));
}

.rate-row__head span {
  color: var(--admin-muted, var(--el-text-color-secondary));
}

.rate-pills {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.rate-pill {
  height: 34px;
  padding: 0 13px;
  border-radius: 999px;
  border: 1px solid var(--admin-divider, var(--el-border-color));
  background: var(--admin-surface, var(--el-bg-color));
  color: var(--admin-text, var(--el-text-color-regular));
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
}

.rate-pill.is-active {
  border-color: var(--admin-action, #16151d);
  background: var(--admin-action, #16151d);
  color: var(--admin-on-color, #ffffff);
}

.quiet-row {
  border-top: 1px solid var(--admin-divider, var(--el-border-color-lighter));
  padding-top: 12px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.quiet-controls {
  display: flex;
  align-items: center;
  gap: 6px;
}

.quiet-sep {
  color: var(--admin-muted, var(--el-text-color-secondary));
}

.override-block {
  border-top: 1px solid var(--admin-divider, var(--el-border-color-lighter));
  padding-top: 14px;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.override-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.override-head strong {
  font-size: 13px;
  font-weight: 600;
  color: var(--admin-text, var(--el-text-color-primary));
}

.override-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.override-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 10px 12px;
  border-radius: 10px;
  background: var(--admin-striped, var(--el-fill-color-lighter));
}

.override-info {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.override-info strong {
  font-size: 13px;
  color: var(--admin-text, var(--el-text-color-primary));
}

.override-info span {
  font-size: 12px;
  color: var(--admin-muted, var(--el-text-color-secondary));
}

.override-ops {
  display: flex;
  align-items: center;
  gap: 8px;
  flex: none;
}

.override-tag {
  font-size: 11px;
  font-weight: 600;
  padding: 2px 9px;
  border-radius: 999px;
}

.override-tag.is-ok {
  color: #0f7b48;
  background: color-mix(in srgb, #18a957 12%, transparent);
}

.override-tag.is-warn {
  color: #9a520a;
  background: color-mix(in srgb, #d97706 14%, transparent);
}

.override-tag.is-danger {
  color: #b91c1c;
  background: color-mix(in srgb, #dc2626 12%, transparent);
}

.followup-box {
  border-top: 1px solid var(--admin-divider, var(--el-border-color-lighter));
  padding-top: 12px;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.followup-box__head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
}

.followup-controls {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.followup-custom {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  font-size: 12px;
  color: var(--admin-muted, var(--el-text-color-secondary));
}

.rate-save-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
  padding-top: 10px;
  border-top: 1px dashed var(--admin-divider, var(--el-border-color-lighter));
}

.override-radios {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 8px;
}

.override-empty {
  padding: 12px;
  border-radius: 10px;
  border: 1px dashed var(--admin-divider, var(--el-border-color));
  font-size: 12px;
  color: var(--admin-muted, var(--el-text-color-secondary));
}

.log-strip {
  border-top: 1px solid var(--admin-divider, var(--el-border-color-lighter));
  padding-top: 12px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  font-size: 12px;
  color: var(--admin-muted, var(--el-text-color-secondary));
}
</style>
