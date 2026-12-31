package com.lxq.cloud.module.im.group.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.im.attachment.ImGroupBotAttachmentReader;
import com.lxq.cloud.module.im.bot.service.BotMemorySafety;
import com.lxq.cloud.module.im.bot.service.ImGlobalBotGroupMemoryService;
import com.lxq.cloud.module.im.bot.service.ImGlobalBotMemoryService;
import com.lxq.cloud.module.im.bot.service.ImGlobalBotService;
import com.lxq.cloud.module.im.bot.service.ImGlobalBotTriggerService;
import com.lxq.cloud.module.im.federation.ImFederationStore;
import com.lxq.cloud.module.im.group.bot.ImGroupBotAiGateway;
import com.lxq.cloud.module.im.group.bot.ImGroupBotAiGateway.ConversationTurn;
import com.lxq.cloud.module.im.group.bot.GroupBotBalanceQuery;
import com.lxq.cloud.module.im.group.bot.ImGroupBotCapability;
import com.lxq.cloud.module.im.group.bot.ImGroupBotCapabilityRegistry;
import com.lxq.cloud.module.im.group.entity.ImGroup;
import com.lxq.cloud.module.im.group.entity.ImGroupMember;
import com.lxq.cloud.module.im.group.event.ImGroupMessageCreatedEvent;
import com.lxq.cloud.module.im.group.mapper.ImGroupMapper;
import com.lxq.cloud.module.im.group.mapper.ImGroupMessageMapper;
import com.lxq.cloud.module.im.group.vo.ImGroupMemberVO;
import com.lxq.cloud.module.im.group.vo.ImGroupMessageVO;
import com.lxq.cloud.module.im.group.vo.ImGroupPinnedMessageVO;
import com.lxq.cloud.module.im.group.vo.ImMentionVO;
import com.lxq.cloud.module.im.service.ImMessageContentValidator;
import com.lxq.cloud.module.im.service.ImMediaQuote;
import com.lxq.cloud.module.im.vo.ImPageResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.Duration;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ForkJoinPool;
import java.util.stream.Collectors;

