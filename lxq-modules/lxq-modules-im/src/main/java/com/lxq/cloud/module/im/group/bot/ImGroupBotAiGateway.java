package com.lxq.cloud.module.im.group.bot;

import com.lxq.cloud.module.im.attachment.ImAttachmentService;

import java.util.List;
import java.util.Set;

/**
 * 群聊虚拟 AI 机器人的模型调用 SPI（由单体装配层接入平台大模型与多模态视觉模型）。
 *
 * <p>数据权限在 IM 侧通过 {@link GroupScopeTools} 硬编码收敛到（groupId, triggerUserId），
 * 模型侧只能访问当前群内触发用户可见的聊天信息，以及全站公共信息与通用知识，绝不触碰任何他人隐私。</p>
 */
public interface ImGroupBotAiGateway
{
    /**
     * 调用接入的大模型生成群机器人回复。
     *
     * @return 回复文本；返回 null/空白或抛出异常时由 IM 侧执行本地兜底
     */
    String generateReply(BotRequest request, GroupScopeTools tools);

    String passive(String instruction, String context);

    /** 主动发言只候选一次。direct 仅请求转入具备独立授权校验的正式调用。 */
    default ProactiveReply proactive(BotRequest request, String instruction, String groupMemoryPrompt)
    {
        return new ProactiveReply(passive(instruction, groupMemoryPrompt + "\n"
                + request.conversationHistory() + "\n" + request.currentTurn()), false);
    }

    record ProactiveReply(String text, boolean direct) {}

    /** 1v1 全局机器人私聊回复（共享全站公共能力、联网/天气、媒体生成、开游戏房与风格镜像）。 */
    default String generateDirectReply(DirectBotRequest request, DirectScopeTools tools)
    {
        return null;
    }

    /** 基于用户近期发言样本，使用大模型提炼性格特征、说话风格、标签与「以彼之道还施彼身」模仿指令。 */
    default StyleAnalysis analyzeUserStyle(String userName,
                                           String existingPersonality,
                                           String existingStyle,
                                           String existingTags,
                                           List<String> samples)
    {
        return analyzeUserStyle(userName, existingPersonality, existingStyle, existingTags, samples, List.of());
    }

    /** 带全局排除学习规则列表的用户性格与说话风格提炼。 */
    default StyleAnalysis analyzeUserStyle(String userName,
                                           String existingPersonality,
                                           String existingStyle,
                                           String existingTags,
                                           List<String> samples,
                                           List<String> excludedBehaviorRules)
    {
        return null;
    }

    /** 基于近期群聊发言与群公告，增量提炼该群的长期记忆（群定位、群规与注意事项、关键信息）。 */
    default GroupMemoryAnalysis analyzeGroupMemory(String groupName,
                                                   String announcement,
                                                   String existingSummary,
                                                   String existingRules,
                                                   String existingFacts,
                                                   String existingTags,
                                                   List<String> samples)
    {
        return null;
    }

    /**
     * 判断群聊处于「回复后自动监听」窗口内时，新收到的一条消息是否在与机器人继续对话。
     *
     * @return true=仍在与机器人对话（应继续回复），false=群友间无关聊天（静默并扣减计数）
     */
    default boolean judgeFollowupRelevance(String botName,
                                           String groupMemoryPrompt,
                                           String lastBotReply,
                                           List<String> recentLines,
                                           String speakerName,
                                           String currentMessage)
    {
        return false;
    }

    record StyleAnalysis(
            String personalitySummary,
            String speakingStyle,
            String styleTags,
            String mirrorPrompt
    )
    {
    }

    record MemoryEvidence(int sample, String section, String content) {}

    record GroupMemoryAnalysis(
            String groupSummary,
            String groupRules,
            String keyFacts,
            String memoryTags,
            List<MemoryEvidence> evidence
    )
    {
        public GroupMemoryAnalysis(String groupSummary, String groupRules, String keyFacts, String memoryTags)
        {
            this(groupSummary, groupRules, keyFacts, memoryTags, List.of());
        }
    }

    record DirectBotRequest(
            Long conversationId,
            Long botUserId,
            String botName,
            Long triggerUserId,
            String triggerUserName,
            Long triggerMsgId,
            Long quotedMsgId,
            String userPrompt,
            String quotedSummary,
            List<ConversationTurn> conversationHistory,
            String personaAndStylePrompt,
            String replyStyleMode
    )
    {
        public DirectBotRequest(Long conversationId,
                                Long botUserId,
                                String botName,
                                Long triggerUserId,
                                String triggerUserName,
                                Long triggerMsgId,
                                Long quotedMsgId,
                                String userPrompt,
                                String quotedSummary,
                                List<ConversationTurn> conversationHistory,
                                String personaAndStylePrompt)
        {
            this(conversationId, botUserId, botName, triggerUserId, triggerUserName, triggerMsgId,
                    quotedMsgId, userPrompt, quotedSummary, conversationHistory, personaAndStylePrompt, "adaptive");
        }
    }

