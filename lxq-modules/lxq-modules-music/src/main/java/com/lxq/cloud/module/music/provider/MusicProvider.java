package com.lxq.cloud.module.music.provider;

import com.lxq.cloud.module.music.provider.ProviderModels.HotKeyword;
import com.lxq.cloud.module.music.provider.ProviderModels.Page;
import com.lxq.cloud.module.music.provider.ProviderModels.PlaylistFilter;
import com.lxq.cloud.module.music.provider.ProviderModels.Profile;
import com.lxq.cloud.module.music.provider.ProviderModels.QrCheck;
import com.lxq.cloud.module.music.provider.ProviderModels.QrTicket;
import com.lxq.cloud.module.music.provider.ProviderModels.SongUrl;
import com.lxq.cloud.module.music.vo.MusicLyricsVO;
import com.lxq.cloud.module.music.vo.MusicMembershipVO;
import com.lxq.cloud.module.music.vo.MusicPlaylistVO;
import com.lxq.cloud.module.music.vo.MusicTrackVO;

import java.util.List;
import java.util.Set;

/**
 * 音乐来源（一个音乐平台一个实现，注册为 Spring Bean 即被 {@link MusicProviderRegistry} 发现）。
 *
 * <p>约定：
 * <ul>
 *   <li>入参 ID 一律是平台原生 ID（rawId）；出参曲目/歌单/专辑/歌手 ID 一律是对外 ID
 *       （{@link MusicId#format}），上层原样透传给前端。</li>
 *   <li>出参曲目不带 stream/lyrics 地址（由上层按请求者身份签发），playable 是按
 *       「是否携带登录凭据」的预估值。</li>
 *   <li>凭据为 {@link MusicCredential#ANONYMOUS} 时按匿名访问；需要登录的能力在匿名时抛
 *       {@link MusicProviderException.Reason#UNAUTHORIZED}。</li>
 *   <li>未实现的能力保持默认实现（抛 UNSUPPORTED），并且不要出现在 {@link #capabilities()} 里。</li>
 *   <li>实现内部负责重试、熔断与错误归类；上层只按 Reason 分支。</li>
 * </ul>
 *
 * @author lxq
 */
public interface MusicProvider
{
    /** 平台编码（小写字母数字，同时是 ID 前缀），如 netease / qq / kugou */
    String code();

    /** 平台显示名 */
    String displayName();

    Set<MusicCapability> capabilities();

    /** 上游连通性：SERVING / DEGRADED（熔断中）/ UNREACHABLE */
    String health();

    default boolean supports(MusicCapability capability)
    {
        return capabilities().contains(capability);
    }

    /** 从歌单 ID 或分享链接解析平台原生歌单 ID（后台录入站点歌单用）；无法识别返回 null */
    default String parsePlaylistInput(String input)
    {
        return null;
    }

    // ============ 匿名可用 ============

    default Page<MusicTrackVO> searchSongs(String keyword, int limit, int offset, MusicCredential credential)
    {
        throw unsupported();
    }

    default Page<MusicPlaylistVO> searchPlaylists(String keyword, int limit, int offset, MusicCredential credential)
    {
        throw unsupported();
    }

    default List<String> suggest(String keyword)
    {
        throw unsupported();
    }

    default List<HotKeyword> hotKeywords()
    {
        throw unsupported();
    }

    /** 歌单元数据 + 前 limit 首曲目（按歌单原顺序） */
    default MusicPlaylistVO playlist(String playlistId, int limit, MusicCredential credential)
    {
        throw unsupported();
    }

    default MusicTrackVO song(String songId, MusicCredential credential)
    {
        throw unsupported();
    }

    /** quality：standard / exhigh / lossless / hires（已按站点上限封顶） */
    default SongUrl songUrl(String songId, String quality, MusicCredential credential)
    {
        throw unsupported();
    }

    /** 已合并原文/翻译/音译/逐字/副歌的歌词；纯音乐返回 instrumental=true */
    default MusicLyricsVO lyrics(String songId)
    {
        throw unsupported();
    }

    default List<MusicPlaylistVO> recommendPlaylists(int limit)
    {
        throw unsupported();
    }

    default List<MusicTrackVO> newSongs(int limit, MusicCredential credential)
    {
        throw unsupported();
    }

    /** 排行榜（歌单形态，不含曲目；点开按歌单读取） */
    default List<MusicPlaylistVO> toplists()
    {
        throw unsupported();
    }

    /** 专辑（歌单形态：creator 为歌手名，tracks 为专辑曲目） */
    default MusicPlaylistVO album(String albumId, MusicCredential credential)
    {
        throw unsupported();
    }

    default List<MusicTrackVO> artistTopSongs(String artistId, MusicCredential credential)
    {
        throw unsupported();
    }

    // ============ 账号 ============

    default QrTicket createQrLogin()
    {
        throw unsupported();
    }

    default QrCheck checkQrLogin(String key)
    {
        throw unsupported();
    }

    /** 当前凭据对应的账号；凭据失效抛 UNAUTHORIZED */
    default Profile profile(MusicCredential credential)
    {
        throw unsupported();
    }

    default MusicMembershipVO membership(MusicCredential credential)
    {
        throw unsupported();
    }

    /** 续期，返回合并了新下发项的完整凭据（上游没下发新值时原样返回） */
    default MusicCredential refresh(MusicCredential credential)
    {
        throw unsupported();
    }

    /** 尽力而为的上游登出（失败不影响本地解绑） */
    default void logout(MusicCredential credential)
    {
    }

    // ============ 需登录 ============

    default List<MusicTrackVO> dailySongs(MusicCredential credential)
    {
        throw unsupported();
    }

    default List<MusicPlaylistVO> dailyPlaylists(MusicCredential credential)
    {
        throw unsupported();
    }

    default List<MusicTrackVO> personalFm(MusicCredential credential)
    {
        throw unsupported();
    }

    default Page<MusicPlaylistVO> userPlaylists(String userId, PlaylistFilter filter, int limit, int offset,
            MusicCredential credential)
    {
        throw unsupported();
    }

    /** 喜欢的歌曲（对外 ID） */
    default List<String> likedSongIds(String userId, MusicCredential credential)
    {
        throw unsupported();
    }

    default boolean like(String songId, boolean like, MusicCredential credential)
    {
        throw unsupported();
    }

    private MusicProviderException unsupported()
    {
        return new MusicProviderException(MusicProviderException.Reason.UNSUPPORTED, displayName() + " 暂不支持此功能");
    }
}
