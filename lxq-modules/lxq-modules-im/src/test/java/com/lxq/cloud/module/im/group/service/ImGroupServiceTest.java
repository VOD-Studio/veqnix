package com.lxq.cloud.module.im.group.service;

import com.lxq.cloud.module.im.federation.ImFederationStore;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.im.event.ImConversationPinChangedEvent;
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
import com.lxq.cloud.module.im.group.vo.ImGroupEventVO;
import com.lxq.cloud.module.im.group.vo.ImGroupVO;
import com.lxq.cloud.module.im.group.vo.ImMentionVO;
import com.lxq.cloud.module.im.mapper.ImUserMapper;
import com.lxq.cloud.module.im.service.ImMessageContentValidator;
import com.lxq.cloud.module.im.service.ImOnlineService;
import com.lxq.cloud.module.im.vo.ImConversationPinVO;
import com.lxq.cloud.module.im.vo.ImUserVO;
import com.lxq.common.core.event.UserModifiedEvent;
import com.lxq.common.core.exception.ServiceException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 群聊管理核心事务的单元测试：建群落库、邀请幂等、权限矩阵、群主退群转让与解散。
 */
@ExtendWith(MockitoExtension.class)
class ImGroupServiceTest
{
    @Mock
    private ImFederationStore federation;

    @Mock
    private ImFederationControlClient federationControl;
    @Mock
    private ImGroupMapper groupMapper;

    @Mock
    private ImGroupMemberMapper memberMapper;

    @Mock
    private ImUserMapper userMapper;

    @Mock
    private ImOnlineService onlineService;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @Spy
    private ImMessageContentValidator contentValidator = new ImMessageContentValidator(new ObjectMapper());

    @InjectMocks
    private ImGroupService groupService;

    @Test
    void shouldDenyAnnouncementEditingToOrdinaryMember()
    {
        stubActiveGroup(10L, "项目组", 1L);
        stubMember(10L, 3L, ImGroupMember.ROLE_MEMBER, ImGroupMember.STATUS_ACTIVE);

        assertThatThrownBy(() -> groupService.updateAnnouncement(3L, 10L, "群公告"))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("仅群主和管理员");
        assertThat(groupService.getAnnouncement(3L, 10L).isCanEdit()).isFalse();
        verify(groupMapper, never()).updateAnnouncement(any(), any(), any(), any());
        verify(eventPublisher, never()).publishEvent(any());
    }

    @Test
    void shouldAllowOwnerAndAdminToEditAndClearAnnouncementWithoutMarkingTheEditorUnread()
    {
        ImGroup group = activeGroup(10L, "项目组", 1L);
        group.setAnnouncementUpdatedAt(LocalDateTime.of(2099, 1, 1, 0, 0));
        when(groupMapper.selectById(10L)).thenReturn(group);
        stubMember(10L, 1L, ImGroupMember.ROLE_OWNER, ImGroupMember.STATUS_ACTIVE);
        stubMember(10L, 2L, ImGroupMember.ROLE_ADMIN, ImGroupMember.STATUS_ACTIVE);
        stubMember(10L, 3L, ImGroupMember.ROLE_MEMBER, ImGroupMember.STATUS_ACTIVE);
        when(memberMapper.selectActiveMemberIds(10L)).thenReturn(List.of(1L, 2L, 3L));
        ImUserVO owner = new ImUserVO();
        owner.setNickName("群主");
        when(userMapper.selectAvailableUserById(1L)).thenReturn(owner);

        ImGroupAnnouncementVO saved = groupService.updateAnnouncement(1L, 10L, "  新版公告\n正文  ");

        assertThat(saved.getContent()).isEqualTo("新版公告\n正文");
        assertThat(saved.getUpdatedAt()).isEqualTo(LocalDateTime.of(2099, 1, 1, 0, 0, 0, 1_000_000));
        assertThat(saved.getUpdatedByName()).isEqualTo("群主");
        assertThat(saved.isCanEdit()).isTrue();
        assertThat(saved.isUnread()).isFalse();
        assertThat(groupService.getGroup(3L, 10L).isAnnouncementUnread()).isTrue();

        ImGroupAnnouncementVO cleared = groupService.updateAnnouncement(2L, 10L, " \n ");

        assertThat(cleared.getContent()).isEmpty();
        assertThat(cleared.getUpdatedAt()).isAfter(saved.getUpdatedAt());
        assertThat(cleared.isCanEdit()).isTrue();
        assertThat(groupService.getGroup(3L, 10L).isAnnouncementUnread()).isFalse();
        verify(memberMapper).markAnnouncementRead(10L, 1L, saved.getUpdatedAt());
        verify(memberMapper).markAnnouncementRead(10L, 2L, cleared.getUpdatedAt());

        ArgumentCaptor<ImGroupActionEvent> events = ArgumentCaptor.forClass(ImGroupActionEvent.class);
        verify(eventPublisher, times(2)).publishEvent(events.capture());
        ImGroupActionEvent saveEvent = events.getAllValues().get(0);
        assertThat(saveEvent.targetUserIds()).containsExactly(1L, 2L, 3L);
        assertThat(saveEvent.payload().getAction()).isEqualTo("announcement_updated");
        assertThat(saveEvent.payload().getAnnouncement()).isEqualTo("新版公告\n正文");
        assertThat(events.getAllValues().get(1).payload().getAnnouncement()).isEmpty();
    }

    @Test
    void shouldRejectOverLimitAndNotPublishAnIdenticalAnnouncement()
    {
        ImGroup group = activeGroup(10L, "项目组", 1L);
        group.setAnnouncement("文".repeat(2000));
        group.setAnnouncementUpdatedAt(LocalDateTime.of(2026, 1, 1, 0, 0));
        when(groupMapper.selectById(10L)).thenReturn(group);
        stubMember(10L, 1L, ImGroupMember.ROLE_OWNER, ImGroupMember.STATUS_ACTIVE);

        assertThatThrownBy(() -> groupService.updateAnnouncement(1L, 10L, "文".repeat(2001)))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("2000 字");
        assertThat(groupService.updateAnnouncement(1L, 10L, " " + group.getAnnouncement()).getUpdatedAt())
                .isEqualTo(LocalDateTime.of(2026, 1, 1, 0, 0));
        verify(groupMapper, never()).updateAnnouncement(any(), any(), any(), any());
        verify(eventPublisher, never()).publishEvent(any());
    }

