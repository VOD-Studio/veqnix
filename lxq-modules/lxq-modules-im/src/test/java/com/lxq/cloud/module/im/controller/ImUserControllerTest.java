package com.lxq.cloud.module.im.controller;

import com.lxq.cloud.module.im.service.ImPatService;
import com.lxq.cloud.module.im.service.ImUserService;
import com.lxq.common.core.context.SecurityContextHolder;
import com.lxq.common.redis.service.RedisService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.concurrent.TimeUnit;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ImUserControllerTest
{
    @AfterEach
    void clearContext()
    {
        SecurityContextHolder.remove();
    }

    @Test
    void recipientIsSessionBoundRateLimitedAndNotCacheable() throws Exception
    {
        SecurityContextHolder.setUserId("501");
        var users = mock(ImUserService.class);
        var redis = mock(RedisService.class);
        var controller = new ImUserController(users, mock(ImPatService.class), redis);
        ReflectionTestUtils.setField(controller, "androidClientId", "12345");
        var mvc = MockMvcBuilders.standaloneSetup(controller).build();
        String url = "/api/im/users/701/qq-invite/recipient";
        mvc.perform(post(url).header("X-Invite-From", "502").header("X-QQ-App-Id", "12345"))
                .andExpect(status().isForbidden());
        mvc.perform(post(url).header("X-Invite-From", "501").header("X-QQ-App-Id", "99999"))
                .andExpect(header().string("X-Invite-Status", "unavailable"))
                .andExpect(jsonPath("$.data").doesNotExist());
        mvc.perform(post(url).header("X-Invite-From", "501").header("X-QQ-App-Id", "12345")
                        .header("Sec-Fetch-Mode", "cors"))
                .andExpect(jsonPath("$.data").doesNotExist());
        verifyNoInteractions(redis, users);
        when(redis.increment("im:qq-invite:501", 1, TimeUnit.MINUTES)).thenReturn(12L, 13L);
        when(users.qqRecipient(501L, 701L, "12345"))
                .thenReturn(new ImUserService.QqRecipient("12345", "recipient", "sender"));
        mvc.perform(post(url).header("X-Invite-From", "501").header("X-QQ-App-Id", "12345"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("X-Invite-Status", "directed"))
                .andExpect(jsonPath("$.data.targetOpenid").value("recipient"))
                .andExpect(jsonPath("$.data.userOpenid").value("sender"));
        mvc.perform(post(url).header("X-Invite-From", "501").header("X-QQ-App-Id", "12345"))
                .andExpect(header().string("X-Invite-Status", "limited"))
                .andExpect(jsonPath("$.data").doesNotExist());
        verify(users).qqRecipient(501L, 701L, "12345");
    }
}
