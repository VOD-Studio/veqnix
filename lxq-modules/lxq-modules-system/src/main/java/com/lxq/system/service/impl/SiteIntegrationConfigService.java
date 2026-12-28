package com.lxq.system.service.impl;

import com.lxq.common.core.config.SiteIntegrationConfigProvider;
import com.lxq.common.core.config.SiteIntegrationKeys;
import com.lxq.common.core.config.SiteIntegrationKeys.FieldSpec;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.system.domain.SysIntegrationConfig;
import com.lxq.system.mapper.SysIntegrationConfigMapper;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.InetAddress;
import java.net.URI;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 站点与外部集成动态配置服务：
 * <ul>
 *   <li>敏感项经 {@link SiteIntegrationCipher} AES-256-GCM 加密落库，对外接口永不回显明文；</li>
 *   <li>进程内原子快照缓存，写操作后立即刷新 + 30 秒定时轮询同步；</li>
 *   <li>读取优先级：后台数据库已配置非空值 &gt; 环境变量 / application.yml 兜底值；</li>
 *   <li>对外部服务地址执行严格 HTTPS + 防 SSRF 校验。</li>
 * </ul>
 */
@Service
public class SiteIntegrationConfigService implements SiteIntegrationConfigProvider
{
    private static final Logger log = LoggerFactory.getLogger(SiteIntegrationConfigService.class);
    private static final Pattern SAFE_ID = Pattern.compile("^[A-Za-z0-9_-]{1,64}$");
    private static final Pattern SIMPLE_EMAIL = Pattern.compile("^[^\\s@]{1,64}@[^\\s@]{1,190}\\.[^\\s@]{2,32}$");
    private static final Set<String> ALLOWED_GROUPS = Set.of(
            SiteIntegrationKeys.GROUP_SITE,
            SiteIntegrationKeys.GROUP_MAIL,
            SiteIntegrationKeys.GROUP_WEATHER,
            SiteIntegrationKeys.GROUP_GROUP_BOT,
            SiteIntegrationKeys.GROUP_FEATURES
    );
    private static final Set<String> BOOLEAN_KEYS = Set.of(
            SiteIntegrationKeys.MAIL_SMTP_SSL,
            SiteIntegrationKeys.MAIL_SMTP_AUTH,
            SiteIntegrationKeys.MAIL_DEBUG_ENABLED,
            SiteIntegrationKeys.MAIL_HR_ENABLED,
            SiteIntegrationKeys.FEATURE_GLOBAL_BOT_ENABLED,
            SiteIntegrationKeys.FEATURE_GLOBAL_BOT_PRIVATE_CHAT_ENABLED,
            SiteIntegrationKeys.FEATURE_GLOBAL_BOT_GROUP_CHAT_ENABLED,
            SiteIntegrationKeys.FEATURE_GLOBAL_BOT_AUTO_FRIEND_ENABLED,
            SiteIntegrationKeys.FEATURE_GLOBAL_BOT_STYLE_MEMORY_ENABLED,
            SiteIntegrationKeys.FEATURE_GLOBAL_BOT_STYLE_MIRROR_ENABLED,
            SiteIntegrationKeys.FEATURE_GROUP_BOT_COLLAB_ENABLED,
            SiteIntegrationKeys.FEATURE_GROUP_BOT_ADMIN_ENABLED,
            SiteIntegrationKeys.FEATURE_GROUP_BOT_GAME_ENABLED,
            SiteIntegrationKeys.FEATURE_GROUP_BOT_ACTIVITY_ENABLED,
            SiteIntegrationKeys.FEATURE_GROUP_BOT_PERSONAL_QUERY_ENABLED,
            SiteIntegrationKeys.FEATURE_GROUP_BOT_PUBLIC_TOOLS_ENABLED,
            SiteIntegrationKeys.FEATURE_WEB_SEARCH_ENABLED,
            SiteIntegrationKeys.FEATURE_WEATHER_ENABLED,
            SiteIntegrationKeys.FEATURE_IMAGE_GEN_ENABLED,
            SiteIntegrationKeys.FEATURE_VIDEO_GEN_ENABLED,
            SiteIntegrationKeys.FEATURE_VOICE_TTS_ENABLED,
            SiteIntegrationKeys.FEATURE_VOICE_TRANSCRIBE_ENABLED,
            SiteIntegrationKeys.FEATURE_VIDEO_VISION_ENABLED
    );
    private static final Set<String> STRICT_HTTPS_EXTERNAL_KEYS = Set.of(
            SiteIntegrationKeys.WEATHER_HF_HOST,
            SiteIntegrationKeys.GROUP_BOT_MEDIA_BASE
    );

