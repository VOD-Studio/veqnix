package com.lxq.cloud.module.im.group.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.im.dto.ImFriendRemarkRequest;
import com.lxq.cloud.module.im.group.entity.ImGroupMessage;
import com.lxq.cloud.module.im.group.event.ImGroupMessageCreatedEvent;
import com.lxq.cloud.module.im.group.mapper.ImGroupMapper;
import com.lxq.cloud.module.im.group.mapper.ImGroupMessageMapper;
import com.lxq.cloud.module.im.group.vo.ImGroupMessageVO;
import com.lxq.cloud.module.im.mapper.ImUserMapper;
import com.lxq.cloud.module.im.service.ImMessageContentValidator;
import com.lxq.cloud.module.im.service.ImOnlineService;
import com.lxq.cloud.module.im.service.ImUserService;
import com.lxq.cloud.module.im.vo.ImUserProfileVO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ImGroupNoticeAndShadowRemarkTest
{
    private static final long SHADOW_USER_ID = 8_000_000_000_000_001L;

    @Mock
    private ImGroupMapper groupMapper;

    @Mock
    private ImGroupMessageMapper messageMapper;

    @Mock
    private ImUserMapper userMapper;

    @Mock
    private ImOnlineService onlineService;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @Test
    void encodesAndRecordsGroupNoticeMessageForLocalMembersOnly() throws Exception
    {
        ObjectMapper mapper = new ObjectMapper();
        ImGroupNoticeRecorder recorder = new ImGroupNoticeRecorder(mapper, groupMapper, messageMapper, eventPublisher);
        doAnswer(invocation -> {
            ImGroupMessage msg = invocation.getArgument(0);
            msg.setId(901L);
            return 1;
        }).when(messageMapper).insert(any(ImGroupMessage.class));

        ImGroupMessageVO saved = recorder.record(
                18L, 101L, ImGroupNoticeContent.ACTION_ANNOUNCEMENT_UPDATED,
                101L, "群主", null, null, "周五下午三点发布\n注意查收",
                List.of(101L, 102L, SHADOW_USER_ID));

        assertThat(saved).isNotNull();
        assertThat(saved.getMsgId()).isEqualTo(901L);
        assertThat(saved.getMsgType()).isEqualTo(ImMessageContentValidator.GROUP_NOTICE_MESSAGE_TYPE);
        JsonNode json = mapper.readTree(saved.getContent());
        assertThat(json.path("action").asText()).isEqualTo("announcement_updated");
        assertThat(json.path("actorId").asLong()).isEqualTo(101L);
        assertThat(json.path("detail").asText()).isEqualTo("周五下午三点发布 注意查收");

        verify(groupMapper).updateAfterMessage(eq(18L), eq(901L), any());
        ArgumentCaptor<ImGroupMessageCreatedEvent> captor = ArgumentCaptor.forClass(ImGroupMessageCreatedEvent.class);
        verify(eventPublisher).publishEvent(captor.capture());
        assertThat(captor.getValue().memberIds()).containsExactly(101L, 102L);
    }

    @Test
    void supportsGlobalRemarkForCrossSiteShadowUser()
    {
        ImUserService userService = new ImUserService(userMapper, onlineService, eventPublisher);
        ImUserProfileVO before = new ImUserProfileVO();
        before.setUserId(SHADOW_USER_ID);
        before.setUserName("alice@peer.example");
        before.setNickName("PeerAlice");
        before.setRemark("PeerAlice");
        before.setFederationId("alice@peer.example");

        ImUserProfileVO after = new ImUserProfileVO();
        after.setUserId(SHADOW_USER_ID);
        after.setUserName("alice@peer.example");
        after.setNickName("PeerAlice");
        after.setRemark("跨站好友备注");
        after.setFederationId("alice@peer.example");

        when(userMapper.selectShadowUserProfile(101L, SHADOW_USER_ID)).thenReturn(before, after);

        ImFriendRemarkRequest req = new ImFriendRemarkRequest();
        req.setRemark("跨站好友备注");
        ImUserProfileVO updated = userService.updateFriendRemark(101L, SHADOW_USER_ID, req);

        verify(userMapper).upsertFriendRemark(101L, SHADOW_USER_ID, "跨站好友备注");
        assertThat(updated.getRemark()).isEqualTo("跨站好友备注");
        assertThat(updated.getFederationId()).isEqualTo("alice@peer.example");
        assertThat(updated.isOnline()).isFalse();
    }
}