    @Test
    void shouldLetNewMemberReadOnlyTheOpenedAnnouncementVersion()
    {
        LocalDateTime first = LocalDateTime.of(2026, 1, 1, 0, 0);
        LocalDateTime second = first.plusSeconds(1);
        ImGroup group = activeGroup(10L, "项目组", 1L);
        group.setAnnouncement("入群须知");
        group.setAnnouncementUpdatedAt(first);
        group.setLastMessageId(999L);
        when(groupMapper.selectById(10L)).thenReturn(group);
        ImGroupMember reader = stubMember(10L, 3L, ImGroupMember.ROLE_MEMBER, ImGroupMember.STATUS_ACTIVE);
        reader.setJoinMessageId(999L);
        when(memberMapper.markAnnouncementRead(10L, 3L, first)).thenAnswer(invocation -> {
            reader.setAnnouncementReadAt(first);
            return 1;
        });
        when(memberMapper.markAnnouncementRead(10L, 3L, second)).thenAnswer(invocation -> {
            reader.setAnnouncementReadAt(invocation.getArgument(2));
            return 1;
        });

        ImGroupAnnouncementVO opened = groupService.getAnnouncement(3L, 10L);
        assertThat(opened.getContent()).isEqualTo("入群须知");
        assertThat(opened.isUnread()).isTrue();
        groupService.markAnnouncementRead(3L, 10L);
        assertThat(groupService.getAnnouncement(3L, 10L).isUnread()).isFalse();
        group.setAnnouncement("新版入群须知");
        group.setAnnouncementUpdatedAt(second);

        groupService.markAnnouncementRead(3L, 10L, opened.getUpdatedAt());
        assertThat(groupService.getAnnouncement(3L, 10L).isUnread()).isTrue();

        groupService.markAnnouncementRead(3L, 10L, second);
        groupService.markAnnouncementRead(3L, 10L);
        assertThat(groupService.getAnnouncement(3L, 10L).isUnread()).isFalse();
        verify(memberMapper).markAnnouncementRead(10L, 3L, second);
        verify(memberMapper).markAnnouncementRead(10L, 3L, first);
        verify(eventPublisher, never()).publishEvent(any());
    }

    @Test
    void onlyActiveMembersCanChangeTheirOwnHeaderVisibility()
    {
        ImGroup group = new ImGroup();
        group.setStatus(ImGroup.STATUS_NORMAL);
        group.setDelFlag("0");
        when(groupMapper.selectById(10L)).thenReturn(group);
        ImGroupMember member = new ImGroupMember();
        member.setStatus(ImGroupMember.STATUS_ACTIVE);
        when(memberMapper.selectMember(10L, 3L)).thenReturn(member);

        groupService.updateHeaderVisibility(3L, 10L, true, null);
        verify(memberMapper).updateHeaderVisibility(10L, 3L, true, null);
        member.setStatus(ImGroupMember.STATUS_LEFT);
        assertThatThrownBy(() -> groupService.updateHeaderVisibility(3L, 10L, null, false))
                .isInstanceOf(ServiceException.class);
        verify(memberMapper, never()).updateHeaderVisibility(10L, 3L, null, false);
        verify(eventPublisher, never()).publishEvent(any());
    }

    @Test
    void unpinOnlyNotifiesTheCurrentMember()
    {
        ImGroup group = new ImGroup();
        group.setStatus(ImGroup.STATUS_NORMAL);
        group.setDelFlag("0");
        when(groupMapper.selectById(10L)).thenReturn(group);
        ImGroupMember member = new ImGroupMember();
        member.setStatus(ImGroupMember.STATUS_ACTIVE);
        when(memberMapper.selectMember(10L, 3L)).thenReturn(member);
        ImGroupConversationVO view = new ImGroupConversationVO();
        view.setGroupId(10L);
        when(groupMapper.selectGroupConversation(3L, 10L)).thenReturn(view);
        when(memberMapper.setConversationPinned(10L, 3L, false)).thenReturn(1);

        assertThat(groupService.setPinned(3L, 10L, false).getPinnedAt()).isNull();

        verify(eventPublisher).publishEvent(new ImConversationPinChangedEvent(3L,
                new ImConversationPinVO(null, 10L, null)));
    }

    @Test
    void rejectsPinningAGroupAfterLeavingIt()
    {
        ImGroup group = new ImGroup();
        group.setStatus(ImGroup.STATUS_NORMAL);
        group.setDelFlag("0");
        when(groupMapper.selectById(10L)).thenReturn(group);
        ImGroupMember member = new ImGroupMember();
        member.setStatus(ImGroupMember.STATUS_LEFT);
        when(memberMapper.selectMember(10L, 3L)).thenReturn(member);

        assertThatThrownBy(() -> groupService.setPinned(3L, 10L, true))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("不在该群中");
        verify(memberMapper, never()).setConversationPinned(10L, 3L, true);
    }

    @Test
    void shouldCreateGroupWithOwnerAndInitialMembers()
    {
        CreateGroupRequest request = new CreateGroupRequest();
        request.setName("  项目组  ");
        request.setMemberIds(List.of(2L, 3L, 3L, 1L)); // 含重复与创建者本人，均应过滤
        when(groupMapper.countOwnedGroups(1L)).thenReturn(0);
        when(userMapper.selectAvailableUserById(any())).thenAnswer(invocation -> {
            ImUserVO user = new ImUserVO();
            user.setUserId(invocation.getArgument(0));
            user.setNickName("用户" + invocation.getArgument(0));
            return user;
        });
        when(groupMapper.insert(any(ImGroup.class))).thenAnswer(invocation -> {
            invocation.<ImGroup>getArgument(0).setId(10L);
            return 1;
        });

        ImGroupConversationVO view = groupService.create(1L, request);

        assertThat(view.getGroupId()).isEqualTo(10L);
        assertThat(view.getGroupName()).isEqualTo("项目组");
        assertThat(view.getMyRole()).isEqualTo(ImGroupMember.ROLE_OWNER);
        assertThat(view.getMemberCount()).isEqualTo(3);
        // 群主 + 2 名初始成员（重复/本人已过滤）
        verify(memberMapper, times(3)).insertOrRejoin(any(ImGroupMember.class));
        ArgumentCaptor<Object> events = ArgumentCaptor.forClass(Object.class);
        verify(eventPublisher, times(3)).publishEvent(events.capture());
        // 1 条 created 群事件 + 2 条拉人站内通知
        assertThat(events.getAllValues().stream().filter(ImGroupActionEvent.class::isInstance).count()).isEqualTo(1);
        assertThat(events.getAllValues().stream().filter(UserModifiedEvent.class::isInstance).count()).isEqualTo(2);
    }

    @Test
    void shouldRejectCreateWhenOwnerGroupLimitReached()
    {
        CreateGroupRequest request = new CreateGroupRequest();
        request.setName("超限群");
        request.setMemberIds(List.of(2L));
        when(groupMapper.countOwnedGroups(1L)).thenReturn(50);

        assertThatThrownBy(() -> groupService.create(1L, request))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("上限");
        verify(groupMapper, never()).insert(any(ImGroup.class));
    }

