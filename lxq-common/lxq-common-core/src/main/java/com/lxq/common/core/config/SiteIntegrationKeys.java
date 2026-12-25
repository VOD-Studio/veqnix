package com.lxq.common.core.config;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 站点与外部集成动态配置的键名、分组与敏感性定义（前后端与各业务模块共用单一事实来源）。
 */
public final class SiteIntegrationKeys
{
    public static final String GROUP_SITE = "site";
    public static final String GROUP_MAIL = "mail";
    public static final String GROUP_WEATHER = "weather";
    public static final String GROUP_GROUP_BOT = "group_bot";
    public static final String GROUP_FEATURES = "features";

    // ---- 1. 站点信息与品牌（公开展示，非敏感） ----
    public static final String SITE_NAME = "site.name";
    public static final String SITE_PUBLIC_ORIGIN = "site.public_origin";
    public static final String SITE_CONTACT_EMAIL = "site.contact_email";
    public static final String SITE_SIGNATURE_LABEL = "site.signature_label";

    // ---- 2. 邮件服务（SMTP 与 HR 邮件） ----
    public static final String MAIL_SMTP_HOST = "mail.smtp.host";
    public static final String MAIL_SMTP_PORT = "mail.smtp.port";
    public static final String MAIL_SMTP_USERNAME = "mail.smtp.username";
    public static final String MAIL_SMTP_PASSWORD = "mail.smtp.password";
    public static final String MAIL_SMTP_SSL = "mail.smtp.ssl";
    public static final String MAIL_SMTP_AUTH = "mail.smtp.auth";
    public static final String MAIL_DEBUG_ENABLED = "mail.debug.enabled";
    public static final String MAIL_DEBUG_TARGET = "mail.debug.target";
    public static final String MAIL_HR_ENABLED = "mail.hr.enabled";
    public static final String MAIL_HR_ADDRESS = "mail.hr.address";

    // ---- 3. 和风天气（QWeather EdDSA） ----
    public static final String WEATHER_HF_HOST = "weather.hf.host";
    public static final String WEATHER_HF_PRIVATE_KEY = "weather.hf.private_key";
    public static final String WEATHER_HF_KID = "weather.hf.kid";
    public static final String WEATHER_HF_SUB = "weather.hf.sub";

    // ---- 4. 群机器人外部搜索与多模态媒体服务 ----
    public static final String GROUP_BOT_SEARCH_KEY = "group_bot.search_key";
    public static final String GROUP_BOT_DEEPSEEK_SEARCH_KEY = "group_bot.deepseek_search_key";
    public static final String GROUP_BOT_MEDIA_BASE = "group_bot.media_base";
    public static final String GROUP_BOT_MEDIA_KEY = "group_bot.media_key";
    public static final String GROUP_BOT_IMAGE_MODEL = "group_bot.image_model";
    public static final String GROUP_BOT_VIDEO_MODEL = "group_bot.video_model";
    public static final String GROUP_BOT_VOICE_MODEL = "group_bot.voice_model";
    public static final String GROUP_BOT_VOICE = "group_bot.voice";
    public static final String GROUP_BOT_TRANSCRIBE_MODEL = "group_bot.transcribe_model";
    public static final String GROUP_BOT_VISION_MODEL = "group_bot.vision_model";

    // ---- 5. 扩展与 AI 能力功能开关（默认开启，API 密钥统一在「模型配置」中维护） ----
    public static final String FEATURE_WEB_SEARCH_ENABLED = "feature.web_search.enabled";
    public static final String FEATURE_WEATHER_ENABLED = "feature.weather.enabled";
    public static final String FEATURE_IMAGE_GEN_ENABLED = "feature.image_gen.enabled";
    public static final String FEATURE_VIDEO_GEN_ENABLED = "feature.video_gen.enabled";
    public static final String FEATURE_VOICE_TTS_ENABLED = "feature.voice_tts.enabled";
    public static final String FEATURE_VOICE_TRANSCRIBE_ENABLED = "feature.voice_transcribe.enabled";
    public static final String FEATURE_VIDEO_VISION_ENABLED = "feature.video_vision.enabled";

