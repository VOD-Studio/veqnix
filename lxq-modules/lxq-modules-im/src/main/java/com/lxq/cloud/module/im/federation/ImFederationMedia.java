package com.lxq.cloud.module.im.federation;

import com.lxq.common.core.event.PublicImageStored;
import org.springframework.context.ApplicationEventPublisher;

import com.fasterxml.jackson.databind.JsonNode;
import com.lxq.cloud.module.im.attachment.ImAttachmentService;
import com.lxq.cloud.module.im.attachment.ImAttachmentDescriptor;
import com.lxq.common.core.exception.ServiceException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.DigestInputStream;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Pattern;

/** 在联邦边车与聊天静态资源之间映射图片、视频和语音。 */
@Component
class ImFederationMedia
{
    static final int MAX_BYTES = 20 * 1024 * 1024;
    static final int MAX_VIDEO_BYTES = 50 * 1024 * 1024;
    /** Kizuna 没有语音事件，语音按单个音频媒体项传输，上限与 Violet 等对端一致。 */
    static final int MAX_AUDIO_BYTES = 10 * 1024 * 1024;
    private static final Set<String> AUDIO_MIME = Set.of("audio/mpeg", "audio/mp4", "audio/ogg", "audio/webm", "audio/wav");
    private static final String STATIC_PREFIX = "/file/statics/";
    private static final String PROXY_PREFIX = "/local/v1/media/";
    static final String VIDEO_PREFIX = "/file/statics/kizuna-video/";
    static final String AUDIO_PREFIX = "/file/statics/kizuna-audio/";
    private static final Pattern MEDIA_ID = Pattern.compile("[A-Za-z0-9._-]{1,64}@[a-z0-9][a-z0-9.:-]{0,252}");
    /** 签名后面可以带 sha256、kind、name 等参数，它们也在签名范围内，由边车校验。 */
    private static final Pattern SIGNATURE = Pattern.compile(
            "exp=[0-9]{1,19}&sig=[A-Za-z0-9_-]{20,128}(?:&[a-z0-9_]{1,32}=[A-Za-z0-9._~%+-]{0,1000}){0,8}");
    private static final Pattern STICKER = Pattern.compile("stickers/[A-Za-z0-9_-]+\\.png");
    private static final Pattern LINK_TOKEN = Pattern.compile("[A-Za-z0-9_-]{4,480}\\.[A-Za-z0-9_-]{43}");

    private final Path files;
    private final ApplicationEventPublisher events;
    private final String controlOrigin;
    private final String controlSecret;
    private final byte[] cacheSalt;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();

    ImFederationMedia(@Value("${file.path:.}") String files, @Value("${lxq.im.federation.control-url:}") String controlOrigin,
                      @Value("${lxq.im.federation.control-secret:}") String controlSecret, ApplicationEventPublisher events)
    {
        this.files = Path.of(files).toAbsolutePath().normalize();
        this.events = events;
        this.controlOrigin = controlOrigin;
        this.controlSecret = controlSecret;
        this.cacheSalt = controlSecret.getBytes(StandardCharsets.UTF_8);
    }

    record Image(String mimeType, String extension, long size)
    {
        boolean video() { return mimeType.startsWith("video/"); }
        boolean audio() { return mimeType.startsWith("audio/"); }
    }
    record Download(String mimeType, Resource resource) {}
    /** 签名链接指向的远端媒体，播放时才向边车取。 */
    record MediaLink(String id, String mimeType)
    {
        int maxBytes() { return isAudioMime(mimeType) ? MAX_AUDIO_BYTES : MAX_VIDEO_BYTES; }

        /** 转写和看视频的服务按扩展名识别格式。 */
        String fileName()
        {
            return "media." + switch (mimeType)
            {
                case "audio/mpeg" -> "mp3";
                case "audio/mp4" -> "m4a";
                case "video/quicktime" -> "mov";
                default -> mimeType.substring(mimeType.indexOf('/') + 1);
            };
        }
    }
    record Imported(String url, int width, int height, String mimeType)
    {
        boolean video() { return mimeType.startsWith("video/"); }
        boolean audio() { return mimeType.startsWith("audio/"); }
    }
    private record Audio(Image image, Resource resource) {}

