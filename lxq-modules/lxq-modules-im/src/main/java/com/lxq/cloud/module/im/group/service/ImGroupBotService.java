package com.lxq.cloud.module.im.group.service;

import com.lxq.cloud.module.im.bot.service.ImGlobalBotService;
import com.lxq.cloud.module.im.bot.service.ImGlobalBotTriggerService;
import com.lxq.cloud.module.im.federation.ImFederationStore;
import com.lxq.cloud.module.im.group.dto.UpdateGroupBotRequest;
import com.lxq.cloud.module.im.group.entity.ImGroup;
import com.lxq.cloud.module.im.group.entity.ImGroupBot;
import com.lxq.cloud.module.im.group.entity.ImGroupMember;
import com.lxq.cloud.module.im.group.event.ImGroupActionEvent;
import com.lxq.cloud.module.im.group.mapper.ImGroupBotMapper;
import com.lxq.cloud.module.im.group.mapper.ImGroupMapper;
import com.lxq.cloud.module.im.group.mapper.ImGroupMemberMapper;
import com.lxq.cloud.module.im.group.vo.ImGroupBotVO;
import com.lxq.cloud.module.im.group.vo.ImGroupEventVO;
import com.lxq.cloud.module.im.group.vo.ImGroupMemberVO;
import com.lxq.cloud.module.im.mapper.ImUserMapper;
import com.lxq.cloud.module.im.service.ImMessageContentValidator;
import com.lxq.cloud.module.im.vo.ImUserVO;
import com.lxq.common.core.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * 群聊虚拟 AI 机器人管理服务。
 *
 * <p>每个普通群聊默认内置一个虚拟群成员（固定 userId = -2），仅在被显式 @ 提及时唤醒响应；
 * 群主（role=1）与管理员（role=2）可修改机器人在本群的昵称、头像及启停状态。</p>
 */
@Service
@RequiredArgsConstructor
public class ImGroupBotService
{
    /** 虚拟群机器人固定哨兵 ID（与 @所有人 的 -1 区分，不占用 sys_user 正数主键）。 */
    public static final long BOT_USER_ID = -2L;

    /** 虚拟群成员角色标识（前端与成员名录识别用；1群主 2管理员 3普通成员 4群机器人）。 */
    public static final int ROLE_BOT = 4;

    public static final String DEFAULT_BOT_NAME = "云小助";
    private static final int BOT_NAME_MAX = 30;
    private static final Pattern BOT_AVATAR_PATTERN = Pattern.compile(
            "^(/file)?/statics/" + ImMessageContentValidator.MEDIA_PATH_CLASS + "{1,190}$");

    private final ImGroupBotMapper botMapper;
    private final ImGroupMapper groupMapper;
    private final ImGroupMemberMapper memberMapper;
    private final ImUserMapper userMapper;
    private final ImFederationStore federation;
    private final ApplicationEventPublisher eventPublisher;

    @Autowired(required = false)
    private ImGroupNoticeRecorder noticeRecorder;

    @Autowired(required = false)
    private ImGlobalBotService globalBotService;

    @Autowired(required = false)
    private ImGlobalBotTriggerService globalBotTriggerService;

    public static boolean isBotUserId(Long userId)
    {
        return userId != null && userId == BOT_USER_ID;
    }

    /** 镜像站使用归属站同步过来的影子成员，不能再创建一个本地机器人。 */
    public boolean supportsGroupBot(Long groupId)
    {
        if (groupId == null || groupId <= 0)
        {
            return false;
        }
        ImFederationStore.Room room = federation.findRoom(groupId);
        return room == null || room.isOwner() && !room.isDirect();
    }

    @EventListener(ApplicationReadyEvent.class)
    public void syncExistingRooms()
    {
        if (!federation.isEnabled()) return;
        for (Long groupId : federation.roomsMissingBot())
        {
            federation.ensureBotJoined(groupId);
        }
    }

    boolean sharedConversation(Long groupId)
    {
        ImFederationStore.Room room = federation.findRoom(groupId);
        return room != null && !room.archived();
    }

    public boolean isEnabledForGroup(Long groupId)
    {
        if (!supportsGroupBot(groupId))
        {
            return false;
        }
        if (globalBotService != null && !globalBotService.isGroupChatEnabled())
        {
            return false;
        }
        if (globalBotTriggerService != null && !globalBotTriggerService.isGroupAllowed(groupId))
        {
            return false;
        }
        ImGroupBot config = findConfigQuietly(groupId);
        return config == null || !Boolean.FALSE.equals(config.getEnabled());
    }

    public String resolveBotName(Long groupId)
    {
        return resolveBotName(findConfigQuietly(groupId));
    }

    private String resolveBotName(ImGroupBot config)
    {
        if (config != null && config.getBotName() != null && !config.getBotName().isBlank()
                && !DEFAULT_BOT_NAME.equals(config.getBotName().trim()))
        {
            return config.getBotName().trim();
        }
        if (globalBotService != null)
        {
            return globalBotService.getBotName();
        }
        return DEFAULT_BOT_NAME;
    }

