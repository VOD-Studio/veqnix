package com.lxq.cloud.module.music.provider;

/**
 * 音乐来源能力。接入新平台（QQ 音乐/酷狗等）时按实际实现声明，未声明的能力前端隐藏入口、后端直接拒绝。
 *
 * @author lxq
 */
public enum MusicCapability
{
    /** 单曲/歌单搜索 */
    SEARCH,
    /** 搜索联想词 */
    SUGGEST,
    /** 热搜榜 */
    HOT_SEARCH,
    /** 歌单详情与全部曲目 */
    PLAYLIST,
    /** 单曲详情 */
    SONG,
    /** 播放直链 */
    STREAM,
    /** 歌词（逐行/逐字/翻译/音译） */
    LYRICS,
    /** 推荐歌单（匿名） */
    RECOMMEND_PLAYLISTS,
    /** 新歌速递（匿名） */
    NEW_SONGS,
    /** 排行榜 */
    TOPLIST,
    /** 专辑详情 */
    ALBUM,
    /** 歌手热门歌曲 */
    ARTIST,
    /** 扫码登录 */
    QR_LOGIN,
    /** 当前账号的音乐会员状态及到期时间 */
    MEMBERSHIP,
    /** 每日推荐歌曲（需登录） */
    DAILY_SONGS,
    /** 每日推荐歌单（需登录） */
    DAILY_PLAYLISTS,
    /** 私人 FM（需登录） */
    PERSONAL_FM,
    /** 我的歌单（需登录） */
    USER_PLAYLISTS,
    /** 红心/喜欢（需登录） */
    LIKE
}
