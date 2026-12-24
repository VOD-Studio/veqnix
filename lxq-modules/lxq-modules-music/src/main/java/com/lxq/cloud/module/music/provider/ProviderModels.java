package com.lxq.cloud.module.music.provider;

import java.util.List;

/**
 * 音乐来源接口的输入输出值对象（与具体平台无关）。曲目/歌单/歌词直接复用 vo 包下的播放器结构。
 *
 * @author lxq
 */
public final class ProviderModels
{
    private ProviderModels()
    {
    }

    /** 分页结果：total 为上游给出的总数（未知时为 items.size()） */
    public record Page<T>(List<T> items, int total)
    {
    }

    /** 热搜词 */
    public record HotKeyword(String keyword, long score)
    {
    }

    /** 扫码登录二维码：key 用于轮询，url 渲染成二维码供手机 App 扫描 */
    public record QrTicket(String key, String url)
    {
    }

    /** 扫码状态 */
    public enum QrStatus
    {
        WAITING, SCANNED, CONFIRMED, EXPIRED
    }

    /** 扫码轮询结果：CONFIRMED 时 credential/profile 非空 */
    public record QrCheck(QrStatus status, String message, MusicCredential credential, Profile profile)
    {
    }

    /** 平台账号资料：userId 为平台侧用户 ID */
    public record Profile(String userId, String nickname, String avatarUrl)
    {
    }

    public enum PlaybackDenial
    {
        VIP_REQUIRED, PURCHASE_REQUIRED, COPYRIGHT_RESTRICTED, REGION_RESTRICTED
    }

    /** 播放直链。权益原因仅在上游明确返回时填写。 */
    public record SongUrl(String url, boolean trial, long trialStartMs, long trialEndMs, PlaybackDenial denial)
    {
        public SongUrl(String url, boolean trial, long trialStartMs, long trialEndMs)
        {
            this(url, trial, trialStartMs, trialEndMs, null);
        }

        public static SongUrl unplayable()
        {
            return unplayable(null);
        }

        public static SongUrl unplayable(PlaybackDenial denial)
        {
            return new SongUrl(null, false, 0, 0, denial);
        }
    }

    /** 我的歌单筛选 */
    public enum PlaylistFilter
    {
        ALL, CREATED, SUBSCRIBED
    }
}