    @Test
    void shouldAcceptAvatarWithSpacesAndChineseFilename()
    {
        // 文件服务保留原文件名 basename（Windows 截图名含空格+中文），群头像路径不得做字符集白名单
        CreateGroupRequest request = new CreateGroupRequest();
        request.setName("截图头像群");
        request.setMemberIds(List.of(2L));
        request.setAvatar("/statics/2026/09/11/屏幕截图 2025-11-30 132238_20260911120000A001.png");
        when(groupMapper.countOwnedGroups(1L)).thenReturn(0);
        when(userMapper.selectAvailableUserById(any())).thenAnswer(invocation -> {
            ImUserVO user = new ImUserVO();
            user.setUserId(invocation.getArgument(0));
            user.setNickName("用户" + invocation.getArgument(0));
            return user;
        });
        when(groupMapper.insert(any(ImGroup.class))).thenAnswer(invocation -> {
            invocation.<ImGroup>getArgument(0).setId(30L);
            return 1;
        });

        ImGroupConversationVO view = groupService.create(1L, request);

        assertThat(view.getGroupId()).isEqualTo(30L);
        assertThat(view.getGroupAvatar()).isEqualTo("/statics/2026/09/11/屏幕截图 2025-11-30 132238_20260911120000A001.png");
        // /file 前缀入参归一为 /statics
        CreateGroupRequest prefixed = new CreateGroupRequest();
        prefixed.setName("前缀归一群");
        prefixed.setMemberIds(List.of(2L));
        prefixed.setAvatar("/file/statics/2026/09/11/屏幕截图 2025-11-30 132238.png");
        when(groupMapper.insert(any(ImGroup.class))).thenAnswer(invocation -> {
            invocation.<ImGroup>getArgument(0).setId(31L);
            return 1;
        });
        assertThat(groupService.create(1L, prefixed).getGroupAvatar())
                .isEqualTo("/statics/2026/09/11/屏幕截图 2025-11-30 132238.png");
    }

    @Test
    void shouldSplitMemberAvatarsForConversationList()
    {
        // 会话列表：GROUP_CONCAT 原始串拆成九宫格数据源（去空白、上限 9、清空原始串）
        ImGroupConversationVO row = new ImGroupConversationVO();
        row.setGroupId(10L);
        row.setGroupName("九宫格群");
        row.setLastSenderId(null);
        row.setMemberAvatars("/statics/a.png, /statics/b.png,,/statics/c.png,"
                + String.join(",", java.util.Collections.nCopies(8, "/statics/x.png")));
        when(groupMapper.selectGroupConversationList(1L)).thenReturn(List.of(row));

        List<ImGroupConversationVO> result = groupService.groupConversations(1L);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getMemberAvatarList()).hasSize(9);
        assertThat(result.get(0).getMemberAvatarList().get(0)).isEqualTo("/statics/a.png");
        assertThat(result.get(0).getMemberAvatarList().get(2)).isEqualTo("/statics/c.png");
        assertThat(result.get(0).getMemberAvatars()).isNull();

