package com.lxq.cloud.module.im.bot.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.im.bot.dto.SaveGroupOverrideRequest;
import com.lxq.cloud.module.im.bot.dto.SaveKeywordGroupRequest;
import com.lxq.cloud.module.im.bot.dto.SimulateTriggerRequest;
import com.lxq.cloud.module.im.bot.entity.ImGlobalBotConfig;
import com.lxq.cloud.module.im.bot.entity.ImGlobalBotGroupOverride;
import com.lxq.cloud.module.im.bot.entity.ImGlobalBotKeywordGroup;
import com.lxq.cloud.module.im.bot.entity.ImGlobalBotReplyLog;
import com.lxq.cloud.module.im.bot.mapper.ImGlobalBotGroupOverrideMapper;
import com.lxq.cloud.module.im.bot.mapper.ImGlobalBotKeywordGroupMapper;
import com.lxq.cloud.module.im.bot.mapper.ImGlobalBotReplyLogMapper;
import com.lxq.cloud.module.im.bot.vo.GlobalBotGroupOverrideVO;
import com.lxq.cloud.module.im.bot.vo.GlobalBotKeywordGroupVO;
import com.lxq.cloud.module.im.bot.vo.GlobalBotLogVO;
import com.lxq.cloud.module.im.bot.vo.GlobalBotSimulateResultVO;
import com.lxq.cloud.module.im.vo.ImPageResult;
import com.lxq.common.core.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.regex.Pattern;