    private final SysIntegrationConfigMapper mapper;
    private final SiteIntegrationCipher cipher;
    private final Environment env;

    /** 后台已存记录的解密内存快照（key -> plaintext），仅包含非空有效值。 */
    private volatile Map<String, String> dbCache = Collections.emptyMap();
    /** 存在但因主密钥变更/缺失无法解密的键集合，用于在后台提示管理员重新填写。 */
    private volatile Set<String> undecryptableKeys = Collections.emptySet();

    public SiteIntegrationConfigService(SysIntegrationConfigMapper mapper,
                                        SiteIntegrationCipher cipher,
                                        Environment env)
    {
        this.mapper = mapper;
        this.cipher = cipher;
        this.env = env;
    }

    @PostConstruct
    public void init()
    {
        refresh();
    }

    @Scheduled(fixedDelay = 30000)
    public void scheduledRefresh()
    {
        refresh();
    }

    public synchronized void refresh()
    {
        try
        {
            List<SysIntegrationConfig> rows = mapper.selectAll();
            Map<String, String> next = new LinkedHashMap<>();
            java.util.Set<String> broken = new java.util.LinkedHashSet<>();
            for (SysIntegrationConfig row : rows)
            {
                FieldSpec spec = SiteIntegrationKeys.FIELD_MAP.get(row.getConfigKey());
                if (spec == null || row.getConfigValue() == null || row.getConfigValue().isBlank())
                {
                    continue;
                }
                if (spec.secret() || Boolean.TRUE.equals(row.getIsSecret()))
                {
                    try
                    {
                        String plain = cipher.decrypt(row.getConfigValue());
                        if (!plain.isBlank())
                        {
                            next.put(spec.key(), plain);
                        }
                    }
                    catch (RuntimeException ex)
                    {
                        broken.add(spec.key());
                        log.warn("[IntegrationConfig] 密钥 {} 解密失败: {}", spec.key(), ex.getMessage());
                    }
                }
                else
                {
                    next.put(spec.key(), row.getConfigValue().trim());
                }
            }
            dbCache = Collections.unmodifiableMap(next);
            undecryptableKeys = Collections.unmodifiableSet(broken);
        }
        catch (Exception ex)
        {
            log.warn("[IntegrationConfig] 加载数据库集成配置失败（若尚未执行 V086 迁移属正常），将继续使用环境变量兜底: {}", ex.getMessage());
        }
    }

    @Override
    public Optional<String> get(String key)
    {
        if (key == null || key.isBlank())
        {
            return Optional.empty();
        }
        String value = dbCache.get(key);
        return (value == null || value.isBlank()) ? Optional.empty() : Optional.of(value);
    }

    /** 面向公开页面（免登录）的非敏感站点基础信息。 */
    public Map<String, Object> getPublicSiteConfig()
    {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("siteName", resolveEffective(SiteIntegrationKeys.SITE_NAME));
        out.put("publicOrigin", resolveEffective(SiteIntegrationKeys.SITE_PUBLIC_ORIGIN));
        out.put("contactEmail", resolveEffective(SiteIntegrationKeys.SITE_CONTACT_EMAIL));
        out.put("signatureLabel", resolveEffective(SiteIntegrationKeys.SITE_SIGNATURE_LABEL));
        return out;
    }

