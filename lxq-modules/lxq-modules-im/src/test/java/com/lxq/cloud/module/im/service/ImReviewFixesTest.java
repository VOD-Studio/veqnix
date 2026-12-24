package com.lxq.cloud.module.im.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.im.attachment.ImAttachmentService;
import com.lxq.cloud.module.im.entity.ImMessage;
import com.lxq.cloud.module.im.federation.ImFederationStore;
import com.lxq.cloud.module.im.group.entity.ImGroupMember;
import com.lxq.cloud.module.im.group.mapper.ImGroupMemberMapper;
import com.lxq.cloud.module.im.group.service.ImGroupMessageService;
import com.lxq.cloud.module.im.mapper.ImConversationMapper;
import com.lxq.cloud.module.im.mapper.ImMessageMapper;
import com.lxq.cloud.module.im.mapper.ImUserMapper;
import com.lxq.cloud.module.im.vo.ImUserProfileVO;
import com.lxq.common.core.exception.ServiceException;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 第 3 批代码审查修复回归：资料卡联系方式脱敏、单聊撤回条件更新、禁言者不能拍一拍。
 */
class ImReviewFixesTest
{
    // ============ 资料卡脱敏 ============

    private static ImUserProfileVO profile(Long userId)
    {
        ImUserProfileVO profile = new ImUserProfileVO();
        profile.setUserId(userId);
        profile.setEmail("zhangsan@example.com");
        profile.setPhonenumber("13812345678");
        return profile;
    }

    @Test
    void othersProfileHasMaskedContacts()
    {
        ImUserMapper userMapper = mock(ImUserMapper.class);
        when(userMapper.selectUserProfile(1L, 2L)).thenReturn(profile(2L));
        ImUserService service = new ImUserService(userMapper, mock(ImOnlineService.class), mock(ApplicationEventPublisher.class));

        ImUserProfileVO view = service.getProfile(1L, 2L);

        assertThat(view.getEmail()).isEqualTo("z***@example.com");
        assertThat(view.getPhonenumber()).isEqualTo("138****5678");
    }

    @Test
    void ownProfileKeepsFullContacts()
    {
        ImUserMapper userMapper = mock(ImUserMapper.class);
        when(userMapper.selectUserProfile(2L, 2L)).thenReturn(profile(2L));
        ImUserService service = new ImUserService(userMapper, mock(ImOnlineService.class), mock(ApplicationEventPublisher.class));

        ImUserProfileVO view = service.getProfile(2L, 2L);

        assertThat(view.getEmail()).isEqualTo("zhangsan@example.com");
        assertThat(view.getPhonenumber()).isEqualTo("13812345678");
    }

    @Test
    void maskingHandlesEdgeCases()
    {
        assertThat(ImUserService.maskEmail(null)).isNull();
        assertThat(ImUserService.maskEmail("")).isEmpty();
        assertThat(ImUserService.maskEmail("@x.com")).isEqualTo("***");
        assertThat(ImUserService.maskPhone("12345")).isEqualTo("****");
    }

    // ============ 单聊撤回 ============

    @Test
    void concurrentSecondRevokeIsRejectedWithoutPush()
    {
        ImMessageMapper messageMapper = mock(ImMessageMapper.class);
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
        ImMessage message = new ImMessage();
        message.setId(9L);
        message.setSenderId(1L);
        message.setMsgType(1);
        message.setDelFlag("0");
        message.setSendTime(LocalDateTime.now());
        when(messageMapper.selectByIdForUpdate(9L)).thenReturn(message);
        when(messageMapper.revokeMessage(9L)).thenReturn(0);
        ImMessageService service = new ImMessageService(messageMapper, mock(ImConversationMapper.class),
                mock(ImConversationService.class), publisher, new ImMessageContentValidator(new ObjectMapper()),
                mock(ImAttachmentService.class));

        assertThatThrownBy(() -> service.revoke(1L, 9L))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("已被撤回");
        verify(publisher, never()).publishEvent(any());
        verify(messageMapper, never()).updateById(any(ImMessage.class));
    }

    // ============ 拍一拍 ============

    @Test
    void mutedMemberCannotPatInGroup()
    {
        ImGroupMemberMapper memberMapper = mock(ImGroupMemberMapper.class);
        ImGroupMember actor = new ImGroupMember();
        actor.setGroupId(10L);
        actor.setUserId(1L);
        actor.setStatus("0");
        actor.setMuted(true);
        when(memberMapper.selectMember(10L, 1L)).thenReturn(actor);
        ImGroupMessageService groupMessageService = mock(ImGroupMessageService.class);
        ImPatService service = new ImPatService(mock(ImUserMapper.class), memberMapper,
                mock(ImConversationMapper.class), mock(ImMessageService.class), groupMessageService, new ObjectMapper(),
                mock(ImFederationStore.class));

        assertThatThrownBy(() -> service.pat(1L, 2L, 10L, null))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("禁言");
        verify(groupMessageService, never()).sendSystemMessage(anyLong(), anyLong(), anyInt(), anyString(), anyString());
    }
}
