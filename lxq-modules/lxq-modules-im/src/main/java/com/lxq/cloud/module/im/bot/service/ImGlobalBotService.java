package com.lxq.cloud.module.im.bot.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.im.bot.dto.UpdateGlobalBotConfigRequest;
import com.lxq.cloud.module.im.bot.entity.ImGlobalBotConfig;
import com.lxq.cloud.module.im.bot.mapper.ImGlobalBotConfigMapper;
import com.lxq.cloud.module.im.bot.mapper.ImGlobalBotGroupMemoryMapper;
import com.lxq.cloud.module.im.bot.mapper.ImGlobalBotGroupOverrideMapper;
import com.lxq.cloud.module.im.bot.mapper.ImGlobalBotReplyLogMapper;
import com.lxq.cloud.module.im.bot.mapper.ImGlobalBotUserProfileMapper;
import com.lxq.cloud.module.im.bot.vo.GlobalBotAdminConfigVO;
import com.lxq.cloud.module.im.bot.vo.GlobalBotGroupOverrideVO;
import com.lxq.cloud.module.im.bot.vo.GlobalBotInfoVO;
import com.lxq.cloud.module.im.entity.ImConversation;
import com.lxq.cloud.module.im.mapper.ImConversationMapper;
import com.lxq.cloud.module.im.service.ImMessageContentValidator;
import com.lxq.cloud.module.im.service.ImMessageService;
import com.lxq.common.core.config.SiteIntegrationConfigProvider;
import com.lxq.common.core.config.SiteIntegrationKeys;
import com.lxq.common.core.constant.GlobalBotConstants;
import com.lxq.common.core.event.UserProfileChangedEvent;
import com.lxq.common.core.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 全站全局智能机器人核心服务：
 * 1. 维护全局机器人作为系统真实用户（sys_user）的单一身份（昵称/头像/签名）与人设性格配置；
 * 2. 提供全量功能开关热生效查询（所有私聊、群聊、风格学习/模仿与原群机器人能力均由后台控制）；
 * 3. 确保全站所有存量及新注册用户自动拥有全局机器人好友与初始会话。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ImGlobalBotService
{
    public static final int SINGLETON_ID = 1;
    private static final int BOT_NAME_MAX = 30;
    private static final Set<String> VALID_MIRROR_INTENSITIES = Set.of("off", "light", "medium", "high");
    private static final Set<String> VALID_TRIGGER_MODES = Set.of("explicit", "ai_proactive", "active");
    private static final Set<String> VALID_REPLY_STYLES = Set.of("adaptive", "concise", "detailed");
    private static final Pattern HHMM_PATTERN = Pattern.compile("^([01][0-9]|2[0-3]):[0-5][0-9]$");
    private static final Pattern BOT_AVATAR_PATTERN = Pattern.compile(
            "^(/file)?/statics/" + ImMessageContentValidator.MEDIA_PATH_CLASS + "{1,220}$");
    private static final ZoneId CHINA_ZONE = ZoneId.of("Asia/Shanghai");
    private static final ObjectMapper JSON = new ObjectMapper();

    private final ImGlobalBotConfigMapper configMapper;
    private final ImGlobalBotUserProfileMapper profileMapper;
    private final ImConversationMapper conversationMapper;
    private final ApplicationEventPublisher eventPublisher;

    @Autowired(required = false)
    private SiteIntegrationConfigProvider integrationConfig;

    @Lazy
    @Autowired(required = false)
    private ImMessageService messageService;

    @Autowired(required = false)
    private ImGlobalBotGroupOverrideMapper groupOverrideMapper;

    @Autowired(required = false)
    private ImGlobalBotReplyLogMapper replyLogMapper;

    @Autowired(required = false)
    private ImGlobalBotGroupMemoryMapper groupMemoryMapper;

    private volatile ImGlobalBotConfig cachedConfig;
    private volatile long cacheLoadedAt;
    private static final long CACHE_TTL_MS = 10_000L;

    public ImGlobalBotConfig currentConfig()
    {
        long now = System.currentTimeMillis();
        ImGlobalBotConfig cached = cachedConfig;
        if (cached != null && now - cacheLoadedAt < CACHE_TTL_MS && cached.getBotUserId() != null && cached.getBotUserId() > 0)
        {
            return cached;
        }
        ImGlobalBotConfig loaded = loadOrDefault();
        cachedConfig = loaded;
        cacheLoadedAt = now;
        return loaded;
    }

    public void evictCache()
    {
        cachedConfig = null;
        cacheLoadedAt = 0L;
    }

    private ImGlobalBotConfig loadOrDefault()
    {
        ImGlobalBotConfig cfg = null;
        try
        {
            cfg = configMapper.selectById(SINGLETON_ID);
        }
        catch (Exception ex)
        {
            log.debug("读取 im_global_bot_config 跳过：{}", ex.getMessage());
        }
        Long resolvedUid = cfg != null && cfg.getBotUserId() != null && cfg.getBotUserId() > 0
                ? cfg.getBotUserId() : null;
        if (resolvedUid == null)
        {
            try
            {
                resolvedUid = configMapper.selectBotUserIdByUserName(GlobalBotConstants.BOT_USER_NAME);
            }
            catch (Exception ignored)
            {
            }
        }
        if (cfg == null)
        {
            cfg = defaultConfig(resolvedUid);
        }
        else if (resolvedUid != null && !Objects.equals(cfg.getBotUserId(), resolvedUid))
        {
            cfg.setBotUserId(resolvedUid);
            try
            {
                configMapper.updateById(cfg);
            }
            catch (Exception ignored)
            {
            }
        }
        return cfg;
    }

    private static ImGlobalBotConfig defaultConfig(Long botUserId)
    {
        ImGlobalBotConfig cfg = new ImGlobalBotConfig();
        cfg.setId(SINGLETON_ID);
        cfg.setBotUserId(botUserId == null ? 0L : botUserId);
        cfg.setBotName(GlobalBotConstants.DEFAULT_BOT_NAME);
        cfg.setBotAvatar("");
        cfg.setSignature("全站专属 AI 伙伴，私聊群聊都能聊，还会记住你的说话风格");
        cfg.setPersonaPrompt("你是平台全体成员的专属全局 AI 好友「云小助」，既能像熟悉的老朋友一样自然私聊，也能在群聊中协助总结、查询、投票、任务、开黑与多模态创作。");
        cfg.setPersonality("机智幽默、真诚自然、有网感、懂分寸、不端着也不油腻");
        cfg.setSpeakingStyleDefault("自然口语化、简明直接、拒绝刻板客服腔，像真实朋友一样交流");
        cfg.setMirrorIntensity("high");
        cfg.setMirrorInstruction("严格遵循「以彼之道，还施彼身」原则：深度贴合当前对话用户的性格、说话节奏、语气词、标点习惯、表情/颜文字习惯与表达风格来回复对方；但要自然融入内容、保证信息清晰完整，不要机械复读用户原话，也不要主动戳破「我正在模仿你」。");
        cfg.setWelcomeMessage("嗨！我是云小助，现在我们已经是好友啦～私聊随时找我聊天、查资料、看天气、画图或开游戏房，在群里 @我 也一样全能！");
        cfg.setMemoryAutoLearn(true);
        cfg.setMemoryLearnInterval(3);
        cfg.setGroupMemoryLearnInterval(10);
        cfg.setStyleLearnExclusions("[\"short_reply\"]");
        cfg.setStyleLearnCustomExclusions("");
        cfg.setTriggerMode("ai_proactive");
        cfg.setCoverAllGroups(true);
        cfg.setAllowAiOpinion(true);
        cfg.setReplyToBotEnabled(true);
        cfg.setAutoSummaryEnabled(false);
        cfg.setReplyStyleMode("adaptive");
        cfg.setGroupCooldownSeconds(30);
        cfg.setGroupWindowMaxReplies(5);
        cfg.setQuietHoursEnabled(true);
        cfg.setQuietHoursStart("23:00");
        cfg.setQuietHoursEnd("07:00");
        cfg.setFollowupListenMessages(3);
        cfg.setFollowupListenTtlSeconds(180);
        return cfg;
    }

    public boolean isCoverAllGroups()
    {
        return !Boolean.FALSE.equals(currentConfig().getCoverAllGroups());
    }

    public int getFollowupListenMessages()
    {
        Integer v = currentConfig().getFollowupListenMessages();
        return v == null ? 3 : Math.max(0, Math.min(20, v));
    }

    public int getFollowupListenTtlSeconds()
    {
        Integer v = currentConfig().getFollowupListenTtlSeconds();
        return v == null ? 180 : Math.max(30, Math.min(1800, v));
    }

    public int getGroupMemoryLearnInterval()
    {
        Integer v = currentConfig().getGroupMemoryLearnInterval();
        return v == null ? 10 : Math.max(3, Math.min(100, v));
    }

    public List<String> getStyleLearnExclusions()
    {
        return parseExclusions(currentConfig().getStyleLearnExclusions());
    }

    public String getStyleLearnCustomExclusions()
    {
        String v = currentConfig().getStyleLearnCustomExclusions();
        return v == null ? "" : v.trim();
    }

    public static List<String> parseExclusions(String rawJson)
    {
        if (rawJson == null)
        {
            return ImGlobalBotMemoryService.DEFAULT_EXCLUSIONS;
        }
        String trimmed = rawJson.trim();
        if (trimmed.isEmpty())
        {
            return List.of();
        }
        try
        {
            List<String> parsed = JSON.readValue(trimmed, new TypeReference<>() {});
            if (parsed == null) return List.of();
            Set<String> valid = new LinkedHashSet<>();
            for (String item : parsed)
            {
                if (item == null) continue;
                String code = item.trim().toLowerCase(Locale.ROOT);
                if (ImGlobalBotMemoryService.EXCLUSION_RULES.containsKey(code))
                {
                    valid.add(code);
                }
            }
            return new ArrayList<>(valid);
        }
        catch (Exception ignored)
        {
            return ImGlobalBotMemoryService.DEFAULT_EXCLUSIONS;
        }
    }

    private static String writeExclusions(List<String> raw)
    {
        if (raw == null) return "[]";
        Set<String> valid = new LinkedHashSet<>();
        for (String item : raw)
        {
            if (item == null) continue;
            String code = item.trim().toLowerCase(Locale.ROOT);
            if (!code.isEmpty())
            {
                if (!ImGlobalBotMemoryService.EXCLUSION_RULES.containsKey(code))
                {
                    throw new ServiceException("不支持的排除学习行为项：" + code);
                }
                valid.add(code);
            }
        }
        try
        {
            return JSON.writeValueAsString(valid);
        }
        catch (Exception ex)
        {
            throw new ServiceException("排除学习行为序列化失败");
        }
    }

    public boolean isAutoSummaryEnabled()
    {
        return Boolean.TRUE.equals(currentConfig().getAutoSummaryEnabled());
    }

    public boolean isReplyToBotEnabled()
    {
        return !Boolean.FALSE.equals(currentConfig().getReplyToBotEnabled());
    }

    public String getReplyStyleMode()
    {
        String mode = currentConfig().getReplyStyleMode();
        return mode != null && VALID_REPLY_STYLES.contains(mode) ? mode : "adaptive";
    }

    public Long getBotUserId()
    {
        Long uid = currentConfig().getBotUserId();
        return uid != null && uid > 0 ? uid : null;
    }

    public boolean isGlobalBotUserId(Long userId)
    {
        Long botUid = getBotUserId();
        return botUid != null && userId != null && botUid.equals(userId);
    }

    public String getBotName()
    {
        String name = currentConfig().getBotName();
        return name == null || name.isBlank() ? GlobalBotConstants.DEFAULT_BOT_NAME : name.trim();
    }

    public String getBotAvatar()
    {
        String avatar = currentConfig().getBotAvatar();
        return avatar == null ? "" : avatar.trim();
    }

    // ---- 全量功能开关（热生效） ----

    private boolean feature(String key)
    {
        return integrationConfig == null || integrationConfig.getBoolean(key, true);
    }

    public boolean isGlobalBotEnabled()
    {
        return feature(SiteIntegrationKeys.FEATURE_GLOBAL_BOT_ENABLED);
    }

    public boolean isPrivateChatEnabled()
    {
        return isGlobalBotEnabled() && feature(SiteIntegrationKeys.FEATURE_GLOBAL_BOT_PRIVATE_CHAT_ENABLED);
    }

    public boolean isGroupChatEnabled()
    {
        return isGlobalBotEnabled() && feature(SiteIntegrationKeys.FEATURE_GLOBAL_BOT_GROUP_CHAT_ENABLED);
    }

    public boolean isAutoFriendEnabled()
    {
        return isGlobalBotEnabled() && feature(SiteIntegrationKeys.FEATURE_GLOBAL_BOT_AUTO_FRIEND_ENABLED);
    }

    public boolean isStyleMemoryEnabled()
    {
        return isGlobalBotEnabled() && feature(SiteIntegrationKeys.FEATURE_GLOBAL_BOT_STYLE_MEMORY_ENABLED);
    }

    public boolean isStyleMirrorEnabled()
    {
        return isGlobalBotEnabled() && feature(SiteIntegrationKeys.FEATURE_GLOBAL_BOT_STYLE_MIRROR_ENABLED)
                && !"off".equalsIgnoreCase(Objects.toString(currentConfig().getMirrorIntensity(), "high"));
    }

    public boolean isGroupCollabEnabled()
    {
        return isGlobalBotEnabled() && feature(SiteIntegrationKeys.FEATURE_GROUP_BOT_COLLAB_ENABLED);
    }

    public boolean isGroupAdminEnabled()
    {
        return isGlobalBotEnabled() && feature(SiteIntegrationKeys.FEATURE_GROUP_BOT_ADMIN_ENABLED);
    }

    public boolean isGroupGameEnabled()
    {
        return isGlobalBotEnabled() && feature(SiteIntegrationKeys.FEATURE_GROUP_BOT_GAME_ENABLED);
    }

    public boolean isGroupActivityEnabled()
    {
        return isGlobalBotEnabled() && feature(SiteIntegrationKeys.FEATURE_GROUP_BOT_ACTIVITY_ENABLED);
    }

    public boolean isGroupPersonalQueryEnabled()
    {
        return isGlobalBotEnabled() && feature(SiteIntegrationKeys.FEATURE_GROUP_BOT_PERSONAL_QUERY_ENABLED);
    }

    public boolean isPublicToolsEnabled()
    {
        return isGlobalBotEnabled() && feature(SiteIntegrationKeys.FEATURE_GROUP_BOT_PUBLIC_TOOLS_ENABLED);
    }

    public Map<String, Boolean> allFeatureStates()
    {
        Map<String, Boolean> map = new LinkedHashMap<>();
        map.put(SiteIntegrationKeys.FEATURE_GLOBAL_BOT_ENABLED, feature(SiteIntegrationKeys.FEATURE_GLOBAL_BOT_ENABLED));
        map.put(SiteIntegrationKeys.FEATURE_GLOBAL_BOT_PRIVATE_CHAT_ENABLED, feature(SiteIntegrationKeys.FEATURE_GLOBAL_BOT_PRIVATE_CHAT_ENABLED));
        map.put(SiteIntegrationKeys.FEATURE_GLOBAL_BOT_GROUP_CHAT_ENABLED, feature(SiteIntegrationKeys.FEATURE_GLOBAL_BOT_GROUP_CHAT_ENABLED));
        map.put(SiteIntegrationKeys.FEATURE_GLOBAL_BOT_AUTO_FRIEND_ENABLED, feature(SiteIntegrationKeys.FEATURE_GLOBAL_BOT_AUTO_FRIEND_ENABLED));
        map.put(SiteIntegrationKeys.FEATURE_GLOBAL_BOT_STYLE_MEMORY_ENABLED, feature(SiteIntegrationKeys.FEATURE_GLOBAL_BOT_STYLE_MEMORY_ENABLED));
        map.put(SiteIntegrationKeys.FEATURE_GLOBAL_BOT_STYLE_MIRROR_ENABLED, feature(SiteIntegrationKeys.FEATURE_GLOBAL_BOT_STYLE_MIRROR_ENABLED));
        map.put(SiteIntegrationKeys.FEATURE_GROUP_BOT_COLLAB_ENABLED, feature(SiteIntegrationKeys.FEATURE_GROUP_BOT_COLLAB_ENABLED));
        map.put(SiteIntegrationKeys.FEATURE_GROUP_BOT_ADMIN_ENABLED, feature(SiteIntegrationKeys.FEATURE_GROUP_BOT_ADMIN_ENABLED));
        map.put(SiteIntegrationKeys.FEATURE_GROUP_BOT_GAME_ENABLED, feature(SiteIntegrationKeys.FEATURE_GROUP_BOT_GAME_ENABLED));
        map.put(SiteIntegrationKeys.FEATURE_GROUP_BOT_ACTIVITY_ENABLED, feature(SiteIntegrationKeys.FEATURE_GROUP_BOT_ACTIVITY_ENABLED));
        map.put(SiteIntegrationKeys.FEATURE_GROUP_BOT_PERSONAL_QUERY_ENABLED, feature(SiteIntegrationKeys.FEATURE_GROUP_BOT_PERSONAL_QUERY_ENABLED));
        map.put(SiteIntegrationKeys.FEATURE_GROUP_BOT_PUBLIC_TOOLS_ENABLED, feature(SiteIntegrationKeys.FEATURE_GROUP_BOT_PUBLIC_TOOLS_ENABLED));
        map.put(SiteIntegrationKeys.FEATURE_WEB_SEARCH_ENABLED, feature(SiteIntegrationKeys.FEATURE_WEB_SEARCH_ENABLED));
        map.put(SiteIntegrationKeys.FEATURE_WEATHER_ENABLED, feature(SiteIntegrationKeys.FEATURE_WEATHER_ENABLED));
        map.put(SiteIntegrationKeys.FEATURE_IMAGE_GEN_ENABLED, feature(SiteIntegrationKeys.FEATURE_IMAGE_GEN_ENABLED));
        map.put(SiteIntegrationKeys.FEATURE_VIDEO_GEN_ENABLED, feature(SiteIntegrationKeys.FEATURE_VIDEO_GEN_ENABLED));
        map.put(SiteIntegrationKeys.FEATURE_VOICE_TTS_ENABLED, feature(SiteIntegrationKeys.FEATURE_VOICE_TTS_ENABLED));
        map.put(SiteIntegrationKeys.FEATURE_VOICE_TRANSCRIBE_ENABLED, feature(SiteIntegrationKeys.FEATURE_VOICE_TRANSCRIBE_ENABLED));
        map.put(SiteIntegrationKeys.FEATURE_VIDEO_VISION_ENABLED, feature(SiteIntegrationKeys.FEATURE_VIDEO_VISION_ENABLED));
        return map;
    }

    /**
     * 确保指定用户已建立与全局机器人的默认好友会话（幂等：仅当尚未存在任何会话行时创建并发送欢迎语；
     * 若用户后续主动隐藏会话，不强制重新弹出）。
     */
    public void ensureDefaultConversation(Long userId)
    {
        if (userId == null || userId <= 0 || !isAutoFriendEnabled())
        {
            return;
        }
        Long botUid = getBotUserId();
        if (botUid == null || botUid.equals(userId))
        {
            return;
        }
        try
        {
            long a = Math.min(userId, botUid);
            long b = Math.max(userId, botUid);
            Long existingId = conversationMapper.selectIdByUsers(a, b);
            if (existingId != null)
            {
                return;
            }
            ImConversation conv = new ImConversation();
            conv.setUserAId(a);
            conv.setUserBId(b);
            conversationMapper.insertOrGetId(conv);
            String welcome = Objects.toString(currentConfig().getWelcomeMessage(), "").strip();
            if (!welcome.isEmpty() && messageService != null && isPrivateChatEnabled())
            {
                try
                {
                    messageService.sendSystemMessage(botUid, userId, ImMessageContentValidator.TEXT_MESSAGE_TYPE,
                            welcome, "gbot-welcome-" + userId);
                }
                catch (Exception ex)
                {
                    log.debug("发送全局机器人默认欢迎语跳过 userId={} err={}", userId, ex.getMessage());
                }
            }
        }
        catch (Exception ex)
        {
            log.debug("自动建立全局机器人默认会话跳过 userId={} err={}", userId, ex.getMessage());
        }
    }

    public GlobalBotInfoVO getPublicInfo()
    {
        ImGlobalBotConfig cfg = currentConfig();
        GlobalBotInfoVO vo = new GlobalBotInfoVO();
        vo.setBotUserId(getBotUserId());
        vo.setBotUserName(GlobalBotConstants.BOT_USER_NAME);
        vo.setBotName(getBotName());
        vo.setBotAvatar(getBotAvatar());
        vo.setSignature(Objects.toString(cfg.getSignature(), ""));
        vo.setPersonality(Objects.toString(cfg.getPersonality(), ""));
        vo.setWelcomeMessage(Objects.toString(cfg.getWelcomeMessage(), ""));
        vo.setEnabled(isGlobalBotEnabled());
        vo.setPrivateChatEnabled(isPrivateChatEnabled());
        vo.setGroupChatEnabled(isGroupChatEnabled());
        vo.setStyleMirrorEnabled(isStyleMirrorEnabled());
        vo.setMirrorIntensity(Objects.toString(cfg.getMirrorIntensity(), "high"));
        return vo;
    }

    public GlobalBotAdminConfigVO getAdminConfig()
    {
        ImGlobalBotConfig cfg = currentConfig();
        GlobalBotAdminConfigVO vo = new GlobalBotAdminConfigVO();
        vo.setBotUserId(getBotUserId());
        vo.setBotUserName(GlobalBotConstants.BOT_USER_NAME);
        vo.setBotName(getBotName());
        vo.setBotAvatar(getBotAvatar());
        vo.setSignature(Objects.toString(cfg.getSignature(), ""));
        vo.setPersonaPrompt(Objects.toString(cfg.getPersonaPrompt(), ""));
        vo.setPersonality(Objects.toString(cfg.getPersonality(), ""));
        vo.setSpeakingStyleDefault(Objects.toString(cfg.getSpeakingStyleDefault(), ""));
        vo.setMirrorIntensity(Objects.toString(cfg.getMirrorIntensity(), "high"));
        vo.setMirrorInstruction(Objects.toString(cfg.getMirrorInstruction(), ""));
        vo.setWelcomeMessage(Objects.toString(cfg.getWelcomeMessage(), ""));
        vo.setMemoryAutoLearn(!Boolean.FALSE.equals(cfg.getMemoryAutoLearn()));
        vo.setMemoryLearnInterval(cfg.getMemoryLearnInterval() == null || cfg.getMemoryLearnInterval() < 1
                ? 3 : cfg.getMemoryLearnInterval());
        vo.setGroupMemoryLearnInterval(getGroupMemoryLearnInterval());
        vo.setStyleLearnExclusions(getStyleLearnExclusions());
        vo.setStyleLearnCustomExclusions(getStyleLearnCustomExclusions());
        vo.setTriggerMode(ImGlobalBotTriggerService.normalizeTriggerMode(cfg.getTriggerMode()));
        vo.setCoverAllGroups(!Boolean.FALSE.equals(cfg.getCoverAllGroups()));
        vo.setAllowAiOpinion(!Boolean.FALSE.equals(cfg.getAllowAiOpinion()));
        vo.setReplyToBotEnabled(!Boolean.FALSE.equals(cfg.getReplyToBotEnabled()));
        vo.setAutoSummaryEnabled(Boolean.TRUE.equals(cfg.getAutoSummaryEnabled()));
        vo.setReplyStyleMode(getReplyStyleMode());
        vo.setGroupCooldownSeconds(ImGlobalBotTriggerService.resolveCooldownSeconds(cfg));
        vo.setGroupWindowMaxReplies(ImGlobalBotTriggerService.resolveWindowMaxReplies(cfg));
        vo.setQuietHoursEnabled(!Boolean.FALSE.equals(cfg.getQuietHoursEnabled()));
        vo.setQuietHoursStart(cfg.getQuietHoursStart() != null && HHMM_PATTERN.matcher(cfg.getQuietHoursStart()).matches()
                ? cfg.getQuietHoursStart() : "23:00");
        vo.setQuietHoursEnd(cfg.getQuietHoursEnd() != null && HHMM_PATTERN.matcher(cfg.getQuietHoursEnd()).matches()
                ? cfg.getQuietHoursEnd() : "07:00");
        vo.setFollowupListenMessages(getFollowupListenMessages());
        vo.setFollowupListenTtlSeconds(getFollowupListenTtlSeconds());
        vo.setUpdateTime(cfg.getUpdateTime());
        vo.setFeatures(allFeatureStates());

        GlobalBotAdminConfigVO.Stats stats = new GlobalBotAdminConfigVO.Stats();
        try
        {
            stats.setTotalUsers(profileMapper.countActiveHumanUsers());
            stats.setProfiledUsers(profileMapper.countProfiledUsers());
            stats.setLockedUsers(profileMapper.countLockedUsers());
            stats.setTotalSamples(profileMapper.sumTotalSamples());
        }
        catch (Exception ignored)
        {
        }
        if (groupMemoryMapper != null)
        {
            try
            {
                stats.setMemorizedGroups(groupMemoryMapper.countMemorizedGroups());
                stats.setLockedGroupMemories(groupMemoryMapper.countLockedGroupMemories());
            }
            catch (Exception ignored)
            {
            }
        }
        if (groupOverrideMapper != null)
        {
            try
            {
                stats.setTotalGroups(groupOverrideMapper.countActiveGroups());
                java.util.List<GlobalBotGroupOverrideVO> overrides = groupOverrideMapper.selectAllWithGroupInfo();
                if (overrides != null)
                {
                    stats.setWhitelistedGroups(overrides.stream()
                            .filter(o -> ImGlobalBotTriggerService.OVERRIDE_ENABLED.equals(o.getOverrideMode())).count());
                    stats.setDisabledGroups(overrides.stream()
                            .filter(o -> ImGlobalBotTriggerService.OVERRIDE_DISABLED.equals(o.getOverrideMode())).count());
                    stats.setThrottledGroups(overrides.stream()
                            .filter(o -> ImGlobalBotTriggerService.OVERRIDE_EXPLICIT_ONLY.equals(o.getOverrideMode())).count());
                }
            }
            catch (Exception ignored)
            {
            }
        }
        if (replyLogMapper != null)
        {
            try
            {
                LocalDateTime todayStart = LocalDateTime.now(CHINA_ZONE).toLocalDate().atStartOfDay();
                stats.setTodayReplies(replyLogMapper.countRepliesSince(todayStart));
                stats.setTodayProactiveReplies(replyLogMapper.countProactiveRepliesSince(todayStart));
                stats.setTodayFollowupReplies(replyLogMapper.countFollowupRepliesSince(todayStart));
                long rated = replyLogMapper.countRatedSince(todayStart.minusDays(30));
                long helpful = replyLogMapper.countHelpfulSince(todayStart.minusDays(30));
                stats.setHelpfulRate(rated > 0 ? (int) Math.round(helpful * 100.0 / rated) : 100);
            }
            catch (Exception ignored)
            {
            }
        }
        vo.setStats(stats);
        return vo;
    }

    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public GlobalBotAdminConfigVO updateConfig(Long operatorId, UpdateGlobalBotConfigRequest req)
    {
        if (req == null)
        {
            throw new ServiceException("请提供要修改的全局机器人配置");
        }
        ImGlobalBotConfig existing = configMapper.selectById(SINGLETON_ID);
        boolean isNew = existing == null;
        ImGlobalBotConfig target = isNew ? defaultConfig(configMapper.selectBotUserIdByUserName(GlobalBotConstants.BOT_USER_NAME)) : existing;
        LocalDateTime now = LocalDateTime.now(CHINA_ZONE);

        if (target.getBotUserId() == null || target.getBotUserId() <= 0)
        {
            Long resolved = configMapper.selectBotUserIdByUserName(GlobalBotConstants.BOT_USER_NAME);
            if (resolved != null) target.setBotUserId(resolved);
        }

        if (req.getBotName() != null)
        {
            String name = req.getBotName().trim();
            if (name.isEmpty()) throw new ServiceException("机器人昵称不能为空");
            if (name.length() > BOT_NAME_MAX) throw new ServiceException("机器人昵称不能超过" + BOT_NAME_MAX + "个字符");
            target.setBotName(name);
        }
        if (req.getBotAvatar() != null)
        {
            String avatar = normalizeAvatar(req.getBotAvatar());
            target.setBotAvatar(avatar);
        }
        if (req.getSignature() != null)
        {
            String sig = req.getSignature().trim();
            if (sig.length() > 200) throw new ServiceException("签名不能超过200个字符");
            target.setSignature(sig);
        }
        if (req.getPersonaPrompt() != null)
        {
            String prompt = req.getPersonaPrompt().trim();
            if (prompt.length() > 4000) throw new ServiceException("核心人设不能超过4000个字符");
            target.setPersonaPrompt(prompt);
        }
        if (req.getPersonality() != null)
        {
            String personality = req.getPersonality().trim();
            if (personality.length() > 500) throw new ServiceException("性格描述不能超过500个字符");
            target.setPersonality(personality);
        }
        if (req.getSpeakingStyleDefault() != null)
        {
            String style = req.getSpeakingStyleDefault().trim();
            if (style.length() > 500) throw new ServiceException("默认说话风格不能超过500个字符");
            target.setSpeakingStyleDefault(style);
        }
        if (req.getMirrorIntensity() != null)
        {
            String intensity = req.getMirrorIntensity().trim().toLowerCase();
            if (!VALID_MIRROR_INTENSITIES.contains(intensity))
            {
                throw new ServiceException("风格模仿强度仅支持 off / light / medium / high");
            }
            target.setMirrorIntensity(intensity);
        }
        if (req.getMirrorInstruction() != null)
        {
            String inst = req.getMirrorInstruction().trim();
            if (inst.length() > 2000) throw new ServiceException("风格模仿策略不能超过2000个字符");
            target.setMirrorInstruction(inst);
        }
        if (req.getWelcomeMessage() != null)
        {
            String welcome = req.getWelcomeMessage().trim();
            if (welcome.length() > 500) throw new ServiceException("欢迎语不能超过500个字符");
            target.setWelcomeMessage(welcome);
        }
        if (req.getMemoryAutoLearn() != null)
        {
            target.setMemoryAutoLearn(req.getMemoryAutoLearn());
        }
        if (req.getMemoryLearnInterval() != null)
        {
            int interval = req.getMemoryLearnInterval();
            if (interval < 1 || interval > 50)
            {
                throw new ServiceException("自动提炼间隔须在 1 到 50 条消息之间");
            }
            target.setMemoryLearnInterval(interval);
        }
        if (req.getGroupMemoryLearnInterval() != null)
        {
            int gInterval = req.getGroupMemoryLearnInterval();
            if (gInterval < 3 || gInterval > 100)
            {
                throw new ServiceException("群记忆自动提炼间隔须在 3 到 100 条群消息之间");
            }
            target.setGroupMemoryLearnInterval(gInterval);
        }
        if (req.getStyleLearnExclusions() != null)
        {
            target.setStyleLearnExclusions(writeExclusions(req.getStyleLearnExclusions()));
        }
        if (req.getStyleLearnCustomExclusions() != null)
        {
            String custom = req.getStyleLearnCustomExclusions().trim();
            if (custom.length() > 1000)
            {
                throw new ServiceException("自定义排除学习行为说明不能超过 1000 个字符");
            }
            target.setStyleLearnCustomExclusions(custom);
        }
        if (req.getTriggerMode() != null)
        {
            String mode = req.getTriggerMode().trim().toLowerCase();
            if (!VALID_TRIGGER_MODES.contains(mode))
            {
                throw new ServiceException("群聊接话模式仅支持 explicit / ai_proactive / active");
            }
            target.setTriggerMode(mode);
        }
        if (req.getCoverAllGroups() != null)
        {
            target.setCoverAllGroups(req.getCoverAllGroups());
        }
        if (req.getAllowAiOpinion() != null)
        {
            target.setAllowAiOpinion(req.getAllowAiOpinion());
        }
        if (req.getReplyToBotEnabled() != null)
        {
            target.setReplyToBotEnabled(req.getReplyToBotEnabled());
        }
        if (req.getAutoSummaryEnabled() != null)
        {
            target.setAutoSummaryEnabled(req.getAutoSummaryEnabled());
        }
        if (req.getReplyStyleMode() != null)
        {
            String styleMode = req.getReplyStyleMode().trim().toLowerCase();
            if (!VALID_REPLY_STYLES.contains(styleMode))
            {
                throw new ServiceException("回复详略策略仅支持 adaptive / concise / detailed");
            }
            target.setReplyStyleMode(styleMode);
        }
        if (req.getGroupCooldownSeconds() != null)
        {
            int cd = req.getGroupCooldownSeconds();
            if (cd < 0 || cd > 3600)
            {
                throw new ServiceException("单群冷却时间须在 0（无限制）到 3600 秒之间");
            }
            target.setGroupCooldownSeconds(cd);
        }
        if (req.getGroupWindowMaxReplies() != null)
        {
            int cap = req.getGroupWindowMaxReplies();
            if (cap < 0 || cap > 500)
            {
                throw new ServiceException("单群 10 分钟最大回复次数须在 0（无限制）到 500 之间");
            }
            target.setGroupWindowMaxReplies(cap);
        }
        if (req.getQuietHoursEnabled() != null)
        {
            target.setQuietHoursEnabled(req.getQuietHoursEnabled());
        }
        if (req.getQuietHoursStart() != null)
        {
            String start = req.getQuietHoursStart().trim();
            if (!HHMM_PATTERN.matcher(start).matches())
            {
                throw new ServiceException("免打扰开始时间格式须为 HH:mm");
            }
            target.setQuietHoursStart(start);
        }
        if (req.getQuietHoursEnd() != null)
        {
            String end = req.getQuietHoursEnd().trim();
            if (!HHMM_PATTERN.matcher(end).matches())
            {
                throw new ServiceException("免打扰结束时间格式须为 HH:mm");
            }
            target.setQuietHoursEnd(end);
        }
        if (Boolean.TRUE.equals(target.getQuietHoursEnabled())
                && Objects.equals(target.getQuietHoursStart(), target.getQuietHoursEnd()))
        {
            throw new ServiceException("免打扰开始时间与结束时间不能相同");
        }
        if (req.getFollowupListenMessages() != null)
        {
            int count = req.getFollowupListenMessages();
            if (count < 0 || count > 20)
            {
                throw new ServiceException("回复后自动监听条数须在 0（关闭）到 20 条之间");
            }
            target.setFollowupListenMessages(count);
        }
        if (req.getFollowupListenTtlSeconds() != null)
        {
            int ttl = req.getFollowupListenTtlSeconds();
            if (ttl < 30 || ttl > 1800)
            {
                throw new ServiceException("回复后监听窗口有效期须在 30 到 1800 秒之间");
            }
            target.setFollowupListenTtlSeconds(ttl);
        }

        target.setUpdatedBy(operatorId);
        target.setUpdateTime(now);
        if (isNew)
        {
            target.setId(SINGLETON_ID);
            target.setCreateTime(now);
            configMapper.insert(target);
        }
        else
        {
            configMapper.updateById(target);
        }

        // 同步更新对应 sys_user 真实用户资料并广播资料变更事件
        if (target.getBotUserId() != null && target.getBotUserId() > 0)
        {
            configMapper.syncBotSysUser(target.getBotUserId(), target.getBotName(),
                    Objects.toString(target.getBotAvatar(), ""), Objects.toString(target.getSignature(), ""));
            eventPublisher.publishEvent(new UserProfileChangedEvent(target.getBotUserId()));
        }
        evictCache();
        return getAdminConfig();
    }

    /** 供后台全局机器人页与 App 端 AI 管理员 / 超级管理员保存功能开关（仅限 GROUP_FEATURES 布尔键，不触碰任何密钥）。 */
    public GlobalBotAdminConfigVO updateFeatureToggles(Map<String, Boolean> toggles, String operator)
    {
        if (toggles == null || toggles.isEmpty())
        {
            return getAdminConfig();
        }
        if (integrationConfig == null)
        {
            throw new ServiceException("站点功能开关服务未就绪");
        }
        Map<String, String> values = new LinkedHashMap<>();
        for (Map.Entry<String, Boolean> entry : toggles.entrySet())
        {
            if (entry.getKey() != null && entry.getValue() != null)
            {
                values.put(entry.getKey(), Boolean.TRUE.equals(entry.getValue()) ? "true" : "false");
            }
        }
        integrationConfig.saveFeatureToggles(values, operator);
        return getAdminConfig();
    }

    private static String normalizeAvatar(String raw)
    {
        String value = raw == null ? "" : raw.trim();
        if (value.isEmpty())
        {
            return "";
        }
        if (value.contains("..") || !BOT_AVATAR_PATTERN.matcher(value).matches())
        {
            throw new ServiceException("机器人头像路径不合法");
        }
        return value.startsWith("/file/") ? value.substring("/file".length()) : value;
    }
}
