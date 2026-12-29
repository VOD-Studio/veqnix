package com.lxq.cloud.module.im.federation;

import java.util.Map;

import javax.sql.DataSource;

import com.lxq.cloud.module.im.group.service.ImGroupService;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockServletContext;
import org.springframework.test.context.support.TestPropertySourceUtils;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import static org.hamcrest.Matchers.hasItem;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ImFederationAdapterSecurityTest
{
    private static final String CAPABILITIES = ImFederationAdapterController.PATH + "/capabilities";
    private static final String BOT_FUNCTIONS = ImFederationAdapterController.PATH + "/bot-functions";

    @Test
    void onlyOneValidAdapterCredentialCanAccessCapabilities() throws Exception
    {
        try (var context = context(true))
        {
            var mvc = MockMvcBuilders.webAppContextSetup(context).build();
            mvc.perform(get(CAPABILITIES)).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.error.code").value("UNAUTHORIZED"));
            mvc.perform(get(CAPABILITIES).header(HttpHeaders.AUTHORIZATION, "Bearer wrong"))
                    .andExpect(status().isUnauthorized());
            mvc.perform(get(CAPABILITIES).header(HttpHeaders.AUTHORIZATION, "Bearer adapter-test-key", "Bearer wrong"))
                    .andExpect(status().isUnauthorized());
            mvc.perform(get(CAPABILITIES).header(HttpHeaders.AUTHORIZATION, "Bearer adapter-test-key"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.adapter_version").value("v1"))
                    .andExpect(jsonPath("$.capabilities", hasItem("ext.bot.functions")))
                    .andExpect(jsonPath("$.supports_push").value(false));
        }
    }

    @Test
    void disabledFederationRegistersNoAdapterEndpoints() throws Exception
    {
        try (var context = context(false))
        {
            MockMvcBuilders.webAppContextSetup(context).build()
                    .perform(get(CAPABILITIES).header(HttpHeaders.AUTHORIZATION, "Bearer adapter-test-key"))
                    .andExpect(status().isNotFound());
        }
    }

    @Test
    void streamsAuthenticatedMediaRangesAndHead() throws Exception
    {
        try (var context = context(true))
        {
            var mvc = MockMvcBuilders.webAppContextSetup(context).build();
            var media = new ImFederationMedia.Download("video/mp4", new ByteArrayResource(new byte[] { 1, 2, 3, 4, 5 }));
            when(context.getBean(ImFederationStore.class).downloadMedia("lxq-fixture")).thenReturn(media);
            String url = ImFederationAdapterController.PATH + "/media/lxq-fixture";

            mvc.perform(head(url)).andExpect(status().isUnauthorized());
            mvc.perform(head(url).header(HttpHeaders.AUTHORIZATION, "Bearer adapter-test-key"))
                    .andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaders.ACCEPT_RANGES, "bytes"))
                    .andExpect(header().string(HttpHeaders.CONTENT_LENGTH, "5"))
                    .andExpect(content().string(""));
            mvc.perform(get(url).header(HttpHeaders.AUTHORIZATION, "Bearer adapter-test-key")
                            .header(HttpHeaders.RANGE, "bytes=1-3"))
                    .andExpect(status().isPartialContent())
                    .andExpect(header().string(HttpHeaders.CONTENT_RANGE, "bytes 1-3/5"))
                    .andExpect(content().bytes(new byte[] { 2, 3, 4 }));
            mvc.perform(get(url).header(HttpHeaders.AUTHORIZATION, "Bearer adapter-test-key")
                            .header(HttpHeaders.RANGE, "bytes=10-"))
                    .andExpect(status().isRequestedRangeNotSatisfiable())
                    .andExpect(header().string(HttpHeaders.CONTENT_RANGE, "bytes */5"));
        }
    }

    @Test
    void advertisesOnlyEnabledStandardPoliciesAndKeepsAnnouncementLocal() throws Exception
    {
        try (var context = context(true, Map.of(
                "LXQ_IM_FEDERATION_BOT_FUNCTIONS_BUILTINS", "member.mute, member.invite, message.redact",
                "LXQ_IM_FEDERATION_BOT_FUNCTIONS_APPROVAL", "member.kick,member.mute",
                "LXQ_IM_FEDERATION_BOT_FUNCTIONS_DELEGATION", "",
                "LXQ_IM_FEDERATION_BOT_FUNCTIONS_AUTOMATION", "member.mute,member.invite,member.kick")))
        {
            MockMvcBuilders.webAppContextSetup(context).build()
                    .perform(get(BOT_FUNCTIONS).header(HttpHeaders.AUTHORIZATION, "Bearer adapter-test-key"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.builtins[0]").value("member.mute"))
                    .andExpect(jsonPath("$.builtins[1]").value("member.invite"))
                    .andExpect(jsonPath("$.builtins[2]").value("message.redact"))
                    .andExpect(jsonPath("$.builtins.length()").value(3))
                    .andExpect(jsonPath("$.approval[0]").value("member.mute"))
                    .andExpect(jsonPath("$.approval.length()").value(1))
                    .andExpect(jsonPath("$.delegation").isEmpty())
                    .andExpect(jsonPath("$.automation[0]").value("member.mute"))
                    .andExpect(jsonPath("$.automation[1]").value("member.invite"))
                    .andExpect(jsonPath("$.automation.length()").value(2))
                    .andExpect(jsonPath("$.items[0].name").value("lxq.announcement.update"))
                    .andExpect(jsonPath("$.items[0].ask").value("local_admin"))
                    .andExpect(jsonPath("$.items[0].risk").value("confirm"));
        }
    }

    @Test
    void anEmptySiteCatalogDoesNotExposeDisabledOperations() throws Exception
    {
        try (var context = context(true, Map.of(
                "LXQ_IM_FEDERATION_BOT_FUNCTIONS_BUILTINS", "",
                "LXQ_IM_FEDERATION_BOT_FUNCTIONS_ANNOUNCEMENT", "false")))
        {
            var mvc = MockMvcBuilders.webAppContextSetup(context).build();
            mvc.perform(get(BOT_FUNCTIONS)).andExpect(status().isUnauthorized());
            mvc.perform(get(BOT_FUNCTIONS).header(HttpHeaders.AUTHORIZATION, "Bearer adapter-test-key"))
                    .andExpect(status().isOk())
                    .andExpect(content().json("{\"builtins\":[],\"approval\":[],\"delegation\":[],\"automation\":[],\"items\":[]}"));
            for (String action : new String[] { "preview", "execute" })
            {
                String route = BOT_FUNCTIONS + "/lxq.announcement.update/" + action;
                mvc.perform(post(route).contentType(MediaType.APPLICATION_JSON).content("{}"))
                        .andExpect(status().isUnauthorized());
                mvc.perform(post(route).header(HttpHeaders.AUTHORIZATION, "Bearer adapter-test-key")
                                .contentType(MediaType.APPLICATION_JSON).content("{}"))
                        .andExpect(status().isNotFound());
            }
        }
    }

    private AnnotationConfigWebApplicationContext context(boolean enabled)
    {
        return context(enabled, Map.of());
    }

    private AnnotationConfigWebApplicationContext context(boolean enabled, Map<String, Object> environment)
    {
        var context = new AnnotationConfigWebApplicationContext();
        context.getEnvironment().getPropertySources().addFirst(new SystemEnvironmentPropertySource("test-env", environment));
        context.setServletContext(new MockServletContext());
        TestPropertySourceUtils.addInlinedPropertiesToEnvironment(context,
                "lxq.im.federation.enabled=" + enabled, "lxq.im.federation.adapter-secret=adapter-test-key");
        context.register(Fixture.class, ImFederationAdapterController.class, ImFederationAdapterSecurity.class,
                ImFederationBotFunctions.class);
        context.refresh();
        return context;
    }

    @Configuration
    @EnableWebMvc
    static class Fixture
    {
        @Bean
        ImFederationStore store()
        {
            return mock(ImFederationStore.class);
        }

        @Bean DataSource imDataSource() { return mock(DataSource.class); }

        @Bean ImGroupService groups() { return mock(ImGroupService.class); }
    }
}