        // 空串/NULL → 空集合（前端回退首字头像）
        row.setMemberAvatars(null);
        assertThat(groupService.groupConversations(1L).get(0).getMemberAvatarList()).isEmpty();
    }

    @Test
    void returnsPublicMentionsInLegacyConversationPreviews() throws JsonProcessingException
    {
        ImGroupConversationVO row = new ImGroupConversationVO();
        row.setGroupId(10L);
        row.setLastSenderId(1L);
        row.setLastMessageType(ImMessageContentValidator.QUOTED_MESSAGE_TYPE);
        row.setLastMessageContent("""
                {"quoteId":2,"quoteText":"原文","quoteSender":"群成员","text":"请 @我的备注 看一下"}
                """);
        row.setLastMessageMentionJson(ImMentionCodec.write(List.of(new ImMentionVO(2L, "群昵称"))));
        ImUserVO remark = new ImUserVO();
        remark.setUserId(2L);
        remark.setRemark("我的备注");
        when(userMapper.selectFriendRemarks(1L)).thenReturn(List.of(remark));
        when(groupMapper.selectGroupConversationList(3L)).thenReturn(List.of(row));

        ImGroupConversationVO view = groupService.groupConversations(3L).get(0);

        ObjectMapper mapper = new ObjectMapper();
        assertThat(mapper.readTree(view.getLastMessageContent()).path("quoteText").asText()).isEqualTo("原文");
        assertThat(mapper.readTree(view.getLastMessageContent()).path("text").asText()).isEqualTo("请 @群昵称 看一下");
        assertThat(view.getLastMessageMentionList()).containsExactly(new ImMentionVO(2L, "群昵称", 2, 6));
        assertThat(mapper.writeValueAsString(view)).doesNotContain("我的备注", "lastMessageMentionJson");
        verify(userMapper, never()).selectFriendRemarks(3L);
    }

    @Test
    void shouldFillMemberAvatarListOnCreate()
    {
        // 建群返回值即时携带默认九宫格数据源：群主头像优先 + 初始成员头像，跳过未设置者
        CreateGroupRequest request = new CreateGroupRequest();
        request.setName("九宫格建群");
        request.setMemberIds(List.of(2L, 3L));
        when(groupMapper.countOwnedGroups(1L)).thenReturn(0);
        when(userMapper.selectAvailableUserById(any())).thenAnswer(invocation -> {
            long id = invocation.getArgument(0);
            ImUserVO user = new ImUserVO();
            user.setUserId(id);
            user.setNickName("用户" + id);
            if (id == 1L) user.setAvatar("/statics/owner.png");
            if (id == 2L) user.setAvatar("/statics/m2.png");
            // id==3L 无头像（跳过）
            return user;
        });
        when(groupMapper.insert(any(ImGroup.class))).thenAnswer(invocation -> {
            invocation.<ImGroup>getArgument(0).setId(40L);
            return 1;
        });

        ImGroupConversationVO view = groupService.create(1L, request);

        assertThat(view.getMemberAvatarList()).containsExactly("/statics/owner.png", "/statics/m2.png");
    }

    @Test
    void shouldSkipActiveMembersAndRejoinLeftOnesOnInvite()
    {
        // 普通成员也可拉人（微信模式）
        stubActiveGroup(10L, "项目组", 1L);
        stubMember(10L, 3L, ImGroupMember.ROLE_MEMBER, ImGroupMember.STATUS_ACTIVE);
        InviteMembersRequest request = new InviteMembersRequest();
        request.setMemberIds(List.of(2L, 4L));
        when(userMapper.selectAvailableUserById(any())).thenAnswer(invocation -> {
            ImUserVO user = new ImUserVO();
            user.setUserId(invocation.getArgument(0));
            user.setNickName("用户" + invocation.getArgument(0));
            return user;
        });
        // 2 已在群（短路跳过），4 曾退群（复活重置水位）
        stubMember(10L, 2L, ImGroupMember.ROLE_MEMBER, ImGroupMember.STATUS_ACTIVE);
        stubMember(10L, 4L, ImGroupMember.ROLE_MEMBER, ImGroupMember.STATUS_LEFT);
        when(memberMapper.countActiveMembers(10L)).thenReturn(2);
        when(memberMapper.selectActiveMemberIds(10L)).thenReturn(List.of(1L, 2L, 3L, 4L));

        groupService.invite(3L, 10L, request);

        // 仅 4 复活入群，水位取群最后消息（activeGroup 未设 lastMessageId → 0）
        ArgumentCaptor<ImGroupMember> captor = ArgumentCaptor.forClass(ImGroupMember.class);
        verify(memberMapper).insertOrRejoin(captor.capture());
        assertThat(captor.getValue().getUserId()).isEqualTo(4L);
        assertThat(captor.getValue().getJoinMessageId()).isZero();
        verify(groupMapper).adjustMemberCount(10L, 1);
        ArgumentCaptor<Object> events = ArgumentCaptor.forClass(Object.class);
        verify(eventPublisher, times(2)).publishEvent(events.capture());
        ImGroupActionEvent actionEvent = events.getAllValues().stream()
                .filter(ImGroupActionEvent.class::isInstance)
                .map(ImGroupActionEvent.class::cast).findFirst().orElseThrow();
        assertThat(actionEvent.payload().getAction()).isEqualTo(ImGroupEventVO.ACTION_MEMBER_JOINED);
        assertThat(actionEvent.targetUserIds()).containsExactly(1L, 2L, 3L, 4L);
    }

    @Test
    void shouldFencePendingFederatedMessagesFromLaterInvitees()
    {
        stubActiveGroup(10L, "联邦群", 1L);
        stubMember(10L, 1L, ImGroupMember.ROLE_OWNER, ImGroupMember.STATUS_ACTIVE);
        when(federation.findRoom(10L)).thenReturn(new ImFederationStore.Room(10L, "room@home.example", "home.example", "owner", false));
        when(groupMapper.selectJoinWatermark(10L)).thenReturn(125L);
        when(memberMapper.selectActiveMemberIds(10L)).thenReturn(List.of(1L, 4L));
        ImUserVO invitee = new ImUserVO();
        invitee.setUserId(4L);
        invitee.setNickName("用户4");
        when(userMapper.selectAvailableUserById(4L)).thenReturn(invitee);
        InviteMembersRequest request = new InviteMembersRequest();
        request.setMemberIds(List.of(4L));

        groupService.invite(1L, 10L, request);

        ArgumentCaptor<ImGroupMember> captured = ArgumentCaptor.forClass(ImGroupMember.class);
        verify(memberMapper).insertOrRejoin(captured.capture());
        assertThat(captured.getValue().getJoinMessageId()).isEqualTo(125L);
        assertThat(captured.getValue().getLastReadMessageId()).isEqualTo(125L);
    }

    @Test
    void shouldAllowLocalManagementAndCloseRetriesOnlyForOriginalGroupOwner()
    {
        stubActiveGroup(10L, "本地群", 1L);
        stubMember(10L, 1L, ImGroupMember.ROLE_OWNER, ImGroupMember.STATUS_ACTIVE);
        stubMember(10L, 2L, ImGroupMember.ROLE_ADMIN, ImGroupMember.STATUS_ACTIVE);
        when(federationControl.available()).thenReturn(true);
        when(federation.findRoom(10L)).thenReturn(new ImFederationStore.Room(10L, "room@home.example", "home.example", "owner", true));

        groupService.requireLocalGroupManagement(10L);
        assertThat(groupService.requireFederationOwner(1L, 10L).archived()).isTrue();
        assertThat(groupService.requireFederationOwner(1L, 10L).canManage()).isFalse();
        assertThatThrownBy(() -> groupService.requireFederationOwner(2L, 10L))
                .isInstanceOf(ServiceException.class).hasMessageContaining("仅归属站群主");
    }

    @Test
    void shouldRejectClosingMirrorFromPublicGroupSettings()
    {
        stubActiveGroup(10L, "镜像群", 1L);
        stubMember(10L, 1L, ImGroupMember.ROLE_OWNER, ImGroupMember.STATUS_ACTIVE);
        when(federation.findRoom(10L)).thenReturn(new ImFederationStore.Room(10L, "room@peer.example", "peer.example", "mirror", false));

        assertThatThrownBy(() -> groupService.requireFederationOwner(1L, 10L))
                .isInstanceOf(ServiceException.class).hasMessageContaining("仅归属站群主");
    }

    @Test
    void shouldRejectInviteWhenAllCandidatesAlreadyInGroup()
    {
        stubActiveGroup(10L, "项目组", 1L);
        stubMember(10L, 3L, ImGroupMember.ROLE_MEMBER, ImGroupMember.STATUS_ACTIVE);
        stubMember(10L, 2L, ImGroupMember.ROLE_MEMBER, ImGroupMember.STATUS_ACTIVE);
        InviteMembersRequest request = new InviteMembersRequest();
        request.setMemberIds(List.of(2L));
        when(userMapper.selectAvailableUserById(any())).thenAnswer(invocation -> {
            ImUserVO user = new ImUserVO();
            user.setUserId(invocation.getArgument(0));
            return user;
        });

        assertThatThrownBy(() -> groupService.invite(3L, 10L, request))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("均已在群中");
        verify(memberMapper, never()).insertOrRejoin(any());
    }

    @Test
    void shouldEnforceRemovePermissionMatrix()
    {
        // 普通成员踢人 → 拒绝（踢人仅群主；actor 校验在 target 查询前，无需打桩目标）
        stubActiveGroup(10L, "项目组", 1L);
        stubMember(10L, 3L, ImGroupMember.ROLE_MEMBER, ImGroupMember.STATUS_ACTIVE);
        assertThatThrownBy(() -> groupService.removeMember(3L, 10L, 2L))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("仅群主可以移出成员");

        // 管理员踢管理员 → 拒绝（2026-09-11 矩阵收缩：管理员无踢人权）
        stubMember(10L, 5L, ImGroupMember.ROLE_ADMIN, ImGroupMember.STATUS_ACTIVE);
        assertThatThrownBy(() -> groupService.removeMember(5L, 10L, 6L))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("仅群主可以移出成员");

        // 群主踢管理员 → 允许
        stubMember(10L, 1L, ImGroupMember.ROLE_OWNER, ImGroupMember.STATUS_ACTIVE);
        stubMember(10L, 6L, ImGroupMember.ROLE_ADMIN, ImGroupMember.STATUS_ACTIVE);
        when(memberMapper.selectActiveMemberIds(10L)).thenReturn(List.of(1L, 2L, 3L, 5L));
        when(memberMapper.exitMember(10L, 6L)).thenReturn(1);
        groupService.removeMember(1L, 10L, 6L);
        verify(memberMapper).exitMember(10L, 6L);
        verify(groupMapper).adjustMemberCount(10L, -1);
        // 推送目标含被踢者本人
        ArgumentCaptor<Object> events = ArgumentCaptor.forClass(Object.class);
        verify(eventPublisher, times(2)).publishEvent(events.capture());
        ImGroupActionEvent actionEvent = events.getAllValues().stream()
                .filter(ImGroupActionEvent.class::isInstance)
                .map(ImGroupActionEvent.class::cast).findFirst().orElseThrow();
        assertThat(actionEvent.targetUserIds()).contains(6L);
    }

    @Test
    void shouldRejectRemoveOwner()
    {
        stubActiveGroup(10L, "项目组", 1L);
        stubMember(10L, 5L, ImGroupMember.ROLE_ADMIN, ImGroupMember.STATUS_ACTIVE);

        // 管理员操作在角色检查即被拦（群主身份检查在后）
        assertThatThrownBy(() -> groupService.removeMember(5L, 10L, 1L))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("仅群主可以移出成员");
        verify(memberMapper, never()).exitMember(any(), any());
    }

    @Test
    void shouldRejectAdminAdjustingAdmins()
    {
        stubActiveGroup(10L, "项目组", 1L);
        stubMember(10L, 5L, ImGroupMember.ROLE_ADMIN, ImGroupMember.STATUS_ACTIVE);

        // 管理员任命/卸任他人 → 一律在 actor 角色检查被拦（设/取消管理员均仅群主）
        assertThatThrownBy(() -> groupService.grantAdmin(5L, 10L, 6L))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("仅群主可以调整管理员");
        assertThatThrownBy(() -> groupService.revokeAdmin(5L, 10L, 6L))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("仅群主可以调整管理员");
        verify(memberMapper, never()).updateById(any(ImGroupMember.class));
    }

    @Test
    void shouldAllowActiveAdminToRenameGroupAndFanOut()
    {
        ImGroup group = activeGroup(10L, "项目组", 1L);
        group.setGroupAvatar("/statics/group.png");
        List<Long> targets = List.of(1L, 3L, 5L);
        when(groupMapper.selectById(10L)).thenReturn(group);
        stubMember(10L, 5L, ImGroupMember.ROLE_ADMIN, ImGroupMember.STATUS_ACTIVE);
        when(memberMapper.selectActiveMemberIds(10L)).thenReturn(targets);

        UpdateGroupRequest request = new UpdateGroupRequest();
        request.setName("  新群名  ");
        ImGroupVO updated = groupService.updateGroup(5L, 10L, request);

        assertThat(updated.getGroupName()).isEqualTo("新群名");
        assertThat(updated.getGroupAvatar()).isEqualTo("/statics/group.png");
        assertThat(updated.getMyRole()).isEqualTo(ImGroupMember.ROLE_ADMIN);
        verify(groupMapper).updateById(group);
        ArgumentCaptor<ImGroupActionEvent> event = ArgumentCaptor.forClass(ImGroupActionEvent.class);
        verify(eventPublisher).publishEvent(event.capture());
        assertThat(event.getValue().payload().getAction()).isEqualTo(ImGroupEventVO.ACTION_RENAMED);
        assertThat(event.getValue().payload().getGroupName()).isEqualTo("新群名");
        assertThat(event.getValue().payload().getActorUserId()).isEqualTo(5L);
        assertThat(event.getValue().targetUserIds()).containsExactlyElementsOf(targets);
    }

    @Test
    void shouldAllowActiveAdminToChangeGroupNameAndAvatarTogether()
    {
        stubActiveGroup(10L, "项目组", 1L);
        stubMember(10L, 5L, ImGroupMember.ROLE_ADMIN, ImGroupMember.STATUS_ACTIVE);
        List<Long> targets = List.of(1L, 3L, 5L);
        when(memberMapper.selectActiveMemberIds(10L)).thenReturn(targets);

        UpdateGroupRequest request = new UpdateGroupRequest();
        request.setName("新群名");
        request.setAvatar("/file/statics/new-group.png");
        ImGroupVO updated = groupService.updateGroup(5L, 10L, request);

        assertThat(updated.getGroupName()).isEqualTo("新群名");
        assertThat(updated.getGroupAvatar()).isEqualTo("/statics/new-group.png");
        ArgumentCaptor<ImGroupActionEvent> events = ArgumentCaptor.forClass(ImGroupActionEvent.class);
        verify(eventPublisher, times(2)).publishEvent(events.capture());
        assertThat(events.getAllValues()).extracting(event -> event.payload().getAction())
                .containsExactly(ImGroupEventVO.ACTION_RENAMED, ImGroupEventVO.ACTION_AVATAR_UPDATED);
        ImGroupActionEvent avatarChanged = events.getAllValues().get(1);
        assertThat(avatarChanged.payload().getGroupAvatar()).isEqualTo("/statics/new-group.png");
        assertThat(avatarChanged.targetUserIds()).containsExactlyElementsOf(targets);
    }

    @Test
    void shouldAllowActiveAdminToClearGroupAvatar()
    {
        ImGroup group = activeGroup(10L, "项目组", 1L);
        group.setGroupAvatar("/statics/old-group.png");
        when(groupMapper.selectById(10L)).thenReturn(group);
        stubMember(10L, 5L, ImGroupMember.ROLE_ADMIN, ImGroupMember.STATUS_ACTIVE);
        when(memberMapper.selectActiveMemberIds(10L)).thenReturn(List.of(1L, 3L, 5L));

        UpdateGroupRequest request = new UpdateGroupRequest();
        request.setAvatar("");
        ImGroupVO updated = groupService.updateGroup(5L, 10L, request);

        assertThat(updated.getGroupName()).isEqualTo("项目组");
        assertThat(updated.getGroupAvatar()).isEmpty();
        verify(groupMapper).updateById(group);
        ArgumentCaptor<ImGroupActionEvent> event = ArgumentCaptor.forClass(ImGroupActionEvent.class);
        verify(eventPublisher).publishEvent(event.capture());
        assertThat(event.getValue().payload().getAction()).isEqualTo(ImGroupEventVO.ACTION_AVATAR_UPDATED);
    }

    @Test
    void shouldValidateAdminAvatarBeforeApplyingOtherChanges()
    {
        ImGroup group = activeGroup(10L, "项目组", 1L);
        when(groupMapper.selectById(10L)).thenReturn(group);
        stubMember(10L, 5L, ImGroupMember.ROLE_ADMIN, ImGroupMember.STATUS_ACTIVE);
        UpdateGroupRequest request = new UpdateGroupRequest();
        request.setName("新群名");
        request.setAvatar("/invalid-group.png");

        assertThatThrownBy(() -> groupService.updateGroup(5L, 10L, request))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("群头像地址不合法");
        assertThat(group.getGroupName()).isEqualTo("项目组");
        verify(groupMapper, never()).updateById(any(ImGroup.class));
        verify(eventPublisher, never()).publishEvent(any(Object.class));
    }

    @Test
    void shouldRejectAdminDissolvingGroup()
    {
        stubActiveGroup(10L, "项目组", 1L);
        stubMember(10L, 5L, ImGroupMember.ROLE_ADMIN, ImGroupMember.STATUS_ACTIVE);

        assertThatThrownBy(() -> groupService.dissolve(5L, 10L))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("仅群主可以解散群聊");
        verify(groupMapper, never()).updateById(any(ImGroup.class));
        verify(eventPublisher, never()).publishEvent(any(Object.class));
    }

    @Test
    void shouldRejectMemberAndFormerAdminUpdatingGroup()
    {
        stubActiveGroup(10L, "项目组", 1L);
        stubMember(10L, 3L, ImGroupMember.ROLE_MEMBER, ImGroupMember.STATUS_ACTIVE);
        stubMember(10L, 5L, ImGroupMember.ROLE_ADMIN, ImGroupMember.STATUS_LEFT);
        UpdateGroupRequest request = new UpdateGroupRequest();
        request.setName("新群名");
        request.setAvatar("/statics/new-group.png");

        assertThatThrownBy(() -> groupService.updateGroup(3L, 10L, request))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("仅群主和管理员可以修改群信息");
        assertThatThrownBy(() -> groupService.updateGroup(5L, 10L, request))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("不在该群中");
        verify(groupMapper, never()).updateById(any(ImGroup.class));
    }

    @Test
    void shouldStillAllowOwnerToUpdateGroupNameAndAvatarTogether()
    {
        stubActiveGroup(10L, "项目组", 1L);
        stubMember(10L, 1L, ImGroupMember.ROLE_OWNER, ImGroupMember.STATUS_ACTIVE);
        when(memberMapper.selectActiveMemberIds(10L)).thenReturn(List.of(1L, 3L, 5L));
        UpdateGroupRequest request = new UpdateGroupRequest();
        request.setName("新群名");
        request.setAvatar("/statics/new-group.png");

        ImGroupVO updated = groupService.updateGroup(1L, 10L, request);

        assertThat(updated.getGroupName()).isEqualTo("新群名");
        assertThat(updated.getGroupAvatar()).isEqualTo("/statics/new-group.png");
        assertThat(updated.getMyRole()).isEqualTo(ImGroupMember.ROLE_OWNER);
    }

    @Test
    void shouldMuteMemberByOwnerAndFanOut()
    {
        stubActiveGroup(10L, "项目组", 1L);
        stubMember(10L, 1L, ImGroupMember.ROLE_OWNER, ImGroupMember.STATUS_ACTIVE);
        ImGroupMember target = stubMember(10L, 2L, ImGroupMember.ROLE_MEMBER, ImGroupMember.STATUS_ACTIVE);
        target.setMuted(false);
        when(memberMapper.selectActiveMemberIds(10L)).thenReturn(List.of(1L, 2L, 3L));
        when(userMapper.selectAvailableUserById(any())).thenAnswer(invocation -> {
            ImUserVO user = new ImUserVO();
            user.setUserId(invocation.getArgument(0));
            user.setNickName("用户" + invocation.getArgument(0));
            return user;
        });

        groupService.mute(1L, 10L, 2L, true);

        verify(memberMapper).updateMuted(10L, 2L, true);
        ArgumentCaptor<Object> events = ArgumentCaptor.forClass(Object.class);
        verify(eventPublisher, times(2)).publishEvent(events.capture());
        ImGroupActionEvent actionEvent = events.getAllValues().stream()
                .filter(ImGroupActionEvent.class::isInstance)
                .map(ImGroupActionEvent.class::cast).findFirst().orElseThrow();
        assertThat(actionEvent.payload().getAction()).isEqualTo(ImGroupEventVO.ACTION_MEMBER_MUTED);
        assertThat(actionEvent.targetUserIds()).containsExactly(1L, 2L, 3L);
        // 被禁言者收到铃铛通知
        assertThat(events.getAllValues().stream()
                .filter(UserModifiedEvent.class::isInstance)
                .map(UserModifiedEvent.class::cast)
                .findFirst().orElseThrow().targetUserId()).isEqualTo(2L);

        // 模拟 DB 已生效后重复禁言 → 拒绝（幂等提示）
        target.setMuted(true);
        assertThatThrownBy(() -> groupService.mute(1L, 10L, 2L, true))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("已被禁言");
    }

    @Test
    void shouldEnforceMutePermissionMatrix()
    {
        stubActiveGroup(10L, "项目组", 1L);
        // 管理员禁言管理员 → 拒绝（管理员只能禁言普通成员）
        stubMember(10L, 5L, ImGroupMember.ROLE_ADMIN, ImGroupMember.STATUS_ACTIVE);
        stubMember(10L, 6L, ImGroupMember.ROLE_ADMIN, ImGroupMember.STATUS_ACTIVE);
        assertThatThrownBy(() -> groupService.mute(5L, 10L, 6L, true))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("管理员只能禁言普通成员");

        // 普通成员禁言 → 拒绝
        stubMember(10L, 3L, ImGroupMember.ROLE_MEMBER, ImGroupMember.STATUS_ACTIVE);
        assertThatThrownBy(() -> groupService.mute(3L, 10L, 6L, true))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("仅群主和管理员可以禁言");

        // 禁言群主 → 拒绝（管理员操作，目标是群主）
        stubMember(10L, 1L, ImGroupMember.ROLE_OWNER, ImGroupMember.STATUS_ACTIVE);
        assertThatThrownBy(() -> groupService.mute(5L, 10L, 1L, true))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("不能禁言群主");

        // 管理员禁言普通成员 → 允许
        ImGroupMember plain = stubMember(10L, 2L, ImGroupMember.ROLE_MEMBER, ImGroupMember.STATUS_ACTIVE);
        plain.setMuted(false);
        when(memberMapper.selectActiveMemberIds(10L)).thenReturn(List.of(1L, 2L, 5L));
        when(userMapper.selectAvailableUserById(any())).thenAnswer(invocation -> {
            ImUserVO user = new ImUserVO();
            user.setUserId(invocation.getArgument(0));
            user.setNickName("用户" + invocation.getArgument(0));
            return user;
        });
        groupService.mute(5L, 10L, 2L, true);
        verify(memberMapper).updateMuted(10L, 2L, true);
    }

    @Test
    void shouldTransferOwnershipWhenOwnerLeaves()
    {
        stubActiveGroup(10L, "项目组", 1L);
        stubMember(10L, 1L, ImGroupMember.ROLE_OWNER, ImGroupMember.STATUS_ACTIVE);
        // 转让候选来自 selectOwnerTransferCandidate（不经 selectMember），直接构造不打桩
        ImGroupMember candidate = new ImGroupMember();
        candidate.setGroupId(10L);
        candidate.setUserId(2L);
        candidate.setRole(ImGroupMember.ROLE_ADMIN);
        candidate.setStatus(ImGroupMember.STATUS_ACTIVE);
        candidate.setJoinMessageId(0L);
        candidate.setLastReadMessageId(0L);
        candidate.setUnreadCount(0);
        candidate.setJoinTime(LocalDateTime.now());
        when(memberMapper.selectOwnerTransferCandidate(10L, 1L)).thenReturn(candidate);
        when(memberMapper.exitMember(10L, 1L)).thenReturn(1);
        when(memberMapper.selectActiveMemberIds(10L)).thenReturn(List.of(2L, 3L));
        when(userMapper.selectAvailableUserById(any())).thenAnswer(invocation -> {
            ImUserVO user = new ImUserVO();
            user.setUserId(invocation.getArgument(0));
            user.setNickName("用户" + invocation.getArgument(0));
            return user;
        });

        groupService.leave(1L, 10L);

        // 候选人升任群主 + 群 owner 换主 + 原群主退群
        ArgumentCaptor<ImGroupMember> memberCaptor = ArgumentCaptor.forClass(ImGroupMember.class);
        verify(memberMapper, atLeastOnce()).updateById(memberCaptor.capture());
        assertThat(memberCaptor.getAllValues().stream()
                .filter(m -> Long.valueOf(2L).equals(m.getUserId()))
                .findFirst().orElseThrow().getRole()).isEqualTo(ImGroupMember.ROLE_OWNER);
        ArgumentCaptor<ImGroup> groupCaptor = ArgumentCaptor.forClass(ImGroup.class);
        verify(groupMapper, atLeastOnce()).updateById(groupCaptor.capture());
        assertThat(groupCaptor.getAllValues().stream()
                .filter(g -> Long.valueOf(2L).equals(g.getOwnerId()))
                .findFirst()).isPresent();
        verify(memberMapper).exitMember(10L, 1L);
        // 新群主收到转让通知
        ArgumentCaptor<Object> events = ArgumentCaptor.forClass(Object.class);
        verify(eventPublisher, times(3)).publishEvent(events.capture());
        UserModifiedEvent notify = events.getAllValues().stream()
                .filter(UserModifiedEvent.class::isInstance)
                .map(UserModifiedEvent.class::cast).findFirst().orElseThrow();
        assertThat(notify.targetUserId()).isEqualTo(2L);
        assertThat(notify.detail()).contains("群主已转让给你");
    }

    @Test
    void shouldDissolveWhenLastOwnerLeaves()
    {
        stubActiveGroup(10L, "单人群", 1L);
        stubMember(10L, 1L, ImGroupMember.ROLE_OWNER, ImGroupMember.STATUS_ACTIVE);
        when(memberMapper.selectOwnerTransferCandidate(10L, 1L)).thenReturn(null);

        groupService.leave(1L, 10L);

        ArgumentCaptor<ImGroup> groupCaptor = ArgumentCaptor.forClass(ImGroup.class);
        verify(groupMapper).updateById(groupCaptor.capture());
        assertThat(groupCaptor.getValue().getStatus()).isEqualTo(ImGroup.STATUS_DISSOLVED);
        verify(memberMapper).exitMember(10L, 1L);
        // 解散帧只推本人多端，无站内通知
        ArgumentCaptor<Object> events = ArgumentCaptor.forClass(Object.class);
        verify(eventPublisher).publishEvent(events.capture());
        ImGroupActionEvent actionEvent = (ImGroupActionEvent) events.getValue();
        assertThat(actionEvent.payload().getAction()).isEqualTo(ImGroupEventVO.ACTION_DISSOLVED);
        assertThat(actionEvent.targetUserIds()).containsExactly(1L);
    }

    @Test
    void shouldSnapshotTargetsBeforeDissolve()
    {
        stubActiveGroup(10L, "项目组", 1L);
        stubMember(10L, 1L, ImGroupMember.ROLE_OWNER, ImGroupMember.STATUS_ACTIVE);
        // 快照必须在状态变更前取到全体在群成员
        when(memberMapper.selectActiveMemberIds(10L)).thenReturn(List.of(1L, 2L, 3L));
        when(userMapper.selectAvailableUserById(any())).thenAnswer(invocation -> {
            ImUserVO user = new ImUserVO();
            user.setUserId(invocation.getArgument(0));
            user.setNickName("用户" + invocation.getArgument(0));
            return user;
        });

        groupService.dissolve(1L, 10L);

        ArgumentCaptor<Object> events = ArgumentCaptor.forClass(Object.class);
        verify(eventPublisher, times(3)).publishEvent(events.capture());
        ImGroupActionEvent actionEvent = events.getAllValues().stream()
                .filter(ImGroupActionEvent.class::isInstance)
                .map(ImGroupActionEvent.class::cast).findFirst().orElseThrow();
        assertThat(actionEvent.targetUserIds()).containsExactly(1L, 2L, 3L);
        // 除操作者外 2 人收到解散通知
        assertThat(events.getAllValues().stream().filter(UserModifiedEvent.class::isInstance).count()).isEqualTo(2);
    }

    @Test
    void shouldRejectMemberOperationsAfterDissolved()
    {
        ImGroup dissolved = activeGroup(10L, "项目组", 1L);
        dissolved.setStatus(ImGroup.STATUS_DISSOLVED);
        when(groupMapper.selectById(10L)).thenReturn(dissolved);

        assertThatThrownBy(() -> groupService.requireActiveMember(10L, 2L))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("群聊不存在或已解散");

        UpdateGroupRequest request = new UpdateGroupRequest();
        request.setAvatar("/statics/new-group.png");
        assertThatThrownBy(() -> groupService.updateGroup(2L, 10L, request))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("群聊不存在或已解散");
        verify(groupMapper, never()).updateById(any(ImGroup.class));
    }

    @Test
    void ignoresLegacyFrameOnlyRequestWithoutChangingNickname() throws JsonProcessingException
    {
        stubActiveGroup(10L, "项目组", 1L);
        stubMember(10L, 2L, ImGroupMember.ROLE_MEMBER, ImGroupMember.STATUS_ACTIVE)
                .setGroupNickname("原群昵称");
        var request = new ObjectMapper().readValue("""
                {"avatarFrame":{"legacy":"invalid-frame"}}
                """, UpdateGroupIdentityRequest.class);

        var result = groupService.updateMyIdentity(2L, 10L, request);

        assertThat(result.getGroupNickname()).isEqualTo("原群昵称");
        assertThat(result.getAvatarFrame()).isEmpty();
        verify(memberMapper, never()).updateGroupNickname(any(), any(), any());
        verify(eventPublisher, never()).publishEvent(any(Object.class));
    }

    @Test
    void updatesNicknameAndKeepsLegacyAvatarFrameEmpty() throws JsonProcessingException
    {
        stubActiveGroup(10L, "项目组", 1L);
        stubMember(10L, 2L, ImGroupMember.ROLE_MEMBER, ImGroupMember.STATUS_ACTIVE)
                .setGroupNickname("原群昵称");
        when(memberMapper.selectActiveMemberIds(10L)).thenReturn(List.of(1L, 2L));
        var request = new ObjectMapper().readValue("""
                {"groupNickname":null,"avatarFrame":"anything-even-if-unsupported"}
                """, UpdateGroupIdentityRequest.class);

        var result = groupService.updateMyIdentity(2L, 10L, request);

        assertThat(result.getGroupNickname()).isEmpty();
        assertThat(result.getAvatarFrame()).isEmpty();
        verify(memberMapper).updateGroupNickname(10L, 2L, "");
        var event = ArgumentCaptor.forClass(ImGroupActionEvent.class);
        verify(eventPublisher).publishEvent(event.capture());
        assertThat(event.getValue().payload().getAction()).isEqualTo(ImGroupEventVO.ACTION_MEMBER_IDENTITY_UPDATED);
    }

    // ------------------------------------------------------------------
    // 测试数据构造
    // ------------------------------------------------------------------

    private ImGroup activeGroup(Long id, String name, Long ownerId)
    {
        ImGroup group = new ImGroup();
        group.setId(id);
        group.setGroupName(name);
        group.setGroupAvatar("");
        group.setOwnerId(ownerId);
        group.setMemberCount(3);
        group.setStatus(ImGroup.STATUS_NORMAL);
        group.setDelFlag("0");
        group.setCreateTime(LocalDateTime.now());
        return group;
    }

    /** 打桩：requireActiveGroup 链路（selectById 返回存续群）。 */
    @Test
    void shouldLockGroupRowBeforeReadingMembership()
    {
        stubActiveGroup(10L, "项目组", 1L);
        stubMember(10L, 1L, ImGroupMember.ROLE_OWNER, ImGroupMember.STATUS_ACTIVE);
        stubMember(10L, 6L, ImGroupMember.ROLE_MEMBER, ImGroupMember.STATUS_ACTIVE);
        when(memberMapper.exitMember(10L, 6L)).thenReturn(1);

        groupService.removeMember(1L, 10L, 6L);

        // 锁必须是事务第一条语句，后续成员读取才看得到并发事务已提交的结果
        org.mockito.InOrder order = org.mockito.Mockito.inOrder(groupMapper, memberMapper);
        order.verify(groupMapper).lockGroup(10L);
        order.verify(memberMapper, atLeastOnce()).selectMember(10L, 1L);
    }

    @Test
    void shouldNotAdjustCountWhenMemberAlreadyLeft()
    {
        // 被踢者恰在同时自行退群：软删匹配 0 行，不得再扣成员数
        stubActiveGroup(10L, "项目组", 1L);
        stubMember(10L, 1L, ImGroupMember.ROLE_OWNER, ImGroupMember.STATUS_ACTIVE);
        stubMember(10L, 6L, ImGroupMember.ROLE_MEMBER, ImGroupMember.STATUS_ACTIVE);
        when(memberMapper.exitMember(10L, 6L)).thenReturn(0);

        assertThatThrownBy(() -> groupService.removeMember(1L, 10L, 6L))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("已不在群中");
        verify(groupMapper, never()).adjustMemberCount(any(), org.mockito.ArgumentMatchers.anyInt());
    }

    private void stubActiveGroup(Long groupId, String name, Long ownerId)
    {
        when(groupMapper.selectById(groupId)).thenReturn(activeGroup(groupId, name, ownerId));
    }

    /** 构造成员行（调用方按需自行 when(selectMember) 打桩）。 */
    private ImGroupMember stubMember(Long groupId, Long userId, int role, String status)
    {
        ImGroupMember member = new ImGroupMember();
        member.setId(groupId * 100 + userId);
        member.setGroupId(groupId);
        member.setUserId(userId);
        member.setRole(role);
        member.setStatus(status);
        member.setJoinMessageId(0L);
        member.setLastReadMessageId(0L);
        member.setUnreadCount(0);
        member.setJoinTime(LocalDateTime.now());
        when(memberMapper.selectMember(groupId, userId)).thenReturn(member);
        return member;
    }

    @Test
    void timedMuteStoresDeadlineAndTrimmedReason()
    {
        stubActiveGroup(10L, "项目组", 1L);
        stubMember(10L, 1L, ImGroupMember.ROLE_OWNER, ImGroupMember.STATUS_ACTIVE);
        ImGroupMember target = stubMember(10L, 2L, ImGroupMember.ROLE_MEMBER, ImGroupMember.STATUS_ACTIVE);
        target.setMuted(false);
        when(memberMapper.selectActiveMemberIds(10L)).thenReturn(List.of(1L, 2L, 3L));
        when(userMapper.selectAvailableUserById(any())).thenAnswer(invocation -> {
            ImUserVO user = new ImUserVO();
            user.setUserId(invocation.getArgument(0));
            user.setNickName("用户" + invocation.getArgument(0));
            return user;
        });

        LocalDateTime start = LocalDateTime.now();
        groupService.mute(1L, 10L, 2L, true, 60, "  重复发送  ");
        ArgumentCaptor<LocalDateTime> deadline = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(memberMapper).updateMuteDetails(org.mockito.ArgumentMatchers.eq(10L), org.mockito.ArgumentMatchers.eq(2L),
                org.mockito.ArgumentMatchers.eq(true), deadline.capture(), org.mockito.ArgumentMatchers.eq("重复发送"));
        assertThat(deadline.getValue()).isBetween(start.plusHours(1), LocalDateTime.now().plusHours(1));
        target.setMuted(true);
        target.setFederationMutedUntil(deadline.getValue());
        assertThat(target.getMuted()).isTrue();
        target.setFederationMutedUntil(start.minusSeconds(1));
        assertThat(target.getMuted()).isFalse();
    }

    @Test
    void invalidMuteOptionsAreRejected()
    {
        assertThatThrownBy(() -> groupService.mute(1L, 10L, 2L, true, -1, null))
                .isInstanceOf(ServiceException.class).hasMessageContaining("禁言时长");
        assertThatThrownBy(() -> groupService.mute(1L, 10L, 2L, true, 10, "长".repeat(201)))
                .isInstanceOf(ServiceException.class).hasMessageContaining("禁言原因");
    }
}