    /** 只认位图：头像、表情回应和贴纸都不能用音频或视频充当。 */
    Image inspect(String url)
    {
        Image media = inspectMedia(url);
        return media == null || media.video() || media.audio() ? null : media;
    }

    Image inspectMedia(String url)
    {
        try
        {
            return inspect(resource(url));
        }
        catch (IOException | IllegalArgumentException exception)
        {
            return null;
        }
    }

    Download read(String url)
    {
        try
        {
            Resource resource = resource(url);
            Image image = inspect(resource);
            return image == null ? null : new Download(image.mimeType(), resource);
        }
        catch (IOException | IllegalArgumentException exception)
        {
            return null;
        }
    }

    /** 本站语音的音频类型由扩展名决定，内容仍须是匹配的容器，不能只凭扩展名出站。 */
    Image inspectAudio(String url)
    {
        Audio audio = audioFile(url);
        return audio == null ? null : audio.image();
    }

    Download readAudio(String url)
    {
        Audio audio = audioFile(url);
        return audio == null ? null : new Download(audio.image().mimeType(), audio.resource());
    }

    private Audio audioFile(String url)
    {
        try
        {
            Resource resource = resource(url);
            String declared = resource == null ? null : audioMime(resource.getFilename());
            Image image = declared == null ? null : inspect(resource, declared);
            return image != null && declared.equals(image.mimeType()) ? new Audio(image, resource) : null;
        }
        catch (IOException | IllegalArgumentException exception)
        {
            return null;
        }
    }