    interface DirectScopeTools
    {
        BotAttachments attachment(long messageId);

        Clip clip(long messageId);

        String messagesBefore(long before, int limit);

        String searchMessages(String keyword, String category, int limit);

        String getRecentMessages(int limit);

        void sendDirectMedia(String content, int msgType, String clientMsgId);
    }

    record BotImage(String mimeType, byte[] bytes, String sourceHint)
    {
    }

    record Clip(String mimeType, byte[] bytes, String name) {}

    /** 仅当前轮使用，不写回群历史，也不把磁盘路径交给模型。 */
    record BotAttachments(List<BotImage> images, ImAttachmentService.Download document, String notice)
    {
        public static final BotAttachments NONE = new BotAttachments(List.of(), null, "");

        public static BotAttachments unavailable(String notice)
        {
            return new BotAttachments(List.of(), null, notice);
        }
    }

    /**
     * 群聊上下文中的一条历史消息轮次，用于构建真实的多轮上下文记忆。
     */
    record ConversationTurn(
            boolean fromBot,
            String speakerName,
            String timeLabel,
            String content,
            Long messageId,
            Long senderId,
            Integer senderRole,
            Set<Long> mentioned,
            Long replyToMessageId,
            Long replyToUserId,
            String relation,
            Long secondsAgo
    )
    {
        public ConversationTurn(boolean fromBot, String speakerName, String timeLabel, String content)
        {
            this(fromBot, speakerName, timeLabel, content, null, null, null, Set.of(), null, null, null, null);
        }
    }

    record BotRequest(
            Long groupId,
            String groupName,
            String botName,
            Long triggerUserId,
            String triggerUserName,
            String userPrompt,
            String quotedSummary,
            List<ConversationTurn> conversationHistory,
            ImGroupBotCapability.BotActionContext actionContext,
            List<ImGroupBotCapability> capabilities,
            ConversationTurn currentTurn,
            boolean bareMention,
            String triggerType
    )
    {
        public BotRequest(Long groupId, String groupName, String botName, Long triggerUserId, String triggerUserName,
                          String userPrompt, String quotedSummary, List<ConversationTurn> conversationHistory,
                          ImGroupBotCapability.BotActionContext actionContext, List<ImGroupBotCapability> capabilities)
        {
            this(groupId, groupName, botName, triggerUserId, triggerUserName, userPrompt, quotedSummary,
                    conversationHistory, actionContext, capabilities, null, false, "mention");
        }
    }

    /**
     * 严格绑定单个群与单个触发用户可见边界的只读工具集。
     */
    interface GroupScopeTools
    {
        /** 只接收已验证的消息 ID。外部工具不能指定文件路径、群或操作人。 */
        BotAttachments attachment(long messageId);
        Clip clip(long messageId);
        Set<Long> mentioned();
        /** 用经过校验的提及区间遮掉昵称，避免把昵称里的“10分钟”等当成管理指令参数。 */
        default String textWithoutMentions() { return null; }
        boolean active(long memberId);
        /** 当前请求正文中是否出现了该活跃成员的唯一可匹配称呼（备注、昵称、群昵称或账号）。 */
        default boolean namedInRequest(long memberId) { return false; }
        default Long uniqueAlias(String alias) { return null; }
        boolean shared();
        void checkCaller();
        boolean originalRequestVisible(long messageId);
        String members();
        String messagesBefore(long before, int limit);
        String preferences();
        Long previous(String kind);
        void remember(String kind,long id);

        /** 在本群当前用户可见范围内按关键词/分类检索聊天记录 */
        String searchGroupMessages(String keyword, String category, int limit);

        /** 获取本群当前用户可见的最近若干条聊天记录 */
        String getRecentGroupMessages(int limit);

        /** 获取本群基础概览（群名、群公告、在群成员名单、置顶消息摘要） */
        String getGroupOverview();

        /** 全局机器人核心人设与当前提问者的「以彼之道还施彼身」风格镜像提示（空串表示使用默认风格）。 */
        default String personaAndStylePrompt()
        {
            return "";
        }

        /** 当前群聊的长期记忆提示（群定位、群规注意事项与关键信息，严格按群隔离）。 */
        default String groupMemoryPrompt()
        {
            return "";
        }

        /** 回复详略策略（adaptive / concise / detailed）。 */
        default String replyStyleMode()
        {
            return "adaptive";
        }

        /** 联邦共享群可见历史水位（普通群返回 null），供结构化卡片透传校验。 */
        default Long sharedHistoryFloor()
        {
            return null;
        }
    }
}
