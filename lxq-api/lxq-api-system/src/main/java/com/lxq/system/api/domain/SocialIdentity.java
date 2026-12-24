package com.lxq.system.api.domain;

/** 第三方应用范围内的身份标识与授权时可用的公开资料。 */
public record SocialIdentity(String provider, String clientId, String subject,
        String nickname, String avatar, String sex, QqUnion qqUnion)
{
    public SocialIdentity(String provider, String clientId, String subject, String nickname, String avatar, String sex)
    {
        this(provider, clientId, subject, nickname, avatar, sex, null);
    }

    /** 仅由服务端生成。未启用时整个对象为空，已启用但缺少腾讯授权时仅 subject 为空。 */
    public record QqUnion(String scope, String subject) {}

    public static boolean isQq(String provider)
    {
        return "qq".equals(provider) || "qqandroid".equals(provider);
    }
}
