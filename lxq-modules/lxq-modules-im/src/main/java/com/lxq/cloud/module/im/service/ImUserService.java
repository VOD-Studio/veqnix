package com.lxq.cloud.module.im.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lxq.cloud.module.im.bot.service.ImGlobalBotService;
import com.lxq.cloud.module.im.dto.ImFriendRemarkRequest;
import com.lxq.cloud.module.im.dto.ImProfileUpdateRequest;
import com.lxq.cloud.module.im.federation.ImFederationStore;
import com.lxq.cloud.module.im.mapper.ImUserMapper;
import com.lxq.cloud.module.im.vo.ImPageResult;
import com.lxq.cloud.module.im.vo.ImUserProfileVO;
import com.lxq.cloud.module.im.vo.ImUserVO;
import com.lxq.common.core.event.UserProfileChangedEvent;
import com.lxq.common.core.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;

/**
 * 聊天用户查询服务。
 *
 * @author lxq
 */
@Service
@RequiredArgsConstructor
public class ImUserService
{
    private static final int MAX_PAGE_SIZE = 100;

    private final ImUserMapper userMapper;
    private final ImOnlineService onlineService;
    private final ApplicationEventPublisher eventPublisher;

    @Autowired(required = false)
    private ImGlobalBotService globalBotService;

    private boolean isBotOnline(boolean botFlag, Long userId)
    {
        boolean isBot = botFlag || (globalBotService != null && globalBotService.isGlobalBotUserId(userId));
        return isBot && (globalBotService == null || globalBotService.isGlobalBotEnabled());
    }

    public ImPageResult<ImUserVO> pageUsers(Long currentUserId, String keyword, long pageNum, long pageSize)
    {
        long safePageNum = Math.max(1, pageNum);
        long safePageSize = Math.min(MAX_PAGE_SIZE, Math.max(1, pageSize));
        String normalizedKeyword = normalizeKeyword(keyword);
        // 一次取回在线集合：既做 SQL 在线优先排序，也避免逐条 hasKey
        Set<Long> onlineIds = onlineService.onlineUserIds();
        Page<ImUserVO> page = userMapper.selectUserPage(
                new Page<>(safePageNum, safePageSize), currentUserId, normalizedKeyword, onlineIds);
        Set<Long> away = onlineService.awayUserIds(page.getRecords().stream().map(ImUserVO::getUserId).toList(), onlineIds);
        page.getRecords().forEach(user -> {
            if (globalBotService != null && globalBotService.isGlobalBotUserId(user.getUserId()))
            {
                user.setBot(true);
            }
            user.setAway(!user.isBot() && away.contains(user.getUserId()));
            user.setOnline(isBotOnline(user.isBot(), user.getUserId()) || onlineIds.contains(user.getUserId()));
        });
        return new ImPageResult<>(page.getRecords(), page.getTotal(), page.getCurrent(), page.getSize(),
                page.getCurrent() < page.getPages());
    }

    public ImUserVO getAvailableUser(Long userId)
    {
        if (userId == null || userId <= 0)
        {
            throw new ServiceException("用户ID不合法");
        }
        ImUserVO user = userMapper.selectAvailableUserById(userId);
        if (user == null)
        {
            throw new ServiceException("用户不存在或账号不可用");
        }
        if (globalBotService != null && globalBotService.isGlobalBotUserId(userId))
        {
            user.setBot(true);
        }
        user.setOnline(isBotOnline(user.isBot(), userId) || onlineService.isOnline(userId));
        return user;
    }

    /**
     * 当前用户设置的全部好友备注（仅已设置条目）：门户排行榜/论坛/游戏等
     * 各展示位统一做"备注优先、无备注回退昵称"映射的数据源。
     */
    public List<ImUserVO> listFriendRemarks(Long currentUserId)
    {
        if (currentUserId == null || currentUserId <= 0)
        {
            throw new ServiceException("登录状态无效");
        }
        return userMapper.selectFriendRemarks(currentUserId);
    }

    /** 资料卡片：昵称、账号、部门、性别、邮箱、手机与在线状态。 */
    public ImUserProfileVO getProfile(Long viewerUserId, Long userId)
    {
        if (viewerUserId == null || viewerUserId <= 0)
        {
            throw new ServiceException("登录状态无效");
        }
        if (userId == null || userId <= 0)
        {
            throw new ServiceException("用户ID不合法");
        }
        boolean shadow = ImFederationStore.isShadowId(userId);
        ImUserProfileVO profile = shadow
                ? userMapper.selectShadowUserProfile(viewerUserId, userId)
                : userMapper.selectUserProfile(viewerUserId, userId);
        if (profile == null)
        {
            throw new ServiceException("用户不存在或账号不可用", 404);
        }
        if (!shadow && globalBotService != null && globalBotService.isGlobalBotUserId(userId))
        {
            profile.setBot(true);
        }
        profile.setOnline(!shadow && (isBotOnline(profile.isBot(), userId) || onlineService.isOnline(userId)));
        profile.setAway(!shadow && !profile.isBot() && !profile.isOnline()
                && onlineService.awayUserIds(List.of(userId), Set.of()).contains(userId));
        // 门户开放注册，任何登录用户都能翻全站用户列表：看他人资料卡时联系方式脱敏，
        // 否则注册一个号即可批量导出全站用户的邮箱与手机号。本人查看保持完整。
        if (!viewerUserId.equals(userId))
        {
            profile.setEmail(maskEmail(profile.getEmail()));
            profile.setPhonenumber(maskPhone(profile.getPhonenumber()));
        }
        return profile;
    }

