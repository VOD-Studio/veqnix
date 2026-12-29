package com.lxq.cloud.module.im.group.service;

import com.lxq.cloud.module.im.event.ImConversationNotifyChangedEvent;
import com.lxq.cloud.module.im.event.ImConversationPinChangedEvent;
import com.lxq.cloud.module.im.event.ImVisibilityChangedEvent;
import com.lxq.cloud.module.im.federation.ImFederationStore;
import com.lxq.cloud.module.im.group.dto.CreateGroupRequest;
import com.lxq.cloud.module.im.group.dto.InviteMembersRequest;
import com.lxq.cloud.module.im.group.dto.UpdateGroupIdentityRequest;
import com.lxq.cloud.module.im.group.dto.UpdateGroupRequest;
import com.lxq.cloud.module.im.group.entity.ImGroup;
import com.lxq.cloud.module.im.group.entity.ImGroupMember;
import com.lxq.cloud.module.im.group.event.ImGroupActionEvent;
import com.lxq.cloud.module.im.group.mapper.ImGroupMapper;
import com.lxq.cloud.module.im.group.mapper.ImGroupMemberMapper;
import com.lxq.cloud.module.im.group.vo.ImGroupAnnouncementVO;
import com.lxq.cloud.module.im.group.vo.ImGroupConversationVO;
import com.lxq.cloud.module.im.group.vo.ImGroupFederationVO;
import com.lxq.cloud.module.im.group.vo.ImGroupEventVO;
import com.lxq.cloud.module.im.group.vo.ImGroupMemberVO;
import com.lxq.cloud.module.im.group.vo.ImGroupVO;
import com.lxq.cloud.module.im.mapper.ImUserMapper;
import com.lxq.cloud.module.im.service.ImMessageContentValidator;
import com.lxq.cloud.module.im.service.ImOnlineService;
import com.lxq.cloud.module.im.vo.ImConversationNotifyVO;
import com.lxq.cloud.module.im.vo.ImConversationPinVO;
import com.lxq.cloud.module.im.vo.ImUnreadCount;
import com.lxq.cloud.module.im.vo.ImUserVO;
import com.lxq.cloud.module.im.vo.ImVisibilityVO;
import com.lxq.common.core.event.UserModifiedEvent;
import com.lxq.common.core.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * IM 群聊管理服务（建群/成员/角色/禁言/解散/退群转让/群会话列表）。
 *
 * <p>角色模型：1群主 2管理员 3普通成员。
 * 拉人全员开放（微信模式）；群主和管理员可以修改群名和群头像，管理员可以禁言普通成员；
 * 踢人、调整管理员和解散群聊均为群主专属；群主可禁言任意非群主成员；
 * 群主退群自动转让（管理员中最早入群者优先，无人则解散）。</p>
 *
 * @author lxq
 */
@Service
@RequiredArgsConstructor
public class ImGroupService
{
    /** 群成员上限（含群主） */
    private static final int MAX_GROUP_MEMBERS = 200;

    /** 每人最多创建的群数 */
    private static final int MAX_GROUPS_PER_OWNER = 50;

    /** 群名长度上限 */
    private static final int GROUP_NAME_MAX = 30;

    /** 群昵称长度上限 */
    private static final int GROUP_NICKNAME_MAX = 30;

    private static final int ANNOUNCEMENT_MAX_LENGTH = 2000;

    /**
     * 群头像路径形态：入库统一为 /statics/... （与 sys_user.avatar 同约定——
     * 门户 AppAvatar 原生解析 /statics 前缀；/file/statics/ 入参兼容历史数据并归一）。
     * 路径段字符约束复用 ImMessageContentValidator.MEDIA_PATH_CLASS（允许空格/中文原文件名）。
     */
    private static final Pattern GROUP_AVATAR_PATTERN = Pattern.compile(
            "^(/file)?/statics/" + ImMessageContentValidator.MEDIA_PATH_CLASS + "{1,190}$");

    private final ImGroupMapper groupMapper;
    private final ImGroupMemberMapper memberMapper;
    private final ImUserMapper userMapper;
    private final ImOnlineService onlineService;
    private final ApplicationEventPublisher eventPublisher;
    private final ImFederationStore federation;
    private final ImFederationControlClient federationControl;
    private final ImMessageContentValidator contentValidator;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private ImGroupNoticeRecorder noticeRecorder;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private ImGroupBotService groupBotService;

    // ------------------------------------------------------------------
    // 建群
    // ------------------------------------------------------------------

    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public ImGroupConversationVO create(Long userId, CreateGroupRequest request)
    {
        if (userId == null)
        {
            throw new ServiceException("登录状态无效");
        }
        String name = normalizeGroupName(request.getName());
        String avatar = normalizeAvatar(request.getAvatar());
        if (groupMapper.countOwnedGroups(userId) >= MAX_GROUPS_PER_OWNER)
        {
            throw new ServiceException("你创建的群聊已达上限（" + MAX_GROUPS_PER_OWNER + "个）");
        }

        // 初始成员去重、去本人、逐个校验可用
        List<ImUserVO> memberUsers = distinctValidMembers(request.getMemberIds(), userId);
        List<Long> memberIds = memberUsers.stream().map(ImUserVO::getUserId).toList();
        if (memberIds.isEmpty())
        {
            throw new ServiceException("请至少选择1名初始成员");
        }
        if (memberIds.size() + 1 > MAX_GROUP_MEMBERS)
        {
            throw new ServiceException("群成员不能超过" + MAX_GROUP_MEMBERS + "人");
        }

        LocalDateTime now = LocalDateTime.now();
        ImGroup group = new ImGroup();
        group.setGroupName(name);
        group.setGroupAvatar(avatar);
        group.setOwnerId(userId);
        group.setMemberCount(memberIds.size() + 1);
        group.setStatus(ImGroup.STATUS_NORMAL);
        group.setDelFlag("0");
        group.setCreateTime(now);
        group.setUpdateTime(now);
        groupMapper.insert(group);

        // 群主 + 初始成员（建群时入群水位为 0：可见全部后续消息）
        insertMember(group.getId(), userId, ImGroupMember.ROLE_OWNER, 0L, now);
        List<Long> joined = new ArrayList<>(memberIds.size());
        for (Long memberId : memberIds)
        {
            insertMember(group.getId(), memberId, ImGroupMember.ROLE_MEMBER, 0L, now);
            joined.add(memberId);
        }

        // 群事件推全体（含群主多端同步）；被拉入的成员发铃铛通知（actor==本人时被监听器过滤，群主天然不收）
        List<Long> targets = new ArrayList<>(joined.size() + 1);
        targets.add(userId);
        targets.addAll(joined);
        publishGroupAction(ImGroupEventVO.ACTION_CREATED, group, userId, null, null, targets);
        recordNotice(group.getId(), userId, ImGroupNoticeContent.ACTION_CREATED,
                userId, resolveNickName(userId), null, null, name, targets);
        joined.forEach(targetId -> notifyMember(targetId, userId, group.getId(),
                "将你拉入群聊「" + name + "」"));

        ImGroupConversationVO view = new ImGroupConversationVO();
        view.setGroupId(group.getId());
        view.setGroupName(name);
        view.setGroupAvatar(avatar);
        view.setMemberCount(group.getMemberCount());
        view.setMyRole(ImGroupMember.ROLE_OWNER);
        if (federationControl.available())
        {
            view.setFederation(federationView(userId, ImGroupMember.ROLE_OWNER, null));
        }
        view.setMuted(false);
        view.setCreateTime(now);
        view.setUnreadCount(0);
        // 默认九宫格头像数据源即时填充（群主优先 + 初始成员，跳过未设置头像者，上限 9）
        List<String> avatars = new ArrayList<>();
        ImUserVO owner = userMapper.selectAvailableUserById(userId);
        if (owner != null && owner.getAvatar() != null && !owner.getAvatar().isBlank())
        {
            avatars.add(owner.getAvatar());
        }
        memberUsers.stream()
                .map(ImUserVO::getAvatar)
                .filter(value -> value != null && !value.isBlank())
                .limit(Math.max(0, 9 - avatars.size()))
                .forEach(avatars::add);
        view.setMemberAvatarList(avatars);
        return view;
    }

