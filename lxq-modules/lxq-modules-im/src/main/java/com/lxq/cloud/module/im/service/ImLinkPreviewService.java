package com.lxq.cloud.module.im.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.im.vo.ImLinkPreviewVO;
import com.lxq.cloud.module.im.vo.ImLinkPreviewVO.Music;
import com.lxq.common.core.config.SiteIntegrationConfigProvider;
import com.lxq.common.core.config.SiteIntegrationKeys;
import com.lxq.common.core.exception.ServiceException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ProxySelector;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;
import java.util.zip.InflaterInputStream;

/**
 * 聊天消息 URL 通用元数据解析服务。
 *
 * <p>采用通用多层解析管线，覆盖绝大多数站点：
 * 1. 严格 SSRF 校验（协议 + 公网 IP + 跳转限次 + 响应体上限）与 gzip/deflate 自动解压；
 * 2. 双 UA 策略（标准桌面浏览器 + 社交预览爬虫 UA 自动重试，穿透 SPA 空壳与反爬拦截）；
 * 3. 通用五重标准提取：OpenGraph + Twitter Card + Schema.org itemprop + JSON-LD + HTML 语义正文/首图兜底；
 * 4. 通用 oEmbed 自动发现（&lt;link rel="alternate" type="application/json+oembed"&gt;）；
 * 5. 纯 JS 强限制平台增强（X/Twitter fxtwitter+oEmbed、B站 view API、YouTube oEmbed、GitHub API 补全）；
 * 6. 可选出站代理回退（im.link-preview.proxy / IM_LINK_PREVIEW_PROXY / HTTPS_PROXY）。</p>
 *
 * @author lxq
 */
@Service
public class ImLinkPreviewService
{
    private static final Logger log = LoggerFactory.getLogger(ImLinkPreviewService.class);

    private static final String CACHE_KEY_PREFIX = "im:link_preview:v5:";
    private static final Duration RESOLVED_TTL = Duration.ofHours(6);
    private static final Duration FALLBACK_TTL = Duration.ofMinutes(5);
    private static final int MAX_URL_LENGTH = 2048;
    private static final int MAX_HTML_BYTES = 512 * 1024;
    private static final int MAX_REDIRECTS = 6;
    private static final int MAX_TRACK_DURATION_SECONDS = 24 * 60 * 60;

    private static final String BROWSER_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
    private static final String CRAWLER_UA =
            "facebookexternalhit/1.1 (+http://www.facebook.com/externalhit_uatext.php)";