    public String resolveBotAvatar(Long groupId)
    {
        return resolveBotAvatar(findConfigQuietly(groupId));
    }

    private String resolveBotAvatar(ImGroupBot config)
    {
        if (config != null && config.getBotAvatar() != null && !config.getBotAvatar().isBlank())
        {
            return config.getBotAvatar().trim();
        }
        if (globalBotService != null)
        {
            return globalBotService.getBotAvatar();
        }
        return "";
    }

    /** 构造虚拟机器人成员视图，统一承接全站全局机器人身份，合并到群成员名录供 @ 提及、气泡昵称头像与管理抽屉统一使用。 */
    public ImGroupMemberVO buildVirtualMember(Long groupId)
    {
        if (!supportsGroupBot(groupId))
        {
            return null;
        }
        ImGroupBot config = findConfigQuietly(groupId);
        boolean globalEnabled = (globalBotService == null || globalBotService.isGroupChatEnabled())
                && (globalBotTriggerService == null || globalBotTriggerService.isGroupAllowed(groupId));
        boolean enabled = globalEnabled && (config == null || !Boolean.FALSE.equals(config.getEnabled()));
        String botName = resolveBotName(groupId);
        String botAvatar = resolveBotAvatar(groupId);

        ImGroupMemberVO vo = new ImGroupMemberVO();
        vo.setUserId(BOT_USER_ID);
        vo.setUserName(com.lxq.common.core.constant.GlobalBotConstants.BOT_USER_NAME);
        vo.setNickName(botName);
        vo.setRemark(botName);
        vo.setGroupNickname(botName);
        vo.setAvatar(botAvatar);
        vo.setRole(ROLE_BOT);
        vo.setStatus(enabled ? ImGroupMember.STATUS_ACTIVE : ImGroupMember.STATUS_LEFT);
        vo.setMuted(false);
        vo.setOnline(enabled);
        vo.setBot(true);
        vo.setGlobalBotUserId(globalBotService != null ? globalBotService.getBotUserId() : null);
        vo.setJoinTime(config != null ? config.getCreateTime() : null);
        return vo;
    }

    /** 查询指定群的机器人配置（任意在群成员可读；返回 canEdit 供前端控制编辑入口）。 */
    public ImGroupBotVO getBot(Long userId, Long groupId)
    {
        ImGroupMember member = requireActiveMember(groupId, userId);
        if (!supportsGroupBot(groupId))
        {
            throw new ServiceException("当前会话不支持群机器人");
        }
        ImGroupBot config = findConfigQuietly(groupId);
        return toVO(groupId, config, canEditBot(groupId, member));
    }

    /** 修改群机器人昵称、头像与启停状态（仅群主与管理员）。 */
    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public ImGroupBotVO updateBot(Long operatorId, Long groupId, UpdateGroupBotRequest request)
    {
        if (request == null)
        {
            throw new ServiceException("请提供要修改的机器人配置");
        }
        groupMapper.lockGroup(groupId);
        ImGroupMember editor = requireActiveMember(groupId, operatorId);
        ImGroup group = requireActiveGroup(groupId);
        if (!supportsGroupBot(groupId))
        {
            throw new ServiceException("当前会话不支持群机器人");
        }
        if (!canEditBot(groupId, editor))
        {
            throw new ServiceException("仅群主和管理员可以修改群机器人设置");
        }

        ImGroupBot existing = botMapper.selectById(groupId);
        LocalDateTime now = LocalDateTime.now();
        boolean isNew = existing == null;
        ImGroupBot target = isNew ? new ImGroupBot() : existing;
        if (isNew)
        {
            target.setGroupId(groupId);
            target.setEnabled(true);
            target.setBotName(DEFAULT_BOT_NAME);
            target.setBotAvatar("");
            target.setCreateTime(now);
        }

        boolean nameChanged = false;
        boolean avatarChanged = false;
        boolean enabledChanged = false;

        if (request.getBotName() != null)
        {
            String normalized = normalizeBotName(request.getBotName());
            if (!Objects.equals(normalized, target.getBotName()))
            {
                target.setBotName(normalized);
                nameChanged = true;
            }
        }
        if (request.getBotAvatar() != null)
        {
            String normalizedAvatar = normalizeBotAvatar(request.getBotAvatar());
            if (!Objects.equals(normalizedAvatar, Objects.toString(target.getBotAvatar(), "")))
            {
                target.setBotAvatar(normalizedAvatar);
                avatarChanged = true;
            }
        }
        if (request.getEnabled() != null && !Objects.equals(request.getEnabled(), target.getEnabled()))
        {
            target.setEnabled(request.getEnabled());
            enabledChanged = true;
        }

        target.setUpdatedBy(operatorId);
        target.setUpdateTime(now);
        if (isNew)
        {
            botMapper.insert(target);
        }
        else
        {
            botMapper.updateById(target);
        }

        if (nameChanged || avatarChanged || enabledChanged)
        {
            federation.appendBotChange(groupId, enabledChanged);
            List<Long> targets = memberMapper.selectActiveMemberIds(groupId);
            String actorName = resolveNickName(operatorId);
            ImGroupEventVO payload = new ImGroupEventVO();
            payload.setGroupId(groupId);
            payload.setAction(ImGroupEventVO.ACTION_BOT_UPDATED);
            payload.setActorUserId(operatorId);
            payload.setActorNickName(actorName);
            payload.setMemberUserId(BOT_USER_ID);
            payload.setMemberNickName(target.getBotName());
            payload.setGroupName(group.getGroupName());
            payload.setGroupAvatar(group.getGroupAvatar());
            payload.setActive(Boolean.TRUE.equals(target.getEnabled()));
            payload.setTime(now);
            eventPublisher.publishEvent(new ImGroupActionEvent(payload, targets));

            if (noticeRecorder != null)
            {
                String detail = buildUpdateDetail(target, nameChanged, avatarChanged, enabledChanged);
                noticeRecorder.record(groupId, operatorId, ImGroupNoticeContent.ACTION_BOT_UPDATED,
                        operatorId, actorName, null, target.getBotName(), detail, targets);
            }
        }

        return toVO(groupId, target, true);
    }