    // ------------------------------------------------------------------
    // 查询
    // ------------------------------------------------------------------

    /** 我的群会话列表（门户会话混排数据源）。 */
    public List<ImGroupConversationVO> groupConversations(Long userId)
    {
        List<ImGroupConversationVO> list = groupMapper.selectGroupConversationList(userId);
        Map<Long, Map<Long, String>> remarksBySender = new HashMap<>();
        list.forEach(view -> populateConversationPreview(userId, view, remarksBySender));
        return list;
    }

    public List<ImGroupConversationVO> groupContacts(Long userId)
    {
        List<ImGroupConversationVO> list = groupMapper.selectGroupContacts(userId);
        Map<Long, Map<Long, String>> remarksBySender = new HashMap<>();
        list.forEach(view -> populateConversationPreview(userId, view, remarksBySender));
        return list;
    }

    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public void hideConversation(Long userId, Long groupId)
    {
        updateConversationVisibility(userId, groupId, true);
    }

    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public ImGroupConversationVO reopenConversation(Long userId, Long groupId)
    {
        updateConversationVisibility(userId, groupId, false);
        return loadGroupConversation(userId, groupId);
    }

    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public ImGroupConversationVO setPinned(Long userId, Long groupId, boolean pinned)
    {
        groupMapper.lockGroup(groupId);
        requireActiveMember(groupId, userId);
        boolean changed = memberMapper.setConversationPinned(groupId, userId, pinned) > 0;
        ImGroupConversationVO view = loadGroupConversation(userId, groupId);
        if (changed)
        {
            eventPublisher.publishEvent(new ImConversationPinChangedEvent(userId,
                    new ImConversationPinVO(null, groupId, view.getPinnedAt())));
        }
        return view;
    }

    /** 本人对该群的免打扰偏好，不影响其他成员，也不是禁言。 */
    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public ImGroupConversationVO setNotifyMuted(Long userId, Long groupId, boolean muted)
    {
        groupMapper.lockGroup(groupId);
        requireActiveMember(groupId, userId);
        if (memberMapper.setNotifyMuted(groupId, userId, muted) > 0)
        {
            eventPublisher.publishEvent(new ImConversationNotifyChangedEvent(userId,
                    new ImConversationNotifyVO(null, groupId, muted)));
        }
        return loadGroupConversation(userId, groupId);
    }

    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public void updateHeaderVisibility(Long userId, Long groupId, Boolean announcementHidden, Boolean pinsHidden)
    {
        if (announcementHidden == null && pinsHidden == null)
        {
            throw new ServiceException("请选择要调整的展示项");
        }
        requireActiveMember(groupId, userId);
        memberMapper.updateHeaderVisibility(groupId, userId, announcementHidden, pinsHidden);
    }

    private ImGroupConversationVO loadGroupConversation(Long userId, Long groupId)
    {
        ImGroupConversationVO view = groupMapper.selectGroupConversation(userId, groupId);
        if (view == null)
        {
            throw new ServiceException("你不在该群中或群已解散");
        }
        populateConversationPreview(userId, view, new HashMap<>());
        return view;
    }

    private void updateConversationVisibility(Long userId, Long groupId, boolean hidden)
    {
        groupMapper.lockGroup(groupId);
        requireActiveMember(groupId, userId);
        if (memberMapper.setConversationHidden(groupId, userId, hidden) > 0)
        {
            eventPublisher.publishEvent(new ImVisibilityChangedEvent(userId,
                    new ImVisibilityVO(null, groupId, null, hidden)));
        }
    }

    private void populateConversationPreview(Long userId, ImGroupConversationVO view,
                                             Map<Long, Map<Long, String>> remarksBySender)
    {
        ImFederationStore.Room federatedRoom = federation.findRoom(view.getGroupId());
        if (federatedRoom != null || federationControl.available())
        {
            view.setFederation(federationView(userId, view.getMyRole(), federatedRoom));
        }
        if (federatedRoom != null && federatedRoom.isDirect())
        {
            ImFederationStore.DirectPeer peer = federation.directPeer(view.getGroupId(), userId);
            if (peer != null)
            {
                view.setDirectPeerUserId(peer.userId());
                view.setDirectPeerFederationId(peer.federationId());
                view.setGroupName(peer.effectiveName());
                view.setOnline(!federatedRoom.archived() && federation.isRemoteUserOnline(view.getGroupId(), peer.userId()));
                if (peer.avatar() != null && !peer.avatar().isBlank())
                {
                    view.setGroupAvatar(peer.avatar());
                }
            }
        }
        if (view.getLastSenderId() != null
                && (view.getLastSenderNickName() == null || view.getLastSenderNickName().isBlank()))
        {
            if (ImGroupBotService.isBotUserId(view.getLastSenderId()))
            {
                view.setLastSenderNickName(groupBotService != null
                        ? groupBotService.resolveBotName(view.getGroupId())
                        : ImGroupBotService.DEFAULT_BOT_NAME);
            }
            else
            {
                ImGroupMemberVO sender = new ImGroupMemberVO();
                sender.setUserId(view.getLastSenderId());
                federation.decorateMember(sender);
                view.setLastSenderNickName(sender.getNickName() == null || sender.getNickName().isBlank()
                        ? "用户" + view.getLastSenderId() : sender.getNickName());
            }
        }
        ImGroupMentionText.Result normalized = ImGroupMentionText.recoverLegacyContent(
                view.getLastMessageContent(), view.getLastMessageType(), ImMentionCodec.parse(view.getLastMessageMentionJson()),
                view.getLastSenderId(), remarksBySender, userMapper, contentValidator);
        view.setLastMessageContent(normalized.text());
        view.setLastMessageMentionList(normalized.mentions());
        view.setLastMessageMentionJson(null);
        view.setMemberAvatarList(splitAvatars(view.getMemberAvatars()));
        view.setMemberAvatars(null);
    }