    /** a***@qq.com：保留首字符与域名 */
    static String maskEmail(String email)
    {
        if (email == null || email.isBlank())
        {
            return email;
        }
        int at = email.indexOf('@');
        if (at <= 0)
        {
            return "***";
        }
        return email.charAt(0) + "***" + email.substring(at);
    }

    /** 138****5678：保留前 3 后 4 */
    static String maskPhone(String phone)
    {
        if (phone == null || phone.isBlank())
        {
            return phone;
        }
        String value = phone.strip();
        return value.length() >= 7 ? value.substring(0, 3) + "****" + value.substring(value.length() - 4) : "****";
    }

    /**
     * 设置查看者对好友的私有备注。空串删除自定义值，展示名随好友当前昵称变化。
     */
    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public ImUserProfileVO updateFriendRemark(Long ownerUserId, Long friendUserId,
                                               ImFriendRemarkRequest request)
    {
        if (ownerUserId == null || ownerUserId <= 0)
        {
            throw new ServiceException("登录状态无效");
        }
        if (friendUserId == null || friendUserId <= 0)
        {
            throw new ServiceException("好友ID不合法");
        }
        if (ownerUserId.equals(friendUserId))
        {
            throw new ServiceException("不能给自己设置好友备注");
        }
        if (request == null || request.getRemark() == null)
        {
            throw new ServiceException("请提供好友备注");
        }
        // 写入前确认目标仍为可用的平台用户，避免产生悬空备注。
        getProfile(ownerUserId, friendUserId);
        String remark = request.getRemark().strip();
        if (remark.isEmpty())
        {
            userMapper.deleteFriendRemark(ownerUserId, friendUserId);
        }
        else
        {
            userMapper.upsertFriendRemark(ownerUserId, friendUserId, remark);
        }
        return getProfile(ownerUserId, friendUserId);
    }

    /**
     * 本人资料卡修改（仅签名与拍一拍用语，23 号脚本）：null 字段不修改，
     * 空串=清空（拍一拍恢复默认话术）；返回修改后的完整资料。
     */
    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public ImUserProfileVO updateMyProfile(Long userId, ImProfileUpdateRequest request)
    {
        if (request == null || (request.getSignature() == null && request.getPatSuffix() == null))
        {
            throw new ServiceException("没有需要修改的内容");
        }
        if (userMapper.selectUserProfile(userId, userId) == null)
        {
            throw new ServiceException("用户不存在或账号不可用");
        }
        String signature = request.getSignature() == null ? null : request.getSignature().strip();
        String patSuffix = request.getPatSuffix() == null ? null : request.getPatSuffix().strip();
        int rows = userMapper.updateImProfile(userId, signature, patSuffix);
        ImUserProfileVO profile = getProfile(userId, userId);
        if (rows > 0)
        {
            eventPublisher.publishEvent(new UserProfileChangedEvent(userId));
        }
        return profile;
    }

    public record QqInvite(String targetUrl, String title, String summary, String imageUrl,
                           String appName, String copyText) {}

    public record QqRecipient(String appId, String targetOpenid, String userOpenid) {}

    private void requireInvitable(Long from, Long target)
    {
        if (from == null || from <= 0 || from.equals(target) || target == null || target <= 0
                || ImFederationStore.isShadowId(target))
        {
            throw new ServiceException("请选择其他本站好友");
        }
        ImUserVO peer = getAvailableUser(target);
        if (peer.isOnline()) throw new ServiceException("对方已在线，可直接发送消息");
        if (!Boolean.TRUE.equals(peer.getQqBound()))
        {
            throw new ServiceException("对方未绑定 QQ，暂不支持通过 QQ 邀请");
        }
    }

    /** 通用卡片不携带任何 QQ 账号标识。 */
    public QqInvite qqInvite(Long from, Long target, String origin)
    {
        requireInvitable(from, target);
        if (origin == null || !origin.matches("https://[a-zA-Z0-9.-]+(:[0-9]{1,5})?/?"))
        {
            throw new ServiceException("邀请链接暂不可用，请联系站点管理员");
        }
        String base = origin.replaceFirst("/$", "");
        String nick = getAvailableUser(from).getNickName();
        nick = nick == null || nick.isBlank() ? "好友" : nick.strip();
        String suffix = " 邀请你上线云门户";
        int end = Math.min(nick.length(), 30 - suffix.length());
        if (Character.isHighSurrogate(nick.charAt(end - 1))) end--;
        String title = nick.substring(0, end) + suffix;
        String summary = "我在云门户等你聊天，点击卡片立即进入对话";
        String url = base + "/app/qq-invite?user=" + from;
        return new QqInvite(url, title, summary, base + "/apple-touch-icon.png", "云门户",
                title + "：" + summary + " " + url);
    }

    /** 联系人目录不代表对方同意联系。单方面新建会话、发送消息均不能解锁对方的标识。 */
    public QqRecipient qqRecipient(Long from, Long target, String appId)
    {
        requireInvitable(from, target);
        if (!userMapper.hasReceivedDirectMessage(from, target)) return null;
        String sender = userMapper.selectQqAndroidOpenid(from, appId);
        if (sender == null || sender.isBlank()) return null;
        String recipient = userMapper.selectQqAndroidOpenid(target, appId);
        return recipient == null || recipient.isBlank() ? null : new QqRecipient(appId, recipient, sender);
    }

    private String normalizeKeyword(String keyword)
    {
        if (keyword == null)
        {
            return null;
        }
        String value = keyword.trim();
        if (value.length() > 30)
        {
            throw new ServiceException("搜索关键词不能超过30个字符");
        }
        return value.isEmpty() ? null : value;
    }
}