    /** 面向超级管理员的分组配置视图：敏感项永不回显明文，仅返回状态与脱敏掩码。 */
    public Map<String, Object> getAdminView()
    {
        refresh();
        Map<String, Map<String, Map<String, Object>>> groups = new LinkedHashMap<>();
        for (String group : List.of(
                SiteIntegrationKeys.GROUP_SITE,
                SiteIntegrationKeys.GROUP_MAIL,
                SiteIntegrationKeys.GROUP_WEATHER,
                SiteIntegrationKeys.GROUP_GROUP_BOT,
                SiteIntegrationKeys.GROUP_FEATURES))
        {
            groups.put(group, new LinkedHashMap<>());
        }

        for (FieldSpec spec : SiteIntegrationKeys.ALL_FIELDS)
        {
            String dbVal = dbCache.get(spec.key());
            boolean broken = undecryptableKeys.contains(spec.key());
            String envVal = readEnvFallback(spec);
            String source;
            if (dbVal != null && !dbVal.isBlank())
            {
                source = "db";
            }
            else if (broken)
            {
                source = "broken";
            }
            else if (!envVal.isBlank())
            {
                source = "env";
            }
            else
            {
                source = "none";
            }

            Map<String, Object> item = new LinkedHashMap<>();
            item.put("secret", spec.secret());
            item.put("source", source);
            item.put("configured", !"none".equals(source) && !"broken".equals(source));
            item.put("hasDbOverride", (dbVal != null && !dbVal.isBlank()) || broken);
            item.put("broken", broken);
            if (spec.secret())
            {
                String effective = (dbVal != null && !dbVal.isBlank()) ? dbVal : envVal;
                item.put("value", "");
                item.put("masked", effective.isBlank() ? "" : maskSecret(effective));
                item.put("envConfigured", !envVal.isBlank());
            }
            else
            {
                String effective = (dbVal != null && !dbVal.isBlank()) ? dbVal : envVal;
                item.put("value", effective);
                item.put("envDefault", envVal);
            }
            groups.get(spec.group()).put(spec.key(), item);
        }

        Map<String, Object> view = new LinkedHashMap<>();
        view.put("encryptionConfigured", cipher.available());
        view.put("groups", groups);
        return view;
    }

