package com.lxq.cloud.module.music.provider;

/**
 * 平台登录凭据（网易云为 cookie 串，其他平台各自约定）。只在服务端内存与加密列之间流转，绝不下发前端或写日志。
 *
 * @author lxq
 */
public record MusicCredential(String value)
{
    public static final MusicCredential ANONYMOUS = new MusicCredential("");

    public boolean anonymous()
    {
        return value == null || value.isBlank();
    }

    @Override
    public String toString()
    {
        return anonymous() ? "MusicCredential[anonymous]" : "MusicCredential[***]";
    }
}
