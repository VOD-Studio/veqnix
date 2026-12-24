package com.lxq.cloud.module.music.provider;

import lombok.Getter;

/**
 * 音乐来源调用失败。按 {@link Reason} 分支处理，不解析 message 文本；各平台实现负责把自家错误码归入这几类。
 *
 * @author lxq
 */
@Getter
public class MusicProviderException extends RuntimeException
{
    private static final long serialVersionUID = 1L;

    public enum Reason
    {
        /** 平台未启用 */
        DISABLED,
        /** 能力未实现（新平台尚未接入该功能） */
        UNSUPPORTED,
        /** 未登录或登录态失效（携带凭据时即凭据失效） */
        UNAUTHORIZED,
        /** 资源不存在 */
        NOT_FOUND,
        /** 被上游限流 */
        RATE_LIMITED,
        /** 上游不可用（网络/5xx/熔断） */
        UPSTREAM,
        /** 上游响应形状不符预期（接口可能变了） */
        INVALID_RESPONSE
    }

    private final Reason reason;

    public MusicProviderException(Reason reason, String message)
    {
        super(message);
        this.reason = reason;
    }

    public MusicProviderException(Reason reason, String message, Throwable cause)
    {
        super(message, cause);
        this.reason = reason;
    }

    public boolean is(Reason expected)
    {
        return reason == expected;
    }

    /** 可重试：上游暂不可用或限流（退避后重试） */
    public boolean isRetryable()
    {
        return reason == Reason.UPSTREAM || reason == Reason.RATE_LIMITED;
    }

    /** 面向用户的提示，不外泄上游细节 */
    public String userMessage()
    {
        return switch (reason)
        {
            case DISABLED -> "该音乐平台未开启";
            case UNSUPPORTED -> "该音乐平台暂不支持此功能";
            case UNAUTHORIZED -> "音乐平台登录已失效，请重新扫码绑定";
            case NOT_FOUND -> "未找到对应的音乐资源";
            case RATE_LIMITED -> "请求太频繁，请稍后再试";
            case UPSTREAM -> "音乐服务暂时不可用，请稍后重试";
            case INVALID_RESPONSE -> "音乐平台接口返回异常，请稍后重试";
        };
    }
}