    public ImGroupFederationVO federationDetails(Long userId, Long groupId)
    {
        ImGroupMember member = requireActiveMember(groupId, userId);
        return federationView(userId, member.getRole(), federation.findRoom(groupId));
    }

    public ImGroupFederationVO requireFederationOwner(Long userId, Long groupId)
    {
        ImGroupMember member = requireActiveMember(groupId, userId);
        ImFederationStore.Room room = federation.findRoom(groupId);
        if (!Objects.equals(member.getRole(), ImGroupMember.ROLE_OWNER) || room != null && (!room.isOwner() || room.isDirect()))
        {
            throw new ServiceException("仅归属站群主可以关闭跨站群聊");
        }
        if (room == null)
        {
            throw new ServiceException("该群尚未开启跨站群聊");
        }
        return federationView(userId, member.getRole(), room);
    }

    private ImGroupFederationVO federationView(Long userId, Integer memberRole, ImFederationStore.Room room)
    {
        boolean available = federationControl.available();
        boolean canManage = available && Objects.equals(memberRole, ImGroupMember.ROLE_OWNER)
                && (room == null || !room.archived() && room.isOwner() && !room.isDirect());
        return new ImGroupFederationVO(available, room == null ? null : room.role(), room != null && room.archived(),
                canManage, room == null ? null : room.ownerDomain(), room == null ? null : room.federationRoomId(),
                federationControl.localAddress(userId), room == null ? null : room.kind());
    }

    /** 逗号串拆成员头像：去空白项、上限 9 个（与 SQL SUBSTRING_INDEX 双保险）。 */
    private List<String> splitAvatars(String raw)
    {
        if (raw == null || raw.isBlank())
        {
            return List.of();
        }
        return java.util.Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .limit(9)
                .toList();
    }

    /** 群聊未读一览，不加载消息预览与群头像。 */
    public List<ImUnreadCount> unreadCounts(Long userId)
    {
        return groupMapper.selectUnreadCounts(userId);
    }

    public List<ImGroupConversationVO> notificationPreviews(Long userId)
    {
        return groupMapper.selectNotificationPreviews(userId);
    }

    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public ImGroupVO getGroup(Long userId, Long groupId)
    {
        groupMapper.lockGroup(groupId);
        ImGroupMember member = requireActiveMember(groupId, userId);
        ImGroup group = requireActiveGroup(groupId);
        return toGroupVO(group, member);
    }

    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public ImGroupAnnouncementVO getAnnouncement(Long userId, Long groupId)
    {
        groupMapper.lockGroup(groupId);
        ImGroupMember member = requireActiveMember(groupId, userId);
        return toAnnouncementVO(requireActiveGroup(groupId), member);
    }

    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public ImGroupAnnouncementVO updateAnnouncement(Long userId, Long groupId, String content)
    {
        groupMapper.lockGroup(groupId);
        ImGroupMember editor = requireActiveMember(groupId, userId);
        var room = requireLocalGroupManagement(groupId);
        boolean shared = room != null && !room.archived();
        if (shared && room.isOwner() == ImFederationStore.isShadowId(userId))
            throw new ServiceException("群公告由归属站管理");
        if (!canManageGroup(editor))
        {
            throw new ServiceException("仅群主和管理员可以修改群公告");
        }
        if (content == null)
        {
            throw new ServiceException("群公告内容不能为空值");
        }
        String value = content.strip();
        if (value.length() > ANNOUNCEMENT_MAX_LENGTH)
        {
            throw new ServiceException("群公告不能超过 2000 字");
        }

        ImGroup group = requireActiveGroup(groupId);
        if (value.equals(announcementContent(group)) && !shared)
        {
            return toAnnouncementVO(group, editor);
        }
        LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.MILLIS);
        LocalDateTime previous = group.getAnnouncementUpdatedAt();
        // DATETIME(3) 同一毫秒内可能连续更新；版本必须严格递增。
        LocalDateTime version = previous == null || now.isAfter(previous) ? now : previous.plus(1, ChronoUnit.MILLIS);
        groupMapper.updateAnnouncement(groupId, value, userId, version);
        memberMapper.markAnnouncementRead(groupId, userId, version);
        group.setAnnouncement(value);
        group.setAnnouncementUpdatedBy(userId);
        group.setAnnouncementUpdatedAt(version);
        editor.setAnnouncementReadAt(version);

