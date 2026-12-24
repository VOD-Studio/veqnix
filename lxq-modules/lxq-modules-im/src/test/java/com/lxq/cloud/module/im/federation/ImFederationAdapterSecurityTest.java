package com.lxq.cloud.module.im.federation;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockServletContext;
import org.springframework.test.context.support.TestPropertySourceUtils;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ImFederationAdapterSecurityTest
{
    private static final String CAPABILITIES = ImFederationAdapterController.PATH + "/capabilities";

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
                    .andExpect(jsonPath("$.capabilities").isArray())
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

    private AnnotationConfigWebApplicationContext context(boolean enabled)
    {
        var context = new AnnotationConfigWebApplicationContext();
        context.setServletContext(new MockServletContext());
        TestPropertySourceUtils.addInlinedPropertiesToEnvironment(context,
                "lxq.im.federation.enabled=" + enabled, "lxq.im.federation.adapter-secret=adapter-test-key");
        context.register(Fixture.class, ImFederationAdapterController.class, ImFederationAdapterSecurity.class);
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
    }
}
