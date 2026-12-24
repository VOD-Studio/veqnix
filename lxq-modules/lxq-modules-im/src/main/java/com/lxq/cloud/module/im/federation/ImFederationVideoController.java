package com.lxq.cloud.module.im.federation;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpResponse;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 受签名链接保护的远端视频播放入口，唯一回源是本站 Kizuna 边车。 */
@RestController
@ConditionalOnProperty(name = "lxq.im.federation.enabled", havingValue = "true")
class ImFederationVideoController
{
    private static final Pattern RANGE = Pattern.compile("bytes=(?:[0-9]{1,10}-[0-9]{0,10}|-[0-9]{1,10})");
    private static final Pattern CONTENT_RANGE = Pattern.compile("bytes ([0-9]{1,10})-([0-9]{1,10})/([0-9]{1,10})");
    private static final Pattern UNSATISFIED_RANGE = Pattern.compile("bytes \\*/[0-9]{1,10}");

    private final ImFederationMedia media;

    ImFederationVideoController(ImFederationMedia media)
    {
        this.media = media;
    }

    @RequestMapping(path = ImFederationMedia.VIDEO_PREFIX + "{token}", method = { RequestMethod.GET, RequestMethod.HEAD })
    void video(@PathVariable("token") String token, HttpServletRequest request, HttpServletResponse response)
            throws IOException
    {
        ImFederationMedia.VideoLink video = media.videoLink(token);
        if (video == null)
        {
            response.setStatus(HttpServletResponse.SC_NOT_FOUND);
            return;
        }
        response.setHeader(HttpHeaders.ACCEPT_RANGES, "bytes");
        String range = request.getHeader(HttpHeaders.RANGE);
        if (range != null && !RANGE.matcher(range).matches())
        {
            response.setStatus(HttpServletResponse.SC_REQUESTED_RANGE_NOT_SATISFIABLE);
            return;
        }
        boolean head = "HEAD".equals(request.getMethod());
        try
        {
            HttpResponse<InputStream> upstream = media.openVideo(video, head, range);
            try (InputStream stream = upstream.body())
            {
                writeVideoResponse(upstream, stream, video.mimeType(), head, response);
            }
        }
        catch (InterruptedException exception)
        {
            Thread.currentThread().interrupt();
            if (!response.isCommitted()) response.setStatus(HttpServletResponse.SC_BAD_GATEWAY);
        }
        catch (IOException | IllegalArgumentException exception)
        {
            if (response.isCommitted()) throw exception;
            response.setStatus(HttpServletResponse.SC_BAD_GATEWAY);
        }
    }

    private static void writeVideoResponse(HttpResponse<InputStream> upstream, InputStream stream, String mediaType,
                                           boolean head, HttpServletResponse response) throws IOException
    {
        int status = upstream.statusCode();
        String contentRange = upstream.headers().firstValue(HttpHeaders.CONTENT_RANGE).orElse("");
        if (status == HttpServletResponse.SC_REQUESTED_RANGE_NOT_SATISFIABLE)
        {
            if (UNSATISFIED_RANGE.matcher(contentRange).matches()) response.setHeader(HttpHeaders.CONTENT_RANGE, contentRange);
            response.setStatus(status);
            return;
        }
        long size = upstream.headers().firstValueAsLong(HttpHeaders.CONTENT_LENGTH).orElse(-1);
        String upstreamType = upstream.headers().firstValue(HttpHeaders.CONTENT_TYPE).orElse("");
        if (!upstreamType.equalsIgnoreCase(mediaType) || size > ImFederationMedia.MAX_VIDEO_BYTES
                || (status != HttpServletResponse.SC_OK && status != HttpServletResponse.SC_PARTIAL_CONTENT))
        {
            response.setStatus(status == HttpServletResponse.SC_NOT_FOUND ? status : HttpServletResponse.SC_BAD_GATEWAY);
            return;
        }
        if (status == HttpServletResponse.SC_PARTIAL_CONTENT)
        {
            size = partialLength(contentRange, size);
            if (size < 0)
            {
                response.setStatus(HttpServletResponse.SC_BAD_GATEWAY);
                return;
            }
            response.setHeader(HttpHeaders.CONTENT_RANGE, contentRange);
        }
        response.setStatus(status);
        response.setContentType(mediaType);
        response.setHeader(HttpHeaders.CACHE_CONTROL, "private, max-age=600");
        response.setHeader("X-Accel-Buffering", "no");
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader("Cross-Origin-Resource-Policy", "same-origin");
        if (size >= 0) response.setContentLengthLong(size);
        if (!head) transferVideo(stream, size, response);
    }

    private static long partialLength(String contentRange, long size)
    {
        Matcher match = CONTENT_RANGE.matcher(contentRange);
        if (!match.matches()) return -1;
        long start = Long.parseLong(match.group(1));
        long end = Long.parseLong(match.group(2));
        long total = Long.parseLong(match.group(3));
        long part = end - start + 1;
        return end >= start && end < total && total <= ImFederationMedia.MAX_VIDEO_BYTES
                && (size < 0 || size == part) ? part : -1;
    }

    private static void transferVideo(InputStream stream, long size, HttpServletResponse response) throws IOException
    {
        long remaining = size >= 0 ? size : ImFederationMedia.MAX_VIDEO_BYTES;
        byte[] buffer = new byte[32 * 1024];
        var output = response.getOutputStream();
        while (remaining > 0)
        {
            int length = stream.read(buffer, 0, (int) Math.min(buffer.length, remaining));
            if (length == -1)
            {
                if (size >= 0) throw new IOException("联邦视频流提前结束");
                return;
            }
            output.write(buffer, 0, length);
            remaining -= length;
        }
        if (size < 0 && stream.read() != -1) throw new IOException("联邦视频超过允许大小");
    }
}
