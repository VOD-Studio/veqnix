package com.lxq.cloud.module.im.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.im.vo.ImLinkPreviewVO.Music;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 把支持的歌曲分享地址限定到站内曲目 ID 或平台播放器。 */
final class ImMusicLinkPreview
{
    private static final Set<String> NETEASE_HOSTS = Set.of("music.163.com", "y.music.163.com", "m.music.163.com", "www.music.163.com");
    private static final Set<String> QQ_HOSTS = Set.of("y.qq.com", "i.y.qq.com", "i2.y.qq.com", "c.y.qq.com");
    private static final Set<String> SOUNDCLOUD_HOSTS = Set.of("soundcloud.com", "www.soundcloud.com", "m.soundcloud.com");
    private static final Set<String> LINKABLE_AUDIO_TYPES = Set.of(
            "audio/mpeg", "audio/mp3", "audio/mp4", "audio/m4a", "audio/x-m4a", "audio/flac", "audio/x-flac",
            "audio/aac", "audio/x-aac", "audio/ogg", "audio/opus", "audio/webm", "audio/wav", "audio/wave", "audio/x-wav",
            "audio/x-pn-wav", "audio/aiff", "audio/x-aiff", "audio/basic"
    );
    private static final Pattern TRACK_ID = Pattern.compile("[1-9][0-9]{0,18}");
    private static final Pattern NETEASE_SONG = Pattern.compile("/(?:m/)?song(?:/([1-9][0-9]{0,18}))?/?");
    private static final Pattern QQ_SONG = Pattern.compile("/(?:n/ryqq(?:_v2)?/songDetail|a/song)/([1-9][0-9]{0,18}|[A-Za-z0-9]{10,20})/?");
    private static final Pattern QQ_PAGE_DATA = Pattern.compile("\\bwindow\\.__INITIAL_DATA__\\s*=\\s*(?=\\{)");
    private static final Pattern SPOTIFY_TRACK = Pattern.compile("/(?:intl-[a-zA-Z-]+/|embed/)?track/([A-Za-z0-9]{22})/?");
    private static final Pattern APPLE_MUSIC = Pattern.compile("/[A-Za-z]{2}/(?:song|album)/(?:[A-Za-z0-9_.~-]|%[0-9A-Fa-f]{2})+/[1-9][0-9]{0,18}/?");
    private static final Pattern SOUNDCLOUD_TRACK = Pattern.compile("/[A-Za-z0-9_][A-Za-z0-9_.-]*/[A-Za-z0-9_][A-Za-z0-9_.-]*/?");
    private static final Set<String> SOUNDCLOUD_NON_TRACKS = Set.of("tracks", "albums", "sets", "popular-tracks", "reposts", "likes", "comments", "followers", "following");
    private static final Set<String> SOUNDCLOUD_NON_ARTISTS = Set.of("discover", "charts", "search", "upload", "you", "pages", "settings", "terms", "stations");

    private ImMusicLinkPreview()
    {
    }