        ImGroupAnnouncementVO view = toAnnouncementVO(group, editor);
        List<Long> targets = activeMemberIds(groupId);
        publishAnnouncementUpdated(view, targets);
        if (shared)
        {
            if (room.isOwner()) federation.appendAnnouncement(room, userId, view.getUpdatedByName(), value, version);
        }
        else recordNotice(groupId, userId, ImGroupNoticeContent.ACTION_ANNOUNCEMENT_UPDATED,
                userId, view.getUpdatedByName(), null, null, value, targets);
        return view;
    }

    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public void markAnnouncementRead(Long userId, Long groupId)
    {
        markAnnouncementRead(userId, groupId, null);
    }

    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public void markAnnouncementRead(Long userId, Long groupId, LocalDateTime openedVersion)
    {
        groupMapper.lockGroup(groupId);
        ImGroupMember member = requireActiveMember(groupId, userId);
        ImGroup group = requireActiveGroup(groupId);
        LocalDateTime currentVersion = group.getAnnouncementUpdatedAt();
        if (isAnnouncementUnread(group, member) && (openedVersion == null || openedVersion.equals(currentVersion)))
        {
            // 用公告版本作为已读水位，不用客户端时间，也不会误确认下一版。
            memberMapper.markAnnouncementRead(groupId, userId, currentVersion);
        }
    }

    private void publishAnnouncementUpdated(ImGroupAnnouncementVO announcement, List<Long> targets)
    {
        ImGroupEventVO payload = new ImGroupEventVO();
        payload.setGroupId(announcement.getGroupId());
        payload.setAction(ImGroupEventVO.ACTION_ANNOUNCEMENT_UPDATED);
        payload.setActorUserId(announcement.getUpdatedBy());
        payload.setActorNickName(announcement.getUpdatedByName());
        payload.setAnnouncement(announcement.getContent());
        payload.setAnnouncementUpdatedAt(announcement.getUpdatedAt());
        payload.setTime(announcement.getUpdatedAt());
        eventPublisher.publishEvent(new ImGroupActionEvent(payload, targets));
    }

    private ImGroupAnnouncementVO toAnnouncementVO(ImGroup group, ImGroupMember member)
    {
        ImGroupAnnouncementVO view = new ImGroupAnnouncementVO();
        view.setGroupId(group.getId());
        view.setContent(announcementContent(group));
        view.setUpdatedBy(group.getAnnouncementUpdatedBy());
        view.setUpdatedByName(resolveNickName(group.getAnnouncementUpdatedBy()));
        view.setUpdatedAt(group.getAnnouncementUpdatedAt());
        view.setUnread(isAnnouncementUnread(group, member));
        ImFederationStore.Room room = federation.findRoom(group.getId());
        view.setCanEdit(canManageGroup(member) && (room == null || !room.isReadOnly() && !room.isDirect() && room.isOwner()));
        return view;
    }

    private static String announcementContent(ImGroup group)
    {
        return Objects.toString(group.getAnnouncement(), "");
    }

    private static boolean isAnnouncementUnread(ImGroup group, ImGroupMember member)
    {
        LocalDateTime updatedAt = group.getAnnouncementUpdatedAt();
        LocalDateTime readAt = member.getAnnouncementReadAt();
        return !announcementContent(group).isEmpty() && updatedAt != null && (readAt == null || readAt.isBefore(updatedAt));
    }

    static boolean canManageGroup(ImGroupMember member)
    {
        return Objects.equals(member.getRole(), ImGroupMember.ROLE_OWNER)
                || Objects.equals(member.getRole(), ImGroupMember.ROLE_ADMIN);
    }

    /** 群成员名录（含已退出成员，历史消息昵称映射与管理抽屉共用）。 */
    public List<ImGroupMemberVO> members(Long userId, Long groupId)
    {
        requireActiveMember(groupId, userId);
        List<ImGroupMemberVO> list = memberMapper.selectMemberList(groupId, userId);
        ImFederationStore.Room room = federation.findRoom(groupId);
        Set<Long> onlineIds = onlineService.onlineUserIds(list.stream().map(ImGroupMemberVO::getUserId).toList());
        List<Long> localIds = list.stream()
                .map(ImGroupMemberVO::getUserId)
                .filter(id -> id != null && id > 0 && !ImFederationStore.isShadowId(id))
                .distinct()
                .toList();
        Map<Long, List<com.lxq.cloud.module.im.group.vo.ImSiteBadge>> localBadges = federation.localSiteBadgesByUsers(localIds);
        list.forEach(item ->
        {
            federation.decorateMember(item);
            if (!ImFederationStore.isShadowId(item.getUserId()))
            {
                List<com.lxq.cloud.module.im.group.vo.ImSiteBadge> badges = localBadges.get(item.getUserId());
                if (badges != null && !badges.isEmpty())
                {
                    item.setSiteBadges(badges);
                }
            }
            boolean localOnline = onlineIds.contains(item.getUserId());
            boolean remoteOnline = item.getFederationId() != null
                    && federation.isRemoteUserOnline(groupId, item.getUserId());
            item.setBot(item.isBot() || room != null && room.isBotAddress(item.getFederationId()));
            item.setOnline(item.isBot() ? !room.archived() && ImGroupMember.STATUS_ACTIVE.equals(item.getStatus())
                    : localOnline || remoteOnline);
            if (item.getNickName() == null || item.getNickName().isBlank())
            {
                item.setNickName("用户" + item.getUserId());
            }
            if (item.getRemark() == null || item.getRemark().isBlank())
            {
                item.setRemark(item.getNickName());
            }
        });
        if (groupBotService != null)
        {
            ImGroupMemberVO botMember = groupBotService.buildVirtualMember(groupId);
            if (botMember != null)
            {
                list = new ArrayList<>(list);
                list.add(botMember);
            }
        }
        return list;
    }

    // ------------------------------------------------------------------
    // 成员管理
    // ------------------------------------------------------------------

    /** 邀请入群：全员可拉（微信模式）。 */
    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public ImGroupVO invite(Long userId, Long groupId, InviteMembersRequest request)
    {
        // 成员变更一律先锁群行（必须是事务第一条语句，后续读取才看得到并发事务已提交的结果）
        groupMapper.lockGroup(groupId);
        ImGroupMember actor = requireActiveMember(groupId, userId);
        ImGroup group = requireActiveGroup(groupId);
        ImFederationStore.Room federatedRoom = federation.findRoom(groupId);
        if (federatedRoom != null && federatedRoom.isDirect())
        {
            throw new ServiceException("跨站私聊无法添加群成员");
        }
        if (federatedRoom != null && !federatedRoom.isOwner())
        {
            throw new ServiceException("仅归属站可以向联邦群添加成员");
        }

        List<Long> candidates = distinctValidMembers(request.getMemberIds(), null)
                .stream().map(ImUserVO::getUserId).toList();
        // 先查后插：在群成员直接短路（否则 ON DUPLICATE 复活语句会误重置其角色与水位）
        long joinWatermark = group.getLastMessageId() == null ? 0L : group.getLastMessageId();
        if (federatedRoom != null)
        {
            joinWatermark = Math.max(joinWatermark, groupMapper.selectJoinWatermark(groupId));
        }
        LocalDateTime now = LocalDateTime.now();
        List<Long> joined = new ArrayList<>(candidates.size());
        for (Long candidateId : candidates)
        {
            ImGroupMember existing = memberMapper.selectMember(groupId, candidateId);
            if (existing != null && ImGroupMember.STATUS_ACTIVE.equals(existing.getStatus()))
            {
                continue;
            }
            joined.add(candidateId);
        }
        if (joined.isEmpty())
        {
            throw new ServiceException("所选用户均已在群中");
        }
        int activeCount = memberMapper.countActiveMembers(groupId);
        if (activeCount + joined.size() > MAX_GROUP_MEMBERS)
        {
            throw new ServiceException("群成员不能超过" + MAX_GROUP_MEMBERS + "人");
        }

        for (Long memberId : joined)
        {
            insertMember(groupId, memberId, ImGroupMember.ROLE_MEMBER, joinWatermark, now);
        }
        groupMapper.adjustMemberCount(groupId, joined.size());
        if (federatedRoom != null && !federatedRoom.archived())
        {
            federation.appendMembers(groupId, userId, joined, false);
        }

        ImGroup refreshed = groupMapper.selectById(groupId);
        List<Long> targets = memberMapper.selectActiveMemberIds(groupId);
        String inviterName = resolveNickName(userId);
        for (Long memberId : joined)
        {
            String memberName = resolveNickName(memberId);
            publishGroupAction(ImGroupEventVO.ACTION_MEMBER_JOINED, refreshed, userId, memberId,
                    memberName, targets);
            recordNotice(groupId, userId, ImGroupNoticeContent.ACTION_MEMBER_JOINED,
                    userId, inviterName, memberId, memberName, null, targets);
            notifyMember(memberId, userId, groupId, "将你拉入群聊「" + refreshed.getGroupName() + "」");
        }
        return toGroupVO(refreshed, actor);
    }

    /** 移出成员：仅群主（管理员无踢人权，2026-09-11 矩阵收缩）。 */
    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public void removeMember(Long userId, Long groupId, Long targetUserId)
    {
        groupMapper.lockGroup(groupId);
        ImGroupMember actor = requireActiveMember(groupId, userId);
        ImFederationStore.Room room = requireLocalGroupManagement(groupId);
        requireMembershipAuthority(room);
        ImGroup group = requireActiveGroup(groupId);
        if (Objects.equals(userId, targetUserId))
        {
            throw new ServiceException("不能移出自己，如需离开请使用退出群聊");
        }
        if (ImGroupMember.ROLE_OWNER != actor.getRole())
        {
            throw new ServiceException("仅群主可以移出成员");
        }
        ImGroupMember target = memberMapper.selectMember(groupId, targetUserId);
        if (target == null || !ImGroupMember.STATUS_ACTIVE.equals(target.getStatus()))
        {
            throw new ServiceException("该成员不在群中");
        }
        if (ImGroupMember.ROLE_OWNER == target.getRole())
        {
            throw new ServiceException("不能移出群主");
        }

        exitAndCount(groupId, targetUserId);
        if (room != null && !room.archived())
        {
            federation.appendGovernance(groupId, userId, targetUserId, "kick", null);
        }

        ImGroup refreshed = groupMapper.selectById(groupId);
        // 推送目标 = 剩余在群成员 + 被踢者本人（被踢者收到后本地移除会话）
        List<Long> targets = new ArrayList<>(activeMemberIds(groupId));
        if (!ImFederationStore.isShadowId(targetUserId))
        {
            targets.add(targetUserId);
        }
        String targetName = resolveNickName(targetUserId);
        publishGroupAction(ImGroupEventVO.ACTION_MEMBER_REMOVED, refreshed, userId, targetUserId,
                targetName, targets);
        recordNotice(groupId, userId, ImGroupNoticeContent.ACTION_MEMBER_REMOVED,
                userId, resolveNickName(userId), targetUserId, targetName, null, activeMemberIds(groupId));
        notifyMember(targetUserId, userId, groupId, "将你移出群聊「" + group.getGroupName() + "」");
    }

    /** 设置管理员：仅群主（管理员无任命权，2026-09-11 矩阵收缩）。 */
    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public void grantAdmin(Long userId, Long groupId, Long targetUserId)
    {
        changeAdminRole(userId, groupId, targetUserId, ImGroupMember.ROLE_ADMIN);
    }

    /** 取消管理员：仅群主。 */
    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public void revokeAdmin(Long userId, Long groupId, Long targetUserId)
    {
        changeAdminRole(userId, groupId, targetUserId, ImGroupMember.ROLE_MEMBER);
    }

    private void changeAdminRole(Long userId, Long groupId, Long targetUserId, int newRole)
    {
        groupMapper.lockGroup(groupId);
        ImGroupMember actor = requireActiveMember(groupId, userId);
        ImFederationStore.Room room = requireLocalGroupManagement(groupId);
        requireMembershipAuthority(room);
        ImGroup group = requireActiveGroup(groupId);
        if (ImGroupMember.ROLE_OWNER != actor.getRole())
        {
            throw new ServiceException("仅群主可以调整管理员");
        }
        if (Objects.equals(userId, targetUserId))
        {
            throw new ServiceException("不能调整自己的群主身份");
        }
        ImGroupMember target = memberMapper.selectMember(groupId, targetUserId);
        if (target == null || !ImGroupMember.STATUS_ACTIVE.equals(target.getStatus()))
        {
            throw new ServiceException("该成员不在群中");
        }
        if (ImGroupMember.ROLE_OWNER == target.getRole())
        {
            throw new ServiceException("不能调整群主的角色");
        }
        boolean toAdmin = newRole == ImGroupMember.ROLE_ADMIN;
        if (target.getRole() == newRole)
        {
            throw new ServiceException(toAdmin ? "该成员已是管理员" : "该成员不是管理员");
        }

        target.setRole(newRole);
        target.setUpdateTime(LocalDateTime.now());
        memberMapper.updateById(target);
        if (room != null && !room.archived())
        {
            federation.appendGovernance(groupId, userId, targetUserId, "role", newRole);
        }

        List<Long> targets = activeMemberIds(groupId);
        String targetName = resolveNickName(targetUserId);
        publishGroupAction(toAdmin ? ImGroupEventVO.ACTION_ADMIN_GRANTED : ImGroupEventVO.ACTION_ADMIN_REVOKED,
                group, userId, targetUserId, targetName, targets);
        recordNotice(groupId, userId,
                toAdmin ? ImGroupNoticeContent.ACTION_ADMIN_GRANTED : ImGroupNoticeContent.ACTION_ADMIN_REVOKED,
                userId, resolveNickName(userId), targetUserId, targetName, null, targets);
        notifyMember(targetUserId, userId, groupId, toAdmin
                ? "将你设为群聊「" + group.getGroupName() + "」的管理员"
                : "取消了你在群聊「" + group.getGroupName() + "」的管理员身份");
    }

    /**
     * 禁言/解除禁言（2026-09-11 新增）：群主+管理员可操作。
     * 群主可禁言任意非群主成员；管理员只能禁言普通成员（管理员间互不禁言）。
     * 被禁言者由 ImGroupMessageService.send 拦截发消息。
     */
    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public void mute(Long userId, Long groupId, Long targetUserId, boolean mute)
    {
        mute(userId, groupId, targetUserId, mute, 0, null);
    }

    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public void mute(Long userId, Long groupId, Long targetUserId, boolean mute, int minutes, String reason)
    {
        if (minutes != 0 && minutes != 10 && minutes != 60 && minutes != 1440)
        {
            throw new ServiceException("禁言时长无效");
        }
        reason = mute && reason != null && !reason.isBlank() ? reason.strip() : null;
        if (reason != null && reason.length() > 200)
        {
            throw new ServiceException("禁言原因最多 200 字");
        }
        groupMapper.lockGroup(groupId);
        ImGroupMember actor = requireActiveMember(groupId, userId);
        ImFederationStore.Room room = requireLocalGroupManagement(groupId);
        ImGroup group = requireActiveGroup(groupId);
        if (ImGroupMember.ROLE_MEMBER == actor.getRole())
        {
            throw new ServiceException("仅群主和管理员可以禁言成员");
        }
        if (Objects.equals(userId, targetUserId))
        {
            throw new ServiceException("不能对自己进行禁言操作");
        }
        ImGroupMember target = memberMapper.selectMember(groupId, targetUserId);
        if (target == null || !ImGroupMember.STATUS_ACTIVE.equals(target.getStatus()))
        {
            throw new ServiceException("该成员不在群中");
        }
        if (ImFederationStore.isShadowId(targetUserId))
        {
            requireMembershipAuthority(room);
        }
        if (ImGroupMember.ROLE_OWNER == target.getRole())
        {
            throw new ServiceException("不能禁言群主");
        }
        if (ImGroupMember.ROLE_ADMIN == actor.getRole() && ImGroupMember.ROLE_MEMBER != target.getRole())
        {
            throw new ServiceException("管理员只能禁言普通成员");
        }
        if (Boolean.valueOf(mute).equals(target.getMuted()))
        {
            throw new ServiceException(mute ? "该成员已被禁言" : "该成员未被禁言");
        }

        LocalDateTime until = mute && minutes > 0 ? LocalDateTime.now().plusMinutes(minutes) : null;
        if (until == null && reason == null)
        {
            memberMapper.updateMuted(groupId, targetUserId, mute);
        }
        else
        {
            memberMapper.updateMuteDetails(groupId, targetUserId, mute, until, reason);
        }
        if (room != null && room.isOwner() && !room.archived())
        {
            federation.appendGovernance(groupId, userId, targetUserId, mute ? "mute" : "unmute", null, until, reason);
        }

        List<Long> targets = activeMemberIds(groupId);
        String targetName = resolveNickName(targetUserId);
        publishGroupAction(mute ? ImGroupEventVO.ACTION_MEMBER_MUTED : ImGroupEventVO.ACTION_MEMBER_UNMUTED,
                group, userId, targetUserId, targetName, targets);
        recordNotice(groupId, userId,
                mute ? ImGroupNoticeContent.ACTION_MEMBER_MUTED : ImGroupNoticeContent.ACTION_MEMBER_UNMUTED,
                userId, resolveNickName(userId), targetUserId, targetName, null, targets);
        notifyMember(targetUserId, userId, groupId, mute
                ? "将你在群聊「" + group.getGroupName() + "」禁言"
                : "解除了你在群聊「" + group.getGroupName() + "」的禁言");
    }

    // ------------------------------------------------------------------
    // 本人群昵称
    // ------------------------------------------------------------------

    /**
     * 更新本人的群昵称（仅能改自己，群主/管理员无权代改）。
     * 变更后推 member_identity_updated 事件让全员成员名录缓存失效（多端同步）。
     */
    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public ImGroupMemberVO updateMyIdentity(Long userId, Long groupId, UpdateGroupIdentityRequest request)
    {
        groupMapper.lockGroup(groupId);
        ImGroupMember member = requireActiveMember(groupId, userId);
        requireLocalGroupManagement(groupId);
        if (request == null || !request.hasGroupNickname())
        {
            return toMemberIdentityVO(member);
        }

        String nickname = normalizeGroupNickname(request.getGroupNickname());
        if (nickname.equals(member.getGroupNickname()))
        {
            return toMemberIdentityVO(member);
        }

        ImGroup group = requireActiveGroup(groupId);
        memberMapper.updateGroupNickname(groupId, userId, nickname);
        member.setGroupNickname(nickname);
        List<Long> targets = activeMemberIds(groupId);
        publishGroupAction(ImGroupEventVO.ACTION_MEMBER_IDENTITY_UPDATED, group, userId, userId,
                nickname.isBlank() ? null : nickname, targets);
        recordNotice(groupId, userId, ImGroupNoticeContent.ACTION_MEMBER_NICKNAME_UPDATED,
                userId, resolveNickName(userId), userId, resolveNickName(userId), nickname, targets);
        return toMemberIdentityVO(member);
    }

    private ImGroupMemberVO toMemberIdentityVO(ImGroupMember member)
    {
        ImGroupMemberVO view = new ImGroupMemberVO();
        view.setUserId(member.getUserId());
        view.setGroupNickname(member.getGroupNickname() == null ? "" : member.getGroupNickname());
        view.setRole(member.getRole());
        view.setStatus(member.getStatus());
        return view;
    }

    /** 群昵称归一化：strip、上限 30 字符、NUL 拦截；空串/null 统一为空串（清除）。 */
    private String normalizeGroupNickname(String nickname)
    {
        if (nickname == null)
        {
            return "";
        }
        String value = nickname.strip();
        if (value.length() > GROUP_NICKNAME_MAX)
        {
            throw new ServiceException("群昵称不能超过" + GROUP_NICKNAME_MAX + "个字符");
        }
        if (value.indexOf('\0') >= 0)
        {
            throw new ServiceException("群昵称包含非法字符");
        }
        return value;
    }

    // ------------------------------------------------------------------
    // 群信息 / 解散 / 退群
    // ------------------------------------------------------------------

    /** 群主和管理员可以修改群名和群头像。 */
    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public ImGroupVO updateGroup(Long userId, Long groupId, UpdateGroupRequest request)
    {
        groupMapper.lockGroup(groupId);
        ImGroupMember actor = requireActiveMember(groupId, userId);
        requireLocalGroupManagement(groupId);
        if (ImGroupMember.ROLE_OWNER != actor.getRole() && ImGroupMember.ROLE_ADMIN != actor.getRole())
        {
            throw new ServiceException("仅群主和管理员可以修改群信息");
        }
        boolean nameProvided = request.getName() != null;
        boolean avatarProvided = request.getAvatar() != null;
        ImGroup group = requireActiveGroup(groupId);
        if (!nameProvided && !avatarProvided)
        {
            throw new ServiceException("没有需要修改的内容");
        }

        String name = nameProvided ? normalizeGroupName(request.getName()) : group.getGroupName();
        String avatar = avatarProvided ? normalizeAvatar(request.getAvatar()) : group.getGroupAvatar();
        List<Long> targets = activeMemberIds(groupId);
        if (nameProvided && !name.equals(group.getGroupName()))
        {
            group.setGroupName(name);
            publishGroupAction(ImGroupEventVO.ACTION_RENAMED, group, userId, null, null, targets);
            recordNotice(groupId, userId, ImGroupNoticeContent.ACTION_RENAMED,
                    userId, resolveNickName(userId), null, null, name, targets);
        }
        if (avatarProvided && !avatar.equals(group.getGroupAvatar()))
        {
            group.setGroupAvatar(avatar);
            publishGroupAction(ImGroupEventVO.ACTION_AVATAR_UPDATED, group, userId, null, null, targets);
            recordNotice(groupId, userId, ImGroupNoticeContent.ACTION_AVATAR_UPDATED,
                    userId, resolveNickName(userId), null, null, null, targets);
        }
        group.setUpdateTime(LocalDateTime.now());
        groupMapper.updateById(group);
        return toGroupVO(group, actor);
    }

    /** 解散群：仅群主（管理员无解散权，2026-09-11 矩阵收缩）。群与成员全部软删，后台审计保留可查。 */
    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public void dissolve(Long userId, Long groupId)
    {
        groupMapper.lockGroup(groupId);
        ImGroupMember actor = requireActiveMember(groupId, userId);
        ImFederationStore.Room room = requireLocalGroupManagement(groupId);
        requireMembershipAuthority(room);
        if (ImGroupMember.ROLE_OWNER != actor.getRole())
        {
            throw new ServiceException("仅群主可以解散群聊");
        }
        ImGroup group = requireActiveGroup(groupId);

        // 先快照推送目标：解散后成员行已软删，AFTER_COMMIT 阶段现查会查空
        List<Long> targets = activeMemberIds(groupId);
        if (room != null && !room.archived())
        {
            federation.disable(groupId, userId);
        }

        LocalDateTime now = LocalDateTime.now();
        group.setStatus(ImGroup.STATUS_DISSOLVED);
        group.setUpdateTime(now);
        groupMapper.updateById(group);
        ImGroupMember exitUpdate = new ImGroupMember();
        exitUpdate.setStatus(ImGroupMember.STATUS_LEFT);
        exitUpdate.setUpdateTime(now);
        memberMapper.update(exitUpdate, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<ImGroupMember>()
                .eq(ImGroupMember::getGroupId, groupId)
                .eq(ImGroupMember::getStatus, ImGroupMember.STATUS_ACTIVE));

        publishGroupAction(ImGroupEventVO.ACTION_DISSOLVED, group, userId, null, null, targets);
        targets.stream()
                .filter(targetId -> !Objects.equals(targetId, userId))
                .forEach(targetId -> notifyMember(targetId, userId, groupId,
                        "解散了群聊「" + group.getGroupName() + "」"));
    }

    /**
     * 退出群聊：普通成员/管理员直接退；群主退群自动转让
     * （管理员中最早入群者优先 → 最早入群普通成员 → 群里只剩群主时直接解散）。
     */
    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public void leave(Long userId, Long groupId)
    {
        groupMapper.lockGroup(groupId);
        ImGroupMember actor = requireActiveMember(groupId, userId);
        ImGroup group = requireActiveGroup(groupId);
        ImFederationStore.Room federatedRoom = federation.findRoom(groupId);
        if (federatedRoom != null && federatedRoom.isDirect())
        {
            throw new ServiceException("跨站私聊请从会话列表隐藏");
        }
        if (federatedRoom != null && !federatedRoom.isClosedOwner())
        {
            if (ImGroupMember.ROLE_OWNER == actor.getRole())
            {
                throw new ServiceException("联邦群的群主不能直接退群");
            }
            if (!federatedRoom.archived())
            {
                federation.appendMembers(groupId, userId, List.of(userId), true);
            }
        }

        if (ImGroupMember.ROLE_OWNER != actor.getRole())
        {
            exitAndCount(groupId, userId);
            ImGroup refreshed = groupMapper.selectById(groupId);
            List<Long> remaining = activeMemberIds(groupId);
            List<Long> targets = new ArrayList<>(memberMapper.selectActiveMemberIds(groupId));
            targets.add(userId);
            String leaverName = resolveNickName(userId);
            publishGroupAction(ImGroupEventVO.ACTION_MEMBER_LEFT, refreshed, userId, userId,
                    leaverName, targets);
            recordNotice(groupId, userId, ImGroupNoticeContent.ACTION_MEMBER_LEFT,
                    userId, leaverName, userId, leaverName, null, remaining);
            return;
        }

        ImGroupMember candidate = memberMapper.selectOwnerTransferCandidate(groupId, userId);
        if (candidate == null)
        {
            // 群里只剩群主：退群即解散（无其他人可通知，只推本人多端清除会话）
            group.setStatus(ImGroup.STATUS_DISSOLVED);
            group.setUpdateTime(LocalDateTime.now());
            groupMapper.updateById(group);
            memberMapper.exitMember(groupId, userId);
            publishGroupAction(ImGroupEventVO.ACTION_DISSOLVED, group, userId, null, null, List.of(userId));
            return;
        }

        // 转让：候选人升任群主，原群主退群
        candidate.setRole(ImGroupMember.ROLE_OWNER);
        candidate.setUpdateTime(LocalDateTime.now());
        memberMapper.updateById(candidate);
        group.setOwnerId(candidate.getUserId());
        group.setUpdateTime(LocalDateTime.now());
        groupMapper.updateById(group);
        exitAndCount(groupId, userId);

        ImGroup refreshed = groupMapper.selectById(groupId);
        List<Long> remaining = activeMemberIds(groupId);
        List<Long> targets = new ArrayList<>(memberMapper.selectActiveMemberIds(groupId));
        targets.add(userId);
        String candidateName = resolveNickName(candidate.getUserId());
        String leaverName = resolveNickName(userId);
        publishGroupAction(ImGroupEventVO.ACTION_OWNER_TRANSFERRED, refreshed, userId,
                candidate.getUserId(), candidateName, targets);
        publishGroupAction(ImGroupEventVO.ACTION_MEMBER_LEFT, refreshed, userId, userId,
                leaverName, targets);
        recordNotice(groupId, userId, ImGroupNoticeContent.ACTION_OWNER_TRANSFERRED,
                userId, leaverName, candidate.getUserId(), candidateName, null, remaining);
        recordNotice(groupId, userId, ImGroupNoticeContent.ACTION_MEMBER_LEFT,
                userId, leaverName, userId, leaverName, null, remaining);
        notifyMember(candidate.getUserId(), userId, groupId,
                "退出群聊「" + group.getGroupName() + "」，群主已转让给你");
    }

    // ------------------------------------------------------------------
    // 供消息服务复用的校验
    // ------------------------------------------------------------------

    /** 校验群存续且本人在群，返回成员行；群消息读写/撤回等所有群操作的第一道闸。 */
    private void recordNotice(Long groupId, Long senderId, String action,
                              Long actorId, String actorName,
                              Long targetId, String targetName,
                              String detail, List<Long> recipients)
    {
        if (noticeRecorder == null)
        {
            return;
        }
        noticeRecorder.record(groupId, senderId, action, actorId, actorName, targetId, targetName, detail, recipients);
    }

    public ImGroupMember requireActiveMember(Long groupId, Long userId)
    {
        if (groupId == null || groupId <= 0)
        {
            throw new ServiceException("群ID不合法");
        }
        if (userId == null)
        {
            throw new ServiceException("登录状态无效");
        }
        requireActiveGroup(groupId);
        ImGroupMember member = memberMapper.selectMember(groupId, userId);
        if (member == null || !ImGroupMember.STATUS_ACTIVE.equals(member.getStatus()))
        {
            throw new ServiceException("你不在该群中或群已解散");
        }
        return member;
    }

    /** 在群成员ID快照（群消息推送目标用）。 */
    public List<Long> activeMemberIds(Long groupId)
    {
        return memberMapper.selectActiveMemberIds(groupId).stream()
                .filter(id -> !ImFederationStore.isShadowId(id))
                .toList();
    }

    void syncPin(ImFederationStore.Room room, long userId, long messageId, boolean pinned)
    {
        if (room == null || room.archived()) return;
        if (room.isOwner() == ImFederationStore.isShadowId(userId))
            throw new ServiceException("群置顶由归属站管理");
        if (room.isOwner()) federation.appendPin(room, userId, messageId, pinned);
    }

    public ImFederationStore.Room requireLocalGroupManagement(Long groupId)
    {
        ImFederationStore.Room room = federation.findRoom(groupId);
        if (room != null && room.isReadOnly())
        {
            throw new ServiceException("该联邦群已归档，只能查看历史消息");
        }
        if (room != null && room.isDirect())
        {
            throw new ServiceException("跨站私聊不支持群管理操作");
        }
        return room;
    }

    private void requireMembershipAuthority(ImFederationStore.Room room)
    {
        if (room != null && !room.isOwner())
        {
            throw new ServiceException("仅归属站可以管理联邦群成员");
        }
    }

    private ImGroup requireActiveGroup(Long groupId)
    {
        ImGroup group = groupMapper.selectById(groupId);
        if (group == null || !"0".equals(group.getDelFlag())
                || !ImGroup.STATUS_NORMAL.equals(group.getStatus()))
        {
            throw new ServiceException("群聊不存在或已解散");
        }
        return group;
    }

    // ------------------------------------------------------------------
    // 内部工具
    // ------------------------------------------------------------------

    /** 软删成员并按实际变更行数调整成员数（防重复扣减把冗余计数扣成与实际不符） */
    private void exitAndCount(Long groupId, Long userId)
    {
        if (memberMapper.exitMember(groupId, userId) != 1)
        {
            throw new ServiceException("该成员已不在群中");
        }
        groupMapper.adjustMemberCount(groupId, -1);
    }

    private void insertMember(Long groupId, Long userId, int role, long joinWatermark, LocalDateTime now)
    {
        ImGroupMember member = new ImGroupMember();
        member.setGroupId(groupId);
        member.setUserId(userId);
        member.setRole(role);
        member.setJoinMessageId(joinWatermark);
        member.setLastReadMessageId(joinWatermark);
        member.setUnreadCount(0);
        member.setJoinTime(now);
        member.setStatus(ImGroupMember.STATUS_ACTIVE);
        member.setCreateTime(now);
        member.setUpdateTime(now);
        memberMapper.insertOrRejoin(member);
    }

    /** 群事件推送：组装载荷并发 Spring 事件（AFTER_COMMIT 经 Redis 逐目标投递）。 */
    private void publishGroupAction(String action, ImGroup group, Long actorUserId,
                                    Long memberUserId, String memberNickName, List<Long> targets)
    {
        ImGroupEventVO payload = new ImGroupEventVO();
        payload.setGroupId(group.getId());
        payload.setAction(action);
        payload.setActorUserId(actorUserId);
        payload.setActorNickName(resolveNickName(actorUserId));
        payload.setMemberUserId(memberUserId);
        payload.setMemberNickName(memberNickName);
        payload.setGroupName(group.getGroupName());
        payload.setGroupAvatar(group.getGroupAvatar());
        payload.setMemberCount(group.getMemberCount());
        payload.setTime(LocalDateTime.now());
        eventPublisher.publishEvent(new ImGroupActionEvent(payload, targets));
    }

    /** 站内通知埋点：逐人一条 UserModifiedEvent（actor==target 由 NotifyEventListener 集中过滤）。 */
    private void notifyMember(Long targetUserId, Long actorUserId, Long groupId, String detail)
    {
        if (ImFederationStore.isShadowId(targetUserId))
        {
            return;
        }
        eventPublisher.publishEvent(UserModifiedEvent.of(actorUserId, targetUserId,
                UserModifiedEvent.DOMAIN_IM_GROUP, groupId, detail));
    }

    public String resolveNickName(Long userId)
    {
        if (userId != null && ImFederationStore.isShadowId(userId))
        {
            ImGroupMemberVO shadow = new ImGroupMemberVO();
            shadow.setUserId(userId);
            federation.decorateMember(shadow);
            if (shadow.getNickName() != null)
            {
                return shadow.getNickName();
            }
        }
        return nickNameOf(userId, findAvailableUser(userId));
    }

    ImUserVO findAvailableUser(Long userId)
    {
        return userId == null ? null : userMapper.selectAvailableUserById(userId);
    }

    static String nickNameOf(Long userId, ImUserVO user)
    {
        if (userId == null)
        {
            return null;
        }
        return user != null && user.getNickName() != null && !user.getNickName().isBlank()
                ? user.getNickName() : "用户" + userId;
    }

    /** 去重 + 去非法 + 去排除项 + 逐个校验账号可用，保持入参顺序（返回用户 VO 供头像等信息复用）。 */
    private List<ImUserVO> distinctValidMembers(List<Long> memberIds, Long excludeUserId)
    {
        if (memberIds == null)
        {
            return List.of();
        }
        Set<Long> distinct = new LinkedHashSet<>();
        for (Long memberId : memberIds)
        {
            if (memberId == null || memberId <= 0 || Objects.equals(memberId, excludeUserId))
            {
                continue;
            }
            distinct.add(memberId);
        }
        List<ImUserVO> valid = new ArrayList<>(distinct.size());
        for (Long memberId : distinct)
        {
            ImUserVO user = userMapper.selectAvailableUserById(memberId);
            if (user == null)
            {
                throw new ServiceException("用户 " + memberId + " 不存在或账号不可用");
            }
            if (user.isBot())
            {
                continue;
            }
            valid.add(user);
        }
        return valid;
    }

    private String normalizeGroupName(String name)
    {
        if (name == null || name.strip().isEmpty())
        {
            throw new ServiceException("群名称不能为空");
        }
        String value = name.strip();
        if (value.length() > GROUP_NAME_MAX)
        {
            throw new ServiceException("群名称不能超过" + GROUP_NAME_MAX + "个字符");
        }
        if (value.indexOf('\0') >= 0)
        {
            throw new ServiceException("群名称包含非法字符");
        }
        return value;
    }

    private String normalizeAvatar(String avatar)
    {
        if (avatar == null || avatar.isBlank())
        {
            return "";
        }
        String value = avatar.strip();
        if (!GROUP_AVATAR_PATTERN.matcher(value).matches())
        {
            throw new ServiceException("群头像地址不合法");
        }
        // /file/statics/... 归一为 /statics/...（与 sys_user.avatar 同形，AppAvatar 直接可显）
        return value.startsWith("/file/") ? value.substring("/file".length()) : value;
    }

    private ImGroupVO toGroupVO(ImGroup group, ImGroupMember member)
    {
        ImGroupVO view = new ImGroupVO();
        view.setGroupId(group.getId());
        view.setGroupName(group.getGroupName());
        view.setGroupAvatar(group.getGroupAvatar());
        view.setOwnerId(group.getOwnerId());
        view.setMemberCount(group.getMemberCount());
        view.setMyRole(member.getRole());
        ImFederationStore.Room federatedRoom = federation.findRoom(group.getId());
        if (federatedRoom != null || federationControl.available())
        {
            view.setFederation(federationView(member.getUserId(), member.getRole(), federatedRoom));
        }
        view.setAnnouncement(announcementContent(group));
        view.setAnnouncementUpdatedBy(group.getAnnouncementUpdatedBy());
        view.setAnnouncementUpdatedByName(resolveNickName(group.getAnnouncementUpdatedBy()));
        view.setAnnouncementUpdatedAt(group.getAnnouncementUpdatedAt());
        view.setAnnouncementUnread(isAnnouncementUnread(group, member));
        view.setCreateTime(group.getCreateTime());
        return view;
    }
}