/**
 * 群聊虚拟 AI 机器人自动响应器。
 *
 * <p>核心原则：
 * 1. 明确调用或同一提问者的相关追问可使用工具，主动发言仅作语义判断与受限群记忆提取。
 * 2. 普通群读取触发用户可见的最近 30 条群消息。联邦群仅使用所有在群成员加入后已确认的共享消息。
 * 3. 权限边界严格收敛在当前群可见消息 + 公共信息/通用能力，绝不触碰任何他人隐私数据。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ImGroupBotResponder
{
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("MM-dd HH:mm");
    private static final int CONTEXT_WINDOW_SIZE = 30;
    private static final int MAX_REPLY_CHARS = 1800;
    private static final String LAST_ANSWER = "group-answer";
    private record Conversation(long group, long user) {}
    private final ConcurrentHashMap<Conversation, CompletableFuture<Void>> pending = new ConcurrentHashMap<>();
    private final ImGroupBotService botService;
    private final ImGroupService groupService;
    private final ImGroupMessageService messageService;
    private final ImGroupPinService pinService;
    private final ImGroupMapper groupMapper;
    private final ImGroupMessageMapper messageMapper;
    private final ObjectMapper objectMapper;
    private final ImGroupBotAttachmentReader attachmentReader;

    @Autowired(required = false)
    private ImGroupBotAiGateway aiGateway;

    @Autowired(required = false)
    private GroupBotActivity activity;

    @Autowired(required = false)
    private ImGroupBotCapabilityRegistry capabilityRegistry;

    @Autowired(required = false)
    private ImGlobalBotService globalBotService;

    @Autowired(required = false)
    private ImGlobalBotTriggerService globalBotTriggerService;

    @Autowired(required = false)
    private ImGlobalBotMemoryService memoryService;

    @Autowired(required = false)
    private ImGlobalBotGroupMemoryService groupMemoryService;

    @Autowired(required = false)
    @Qualifier("aiChatExecutor")
    private Executor aiChatExecutor;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onGroupMessageCreated(ImGroupMessageCreatedEvent event)
    {
        if (event == null || event.message() == null)
        {
            return;
        }
        ImGroupMessageVO msg = event.message();
        // 1. 严防循环触发，非普通成员消息/机器人自身消息/系统消息一律忽略
        if (msg.getMsgId() == null || msg.getGroupId() == null || msg.getSenderId() == null || msg.getSenderId() <= 0
                || msg.isSenderBot() || ImGroupBotService.isBotUserId(msg.getSenderId())
                || (globalBotService != null && globalBotService.isGlobalBotUserId(msg.getSenderId())))
        {
            return;
        }
        String configuredBotName = botService.resolveBotName(msg.getGroupId());
        boolean isConfirm = !startsWithMemberMention(msg) && isConfirmationMessage(msg.getContent(), configuredBotName);
        boolean mentioned = mentionsBot(msg.getMentionList()) || isConfirm;
        boolean replyToBot = !mentioned && isReplyToBotMessage(msg);
        boolean groupEnabled = botService.isEnabledForGroup(msg.getGroupId());
        // 群与私聊不共享个人画像或原话。明确记忆命令只经过工具路径，不作为自动学习素材。
        if (groupEnabled && groupMemoryService != null && !isConfirm)
        {
            String sampleText = extractSampleText(msg);
            if (BotMemorySafety.sample(sampleText))
            {
                Runnable learnTask = () -> {
                    try
                    {
                        if (isGroupSampleRecordable(msg))
                            groupMemoryService.recordGroupUtterance(msg.getGroupId(), msg.getSenderId(), sampleText, msg.getMsgId());
                    }
                    catch (RuntimeException ex) { log.debug("跳过群记忆采样 groupId={} msgId={}", msg.getGroupId(), msg.getMsgId()); }
                };
                if (aiChatExecutor != null) aiChatExecutor.execute(learnTask);
                else CompletableFuture.runAsync(learnTask);
            }
        }
        if (activity != null)
        {
            Runnable observation = () -> activity.observe(msg, mentioned || replyToBot);
            if (aiChatExecutor != null) aiChatExecutor.execute(observation);
            else CompletableFuture.runAsync(observation);
        }
        if (!groupEnabled)
        {
            return;
        }
        Executor executor = aiChatExecutor == null ? ForkJoinPool.commonPool() : aiChatExecutor;
        if (!mentioned && !replyToBot && globalBotTriggerService == null) return;
        // 直呼、显式调用与普通追问共用同一队列，避免上一轮还在生成时丢掉同一人的追问。
        String triggerType = mentioned ? "mention" : "reply_to_bot";
        var key = new Conversation(msg.getGroupId(), msg.getSenderId());
        var task = pending.compute(key, (k, previous) -> {
            CompletableFuture<Void> ready = previous == null ? CompletableFuture.completedFuture(null)
                    : previous.handle((result, error) -> null);
            return ready.thenRunAsync(() -> {
                if (!mentioned && !replyToBot) handleGroupProactiveOrFollowup(msg);
                else handleBotInvocation(msg, triggerType,
                        List.of("mention".equals(triggerType) ? "直接 @机器人" : "回复机器人消息"), isConfirm, false);
            }, executor);
        });
        task.whenComplete((ignored, error) -> pending.remove(key, task));
    }

    private boolean isGroupSampleRecordable(ImGroupMessageVO msg)
    {
        if (msg == null || msg.getGroupId() == null || msg.getMsgId() == null) return false;
        boolean shared = botService.sharedConversation(msg.getGroupId());
        if (!shared) return true;
        Long floor = messageMapper.sharedHistoryFloor(msg.getGroupId());
        return "confirmed".equals(msg.getFederationStatus()) && (floor == null || msg.getMsgId() > floor);
    }

    private boolean isReplyToBotMessage(ImGroupMessageVO msg)
    {
        if (msg == null || msg.getMsgId() == null || msg.getGroupId() == null || msg.getSenderId() == null)
        {
            return false;
        }
        if (globalBotService != null && !globalBotService.isReplyToBotEnabled())
        {
            return false;
        }
        int type = msg.getMsgType() == null ? ImMessageContentValidator.TEXT_MESSAGE_TYPE : msg.getMsgType();
        if (type != ImMessageContentValidator.QUOTED_MESSAGE_TYPE || msg.getContent() == null)
        {
            return false;
        }
        try
        {
            long qid = objectMapper.readTree(msg.getContent()).path("quoteId").asLong(0L);
            if (qid <= 0 || qid >= msg.getMsgId()) return false;
            Long floor = botService.sharedConversation(msg.getGroupId()) ? messageMapper.sharedHistoryFloor(msg.getGroupId()) : null;
            ImGroupMessageVO quoted = visibleReference(msg, floor, qid);
            return quoted != null && (quoted.isSenderBot() || ImGroupBotService.isBotUserId(quoted.getSenderId())
                    || (globalBotService != null && globalBotService.isGlobalBotUserId(quoted.getSenderId())));
        }
        catch (Exception ignored)
        {
            return false;
        }
    }

    void handleGroupProactiveOrFollowup(ImGroupMessageVO msg)
    {
        if (msg == null || msg.getGroupId() == null || msg.getMsgId() == null || aiGateway == null || globalBotTriggerService == null)
        {
            return;
        }
        Long groupId = msg.getGroupId();
        Long triggerUserId = msg.getSenderId();
        Long triggerMsgId = msg.getMsgId();
        String text = extractSampleText(msg);
        if (text.isBlank()) return;
        try
        {
            ImGroup group = groupMapper.selectById(groupId);
            if (group == null || !"0".equals(group.getDelFlag()) || !ImGroup.STATUS_NORMAL.equals(group.getStatus())) return;
            ImGroupMember member = groupService.requireActiveMember(groupId, triggerUserId);
            if (Boolean.TRUE.equals(member.getMuted())) return;

            boolean shared = botService.sharedConversation(groupId);
            if (ImFederationStore.isShadowId(triggerUserId) && !shared) return;
            Long floor = shared ? messageMapper.sharedHistoryFloor(groupId) : null;
            if (shared && (!"confirmed".equals(msg.getFederationStatus()) || (floor != null && triggerMsgId <= floor))) return;

            // 直呼机器人提出新请求时，不应被“是否接着聊旧话题”的判定吞掉。
            String botName = botService.resolveBotName(groupId);
            // 真实点选的同名成员优先于昵称文本，不能借用机器人的追问窗口或委托工具。
            boolean addressedElsewhere = startsWithMemberMention(msg);
            boolean addressed = !addressedElsewhere && ImGlobalBotTriggerService.addressedByName(text, botName);
            var followupOpt = globalBotTriggerService.getActiveFollowupWindow(groupId, triggerUserId);
            if (followupOpt.isPresent() && !addressedElsewhere)
            {
                // 余额追问必须在没有可用对话模型时也能回答。
                if (GroupBotBalanceQuery.parse(text) != GroupBotBalanceQuery.NONE)
                {
                    handleBotInvocation(msg, "followup", List.of("模型余额追问"), false, false);
                    return;
                }
                var win = followupOpt.get();
                if (addressed)
                {
                    handleBotInvocation(msg, "followup", List.of("直呼机器人昵称"), false, false);
                    return;
                }
                var previous = previousReply(msg, floor, win.lastBotMsgId(), new LinkedHashMap<>(), true);
                if (previous == null) return;
                var turn = prepareTurn(msg, group, member, floor, "followup", false, true);
                var req = turn.request();
                List<String> recentLines = new ArrayList<>();
                for (var item : req.conversationHistory()) recentLines.add(objectMapper.writeValueAsString(item));
                boolean relevant = aiGateway.judgeFollowupRelevance(
                        botName, turn.tools().groupMemoryPrompt(), annotated(previous), recentLines,
                        req.triggerUserName(), objectMapper.writeValueAsString(req.currentTurn()));
                if (relevant)
                {
                    handleBotInvocation(msg, "followup", List.of("回复后延续监听"), false, false);
                    return;
                }
                else
                {
                    globalBotTriggerService.decrementFollowupWindow(groupId, triggerUserId);
                    return;
                }
            }

            // 2. 正常群聊主动接话判定
            ImGlobalBotTriggerService.TriggerDecision decision =
                    globalBotTriggerService.evaluateGroupMessage(groupId, text, false, false, botName);
            if (!decision.shouldReply()) return;

            // 余额查询有独立的权限校验。其他普通发言先由模型判断是否明确交给机器人处理。
            boolean balanceQuery = GroupBotBalanceQuery.parse(text) != GroupBotBalanceQuery.NONE;
            // 无人点名且未进入追问窗口时，避免主动在群里播报账户余额。
            if (balanceQuery && !addressed) return;
            if ((decision.directToolInvoke() && !addressedElsewhere) || balanceQuery)
            {
                if (!globalBotTriggerService.canAcquireProactiveQuota(groupId)) return;
                if (!globalBotTriggerService.tryAcquireProactiveInFlight(groupId)) return;
                try
                {
                    handleBotInvocation(msg, decision.triggerType(), decision.matchedKeywords(), false, true);
                }
                finally
                {
                    globalBotTriggerService.releaseProactiveInFlight(groupId);
                }
                return;
            }

            handleGlobalProactiveInvocation(msg, group, member, floor, text, decision);
        }
        catch (Exception ex)
        {
            log.debug("全局机器人监听/主动接话跳过 groupId={} msgId={} cause={}", groupId, triggerMsgId, ex.getClass().getSimpleName());
        }
    }

    void handleGlobalProactiveInvocation(ImGroupMessageVO msg)
    {
        handleGroupProactiveOrFollowup(msg);
    }

    private void handleGlobalProactiveInvocation(ImGroupMessageVO msg,
                                                 ImGroup group,
                                                 ImGroupMember member,
                                                 Long floor,
                                                 String text,
                                                 ImGlobalBotTriggerService.TriggerDecision decision)
    {
        Long groupId = msg.getGroupId();
        Long triggerUserId = msg.getSenderId();
        Long triggerMsgId = msg.getMsgId();
        // 先只读检查配额 + 短期并发互斥锁，避免模型返回 PASS 或异常时误扣冷却与窗口次数
        if (!globalBotTriggerService.canAcquireProactiveQuota(groupId)) return;
        if (decision.matchedKeywords().isEmpty() && !globalBotTriggerService.trySemanticProbe(groupId, member.getRole())) return;
        if (!globalBotTriggerService.tryAcquireProactiveInFlight(groupId)) return;
        try
        {
            var turn = prepareTurn(msg, group, member, floor, decision.triggerType(), false, true);
            turn.tools().checkCaller();
            String triggerUserName = turn.request().triggerUserName();
            String botName = turn.request().botName();
            String personaGuide = memoryService == null ? "" : memoryService.buildGroupPersonaPrompt();
            String groupMemoryGuide = groupMemoryService == null ? "" : groupMemoryService.buildGroupMemoryPrompt(groupId, group.getGroupName());
            String styleMode = globalBotService == null ? "adaptive" : globalBotService.getReplyStyleMode();
            String styleHint = "主动接话默认只说一两句。分析原因时区分已知事实和待验证线索，证据不足时不归责、不猜测动机。"
                    + switch (styleMode)
            {
                case "concise" -> "优先一句话给出要点。";
                case "detailed" -> "可以补充一个关键依据或验证办法，等成员追问再展开。";
                default -> "优先补充讨论中遗漏的关键点。";
            };
            boolean allowAutoSummary = globalBotService != null && globalBotService.isAutoSummaryEnabled();
            String summaryRule = allowAutoSummary
                    ? "若讨论较长且有必要，可以自然提炼关键结论。"
                    : "不要主动长篇总结整段群聊（除非成员明确要求总结）。";
            String instruction = "你是群聊中的全局智能机器人「" + botName + "」。"
                    + "请结合上下文自然接话，提供真正有价值的观点、解答或风险提醒。" + styleHint
                    + "重要边界：" + summaryRule + "不要代替人类执行删除、改权限或生产变更；"
                    + "结合上下文判断没必要插话时选择静默。不要带多余前缀。"
                    + (personaGuide.isBlank() ? "" : "\n" + personaGuide);

            var response = aiGateway.proactive(turn.request(), instruction, groupMemoryGuide);
            if (response == null) return;
            turn.tools().checkCaller();
            if (response.direct())
            {
                if (startsWithMemberMention(msg)) return;
                handleBotInvocation(msg, decision.triggerType(), decision.matchedKeywords(), false, true);
                return;
            }
            String cleaned = cleanGeneratedText(response.text(), turn.tools().memberNames);
            if (cleaned.isEmpty() || "PASS".equalsIgnoreCase(cleaned)) return;
            if (cleaned.length() > MAX_REPLY_CHARS) cleaned = cleaned.substring(0, MAX_REPLY_CHARS);

            // 确认有实际回复内容后才正式扣减冷却与 10 分钟窗口配额
            if (!globalBotTriggerService.tryAcquireProactiveQuota(groupId)) return;

            ImGroupMessageVO sent = messageService.sendBotMessage(groupId, cleaned, List.of(), "gbot-proactive-" + triggerMsgId, floor);
            if (sent == null || sent.getMsgId() == null) return;
            globalBotTriggerService.recordActualReply(
                    groupId, group.getGroupName(), decision.triggerType(),
                    decision.matchedKeywords(), text, cleaned, triggerUserId, triggerUserName);
            globalBotTriggerService.openOrRefreshFollowupWindow(
                    groupId, sent.getMsgId(), cleaned, triggerUserId, triggerUserName, false);
        }
        catch (Exception ex)
        {
            log.debug("全局机器人主动接话跳过 groupId={} msgId={} cause={}", groupId, triggerMsgId, ex.getClass().getSimpleName());
        }
        finally
        {
            globalBotTriggerService.releaseProactiveInFlight(groupId);
        }
    }

    static boolean mentionsBot(List<ImMentionVO> mentions)
    {
        if (mentions == null || mentions.isEmpty())
        {
            return false;
        }
        return mentions.stream().anyMatch(m -> m != null && ImGroupBotService.isBotUserId(m.getUserId()));
    }

    private static boolean startsWithMemberMention(ImGroupMessageVO message)
    {
        return message.getMentionList() != null && message.getMentionList().stream().anyMatch(m -> m != null
                && m.getUserId() != null && m.getUserId() > 0 && Integer.valueOf(0).equals(m.getStart()));
    }

    private static boolean isConfirmationMessage(String content, String botName)
    {
        String text = Objects.toString(content, "").strip();
        if (text.matches("(?:确认|取消) [0-9a-f]{8}")) return true;
        return botName != null && !botName.isBlank()
                && text.matches("@" + java.util.regex.Pattern.quote(botName) + "\\s+(?:确认|取消) [0-9a-f]{8}");
    }

    private String extractSampleText(ImGroupMessageVO msg)
    {
        if (msg == null || msg.getContent() == null) return "";
        int type = msg.getMsgType() == null ? ImMessageContentValidator.TEXT_MESSAGE_TYPE : msg.getMsgType();
        String raw = msg.getContent().trim();
        if (type == ImMessageContentValidator.TEXT_MESSAGE_TYPE)
        {
            return mentionsBot(msg.getMentionList()) ? stripBotMention(raw, botService.resolveBotName(msg.getGroupId())) : raw;
        }
        if (type == ImMessageContentValidator.QUOTED_MESSAGE_TYPE)
        {
            try
            {
                String text = objectMapper.readTree(raw).path("text").asText("");
                return mentionsBot(msg.getMentionList()) ? stripBotMention(text, botService.resolveBotName(msg.getGroupId())) : text;
            }
            catch (Exception ignored)
            {
                return "";
            }
        }
        return "";
    }

    /** 供单元测试直接调用的同步执行入口。 */
    void handleBotInvocation(ImGroupMessageVO triggerMsg)
    {
        handleBotInvocation(triggerMsg, "mention", List.of("直接 @机器人"), false, false);
    }

    void handleBotInvocation(ImGroupMessageVO triggerMsg, String triggerType)
    {
        handleBotInvocation(triggerMsg, triggerType,
                List.of("mention".equals(triggerType) ? "直接 @机器人" : "回复机器人消息"), false, false);
    }

    void handleBotInvocation(ImGroupMessageVO triggerMsg,
                             String triggerType,
                             List<String> matchedKeywords,
                             boolean bypassQuotaForConfirm,
                             boolean useProactiveQuota)
    {
        Long groupId = triggerMsg.getGroupId();
        Long triggerUserId = triggerMsg.getSenderId();
        Long triggerMsgId = triggerMsg.getMsgId();
        try
        {
            ImGroup group = groupMapper.selectById(groupId);
            if (group == null || !"0".equals(group.getDelFlag()) || !ImGroup.STATUS_NORMAL.equals(group.getStatus()))
            {
                return;
            }
            ImGroupMember triggerMember = groupService.requireActiveMember(groupId, triggerUserId);
            if (Boolean.TRUE.equals(triggerMember.getMuted())) return;
            boolean shared = botService.sharedConversation(groupId);
            if (ImFederationStore.isShadowId(triggerUserId) && !shared) return;
            Long floor = shared ? messageMapper.sharedHistoryFloor(groupId) : null;
            if (shared && (!"confirmed".equals(triggerMsg.getFederationStatus()) || triggerMsgId == null
                    || (floor != null && triggerMsgId <= floor))) return;

            // 校验通过后再扣减窗口配额；高风险操作确认口令免受 10 分钟上限拦截
            if (!bypassQuotaForConfirm && globalBotTriggerService != null)
            {
                boolean quotaOk = useProactiveQuota
                        ? globalBotTriggerService.tryAcquireProactiveQuota(groupId)
                        : globalBotTriggerService.tryAcquireExplicitQuota(groupId);
                if (!quotaOk) return;
            }
            var turn = prepareTurn(triggerMsg, group, triggerMember, floor, triggerType, bypassQuotaForConfirm, false);
            var aiRequest = turn.request();
            var scopedTools = turn.tools();
            var parsed = turn.parsed();
            String triggerUserName = aiRequest.triggerUserName();
            String reply = null;
            if (parsed.unresolved())
            {
                reply = "有 @ 未绑定到唯一成员，请从群成员列表点选目标后再试。";
            }
            else if (aiGateway != null)
            {
                try
                {
                    reply = aiGateway.generateReply(aiRequest, scopedTools);
                }
                catch (Exception ex)
                {
                    log.warn("群机器人未取得有效模型结果 groupId={} msgId={} err={}",
                            groupId, triggerMsgId, ex.getClass().getSimpleName());
                }
            }
            if (reply == null || reply.isBlank())
            {
                reply = "模型暂时没有返回有效结果，我无法核实本次请求，请稍后重试。";
            }
            scopedTools.checkCaller();
            String clientMsgId = "bot-reply-" + (triggerMsgId != null ? triggerMsgId : System.currentTimeMillis());
            boolean explicitWake = "mention".equals(triggerType) || "reply_to_bot".equals(triggerType);
            List<String> logKeywords = matchedKeywords == null ? List.of() : matchedKeywords;
            ImGroupMessageVO sent = null;
            if (reply.startsWith("@@IM_BOT_CONFIRM_CARD@@"))
            {
                try
                {
                    sent = messageService.sendBotCard(groupId, ImMessageContentValidator.BOT_CONFIRMATION_MESSAGE_TYPE,
                            reply.substring("@@IM_BOT_CONFIRM_CARD@@".length()), clientMsgId, floor);
                    if (sent == null || sent.getMsgId() == null) throw new IllegalStateException("确认卡片缺少消息 ID");
                }
                catch (RuntimeException ex)
                {
                    log.warn("群机器人确认卡片发送失败 groupId={} triggerMsgId={} err={}",
                            groupId, triggerMsgId, ex.getClass().getSimpleName());
                    // 卡片事务结束后复核可见性。沿用同一幂等键，避免重复回复或泄露确认码。
                    scopedTools.checkCaller();
                    sent = null;
                    reply = "确认卡片发送失败，本次操作尚未执行，请重新发起。";
                }
            }
            if (sent == null)
            {
                String finalReply = sanitizeReply(reply, triggerUserName, scopedTools.memberNames);
                List<ImMentionVO> replyMentions = List.of(new ImMentionVO(triggerUserId, triggerUserName, 0, triggerUserName.length() + 1));
                sent = messageService.sendBotMessage(groupId, finalReply, replyMentions, clientMsgId, floor);
            }
            // 仅保存已送达答复的定位，不保存模型文本，不开启任何被动监听。
            if (activity != null && sent != null && sent.getMsgId() != null && triggerMsgId != null
                    && Objects.equals(sent.getMsgType(), ImMessageContentValidator.TEXT_MESSAGE_TYPE)
                    && !reply.startsWith(GroupBotBalanceQuery.HEADER) && !BotMemorySafety.personalMemoryMessage(sent.getContent()))
                activity.rememberReference(groupId, triggerUserId, LAST_ANSWER, sent.getMsgId(), triggerMsgId);
            if (globalBotTriggerService != null && sent != null && sent.getMsgId() != null)
            {
                String historyReply = sent.getContent();
                if (Objects.equals(sent.getMsgType(), ImMessageContentValidator.BOT_CONFIRMATION_MESSAGE_TYPE))
                    historyReply = "[操作确认卡片]";
                else if (reply.startsWith(GroupBotBalanceQuery.HEADER))
                    historyReply = GroupBotBalanceQuery.REDACTED;
                globalBotTriggerService.recordActualReply(groupId, group.getGroupName(), triggerType,
                        logKeywords, parsed.prompt(), historyReply, triggerUserId, triggerUserName);
                globalBotTriggerService.openOrRefreshFollowupWindow(
                        groupId, sent.getMsgId(), historyReply, triggerUserId, triggerUserName, explicitWake);
            }
        }
        catch (Exception ex)
        {
            log.warn("群机器人响应异常 groupId={} triggerMsgId={}", groupId, triggerMsgId, ex);
        }
    }

    private record Turn(ImGroupBotAiGateway.BotRequest request, ScopedGroupToolsImpl tools, ParsedTrigger parsed) {}

    /** 显式和主动判断共用同一份发言、引用、角色信息。主动判断阶段不挂载操作能力。 */
    private Turn prepareTurn(ImGroupMessageVO message, ImGroup group, ImGroupMember member, Long floor,
                             String triggerType, boolean confirmation, boolean proactive)
    {
        Long groupId = message.getGroupId();
        Long user = message.getSenderId();
        Long id = message.getMsgId();
        String botName = botService.resolveBotName(groupId);
        var directory = memberDirectory(user, groupId, botName);
        directory.roles().put(user, member.getRole());
        String name = directory.names().getOrDefault(user, "群成员");
        var parsed = parseTriggerMessage(message, botName, floor);
        var history = conversationHistory(message, parsed, directory, floor, confirmation, proactive);
        var current = toTurn(message, message, parsed.prompt(), "current", parsed.quoted(), directory);
        var tools = new ScopedGroupToolsImpl(groupId, user, id, group, directory.names(), directory.aliases(),
                floor, mentionIds(message), message.getContent(), parsed);
        var action = new ImGroupBotCapability.BotActionContext(groupId, group.getGroupName(), user, name, member.getRole(),
                id, current.replyToMessageId(), floor != null);
        boolean collab = !proactive && capabilityRegistry != null
                && (globalBotService == null || globalBotService.isGroupCollabEnabled());
        List<ImGroupBotCapability> capabilities = collab ? capabilityRegistry.all().stream()
                .filter(c -> allowed(c.name(), member.getRole(), floor != null))
                .filter(c -> !ImFederationStore.isShadowId(user) || "list_group_collab".equals(c.name())).toList() : List.of();
        var request = new ImGroupBotAiGateway.BotRequest(groupId, group.getGroupName(), botName, user, name,
                parsed.prompt(), parsed.quotedSummary(), history, action, capabilities, current, parsed.bareMention(), triggerType);
        return new Turn(request, tools, parsed);
    }

    /** 不凭昵称、模型输出或引用快照认人。仅信任同群可见原文及本机机器人生成的关联 ID。 */
    private Long sourceId(ImGroupMessageVO item)
    {
        if (item == null || item.getMsgId() == null) return null;
        try
        {
            long id;
            if (Objects.equals(item.getMsgType(), ImMessageContentValidator.QUOTED_MESSAGE_TYPE))
                id = objectMapper.readTree(item.getContent()).path("quoteId").asLong(0L);
            else if (ImGroupBotService.isBotUserId(item.getSenderId()))
            {
                String clientId = Objects.toString(item.getClientMsgId(), "");
                if (!clientId.matches("(?:bot-reply|gbot-proactive)-[0-9]{1,19}")) return null;
                id = Long.parseLong(clientId.substring(clientId.lastIndexOf('-') + 1));
            }
            else return null;
            return id > 0 && id < item.getMsgId() ? id : null;
        }
        catch (Exception ignored) { return null; }
    }

    private ImGroupMessageVO visibleReference(ImGroupMessageVO current, Long floor, Long id)
    {
        if (id == null || id <= 0 || id.equals(current.getMsgId()) || (floor != null && id <= floor)) return null;
        var row = messageService.visibleToBot(current.getSenderId(), current.getGroupId(), id);
        return row != null && id.equals(row.getMsgId())
                && (row.getGroupId() == null || current.getGroupId().equals(row.getGroupId()))
                && !Objects.equals(row.getMsgType(), ImMessageContentValidator.REVOKED_MESSAGE_TYPE)
                && shareable(row, floor) && !conversationBody(row).isBlank() ? row : null;
    }

    private ImGroupMessageVO previousReply(ImGroupMessageVO current, Long floor, Long replyId,
                                            Map<Long, ImGroupMessageVO> history, boolean fromWindow)
    {
        var reply = history.get(replyId);
        if (reply == null) reply = visibleReference(current, floor, replyId);
        if (reply == null || !ImGroupBotService.isBotUserId(reply.getSenderId())) return null;
        Long sourceId = sourceId(reply);
        // 旧版监听窗口绑定到用户。仅兼容旧回复，异步晚到的答复仍必须能重查到本人的原始问题。
        if (sourceId == null) return fromWindow && replyId < current.getMsgId()
                && reply.getClientMsgId() == null && mentionIds(reply).isEmpty() ? reply : null;
        if (sourceId >= current.getMsgId()) return null;
        var source = history.get(sourceId);
        if (source == null) source = visibleReference(current, floor, sourceId);
        if (source == null || !current.getSenderId().equals(source.getSenderId())) return null;
        history.put(sourceId, source);
        return reply;
    }

    private List<ConversationTurn> conversationHistory(ImGroupMessageVO current, ParsedTrigger parsed,
                                                       MemberDirectory directory, Long floor, boolean confirmation,
                                                       boolean proactive)
    {
        Long groupId = current.getGroupId(), user = current.getSenderId();
        Map<Long, ImGroupMessageVO> visible = new TreeMap<>();
        for (var row : fetchRecentVisible(user, groupId, proactive ? 12 : CONTEXT_WINDOW_SIZE, current.getMsgId(), floor))
        {
            if (row.getMsgId() != null && row.getMsgId() < current.getMsgId()
                    && (row.getGroupId() == null || groupId.equals(row.getGroupId())) && !conversationBody(row).isBlank())
                visible.put(row.getMsgId(), row);
        }
        ImGroupMessageVO focus = parsed.quoted();
        ImGroupMessageVO lastAnswer = null;
        if (focus == null && !confirmation && parsed.quotedSummary().isEmpty())
        {
            Long previousId = activity == null ? null : activity.previous(groupId, user, LAST_ANSWER);
            boolean fromWindow = previousId == null;
            if (fromWindow && globalBotTriggerService != null)
                previousId = globalBotTriggerService.getActiveFollowupWindow(groupId, user)
                        .map(ImGlobalBotTriggerService.FollowupWindow::lastBotMsgId).orElse(null);
            if (previousId != null && previousId > 0)
                lastAnswer = previousReply(current, floor, previousId, visible, fromWindow);
            focus = lastAnswer;
        }
        // 只补齐当前引用或本人上次问答的短链，其他人的历史消息只能在本轮可见集合内连线。
        for (int depth = 0; focus != null && depth <= 2; ++depth)
        {
            visible.put(focus.getMsgId(), focus);
            Long source = sourceId(focus);
            if (depth == 2 || source == null || source >= current.getMsgId()) break;
            focus = visible.get(source);
            if (focus == null) focus = visibleReference(current, floor, source);
        }
        List<ConversationTurn> turns = new ArrayList<>(visible.size());
        for (var item : visible.values())
        {
            var reference = sourceId(item);
            var origin = reference == null ? null : visible.get(reference);
            boolean prior = item == lastAnswer || (ImGroupBotService.isBotUserId(item.getSenderId())
                    && origin != null && user.equals(origin.getSenderId()));
            String relation = item == parsed.quoted() ? "quoted" : prior ? "prior_answer"
                    : user.equals(item.getSenderId()) ? "asker" : "others";
            String body = conversationBody(item);
            if (item == lastAnswer && Objects.equals(item.getMsgType(), ImMessageContentValidator.TEXT_MESSAGE_TYPE)
                    && item.getContent() != null && !item.getContent().contains(GroupBotBalanceQuery.HEADER))
                body = item.getContent().substring(0, Math.min(MAX_REPLY_CHARS, item.getContent().length()));
            turns.add(toTurn(current, item, body, relation, origin, directory));
        }
        return List.copyOf(turns);
    }

    private ConversationTurn toTurn(ImGroupMessageVO current, ImGroupMessageVO item, String body,
                                    String relation, ImGroupMessageVO origin, MemberDirectory directory)
    {
        Long user = item.getSenderId();
        boolean bot = item.isSenderBot() || ImGroupBotService.isBotUserId(user)
                || (globalBotService != null && globalBotService.isGlobalBotUserId(user));
        String name = directory.names().getOrDefault(user, bot ? "机器人" : "群成员");
        String time = item.getSendTime() == null ? "" : TIME_FMT.format(item.getSendTime());
        Long age = item.getSendTime() == null || current.getSendTime() == null ? null
                : Math.max(0L, Duration.between(item.getSendTime(), current.getSendTime()).getSeconds());
        Set<Long> mentions = item.getMentionList() == null ? Set.of() : item.getMentionList().stream()
                .filter(Objects::nonNull).map(ImMentionVO::getUserId).filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        return new ConversationTurn(bot, name, time, body, item.getMsgId(), user, directory.roles().get(user),
                mentions, origin == null ? null : origin.getMsgId(), origin == null ? null : origin.getSenderId(), relation, age);
    }

    private ParsedTrigger parseTriggerMessage(ImGroupMessageVO msg, String botName, Long floor)
    {
        String rawContent = Objects.toString(msg.getContent(), "");
        int msgType = msg.getMsgType() == null ? ImMessageContentValidator.TEXT_MESSAGE_TYPE : msg.getMsgType();
        String text = rawContent;
        String quotedSummary = "";
        ImGroupMessageVO quoted = null;
        ImMediaQuote mediaQuote = null;

        if (msgType == ImMessageContentValidator.QUOTED_MESSAGE_TYPE)
        {
            try
            {
                JsonNode root = objectMapper.readTree(rawContent);
                text = root.path("text").asText("");
                long qid = root.path("quoteId").asLong(0L);
                if (qid > 0 && qid < msg.getMsgId())
                {
                    ImGroupMessageVO row = visibleReference(msg, floor, qid);
                    if (row != null)
                    {
                        quoted = row;
                        quotedSummary = annotated(row);
                        if (Objects.equals(row.getMsgType(), ImMessageContentValidator.IMAGE_MESSAGE_TYPE)
                                || Objects.equals(row.getMsgType(), ImMessageContentValidator.VIDEO_MESSAGE_TYPE))
                        {
                            mediaQuote = ImMediaQuote.parse(root.path("quoteText").asText());
                            if (mediaQuote != null) quotedSummary += " " + mediaQuote.label();
                        }
                    }
                    else
                    {
                        quotedSummary = "[引用消息已撤回或不可见]";
                    }
                }
            }
            catch (Exception ignored)
            {
                text = "";
                quotedSummary = "[引用消息已撤回或不可见]";
            }
        }
        else if (msgType == ImMessageContentValidator.IMAGE_MESSAGE_TYPE)
        {
            text = "帮我看看这张图";
        }
        else if (msgType == ImMessageContentValidator.FILE_MESSAGE_TYPE)
        {
            text = "帮我看看这个文件";
        }

        // 正文可能使用联邦地址，按已校验的提及区间移除，勿将房间标识传给模型。
        boolean botRemoved = false;
        var unbound = new StringBuilder(text);
        StringBuilder prompt = new StringBuilder(text);
        for (int i = msg.getMentionList() == null ? -1 : msg.getMentionList().size() - 1; i >= 0; i--)
        {
            ImMentionVO mention = msg.getMentionList().get(i);
            if (mention == null) continue;
            Integer start = mention.getStart();
            Integer end = mention.getEnd();
            if (start != null && end != null && start >= 0 && end > start && end <= unbound.length())
                unbound.replace(start,end," ".repeat(end - start));
            if (ImGroupBotService.isBotUserId(mention.getUserId()) && start != null && end != null
                    && start >= 0 && end > start && end <= prompt.length())
            {
                prompt.replace(start, end, " ");
                botRemoved = true;
            }
        }
        // 有成员恰巧与机器人同名时，不能因为文本相同就删掉真实的提及。
        boolean legacyBotMention = !botRemoved && (mentionsBot(msg.getMentionList()) || mentionIds(msg).isEmpty());
        String cleaned = legacyBotMention ? stripBotMention(prompt.toString(), botName) : prompt.toString().strip();
        boolean bareMention = mentionsBot(msg.getMentionList()) && quotedSummary.isBlank()
                && cleaned.matches("[\\s\\p{Z}，,、。:：!?！？]*");
        if (bareMention)
        {
            cleaned = "";
        }
        else if (cleaned.isBlank() && !quotedSummary.isBlank())
        {
            cleaned = "帮我看看上面引用的这条消息";
        }
        String leftover = legacyBotMention ? stripBotMention(unbound.toString(),botName) : unbound.toString();
        boolean unresolved = UNBOUND_MENTION.matcher(leftover).find();
        return new ParsedTrigger(cleaned, quotedSummary, quoted, mediaQuote, unresolved, leftover, bareMention);
    }

    private String stripBotMention(String text, String botName)
    {
        if (text == null)
        {
            return "";
        }
        String result = text;
        if (botName != null && !botName.isBlank())
        {
            result = result.replace("@" + botName, " ");
        }
        result = result.replace("@" + ImGroupBotService.DEFAULT_BOT_NAME, " ");
        return result.trim();
    }

    private record MemberDirectory(Map<Long, String> names, Map<Long, List<String>> aliases, Map<Long, Integer> roles) {}

    /** 按同一份成员快照构造公开名、真实角色和仅供本地消歧的别名。私有备注不传给模型。 */
    private MemberDirectory memberDirectory(Long viewerId, Long groupId, String botName)
    {
        Map<Long, String> names = new LinkedHashMap<>();
        Map<Long, List<String>> aliases = new LinkedHashMap<>();
        Map<Long, Integer> roles = new LinkedHashMap<>();
        names.put(ImGroupBotService.BOT_USER_ID, botName);
        try
        {
            for (ImGroupMemberVO m : groupService.members(viewerId, groupId))
            {
                if (m.getUserId() == null || m.isBot() || !ImGroupMember.STATUS_ACTIVE.equals(m.getStatus())) continue;
                String name = firstNonBlank(m.getGroupNickname(), m.getNickName(), m.getUserName());
                names.put(m.getUserId(), name.isBlank() ? "成员" + m.getUserId() : name);
                roles.put(m.getUserId(), m.getRole());
                LinkedHashSet<String> values = new LinkedHashSet<>();
                for (String value : java.util.Arrays.asList(m.getRemark(), m.getGroupNickname(), m.getNickName(), m.getUserName()))
                {
                    if (value != null && !value.isBlank()) values.add(value.strip());
                }
                aliases.put(m.getUserId(), List.copyOf(values));
            }
        }
        catch (Exception ignored)
        {
        }
        return new MemberDirectory(names, aliases, roles);
    }

    private static String firstNonBlank(String... values)
    {
        for (String value : values) if (value != null && !value.isBlank()) return value.strip();
        return "";
    }

    static boolean allowed(String name, Integer role, boolean shared)
    {
        boolean manager = Objects.equals(role, ImGroupMember.ROLE_OWNER) || Objects.equals(role, ImGroupMember.ROLE_ADMIN);
        return switch (name)
        {
            case "update_group_announcement", "manage_group_pin" -> manager;
            case "create_group_vote", "list_group_collab", "close_group_vote" -> true;
            case "finish_group_task", "create_group_task" -> true;
            default -> false;
        };
    }

    private static Set<Long> mentionIds(ImGroupMessageVO msg)
    {
        if (msg.getMentionList() == null) return Set.of();
        return msg.getMentionList().stream().filter(Objects::nonNull).map(ImMentionVO::getUserId)
                .filter(id -> id != null && id > 0).collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private String annotated(ImGroupMessageVO message)
    {
        String body = conversationBody(message);
        if (body.isBlank() || body.equals(GroupBotBalanceQuery.REDACTED)) return body;
        return isTextOrQuote(message) ? withReference(message, body) : body;
    }

    private static boolean isTextOrQuote(ImGroupMessageVO message)
    {
        return Objects.equals(message.getMsgType(), ImMessageContentValidator.TEXT_MESSAGE_TYPE)
                || Objects.equals(message.getMsgType(), ImMessageContentValidator.QUOTED_MESSAGE_TYPE);
    }

    private String conversationBody(ImGroupMessageVO message)
    {
        String body = Objects.toString(message.getContent(), "");
        if (ImGroupBotService.isBotUserId(message.getSenderId()) && body.contains(GroupBotBalanceQuery.HEADER))
            return GroupBotBalanceQuery.REDACTED;
        if (!isTextOrQuote(message))
            return withReference(message, describeMessageContent(message.getMsgType(), body));
        if (Objects.equals(message.getMsgType(), ImMessageContentValidator.QUOTED_MESSAGE_TYPE))
        {
            // 引用快照可能含已撤回或早于入群水位的内容，只保留本次回复正文。
            try { body = objectMapper.readTree(body).path("text").asText(""); }
            catch (Exception ignored) { return ""; }
        }
        if (BotMemorySafety.personalMemoryMessage(body)) return "";
        return body.length() > 360 ? body.substring(0, 360) + "…" : body;
    }

    private static String withReference(ImGroupMessageVO message, String body)
    {
        Set<Long> targets = mentionIds(message);
        return "[消息#" + message.getMsgId() + " 发言者=" + message.getSenderId()
                + (targets.isEmpty() ? "" : " 提及=" + targets) + "] " + body;
    }

    static boolean shareable(ImGroupMessageVO message, Long floor)
    {
        return floor == null || (message.getMsgId() != null && message.getMsgId() > floor
                && "confirmed".equals(message.getFederationStatus())
                && message.getMsgType() != null && switch (message.getMsgType())
                {
                    case ImMessageContentValidator.TEXT_MESSAGE_TYPE, ImMessageContentValidator.IMAGE_MESSAGE_TYPE,
                            ImMessageContentValidator.VIDEO_MESSAGE_TYPE, ImMessageContentValidator.QUOTED_MESSAGE_TYPE,
                            ImMessageContentValidator.FILE_MESSAGE_TYPE, ImMessageContentValidator.TASK_MESSAGE_TYPE,
                            ImMessageContentValidator.VOTE_MESSAGE_TYPE -> true;
                    default -> false;
                });
    }

    private List<ImGroupMessageVO> fetchRecentVisible(Long userId, Long groupId, int limit, Long excludeMsgId, Long floor)
    {
        // 以触发消息为锚点，避免排队期间的新消息把本轮需要的图片和上下文挤出窗口。
        return messageService.historyWindow(userId, groupId, limit, "before", excludeMsgId).records().stream()
                .filter(m -> shareable(m, floor))
                .filter(m -> !Objects.equals(m.getMsgType(), ImMessageContentValidator.REVOKED_MESSAGE_TYPE))
                .toList();
    }

    private String formatVisibleMessages(List<ImGroupMessageVO> list, Map<Long, String> memberNames)
    {
        if (list == null || list.isEmpty())
        {
            return "（暂无可见历史消息）";
        }
        StringBuilder sb = new StringBuilder();
        for (ImGroupMessageVO item : list)
        {
            String time = item.getSendTime() == null ? "" : TIME_FMT.format(item.getSendTime());
            String sender = memberNames.getOrDefault(item.getSenderId(), "成员" + item.getSenderId());
            String body = annotated(item);
            if (!body.isBlank())
                sb.append('[').append(time).append("] ").append(sender.replaceAll("\\R", " ")).append("：")
                        .append(body.replaceAll("\\R", "\n  ")).append('\n');
        }
        return sb.toString().trim();
    }

    private String describeMessageContent(Integer msgType, String content)
    {
        int type = msgType == null ? 1 : msgType;
        String raw = Objects.toString(content, "").trim();
        return switch (type)
        {
            case ImMessageContentValidator.IMAGE_MESSAGE_TYPE -> "[发了一张图片]";
            case ImMessageContentValidator.VIDEO_MESSAGE_TYPE -> "[发了一段视频]";
            case ImMessageContentValidator.VOICE_MESSAGE_TYPE -> "[发了一条语音]";
            case ImMessageContentValidator.BOT_CONFIRMATION_MESSAGE_TYPE -> "[操作确认卡片]";
            case ImMessageContentValidator.FILE_MESSAGE_TYPE ->
            {
                try
                {
                    JsonNode node = objectMapper.readTree(raw);
                    yield "[发了文件：" + node.path("name").asText("附件") + "]";
                }
                catch (Exception e)
                {
                    yield "[发了一个文件]";
                }
            }
            case ImMessageContentValidator.QUOTED_MESSAGE_TYPE ->
            {
                try
                {
                    JsonNode node = objectMapper.readTree(raw);
                    String text = node.path("text").asText("");
                    String snippet = node.path("quoteText").asText("");
                    yield snippet.isBlank() ? text : text + "（引用了：" + snippet + "）";
                }
                catch (Exception e)
                {
                    yield raw;
                }
            }
            case ImMessageContentValidator.GROUP_NOTICE_MESSAGE_TYPE ->
            {
                try
                {
                    JsonNode node = objectMapper.readTree(raw);
                    String detail = node.path("detail").asText("");
                    String actor = node.path("actorName").asText("");
                    yield "[群动态] " + (detail.isBlank() ? actor + " " + node.path("action").asText("") : actor + " " + detail);
                }
                catch (Exception e)
                {
                    yield "[群动态]";
                }
            }
            case ImMessageContentValidator.TASK_MESSAGE_TYPE -> "[发起了群任务：" + extractJsonTitle(raw, "任务") + "]";
            case ImMessageContentValidator.VOTE_MESSAGE_TYPE -> "[发起了群投票：" + extractJsonTitle(raw, "投票") + "]";
            default -> raw.length() > 360 ? raw.substring(0, 360) + "…" : raw;
        };
    }

    private String extractJsonTitle(String raw, String fallback)
    {
        try
        {
            String title = objectMapper.readTree(raw).path("title").asText("");
            return title.isBlank() ? fallback : title;
        }
        catch (Exception e)
        {
            return fallback;
        }
    }

    private static String cleanGeneratedText(String raw, Map<Long, String> names)
    {
        // 模型生成的称呼没有系统绑定的收件人。移除开头的自造提及，正文内的人名保留，邮箱不受影响。
        String text = Objects.toString(raw, "").strip()
                .replaceAll("\\[消息#[0-9]+ 发言者=-?[0-9]+(?: 提及=\\[[0-9, ]+])?] ?", "").strip();
        if (!text.contains("@") && !text.contains("＠")) return text;
        // 只移除群内真实称呼的提及符，避免误改邮件地址或代码中的注解。
        var known = names.values().stream().filter(n -> n != null && !n.isBlank()).distinct()
                .sorted((a, b) -> Integer.compare(b.length(), a.length())).toList();
        for (String name : known)
        {
            if (text.contains("@" + name) || text.contains("＠" + name))
                text = text.replaceAll("(?<![A-Za-z0-9._%+-])[@＠]" + java.util.regex.Pattern.quote(name),
                        java.util.regex.Matcher.quoteReplacement(name));
        }
        return text;
    }

    private static String sanitizeReply(String raw, String triggerUserName, Map<Long, String> names)
    {
        String body = Objects.toString(raw, "").strip();
        while (body.startsWith("@") || body.startsWith("＠"))
        {
            String addressed = body.substring(1);
            String target = names.values().stream().filter(name -> name != null && !name.isBlank()
                            && addressed.startsWith(name) && (addressed.length() == name.length()
                            || " \t\n\r，,、：:＠@".indexOf(addressed.charAt(name.length())) >= 0))
                    .max(java.util.Comparator.comparingInt(String::length)).orElse(null);
            if (target == null) break;
            body = addressed.substring(target.length()).replaceFirst("^[\\s\\p{Z}，,、：:]+", "");
        }
        body = cleanGeneratedText(body, names);
        String text = "@" + triggerUserName + " " + (body.isBlank() ? "我没理解清楚，能再说具体一点吗？" : body);
        return text.length() > MAX_REPLY_CHARS ? text.substring(0, MAX_REPLY_CHARS - 1) + "…" : text;
    }

    // 只判断是否残留未绑定的提及，不按名字、关键词或上下文猜测身份。排除邮箱中的 @。
    private static final java.util.regex.Pattern UNBOUND_MENTION =
            java.util.regex.Pattern.compile("(?<![A-Za-z0-9._%+-])@(?=[\\p{L}\\p{N}_])");

    private record ParsedTrigger(String prompt, String quotedSummary, ImGroupMessageVO quoted, ImMediaQuote mediaQuote,
                                 boolean unresolved, String textWithoutMentions, boolean bareMention)
    {
    }

    /**
     * 严格绑定单个 (groupId, triggerUserId) 的工具实现，任何调用都无法越权读取其他群或不可见历史。
     */
    private final class ScopedGroupToolsImpl implements ImGroupBotAiGateway.GroupScopeTools
    {
        private final Long groupId;
        private final Long triggerUserId;
        private final Long triggerMsgId;
        private final ImGroup group;
        private final Map<Long, String> memberNames;
        private final Map<Long, List<String>> memberAliases;
        private final Long floor;
        private final Set<Long> mentioned;
        private final String originalContent;
        private final ParsedTrigger trigger;

        private ScopedGroupToolsImpl(Long groupId, Long triggerUserId, Long triggerMsgId,
                                     ImGroup group, Map<Long, String> memberNames, Map<Long, List<String>> memberAliases,
                                     Long floor, Set<Long> mentioned, String originalContent, ParsedTrigger trigger)
        {
            this.groupId = groupId;
            this.triggerUserId = triggerUserId;
            this.triggerMsgId = triggerMsgId;
            this.group = group;
            this.memberNames = memberNames;
            this.memberAliases = memberAliases;
            this.floor = floor;
            this.mentioned = java.util.Collections.unmodifiableSet(new LinkedHashSet<>(mentioned));
            this.originalContent = originalContent;
            this.trigger = trigger;
        }

        @Override public Set<Long> mentioned() { return mentioned; }
        @Override public String textWithoutMentions() { return trigger.textWithoutMentions(); }
        @Override public boolean shared() { return floor != null; }
        @Override public boolean active(long id) { return id > 0 && memberNames.containsKey(id)
                && groupService.requireActiveMember(groupId,id) != null; }
        @Override public Long uniqueAlias(String alias)
        {
            var matches = memberAliases.entrySet().stream()
                    .filter(e -> e.getValue().stream().anyMatch(n -> n != null && alias.equalsIgnoreCase(n.strip())))
                    .map(Map.Entry::getKey).distinct().limit(2).toList();
            return matches.size() == 1 ? matches.get(0) : null;
        }
        @Override public boolean namedInRequest(long id)
        {
            if (!active(id) || originalContent == null) return false;
            if (mentioned.contains(id)) return true;
            String text = trigger.textWithoutMentions().toLowerCase(Locale.ROOT);
            List<String> aliases = memberAliases.getOrDefault(id, List.of());
            if (aliases.isEmpty()) return false;
            for (String alias : aliases)
            {
                String candidate = alias == null ? "" : alias.strip();
                if (candidate.isBlank() || !text.contains(candidate.toLowerCase(Locale.ROOT))) continue;
                long hits = memberAliases.values().stream().filter(items -> items.stream()
                        .anyMatch(item -> candidate.equalsIgnoreCase(item == null ? "" : item.strip()))).count();
                if (hits == 1) return true;
            }
            return false;
        }
        @Override public String members()
        {
            return memberNames.entrySet().stream().filter(e -> e.getKey() > 0)
                    .map(e -> e.getKey() + "=" + e.getValue()
                            + (ImFederationStore.isShadowId(e.getKey()) ? "(跨站)" : ""))
                    .collect(Collectors.joining("，"));
        }

        @Override public Long previous(String kind)
        {
            return activity == null ? null : activity.previous(groupId, triggerUserId, kind);
        }

        @Override public void remember(String kind, long id)
        {
            if (activity != null) activity.rememberReference(groupId, triggerUserId, kind, id, triggerMsgId);
        }

        @Override public String preferences()
        {
            String text = activity == null ? "" : activity.preference(groupId, triggerUserId);
            return BotMemorySafety.safe(text) ? text : "";
        }

        @Override public String personaAndStylePrompt()
        {
            return memoryService == null ? "" : memoryService.buildGroupPersonaPrompt();
        }

        @Override public String groupMemoryPrompt()
        {
            if (groupMemoryService == null) return "";
            return groupMemoryService.buildGroupMemoryPrompt(groupId, group.getGroupName());
        }

        @Override public String replyStyleMode()
        {
            return globalBotService == null ? "adaptive" : globalBotService.getReplyStyleMode();
        }

        @Override public Long sharedHistoryFloor()
        {
            return floor;
        }

        @Override public void checkCaller()
        {
            ImGroupMessageVO current = messageService.visibleToBot(triggerUserId, groupId, triggerMsgId);
            if (!botService.isEnabledForGroup(groupId) || shared() != botService.sharedConversation(groupId)
                    || (shared() && messageMapper.sharedHistoryFloor(groupId) > floor)
                    || current == null || !Objects.equals(current.getSenderId(), triggerUserId)
                    || !shareable(current, floor) || !Objects.equals(originalContent, current.getContent())
                    || !mentioned.equals(mentionIds(current))
                    || (trigger.bareMention() && !mentionsBot(current.getMentionList())))
                throw new IllegalStateException("群权限或原消息已变化，请重新提问");
            if (trigger.quoted() != null)
            {
                var source = visibleReference(current, floor, trigger.quoted().getMsgId());
                if (source == null || !Objects.equals(trigger.quoted().getSenderId(), source.getSenderId())
                        || !Objects.equals(trigger.quoted().getContent(), source.getContent()))
                    throw new IllegalStateException("引用的原消息已变化，请重新提问");
            }
        }

        @Override public boolean originalRequestVisible(long id)
        {
            var original = source(id);
            return original != null && !original.isEdited() && Objects.equals(triggerUserId, original.getSenderId());
        }

        private ImGroupMessageVO source(long id)
        {
            if (id <= 0 || id >= triggerMsgId) return null;
            checkCaller();
            var message = messageService.visibleToBot(triggerUserId, groupId, id);
            return message != null && shareable(message, floor) ? message : null;
        }

        private ImGroupMessageVO attachmentSource(long id)
        {
            var message = source(id);
            if (message == null || trigger.mediaQuote() == null || !Objects.equals(trigger.quoted().getMsgId(), id))
                return message;
            return attachmentReader.quotedItem(message, trigger.mediaQuote());
        }

        @Override public ImGroupBotAiGateway.BotAttachments attachment(long id)
        {
            var message = attachmentSource(id);
            return message == null ? ImGroupBotAiGateway.BotAttachments.unavailable("消息已撤回或不可见")
                    : attachmentReader.read(triggerUserId, message);
        }

        @Override public ImGroupBotAiGateway.Clip clip(long id)
        {
            var message = attachmentSource(id);
            return message == null ? null : attachmentReader.clip(message);
        }

        @Override public String messagesBefore(long before, int limit)
        {
            var records = messageService.historyWindow(triggerUserId, groupId, Math.min(30, Math.max(1, limit)),
                    "before", before <= 0 ? triggerMsgId : Math.min(before, triggerMsgId)).records();
            return formatVisibleMessages(records.stream().filter(m -> shareable(m, floor))
                    .filter(m -> m.getMsgType() != ImMessageContentValidator.REVOKED_MESSAGE_TYPE).toList(), memberNames);
        }

        @Override
        public String searchGroupMessages(String keyword, String category, int limit)
        {
            int safeLimit = Math.min(20, Math.max(1, limit));
            String safeCategory = category == null || category.isBlank() ? "all" : category.trim().toLowerCase(Locale.ROOT);
            ImPageResult<ImGroupMessageVO> page = messageService.search(
                    triggerUserId, groupId, keyword, safeCategory, 1, safeLimit + 2);
            List<ImGroupMessageVO> records = page == null || page.getRecords() == null ? List.of()
                    : page.getRecords().stream()
                    .filter(m -> shareable(m, floor))
                    .filter(m -> triggerMsgId == null || (m.getMsgId() != null && m.getMsgId() < triggerMsgId))
                    .filter(m -> !ImGroupBotService.isBotUserId(m.getSenderId()))
                    .limit(safeLimit)
                    .toList();
            if (records.isEmpty())
            {
                return "在当前群你可见的聊天记录里暂时没找到匹配的消息。";
            }
            return formatVisibleMessages(records, memberNames);
        }

        @Override
        public String getRecentGroupMessages(int limit)
        {
            int safeLimit = Math.min(30, Math.max(1, limit));
            List<ImGroupMessageVO> recent = fetchRecentVisible(triggerUserId, groupId, safeLimit, triggerMsgId, floor);
            return formatVisibleMessages(recent, memberNames);
        }

        @Override
        public String getGroupOverview()
        {
            StringBuilder sb = new StringBuilder();
            sb.append("群名称：").append(group.getGroupName()).append('\n');
            String announcement = floor == null ? group.getAnnouncement()
                    : messageMapper.sharedAnnouncement(groupId, floor);
            sb.append("群公告：").append(announcement == null || announcement.isBlank()
                    ? "暂无可见群公告" : announcement.trim()).append('\n');
            sb.append("群成员：").append(members()).append('\n');
            try
            {
                List<ImGroupPinnedMessageVO> pins = pinService.pins(triggerUserId, groupId);
                if (floor != null && pins != null)
                {
                    var visible = pins.stream().map(p -> source(p.getMessageId())).filter(Objects::nonNull)
                            .map(ImGroupBotResponder.this::annotated).toList();
                    if (!visible.isEmpty()) sb.append("共享置顶：").append(String.join("；", visible));
                }
                else if (pins != null && !pins.isEmpty())
                {
                    sb.append("群置顶（").append(pins.size()).append("条）：");
                    List<String> pinTexts = pins.stream()
                            .limit(5)
                            .map(p -> describeMessageContent(p.getMsgType(), p.getContent()))
                            .toList();
                    sb.append(String.join("；", pinTexts));
                }
            }
            catch (Exception ignored)
            {
            }
            return sb.toString().trim();
        }
    }
}