    private String buildUpdateDetail(ImGroupBot bot, boolean nameChanged, boolean avatarChanged, boolean enabledChanged)
    {
        if (enabledChanged && !Boolean.TRUE.equals(bot.getEnabled()))
        {
            return "已停用群机器人「" + bot.getBotName() + "」";
        }
        if (enabledChanged && Boolean.TRUE.equals(bot.getEnabled()) && !nameChanged && !avatarChanged)
        {
            return "已启用群机器人「" + bot.getBotName() + "」";
        }
        if (nameChanged && avatarChanged)
        {
            return "将群机器人昵称改为「" + bot.getBotName() + "」并更新了头像";
        }
        if (nameChanged)
        {
            return "将群机器人昵称改为「" + bot.getBotName() + "」";
        }
        return "更新了群机器人「" + bot.getBotName() + "」的头像";
    }

    private boolean canEditBot(Long groupId, ImGroupMember member)
    {
        ImFederationStore.Room room = federation.findRoom(groupId);
        if (room != null && (room.isReadOnly() || room.isDirect()))
        {
            return false;
        }
        return ImGroupService.canManageGroup(member);
    }

    private ImGroupBot findConfigQuietly(Long groupId)
    {
        if (groupId == null || groupId <= 0)
        {
            return null;
        }
        try
        {
            return botMapper.selectById(groupId);
        }
        catch (Exception ignored)
        {
            return null;
        }
    }

    private ImGroupMember requireActiveMember(Long groupId, Long userId)
    {
        if (userId == null)
        {
            throw new ServiceException("登录状态无效");
        }
        if (groupId == null || groupId <= 0)
        {
            throw new ServiceException("群ID不合法");
        }
        ImGroupMember member = memberMapper.selectMember(groupId, userId);
        if (member == null || !ImGroupMember.STATUS_ACTIVE.equals(member.getStatus()))
        {
            throw new ServiceException("你不在该群中或群已解散");
        }
        return member;
    }

    private ImGroup requireActiveGroup(Long groupId)
    {
        ImGroup group = groupMapper.selectById(groupId);
        if (group == null || !"0".equals(group.getDelFlag()) || !ImGroup.STATUS_NORMAL.equals(group.getStatus()))
        {
            throw new ServiceException("群聊不存在或已解散");
        }
        return group;
    }

    private String resolveNickName(Long userId)
    {
        if (userId == null || userId <= 0)
        {
            return "";
        }
        ImUserVO user = userMapper.selectAvailableUserById(userId);
        return user == null || user.getNickName() == null ? "用户" + userId : user.getNickName();
    }

    private static String normalizeBotName(String raw)
    {
        String value = raw == null ? "" : raw.trim();
        if (value.isEmpty())
        {
            throw new ServiceException("机器人昵称不能为空");
        }
        if (value.length() > BOT_NAME_MAX)
        {
            throw new ServiceException("机器人昵称不能超过" + BOT_NAME_MAX + "个字符");
        }
        return value;
    }

    private static String normalizeBotAvatar(String raw)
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

    private ImGroupBotVO toVO(Long groupId, ImGroupBot config, boolean canEdit)
    {
        ImGroupBotVO vo = new ImGroupBotVO();
        vo.setGroupId(groupId);
        vo.setBotUserId(BOT_USER_ID);
        vo.setGlobalBotUserId(globalBotService != null ? globalBotService.getBotUserId() : null);
        boolean globalEnabled = (globalBotService == null || globalBotService.isGroupChatEnabled())
                && (globalBotTriggerService == null || globalBotTriggerService.isGroupAllowed(groupId));
        vo.setEnabled(globalEnabled && (config == null || !Boolean.FALSE.equals(config.getEnabled())));
        vo.setBotName(resolveBotName(config));
        vo.setBotAvatar(resolveBotAvatar(config));
        vo.setSignature(globalBotService != null ? Objects.toString(globalBotService.currentConfig().getSignature(), "") : "");
        vo.setCanEdit(canEdit);
        vo.setUpdateTime(config != null ? config.getUpdateTime() : null);
        return vo;
    }
}
