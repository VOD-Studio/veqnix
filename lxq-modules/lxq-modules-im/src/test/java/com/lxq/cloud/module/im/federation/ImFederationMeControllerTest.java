package com.lxq.cloud.module.im.federation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.im.controller.ImFederationMeController;
import com.lxq.cloud.module.im.federation.ImFederationPreferenceService.Preferences;
import com.lxq.cloud.module.im.group.service.ImFederationControlClient;
import com.lxq.common.core.context.SecurityContextHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ImFederationMeControllerTest
{
    @AfterEach
    void clearContext()
    {
        SecurityContextHolder.remove();
    }

    private MockMvc mvc(boolean enabled)
    {
        SecurityContextHolder.setUserId("501");
        var preferences = mock(ImFederationPreferenceService.class);
        when(preferences.get(501L)).thenReturn(new Preferences(true, false, true));
        var control = new ImFederationControlClient(new ObjectMapper(), enabled, "http://127.0.0.1:12345", "test", "lxq.example");
        return MockMvcBuilders.standaloneSetup(new ImFederationMeController(control, preferences)).build();
    }

    @Test
    void disabledSiteStillServesMeWithoutAddress()
            throws Exception
    {
        mvc(false).perform(get("/api/im/federation/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.available").value(false))
                .andExpect(jsonPath("$.data.myAddress").value(nullValue()))
                .andExpect(jsonPath("$.data.allowFederatedDm").value(false))
                .andExpect(jsonPath("$.data.shareReadReceipts").value(false))
                .andExpect(jsonPath("$.data.sharePresence").value(false));
    }

    @Test
    void usesLoggedInIdentityEvenWithAnotherIdInQuery() throws Exception
    {
        mvc(true).perform(get("/api/im/federation/me?userId=999"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.available").value(true))
                .andExpect(jsonPath("$.data.myAddress").value("501@lxq.example"))
                .andExpect(jsonPath("$.data.allowFederatedDm").value(true))
                .andExpect(jsonPath("$.data.shareReadReceipts").value(false))
                .andExpect(jsonPath("$.data.sharePresence").value(true));
    }
}