    private static final Pattern TITLE_PATTERN = Pattern.compile("<title[^>]*>(.*?)</title>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern H1_PATTERN = Pattern.compile("<h1[^>]*>(.*?)</h1>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern META_TAG_PATTERN = Pattern.compile("<meta\\s+((?:\"[^\"]*\"|'[^']*'|[^>\"'])*?)/?>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern LINK_TAG_PATTERN = Pattern.compile("<link\\s+((?:\"[^\"]*\"|'[^']*'|[^>\"'])*?)/?>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern IMG_TAG_PATTERN = Pattern.compile("<img\\s+((?:\"[^\"]*\"|'[^']*'|[^>\"'])*?)/?>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern JSON_LD_PATTERN = Pattern.compile("<script[^>]*type\\s*=\\s*[\"']application/ld\\+json[\"'][^>]*>(.*?)</script>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern NOISE_BLOCK_PATTERN = Pattern.compile("<(script|style|noscript|svg|header|nav|footer|aside)\\b[^>]*>.*?</\\1>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern P_TAG_PATTERN = Pattern.compile("<p\\b[^>]*>(.*?)</p>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern ATTR_PATTERN = Pattern.compile("([a-zA-Z0-9_:-]+)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s\"'=<>`]+))");
    private static final Pattern CHARSET_PATTERN = Pattern.compile("charset\\s*=\\s*['\"]?([a-zA-Z0-9._-]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern X_STATUS_PATTERN = Pattern.compile("^/([A-Za-z0-9_]{1,32})/status/(\\d+)");
    private static final Pattern BILIBILI_BV_PATTERN = Pattern.compile("/video/(BV[0-9A-Za-z]{8,14})", Pattern.CASE_INSENSITIVE);
    private static final Pattern BILIBILI_AV_PATTERN = Pattern.compile("/video/av(\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern GITHUB_REPO_PATTERN = Pattern.compile("^/([A-Za-z0-9_.-]+)/([A-Za-z0-9_.-]+)/?$");
    private static final Pattern HTML_TAG_PATTERN = Pattern.compile("<[^>]+>");
    private static final Pattern MUSIC_DURATION_PATTERN = Pattern.compile("[1-9][0-9]{0,4}");

    /** 配置了代理时优先走代理的海外常见域，避免先等直连超时 */
    private static final Set<String> PROXY_PREFERRED_DOMAINS = Set.of(
            "x.com", "twitter.com", "t.co", "fxtwitter.com", "vxtwitter.com", "twimg.com",
            "youtube.com", "youtu.be", "google.com", "wikipedia.org", "reddit.com",
            "medium.com", "instagram.com", "facebook.com", "tiktok.com", "discord.com",
            "huggingface.co", "openai.com", "anthropic.com", "claude.ai", "github.com",
            "stackoverflow.com", "vimeo.com", "twitch.tv", "spotify.com"
    );

    private static final Map<String, String> KNOWN_SITE_NAMES = Map.ofEntries(
            Map.entry("bilibili.com", "哔哩哔哩"),
            Map.entry("b23.tv", "哔哩哔哩"),
            Map.entry("x.com", "X"),
            Map.entry("twitter.com", "X"),
            Map.entry("github.com", "GitHub"),
            Map.entry("gitee.com", "Gitee"),
            Map.entry("zhihu.com", "知乎"),
            Map.entry("zhuanlan.zhihu.com", "知乎专栏"),
            Map.entry("juejin.cn", "稀土掘金"),
            Map.entry("blog.csdn.net", "CSDN"),
            Map.entry("csdn.net", "CSDN"),
            Map.entry("mp.weixin.qq.com", "微信公众号"),
            Map.entry("xiaohongshu.com", "小红书"),
            Map.entry("douyin.com", "抖音"),
            Map.entry("youtube.com", "YouTube"),
            Map.entry("youtu.be", "YouTube"),
            Map.entry("weibo.com", "微博"),
            Map.entry("douban.com", "豆瓣"),
            Map.entry("v2ex.com", "V2EX"),
            Map.entry("stackoverflow.com", "Stack Overflow"),
            Map.entry("music.163.com", "网易云音乐"),
            Map.entry("y.qq.com", "QQ 音乐"),
            Map.entry("spotify.com", "Spotify"),
            Map.entry("music.apple.com", "Apple Music"),
            Map.entry("soundcloud.com", "SoundCloud"),
            Map.entry("baike.baidu.com", "百度百科"),
            Map.entry("wikipedia.org", "维基百科"),
            Map.entry("reddit.com", "Reddit"),
            Map.entry("medium.com", "Medium"),
            Map.entry("yuque.com", "语雀"),
            Map.entry("feishu.cn", "飞书文档"),
            Map.entry("notion.so", "Notion"),
            Map.entry("figma.com", "Figma")
    );

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final HttpClient directClient;
    private final HttpClient proxyClient;
    private final String siteDomain;

    @Autowired(required = false)
    private SiteIntegrationConfigProvider integrationConfig;

    @Autowired
    public ImLinkPreviewService(@Autowired(required = false) StringRedisTemplate redisTemplate,
                                ObjectMapper objectMapper,
                                @Value("${im.link-preview.proxy:}") String configuredProxy,
                                @Value("${im.link-preview.site-domain:${LXQ_PUBLIC_ORIGIN:}}") String configuredSiteDomain)
    {
        this(redisTemplate, objectMapper, buildDefaultClient(null),
                buildDefaultClient(resolveProxyUrl(configuredProxy)), configuredSiteDomain);
    }

    ImLinkPreviewService(StringRedisTemplate redisTemplate, ObjectMapper objectMapper)
    {
        this(redisTemplate, objectMapper, buildDefaultClient(null), null, "");
    }

    ImLinkPreviewService(StringRedisTemplate redisTemplate, ObjectMapper objectMapper, String configuredSiteDomain)
    {
        this(redisTemplate, objectMapper, buildDefaultClient(null), null, configuredSiteDomain);
    }

    ImLinkPreviewService(StringRedisTemplate redisTemplate, ObjectMapper objectMapper, HttpClient directClient)
    {
        this(redisTemplate, objectMapper, directClient, null, "");
    }

    ImLinkPreviewService(StringRedisTemplate redisTemplate, ObjectMapper objectMapper,
                         HttpClient directClient, HttpClient proxyClient)
    {
        this(redisTemplate, objectMapper, directClient, proxyClient, "");
    }

    ImLinkPreviewService(StringRedisTemplate redisTemplate, ObjectMapper objectMapper,
                         HttpClient directClient, HttpClient proxyClient, String configuredSiteDomain)
    {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
        this.directClient = directClient;
        this.proxyClient = proxyClient;
        this.siteDomain = extractDomainHost(configuredSiteDomain);
    }

    private static String extractDomainHost(String raw)
    {
        if (raw == null || raw.isBlank())
        {
            return "";
        }
        String trimmed = raw.trim();
        try
        {
            URI parsed = URI.create(trimmed.contains("://") ? trimmed : ("https://" + trimmed));
            return normalizeHost(parsed.getHost());
        }
        catch (IllegalArgumentException ex)
        {
            return normalizeHost(stripPort(trimmed));
        }
    }

    private static String resolveProxyUrl(String configuredProxy)
    {
        String candidate = firstNonBlank(
                configuredProxy,
                System.getenv("IM_LINK_PREVIEW_PROXY"),
                System.getenv("HTTPS_PROXY"),
                System.getenv("https_proxy"),
                System.getenv("HTTP_PROXY"),
                System.getenv("http_proxy")
        );
        return candidate.trim();
    }

    private static HttpClient buildDefaultClient(String proxyUrl)
    {
        if (proxyUrl != null && !proxyUrl.isBlank())
        {
            try
            {
                URI proxyUri = URI.create(proxyUrl.contains("://") ? proxyUrl : ("http://" + proxyUrl));
                String host = proxyUri.getHost();
                int port = proxyUri.getPort() > 0 ? proxyUri.getPort() : 8080;
                if (host != null && !host.isBlank())
                {
                    return HttpClient.newBuilder()
                            .connectTimeout(Duration.ofSeconds(4))
                            .followRedirects(HttpClient.Redirect.NEVER)
                            .proxy(ProxySelector.of(new InetSocketAddress(host, port)))
                            .build();
                }
            }
            catch (Exception ex)
            {
                log.warn("无效的链接预览代理配置，已忽略: {}", proxyUrl);
            }
            return null;
        }
        return HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(4))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    public ImLinkPreviewVO resolve(String rawUrl, String requestHost)
    {
        URI uri = parseAndValidateUri(rawUrl);
        String normalizedUrl = uri.toString();
        String cacheKey = CACHE_KEY_PREFIX + sha256Hex(normalizedUrl);

        ImLinkPreviewVO cached = readCache(cacheKey);
        if (cached != null)
        {
            return cached;
        }

        ImLinkPreviewVO result = resolveInternalSite(uri, requestHost);
        if (result == null)
        {
            result = fetchRemote(uri);
        }
        writeCache(cacheKey, result);
        return result;
    }

    /** 本站路由（含本地联调与已配置的公开站点域名）直接返回准确卡片信息，避免 SPA 空壳与回环拦截。 */
    ImLinkPreviewVO resolveInternalSite(URI uri, String requestHost)
    {
        String host = normalizeHost(uri.getHost());
        String reqHost = normalizeHost(stripPort(requestHost));
        String dynamicDomain = integrationConfig == null ? ""
                : extractDomainHost(integrationConfig.getOrDefault(SiteIntegrationKeys.SITE_PUBLIC_ORIGIN, ""));
        String effectiveSiteDomain = !dynamicDomain.isEmpty() ? dynamicDomain : siteDomain;
        boolean isConfiguredSite = !effectiveSiteDomain.isEmpty()
                && (effectiveSiteDomain.equals(host) || host.endsWith("." + effectiveSiteDomain));
        boolean isSameRequestHost = !reqHost.isEmpty() && reqHost.equals(host);
        if (!isConfiguredSite && !isSameRequestHost)
        {
            return null;
        }

        String path = uri.getPath() == null ? "/" : uri.getPath();
        String title = "云门户";
        String description = "LXQ 云门户工作台";
        if (path.startsWith("/resume/share/"))
        {
            title = "简历分享 · 云门户";
            description = "点击查看分享的在线简历详情";
        }
        else if (path.startsWith("/forum/"))
        {
            title = "门户论坛 · 云门户";
            description = "查看社区讨论与帖子正文";
        }
        else if (path.equals("/forum"))
        {
            title = "门户论坛 · 云门户";
            description = "浏览云门户最新社区帖子";
        }
        else if (path.startsWith("/job/") || path.startsWith("/jobs"))
        {
            title = "机会刊 · 云门户";
            description = "查看开放职位与投递进度";
        }
        else if (path.startsWith("/chat"))
        {
            title = "即时协作 · 云门户";
            description = "进入云门户实时沟通会话";
        }
        else if (path.startsWith("/game"))
        {
            title = "游戏大厅 · 云门户";
            description = "五子棋、斗地主、牛马杀在线对局";
        }
        else if (path.startsWith("/music"))
        {
            title = "云音乐 · 云门户";
            description = "在线收听站点歌单与个人曲库";
        }
        else if (path.startsWith("/assistant"))
        {
            title = "智能问数 · 云门户";
            description = "云门户 AI 统一助手";
        }

        String origin = uri.getScheme() + "://" + uri.getAuthority();
        return new ImLinkPreviewVO(
                uri.toString(),
                uri.toString(),
                title,
                description,
                "云门户",
                host,
                origin + "/img/hero-mascot-128.webp",
                "",
                true
        );
    }

    private ImLinkPreviewVO fetchRemote(URI initialUri)
    {
        String host = normalizeHost(initialUri.getHost());

        // 1. 强 JS / 强鉴权平台直通增强（失败自动继续走通用 HTML 管线）
        ImLinkPreviewVO platformHit = tryPlatformEnricher(initialUri, initialUri);
        if (platformHit != null)
        {
            return platformHit;
        }

        // 2. 通用双 UA HTML 抓取 + 五重标准提取（OG / Twitter / itemprop / JSON-LD / 正文首段）+ oEmbed 自动发现
        ImLinkPreviewVO browserResult = fetchHtmlWithProfile(initialUri, BROWSER_UA, true);
        if (isRichPreview(browserResult))
        {
            return browserResult;
        }

        // 3. 若浏览器 UA 遇到 SPA 空壳或 403/412，自动以社交预览爬虫 UA 重试一次（触发站点 SSR OG 卡片）
        ImLinkPreviewVO crawlerResult = fetchHtmlWithProfile(initialUri, CRAWLER_UA, false);
        ImLinkPreviewVO merged = pickBetterPreview(browserResult, crawlerResult);
        if (merged != null && (merged.isResolved() || merged.getMusic() != null))
        {
            return merged;
        }

        // 4. X/Twitter 兜底干净卡片（即使无外网代理也能辨识作者）
        if (isTwitterHost(host))
        {
            Matcher m = X_STATUS_PATTERN.matcher(initialUri.getPath() == null ? "" : initialUri.getPath());
            if (m.find())
            {
                return twitterFallback(initialUri, m.group(1));
            }
        }
        return fallback(initialUri, host);
    }

    private ImLinkPreviewVO tryPlatformEnricher(URI originalUri, URI currentUri)
    {
        String host = normalizeHost(currentUri.getHost());
        if (isTwitterHost(host))
        {
            ImLinkPreviewVO tweet = tryTwitterRichPreview(originalUri, currentUri);
            if (tweet != null) return tweet;
        }
        if ("bilibili.com".equals(host) || host.endsWith(".bilibili.com"))
        {
            ImLinkPreviewVO bili = tryBilibiliVideo(originalUri, currentUri);
            if (bili != null) return bili;
        }
        if ("youtube.com".equals(host) || host.endsWith(".youtube.com") || "youtu.be".equals(host))
        {
            ImLinkPreviewVO yt = tryYouTubeOembed(originalUri, currentUri);
            if (yt != null) return yt;
        }
        return null;
    }

    /** 通用抓取管线：跟随安全重定向、解压 gzip/deflate、解析五重元数据，并支持 HTML 内 oEmbed 自动发现与 GitHub API 补全。 */
    private ImLinkPreviewVO fetchHtmlWithProfile(URI initialUri, String userAgent, boolean allowPlatformOnRedirect)
    {
        URI current = neteasePageWithMetadata(initialUri);
        try
        {
            for (int hop = 0; hop <= MAX_REDIRECTS; hop++)
            {
                if (!isPublicAddress(current.getHost()))
                {
                    break;
                }

                HttpRequest request = HttpRequest.newBuilder(current)
                        .timeout(Duration.ofSeconds(6))
                        .header("User-Agent", userAgent)
                        .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                        .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
                        .header("Accept-Encoding", "gzip, deflate")
                        .header("Sec-Fetch-Dest", "document")
                        .header("Sec-Fetch-Mode", "navigate")
                        .GET()
                        .build();

                HttpResponse<InputStream> response = sendWithFallback(current, request);
                if (response == null)
                {
                    break;
                }
                int status = response.statusCode();
                if (status >= 300 && status < 400)
                {
                    closeQuietly(response.body());
                    Optional<String> location = response.headers().firstValue("location");
                    if (location.isEmpty() || hop == MAX_REDIRECTS)
                    {
                        break;
                    }
                    URI next = current.resolve(location.get().trim());
                    current = neteasePageWithMetadata(parseAndValidateUri(next.toString()));
                    if (allowPlatformOnRedirect)
                    {
                        ImLinkPreviewVO redirected = tryPlatformEnricher(initialUri, current);
                        if (redirected != null) return redirected;
                    }
                    continue;
                }

                String contentType = response.headers().firstValue("content-type").orElse("");
                Music audio = status >= 200 && status < 300 && current.getRawUserInfo() == null
                        ? ImMusicLinkPreview.fromAudioResponse(initialUri, contentType) : null;
                if (audio != null)
                {
                    closeQuietly(response.body());
                    return audioPreview(initialUri, current, audio);
                }
                if (status >= 400 || !isHtmlContentType(contentType))
                {
                    closeQuietly(response.body());
                    // GitHub 等站点偶发 HTML 限流时走公开只读 API 兜底
                    ImLinkPreviewVO github = tryGitHubRepoApi(initialUri, current);
                    if (github != null) return github;
                    break;
                }

                String contentEncoding = response.headers().firstValue("content-encoding").orElse("");
                byte[] bodyBytes = readDecodedLimited(response.body(), contentEncoding, MAX_HTML_BYTES);
                Charset charset = detectCharset(contentType, bodyBytes);
                String html = new String(bodyBytes, charset);
                ImLinkPreviewVO parsed = parseHtmlMetadata(initialUri, current, html);

                // 自动发现并补全页面声明的标准 oEmbed 元数据
                if (parsed == null || parsed.getImage().isEmpty() || parsed.getDescription().isEmpty())
                {
                    String oembedUrl = discoverOembedEndpoint(current, html);
                    if (!oembedUrl.isEmpty())
                    {
                        ImLinkPreviewVO oembed = fetchOembedEndpoint(initialUri, current, oembedUrl);
                        parsed = mergePreviews(parsed, oembed);
                    }
                }
                // GitHub 仓库若缺摘要/图，用公开仓库元数据补齐星标与简介
                if (parsed == null || parsed.getDescription().isEmpty())
                {
                    ImLinkPreviewVO gh = tryGitHubRepoApi(initialUri, current);
                    parsed = mergePreviews(parsed, gh);
                }
                if (parsed != null) return parsed;
                break;
            }
        }
        catch (Exception ex)
        {
            log.debug("链接元数据解析失败，url={}，ua={}，reason={}", initialUri, userAgent.substring(0, Math.min(20, userAgent.length())), ex.getMessage());
        }
        return musicFallback(initialUri, current);
    }

    private static URI neteasePageWithMetadata(URI uri)
    {
        if (uri.getRawFragment() == null || !uri.getRawFragment().startsWith("/")) return uri;

        Music music = ImMusicLinkPreview.fromShareUrl(uri);
        return music != null && "netease".equals(music.provider())
                ? URI.create("https://music.163.com/song?id=" + music.trackId()) : uri;
    }

    private ImLinkPreviewVO musicFallback(URI originalUri, URI finalUri)
    {
        Music music = musicForShare(originalUri, finalUri);
        if (music == null) return null;

        URI shareUri = ImMusicLinkPreview.fromShareUrl(finalUri) != null ? finalUri : originalUri;
        String domain = displayDomain(shareUri.getHost());
        String siteName = lookupKnownSiteName(domain);
        return new ImLinkPreviewVO(originalUri.toString(), shareUri.toString(), firstNonBlank(siteName, "音乐分享"),
                "", siteName, domain, "", "", false, music);
    }

    private static Music musicForShare(URI originalUri, URI finalUri)
    {
        Music music = ImMusicLinkPreview.fromShareUrl(finalUri);
        return music != null ? music : ImMusicLinkPreview.fromShareUrl(originalUri);
    }

    private static ImLinkPreviewVO audioPreview(URI originalUri, URI finalUri, Music music)
    {
        String path = finalUri.getPath();
        String name = path.substring(path.lastIndexOf('/') + 1);
        String title = name.contains(".") ? cleanText(name, 120) : "音频";
        return new ImLinkPreviewVO(originalUri.toString(), finalUri.toString(), title,
                "", "", displayDomain(finalUri.getHost()), "", "", true, music);
    }

    /** 智能直连 / 代理双通道发送：国内与直连可达站零代理开销；直连失败或海外站自动经代理请求。 */
    private HttpResponse<InputStream> sendWithFallback(URI targetUri, HttpRequest request) throws IOException, InterruptedException
    {
        boolean preferProxy = proxyClient != null && isProxyPreferredHost(normalizeHost(targetUri.getHost()));
        HttpClient primary = preferProxy ? proxyClient : directClient;
        HttpClient secondary = preferProxy ? directClient : proxyClient;

        IOException primaryError = null;
        try
        {
            HttpResponse<InputStream> resp = primary.send(request, HttpResponse.BodyHandlers.ofInputStream());
            int status = resp.statusCode();
            if (secondary != null && (status == 403 || status == 451 || status == 429 || status >= 500))
            {
                closeQuietly(resp.body());
                return secondary.send(request, HttpResponse.BodyHandlers.ofInputStream());
            }
            return resp;
        }
        catch (IOException ex)
        {
            primaryError = ex;
        }
        if (secondary != null)
        {
            return secondary.send(request, HttpResponse.BodyHandlers.ofInputStream());
        }
        throw primaryError;
    }

    private static boolean isProxyPreferredHost(String host)
    {
        if (host == null || host.isEmpty()) return false;
        for (String domain : PROXY_PREFERRED_DOMAINS)
        {
            if (host.equals(domain) || host.endsWith("." + domain))
            {
                return true;
            }
        }
        return false;
    }

    /** X / Twitter 推文：优先 fxtwitter 公开 JSON（含正文 + 真实配图/视频封面 + 点赞转发浏览），失败再退回官方 oEmbed。 */
    private ImLinkPreviewVO tryTwitterRichPreview(URI originalUri, URI targetUri)
    {
        Matcher m = X_STATUS_PATTERN.matcher(targetUri.getPath() == null ? "" : targetUri.getPath());
        if (!m.find())
        {
            return null;
        }
        String handle = m.group(1);
        String statusId = m.group(2);
        String canonical = "https://x.com/" + handle + "/status/" + statusId;

        // 方案 A：FxTwitter 公开只读 JSON（带完整正文、图片/视频缩略图与互动数据）
        try
        {
            URI fxUri = URI.create("https://api.fxtwitter.com/" + handle + "/status/" + statusId);
            if (isPublicAddress("api.fxtwitter.com"))
            {
                HttpRequest req = HttpRequest.newBuilder(fxUri)
                        .timeout(Duration.ofSeconds(5))
                        .header("User-Agent", BROWSER_UA)
                        .header("Accept", "application/json")
                        .header("Accept-Encoding", "gzip, deflate")
                        .GET()
                        .build();
                HttpResponse<InputStream> resp = sendWithFallback(fxUri, req);
                byte[] bytes = readDecodedLimited(resp.body(), resp.headers().firstValue("content-encoding").orElse(""), 128 * 1024);
                if (resp.statusCode() == 200 && bytes.length > 0)
                {
                    JsonNode root = objectMapper.readTree(bytes);
                    JsonNode tweet = root.path("tweet");
                    if (!tweet.isMissingNode())
                    {
                        String authorName = cleanText(tweet.path("author").path("name").asText(""), 60);
                        String screenName = cleanText(tweet.path("author").path("screen_name").asText(handle), 40);
                        String text = cleanText(tweet.path("text").asText(""), 160);
                        long views = tweet.path("views").asLong(0);
                        long likes = tweet.path("likes").asLong(0);
                        long retweets = tweet.path("retweets").asLong(0);

                        String title = authorName.isEmpty()
                                ? ("@" + screenName + " 在 X 上的推文")
                                : (authorName + " (@" + screenName + ")");

                        StringBuilder desc = new StringBuilder();
                        if (!text.isEmpty())
                        {
                            desc.append(text);
                        }
                        if (views > 0 || likes > 0 || retweets > 0)
                        {
                            if (desc.length() > 0) desc.append(" · ");
                            if (views > 0) desc.append("浏览 ").append(formatCount(views)).append("、");
                            desc.append("赞 ").append(formatCount(likes))
                                    .append("、转 ").append(formatCount(retweets));
                        }

                        String image = extractFxTwitterMedia(tweet);
                        if (image.isEmpty())
                        {
                            image = upgradeImageHttps(tweet.path("author").path("avatar_url").asText(""));
                        }
                        return new ImLinkPreviewVO(
                                originalUri.toString(),
                                canonical,
                                title,
                                cleanText(desc.toString(), 200),
                                "X",
                                "x.com",
                                "https://abs.twimg.com/favicons/twitter.3.ico",
                                image,
                                true
                        );
                    }
                }
            }
        }
        catch (Exception ex)
        {
            log.debug("FxTwitter 解析失败，尝试官方 oEmbed，url={}，reason={}", originalUri, ex.getMessage());
        }

        // 方案 B：Twitter 官方 publish.twitter.com/oembed
        try
        {
            URI oembedUri = URI.create("https://publish.twitter.com/oembed?omit_script=true&dnt=true&url="
                    + URLEncoder.encode(canonical, StandardCharsets.UTF_8));
            if (isPublicAddress("publish.twitter.com"))
            {
                HttpRequest req = HttpRequest.newBuilder(oembedUri)
                        .timeout(Duration.ofSeconds(5))
                        .header("User-Agent", BROWSER_UA)
                        .header("Accept", "application/json")
                        .header("Accept-Encoding", "gzip, deflate")
                        .GET()
                        .build();
                HttpResponse<InputStream> resp = sendWithFallback(oembedUri, req);
                byte[] bytes = readDecodedLimited(resp.body(), resp.headers().firstValue("content-encoding").orElse(""), 64 * 1024);
                if (resp.statusCode() == 200 && bytes.length > 0)
                {
                    JsonNode root = objectMapper.readTree(bytes);
                    String authorName = cleanText(root.path("author_name").asText(""), 80);
                    String excerpt = cleanText(stripHtml(root.path("html").asText("")), 180);
                    String title = authorName.isEmpty() ? ("@" + handle + " 在 X 上的推文") : (authorName + " (@" + handle + ")");
                    return new ImLinkPreviewVO(
                            originalUri.toString(),
                            canonical,
                            title,
                            excerpt,
                            "X",
                            "x.com",
                            "https://abs.twimg.com/favicons/twitter.3.ico",
                            "",
                            true
                    );
                }
            }
        }
        catch (Exception ex)
        {
            log.debug("X oEmbed 获取失败，url={}，reason={}", originalUri, ex.getMessage());
        }
        return null;
    }

    private static String extractFxTwitterMedia(JsonNode tweet)
    {
        JsonNode media = tweet.path("media");
        if (media.isMissingNode()) return "";
        JsonNode all = media.path("all");
        if (all.isArray() && !all.isEmpty())
        {
            JsonNode first = all.get(0);
            String thumb = first.path("thumbnail_url").asText("");
            if (!thumb.isBlank()) return upgradeImageHttps(thumb);
            String url = first.path("url").asText("");
            if (!url.isBlank() && !"video".equalsIgnoreCase(first.path("type").asText("")))
            {
                return upgradeImageHttps(url);
            }
        }
        JsonNode photos = media.path("photos");
        if (photos.isArray() && !photos.isEmpty())
        {
            String url = photos.get(0).path("url").asText("");
            if (!url.isBlank()) return upgradeImageHttps(url);
        }
        JsonNode videos = media.path("videos");
        if (videos.isArray() && !videos.isEmpty())
        {
            String thumb = videos.get(0).path("thumbnail_url").asText("");
            if (!thumb.isBlank()) return upgradeImageHttps(thumb);
        }
        return "";
    }

    /** B站视频（BV/av）走官方公开 view 接口，拿标题、封面图、统计数据与 UP 主信息。 */
    ImLinkPreviewVO tryBilibiliVideo(URI originalUri, URI targetUri)
    {
        String path = targetUri.getPath() == null ? "" : targetUri.getPath();
        String queryParam = null;
        Matcher bv = BILIBILI_BV_PATTERN.matcher(path);
        if (bv.find())
        {
            queryParam = "bvid=" + URLEncoder.encode(bv.group(1), StandardCharsets.UTF_8);
        }
        else
        {
            Matcher av = BILIBILI_AV_PATTERN.matcher(path);
            if (av.find()) queryParam = "aid=" + av.group(1);
        }
        if (queryParam == null) return null;
        try
        {
            if (!isPublicAddress("api.bilibili.com")) return null;
            URI apiUri = URI.create("https://api.bilibili.com/x/web-interface/view?" + queryParam);
            HttpRequest request = HttpRequest.newBuilder(apiUri)
                    .timeout(Duration.ofSeconds(5))
                    .header("User-Agent", BROWSER_UA)
                    .header("Referer", "https://www.bilibili.com/")
                    .header("Accept", "application/json")
                    .header("Accept-Encoding", "gzip, deflate")
                    .GET()
                    .build();
            HttpResponse<InputStream> response = sendWithFallback(apiUri, request);
            byte[] bytes = readDecodedLimited(response.body(), response.headers().firstValue("content-encoding").orElse(""), 128 * 1024);
            if (response.statusCode() != 200 || bytes.length == 0) return null;
            JsonNode root = objectMapper.readTree(bytes);
            if (root.path("code").asInt(-1) != 0) return null;
            JsonNode data = root.path("data");
            String rawTitle = cleanText(data.path("title").asText(""), 100);
            if (rawTitle.isEmpty()) return null;
            String bvid = data.path("bvid").asText("");
            String canonical = bvid.isEmpty() ? targetUri.toString() : ("https://www.bilibili.com/video/" + bvid + "/");
            String owner = cleanText(data.path("owner").path("name").asText(""), 30);
            String rawDesc = cleanText(data.path("desc").asText(""), 80);
            JsonNode stat = data.path("stat");
            StringBuilder desc = new StringBuilder();
            if (!rawDesc.isEmpty() && !"-".equals(rawDesc))
            {
                desc.append(rawDesc).append(" · ");
            }
            desc.append("视频播放量 ").append(formatCount(stat.path("view").asLong(0)))
                    .append("、弹幕量 ").append(formatCount(stat.path("danmaku").asLong(0)))
                    .append("、点赞数 ").append(formatCount(stat.path("like").asLong(0)))
                    .append("、投硬币 ").append(formatCount(stat.path("coin").asLong(0)))
                    .append("、收藏 ").append(formatCount(stat.path("favorite").asLong(0)));
            if (!owner.isEmpty())
            {
                desc.append(" · UP主：").append(owner);
            }
            String pic = upgradeImageHttps(resolveSubResource(URI.create("https://www.bilibili.com/"), data.path("pic").asText("")));
            return new ImLinkPreviewVO(
                    originalUri.toString(),
                    canonical,
                    rawTitle + "_哔哩哔哩_bilibili",
                    cleanText(desc.toString(), 180),
                    "哔哩哔哩",
                    "bilibili.com",
                    "https://www.bilibili.com/favicon.ico",
                    pic,
                    true
            );
        }
        catch (Exception ex)
        {
            log.debug("B站视频接口解析失败，回退通用 HTML 解析，url={}，reason={}", targetUri, ex.getMessage());
            return null;
        }
    }

    /** YouTube 官方 oEmbed 接口（穿透 Cookie 同意页，稳定返回视频标题、频道名与高清封面）。 */
    private ImLinkPreviewVO tryYouTubeOembed(URI originalUri, URI targetUri)
    {
        try
        {
            if (!isPublicAddress("www.youtube.com")) return null;
            String endpoint = "https://www.youtube.com/oembed?format=json&url="
                    + URLEncoder.encode(targetUri.toString(), StandardCharsets.UTF_8);
            return fetchOembedEndpoint(originalUri, targetUri, endpoint);
        }
        catch (Exception ex)
        {
            return null;
        }
    }

    /** GitHub 仓库公开 API 补全（HTML 限流或缺摘要时获取星标、语言与项目简介）。 */
    private ImLinkPreviewVO tryGitHubRepoApi(URI originalUri, URI targetUri)
    {
        if (!"github.com".equals(displayDomain(targetUri.getHost()))) return null;
        Matcher m = GITHUB_REPO_PATTERN.matcher(targetUri.getPath() == null ? "" : targetUri.getPath());
        if (!m.find()) return null;
        try
        {
            if (!isPublicAddress("api.github.com")) return null;
            URI apiUri = URI.create("https://api.github.com/repos/" + m.group(1) + "/" + m.group(2));
            HttpRequest req = HttpRequest.newBuilder(apiUri)
                    .timeout(Duration.ofSeconds(4))
                    .header("User-Agent", BROWSER_UA)
                    .header("Accept", "application/vnd.github+json")
                    .header("Accept-Encoding", "gzip, deflate")
                    .GET()
                    .build();
            HttpResponse<InputStream> resp = sendWithFallback(apiUri, req);
            byte[] bytes = readDecodedLimited(resp.body(), resp.headers().firstValue("content-encoding").orElse(""), 64 * 1024);
            if (resp.statusCode() != 200 || bytes.length == 0) return null;
            JsonNode root = objectMapper.readTree(bytes);
            String fullName = cleanText(root.path("full_name").asText(""), 90);
            if (fullName.isEmpty()) return null;
            String descText = cleanText(root.path("description").asText(""), 140);
            String lang = cleanText(root.path("language").asText(""), 24);
            long stars = root.path("stargazers_count").asLong(0);
            StringBuilder desc = new StringBuilder();
            if (!descText.isEmpty()) desc.append(descText);
            if (stars > 0 || !lang.isEmpty())
            {
                if (desc.length() > 0) desc.append(" · ");
                if (!lang.isEmpty()) desc.append(lang).append(" · ");
                desc.append("★ ").append(formatCount(stars));
            }
            String avatar = upgradeImageHttps(root.path("owner").path("avatar_url").asText(""));
            return new ImLinkPreviewVO(
                    originalUri.toString(),
                    targetUri.toString(),
                    fullName,
                    cleanText(desc.toString(), 200),
                    "GitHub",
                    "github.com",
                    "https://github.githubassets.com/favicons/favicon.svg",
                    avatar,
                    true
            );
        }
        catch (Exception ex)
        {
            return null;
        }
    }

    /** 通用 HTML oEmbed 自动发现（支持 YouTube/Vimeo/CodePen/Figma/Reddit/WordPress/Medium 等）。 */
    static String discoverOembedEndpoint(URI baseUri, String html)
    {
        if (html == null || html.isEmpty()) return "";
        Matcher m = LINK_TAG_PATTERN.matcher(html);
        while (m.find())
        {
            String attrs = m.group(1);
            String type = firstAttr(attrs, "type").toLowerCase(Locale.ROOT);
            if (type.contains("application/json+oembed"))
            {
                String href = firstAttr(attrs, "href");
                String resolved = resolveSubResource(baseUri, href);
                if (!resolved.isEmpty()) return resolved;
            }
        }
        return "";
    }

    private ImLinkPreviewVO fetchOembedEndpoint(URI originalUri, URI pageUri, String endpointUrl)
    {
        try
        {
            URI oembedUri = parseAndValidateUri(endpointUrl);
            if (!isPublicAddress(oembedUri.getHost())) return null;
            HttpRequest req = HttpRequest.newBuilder(oembedUri)
                    .timeout(Duration.ofSeconds(4))
                    .header("User-Agent", BROWSER_UA)
                    .header("Accept", "application/json")
                    .header("Accept-Encoding", "gzip, deflate")
                    .GET()
                    .build();
            HttpResponse<InputStream> resp = sendWithFallback(oembedUri, req);
            byte[] bytes = readDecodedLimited(resp.body(), resp.headers().firstValue("content-encoding").orElse(""), 64 * 1024);
            if (resp.statusCode() != 200 || bytes.length == 0) return null;
            JsonNode root = objectMapper.readTree(bytes);
            String title = cleanText(root.path("title").asText(""), 120);
            String author = cleanText(root.path("author_name").asText(""), 60);
            String provider = cleanText(root.path("provider_name").asText(""), 40);
            String thumb = upgradeImageHttps(resolveSubResource(pageUri, root.path("thumbnail_url").asText("")));
            String htmlExcerpt = cleanText(stripHtml(root.path("html").asText("")), 140);
            String desc = !author.isEmpty()
                    ? (htmlExcerpt.isEmpty() ? ("作者：" + author) : (htmlExcerpt + " · " + author))
                    : htmlExcerpt;
            if (title.isEmpty() && desc.isEmpty() && thumb.isEmpty()) return null;
            String domain = displayDomain(pageUri.getHost());
            String favicon = pageUri.getAuthority() != null
                    ? (pageUri.getScheme() + "://" + pageUri.getAuthority() + "/favicon.ico")
                    : "";
            return new ImLinkPreviewVO(
                    originalUri.toString(),
                    pageUri.toString(),
                    title.isEmpty() ? domain : title,
                    cleanText(desc, 200),
                    firstNonBlank(provider, lookupKnownSiteName(domain)),
                    domain,
                    favicon,
                    thumb,
                    true
            );
        }
        catch (Exception ex)
        {
            return null;
        }
    }

    /** 通用五重 HTML 元数据提取：OpenGraph + Twitter Card + itemprop + JSON-LD + 语义正文/首图兜底。 */
    ImLinkPreviewVO parseHtmlMetadata(URI originalUri, URI finalUri, String html)
    {
        if (html == null || html.isBlank())
        {
            return null;
        }
        String ogTitle = "";
        String twitterTitle = "";
        String itemTitle = "";
        String ogDesc = "";
        String metaDesc = "";
        String ogSite = "";
        String ogImage = "";
        String twitterImage = "";
        String itemImage = "";
        String ogUrl = "";
        Music pageMusic = ImMusicLinkPreview.fromShareUrl(finalUri);
        boolean neteaseTrackPage = pageMusic != null && "netease".equals(pageMusic.provider());
        String musicArtist = "";
        Integer durationSeconds = null;

        Matcher metaMatcher = META_TAG_PATTERN.matcher(html);
        while (metaMatcher.find())
        {
            String attrs = metaMatcher.group(1);
            String prop = firstAttr(attrs, "property", "name", "itemprop").toLowerCase(Locale.ROOT);
            String content = firstAttr(attrs, "content");
            if (prop.isEmpty() || content.isEmpty()) continue;
            switch (prop)
            {
                case "og:title" -> { if (ogTitle.isEmpty()) ogTitle = content; }
                case "twitter:title" -> { if (twitterTitle.isEmpty()) twitterTitle = content; }
                case "name", "headline" -> { if (itemTitle.isEmpty()) itemTitle = content; }
                case "og:description" -> { if (ogDesc.isEmpty()) ogDesc = content; }
                case "description", "twitter:description" -> { if (metaDesc.isEmpty()) metaDesc = content; }
                case "og:site_name", "application-name" -> { if (ogSite.isEmpty()) ogSite = content; }
                case "og:image", "og:image:secure_url", "og:image:url" -> { if (ogImage.isEmpty()) ogImage = content; }
                case "twitter:image", "twitter:image:src" -> { if (twitterImage.isEmpty()) twitterImage = content; }
                case "image", "thumbnailurl" -> { if (itemImage.isEmpty()) itemImage = content; }
                case "og:url" -> { if (ogUrl.isEmpty()) ogUrl = content; }
                case "og:music:artist" ->
                {
                    if (neteaseTrackPage && musicArtist.isEmpty()) musicArtist = cleanText(stripHtml(content), 120);
                }
                case "music:duration" ->
                {
                    if (neteaseTrackPage && durationSeconds == null && MUSIC_DURATION_PATTERN.matcher(content).matches())
                    {
                        int seconds = Integer.parseInt(content);
                        if (seconds <= MAX_TRACK_DURATION_SECONDS) durationSeconds = seconds;
                    }
                }
                default -> {}
            }
        }
        if (neteaseTrackPage && (!musicArtist.isEmpty() || durationSeconds != null))
        {
            pageMusic = new Music(pageMusic.provider(), pageMusic.trackId(), pageMusic.audioUrl(), pageMusic.embedUrl(),
                    musicArtist.isEmpty() ? null : musicArtist, durationSeconds);
        }

        // JSON-LD 结构化数据提取（新闻、博客、维基、知乎、豆瓣、YouTube、电商等通用标准）
        JsonLdMeta jsonLd = extractJsonLd(html);

        String htmlTitle = "";
        Matcher titleMatcher = TITLE_PATTERN.matcher(html);
        if (titleMatcher.find())
        {
            htmlTitle = stripHtml(titleMatcher.group(1));
        }
        String h1Title = "";
        if (ogTitle.isEmpty() && twitterTitle.isEmpty() && htmlTitle.isEmpty())
        {
            Matcher h1Matcher = H1_PATTERN.matcher(html);
            if (h1Matcher.find()) h1Title = stripHtml(h1Matcher.group(1));
        }

        String favicon = "";
        String touchIcon = "";
        Matcher linkMatcher = LINK_TAG_PATTERN.matcher(html);
        while (linkMatcher.find())
        {
            String attrs = linkMatcher.group(1);
            String rel = firstAttr(attrs, "rel").toLowerCase(Locale.ROOT);
            if (rel.contains("apple-touch-icon") && touchIcon.isEmpty())
            {
                String href = firstAttr(attrs, "href");
                if (!href.isEmpty()) touchIcon = resolveSubResource(finalUri, href);
            }
            if (rel.contains("icon") && favicon.isEmpty())
            {
                String href = firstAttr(attrs, "href");
                if (!href.isEmpty()) favicon = resolveSubResource(finalUri, href);
            }
        }
        if (favicon.isEmpty() && finalUri.getAuthority() != null)
        {
            favicon = finalUri.getScheme() + "://" + finalUri.getAuthority() + "/favicon.ico";
        }

        ImMusicLinkPreview.QqTrack qqTrack = ImMusicLinkPreview.readQqTrack(finalUri, html, objectMapper);
        String qqTitle = qqTrack == null ? "" : qqTrack.title();
        String qqArtists = qqTrack == null ? "" : qqTrack.artists();
        String qqImage = qqTrack == null ? "" : qqTrack.image();
        String title = cleanText(firstNonBlank(qqTitle, ogTitle, twitterTitle, jsonLd.title, itemTitle, htmlTitle, h1Title), 120);
        String description = cleanText(firstNonBlank(qqArtists, ogDesc, metaDesc, jsonLd.description), 220);
        if (description.isEmpty())
        {
            description = extractBodyExcerpt(html, title);
        }
        String domain = displayDomain(finalUri.getHost());
        String siteName = cleanText(firstNonBlank(ogSite, jsonLd.siteName, lookupKnownSiteName(domain)), 60);
        String rawImage = firstNonBlank(qqImage, ogImage, twitterImage, jsonLd.image, itemImage);
        String image = upgradeImageHttps(resolveSubResource(finalUri, rawImage));
        if (image.isEmpty())
        {
            image = upgradeImageHttps(findFirstContentImage(finalUri, html));
        }
        if (image.isEmpty() && !touchIcon.isEmpty())
        {
            image = upgradeImageHttps(touchIcon);
        }
        String canonical = resolveSubResource(finalUri, ogUrl);
        if (canonical.isEmpty())
        {
            canonical = finalUri.toString();
        }
        if (title.isEmpty())
        {
            return null;
        }
        Music music = pageMusic == null ? ImMusicLinkPreview.fromShareUrl(originalUri) : pageMusic;
        return new ImLinkPreviewVO(
                originalUri.toString(),
                canonical,
                title,
                description,
                siteName,
                domain,
                upgradeImageHttps(favicon),
                image,
                true,
                qqTrack == null ? music : qqTrack.music()
        );
    }

    private record JsonLdMeta(String title, String description, String image, String siteName)
    {
        static final JsonLdMeta EMPTY = new JsonLdMeta("", "", "", "");
    }

    private JsonLdMeta extractJsonLd(String html)
    {
        Matcher m = JSON_LD_PATTERN.matcher(html);
        String title = "";
        String desc = "";
        String image = "";
        String siteName = "";
        int blocks = 0;
        while (m.find() && blocks < 5)
        {
            blocks++;
            String raw = m.group(1).trim();
            if (raw.isEmpty() || raw.length() > 64 * 1024) continue;
            try
            {
                JsonNode node = objectMapper.readTree(raw);
                JsonLdMeta found = readJsonLdNode(node);
                if (title.isEmpty()) title = found.title;
                if (desc.isEmpty()) desc = found.description;
                if (image.isEmpty()) image = found.image;
                if (siteName.isEmpty()) siteName = found.siteName;
                if (!title.isEmpty() && !desc.isEmpty() && !image.isEmpty()) break;
            }
            catch (Exception ignored)
            {
                // 忽略格式不规范的 LD+JSON 块
            }
        }
        return new JsonLdMeta(title, desc, image, siteName);
    }

    private JsonLdMeta readJsonLdNode(JsonNode node)
    {
        if (node == null || node.isMissingNode() || node.isNull()) return JsonLdMeta.EMPTY;
        if (node.isArray())
        {
            String t = "", d = "", img = "", s = "";
            for (JsonNode child : node)
            {
                JsonLdMeta sub = readJsonLdNode(child);
                if (t.isEmpty()) t = sub.title;
                if (d.isEmpty()) d = sub.description;
                if (img.isEmpty()) img = sub.image;
                if (s.isEmpty()) s = sub.siteName;
            }
            return new JsonLdMeta(t, d, img, s);
        }
        if (node.has("@graph"))
        {
            return readJsonLdNode(node.get("@graph"));
        }
        String t = firstNonBlank(node.path("headline").asText(""), node.path("name").asText(""));
        String d = firstNonBlank(node.path("description").asText(""), node.path("abstract").asText(""));
        String img = extractJsonLdImage(node.get("image"));
        if (img.isEmpty()) img = extractJsonLdImage(node.get("thumbnailUrl"));
        String s = node.path("publisher").path("name").asText("");
        return new JsonLdMeta(t, d, img, s);
    }

    private static String extractJsonLdImage(JsonNode imgNode)
    {
        if (imgNode == null || imgNode.isNull() || imgNode.isMissingNode()) return "";
        if (imgNode.isTextual()) return imgNode.asText("");
        if (imgNode.isObject()) return firstNonBlank(imgNode.path("url").asText(""), imgNode.path("contentUrl").asText(""));
        if (imgNode.isArray() && !imgNode.isEmpty()) return extractJsonLdImage(imgNode.get(0));
        return "";
    }

    /** 网站缺少 meta description 时，过滤脚本/导航后提取第一段有意义的正文摘要。 */
    static String extractBodyExcerpt(String html, String title)
    {
        if (html == null || html.isEmpty()) return "";
        int bodyStart = html.toLowerCase(Locale.ROOT).indexOf("<body");
        String slice = bodyStart >= 0 ? html.substring(bodyStart) : html;
        if (slice.length() > 120_000) slice = slice.substring(0, 120_000);
        String cleaned = NOISE_BLOCK_PATTERN.matcher(slice).replaceAll(" ");
        Matcher pm = P_TAG_PATTERN.matcher(cleaned);
        int checked = 0;
        while (pm.find() && checked < 20)
        {
            checked++;
            String text = cleanText(stripHtml(pm.group(1)), 180);
            if (text.length() >= 18 && !text.equalsIgnoreCase(title))
            {
                return text;
            }
        }
        return "";
    }

    private static boolean isRichPreview(ImLinkPreviewVO vo)
    {
        if (vo == null || !vo.isResolved()) return false;
        if (vo.getMusic() != null && "audio".equals(vo.getMusic().provider())) return true;

        String title = vo.getTitle() == null ? "" : vo.getTitle().trim();
        String domain = vo.getDomain() == null ? "" : vo.getDomain().trim();
        boolean titleIsBareDomain = title.isEmpty()
                || title.equalsIgnoreCase(domain)
                || title.equalsIgnoreCase("www." + domain)
                || title.contains("Just a moment")
                || title.contains("Attention Required");
        if (titleIsBareDomain) return false;
        return !vo.getDescription().isEmpty() || !vo.getImage().isEmpty();
    }

    private static ImLinkPreviewVO pickBetterPreview(ImLinkPreviewVO a, ImLinkPreviewVO b)
    {
        if (a == null) return b;
        if (b == null) return a;
        return scorePreview(b) > scorePreview(a) ? mergePreviews(b, a) : mergePreviews(a, b);
    }

    private static int scorePreview(ImLinkPreviewVO vo)
    {
        if (vo == null || !vo.isResolved()) return 0;
        int score = 1;
        if (vo.getTitle() != null && !vo.getTitle().isBlank() && !vo.getTitle().equalsIgnoreCase(vo.getDomain())) score += 2;
        if (vo.getDescription() != null && !vo.getDescription().isBlank()) score += 3;
        if (vo.getImage() != null && !vo.getImage().isBlank()) score += 4;
        return score;
    }

    private static ImLinkPreviewVO mergePreviews(ImLinkPreviewVO primary, ImLinkPreviewVO supplement)
    {
        if (primary == null) return supplement;
        if (supplement == null) return primary;
        return new ImLinkPreviewVO(
                firstNonBlank(primary.getUrl(), supplement.getUrl()),
                firstNonBlank(primary.getCanonicalUrl(), supplement.getCanonicalUrl()),
                firstNonBlank(primary.getTitle(), supplement.getTitle()),
                firstNonBlank(primary.getDescription(), supplement.getDescription()),
                firstNonBlank(primary.getSiteName(), supplement.getSiteName()),
                firstNonBlank(primary.getDomain(), supplement.getDomain()),
                firstNonBlank(primary.getFavicon(), supplement.getFavicon()),
                firstNonBlank(primary.getImage(), supplement.getImage()),
                primary.isResolved() || supplement.isResolved(),
                primary.getMusic() != null ? primary.getMusic() : supplement.getMusic()
        );
    }

    private static String findFirstContentImage(URI baseUri, String html)
    {
        Matcher m = IMG_TAG_PATTERN.matcher(html);
        int scanned = 0;
        while (m.find() && scanned < 25)
        {
            scanned++;
            String attrs = m.group(1);
            String src = firstAttr(attrs, "data-src", "src", "data-original");
            if (src.isEmpty() || src.startsWith("data:")) continue;
            String lower = src.toLowerCase(Locale.ROOT);
            if (lower.contains("favicon") || lower.contains("logo") || lower.contains("sprite")
                    || lower.contains("pixel") || lower.contains("spacer") || lower.endsWith(".svg"))
            {
                continue;
            }
            String resolved = resolveSubResource(baseUri, src);
            if (!resolved.isEmpty()) return resolved;
        }
        return "";
    }

    private ImLinkPreviewVO twitterFallback(URI uri, String handle)
    {
        return new ImLinkPreviewVO(
                uri.toString(),
                uri.toString(),
                "@" + handle + " 的 X 推文",
                "点击查看原推文内容",
                "X",
                "x.com",
                "https://abs.twimg.com/favicons/twitter.3.ico",
                "",
                true
        );
    }

    ImLinkPreviewVO fallback(URI uri, String host)
    {
        String domain = displayDomain(host);
        String path = uri.getPath();
        String desc = "";
        if (path != null && !path.isEmpty() && !"/".equals(path))
        {
            desc = path.length() > 80 ? path.substring(0, 80) + "…" : path;
        }
        return new ImLinkPreviewVO(
                uri.toString(),
                uri.toString(),
                domain,
                desc,
                lookupKnownSiteName(domain),
                domain,
                "",
                "",
                false
        );
    }

    private static String formatCount(long count)
    {
        if (count >= 10000)
        {
            return String.format(Locale.ROOT, "%.1f万", count / 10000.0);
        }
        return String.valueOf(count);
    }

    static String upgradeImageHttps(String url)
    {
        if (url == null || !url.startsWith("http://")) return url == null ? "" : url;
        String lower = url.toLowerCase(Locale.ROOT);
        if (lower.contains("hdslb.com/") || lower.contains("qpic.cn/") || lower.contains("zhimg.com/")
                || lower.contains("sinaimg.cn/") || lower.contains("alicdn.com/") || lower.contains("byteimg.com/")
                || lower.contains("bdstatic.com/") || lower.contains("126.net/") || lower.contains("gtimg.com/")
                || lower.contains("githubusercontent.com/") || lower.contains("twimg.com/"))
        {
            return "https://" + url.substring("http://".length());
        }
        return url;
    }

    private static String displayDomain(String host)
    {
        String normalized = normalizeHost(host);
        return normalized.startsWith("www.") ? normalized.substring(4) : normalized;
    }

    private static String lookupKnownSiteName(String domain)
    {
        if (domain == null || domain.isEmpty()) return "";
        String direct = KNOWN_SITE_NAMES.get(domain);
        if (direct != null) return direct;
        for (Map.Entry<String, String> entry : KNOWN_SITE_NAMES.entrySet())
        {
            if (domain.endsWith("." + entry.getKey()))
            {
                return entry.getValue();
            }
        }
        return "";
    }

    static URI parseAndValidateUri(String rawUrl)
    {
        if (rawUrl == null || rawUrl.isBlank())
        {
            throw new ServiceException("链接地址不能为空");
        }
        String trimmed = rawUrl.trim();
        if (trimmed.length() > MAX_URL_LENGTH)
        {
            throw new ServiceException("链接地址过长");
        }
        final URI uri;
        try
        {
            uri = URI.create(trimmed);
        }
        catch (IllegalArgumentException ex)
        {
            throw new ServiceException("链接地址格式不正确");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!"http".equals(scheme) && !"https".equals(scheme))
        {
            throw new ServiceException("仅支持 http 或 https 链接");
        }
        if (uri.getHost() == null || uri.getHost().isBlank())
        {
            throw new ServiceException("链接缺少有效域名");
        }
        return uri;
    }

    static boolean isPublicAddress(String host)
    {
        if (host == null || host.isBlank()) return false;
        String lower = host.toLowerCase(Locale.ROOT);
        if ("localhost".equals(lower) || lower.endsWith(".local") || lower.endsWith(".internal"))
        {
            return false;
        }
        try
        {
            InetAddress[] addresses = InetAddress.getAllByName(host);
            if (addresses.length == 0) return false;
            for (InetAddress addr : addresses)
            {
                if (isBlockedAddress(addr)) return false;
            }
            return true;
        }
        catch (Exception ex)
        {
            return false;
        }
    }

    static boolean isBlockedAddress(InetAddress addr)
    {
        if (addr.isAnyLocalAddress()
                || addr.isLoopbackAddress()
                || addr.isLinkLocalAddress()
                || addr.isSiteLocalAddress()
                || addr.isMulticastAddress())
        {
            return true;
        }
        byte[] bytes = addr.getAddress();
        if (bytes.length == 4)
        {
            int b0 = bytes[0] & 0xFF;
            int b1 = bytes[1] & 0xFF;
            if (b0 == 0 || (b0 == 100 && b1 >= 64 && b1 <= 127) || (b0 == 198 && (b1 == 18 || b1 == 19)))
            {
                return true;
            }
        }
        else if (bytes.length == 16)
        {
            int b0 = bytes[0] & 0xFF;
            if ((b0 & 0xFE) == 0xFC) return true;
        }
        return false;
    }

    private static boolean isTwitterHost(String host)
    {
        return "x.com".equals(host) || "www.x.com".equals(host)
                || "twitter.com".equals(host) || "www.twitter.com".equals(host)
                || "mobile.twitter.com".equals(host);
    }

    private static boolean isHtmlContentType(String contentType)
    {
        if (contentType == null || contentType.isBlank()) return true;
        String lower = contentType.toLowerCase(Locale.ROOT);
        return lower.contains("text/html") || lower.contains("application/xhtml");
    }

    private static Charset detectCharset(String contentType, byte[] bytes)
    {
        Matcher headerMatcher = CHARSET_PATTERN.matcher(contentType == null ? "" : contentType);
        if (headerMatcher.find())
        {
            Charset cs = safeCharset(headerMatcher.group(1));
            if (cs != null) return cs;
        }
        String head = new String(bytes, 0, Math.min(bytes.length, 4096), StandardCharsets.ISO_8859_1);
        Matcher metaMatcher = CHARSET_PATTERN.matcher(head);
        if (metaMatcher.find())
        {
            Charset cs = safeCharset(metaMatcher.group(1));
            if (cs != null) return cs;
        }
        return StandardCharsets.UTF_8;
    }

    private static Charset safeCharset(String name)
    {
        try
        {
            if ("gb2312".equalsIgnoreCase(name)) return Charset.forName("GB18030");
            return Charset.forName(name);
        }
        catch (Exception ex)
        {
            return null;
        }
    }

    static byte[] readDecodedLimited(InputStream in, String contentEncoding, int maxBytes) throws IOException
    {
        if (in == null) return new byte[0];
        String enc = contentEncoding == null ? "" : contentEncoding.toLowerCase(Locale.ROOT);
        InputStream source = in;
        try
        {
            if (enc.contains("gzip")) source = new GZIPInputStream(in);
            else if (enc.contains("deflate")) source = new InflaterInputStream(in);
            return readLimited(source, maxBytes);
        }
        finally
        {
            closeQuietly(source);
            closeQuietly(in);
        }
    }

    private static byte[] readLimited(InputStream in, int maxBytes) throws IOException
    {
        if (in == null) return new byte[0];
        try (InputStream stream = in; ByteArrayOutputStream out = new ByteArrayOutputStream())
        {
            byte[] buf = new byte[8192];
            int remaining = maxBytes;
            int read;
            while (remaining > 0 && (read = stream.read(buf, 0, Math.min(buf.length, remaining))) != -1)
            {
                out.write(buf, 0, read);
                remaining -= read;
            }
            return out.toByteArray();
        }
    }

    private static void closeQuietly(InputStream in)
    {
        if (in != null)
        {
            try { in.close(); } catch (IOException ignored) {}
        }
    }

    private static String firstAttr(String attrs, String... names)
    {
        Matcher m = ATTR_PATTERN.matcher(attrs);
        while (m.find())
        {
            String attrName = m.group(1).toLowerCase(Locale.ROOT);
            for (String target : names)
            {
                if (attrName.equals(target))
                {
                    String val = m.group(2) != null ? m.group(2)
                            : (m.group(3) != null ? m.group(3) : m.group(4));
                    if (val != null && !val.isBlank()) return val.trim();
                }
            }
        }
        return "";
    }

    private static String resolveSubResource(URI base, String raw)
    {
        if (raw == null || raw.isBlank()) return "";
        String cleaned = decodeHtmlEntities(raw.trim());
        try
        {
            URI resolved = base.resolve(cleaned);
            String scheme = resolved.getScheme() == null ? "" : resolved.getScheme().toLowerCase(Locale.ROOT);
            if (!"http".equals(scheme) && !"https".equals(scheme)) return "";
            return resolved.toString();
        }
        catch (Exception ex)
        {
            return "";
        }
    }

    private static String stripHtml(String html)
    {
        if (html == null) return "";
        return HTML_TAG_PATTERN.matcher(html).replaceAll(" ");
    }

    static String cleanText(String raw, int maxLen)
    {
        if (raw == null || raw.isBlank()) return "";
        String decoded = decodeHtmlEntities(raw).replaceAll("\\s+", " ").trim();
        if (decoded.length() <= maxLen) return decoded;
        return decoded.substring(0, Math.max(1, maxLen - 1)) + "…";
    }

    private static String decodeHtmlEntities(String value)
    {
        if (value == null || !value.contains("&")) return value == null ? "" : value;
        String result = value
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&apos;", "'")
                .replace("&nbsp;", " ");
        Matcher m = Pattern.compile("&#(x?[0-9a-fA-F]+);").matcher(result);
        StringBuilder sb = new StringBuilder();
        while (m.find())
        {
            String token = m.group(1);
            try
            {
                int cp = token.startsWith("x") || token.startsWith("X")
                        ? Integer.parseInt(token.substring(1), 16)
                        : Integer.parseInt(token, 10);
                if (Character.isValidCodePoint(cp))
                {
                    m.appendReplacement(sb, Matcher.quoteReplacement(new String(Character.toChars(cp))));
                    continue;
                }
            }
            catch (NumberFormatException ignored) {}
            m.appendReplacement(sb, Matcher.quoteReplacement(m.group(0)));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private static String firstNonBlank(String... values)
    {
        for (String v : values)
        {
            if (v != null && !v.isBlank()) return v;
        }
        return "";
    }

    private static String normalizeHost(String host)
    {
        return host == null ? "" : host.trim().toLowerCase(Locale.ROOT);
    }

    private static String stripPort(String hostHeader)
    {
        if (hostHeader == null || hostHeader.isBlank()) return "";
        String h = hostHeader.trim();
        if (h.startsWith("["))
        {
            int end = h.indexOf(']');
            return end > 0 ? h.substring(1, end) : h;
        }
        int colon = h.indexOf(':');
        return colon > 0 ? h.substring(0, colon) : h;
    }

    private static String sha256Hex(String input)
    {
        try
        {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(input.getBytes(StandardCharsets.UTF_8)));
        }
        catch (Exception ex)
        {
            return Integer.toHexString(input.hashCode());
        }
    }

    private ImLinkPreviewVO readCache(String key)
    {
        if (redisTemplate == null) return null;
        try
        {
            String json = redisTemplate.opsForValue().get(key);
            if (json == null || json.isBlank()) return null;
            return objectMapper.readValue(json, ImLinkPreviewVO.class);
        }
        catch (Exception ex)
        {
            return null;
        }
    }

    private void writeCache(String key, ImLinkPreviewVO value)
    {
        if (redisTemplate == null || value == null) return;
        try
        {
            String json = objectMapper.writeValueAsString(value);
            redisTemplate.opsForValue().set(key, json, value.isResolved() ? RESOLVED_TTL : FALLBACK_TTL);
        }
        catch (Exception ex)
        {
            log.debug("缓存链接预览失败，key={}", key);
        }
    }
}