    static Music fromShareUrl(URI uri)
    {
        if (!isWebUrl(uri)) return null;

        String host = uri.getHost().toLowerCase(Locale.ROOT);
        String path = uri.getRawPath();
        String query = uri.getRawQuery();
        if (NETEASE_HOSTS.contains(host))
        {
            String id = neteaseSongId(path, query);
            String fragment = uri.getRawFragment();
            if (id == null && fragment != null && fragment.startsWith("/"))
            {
                int separator = fragment.indexOf('?');
                id = separator < 0 ? neteaseSongId(fragment, null)
                        : neteaseSongId(fragment.substring(0, separator), fragment.substring(separator + 1));
            }
            return id == null ? null : new Music("netease", id, null, null);
        }
        if (QQ_HOSTS.contains(host))
        {
            String type = queryValue(query, "songtype");
            if (!type.isEmpty() && !"0".equals(type)) return null;

            if (path.equals("/v8/playsong.html") || path.equals("/n2/m/outchain/player/index.html"))
            {
                return qqPlayer(queryValue(query, "songid"));
            }
            Matcher track = QQ_SONG.matcher(path);
            return track.matches() ? qqPlayer(track.group(1)) : null;
        }
        if ("open.spotify.com".equals(host))
        {
            Matcher track = SPOTIFY_TRACK.matcher(path);
            if (!track.matches()) return null;
            return new Music("spotify", track.group(1), null, "https://open.spotify.com/embed/track/" + track.group(1));
        }
        if (("music.apple.com".equals(host) || "embed.music.apple.com".equals(host)) && APPLE_MUSIC.matcher(path).matches())
        {
            String item = queryValue(query, "i");
            String selectedTrack = TRACK_ID.matcher(item).matches() ? "?i=" + item : "";
            return new Music("apple", null, null, "https://embed.music.apple.com" + path + selectedTrack);
        }
        if (SOUNDCLOUD_HOSTS.contains(host) && SOUNDCLOUD_TRACK.matcher(path).matches())
        {
            String[] parts = path.split("/");
            if (SOUNDCLOUD_NON_ARTISTS.contains(parts[1]) || SOUNDCLOUD_NON_TRACKS.contains(parts[2])) return null;

            String track = URLEncoder.encode("https://soundcloud.com/" + parts[1] + "/" + parts[2], StandardCharsets.UTF_8);
            return new Music("soundcloud", null, null, "https://w.soundcloud.com/player/?url=" + track + "&auto_play=true&show_comments=false&show_reposts=false");
        }
        return null;
    }

    static QqTrack readQqTrack(URI uri, String html, ObjectMapper objectMapper)
    {
        if (!isWebUrl(uri) || !QQ_HOSTS.contains(uri.getHost().toLowerCase(Locale.ROOT))
                || !QQ_SONG.matcher(uri.getRawPath()).matches()) return null;

        Matcher data = QQ_PAGE_DATA.matcher(html);
        if (!data.find()) return null;

        try (var parser = objectMapper.createParser(html.substring(data.end())))
        {
            JsonNode root = objectMapper.readTree(parser);
            if (root == null) return null;

            JsonNode detail = root.path("detail");
            Music music = qqPlayer(detail.path("id").asText(""));
            if (music == null) return null;

            var artists = new ArrayList<String>();
            for (JsonNode singer : detail.path("singer"))
            {
                String name = singer.path("name").asText("");
                if (!name.isBlank()) artists.add(name);
            }
            return new QqTrack(music, detail.path("title").asText(""), String.join(" / ", artists), detail.path("picurl").asText(""));
        }
        catch (IOException ex)
        {
            return null;
        }
    }

    static Music fromAudioResponse(URI uri, String contentType)
    {
        String mediaType = contentType.split(";", 2)[0].trim().toLowerCase(Locale.ROOT);
        if (!LINKABLE_AUDIO_TYPES.contains(mediaType) || uri.getRawUserInfo() != null) return null;

        return new Music("audio", null, uri.toString(), null);
    }

    private static boolean isWebUrl(URI uri)
    {
        if (uri.getHost() == null || uri.getRawUserInfo() != null) return false;

        int port = uri.getPort();
        return ("https".equalsIgnoreCase(uri.getScheme()) && (port == -1 || port == 443))
                || ("http".equalsIgnoreCase(uri.getScheme()) && (port == -1 || port == 80));
    }

    private static String neteaseSongId(String path, String query)
    {
        Matcher match = NETEASE_SONG.matcher(path);
        if (!match.matches()) return null;

        String id = match.group(1) == null ? queryValue(query, "id") : match.group(1);
        return TRACK_ID.matcher(id).matches() ? id : null;
    }

    private static Music qqPlayer(String id)
    {
        if (!TRACK_ID.matcher(id).matches()) return null;

        return new Music("qq", id, null, "https://i.y.qq.com/n2/m/outchain/player/index.html?songid=" + id + "&songtype=0");
    }

    private static String queryValue(String query, String name)
    {
        if (query == null) return "";

        String key = name + "=";
        for (String parameter : query.split("&"))
        {
            if (parameter.startsWith(key)) return parameter.substring(key.length());
        }
        return "";
    }

    record QqTrack(Music music, String title, String artists, String image)
    {
    }
}
