package com.lxq.cloud.module.email.controller;

import com.lxq.common.core.constant.EmailVerificationConstants;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EmailVerificationControllerTest
{
    @Test
    void onlyChangeEmailGetsAnHttpsNavigationLink()
    {
        String scene = EmailVerificationConstants.SCENE_CHANGE_EMAIL;
        String origin = "https://portal.example.org/";
        assertTrue(EmailVerificationController.returnLink(scene, origin)
                .contains("href=\"https://portal.example.org/app/verify-email\""));
        assertEquals("", EmailVerificationController.returnLink("REGISTER", origin));
        for (String value : new String[]{"", "http://localhost", "https://example.org/?email=x", "https://evil@example.org"})
            assertEquals("", EmailVerificationController.returnLink(scene, value));
    }
}
