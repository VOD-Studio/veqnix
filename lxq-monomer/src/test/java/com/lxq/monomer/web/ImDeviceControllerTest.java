package com.lxq.monomer.web;

import com.lxq.cloud.module.im.realtime.ImUnreadSignals;
import com.lxq.cloud.module.im.service.ImConversationService;
import com.lxq.cloud.module.im.vo.ImUnreadVO;
import com.lxq.cloud.module.im.vo.ImNotificationPreview;
import com.lxq.common.core.constant.CacheConstants;
import com.lxq.common.core.context.SecurityContextHolder;
import com.lxq.common.core.domain.R;
import com.lxq.common.redis.service.RedisService;
import com.lxq.system.api.model.LoginUser;
import com.lxq.system.service.ISysPermissionService;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ImDeviceControllerTest
{
    private final String grant = "a".repeat(64);
    private final StringRedisTemplate strings = mock(StringRedisTemplate.class);
    private final RedisService redis = mock(RedisService.class);
    private final ISysPermissionService permissions = mock(ISysPermissionService.class);
    private final ImConversationService messages = mock(ImConversationService.class);
    private final ImUnreadSignals signals = new ImUnreadSignals();
    private final DevicePush push = mock(DevicePush.class);
    private final ImDeviceController controller = new ImDeviceController(strings, redis, permissions, messages, signals, push);
    private final LoginUser user = new LoginUser();

    @SuppressWarnings("unchecked")
    ImDeviceControllerTest()
    {
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(push.key()).thenReturn("");
        when(strings.opsForValue()).thenReturn(values);
        when(values.get("im:device:key:" + grant)).thenReturn("s1");
        when(values.get("im:device:session:s1")).thenReturn(grant);
        user.setUserid(70L);
        user.setToken("s1");
        when(redis.getCacheObject(CacheConstants.LOGIN_TOKEN_KEY + "s1")).thenReturn(user);
        when(redis.getExpire(CacheConstants.LOGIN_TOKEN_KEY + "s1")).thenReturn(3600L);
        when(permissions.loadLoginPermissions(user)).thenReturn(true);
        when(messages.unreadSummary(70L)).thenReturn(new ImUnreadVO(6, Map.of(9L, 2, 8L, 0), Map.of(9L, 4)));
    }

    @Test
    void registrationRenewalAndRevocationStayWithinLoginLifetime()
    {
        SecurityContextHolder.setUserId("70");
        SecurityContextHolder.setUserKey("s1");
        try
        {
            var response = controller.subscribe();
            assertThat(((R<?>) response.getBody()).getData()).isEqualTo(Map.of("owner", "70", "grant", grant));
            assertThat(response.getHeaders().getCacheControl()).contains("no-store");
            verify(strings.opsForValue()).set("im:device:key:" + grant, "s1", Duration.ofHours(1));
            when(redis.getExpire(CacheConstants.LOGIN_TOKEN_KEY + "s1")).thenReturn(7200L);
            controller.unread(grant, "", "");
            verify(strings).expire("im:device:session:s1", Duration.ofHours(2));
            verify(strings).expire("im:device:key:" + grant, Duration.ofHours(2));
            when(strings.execute(org.mockito.ArgumentMatchers.<RedisScript<String>>any(),
                    eq(List.of("im:device:session:s1")))).thenReturn(grant);
            controller.unsubscribe();
            verify(strings).delete("im:device:key:" + grant);
            verify(strings).delete("im:device:details:" + grant);
            verify(push).remove(70L, grant);
            when(strings.opsForValue().get("im:device:session:s1")).thenReturn(null);
            assertThat(((ResponseEntity<?>) controller.unread(grant, "", "").getResult()).getStatusCode().value()).isEqualTo(401);
            when(redis.getExpire(CacheConstants.LOGIN_TOKEN_KEY + "s1")).thenReturn(-2L);
            assertThat(controller.subscribe().getStatusCode().value()).isEqualTo(401);
        }
        finally
        {
            SecurityContextHolder.remove();
        }
    }

    @Test
    void pushRegistrationRequiresCurrentSubscriptionAndCanBeRemovedIndependently() throws Exception
    {
        SecurityContextHolder.setUserId("70");
        SecurityContextHolder.setUserKey("s1");
        try {
            var mvc = MockMvcBuilders.standaloneSetup(controller).build();
            var registration = new DevicePush.Registration("key", "registration", "instance");
            String body = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(registration);
            String url = "/api/im/device/push";
            when(push.bind(70L, grant, registration, Duration.ofHours(1))).thenReturn(true);
            mvc.perform(post(url).contentType("application/json").content(body)).andExpect(jsonPath("$.code").value(R.SUCCESS));
            mvc.perform(delete(url)).andExpect(jsonPath("$.code").value(R.SUCCESS));
            verify(push).remove(70L, grant);
            verify(strings, never()).delete("im:device:key:" + grant);
            when(strings.opsForValue().get("im:device:key:" + grant)).thenReturn("s2");
            mvc.perform(post(url).contentType("application/json").content(body)).andExpect(jsonPath("$.code").value(R.FAIL));
            verify(push, times(1)).bind(any(), anyString(), any(), any());
        } finally {
            SecurityContextHolder.remove();
        }
    }

    @Test
    void mobileHttpContractAndAsyncWakeup() throws Exception
    {
        var mvc = MockMvcBuilders.standaloneSetup(controller).build();
        String url = "/api/im/device/unread";
        var missing = mvc.perform(get(url)).andExpect(request().asyncStarted()).andReturn();
        mvc.perform(asyncDispatch(missing)).andExpect(status().isUnauthorized());
        var first = mvc.perform(get(url).header("X-Device-Grant", grant))
                .andExpect(request().asyncStarted()).andReturn();
        var snapshot = mvc.perform(asyncDispatch(first)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.owner").value("70"))
                .andExpect(jsonPath("$.counts['9']").value(2))
                .andExpect(jsonPath("$.counts.g9").value(4))
                .andExpect(jsonPath("$.grant").doesNotExist()).andReturn();
        String cursor = new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree(snapshot.getResponse().getContentAsString()).get("cursor").asText();
        var pending = mvc.perform(get(url).header("X-Device-Grant", grant)
                .header("X-Unread-Cursor", cursor)).andExpect(request().asyncStarted()).andReturn();
        verify(push).acknowledge(grant, cursor);
        signals.changed(70L);
        mvc.perform(asyncDispatch(pending)).andExpect(status().isNoContent()).andExpect(content().string(""));
    }

    @Test
    void previewTokenIsIndependentAndFailsClosedOnInvalidSubscription()
    {
        SecurityContextHolder.setUserId("70");
        SecurityContextHolder.setUserKey("s1");
        try {
            var response = controller.enableDetails();
            assertThat(response.getHeaders().getCacheControl()).contains("no-store");
            var body = (Map<?, ?>) ((R<?>) response.getBody()).getData();
            assertThat(body.get("owner")).isEqualTo("70");
            String token = (String) body.get("token");
            assertThat(token).matches("[a-f0-9]{64}").isNotEqualTo(grant);
            verify(strings.opsForValue()).set("im:device:details:" + grant, token, Duration.ofHours(1));
            controller.disableDetails();
            verify(strings).delete("im:device:details:" + grant);
            verify(strings, never()).delete("im:device:key:" + grant);
            when(strings.opsForValue().get("im:device:key:" + grant)).thenReturn("s2");
            assertThat(controller.enableDetails().getStatusCode().value()).isEqualTo(401);
        } finally {
            SecurityContextHolder.remove();
        }
    }

    @Test
    void unavailablePreviewQueryStillDeliversUnreadCounts()
    {
        String token = "c".repeat(64);
        when(strings.opsForValue().get("im:device:details:" + grant)).thenReturn(token);
        when(messages.notificationPreviews(eq(70L), anyMap())).thenThrow(
                new org.springframework.dao.DataRetrievalFailureException("test"));
        var result = (Map<?, ?>) ((ResponseEntity<?>) controller.unread(grant, "", token).getResult()).getBody();
        assertThat(result.get("previews")).isNull();
        assertThat(result.get("counts")).isEqualTo(Map.of("9", 2, "g9", 4));
        assertThat(result.get("previewAllowed")).isEqualTo(true);
    }

    @Test
    void detailsNeedAnAdditionalActiveKeyAndNeverExposeStructuredContent()
    {
        var previews = new java.util.TreeMap<String, ImNotificationPreview>();
        ImNotificationPreview.add(previews, "9", "小林", null, 5, "{\"text\":\"周末\\n见\",\"quoteText\":\"旧正文\"}");
        ImNotificationPreview.add(previews, "g9", "小陈", "同学群", 2, "{\"url\":\"私有地址\"}");
        ImNotificationPreview.add(previews, "g8", "小王", "同学群", 4, "已撤回");
        assertThat(previews).containsOnly(Map.entry("9", new ImNotificationPreview("小林", "周末 见")),
                Map.entry("g9", new ImNotificationPreview("小陈 · 同学群", "[图片]")));
        String key = "b".repeat(64);
        when(strings.opsForValue().get("im:device:details:" + grant)).thenReturn(key);
        when(messages.notificationPreviews(eq(70L), anyMap())).thenReturn(previews);
        var denied = (Map<?, ?>) ((ResponseEntity<?>) controller.unread(grant, "", grant).getResult()).getBody();
        assertThat(denied.get("previews")).isNull();
        verify(messages, never()).notificationPreviews(any(), anyMap());
        var allowed = (Map<?, ?>) ((ResponseEntity<?>) controller.unread(grant, "", key).getResult()).getBody();
        assertThat(allowed.get("previews")).isEqualTo(previews);
        assertThat(allowed.get("cursor")).isNotEqualTo(denied.get("cursor"));
        when(strings.opsForValue().get("im:device:details:" + grant)).thenReturn(null);
        var revoked = (Map<?, ?>) ((ResponseEntity<?>) controller.unread(grant, (String) allowed.get("cursor"), key).getResult()).getBody();
        assertThat(revoked.get("previews")).isNull();
        assertThat(revoked.get("previewAllowed")).isEqualTo(false);
    }

    @Test
    void staleCompletionCannotRemoveNewerPoll()
    {
        Runnable first = mock(Runnable.class);
        Runnable next = mock(Runnable.class);
        Runnable complete = signals.subscribe(70L, "s1", first);
        signals.subscribe(70L, "s1", next);
        verify(first).run();
        complete.run();
        signals.changed(70L);
        verify(next).run();
    }

    @Test
    void invalidAndRevokedSessionsNeverReadMessages()
    {
        for (String key : new String[]{"", "invalid", "d".repeat(64)})
            assertThat(((ResponseEntity<?>) controller.unread(key, "", "").getResult()).getStatusCode().value()).isEqualTo(401);
        when(permissions.loadLoginPermissions(user)).thenReturn(false);
        assertThat(((ResponseEntity<?>) controller.unread(grant, "", "").getResult()).getStatusCode().value()).isEqualTo(401);
        when(redis.getCacheObject(CacheConstants.LOGIN_TOKEN_KEY + "s1")).thenReturn(null);
        assertThat(((ResponseEntity<?>) controller.unread(grant, "", "").getResult()).getStatusCode().value()).isEqualTo(401);
        verifyNoInteractions(messages);
    }

    @Test
    void snapshotsSeparateGroupsAndOnlyWakeTheOwner()
    {
        ResponseEntity<?> response = ((ResponseEntity<?>) controller.unread(grant, "", "").getResult());
        Map<?, ?> snapshot = (Map<?, ?>) response.getBody();
        assertThat(snapshot.get("owner")).isEqualTo("70");
        assertThat(snapshot.get("counts")).isEqualTo(Map.of("9", 2, "g9", 4));
        String cursor = (String) snapshot.get("cursor");
        var pending = controller.unread(grant, cursor, "");
        signals.changed(71L);
        assertThat(pending.hasResult()).isFalse();
        signals.changed(70L);
        assertThat(((ResponseEntity<?>) pending.getResult()).getStatusCode().value()).isEqualTo(204);
        when(messages.unreadSummary(70L)).thenReturn(new ImUnreadVO(0, Map.of(), Map.of()));
        assertThat(((ResponseEntity<?>) controller.unread(grant, cursor, "").getResult()).getStatusCode().value()).isEqualTo(200);
    }
}