    /** 语音扩展名与对端接受的音频类型一一对应。 */
    private static String audioMime(String name)
    {
        if (name == null || name.lastIndexOf('.') < 0) return null;
        return switch (name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT))
        {
            case "webm" -> "audio/webm";
            case "mp4", "m4a" -> "audio/mp4";
            case "ogg", "opus" -> "audio/ogg";
            case "mp3" -> "audio/mpeg";
            case "wav" -> "audio/wav";
            default -> null;
        };
    }

    Imported importImage(JsonNode item, Duration timeout)
    {
        return importSigned(item.path("media_id").asText(""), item.path("url").asText(""), timeout);
    }

    Imported importMedia(JsonNode item, Duration timeout)
    {
        String mimeType = item.path("mime_type").asText("");
        return isVideoMime(mimeType) ? createLink(item, VIDEO_PREFIX, mimeType, MAX_VIDEO_BYTES)
                : isAudioMime(mimeType) ? importAudio(item, timeout) : importImage(item, timeout);
    }

    /**
     * 只接受与对端声明一致的音频，保存到与图片相同的边车缓存目录。
     * 限时内没取完或边车暂时取不到时，改用播放时再取的签名链接。
     */
    Imported importAudio(JsonNode item, Duration timeout)
    {
        String mediaId = item.path("media_id").asText("");
        String signature = proxySignature(mediaId, item.path("url").asText(""));
        String mimeType = item.path("mime_type").asText("").strip().toLowerCase(Locale.ROOT);
        if (signature == null || !isAudioMime(mimeType)) return null;
        try
        {
            return fetchFromProxy(mediaId, signature, timeout, MAX_AUDIO_BYTES, mimeType);
        }
        catch (IOException | ExecutionException | TimeoutException exception)
        {
            return createLink(item, AUDIO_PREFIX, mimeType, MAX_AUDIO_BYTES);
        }
    }

    String importAvatar(String url)
    {
        try
        {
            String path = URI.create(url).getPath();
            if (path == null || !path.startsWith(PROXY_PREFIX)) return null;
            Imported imported = importSigned(path.substring(PROXY_PREFIX.length()), url, Duration.ofSeconds(4));
            return imported == null ? null : imported.url();
        }
        catch (IllegalArgumentException exception)
        {
            return null;
        }
    }

    String importAvatarById(String mediaId)
    {
        if (controlSecret.isBlank()) return null;
        Imported imported = importFromProxy(mediaId, null, Duration.ofSeconds(4));
        return imported == null ? null : imported.url();
    }

    private Imported importSigned(String mediaId, String url, Duration timeout)
    {
        String signature = proxySignature(mediaId, url);
        return signature == null ? null : importFromProxy(mediaId, signature, timeout);
    }

    private static String proxySignature(String mediaId, String url)
    {
        try
        {
            URI provided = URI.create(url);
            String query = provided.getRawQuery();
            if (!(PROXY_PREFIX + mediaId).equals(provided.getPath()) || query == null || !SIGNATURE.matcher(query).matches())
                return null;
            return query;
        }
        catch (IllegalArgumentException exception)
        {
            return null;
        }
    }

    /** 只从本机边车的签名代理读取发送站自己的文件，不接受消息中的主机名或重定向。 */
    ImAttachmentDescriptor importFile(
            JsonNode item, String origin, long owner, ImAttachmentService storage)
    {
        String id = item.path("media_id").asText("");
        String signature = proxySignature(id, item.path("url").asText(""));
        String name = item.path("alt").asText("");
        long size = item.path("size").asLong();
        String mime = item.path("mime_type").asText("");
        if (controlOrigin.isBlank() || !validMediaId(id) || !id.startsWith("lxq-doc-")
                || !id.endsWith("@" + origin) || signature == null || name.isBlank() || name.codePointCount(0,name.length()) > 160
                || size < 1 || size > ImAttachmentService.MAX_BYTES) return null;
        try
        {
            Duration timeout = Duration.ofSeconds(Math.min(600, 15 + size / (512 * 1024)));
            var request = HttpRequest.newBuilder(proxyUri(id, signature)).timeout(timeout).GET().build();
            return storage.importGroupFile(owner, name, mime, size, target -> {
                try
                {
                    return download(request, target, (int) size, timeout, mime) == 200 ? Files.size(target) : -1;
                }
                catch (InterruptedException ex) { Thread.currentThread().interrupt(); return -1; }
                catch (ExecutionException | TimeoutException ex) { return -1; }
            });
        }
        catch (IllegalArgumentException | ServiceException ex) { return null; }
    }

    private Imported createLink(JsonNode item, String prefix, String mimeType, int limit)
    {
        String id = item.path("media_id").asText("");
        long size = item.path("size").asLong(0);
        if (controlOrigin.isBlank() || controlSecret.isBlank() || !validMediaId(id)
                || proxySignature(id, item.path("url").asText("")) == null || size < 0 || size > limit)
            return null;
        Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
        String payload = encoder.encodeToString((id + "\n" + mimeType).getBytes(StandardCharsets.UTF_8));
        String token = payload + "." + encoder.encodeToString(linkSignature(payload));
        return new Imported(prefix + token, 0, 0, mimeType);
    }

    MediaLink mediaLink(String token)
    {
        if (controlOrigin.isBlank() || controlSecret.isBlank() || !LINK_TOKEN.matcher(token).matches()) return null;
        int dot = token.indexOf('.');
        String payload = token.substring(0, dot);
        Base64.Decoder decoder = Base64.getUrlDecoder();
        byte[] supplied = decoder.decode(token.substring(dot + 1));
        if (!MessageDigest.isEqual(linkSignature(payload), supplied)) return null;
        String[] parts = new String(decoder.decode(payload), StandardCharsets.UTF_8).split("\n", -1);
        if (parts.length != 2 || !validMediaId(parts[0])
                || !(isVideoMime(parts[1]) || isAudioMime(parts[1]))) return null;
        return new MediaLink(parts[0], parts[1]);
    }

    private byte[] linkSignature(String payload)
    {
        try
        {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(cacheSalt, "HmacSHA256"));
            mac.update("lxq-kizuna-video-v1:".getBytes(StandardCharsets.UTF_8));
            return mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
        }
        catch (GeneralSecurityException exception)
        {
            throw new IllegalStateException("无法签名联邦媒体链接", exception);
        }
    }

    HttpResponse<InputStream> openLink(MediaLink link, boolean head, String range)
            throws IOException, InterruptedException
    {
        HttpRequest.Builder request = HttpRequest.newBuilder(proxyUri(link.id(), null))
                .header("Authorization", "Bearer " + controlSecret)
                .method(head ? "HEAD" : "GET", HttpRequest.BodyPublishers.noBody())
                .timeout(Duration.ofMinutes(2));
        if (range != null) request.header("Range", range);
        return http.send(request.build(), HttpResponse.BodyHandlers.ofInputStream());
    }

    private URI proxyUri(String mediaId, String query)
    {
        // 查询串须原样转交：URI 的多参数构造器会把 % 再编码一次，带中文文件名的签名就对不上了。
        URI origin = URI.create(controlOrigin);
        return URI.create(origin.getScheme() + "://" + origin.getRawAuthority() + PROXY_PREFIX + mediaId
                + (query == null ? "" : "?" + query));
    }

    private static boolean validMediaId(String mediaId)
    {
        return MEDIA_ID.matcher(mediaId).matches() && !mediaId.contains("..");
    }

    private Imported importFromProxy(String mediaId, String query, Duration timeout)
    {
        try
        {
            return fetchFromProxy(mediaId, query, timeout, MAX_BYTES, null);
        }
        catch (IOException | ExecutionException | TimeoutException exception)
        {
            return null;
        }
    }

    /**
     * audio 是对端声明的音频类型，为空时导入图片。视频不落盘，由播放入口按需回源。
     *
     * @return 边车明确拒绝或内容不符时为空；超时和暂时取不到时抛出异常
     */
    private Imported fetchFromProxy(String mediaId, String query, Duration timeout, int limit, String audio)
            throws IOException, ExecutionException, TimeoutException
    {
        if (controlOrigin.isBlank() || !validMediaId(mediaId)
                || timeout.isZero() || timeout.isNegative()) return null;
        try
        {
            HttpRequest.Builder request = HttpRequest.newBuilder(proxyUri(mediaId, query)).timeout(timeout).GET();
            if (query == null) request.header("Authorization", "Bearer " + controlSecret);
            Path directory = Files.createDirectories(files.resolve("kizuna")).toRealPath();
            if (!directory.startsWith(files.toRealPath())) return null;
            Path temporary = Files.createTempFile(directory, ".media-", ".tmp");
            try
            {
                int status = download(request.build(), temporary, limit, timeout, null);
                if (status == 408 || status == 429 || status >= 500) throw new IOException("联邦媒体暂时取不到");
                if (status != 200) return null;
                Image image = inspect(new FileSystemResource(temporary), audio);
                if (image == null || image.video() || (audio == null ? image.audio() : !audio.equals(image.mimeType()))) return null;
                String name = cacheName(temporary) + "." + image.extension();
                Path targetFile = directory.resolve(name);
                int[] size = { 0, 0 };
                if (!image.audio())
                {
                    try (InputStream stream = Files.newInputStream(temporary))
                    {
                        size = dimensions(stream.readNBytes(1024 * 1024));
                    }
                }
                if (!Files.exists(targetFile))
                {
                    Files.move(temporary, targetFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                    // 图片索引只登记位图，语音文件不参与缩略图与变体生成。
                    if (!image.audio()) events.publishEvent(new PublicImageStored(targetFile));
                }
                return new Imported(STATIC_PREFIX + "kizuna/" + name, size[0], size[1], image.mimeType());
            }
            finally
            {
                Files.deleteIfExists(temporary);
            }
        }
        catch (InterruptedException exception)
        {
            Thread.currentThread().interrupt();
            return null;
        }
        catch (IllegalArgumentException exception)
        {
            return null;
        }
    }

    private int download(HttpRequest request, Path target, int limit, Duration timeout, String mime)
            throws IOException, InterruptedException, ExecutionException, TimeoutException
    {
        try (FileChannel output = FileChannel.open(target, StandardOpenOption.WRITE))
        {
            var response = http.sendAsync(request, info -> info.statusCode() == 200
                    && (mime == null || mime.equalsIgnoreCase(info.headers().firstValue("Content-Type")
                            .orElse("").split(";")[0].trim()))
                    && info.headers().firstValueAsLong("Content-Length").orElse(0) <= limit
                    ? new BoundedFileSubscriber(output, limit)
                    : HttpResponse.BodySubscribers.discarding());
            try
            {
                return response.get(timeout.toNanos(), TimeUnit.NANOSECONDS).statusCode();
            }
            finally
            {
                if (!response.isDone()) response.cancel(true);
            }
        }
    }

    private static final class BoundedFileSubscriber implements HttpResponse.BodySubscriber<Void>
    {
        private final FileChannel output;
        private final int limit;
        private final CompletableFuture<Void> result = new CompletableFuture<>();
        private Flow.Subscription subscription;

        private BoundedFileSubscriber(FileChannel output, int limit)
        {
            this.output = output;
            this.limit = limit;
        }

        @Override
        public CompletionStage<Void> getBody()
        {
            return result;
        }

        @Override
        public void onSubscribe(Flow.Subscription subscription)
        {
            this.subscription = subscription;
            subscription.request(1);
        }

        @Override
        public void onNext(List<ByteBuffer> buffers)
        {
            try
            {
                for (ByteBuffer buffer : buffers)
                {
                    if (output.position() + buffer.remaining() > limit) throw new IOException("联邦媒体超过允许大小");
                    while (buffer.hasRemaining()) output.write(buffer);
                }
                subscription.request(1);
            }
            catch (IOException exception)
            {
                subscription.cancel();
                result.completeExceptionally(exception);
            }
        }

        @Override public void onError(Throwable error) { result.completeExceptionally(error); }
        @Override public void onComplete() { result.complete(null); }
    }

    private String cacheName(Path file) throws IOException
    {
        try
        {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(cacheSalt);
            try (DigestInputStream stream = new DigestInputStream(Files.newInputStream(file), digest))
            {
                stream.transferTo(OutputStream.nullOutputStream());
            }
            return HexFormat.of().formatHex(digest.digest());
        }
        catch (NoSuchAlgorithmException exception)
        {
            throw new IllegalStateException(exception);
        }
    }

    private Resource resource(String url) throws IOException
    {
        String relative = relative(url);
        if (relative == null) return null;
        if (STICKER.matcher(relative).matches()) return new ClassPathResource(relative);
        return new FileSystemResource(localFile(relative));
    }

    private static Image inspect(Resource resource)
    {
        return inspect(resource, null);
    }

    /** declared 是对端声明的音频类型，只用于区分同容器的音频与视频（webm、mp4）。 */
    private static Image inspect(Resource resource, String declared)
    {
        if (resource == null) return null;
        try (InputStream stream = resource.getInputStream())
        {
            long size = resource.contentLength();
            if (size <= 0 || size > MAX_VIDEO_BYTES) return null;
            Image image = identify(stream.readNBytes(4096), size, declared);
            return image == null || (!image.video() && size > (image.audio() ? MAX_AUDIO_BYTES : MAX_BYTES)) ? null : image;
        }
        catch (IOException exception)
        {
            return null;
        }
    }

    private static String relative(String url)
    {
        if (url == null || !url.startsWith(STATIC_PREFIX)) return null;
        String relative = url.substring(STATIC_PREFIX.length());
        if (relative.isEmpty() || relative.startsWith("/") || relative.contains("\\") || relative.contains(":")) return null;
        return relative;
    }

    private Path localFile(String relative) throws IOException
    {
        Path root = files.toRealPath();
        Path candidate = root.resolve(relative).normalize();
        if (!candidate.startsWith(root) || candidate.equals(root)) throw new IOException("联邦媒体必须位于静态资源目录内");
        for (Path part : root.relativize(candidate))
        {
            if (part.toString().startsWith(".")) throw new IOException("该资源不可用于联邦媒体");
        }
        Path actual = candidate.toRealPath();
        if (!actual.equals(candidate) || !Files.isRegularFile(actual)) throw new IOException("非有效静态资源");
        return actual;
    }

    private static Image identify(byte[] bytes, long size)
    {
        return identify(bytes, size, null);
    }

    private static Image identify(byte[] bytes, long size, String declared)
    {
        if (bytes.length < 12) return null;
        if ((bytes[0] & 255) == 255 && (bytes[1] & 255) == 216 && (bytes[2] & 255) == 255)
            return new Image("image/jpeg", "jpg", size);
        String header = new String(bytes, 0, Math.min(bytes.length, 16), StandardCharsets.ISO_8859_1);
        if (header.startsWith("\u0089PNG\r\n\u001a\n")) return new Image("image/png", "png", size);
        if (header.startsWith("GIF87a") || header.startsWith("GIF89a")) return new Image("image/gif", "gif", size);
        // RIFF 容器靠第 8 字节的形式字区分位图与波形音频。
        if (header.startsWith("RIFF") && header.startsWith("WEBP", 8)) return new Image("image/webp", "webp", size);
        if (header.startsWith("RIFF") && header.startsWith("WAVE", 8)) return new Image("audio/wav", "wav", size);
        if (header.startsWith("ftypavif", 4) || header.startsWith("ftypavis", 4)) return new Image("image/avif", "avif", size);
        if (header.startsWith("ftypqt  ", 4)) return new Image("video/quicktime", "mov", size);
        if (header.startsWith("ftyp", 4) && hasMp4Brand(bytes))
        {
            // 纯音频的 MPEG-4 与视频同容器，按发送方声明的类型或主品牌 M4A 区分。
            boolean audio = "audio/mp4".equals(declared) || header.startsWith("M4A ", 8)
                    || header.startsWith("M4B ", 8) || header.startsWith("M4P ", 8);
            return new Image(audio ? "audio/mp4" : "video/mp4", audio ? "m4a" : "mp4", size);
        }
        if (header.startsWith("OggS")) return new Image("audio/ogg", "ogg", size);
        // ID3 标签或 MPEG 音频帧头：版本、层、码率和采样率的索引都不能是保留值，ADTS 的 AAC 因此被排除。
        if (header.startsWith("ID3") || ((bytes[0] & 255) == 255 && (bytes[1] & 0xE0) == 0xE0
                && (bytes[1] & 0x18) != 0x08 && (bytes[1] & 0x06) != 0
                && (bytes[2] & 0xF0) != 0xF0 && (bytes[2] & 0x0C) != 0x0C))
            return new Image("audio/mpeg", "mp3", size);
        // EBML DocType 要明确为 webm，普通 Matroska 文件无法保证浏览器直接播放。
        if ((bytes[0] & 0xff) == 0x1a && (bytes[1] & 0xff) == 0x45
                && (bytes[2] & 0xff) == 0xdf && (bytes[3] & 0xff) == 0xa3
                && new String(bytes, StandardCharsets.ISO_8859_1).contains("\u0042\u0082\u0084webm"))
            return new Image("audio/webm".equals(declared) ? "audio/webm" : "video/webm", "webm", size);
        return null;
    }

    private static boolean hasMp4Brand(byte[] bytes)
    {
        int boxSize = ByteBuffer.wrap(bytes, 0, 4).getInt();
        if (boxSize < 16 || boxSize > bytes.length) return false;
        for (int offset = 8; offset + 4 <= boxSize; offset += 4)
        {
            if (offset == 12) continue; // ftyp 的 minor_version 不属于品牌字段。
            String brand = new String(bytes, offset, 4, StandardCharsets.ISO_8859_1);
            if (brand.equals("isom") || brand.startsWith("iso") || brand.startsWith("mp4")
                    || brand.equals("avc1") || brand.equals("dash") || brand.equals("M4V ")
                    || brand.equals("M4A ") || brand.equals("M4B ") || brand.equals("M4P ")) return true;
        }
        return false;
    }

    static boolean isVideoMime(String mime)
    {
        return "video/mp4".equals(mime) || "video/webm".equals(mime) || "video/quicktime".equals(mime);
    }

    static boolean isAudioMime(String mime)
    {
        return mime != null && AUDIO_MIME.contains(mime.strip().toLowerCase(Locale.ROOT));
    }

    /** 读取常见位图（PNG/GIF/WebP/JPEG）像素尺寸；无法解析时返回 [0, 0]。 */
    static int[] dimensions(byte[] bytes)
    {
        if (bytes == null || bytes.length < 10) return new int[] { 0, 0 };
        if (bytes.length >= 24 && (bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G')
        {
            int width = ((bytes[16] & 0xFF) << 24) | ((bytes[17] & 0xFF) << 16) | ((bytes[18] & 0xFF) << 8) | (bytes[19] & 0xFF);
            int height = ((bytes[20] & 0xFF) << 24) | ((bytes[21] & 0xFF) << 16) | ((bytes[22] & 0xFF) << 8) | (bytes[23] & 0xFF);
            return validDimensions(width, height);
        }
        if (bytes[0] == 'G' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == '8'
                && (bytes[4] == '7' || bytes[4] == '9') && bytes[5] == 'a')
        {
            int width = (bytes[6] & 0xFF) | ((bytes[7] & 0xFF) << 8);
            int height = (bytes[8] & 0xFF) | ((bytes[9] & 0xFF) << 8);
            return validDimensions(width, height);
        }
        if (bytes.length >= 25 && bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P')
        {
            String chunk = new String(bytes, 12, 4, StandardCharsets.ISO_8859_1);
            if ("VP8X".equals(chunk) && bytes.length >= 30)
            {
                int width = 1 + ((bytes[24] & 0xFF) | ((bytes[25] & 0xFF) << 8) | ((bytes[26] & 0xFF) << 16));
                int height = 1 + ((bytes[27] & 0xFF) | ((bytes[28] & 0xFF) << 8) | ((bytes[29] & 0xFF) << 16));
                return validDimensions(width, height);
            }
            if ("VP8L".equals(chunk) && (bytes[20] & 0xFF) == 0x2F)
            {
                int bits = (bytes[21] & 0xFF) | ((bytes[22] & 0xFF) << 8)
                        | ((bytes[23] & 0xFF) << 16) | ((bytes[24] & 0xFF) << 24);
                int width = (bits & 0x3FFF) + 1;
                int height = ((bits >>> 14) & 0x3FFF) + 1;
                return validDimensions(width, height);
            }
            if ("VP8 ".equals(chunk) && bytes.length >= 30
                    && (bytes[23] & 0xFF) == 0x9D && (bytes[24] & 0xFF) == 0x01 && (bytes[25] & 0xFF) == 0x2A)
            {
                int width = ((bytes[26] & 0xFF) | ((bytes[27] & 0xFF) << 8)) & 0x3FFF;
                int height = ((bytes[28] & 0xFF) | ((bytes[29] & 0xFF) << 8)) & 0x3FFF;
                return validDimensions(width, height);
            }
            return new int[] { 0, 0 };
        }
        if ((bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8)
        {
            int pos = 2;
            while (pos < bytes.length)
            {
                if ((bytes[pos] & 0xFF) != 0xFF)
                {
                    pos++;
                    continue;
                }
                while (pos < bytes.length && (bytes[pos] & 0xFF) == 0xFF) pos++;
                if (pos >= bytes.length) break;
                int marker = bytes[pos++] & 0xFF;
                if (marker == 0xD9 || marker == 0xDA) break;
                if ((marker >= 0xD0 && marker <= 0xD8) || marker == 0x01) continue;
                if (pos + 2 > bytes.length) break;
                int segmentLength = ((bytes[pos] & 0xFF) << 8) | (bytes[pos + 1] & 0xFF);
                if (segmentLength < 2 || pos + segmentLength > bytes.length) break;
                boolean sof = (marker >= 0xC0 && marker <= 0xC3) || (marker >= 0xC5 && marker <= 0xC7)
                        || (marker >= 0xC9 && marker <= 0xCB) || (marker >= 0xCD && marker <= 0xCF);
                if (sof && pos + 7 <= bytes.length)
                {
                    int height = ((bytes[pos + 3] & 0xFF) << 8) | (bytes[pos + 4] & 0xFF);
                    int width = ((bytes[pos + 5] & 0xFF) << 8) | (bytes[pos + 6] & 0xFF);
                    return validDimensions(width, height);
                }
                pos += segmentLength;
            }
        }
        return new int[] { 0, 0 };
    }

    private static int[] validDimensions(int width, int height)
    {
        return width >= 1 && width <= 16384 && height >= 1 && height <= 16384
                ? new int[] { width, height }
                : new int[] { 0, 0 };
    }
}
