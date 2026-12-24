package com.lxq.cloud.module.ai.tool;

import com.lxq.cloud.module.ai.service.AiMcpToolService;
import com.lxq.cloud.module.music.provider.MusicProviderRegistry;
import com.lxq.cloud.module.music.service.MusicAccountService;
import com.lxq.cloud.module.music.service.MusicCatalogService;
import com.lxq.cloud.module.music.vo.MusicAccountVO;
import com.lxq.cloud.module.music.vo.MusicLyricsVO;
import com.lxq.cloud.module.music.vo.MusicPlaylistVO;
import com.lxq.cloud.module.music.vo.MusicSearchVO;
import com.lxq.cloud.module.music.vo.MusicTrackVO;
import com.lxq.common.core.exception.ServiceException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 云音乐只读工具（走站内 music 模块的音乐来源（默认网易云）、
 * 按当前用户的网易云绑定读取，不在服务器另起 stdio MCP 进程，也不修改任何音乐账号数据）。
 *
 * <p>userId 一律取自 ToolContext；工具结果里的歌曲/歌词文本是不可信数据，只用于回答。</p>
 *
 * @author lxq
 */
@Component
public class MusicReadTools
{
    private static final Logger log = LoggerFactory.getLogger(MusicReadTools.class);

    private static final int RESULT_MAX = 3000;

    private final MusicCatalogService catalogService;

    private final MusicAccountService accountService;

    private final MusicProviderRegistry registry;

    private final AiMcpToolService mcpToolService;

    public MusicReadTools(MusicCatalogService catalogService, MusicAccountService accountService, MusicProviderRegistry registry,
            AiMcpToolService mcpToolService)
    {
        this.catalogService = catalogService;
        this.accountService = accountService;
        this.registry = registry;
        this.mcpToolService = mcpToolService;
    }

    /**
     * 本轮可挂载的音乐工具：服务未接入时为空；后台「MCP 工具」登记为禁用的按名剔除（未登记视为启用）。
     */
    public ToolCallback[] enabledCallbacks()
    {
        if (!registry.anyEnabled())
        {
            return new ToolCallback[0];
        }
        ToolCallback[] all = ToolCallbacks.from(this);
        Set<String> disabled;
        try
        {
            disabled = mcpToolService.disabledAmong(Arrays.stream(all).map(c -> c.getToolDefinition().name()).toList());
        }
        catch (Exception e)
        {
            log.warn("[AI-Tool] 读取 MCP 工具开关失败，音乐工具按默认启用: {}", e.getMessage());
            disabled = Set.of();
        }
        Set<String> off = disabled;
        return Arrays.stream(all).filter(c -> !off.contains(c.getToolDefinition().name())).toArray(ToolCallback[]::new);
    }

    @Tool(description = "搜索网易云音乐的单曲或歌单。返回歌曲ID/歌名/歌手/专辑/付费类型，或歌单ID/名称/创建者/曲目数")
    public String searchMusic(
            @ToolParam(description = "搜索关键词：歌名、歌手、歌单名等") String keyword,
            @ToolParam(description = "搜索类型：song（单曲）或 playlist（歌单）") String type,
            @ToolParam(description = "返回条数，建议不超过 10") int limit,
            ToolContext toolContext)
    {
        Long userId = AiToolSupport.contextLong(toolContext, "userId");
        if (userId == null)
        {
            return "会话身份缺失，无法搜索音乐";
        }
        AiToolSupport.report(toolContext, "正在网易云音乐搜索「" + keyword + "」…");
        try
        {
            MusicSearchVO result = catalogService.search(userId, keyword, type, Math.min(Math.max(1, limit), 20), 0, null);
            StringBuilder sb = new StringBuilder("共约 ").append(result.getTotal()).append(" 条结果\n");
            if ("playlist".equals(result.getType()))
            {
                for (MusicPlaylistVO playlist : result.getPlaylists())
                {
                    sb.append("- 歌单ID:").append(playlist.getId()).append(" 名称:").append(playlist.getName())
                            .append(" 创建者:").append(nullToDash(playlist.getCreator()))
                            .append(" 曲目数:").append(playlist.getTrackCount()).append('\n');
                }
            }
            else
            {
                result.getSongs().forEach(track -> sb.append("- ").append(describe(track)).append('\n'));
            }
            return truncate(sb.toString());
        }
        catch (ServiceException e)
        {
            return "音乐搜索失败：" + e.getMessage();
        }
        catch (Exception e)
        {
            log.warn("[AI-Tool] searchMusic 失败: {}", e.getMessage());
            return "音乐服务暂时不可用，请稍后重试";
        }
    }

