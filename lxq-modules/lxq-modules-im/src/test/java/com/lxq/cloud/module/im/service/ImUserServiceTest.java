package com.lxq.cloud.module.im.service;

import com.lxq.cloud.module.im.dto.ImFriendRemarkRequest;
import com.lxq.cloud.module.im.dto.ImProfileUpdateRequest;
import com.lxq.cloud.module.im.mapper.ImUserMapper;
import com.lxq.cloud.module.im.vo.ImUserProfileVO;
import com.lxq.common.core.event.UserProfileChangedEvent;
import com.lxq.common.core.exception.ServiceException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 好友私有备注的设置、恢复昵称与越权边界测试。 */
@ExtendWith(MockitoExtension.class)
class ImUserServiceTest
{
    private static final String ANDROID_APP_ID = "1000000001";

    @Mock
    private ImUserMapper userMapper;

    @Mock
    private ImOnlineService onlineService;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @InjectMocks
    private ImUserService userService;

    @Test
    void invitationOnlyForOfflineLocalQqAccounts()
    {
        var peer = new com.lxq.cloud.module.im.vo.ImUserVO();
        when(userMapper.selectAvailableUserById(2L)).thenReturn(peer);
        assertThatThrownBy(() -> userService.qqInvite(1L, 1L, "https://example.org"))
                .isInstanceOf(ServiceException.class);
        assertThatThrownBy(() -> userService.qqInvite(1L, 2L, "https://example.org"))
                .hasMessageContaining("未绑定");
        peer.setQqBound(true);
        when(onlineService.isOnline(2L)).thenReturn(true, false);
        assertThatThrownBy(() -> userService.qqInvite(1L, 2L, "https://example.org"))
                .hasMessageContaining("在线");
        var sender = new com.lxq.cloud.module.im.vo.ImUserVO();
        sender.setNickName("小云".repeat(20));
        when(userMapper.selectAvailableUserById(1L)).thenReturn(sender);
        var card = userService.qqInvite(1L, 2L, "https://example.org/");
        assertThat(card.title()).hasSizeLessThanOrEqualTo(30).endsWith("邀请你上线云门户");
        assertThat(card.targetUrl()).isEqualTo("https://example.org/app/qq-invite?user=1");
        assertThat(card.copyText()).contains(card.targetUrl());
        assertThat(new com.fasterxml.jackson.databind.ObjectMapper().valueToTree(card).toString())
                .doesNotContainIgnoringCase("openid");
        verify(userMapper, never()).selectQqAndroidOpenid(any(), any());
    }

    @Test
    void invitationCarriesTargetOpenidsOnlyWhenBothBoundThroughMobileQq()
    {
        var peer = new com.lxq.cloud.module.im.vo.ImUserVO();
        peer.setQqBound(true);
        when(userMapper.selectAvailableUserById(2L)).thenReturn(peer);

        // 仅知道用户 ID 或单方面发起会话无法读取任何 OpenID。
        assertThat(userService.qqRecipient(1L, 2L, ANDROID_APP_ID)).isNull();
        verify(userMapper, never()).selectQqAndroidOpenid(any(), any());
        when(userMapper.hasReceivedDirectMessage(1L, 2L)).thenReturn(true);
        assertThat(userService.qqRecipient(1L, 2L, ANDROID_APP_ID)).isNull();
        verify(userMapper, never()).selectQqAndroidOpenid(2L, ANDROID_APP_ID);
        when(userMapper.selectQqAndroidOpenid(1L, ANDROID_APP_ID)).thenReturn("user-openid");
        assertThat(userService.qqRecipient(1L, 2L, ANDROID_APP_ID)).isNull();
        when(userMapper.selectQqAndroidOpenid(2L, ANDROID_APP_ID)).thenReturn("target-openid");
        var targeted = userService.qqRecipient(1L, 2L, ANDROID_APP_ID);
        assertThat(targeted.appId()).isEqualTo(ANDROID_APP_ID);
        assertThat(targeted.targetOpenid()).isEqualTo("target-openid");
        assertThat(targeted.userOpenid()).isEqualTo("user-openid");
    }

    @Test
    void shouldUpsertPrivateFriendRemark()
    {
        ImUserProfileVO original = profile(2L, "张三", "张三");
        ImUserProfileVO updated = profile(2L, "张三", "老张");
        when(userMapper.selectUserProfile(1L, 2L)).thenReturn(original, updated);

        ImFriendRemarkRequest request = new ImFriendRemarkRequest();
        request.setRemark("  老张  ");

        ImUserProfileVO result = userService.updateFriendRemark(1L, 2L, request);

        verify(userMapper).upsertFriendRemark(1L, 2L, "老张");
        verifyNoInteractions(eventPublisher);
        assertThat(result.getRemark()).isEqualTo("老张");
    }

    @Test
    void shouldDeleteCustomRemarkWhenInputIsBlank()
    {
        ImUserProfileVO original = profile(2L, "张三", "老张");
        ImUserProfileVO restored = profile(2L, "张三", "张三");
        when(userMapper.selectUserProfile(1L, 2L)).thenReturn(original, restored);

        ImFriendRemarkRequest request = new ImFriendRemarkRequest();
        request.setRemark("   ");

        ImUserProfileVO result = userService.updateFriendRemark(1L, 2L, request);

        verify(userMapper).deleteFriendRemark(1L, 2L);
        verify(userMapper, never()).upsertFriendRemark(1L, 2L, "");
        assertThat(result.getRemark()).isEqualTo("张三");
    }

    @Test
    void shouldRejectRemarkForSelf()
    {
        ImFriendRemarkRequest request = new ImFriendRemarkRequest();
        request.setRemark("自己");

        assertThatThrownBy(() -> userService.updateFriendRemark(1L, 1L, request))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("不能给自己");
        verify(userMapper, never()).upsertFriendRemark(1L, 1L, "自己");
    }

    @Test
    void shouldNotifyProfileChangeWithoutReplacingOmittedPatSuffix()
    {
        ImProfileUpdateRequest request = new ImProfileUpdateRequest();
        request.setSignature("  新签名  ");
        ImUserProfileVO before = profile(1L, "张三", "张三");
        ImUserProfileVO after = profile(1L, "张三", "张三");
        before.setPatSuffix("的手");
        after.setPatSuffix("的手");
        after.setSignature("新签名");
        when(userMapper.selectUserProfile(1L, 1L)).thenReturn(before, after);
        when(userMapper.updateImProfile(1L, "新签名", null)).thenReturn(1);

        assertThat(userService.updateMyProfile(1L, request).getSignature()).isEqualTo("新签名");
        verify(eventPublisher).publishEvent(new UserProfileChangedEvent(1L));
    }

    @Test
    void unavailableProfileUsesNotFoundCode()
    {
        assertThatThrownBy(() -> userService.getProfile(1L, 2L))
                .isInstanceOfSatisfying(ServiceException.class, error -> assertThat(error.getCode()).isEqualTo(404));
    }

    private ImUserProfileVO profile(Long userId, String nickName, String remark)
    {
        ImUserProfileVO profile = new ImUserProfileVO();
        profile.setUserId(userId);
        profile.setUserName("user" + userId);
        profile.setNickName(nickName);
        profile.setRemark(remark);
        return profile;
    }
}
