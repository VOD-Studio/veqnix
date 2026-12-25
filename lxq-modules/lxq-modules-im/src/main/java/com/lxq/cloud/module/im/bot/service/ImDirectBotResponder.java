package com.lxq.cloud.module.im.bot.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.im.attachment.ImGroupBotAttachmentReader;
import com.lxq.cloud.module.im.dto.ReadMessagesRequest;
import com.lxq.cloud.module.im.event.ImMessageCreatedEvent;
import com.lxq.cloud.module.im.group.bot.ImGroupBotAiGateway;
import com.lxq.cloud.module.im.mapper.ImUserMapper;
import com.lxq.cloud.module.im.service.ImMessageContentValidator;
import com.lxq.cloud.module.im.service.ImMessageService;
import com.lxq.cloud.module.im.vo.ImMessageVO;
import com.lxq.cloud.module.im.vo.ImPageResult;
import com.lxq.cloud.module.im.vo.ImUserVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ForkJoinPool;

/**
 * 全局机器人 1v1 私聊自动响应器：
 * 1. 当任意用户向全局机器人发送私聊消息（文字/引用/图片/语音/视频/文件）时自动响应；
 * 2. 同步采集发言样本，学习并更新对方性格与说话风格，以「以彼之道，还施彼身」风格回复；
 * 3. 复用全站公共资料工具、联网搜索、天气、媒体生成、开游戏房及私聊附件解析能力。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ImDirectBotResponder
{
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("MM-dd HH:mm");
    private static final int CONTEXT_WINDOW_SIZE = 24;
    private static final int MAX_REPLY_CHARS = 2200;

    private final ConcurrentHashMap<Long, CompletableFuture<Void>> pending = new ConcurrentHashMap<>();
    private final ImGlobalBotService globalBotService;
    private final ImGlobalBotMemoryService memoryService;
    private final ImMessageService messageService;
    private final ImUserMapper userMapper;
    private final ImGroupBotAttachmentReader attachmentReader;
    private final ObjectMapper objectMapper;

    @Autowired(required = false)
    private ImGroupBotAiGateway aiGateway;

    @Autowired(required = false)
    @Qualifier("aiChatExecutor")
    private Executor aiChatExecutor;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onDirectMessageCreated(ImMessageCreatedEvent event)
    {
        if (event == null || event.message() == null)
        {
            return;
        }
        ImMessageVO msg = event.message();
        Long botUid = globalBotService.getBotUserId();
        if (botUid == null || msg.getMsgId() == null || msg.getConversationId() == null
                || msg.getSenderId() == null || msg.getReceiverId() == null)
        {
            return;
        }
        // 只响应发给全局机器人的非机器人消息；严防自我触发循环
        if (!botUid.equals(msg.getReceiverId()) || botUid.equals(msg.getSenderId()) || msg.getSenderId() <= 0)
        {
            return;
        }
        // 忽略撤回/系统类型
        int msgType = msg.getMsgType() == null ? ImMessageContentValidator.TEXT_MESSAGE_TYPE : msg.getMsgType();
        if (msgType == ImMessageContentValidator.REVOKED_MESSAGE_TYPE
                || msgType == ImMessageContentValidator.GAME_INVITE_MESSAGE_TYPE
                || msgType == ImMessageContentValidator.PAT_MESSAGE_TYPE)
        {
            return;
        }
        if (!globalBotService.isPrivateChatEnabled())
        {
            return;
        }

        Long senderId = msg.getSenderId();
        Executor executor = aiChatExecutor == null ? ForkJoinPool.commonPool() : aiChatExecutor;
        var task = pending.compute(senderId, (k, previous) -> {
            CompletableFuture<Void> ready = previous == null ? CompletableFuture.completedFuture(null)
                    : previous.handle((r, e) -> null);
            return ready.thenRunAsync(() -> handleDirectInvocation(msg, botUid), executor);
        });
        task.whenComplete((ignored, error) -> pending.remove(senderId, task));
    }

    void handleDirectInvocation(ImMessageVO triggerMsg, Long botUid)
    {
        Long triggerUserId = triggerMsg.getSenderId();
        Long conversationId = triggerMsg.getConversationId();
        Long triggerMsgId = triggerMsg.getMsgId();
        try
        {
            if (!globalBotService.isPrivateChatEnabled())
            {
                return;
            }
            // 先标记已读，让用户立刻看到机器人已读状态
            try
            {
                ReadMessagesRequest readReq = new ReadMessagesRequest();
                readReq.setConversationId(conversationId);
                messageService.markRead(botUid, readReq);
            }
            catch (Exception ignored)
            {
            }

            String botName = globalBotService.getBotName();
            String userName = resolveUserDisplayName(triggerUserId);
            ParsedDirect parsed = parseTriggerMessage(triggerMsg, triggerUserId, conversationId);

            // 采集发言样本用于性格与说话风格学习
            if (!parsed.rawTextForMemory().isBlank())
            {
                memoryService.recordUserUtterance(triggerUserId, parsed.rawTextForMemory());
            }

            List<ImMessageVO> recent = fetchRecentVisible(triggerUserId, conversationId, CONTEXT_WINDOW_SIZE, triggerMsgId);
            List<ImGroupBotAiGateway.ConversationTurn> turns = buildTurns(recent, botUid, botName, userName);
            String personaAndStyle = memoryService.buildPersonaAndStylePrompt(triggerUserId, userName);

            ImGroupBotAiGateway.DirectBotRequest aiReq = new ImGroupBotAiGateway.DirectBotRequest(
                    conversationId,
                    botUid,
                    botName,
                    triggerUserId,
                    userName,
                    triggerMsgId,
                    parsed.quotedMsgId(),
                    parsed.prompt(),
                    parsed.quotedSummary(),
                    turns,
                    personaAndStyle
            );

            var scope = new DirectScopeToolsImpl(botUid, triggerUserId, conversationId, triggerMsgId, botName, userName);
            String reply = null;
            if (aiGateway != null)
            {
                try
                {
                    reply = aiGateway.generateDirectReply(aiReq, scope);
                }
                catch (Exception ex)
                {
                    log.warn("全局机器人私聊模型调用异常 userId={} msgId={} err={}",
                            triggerUserId, triggerMsgId, ex.getClass().getSimpleName());
                }
            }
            if (reply == null || reply.isBlank())
            {
                reply = "刚信号飘了一下没接住，你再发一次试试～";
            }
            String finalReply = sanitizeReply(reply);
            messageService.sendSystemMessage(botUid, triggerUserId,
                    ImMessageContentValidator.TEXT_MESSAGE_TYPE,
                    finalReply, "gbot-dm-" + triggerMsgId);
        }
        catch (Exception ex)
        {
            log.warn("全局机器人私聊响应异常 userId={} msgId={}", triggerUserId, triggerMsgId, ex);
        }
    }

    private String resolveUserDisplayName(Long userId)
    {
        try
        {
            ImUserVO u = userMapper.selectAvailableUserById(userId);
            if (u != null)
            {
                if (u.getNickName() != null && !u.getNickName().isBlank()) return u.getNickName().trim();
                if (u.getUserName() != null && !u.getUserName().isBlank()) return u.getUserName().trim();
            }
        }
        catch (Exception ignored)
        {
        }
        return "好友";
    }

    private ParsedDirect parseTriggerMessage(ImMessageVO msg, Long userId, Long conversationId)
    {
        String raw = Objects.toString(msg.getContent(), "");
        int msgType = msg.getMsgType() == null ? ImMessageContentValidator.TEXT_MESSAGE_TYPE : msg.getMsgType();
        String prompt = raw.trim();
        String memoryText = "";
        String quotedSummary = "";
        Long quotedMsgId = null;

        if (msgType == ImMessageContentValidator.TEXT_MESSAGE_TYPE)
        {
            memoryText = prompt;
        }
        else if (msgType == ImMessageContentValidator.QUOTED_MESSAGE_TYPE)
        {
            try
            {
                JsonNode node = objectMapper.readTree(raw);
                prompt = node.path("text").asText("").trim();
                memoryText = prompt;
                long qid = node.path("quoteId").asLong(0L);
                if (qid > 0 && qid < msg.getMsgId())
                {
                    ImMessageVO quoted = messageService.findVisibleMessage(userId, conversationId, qid);
                    if (quoted != null)
                    {
                        quotedMsgId = quoted.getMsgId();
                        quotedSummary = "[消息#" + quoted.getMsgId() + "] " + describeMessage(quoted.getMsgType(), quoted.getContent());
                    }
                    else
                    {
                        quotedSummary = "[引用消息已撤回或不可见]";
                    }
                }
            }
            catch (Exception ignored)
            {
            }
        }
        else if (msgType == ImMessageContentValidator.IMAGE_MESSAGE_TYPE)
        {
            prompt = "帮我看看这张图（消息#" + msg.getMsgId() + "）";
        }
        else if (msgType == ImMessageContentValidator.VOICE_MESSAGE_TYPE)
        {
            prompt = "帮我听一下这条语音并回复我（消息#" + msg.getMsgId() + "）";
        }
        else if (msgType == ImMessageContentValidator.VIDEO_MESSAGE_TYPE)
        {
            prompt = "帮我看看这段视频（消息#" + msg.getMsgId() + "）";
        }
        else if (msgType == ImMessageContentValidator.FILE_MESSAGE_TYPE)
        {
            prompt = "帮我看看这个文件（消息#" + msg.getMsgId() + "）";
        }

        if (prompt.isBlank())
        {
            prompt = quotedSummary.isBlank() ? "在吗？" : "帮我看看引用的这条消息";
        }
        return new ParsedDirect(prompt, memoryText, quotedSummary, quotedMsgId);
    }

    private List<ImMessageVO> fetchRecentVisible(Long userId, Long conversationId, int limit, Long excludeMsgId)
    {
        return messageService.historyWindow(userId, conversationId, limit, "before", excludeMsgId).records().stream()
                .filter(m -> !Objects.equals(m.getMsgType(), ImMessageContentValidator.REVOKED_MESSAGE_TYPE))
                .toList();
    }

    private List<ImGroupBotAiGateway.ConversationTurn> buildTurns(List<ImMessageVO> list, Long botUid,
                                                                 String botName, String userName)
    {
        if (list == null || list.isEmpty()) return List.of();
        List<ImGroupBotAiGateway.ConversationTurn> turns = new ArrayList<>(list.size());
        for (ImMessageVO m : list)
        {
            boolean fromBot = botUid.equals(m.getSenderId());
            String time = m.getSendTime() == null ? "" : TIME_FMT.format(m.getSendTime());
            String body = "[消息#" + m.getMsgId() + "] " + describeMessage(m.getMsgType(), m.getContent());
            turns.add(new ImGroupBotAiGateway.ConversationTurn(fromBot, fromBot ? botName : userName, time, body));
        }
        return turns;
    }

    private String formatMessages(List<ImMessageVO> list, Long botUid, String botName, String userName)
    {
        if (list == null || list.isEmpty()) return "（暂无可见历史消息）";
        StringBuilder sb = new StringBuilder();
        for (ImMessageVO m : list)
        {
            String time = m.getSendTime() == null ? "" : TIME_FMT.format(m.getSendTime());
            String who = botUid.equals(m.getSenderId()) ? botName : userName;
            sb.append('[').append(time).append("] ").append(who).append("：[消息#").append(m.getMsgId()).append("] ")
                    .append(describeMessage(m.getMsgType(), m.getContent())).append('\n');
        }
        return sb.toString().trim();
    }

    private String describeMessage(Integer msgType, String content)
    {
        int type = msgType == null ? 1 : msgType;
        String raw = Objects.toString(content, "").trim();
        return switch (type)
        {
            case ImMessageContentValidator.IMAGE_MESSAGE_TYPE -> "[发了一张图片]";
            case ImMessageContentValidator.VIDEO_MESSAGE_TYPE -> "[发了一段视频]";
            case ImMessageContentValidator.VOICE_MESSAGE_TYPE -> "[发了一条语音]";
            case ImMessageContentValidator.FILE_MESSAGE_TYPE ->
            {
                try
                {
                    yield "[发了文件：" + objectMapper.readTree(raw).path("name").asText("附件") + "]";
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
            default -> raw.length() > 360 ? raw.substring(0, 360) + "…" : raw;
        };
    }

    private static String sanitizeReply(String raw)
    {
        String text = Objects.toString(raw, "").trim()
                .replaceAll("\\[消息#[0-9]+] ?", "")
                .replaceAll("\\*\\*([^*\\n]{1,120})\\*\\*", "$1")
                .replaceAll("(?m)^#{1,4}\\s+", "");
        if (text.length() > MAX_REPLY_CHARS)
        {
            text = text.substring(0, MAX_REPLY_CHARS - 1) + "…";
        }
        return text;
    }

    private record ParsedDirect(String prompt, String rawTextForMemory, String quotedSummary, Long quotedMsgId) {}

    private final class DirectScopeToolsImpl implements ImGroupBotAiGateway.DirectScopeTools
    {
        private final Long botUid;
        private final Long userId;
        private final Long conversationId;
        private final Long triggerMsgId;
        private final String botName;
        private final String userName;

        private DirectScopeToolsImpl(Long botUid, Long userId, Long conversationId, Long triggerMsgId,
                                     String botName, String userName)
        {
            this.botUid = botUid;
            this.userId = userId;
            this.conversationId = conversationId;
            this.triggerMsgId = triggerMsgId;
            this.botName = botName;
            this.userName = userName;
        }

        private ImMessageVO findMessage(long messageId)
        {
            if (messageId <= 0 || messageId > triggerMsgId) return null;
            return messageService.findVisibleMessage(userId, conversationId, messageId);
        }

        @Override
        public ImGroupBotAiGateway.BotAttachments attachment(long messageId)
        {
            ImMessageVO msg = findMessage(messageId);
            if (msg == null) return ImGroupBotAiGateway.BotAttachments.unavailable("消息已撤回或不可见");
            return attachmentReader.readDirect(userId, msg);
        }

        @Override
        public ImGroupBotAiGateway.Clip clip(long messageId)
        {
            ImMessageVO msg = findMessage(messageId);
            return msg == null ? null : attachmentReader.clipDirect(msg);
        }

        @Override
        public String messagesBefore(long before, int limit)
        {
            int safeLimit = Math.min(30, Math.max(1, limit));
            long anchor = before <= 0 ? triggerMsgId : Math.min(before, triggerMsgId);
            var list = messageService.historyWindow(userId, conversationId, safeLimit, "before", anchor).records().stream()
                    .filter(m -> !Objects.equals(m.getMsgType(), ImMessageContentValidator.REVOKED_MESSAGE_TYPE))
                    .toList();
            return formatMessages(list, botUid, botName, userName);
        }

        @Override
        public String searchMessages(String keyword, String category, int limit)
        {
            int safeLimit = Math.min(20, Math.max(1, limit));
            String safeCat = category == null || category.isBlank() ? "all" : category.trim().toLowerCase(Locale.ROOT);
            ImPageResult<ImMessageVO> page = messageService.search(userId, conversationId, keyword, safeCat, 1, safeLimit + 2);
            List<ImMessageVO> list = page == null || page.getRecords() == null ? List.of()
                    : page.getRecords().stream()
                    .filter(m -> m.getMsgId() != null && m.getMsgId() < triggerMsgId)
                    .limit(safeLimit)
                    .toList();
            return formatMessages(list, botUid, botName, userName);
        }

        @Override
        public String getRecentMessages(int limit)
        {
            int safeLimit = Math.min(30, Math.max(1, limit));
            return formatMessages(fetchRecentVisible(userId, conversationId, safeLimit, triggerMsgId), botUid, botName, userName);
        }

        @Override
        public void sendDirectMedia(String content, int msgType, String clientMsgId)
        {
            messageService.sendSystemMessage(botUid, userId, msgType, content, clientMsgId);
        }
    }
}