/**
 * 全局机器人群聊触发规则引擎、关键词分组、群级例外、防刷屏频控（支持 0=无限制）、
 * 模拟测试沙盒与实际回复/配置变更日志服务。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ImGlobalBotTriggerService
{
    public static final String MODE_EXPLICIT = "explicit";
    public static final String MODE_AI_PROACTIVE = "ai_proactive";
    public static final String MODE_ACTIVE = "active";

    public static final String OVERRIDE_DISABLED = "disabled";
    public static final String OVERRIDE_EXPLICIT_ONLY = "explicit_only";

    public static final String POLICY_OPINION = "opinion";
    public static final String POLICY_QUESTION_OR_DISCUSS = "question_or_discuss";
    public static final String POLICY_HIGH_PRIORITY = "high_priority";
    public static final String POLICY_DIRECT_JUDGE = "direct_judge";

    private static final Set<String> VALID_POLICIES = Set.of(
            POLICY_OPINION, POLICY_QUESTION_OR_DISCUSS, POLICY_HIGH_PRIORITY, POLICY_DIRECT_JUDGE);
    private static final Set<String> VALID_OVERRIDES = Set.of(OVERRIDE_DISABLED, OVERRIDE_EXPLICIT_ONLY);
    private static final Set<String> VALID_FEEDBACK = Set.of("", "helpful", "unwanted");
    private static final Pattern PURE_ASCII_TOKEN = Pattern.compile("^[A-Za-z0-9._+-]+$");
    private static final Pattern QUESTION_OR_DISCUSS_PATTERN = Pattern.compile(
            "[?？]|怎么|如何|为什么|啥原因|哪个|哪家|是不是|能不能|可以吗|行不行|建议|对比|区别|还是|方案|排查|报错|异常|解决|帮我|帮忙|请教|教一下|总结|整理|分析|解释|看看|值得|落地|架构|接口|配置");
    private static final Pattern SUMMARY_REQUEST_PATTERN = Pattern.compile("总结|小结|梳理|要点|纪要|整理一下");
    private static final DateTimeFormatter HHMM = DateTimeFormatter.ofPattern("HH:mm");
    private static final ZoneId CHINA_ZONE = ZoneId.of("Asia/Shanghai");

    private final ImGlobalBotService globalBotService;
    private final ImGlobalBotKeywordGroupMapper keywordGroupMapper;
    private final ImGlobalBotGroupOverrideMapper groupOverrideMapper;
    private final ImGlobalBotReplyLogMapper replyLogMapper;
    private final ObjectMapper objectMapper;

    @Autowired(required = false)
    private StringRedisTemplate redis;

    /** Redis 不可用或单元测试环境下的内存级防刷屏兜底。 */
    private final ConcurrentHashMap<Long, Long> localCooldownUntil = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Deque<Long>> localWindowTimestamps = new ConcurrentHashMap<>();

    public record TriggerDecision(
            boolean shouldReply,
            String triggerType,
            String verdictLabel,
            int confidence,
            List<String> matchedKeywords,
            List<String> matchedGroups,
            boolean bypassQuietHours,
            String reason)
    {
    }

    // ---- 群级例外查询 ----

    public String getGroupOverrideMode(Long groupId)
    {
        if (groupId == null || groupId <= 0) return null;
        try
        {
            ImGlobalBotGroupOverride row = groupOverrideMapper.selectById(groupId);
            return row == null ? null : row.getOverrideMode();
        }
        catch (Exception ex)
        {
            log.debug("读取群级例外跳过 groupId={} err={}", groupId, ex.getMessage());
            return null;
        }
    }

    public boolean isGroupDisabled(Long groupId)
    {
        return OVERRIDE_DISABLED.equals(getGroupOverrideMode(groupId));
    }

    // ---- 核心触发判定（供真实群聊与模拟测试共用同一套规则） ----

    public TriggerDecision evaluateGroupMessage(Long groupId, String content, boolean mentioned, boolean replyToBot)
    {
        return evaluateWithPolicy(groupId, content, mentioned, replyToBot,
                globalBotService.currentConfig(), loadEnabledKeywordGroups(), LocalTime.now(CHINA_ZONE));
    }

    TriggerDecision evaluateWithPolicy(Long groupId,
                                       String content,
                                       boolean mentioned,
                                       boolean replyToBot,
                                       ImGlobalBotConfig cfg,
                                       List<GlobalBotKeywordGroupVO> keywordGroups,
                                       LocalTime nowTime)
    {
        String text = Objects.toString(content, "").trim();
        if (!globalBotService.isGroupChatEnabled())
        {
            return silent("全局机器人或群聊响应总开关已关闭，暂不回复任何群消息。");
        }

        String overrideMode = getGroupOverrideMode(groupId);
        if (OVERRIDE_DISABLED.equals(overrideMode))
        {
            return silent("该群已加入全局机器人禁用名单，跳过全部响应。");
        }
        if (Boolean.FALSE.equals(cfg.getCoverAllGroups()) && overrideMode == null)
        {
            return silent("当前已关闭「默认覆盖全部群」，该群未在生效范围内。");
        }

        // 1. 直接 @提及：最高优先级（穿透免打扰，按需总结允许）
        if (mentioned)
        {
            boolean summaryAsk = SUMMARY_REQUEST_PATTERN.matcher(text).find();
            String reason = summaryAsk
                    ? "直接 @机器人 优先级最高；虽默认关闭主动总结群聊，但成员明确请求时按需响应。"
                    : "直接 @机器人 优先级最高，立即进入对话与工具判断流程。";
            return new TriggerDecision(true, "mention", "高优先级立即响应", 99,
                    List.of("直接 @机器人"), List.of("明确调用"), true, reason);
        }

        // 2. 引用/回复机器人消息：上下文延续
        boolean allowReplyToBot = !Boolean.FALSE.equals(cfg.getReplyToBotEnabled());
        if (replyToBot && allowReplyToBot)
        {
            return new TriggerDecision(true, "reply_to_bot", "上下文延续响应", 95,
                    List.of("回复机器人消息"), List.of("上下文延续"), true,
                    "成员直接引用回复了机器人的上一条消息，识别为上下文延续并继续作答。");
        }

        if (text.isEmpty())
        {
            return silent("消息不含有效文字内容，静默跳过。");
        }

        // 3. 确定当前群的有效接话模式（降频群强制退化为 explicit）
        String effectiveMode = OVERRIDE_EXPLICIT_ONLY.equals(overrideMode)
                ? MODE_EXPLICIT
                : normalizeTriggerMode(cfg.getTriggerMode());
        if (MODE_EXPLICIT.equals(effectiveMode))
        {
            String reason = OVERRIDE_EXPLICIT_ONLY.equals(overrideMode)
                    ? "该群已配置为「单独降频：仅响应直接 @提及」，非直 @ 消息静默跳过。"
                    : "当前全局接话模式为「仅响应明确调用」，未直接 @机器人 时保持安静。";
            return silent(reason);
        }

        // 4. 免打扰时段（仅暂停主动接话，不影响直 @）
        if (isInQuietHours(cfg, nowTime))
        {
            return silent("当前处于全局免打扰时段（" + safeTime(cfg.getQuietHoursStart(), "23:00")
                    + "–" + safeTime(cfg.getQuietHoursEnd(), "07:00") + "），暂停主动接话，直接 @ 仍可响应。");
        }

        // 5. 关键词与同义词匹配
        Set<String> matchedWords = new LinkedHashSet<>();
        Set<String> matchedGroups = new LinkedHashSet<>();
        boolean hitHighPriority = false;
        boolean hitDirectJudge = false;
        boolean hitQuestionOrDiscuss = false;
        boolean hitOpinion = false;

        for (GlobalBotKeywordGroupVO group : keywordGroups)
        {
            if (!group.isEnabled() || group.getKeywords() == null) continue;
            boolean groupHit = false;
            for (String kw : group.getKeywords())
            {
                if (matchesKeyword(text, kw))
                {
                    matchedWords.add(kw);
                    groupHit = true;
                }
            }
            if (groupHit)
            {
                matchedGroups.add(group.getGroupName());
                String policy = Objects.toString(group.getResponsePolicy(), POLICY_QUESTION_OR_DISCUSS);
                if (POLICY_HIGH_PRIORITY.equals(policy)) hitHighPriority = true;
                else if (POLICY_DIRECT_JUDGE.equals(policy)) hitDirectJudge = true;
                else if (POLICY_QUESTION_OR_DISCUSS.equals(policy)) hitQuestionOrDiscuss = true;
                else if (POLICY_OPINION.equals(policy)) hitOpinion = true;
            }
        }

        boolean hasQuestionOrDiscuss = QUESTION_OR_DISCUSS_PATTERN.matcher(text).find();
        boolean allowAiOpinion = !Boolean.FALSE.equals(cfg.getAllowAiOpinion());
        boolean isActiveMode = MODE_ACTIVE.equals(effectiveMode);

        if (hitHighPriority)
        {
            return new TriggerDecision(true, "risk_alert", "高优先提醒与分析", 93,
                    new ArrayList<>(matchedWords), new ArrayList<>(matchedGroups), false,
                    "命中「故障与风险」高优先级词组，主动进入核查、提醒或排查建议流程。");
        }

        if (hitDirectJudge)
        {
            return new TriggerDecision(true, "ai_proactive", "明确意图主动响应", 90,
                    new ArrayList<>(matchedWords), new ArrayList<>(matchedGroups), false,
                    "命中调用词组且存在明确协助意图，进入主动判断并按需回复。");
        }

        if (hitQuestionOrDiscuss)
        {
            if (hasQuestionOrDiscuss || isActiveMode || text.length() >= 14)
            {
                return new TriggerDecision(true, "ai_proactive", "将会主动接话", 92,
                        new ArrayList<>(matchedWords), new ArrayList<>(matchedGroups), false,
                        "命中应用与架构词组，且存在明确的技术讨论或方案选型语境，按自适应详略主动接话。");
            }
            if (allowAiOpinion)
            {
                return new TriggerDecision(true, "ai_proactive", "允许补充轻量观点", 78,
                        new ArrayList<>(matchedWords), new ArrayList<>(matchedGroups), false,
                        "命中技术词组且已开启「提到 AI 允许主动发表观点」，结合语境补充一句简明观点。");
            }
            return new TriggerDecision(false, "silent", "保持静默（仅单词提及）", 42,
                    new ArrayList<>(matchedWords), new ArrayList<>(matchedGroups), false,
                    "仅提及技术名词但无明确提问，且已关闭无提问主动发表观点，保持安静。");
        }

        if (hitOpinion)
        {
            if (hasQuestionOrDiscuss)
            {
                return new TriggerDecision(true, "ai_proactive", "将会主动接话", 90,
                        new ArrayList<>(matchedWords), new ArrayList<>(matchedGroups), false,
                        "命中 AI 基础话题词组并包含提问或需求讨论，直接进入回答流程。");
            }
            if (allowAiOpinion || isActiveMode)
            {
                return new TriggerDecision(true, "ai_proactive", "允许补充轻量观点", 76,
                        new ArrayList<>(matchedWords), new ArrayList<>(matchedGroups), false,
                        "已开启「提到 AI 但未提问时允许主动发表观点」，识别为行业交流，以简短自然口吻参与一句。");
            }
            return new TriggerDecision(false, "silent", "保持静默（纯提及不打断）", 35,
                    new ArrayList<>(matchedWords), new ArrayList<>(matchedGroups), false,
                    "仅普通提及 AI 话题且未提问，当前关闭了主动发表观点，静默跳过且不写日志。");
        }

        if (isActiveMode && hasQuestionOrDiscuss && text.length() >= 12)
        {
            return new TriggerDecision(true, "ai_proactive", "高活跃模式主动判断", 72,
                    List.of("高活跃语境"), List.of("高活跃参与"), false,
                    "当前处于「高活跃参与讨论」模式，检测到明确提问或求助，尝试提供有价值补充。");
        }

        return silent("普通日常闲聊，未命中任何启用词组或明确调用，静默跳过且不记录日志。");
    }

    private static TriggerDecision silent(String reason)
    {
        return new TriggerDecision(false, "silent", "静默跳过（不写日志）", 5,
                List.of(), List.of(), false, reason);
    }

    // ---- 防刷屏频控（0 表示无限制） ----

    /** 直接 @ / 回复机器人：仅受 10 分钟窗口上限保护（0 = 无限制）。 */
    public boolean tryAcquireExplicitQuota(Long groupId)
    {
        if (groupId == null || groupId <= 0) return true;
        ImGlobalBotConfig cfg = globalBotService.currentConfig();
        int maxReplies = resolveWindowMaxReplies(cfg);
        if (maxReplies <= 0) return true;
        return acquireWindowSlot(groupId, maxReplies);
    }

    /** 主动接话：同时受单群冷却时间（0 = 无限制）与 10 分钟窗口上限（0 = 无限制）保护。 */
    public boolean tryAcquireProactiveQuota(Long groupId)
    {
        if (groupId == null || groupId <= 0) return true;
        ImGlobalBotConfig cfg = globalBotService.currentConfig();
        int cooldown = resolveCooldownSeconds(cfg);
        int maxReplies = resolveWindowMaxReplies(cfg);
        if (cooldown > 0 && !acquireCooldownSlot(groupId, cooldown))
        {
            return false;
        }
        if (maxReplies > 0 && !acquireWindowSlot(groupId, maxReplies))
        {
            return false;
        }
        return true;
    }

    public boolean checkRateLimitStatus(Long groupId, int cooldownSeconds, int maxReplies)
    {
        if (groupId == null || groupId <= 0) return true;
        long now = System.currentTimeMillis();
        if (cooldownSeconds > 0)
        {
            if (redis != null)
            {
                try
                {
                    if (Boolean.TRUE.equals(redis.hasKey("im:gbot:cd:" + groupId))) return false;
                }
                catch (RuntimeException ignored)
                {
                }
            }
            Long until = localCooldownUntil.get(groupId);
            if (until != null && until > now) return false;
        }
        if (maxReplies > 0)
        {
            if (countCurrentWindow(groupId) >= maxReplies) return false;
        }
        return true;
    }

    private boolean acquireCooldownSlot(Long groupId, int cooldownSeconds)
    {
        if (redis != null)
        {
            try
            {
                Boolean ok = redis.opsForValue().setIfAbsent(
                        "im:gbot:cd:" + groupId, "1", Duration.ofSeconds(cooldownSeconds));
                return Boolean.TRUE.equals(ok);
            }
            catch (RuntimeException ex)
            {
                log.debug("Redis 冷却检查降级本地内存: {}", ex.getMessage());
            }
        }
        long now = System.currentTimeMillis();
        Long until = localCooldownUntil.get(groupId);
        if (until != null && until > now) return false;
        localCooldownUntil.put(groupId, now + cooldownSeconds * 1000L);
        return true;
    }

    private boolean acquireWindowSlot(Long groupId, int maxReplies)
    {
        long bucket = System.currentTimeMillis() / 600_000L;
        if (redis != null)
        {
            try
            {
                String key = "im:gbot:win:" + groupId + ":" + bucket;
                Long count = redis.opsForValue().increment(key);
                if (count != null && count == 1L)
                {
                    redis.expire(key, Duration.ofMinutes(11));
                }
                return count == null || count <= maxReplies;
            }
            catch (RuntimeException ex)
            {
                log.debug("Redis 窗口计数降级本地内存: {}", ex.getMessage());
            }
        }
        long now = System.currentTimeMillis();
        Deque<Long> deque = localWindowTimestamps.computeIfAbsent(groupId, k -> new ConcurrentLinkedDeque<>());
        synchronized (deque)
        {
            long floor = now - 600_000L;
            while (!deque.isEmpty() && deque.peekFirst() < floor) deque.pollFirst();
            if (deque.size() >= maxReplies) return false;
            deque.addLast(now);
            return true;
        }
    }

    private long countCurrentWindow(Long groupId)
    {
        long bucket = System.currentTimeMillis() / 600_000L;
        if (redis != null)
        {
            try
            {
                String val = redis.opsForValue().get("im:gbot:win:" + groupId + ":" + bucket);
                return val == null ? 0L : Long.parseLong(val);
            }
            catch (RuntimeException ignored)
            {
            }
        }
        Deque<Long> deque = localWindowTimestamps.get(groupId);
        if (deque == null) return 0L;
        long floor = System.currentTimeMillis() - 600_000L;
        synchronized (deque)
        {
            while (!deque.isEmpty() && deque.peekFirst() < floor) deque.pollFirst();
            return deque.size();
        }
    }

    // ---- 模拟测试沙盒（纯干跑，不发消息、不入日志） ----

    public GlobalBotSimulateResultVO simulate(SimulateTriggerRequest req)
    {
        return simulate(req, LocalTime.now(CHINA_ZONE));
    }

    GlobalBotSimulateResultVO simulate(SimulateTriggerRequest req, LocalTime nowTime)
    {
        if (req == null || req.getMessage() == null || req.getMessage().isBlank())
        {
            throw new ServiceException("请输入一条测试消息");
        }
        ImGlobalBotConfig current = globalBotService.currentConfig();
        ImGlobalBotConfig simCfg = copyConfig(current);
        if (req.getTriggerMode() != null && !req.getTriggerMode().isBlank())
        {
            simCfg.setTriggerMode(normalizeTriggerMode(req.getTriggerMode()));
        }
        if (req.getAllowAiOpinion() != null) simCfg.setAllowAiOpinion(req.getAllowAiOpinion());
        if (req.getAutoSummaryEnabled() != null) simCfg.setAutoSummaryEnabled(req.getAutoSummaryEnabled());
        if (req.getGroupCooldownSeconds() != null) simCfg.setGroupCooldownSeconds(Math.max(0, req.getGroupCooldownSeconds()));
        if (req.getGroupWindowMaxReplies() != null) simCfg.setGroupWindowMaxReplies(Math.max(0, req.getGroupWindowMaxReplies()));

        String msg = req.getMessage().trim();
        String botName = globalBotService.getBotName();
        boolean mentioned = Boolean.TRUE.equals(req.getMentioned())
                || msg.contains("@" + botName)
                || msg.contains("@小爱同学")
                || msg.contains("@云小助");
        boolean replyToBot = Boolean.TRUE.equals(req.getReplyToBot());

        TriggerDecision decision = evaluateWithPolicy(
                req.getGroupId(), msg, mentioned, replyToBot, simCfg, loadEnabledKeywordGroups(),
                nowTime == null ? LocalTime.now(CHINA_ZONE) : nowTime);

        int cooldown = resolveCooldownSeconds(simCfg);
        int maxReplies = resolveWindowMaxReplies(simCfg);
        boolean rateOk = checkRateLimitStatus(req.getGroupId(), cooldown, maxReplies);
        String rateNote;
        if (cooldown <= 0 && maxReplies <= 0)
        {
            rateNote = "单群冷却与 10 分钟上限均为无限制";
        }
        else if (!rateOk)
        {
            rateNote = "当前群处于冷却或窗口上限中（暂缓主动接话）";
        }
        else
        {
            String cdText = cooldown <= 0 ? "冷却无限制" : "冷却 " + cooldown + " 秒";
            String capText = maxReplies <= 0 ? "次数无限制" : "10 分钟最多 " + maxReplies + " 次";
            rateNote = cdText + " · " + capText + "（当前通过）";
        }

        GlobalBotSimulateResultVO vo = new GlobalBotSimulateResultVO();
        vo.setShouldReply(decision.shouldReply() && (decision.bypassQuietHours() || rateOk));
        vo.setTriggerType(vo.isShouldReply() ? decision.triggerType() : "silent");
        vo.setVerdictLabel(vo.isShouldReply() ? decision.verdictLabel()
                : (decision.shouldReply() ? "命中规则但被频控暂缓" : decision.verdictLabel()));
        vo.setConfidence(decision.confidence());
        vo.setMatchedKeywords(decision.matchedKeywords());
        vo.setMatchedGroups(decision.matchedGroups());
        vo.setRateLimitPassed(rateOk);
        vo.setRateLimitNote(rateNote);
        vo.setReason(decision.reason());
        vo.setPredictedReply(vo.isShouldReply() ? buildPredictedReplyPreview(msg, decision.triggerType(), botName) : "");
        return vo;
    }

    private static String buildPredictedReplyPreview(String msg, String triggerType, String botName)
    {
        if ("risk_alert".equals(triggerType))
        {
            return "提醒一下：这个问题涉及模型异常或安全权限风险，建议先核对对应日志与权限配置，执行变更前务必人工确认。需要我帮你列一份排查步骤吗？";
        }
        if ("mention".equals(triggerType) && SUMMARY_REQUEST_PATTERN.matcher(msg).find())
        {
            return "收到，按你的要求把刚才这段讨论整理成简洁要点：1) 核心结论先对齐；2) 关键风险与兼容项单列；3) 待办同步到群任务。";
        }
        String lower = msg.toLowerCase(Locale.ROOT);
        if (lower.contains("rag") || lower.contains("agent") || msg.contains("知识库"))
        {
            return "如果优先解决资料检索准确性，建议先跑通 RAG 检索链路；涉及多步调用工具再叠加 Agent，见效最快也最稳。需要我按你们场景拆个落地清单吗？";
        }
        if (lower.contains("ai") || msg.contains("大模型") || msg.contains("人工智能") || msg.contains("模型"))
        {
            return "确实，这阵子模型和多模态迭代特别快，以前要拆好几个接口的活现在一条链路就能接住，具体想用在哪个场景可以一起聊聊。";
        }
        return "在的！我是" + botName + "，这个问题我可以直接帮你拆解思路或查资料，按需简明答复，需要展开随时说。";
    }

    // ---- 关键词分组 CRUD ----

    public List<GlobalBotKeywordGroupVO> listKeywordGroups()
    {
        List<ImGlobalBotKeywordGroup> rows;
        try
        {
            rows = keywordGroupMapper.selectAllOrdered();
        }
        catch (Exception ex)
        {
            log.debug("读取关键词分组失败，返回默认词组: {}", ex.getMessage());
            return defaultKeywordGroupVOs();
        }
        if (rows == null || rows.isEmpty())
        {
            return defaultKeywordGroupVOs();
        }
        List<GlobalBotKeywordGroupVO> list = new ArrayList<>(rows.size());
        for (ImGlobalBotKeywordGroup r : rows)
        {
            list.add(toKeywordVO(r));
        }
        return list;
    }

    public List<GlobalBotKeywordGroupVO> loadEnabledKeywordGroups()
    {
        return listKeywordGroups().stream().filter(GlobalBotKeywordGroupVO::isEnabled).toList();
    }

    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public GlobalBotKeywordGroupVO createKeywordGroup(Long operatorId, String operatorName, SaveKeywordGroupRequest req)
    {
        validateKeywordGroupReq(req);
        ImGlobalBotKeywordGroup entity = new ImGlobalBotKeywordGroup();
        String code = req.getGroupCode() == null || req.getGroupCode().isBlank()
                ? "custom_" + UUID.randomUUID().toString().replace("-", "").substring(0, 8)
                : req.getGroupCode().trim().toLowerCase(Locale.ROOT);
        entity.setGroupCode(code);
        entity.setGroupName(req.getGroupName().trim());
        entity.setResponsePolicy(normalizePolicy(req.getResponsePolicy()));
        entity.setKeywordsJson(writeKeywords(req.getKeywords()));
        entity.setEnabled(req.getEnabled() == null || req.getEnabled());
        entity.setSortOrder(req.getSortOrder() == null ? 50 : req.getSortOrder());
        entity.setUpdatedBy(operatorId);
        LocalDateTime now = LocalDateTime.now();
        entity.setCreateTime(now);
        entity.setUpdateTime(now);
        keywordGroupMapper.insert(entity);

        recordConfigChange(operatorId, operatorName, "新增关键词组「" + entity.getGroupName() + "」");
        return toKeywordVO(entity);
    }

    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public GlobalBotKeywordGroupVO updateKeywordGroup(Long operatorId, String operatorName, Long id, SaveKeywordGroupRequest req)
    {
        ImGlobalBotKeywordGroup entity = keywordGroupMapper.selectById(id);
        if (entity == null)
        {
            throw new ServiceException("关键词分组不存在");
        }
        if (req.getGroupName() != null)
        {
            String name = req.getGroupName().trim();
            if (name.isEmpty() || name.length() > 60) throw new ServiceException("词组名称长度须在 1~60 字之间");
            entity.setGroupName(name);
        }
        if (req.getResponsePolicy() != null)
        {
            entity.setResponsePolicy(normalizePolicy(req.getResponsePolicy()));
        }
        if (req.getKeywords() != null)
        {
            List<String> cleaned = sanitizeKeywords(req.getKeywords());
            if (cleaned.isEmpty()) throw new ServiceException("至少保留 1 个有效关键词");
            entity.setKeywordsJson(writeKeywords(cleaned));
        }
        if (req.getEnabled() != null)
        {
            entity.setEnabled(req.getEnabled());
        }
        if (req.getSortOrder() != null)
        {
            entity.setSortOrder(req.getSortOrder());
        }
        entity.setUpdatedBy(operatorId);
        entity.setUpdateTime(LocalDateTime.now());
        keywordGroupMapper.updateById(entity);

        recordConfigChange(operatorId, operatorName, "更新关键词组「" + entity.getGroupName() + "」（"
                + (Boolean.TRUE.equals(entity.getEnabled()) ? "已启用" : "已停用") + "）");
        return toKeywordVO(entity);
    }

    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public void deleteKeywordGroup(Long operatorId, String operatorName, Long id)
    {
        ImGlobalBotKeywordGroup entity = keywordGroupMapper.selectById(id);
        if (entity == null) return;
        keywordGroupMapper.deleteById(id);
        recordConfigChange(operatorId, operatorName, "删除关键词组「" + entity.getGroupName() + "」");
    }

    // ---- 群级例外 CRUD ----

    public List<GlobalBotGroupOverrideVO> listGroupOverrides()
    {
        try
        {
            List<GlobalBotGroupOverrideVO> list = groupOverrideMapper.selectAllWithGroupInfo();
            return list == null ? List.of() : list;
        }
        catch (Exception ex)
        {
            log.debug("读取群级例外列表跳过: {}", ex.getMessage());
            return List.of();
        }
    }

    public List<GlobalBotGroupOverrideVO> searchCandidateGroups(String keyword)
    {
        try
        {
            List<GlobalBotGroupOverrideVO> list = groupOverrideMapper.searchActiveGroups(keyword);
            return list == null ? List.of() : list;
        }
        catch (Exception ex)
        {
            return List.of();
        }
    }

    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public GlobalBotGroupOverrideVO saveGroupOverride(Long operatorId, String operatorName, SaveGroupOverrideRequest req)
    {
        if (req == null || req.getGroupId() == null || req.getGroupId() <= 0)
        {
            throw new ServiceException("请选择有效的群聊");
        }
        String mode = Objects.toString(req.getOverrideMode(), OVERRIDE_DISABLED).trim().toLowerCase(Locale.ROOT);
        if (!VALID_OVERRIDES.contains(mode))
        {
            throw new ServiceException("群级例外模式仅支持 disabled 或 explicit_only");
        }
        String remark = Objects.toString(req.getRemark(), "").trim();
        if (remark.length() > 200) throw new ServiceException("备注不能超过 200 字");

        ImGlobalBotGroupOverride existing = groupOverrideMapper.selectById(req.getGroupId());
        LocalDateTime now = LocalDateTime.now();
        if (existing == null)
        {
            ImGlobalBotGroupOverride entity = new ImGlobalBotGroupOverride();
            entity.setGroupId(req.getGroupId());
            entity.setOverrideMode(mode);
            entity.setRemark(remark);
            entity.setUpdatedBy(operatorId);
            entity.setCreateTime(now);
            entity.setUpdateTime(now);
            groupOverrideMapper.insert(entity);
        }
        else
        {
            existing.setOverrideMode(mode);
            existing.setRemark(remark);
            existing.setUpdatedBy(operatorId);
            existing.setUpdateTime(now);
            groupOverrideMapper.updateById(existing);
        }
        String modeLabel = OVERRIDE_DISABLED.equals(mode) ? "加入禁用名单" : "设为单独降频（仅直@响应）";
        recordConfigChange(operatorId, operatorName, "群 #" + req.getGroupId() + " " + modeLabel);
        return listGroupOverrides().stream()
                .filter(item -> req.getGroupId().equals(item.getGroupId()))
                .findFirst()
                .orElseGet(() -> {
                    GlobalBotGroupOverrideVO vo = new GlobalBotGroupOverrideVO();
                    vo.setGroupId(req.getGroupId());
                    vo.setGroupName("群聊 #" + req.getGroupId());
                    vo.setOverrideMode(mode);
                    vo.setRemark(remark);
                    vo.setUpdateTime(now);
                    return vo;
                });
    }

    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public void deleteGroupOverride(Long operatorId, String operatorName, Long groupId)
    {
        if (groupId == null) return;
        groupOverrideMapper.deleteById(groupId);
        recordConfigChange(operatorId, operatorName, "移除群 #" + groupId + " 的例外设置，恢复跟随全局策略");
    }

    // ---- 实际回复与配置变更日志（绝不保存未触发静默消息） ----

    public void recordActualReply(Long groupId,
                                  String groupName,
                                  String triggerType,
                                  List<String> matchedKeywords,
                                  String triggerExcerpt,
                                  String replyExcerpt,
                                  Long triggerUserId,
                                  String triggerUserName)
    {
        if (replyExcerpt == null || replyExcerpt.isBlank()) return;
        try
        {
            ImGlobalBotReplyLog row = new ImGlobalBotReplyLog();
            row.setLogType("reply");
            row.setGroupId(groupId);
            row.setGroupName(truncate(groupName, 100));
            row.setTriggerType(truncate(triggerType, 32));
            row.setMatchedKeywords(matchedKeywords == null ? "" : truncate(String.join("、", matchedKeywords), 300));
            row.setTriggerExcerpt(truncate(triggerExcerpt, 400));
            row.setReplyExcerpt(truncate(replyExcerpt, 600));
            row.setOperatorId(triggerUserId);
            row.setOperatorName(truncate(triggerUserName, 60));
            row.setFeedback("");
            row.setCreateTime(LocalDateTime.now());
            replyLogMapper.insert(row);
        }
        catch (Exception ex)
        {
            log.debug("写入实际回复日志跳过: {}", ex.getMessage());
        }
    }

    public void recordConfigChange(Long operatorId, String operatorName, String summary)
    {
        if (summary == null || summary.isBlank()) return;
        try
        {
            ImGlobalBotReplyLog row = new ImGlobalBotReplyLog();
            row.setLogType("config");
            row.setGroupName("全站全局策略");
            row.setTriggerType("config_update");
            row.setMatchedKeywords("");
            row.setTriggerExcerpt(truncate(summary, 400));
            row.setReplyExcerpt("");
            row.setOperatorId(operatorId);
            row.setOperatorName(truncate(operatorName == null || operatorName.isBlank() ? "管理员" : operatorName, 60));
            row.setFeedback("");
            row.setCreateTime(LocalDateTime.now());
            replyLogMapper.insert(row);
        }
        catch (Exception ex)
        {
            log.debug("写入配置变更日志跳过: {}", ex.getMessage());
        }
    }

    public ImPageResult<GlobalBotLogVO> pageLogs(String logType, long pageNum, long pageSize)
    {
        long p = Math.max(1L, pageNum);
        long s = Math.min(50L, Math.max(1L, pageSize));
        String normalizedType = logType == null ? "" : logType.trim().toLowerCase(Locale.ROOT);
        if (!normalizedType.isEmpty() && !"reply".equals(normalizedType) && !"config".equals(normalizedType))
        {
            normalizedType = "";
        }
        try
        {
            long total = replyLogMapper.countByType(normalizedType);
            List<ImGlobalBotReplyLog> rows = total == 0 ? List.of()
                    : replyLogMapper.selectPageByType(normalizedType, (p - 1L) * s, s);
            List<GlobalBotLogVO> records = rows.stream().map(this::toLogVO).toList();
            boolean hasMore = p * s < total;
            return new ImPageResult<>(records, total, p, s, hasMore);
        }
        catch (Exception ex)
        {
            log.debug("查询机器人日志跳过: {}", ex.getMessage());
            return new ImPageResult<>(List.of(), 0L, p, s, false);
        }
    }

    public void markReplyFeedback(Long logId, String feedback)
    {
        String fb = Objects.toString(feedback, "").trim().toLowerCase(Locale.ROOT);
        if (!VALID_FEEDBACK.contains(fb))
        {
            throw new ServiceException("反馈仅支持 helpful、unwanted 或清空");
        }
        replyLogMapper.updateFeedback(logId, fb);
    }

    // ---- 辅助方法 ----

    public static boolean matchesKeyword(String text, String keyword)
    {
        if (text == null || keyword == null) return false;
        String kw = keyword.trim();
        if (kw.isEmpty()) return false;
        String lowerText = text.toLowerCase(Locale.ROOT);
        String lowerKw = kw.toLowerCase(Locale.ROOT);
        if (PURE_ASCII_TOKEN.matcher(kw).matches())
        {
            Pattern p = Pattern.compile("(?<![A-Za-z0-9])" + Pattern.quote(lowerKw) + "(?![A-Za-z0-9])");
            return p.matcher(lowerText).find();
        }
        return lowerText.contains(lowerKw);
    }

    public static boolean isInQuietHours(ImGlobalBotConfig cfg, LocalTime now)
    {
        if (cfg == null || !Boolean.TRUE.equals(cfg.getQuietHoursEnabled()) || now == null) return false;
        LocalTime start = parseLocalTime(cfg.getQuietHoursStart());
        LocalTime end = parseLocalTime(cfg.getQuietHoursEnd());
        if (start == null || end == null || start.equals(end)) return false;
        if (start.isBefore(end))
        {
            return !now.isBefore(start) && now.isBefore(end);
        }
        // 跨午夜时段（如 23:00 - 07:00）
        return !now.isBefore(start) || now.isBefore(end);
    }

    private static LocalTime parseLocalTime(String hhmm)
    {
        if (hhmm == null || !hhmm.matches("([01][0-9]|2[0-3]):[0-5][0-9]")) return null;
        return LocalTime.parse(hhmm, HHMM);
    }

    private static String safeTime(String value, String fallback)
    {
        return value != null && value.matches("([01][0-9]|2[0-3]):[0-5][0-9]") ? value : fallback;
    }

    public static String normalizeTriggerMode(String mode)
    {
        if (mode == null) return MODE_AI_PROACTIVE;
        String m = mode.trim().toLowerCase(Locale.ROOT);
        if (MODE_EXPLICIT.equals(m) || MODE_AI_PROACTIVE.equals(m) || MODE_ACTIVE.equals(m)) return m;
        return MODE_AI_PROACTIVE;
    }

    public static int resolveCooldownSeconds(ImGlobalBotConfig cfg)
    {
        if (cfg == null || cfg.getGroupCooldownSeconds() == null) return 30;
        return Math.max(0, cfg.getGroupCooldownSeconds());
    }

    public static int resolveWindowMaxReplies(ImGlobalBotConfig cfg)
    {
        if (cfg == null || cfg.getGroupWindowMaxReplies() == null) return 5;
        return Math.max(0, cfg.getGroupWindowMaxReplies());
    }

    private static String normalizePolicy(String policy)
    {
        String p = Objects.toString(policy, POLICY_QUESTION_OR_DISCUSS).trim().toLowerCase(Locale.ROOT);
        if (!VALID_POLICIES.contains(p))
        {
            throw new ServiceException("关键词组策略仅支持 opinion / question_or_discuss / high_priority / direct_judge");
        }
        return p;
    }

    private void validateKeywordGroupReq(SaveKeywordGroupRequest req)
    {
        if (req == null || req.getGroupName() == null || req.getGroupName().trim().isEmpty())
        {
            throw new ServiceException("请填写关键词组名称");
        }
        if (req.getGroupName().trim().length() > 60)
        {
            throw new ServiceException("词组名称不能超过 60 个字符");
        }
        if (sanitizeKeywords(req.getKeywords()).isEmpty())
        {
            throw new ServiceException("请至少添加 1 个关键词");
        }
    }

    private List<String> sanitizeKeywords(List<String> raw)
    {
        if (raw == null) return List.of();
        Set<String> set = new LinkedHashSet<>();
        for (String item : raw)
        {
            if (item == null) continue;
            for (String part : item.split("[,，、\\n]"))
            {
                String s = part.trim();
                if (!s.isEmpty() && s.length() <= 40) set.add(s);
            }
        }
        return new ArrayList<>(set);
    }

    private String writeKeywords(List<String> keywords)
    {
        try
        {
            return objectMapper.writeValueAsString(sanitizeKeywords(keywords));
        }
        catch (Exception ex)
        {
            throw new ServiceException("关键词列表序列化失败");
        }
    }

    private List<String> parseKeywords(String json)
    {
        if (json == null || json.isBlank()) return List.of();
        try
        {
            List<String> list = objectMapper.readValue(json, new TypeReference<>() {});
            return list == null ? List.of() : list;
        }
        catch (Exception ignored)
        {
            return Collections.emptyList();
        }
    }

    private GlobalBotKeywordGroupVO toKeywordVO(ImGlobalBotKeywordGroup r)
    {
        GlobalBotKeywordGroupVO vo = new GlobalBotKeywordGroupVO();
        vo.setId(r.getId());
        vo.setGroupCode(r.getGroupCode());
        vo.setGroupName(r.getGroupName());
        vo.setResponsePolicy(r.getResponsePolicy());
        vo.setKeywords(parseKeywords(r.getKeywordsJson()));
        vo.setEnabled(!Boolean.FALSE.equals(r.getEnabled()));
        vo.setSortOrder(r.getSortOrder() == null ? 10 : r.getSortOrder());
        vo.setUpdateTime(r.getUpdateTime());
        return vo;
    }

    private GlobalBotLogVO toLogVO(ImGlobalBotReplyLog r)
    {
        GlobalBotLogVO vo = new GlobalBotLogVO();
        vo.setId(r.getId());
        vo.setLogType(r.getLogType());
        vo.setGroupId(r.getGroupId());
        vo.setGroupName(r.getGroupName());
        vo.setTriggerType(r.getTriggerType());
        vo.setMatchedKeywords(r.getMatchedKeywords());
        vo.setTriggerExcerpt(r.getTriggerExcerpt());
        vo.setReplyExcerpt(r.getReplyExcerpt());
        vo.setOperatorId(r.getOperatorId());
        vo.setOperatorName(r.getOperatorName());
        vo.setFeedback(r.getFeedback());
        vo.setCreateTime(r.getCreateTime());
        return vo;
    }

    private static List<GlobalBotKeywordGroupVO> defaultKeywordGroupVOs()
    {
        List<GlobalBotKeywordGroupVO> list = new ArrayList<>();
        list.add(makeDefaultGroup(1L, "ai_base", "AI 基础话题", POLICY_OPINION,
                List.of("AI", "人工智能", "大模型", "LLM", "模型", "Prompt", "提示词", "多模态"), 10));
        list.add(makeDefaultGroup(2L, "ai_arch", "应用与架构", POLICY_QUESTION_OR_DISCUSS,
                List.of("RAG", "知识库", "Agent", "智能体", "Embedding", "向量", "微调", "训练", "推理", "Token", "上下文", "API", "MCP"), 20));
        list.add(makeDefaultGroup(3L, "ai_risk", "故障与风险", POLICY_HIGH_PRIORITY,
                List.of("幻觉", "答错", "模型异常", "AI安全", "AI 安全", "权限", "部署", "故障", "报错", "泄露"), 30));
        list.add(makeDefaultGroup(4L, "platform_invoke", "平台与调用词", POLICY_DIRECT_JUDGE,
                List.of("机器人", "小爱同学", "云小助", "Veqnix", "帮我分析", "请分析", "总结一下", "解释一下", "怎么排查"), 40));
        return list;
    }

    private static GlobalBotKeywordGroupVO makeDefaultGroup(Long id, String code, String name, String policy,
                                                            List<String> words, int order)
    {
        GlobalBotKeywordGroupVO vo = new GlobalBotKeywordGroupVO();
        vo.setId(id);
        vo.setGroupCode(code);
        vo.setGroupName(name);
        vo.setResponsePolicy(policy);
        vo.setKeywords(words);
        vo.setEnabled(true);
        vo.setSortOrder(order);
        return vo;
    }

    private static ImGlobalBotConfig copyConfig(ImGlobalBotConfig src)
    {
        ImGlobalBotConfig c = new ImGlobalBotConfig();
        c.setTriggerMode(src.getTriggerMode());
        c.setCoverAllGroups(src.getCoverAllGroups());
        c.setAllowAiOpinion(src.getAllowAiOpinion());
        c.setReplyToBotEnabled(src.getReplyToBotEnabled());
        c.setAutoSummaryEnabled(src.getAutoSummaryEnabled());
        c.setReplyStyleMode(src.getReplyStyleMode());
        c.setGroupCooldownSeconds(src.getGroupCooldownSeconds());
        c.setGroupWindowMaxReplies(src.getGroupWindowMaxReplies());
        c.setQuietHoursEnabled(src.getQuietHoursEnabled());
        c.setQuietHoursStart(src.getQuietHoursStart());
        c.setQuietHoursEnd(src.getQuietHoursEnd());
        return c;
    }

    private static String truncate(String s, int max)
    {
        if (s == null) return "";
        String t = s.trim();
        return t.length() <= max ? t : t.substring(0, max);
    }
}
