package com.lxq.system;

import com.lxq.common.core.config.SiteIntegrationKeys;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.system.domain.SysIntegrationConfig;
import com.lxq.system.mapper.SysIntegrationConfigMapper;
import com.lxq.system.service.impl.SiteIntegrationCipher;
import com.lxq.system.service.impl.SiteIntegrationConfigService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class SiteIntegrationConfigServiceTest
{
    private Map<String, SysIntegrationConfig> store;
    private SysIntegrationConfigMapper mapper;
    private MockEnvironment env;
    private SiteIntegrationCipher cipher;
    private SiteIntegrationConfigService service;

    @BeforeEach
    void setUp()
    {
        store = new LinkedHashMap<>();
        mapper = mock(SysIntegrationConfigMapper.class);
        when(mapper.selectAll()).thenAnswer(inv -> new ArrayList<>(store.values()));
        when(mapper.upsert(any(SysIntegrationConfig.class))).thenAnswer(inv -> {
            SysIntegrationConfig item = inv.getArgument(0);
            store.put(item.getConfigKey(), item);
            return 1;
        });
        when(mapper.deleteByKey(anyString())).thenAnswer(inv -> {
            String key = inv.getArgument(0);
            return store.remove(key) == null ? 0 : 1;
        });

        env = new MockEnvironment()
                .withProperty("spring.mail.host", "smtp.env.example")
                .withProperty("spring.mail.password", "env-secret-fallback-9999")
                .withProperty("LXQ_PUBLIC_ORIGIN", "https://env.example");
        cipher = new SiteIntegrationCipher("unit-test-master-encryption-key-2026");
        service = new SiteIntegrationConfigService(mapper, cipher, env);
        service.init();
    }

    @Test
    void cipherEncryptsWithRandomIvAndRejectsMissingOrWrongKey()
    {
        assertTrue(cipher.available());
        String c1 = cipher.encrypt("super-secret-value");
        String c2 = cipher.encrypt("super-secret-value");
        assertTrue(c1.startsWith("v1:"));
        assertNotEquals(c1, c2);
        assertEquals("super-secret-value", cipher.decrypt(c1));
        assertEquals("super-secret-value", cipher.decrypt(c2));

        SiteIntegrationCipher wrongKey = new SiteIntegrationCipher("another-master-encryption-key-9999");
        assertThrows(IllegalStateException.class, () -> wrongKey.decrypt(c1));

        SiteIntegrationCipher shortKey = new SiteIntegrationCipher("too-short");
        assertFalse(shortKey.available());
        assertThrows(ServiceException.class, () -> shortKey.encrypt("abc"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void saveGroupEncryptsSecretsNeverReturnsPlaintextAndPreservesBlankSecrets()
    {
        Map<String, Object> view = service.saveGroup(
                SiteIntegrationKeys.GROUP_MAIL,
                Map.of(
                        SiteIntegrationKeys.MAIL_SMTP_HOST, "smtp.custom.example",
                        SiteIntegrationKeys.MAIL_SMTP_PORT, "587",
                        SiteIntegrationKeys.MAIL_SMTP_PASSWORD, "my-smtp-auth-code-1234"
                ),
                List.of(),
                "admin");

        // 库中落盘为密文而非明文
        SysIntegrationConfig storedPwd = store.get(SiteIntegrationKeys.MAIL_SMTP_PASSWORD);
        assertNotNull(storedPwd);
        assertTrue(storedPwd.getConfigValue().startsWith("v1:"));
        assertFalse(storedPwd.getConfigValue().contains("my-smtp-auth-code-1234"));

        // 运行时 Provider 返回解密后的最新值
        assertEquals("my-smtp-auth-code-1234", service.get(SiteIntegrationKeys.MAIL_SMTP_PASSWORD).orElse(""));
        assertEquals("smtp.custom.example", service.get(SiteIntegrationKeys.MAIL_SMTP_HOST).orElse(""));
        assertEquals(587, service.getInt(SiteIntegrationKeys.MAIL_SMTP_PORT, 465));

        // 后台视图永不回显明文，仅返回脱敏掩码
        Map<String, Map<String, Map<String, Object>>> groups =
                (Map<String, Map<String, Map<String, Object>>>) view.get("groups");
        Map<String, Object> pwdItem = groups.get(SiteIntegrationKeys.GROUP_MAIL)
                .get(SiteIntegrationKeys.MAIL_SMTP_PASSWORD);
        assertEquals("", pwdItem.get("value"));
        assertEquals("my-****1234", pwdItem.get("masked"));
        assertEquals("db", pwdItem.get("source"));
        assertEquals(true, pwdItem.get("configured"));

        // 留空保存不覆盖已有密文
        service.saveGroup(
                SiteIntegrationKeys.GROUP_MAIL,
                Map.of(
                        SiteIntegrationKeys.MAIL_SMTP_HOST, "smtp.updated.example",
                        SiteIntegrationKeys.MAIL_SMTP_PASSWORD, ""
                ),
                List.of(),
                "admin");
        assertEquals("my-smtp-auth-code-1234", service.get(SiteIntegrationKeys.MAIL_SMTP_PASSWORD).orElse(""));
        assertEquals("smtp.updated.example", service.get(SiteIntegrationKeys.MAIL_SMTP_HOST).orElse(""));

        // 显式 clearKeys 后删除后台覆盖，回退环境变量
        Map<String, Object> clearedView = service.saveGroup(
                SiteIntegrationKeys.GROUP_MAIL,
                Map.of(),
                List.of(SiteIntegrationKeys.MAIL_SMTP_PASSWORD),
                "admin");
        assertFalse(store.containsKey(SiteIntegrationKeys.MAIL_SMTP_PASSWORD));
        assertTrue(service.get(SiteIntegrationKeys.MAIL_SMTP_PASSWORD).isEmpty());
        Map<String, Object> clearedPwdItem = ((Map<String, Map<String, Map<String, Object>>>) clearedView.get("groups"))
                .get(SiteIntegrationKeys.GROUP_MAIL).get(SiteIntegrationKeys.MAIL_SMTP_PASSWORD);
        assertEquals("env", clearedPwdItem.get("source"));
        assertEquals("env****9999", clearedPwdItem.get("masked"));
    }

    @Test
    void rejectsUnknownKeysInvalidPortsAndSsrfExternalUrls()
    {
        // 非法分组与跨分组键
        assertThrows(ServiceException.class, () -> service.saveGroup("unknown", Map.of(), List.of(), "admin"));
        assertThrows(ServiceException.class, () -> service.saveGroup(
                SiteIntegrationKeys.GROUP_SITE,
                Map.of(SiteIntegrationKeys.MAIL_SMTP_HOST, "smtp.example.com"),
                List.of(),
                "admin"));

        // 非法端口
        assertThrows(ServiceException.class, () -> service.saveGroup(
                SiteIntegrationKeys.GROUP_MAIL,
                Map.of(SiteIntegrationKeys.MAIL_SMTP_PORT, "70000"),
                List.of(),
                "admin"));

        // 外部地址 SSRF 与非 HTTPS 防护
        for (String badUrl : List.of(
                "http://api.example.com",
                "https://localhost:8443",
                "https://127.0.0.1",
                "https://10.0.0.1",
                "https://192.168.1.10",
                "https://169.254.169.254",
                "https://internal.local",
                "https://user:pass@api.example.com"))
        {
            assertThrows(ServiceException.class, () -> service.saveGroup(
                    SiteIntegrationKeys.GROUP_WEATHER,
                    Map.of(SiteIntegrationKeys.WEATHER_HF_HOST, badUrl),
                    List.of(),
                    "admin"), "Should reject: " + badUrl);
        }

        // 合法外部 HTTPS 地址应放行并剥离末尾斜杠
        service.saveGroup(
                SiteIntegrationKeys.GROUP_WEATHER,
                Map.of(SiteIntegrationKeys.WEATHER_HF_HOST, "https://api.qweather-demo.example///"),
                List.of(),
                "admin");
        assertEquals("https://api.qweather-demo.example",
                service.get(SiteIntegrationKeys.WEATHER_HF_HOST).orElse(""));
    }

    @Test
    void publicSiteConfigOnlyExposesNonSecretDisplayFields()
    {
        service.saveGroup(
                SiteIntegrationKeys.GROUP_SITE,
                Map.of(
                        SiteIntegrationKeys.SITE_NAME, "开源云门户",
                        SiteIntegrationKeys.SITE_PUBLIC_ORIGIN, "https://portal.example/",
                        SiteIntegrationKeys.SITE_CONTACT_EMAIL, "ops@portal.example",
                        SiteIntegrationKeys.SITE_SIGNATURE_LABEL, "站点签名"
                ),
                List.of(),
                "admin");
        service.saveGroup(
                SiteIntegrationKeys.GROUP_GROUP_BOT,
                Map.of(SiteIntegrationKeys.GROUP_BOT_SEARCH_KEY, "tvly-top-secret-key"),
                List.of(),
                "admin");

        Map<String, Object> pub = service.getPublicSiteConfig();
        assertEquals(4, pub.size());
        assertEquals("开源云门户", pub.get("siteName"));
        assertEquals("https://portal.example", pub.get("publicOrigin"));
        assertEquals("ops@portal.example", pub.get("contactEmail"));
        assertEquals("站点签名", pub.get("signatureLabel"));
        assertFalse(pub.toString().contains("tvly-top-secret-key"));
    }

    @Test
    void featureToggleGroupPersistsBooleanSwitches()
    {
        assertTrue(service.getBoolean(SiteIntegrationKeys.FEATURE_WEB_SEARCH_ENABLED, true));
        assertTrue(service.getBoolean(SiteIntegrationKeys.FEATURE_WEATHER_ENABLED, true));

        service.saveGroup(
                SiteIntegrationKeys.GROUP_FEATURES,
                Map.of(
                        SiteIntegrationKeys.FEATURE_WEB_SEARCH_ENABLED, "false",
                        SiteIntegrationKeys.FEATURE_IMAGE_GEN_ENABLED, "false",
                        SiteIntegrationKeys.FEATURE_WEATHER_ENABLED, "true"
                ),
                List.of(),
                "admin");

        assertFalse(service.getBoolean(SiteIntegrationKeys.FEATURE_WEB_SEARCH_ENABLED, true));
        assertFalse(service.getBoolean(SiteIntegrationKeys.FEATURE_IMAGE_GEN_ENABLED, true));
        assertTrue(service.getBoolean(SiteIntegrationKeys.FEATURE_WEATHER_ENABLED, false));
    }
}