    /**
     * 按分组保存配置。
     * <ul>
     *   <li>敏感项：值留空时不覆盖数据库原密文；若在 {@code clearKeys} 中则删除数据库覆盖，回退环境变量。</li>
     *   <li>非敏感项：值为空或在 {@code clearKeys} 中时删除数据库覆盖，回退环境变量/默认值。</li>
     * </ul>
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> saveGroup(String groupCode,
                                         Map<String, String> values,
                                         Collection<String> clearKeys,
                                         String operator)
    {
        if (groupCode == null || !ALLOWED_GROUPS.contains(groupCode))
        {
            throw new ServiceException("不支持的配置分组: " + groupCode);
        }
        Map<String, String> safeValues = values == null ? Collections.emptyMap() : values;
        Set<String> toClear = clearKeys == null ? Collections.emptySet() : Set.copyOf(clearKeys);
        String actor = operator == null ? "" : operator;

        // 先全量校验键白名单与值合法性，避免部分写入
        for (String key : toClear)
        {
            FieldSpec spec = requireGroupField(groupCode, key);
            if (spec == null) throw new ServiceException("非法配置项: " + key);
        }
        for (Map.Entry<String, String> entry : safeValues.entrySet())
        {
            FieldSpec spec = requireGroupField(groupCode, entry.getKey());
            String val = entry.getValue();
            if (val != null && !val.isBlank())
            {
                validateFieldValue(spec, val.trim());
            }
        }

        for (String key : toClear)
        {
            mapper.deleteByKey(key);
        }

        for (Map.Entry<String, String> entry : safeValues.entrySet())
        {
            String key = entry.getKey();
            if (toClear.contains(key))
            {
                continue;
            }
            FieldSpec spec = requireGroupField(groupCode, key);
            String raw = entry.getValue();
            if (spec.secret())
            {
                // 敏感项留空视为保持原值不变
                if (raw == null || raw.isBlank())
                {
                    continue;
                }
                String stored = cipher.encrypt(raw.trim());
                upsertRow(spec, stored, actor);
            }
            else
            {
                String trimmed = raw == null ? "" : normalizeNonSecret(spec, raw.trim());
                if (trimmed.isEmpty())
                {
                    mapper.deleteByKey(key);
                }
                else
                {
                    upsertRow(spec, trimmed, actor);
                }
            }
        }

        refresh();
        return getAdminView();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void saveFeatureToggles(Map<String, String> values, String operator)
    {
        if (values == null || values.isEmpty())
        {
            return;
        }
        Map<String, String> filtered = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : values.entrySet())
        {
            FieldSpec spec = SiteIntegrationKeys.FIELD_MAP.get(entry.getKey());
            if (spec == null || !SiteIntegrationKeys.GROUP_FEATURES.equals(spec.group()))
            {
                throw new ServiceException("不允许通过机器人开关接口修改非功能开关项: " + entry.getKey());
            }
            String v = entry.getValue() == null ? "false" : entry.getValue().trim().toLowerCase(Locale.ROOT);
            filtered.put(entry.getKey(), ("true".equals(v) || "1".equals(v)) ? "true" : "false");
        }
        saveGroup(SiteIntegrationKeys.GROUP_FEATURES, filtered, Collections.emptyList(), operator);
    }

    private void upsertRow(FieldSpec spec, String value, String operator)
    {
        SysIntegrationConfig row = new SysIntegrationConfig();
        row.setConfigKey(spec.key());
        row.setGroupCode(spec.group());
        row.setConfigValue(value);
        row.setIsSecret(spec.secret());
        row.setUpdateBy(operator);
        mapper.upsert(row);
    }

    private FieldSpec requireGroupField(String groupCode, String key)
    {
        FieldSpec spec = SiteIntegrationKeys.FIELD_MAP.get(key);
        if (spec == null || !groupCode.equals(spec.group()))
        {
            throw new ServiceException("配置项不属于当前分组: " + key);
        }
        return spec;
    }

    private void validateFieldValue(FieldSpec spec, String val)
    {
        if (val.length() > (spec.secret() ? 4096 : 512))
        {
            throw new ServiceException("配置项长度超出限制: " + spec.key());
        }
        if (BOOLEAN_KEYS.contains(spec.key()))
        {
            String lower = val.toLowerCase(Locale.ROOT);
            if (!"true".equals(lower) && !"false".equals(lower))
            {
                throw new ServiceException("布尔配置项只能为 true 或 false: " + spec.key());
            }
            return;
        }
        if (SiteIntegrationKeys.MAIL_SMTP_PORT.equals(spec.key()))
        {
            try
            {
                int port = Integer.parseInt(val);
                if (port < 1 || port > 65535)
                {
                    throw new ServiceException("SMTP 端口必须在 1~65535 之间");
                }
            }
            catch (NumberFormatException ex)
            {
                throw new ServiceException("SMTP 端口必须为整数");
            }
            return;
        }
        if (SiteIntegrationKeys.WEATHER_HF_KID.equals(spec.key())
                || SiteIntegrationKeys.WEATHER_HF_SUB.equals(spec.key()))
        {
            if (!SAFE_ID.matcher(val).matches())
            {
                throw new ServiceException("和风天气 Kid / Sub 仅允许字母、数字、下划线和短横线");
            }
            return;
        }
        if (SiteIntegrationKeys.SITE_CONTACT_EMAIL.equals(spec.key())
                || SiteIntegrationKeys.MAIL_DEBUG_TARGET.equals(spec.key())
                || SiteIntegrationKeys.MAIL_HR_ADDRESS.equals(spec.key()))
        {
            if (!SIMPLE_EMAIL.matcher(val).matches())
            {
                throw new ServiceException("邮箱格式不正确: " + spec.key());
            }
            return;
        }
        if (SiteIntegrationKeys.SITE_PUBLIC_ORIGIN.equals(spec.key()))
        {
            validateSiteOrigin(val);
            return;
        }
        if (STRICT_HTTPS_EXTERNAL_KEYS.contains(spec.key()))
        {
            validateExternalHttpsUrl(spec.key(), val);
        }
    }

    private static void validateSiteOrigin(String raw)
    {
        URI uri;
        try
        {
            uri = URI.create(raw);
        }
        catch (IllegalArgumentException ex)
        {
            throw new ServiceException("站点公开地址格式无效，请输入如 https://example.com");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        if ((!"https".equals(scheme) && !"http".equals(scheme)) || host.isEmpty() || uri.getUserInfo() != null)
        {
            throw new ServiceException("站点公开地址必须为合法的 HTTP(S) 源地址，且不含凭据");
        }
        if ((uri.getPath() != null && !uri.getPath().isEmpty() && !"/".equals(uri.getPath()))
                || uri.getQuery() != null || uri.getFragment() != null)
        {
            throw new ServiceException("站点公开地址仅填写协议与域名（如 https://example.com），不要带路径或参数");
        }
    }

    /** 校验外部第三方服务地址：强制 HTTPS、禁止内网/回环地址，防止 SSRF。 */
    static void validateExternalHttpsUrl(String key, String raw)
    {
        URI uri;
        try
        {
            uri = URI.create(raw);
        }
        catch (IllegalArgumentException ex)
        {
            throw new ServiceException("外部服务地址格式无效: " + key);
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        if (!"https".equals(scheme) || host.isEmpty() || uri.getUserInfo() != null)
        {
            throw new ServiceException("外部服务地址必须使用 HTTPS 且不含内嵌凭据: " + key);
        }
        if ("localhost".equals(host) || host.endsWith(".localhost") || host.endsWith(".local")
                || host.endsWith(".internal") || host.endsWith(".arpa"))
        {
            throw new ServiceException("外部服务地址不允许指向本机或内网域名: " + key);
        }
        // 若填写为字面量 IP，直接校验是否为私有/回环/链路本地地址
        if (isLiteralIp(host))
        {
            try
            {
                InetAddress addr = InetAddress.getByName(host);
                if (isBlockedAddress(addr))
                {
                    throw new ServiceException("外部服务地址不允许指向内网或回环 IP: " + key);
                }
            }
            catch (ServiceException ex)
            {
                throw ex;
            }
            catch (Exception ex)
            {
                throw new ServiceException("外部服务 IP 格式无效: " + key);
            }
        }
    }

    private static boolean isLiteralIp(String host)
    {
        return host.matches("^[0-9.]+$") || host.contains(":");
    }

    static boolean isBlockedAddress(InetAddress addr)
    {
        return addr.isAnyLocalAddress()
                || addr.isLoopbackAddress()
                || addr.isLinkLocalAddress()
                || addr.isSiteLocalAddress()
                || addr.isMulticastAddress();
    }

    private static String normalizeNonSecret(FieldSpec spec, String val)
    {
        if (SiteIntegrationKeys.SITE_PUBLIC_ORIGIN.equals(spec.key())
                || STRICT_HTTPS_EXTERNAL_KEYS.contains(spec.key()))
        {
            return val.replaceAll("/+$", "");
        }
        if (BOOLEAN_KEYS.contains(spec.key()))
        {
            return val.toLowerCase(Locale.ROOT);
        }
        return val;
    }

    private String resolveEffective(String key)
    {
        FieldSpec spec = SiteIntegrationKeys.FIELD_MAP.get(key);
        if (spec == null)
        {
            return "";
        }
        String dbVal = dbCache.get(key);
        if (dbVal != null && !dbVal.isBlank())
        {
            return dbVal;
        }
        return readEnvFallback(spec);
    }

    private String readEnvFallback(FieldSpec spec)
    {
        if (env != null && spec.envProperty() != null && !spec.envProperty().isBlank())
        {
            String v = env.getProperty(spec.envProperty());
            if (v != null && !v.isBlank())
            {
                return v.trim();
            }
        }
        return spec.defaultValue() == null ? "" : spec.defaultValue();
    }

    static String maskSecret(String plain)
    {
        if (plain == null || plain.isBlank())
        {
            return "";
        }
        String s = plain.trim();
        if (s.contains("BEGIN PRIVATE KEY") || s.contains("\n"))
        {
            return "已配置私钥（长度 " + s.length() + "）";
        }
        if (s.length() <= 8)
        {
            return "****（长度 " + s.length() + "）";
        }
        return s.substring(0, 3) + "****" + s.substring(s.length() - 4);
    }
}