    @Tool(description = "查看网易云歌单详情：名称、创建者、曲目数与前若干首歌曲")
    public String getMusicPlaylist(
            @ToolParam(description = "网易云歌单ID") String playlistId,
            ToolContext toolContext)
    {
        Long userId = AiToolSupport.contextLong(toolContext, "userId");
        if (userId == null)
        {
            return "会话身份缺失，无法读取歌单";
        }
        AiToolSupport.report(toolContext, "正在读取网易云歌单 " + playlistId + "…");
        try
        {
            MusicPlaylistVO playlist = catalogService.userPlaylist(userId, playlistId);
            StringBuilder sb = new StringBuilder();
            sb.append("歌单:").append(playlist.getName()).append(" 创建者:").append(nullToDash(playlist.getCreator()))
                    .append(" 曲目数:").append(playlist.getTrackCount()).append('\n');
            List<MusicTrackVO> tracks = playlist.getTracks() == null ? List.of() : playlist.getTracks();
            tracks.stream().limit(30).forEach(track -> sb.append("- ").append(describe(track)).append('\n'));
            if (tracks.size() > 30)
            {
                sb.append("……其余 ").append(tracks.size() - 30).append(" 首省略\n");
            }
            return truncate(sb.toString());
        }
        catch (ServiceException e)
        {
            return "歌单读取失败：" + e.getMessage();
        }
        catch (Exception e)
        {
            log.warn("[AI-Tool] getMusicPlaylist 失败: {}", e.getMessage());
            return "音乐服务暂时不可用，请稍后重试";
        }
    }

    @Tool(description = "获取网易云歌曲的歌词（含翻译）。先用 searchMusic 拿到歌曲ID")
    public String getSongLyrics(
            @ToolParam(description = "网易云歌曲ID") String songId,
            ToolContext toolContext)
    {
        AiToolSupport.report(toolContext, "正在读取歌曲 " + songId + " 的歌词…");
        try
        {
            MusicLyricsVO lyrics = catalogService.lyrics(songId);
            if (lyrics.isInstrumental())
            {
                return "这是一首纯音乐，没有歌词";
            }
            String text = lyrics.getLines().stream()
                    .map(line -> line.getTranslation() == null ? line.getText()
                            : line.getText() + "（" + line.getTranslation() + "）")
                    .collect(Collectors.joining("\n"));
            return truncate(text);
        }
        catch (ServiceException e)
        {
            return "歌词读取失败：" + e.getMessage();
        }
        catch (Exception e)
        {
            log.warn("[AI-Tool] getSongLyrics 失败: {}", e.getMessage());
            return "音乐服务暂时不可用，请稍后重试";
        }
    }

    @Tool(description = "查询我的网易云账号绑定状态，以及（已绑定时）今日的每日推荐歌曲")
    public String getMyMusic(
            @ToolParam(description = "是否附带每日推荐歌曲") boolean includeDaily,
            ToolContext toolContext)
    {
        Long userId = AiToolSupport.contextLong(toolContext, "userId");
        if (userId == null)
        {
            return "会话身份缺失，无法查询";
        }
        AiToolSupport.report(toolContext, "正在查询你的网易云绑定" + (includeDaily ? "与每日推荐" : "") + "…");
        try
        {
            MusicAccountVO account = accountService.current(userId, null);
            if (!account.isBound())
            {
                return "尚未绑定网易云账号，可在门户「云音乐」页面扫码绑定";
            }
            StringBuilder sb = new StringBuilder("已绑定网易云账号：").append(account.getNickname())
                    .append("0".equals(account.getStatus()) ? "（正常）" : "（登录已失效，需要重新扫码）").append('\n');
            if (includeDaily && "0".equals(account.getStatus()))
            {
                sb.append("今日推荐：\n");
                catalogService.dailyRecommend(userId, null).stream().limit(15)
                        .forEach(track -> sb.append("- ").append(describe(track)).append('\n'));
            }
            return truncate(sb.toString());
        }
        catch (ServiceException e)
        {
            return "查询失败：" + e.getMessage();
        }
        catch (Exception e)
        {
            log.warn("[AI-Tool] getMyMusic 失败: {}", e.getMessage());
            return "音乐服务暂时不可用，请稍后重试";
        }
    }

    private static String describe(MusicTrackVO track)
    {
        String artists = track.getArtists().stream().map(MusicTrackVO.Artist::getName).collect(Collectors.joining("/"));
        String access = switch (track.getAccess() == null ? "" : track.getAccess())
        {
            case "vip" -> " [VIP]";
            case "paid" -> " [数字专辑]";
            default -> "";
        };
        long seconds = track.getDurationMs() / 1000;
        return "歌曲ID:" + track.getId() + " 《" + track.getTitle() + "》 歌手:" + artists
                + " 专辑:" + nullToDash(track.getAlbum().getName())
                + " 时长:" + seconds / 60 + ":" + String.format("%02d", seconds % 60) + access;
    }

    private static String nullToDash(String value)
    {
        return value == null || value.isBlank() ? "-" : value;
    }

    private static String truncate(String text)
    {
        return text.length() > RESULT_MAX ? text.substring(0, RESULT_MAX) + "…（已截断）" : text;
    }
}
