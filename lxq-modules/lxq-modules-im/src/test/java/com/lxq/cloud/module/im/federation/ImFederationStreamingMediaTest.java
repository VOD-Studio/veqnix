package com.lxq.cloud.module.im.federation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class ImFederationStreamingMediaTest
{
    @TempDir Path files;

    @Test
    void defersVideoDownloadAndForwardsOnlyAuthenticatedBoundedProxyRanges() throws IOException
    {
        byte[] sample = isoBox("isom");
        String id = "movie@sender.example";
        String path = "/local/v1/media/" + id;
        AtomicInteger requests = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(path, exchange -> {
            requests.incrementAndGet();
            if (!"Bearer test-key".equals(exchange.getRequestHeaders().getFirst("Authorization")))
            {
                exchange.sendResponseHeaders(403, -1);
            }
            else
            {
                exchange.getResponseHeaders().set("Content-Type", "video/mp4");
                if ("HEAD".equals(exchange.getRequestMethod()))
                {
                    exchange.getResponseHeaders().set("Content-Length", Integer.toString(sample.length));
                    exchange.sendResponseHeaders(200, -1);
                }
                else if (exchange.getRequestHeaders().getFirst("Range") == null)
                {
                    exchange.sendResponseHeaders(200, sample.length);
                    try (var body = exchange.getResponseBody()) { body.write(sample); }
                }
                else if ("bytes=4-7".equals(exchange.getRequestHeaders().getFirst("Range")))
                {
                    exchange.getResponseHeaders().set("Content-Range", "bytes 4-7/" + sample.length);
                    exchange.sendResponseHeaders(206, 4);
                    try (var body = exchange.getResponseBody())
                    {
                        body.write(Arrays.copyOfRange(sample, 4, 8));
                    }
                }
                else
                {
                    exchange.sendResponseHeaders(416, -1);
                }
            }
            exchange.close();
        });
        server.start();
        try
        {
            var media = new ImFederationMedia(files.toString(), "http://127.0.0.1:" + server.getAddress().getPort(), "test-key",
                    event -> { throw new AssertionError("视频不应生成图片事件"); });
            var attachment = new ObjectMapper().createObjectNode();
            attachment.put("media_id", id);
            attachment.put("mime_type", "video/mp4");
            // URL 的主机不会被访问。仅取经过校验的媒体路径和签名，在配置的本机边车请求。
            attachment.put("url", "https://other.invalid" + path + "?exp=1&sig=abcdefghijklmnopqrst");
            var imported = media.importMedia(attachment, Duration.ofSeconds(3));
            assertNotNull(imported);
            assertEquals("video/mp4", imported.mimeType());
            assertEquals(0, requests.get());
            String token = imported.url().substring(ImFederationMedia.VIDEO_PREFIX.length());
            var controller = new ImFederationVideoController(media);
            var head = new MockHttpServletResponse();
            controller.video(token, new MockHttpServletRequest("HEAD", imported.url()), head);
            assertEquals(200, head.getStatus());
            assertEquals(sample.length, head.getContentLength());
            assertArrayEquals(new byte[0], head.getContentAsByteArray());

            var range = new MockHttpServletRequest("GET", imported.url());
            range.addHeader("Range", "bytes=4-7");
            var part = new MockHttpServletResponse();
            controller.video(token, range, part);
            assertEquals(206, part.getStatus());
            assertEquals("bytes 4-7/" + sample.length, part.getHeader("Content-Range"));
            assertArrayEquals(Arrays.copyOfRange(sample, 4, 8), part.getContentAsByteArray());

            var unsatisfied = new MockHttpServletRequest("GET", imported.url());
            unsatisfied.addHeader("Range", "bytes=900-");
            var unsatisfiedResponse = new MockHttpServletResponse();
            controller.video(token, unsatisfied, unsatisfiedResponse);
            assertEquals(416, unsatisfiedResponse.getStatus());
            assertNull(unsatisfiedResponse.getHeader("Content-Range"));

            var wrong = new MockHttpServletResponse();
            controller.video((token.charAt(0) == 'a' ? "b" : "a") + token.substring(1), range, wrong);
            assertEquals(404, wrong.getStatus());
            assertEquals(3, requests.get());
            var reader = new com.lxq.cloud.module.im.attachment.ImGroupBotAttachmentReader(
                    null, new ObjectMapper(), files.toString(), new ImBotFederatedVideoReader(media));
            var message = new com.lxq.cloud.module.im.group.vo.ImGroupMessageVO();
            message.setMsgType(6);
            message.setContent(new ObjectMapper().writeValueAsString(java.util.Map.of("url", imported.url())));
            assertNull(reader.clip(message));
            message.setFederationStatus("confirmed");
            assertArrayEquals(sample, reader.clip(message).bytes());
            assertNull(new ImBotFederatedVideoReader(media).read(imported.url() + "invalid"));
            assertEquals(4, requests.get());
            attachment.put("url", path + "?exp=1&sig=invalid");
            assertNull(media.importMedia(attachment, Duration.ofSeconds(3)));
        }
        finally
        {
            server.stop(0);
        }
    }

    @Test
    void detectsAllowedVideoContainers()
            throws IOException
    {
        var media = new ImFederationMedia(files.toString(), "", "", event -> {});
        Files.write(files.resolve("video.mov"), isoBox("qt  "));
        Files.write(files.resolve("video.mp4"), isoBox("avc1"));
        Files.write(files.resolve("video.webm"), new byte[] {
                0x1a, 0x45, (byte) 0xdf, (byte) 0xa3, (byte) 0x87, 0x42, (byte) 0x82,
                (byte) 0x84, 'w', 'e', 'b', 'm'
        });
        assertEquals("video/quicktime", media.inspectMedia("/file/statics/video.mov").mimeType());
        assertEquals("video/mp4", media.inspectMedia("/file/statics/video.mp4").mimeType());
        assertEquals("video/webm", media.inspectMedia("/file/statics/video.webm").mimeType());
        assertNull(media.inspect("/file/statics/video.webm"));
        Files.writeString(files.resolve("fake.mp4"), "<html>不是视频</html>");
        assertNull(media.inspectMedia("/file/statics/fake.mp4"));
    }

    private static byte[] isoBox(String brand)
    {
        return ByteBuffer.allocate(16).putInt(16).put("ftyp".getBytes(StandardCharsets.ISO_8859_1))
                .put(brand.getBytes(StandardCharsets.ISO_8859_1)).putInt(0).array();
    }
}