    // ---- 6. 全局机器人与群机器人全功能开关（默认开启，支持后台热生效） ----
    public static final String FEATURE_GLOBAL_BOT_ENABLED = "feature.global_bot.enabled";
    public static final String FEATURE_GLOBAL_BOT_PRIVATE_CHAT_ENABLED = "feature.global_bot.private_chat.enabled";
    public static final String FEATURE_GLOBAL_BOT_GROUP_CHAT_ENABLED = "feature.global_bot.group_chat.enabled";
    public static final String FEATURE_GLOBAL_BOT_AUTO_FRIEND_ENABLED = "feature.global_bot.auto_friend.enabled";
    public static final String FEATURE_GLOBAL_BOT_STYLE_MEMORY_ENABLED = "feature.global_bot.style_memory.enabled";
    public static final String FEATURE_GLOBAL_BOT_STYLE_MIRROR_ENABLED = "feature.global_bot.style_mirror.enabled";
    public static final String FEATURE_GROUP_BOT_COLLAB_ENABLED = "feature.group_bot.collab.enabled";
    public static final String FEATURE_GROUP_BOT_ADMIN_ENABLED = "feature.group_bot.admin.enabled";
    public static final String FEATURE_GROUP_BOT_GAME_ENABLED = "feature.group_bot.game.enabled";
    public static final String FEATURE_GROUP_BOT_ACTIVITY_ENABLED = "feature.group_bot.activity.enabled";
    public static final String FEATURE_GROUP_BOT_PERSONAL_QUERY_ENABLED = "feature.group_bot.personal_query.enabled";
    public static final String FEATURE_GROUP_BOT_PUBLIC_TOOLS_ENABLED = "feature.group_bot.public_tools.enabled";

    public record FieldSpec(String key, String group, boolean secret, String envProperty, String defaultValue)
    {
    }

