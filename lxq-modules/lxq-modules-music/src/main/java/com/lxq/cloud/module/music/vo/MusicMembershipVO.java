package com.lxq.cloud.module.music.vo;

/** 音乐会员权益。member 为 null 表示平台未提供有效结果，expiresAt 为毫秒时间戳。 */
public record MusicMembershipVO(String providerUserId, Boolean member, Long expiresAt)
{
}