    public static final List<FieldSpec> ALL_FIELDS = List.of(
            // site
            new FieldSpec(SITE_NAME, GROUP_SITE, false, "site.name", "LXQ 云门户"),
            new FieldSpec(SITE_PUBLIC_ORIGIN, GROUP_SITE, false, "LXQ_PUBLIC_ORIGIN", ""),
            new FieldSpec(SITE_CONTACT_EMAIL, GROUP_SITE, false, "site.contact-email", "contact@example.com"),
            new FieldSpec(SITE_SIGNATURE_LABEL, GROUP_SITE, false, "site.signature-label", "站长签名"),
            // mail
            new FieldSpec(MAIL_SMTP_HOST, GROUP_MAIL, false, "spring.mail.host", "smtp.qq.com"),
            new FieldSpec(MAIL_SMTP_PORT, GROUP_MAIL, false, "spring.mail.port", "465"),
            new FieldSpec(MAIL_SMTP_USERNAME, GROUP_MAIL, false, "spring.mail.username", ""),
            new FieldSpec(MAIL_SMTP_PASSWORD, GROUP_MAIL, true, "spring.mail.password", ""),
            new FieldSpec(MAIL_SMTP_SSL, GROUP_MAIL, false, "spring.mail.properties.mail.smtp.ssl.enable", "true"),
            new FieldSpec(MAIL_SMTP_AUTH, GROUP_MAIL, false, "spring.mail.properties.mail.smtp.auth", "true"),
            new FieldSpec(MAIL_DEBUG_ENABLED, GROUP_MAIL, false, "mail.debug.enabled", "false"),
            new FieldSpec(MAIL_DEBUG_TARGET, GROUP_MAIL, false, "mail.debug.target", ""),
            new FieldSpec(MAIL_HR_ENABLED, GROUP_MAIL, false, "hr.mail.enabled", "true"),
            new FieldSpec(MAIL_HR_ADDRESS, GROUP_MAIL, false, "hr.mail.hr-address", ""),
            // weather
            new FieldSpec(WEATHER_HF_HOST, GROUP_WEATHER, false, "weather.hf.host", ""),
            new FieldSpec(WEATHER_HF_PRIVATE_KEY, GROUP_WEATHER, true, "weather.hf.private-key", ""),
            new FieldSpec(WEATHER_HF_KID, GROUP_WEATHER, false, "weather.hf.kid", ""),
            new FieldSpec(WEATHER_HF_SUB, GROUP_WEATHER, false, "weather.hf.sub", ""),
            // group_bot
            new FieldSpec(GROUP_BOT_SEARCH_KEY, GROUP_GROUP_BOT, true, "GROUP_BOT_SEARCH_KEY", ""),
            new FieldSpec(GROUP_BOT_DEEPSEEK_SEARCH_KEY, GROUP_GROUP_BOT, true, "GROUP_BOT_DEEPSEEK_SEARCH_KEY", ""),
            new FieldSpec(GROUP_BOT_MEDIA_BASE, GROUP_GROUP_BOT, false, "GROUP_BOT_MEDIA_BASE", ""),
            new FieldSpec(GROUP_BOT_MEDIA_KEY, GROUP_GROUP_BOT, true, "GROUP_BOT_MEDIA_KEY", ""),
            new FieldSpec(GROUP_BOT_IMAGE_MODEL, GROUP_GROUP_BOT, false, "GROUP_BOT_IMAGE_MODEL", ""),
            new FieldSpec(GROUP_BOT_VIDEO_MODEL, GROUP_GROUP_BOT, false, "GROUP_BOT_VIDEO_MODEL", ""),
            new FieldSpec(GROUP_BOT_VOICE_MODEL, GROUP_GROUP_BOT, false, "GROUP_BOT_VOICE_MODEL", ""),
            new FieldSpec(GROUP_BOT_VOICE, GROUP_GROUP_BOT, false, "GROUP_BOT_VOICE", "alloy"),
            new FieldSpec(GROUP_BOT_TRANSCRIBE_MODEL, GROUP_GROUP_BOT, false, "GROUP_BOT_TRANSCRIBE_MODEL", ""),
            new FieldSpec(GROUP_BOT_VISION_MODEL, GROUP_GROUP_BOT, false, "GROUP_BOT_VISION_MODEL", ""),
            // features（功能开关，默认全部开启，保持存量站点零回归）
            new FieldSpec(FEATURE_WEB_SEARCH_ENABLED, GROUP_FEATURES, false, "FEATURE_WEB_SEARCH_ENABLED", "true"),
            new FieldSpec(FEATURE_WEATHER_ENABLED, GROUP_FEATURES, false, "FEATURE_WEATHER_ENABLED", "true"),
            new FieldSpec(FEATURE_IMAGE_GEN_ENABLED, GROUP_FEATURES, false, "FEATURE_IMAGE_GEN_ENABLED", "true"),
            new FieldSpec(FEATURE_VIDEO_GEN_ENABLED, GROUP_FEATURES, false, "FEATURE_VIDEO_GEN_ENABLED", "true"),
            new FieldSpec(FEATURE_VOICE_TTS_ENABLED, GROUP_FEATURES, false, "FEATURE_VOICE_TTS_ENABLED", "true"),
            new FieldSpec(FEATURE_VOICE_TRANSCRIBE_ENABLED, GROUP_FEATURES, false, "FEATURE_VOICE_TRANSCRIBE_ENABLED", "true"),
            new FieldSpec(FEATURE_VIDEO_VISION_ENABLED, GROUP_FEATURES, false, "FEATURE_VIDEO_VISION_ENABLED", "true"),
            // 全局机器人与群机器人全功能开关
            new FieldSpec(FEATURE_GLOBAL_BOT_ENABLED, GROUP_FEATURES, false, "FEATURE_GLOBAL_BOT_ENABLED", "true"),
            new FieldSpec(FEATURE_GLOBAL_BOT_PRIVATE_CHAT_ENABLED, GROUP_FEATURES, false, "FEATURE_GLOBAL_BOT_PRIVATE_CHAT_ENABLED", "true"),
            new FieldSpec(FEATURE_GLOBAL_BOT_GROUP_CHAT_ENABLED, GROUP_FEATURES, false, "FEATURE_GLOBAL_BOT_GROUP_CHAT_ENABLED", "true"),
            new FieldSpec(FEATURE_GLOBAL_BOT_AUTO_FRIEND_ENABLED, GROUP_FEATURES, false, "FEATURE_GLOBAL_BOT_AUTO_FRIEND_ENABLED", "true"),
            new FieldSpec(FEATURE_GLOBAL_BOT_STYLE_MEMORY_ENABLED, GROUP_FEATURES, false, "FEATURE_GLOBAL_BOT_STYLE_MEMORY_ENABLED", "true"),
            new FieldSpec(FEATURE_GLOBAL_BOT_STYLE_MIRROR_ENABLED, GROUP_FEATURES, false, "FEATURE_GLOBAL_BOT_STYLE_MIRROR_ENABLED", "true"),
            new FieldSpec(FEATURE_GROUP_BOT_COLLAB_ENABLED, GROUP_FEATURES, false, "FEATURE_GROUP_BOT_COLLAB_ENABLED", "true"),
            new FieldSpec(FEATURE_GROUP_BOT_ADMIN_ENABLED, GROUP_FEATURES, false, "FEATURE_GROUP_BOT_ADMIN_ENABLED", "true"),
            new FieldSpec(FEATURE_GROUP_BOT_GAME_ENABLED, GROUP_FEATURES, false, "FEATURE_GROUP_BOT_GAME_ENABLED", "true"),
            new FieldSpec(FEATURE_GROUP_BOT_ACTIVITY_ENABLED, GROUP_FEATURES, false, "FEATURE_GROUP_BOT_ACTIVITY_ENABLED", "true"),
            new FieldSpec(FEATURE_GROUP_BOT_PERSONAL_QUERY_ENABLED, GROUP_FEATURES, false, "FEATURE_GROUP_BOT_PERSONAL_QUERY_ENABLED", "true"),
            new FieldSpec(FEATURE_GROUP_BOT_PUBLIC_TOOLS_ENABLED, GROUP_FEATURES, false, "FEATURE_GROUP_BOT_PUBLIC_TOOLS_ENABLED", "true")
    );

    public static final Map<String, FieldSpec> FIELD_MAP;

    static
    {
        Map<String, FieldSpec> map = new LinkedHashMap<>();
        for (FieldSpec spec : ALL_FIELDS)
        {
            map.put(spec.key(), spec);
        }
        FIELD_MAP = Map.copyOf(map);
    }

    private SiteIntegrationKeys()
    {
    }
}
