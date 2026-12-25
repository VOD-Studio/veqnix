package com.lxq.cloud.module.im.federation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Kizuna 没有语音事件，语音按单个音频媒体项传输。 */
class ImFederationVoiceTest
{
    @TempDir Path files;

    @Test
    void identifiesAudioByContentAndOnlyTrustsTheDeclaredTypeForSharedContainers() throws IOException
    {
        var media = new ImFederationMedia(files.toString(), "", "", event -> {});
        byte[] webm = {0x1a, 0x45, (byte) 0xdf, (byte) 0xa3, (byte) 0x87, 0x42, (byte) 0x82,
                (byte) 0x84, 'w', 'e', 'b', 'm'};
        Files.write(files.resolve("voice.webm"), webm);
        Files.write(files.resolve("clip.webm"), webm);
        Files.write(files.resolve("voice.mp4"), isoBox("isom"));
        Files.write(files.resolve("song.m4a"), isoBox("M4A "));
        Files.write(files.resolve("voice.wav"), wav(16));
        Files.write(files.resolve("voice.mp3"), new byte[] {'I', 'D', '3', 4, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0});
        Files.write(files.resolve("frame.mp3"), new byte[] {(byte) 0xFF, (byte) 0xFB, (byte) 0x90, 0x00, 0, 0, 0, 0, 0, 0, 0, 0});
        Files.write(files.resolve("voice.ogg"), "OggS\u0000\u0002\u0000\u0000\u0000\u0000\u0000\u0000\u0000".getBytes(StandardCharsets.ISO_8859_1));
        Files.write(files.resolve("voice.aac"), new byte[] {(byte) 0xFF, (byte) 0xF1, 0x50, (byte) 0x80, 0, 0, 0, 0, 0, 0, 0, 0});

        // 格式自身能说明是音频的，不依赖对端声明。
        assertEquals("audio/wav", media.inspectMedia("/file/statics/voice.wav").mimeType());
        assertEquals("audio/mpeg", media.inspectMedia("/file/statics/voice.mp3").mimeType());
        assertEquals("audio/mpeg", media.inspectMedia("/file/statics/frame.mp3").mimeType());
        assertEquals("audio/ogg", media.inspectMedia("/file/statics/voice.ogg").mimeType());
        assertEquals("audio/mp4", media.inspectMedia("/file/statics/song.m4a").mimeType());
        assertNull(media.inspectMedia("/file/statics/voice.aac"), "ADTS 不在对端接受的语音类型内");

        // webm 与 mp4 同时用于音视频，未声明时沿用视频，声明为语音后才算音频。
        assertEquals("video/webm", media.inspectMedia("/file/statics/voice.webm").mimeType());
        assertEquals("video/mp4", media.inspectMedia("/file/statics/voice.mp4").mimeType());
        assertEquals("audio/webm", media.inspectAudio("/file/statics/voice.webm").mimeType());
        assertEquals("audio/mp4", media.inspectAudio("/file/statics/voice.mp4").mimeType());
        assertEquals("audio/wav", media.inspectAudio("/file/statics/voice.wav").mimeType());
        assertEquals("wav", media.inspectAudio("/file/statics/voice.wav").extension());
        assertEquals("audio/wav", media.readAudio("/file/statics/voice.wav").mimeType());
        assertEquals("video/webm", media.read("/file/statics/voice.webm").mimeType());

        // 头像、表情回应和贴纸仍然只认位图。
        assertNull(media.inspect("/file/statics/voice.wav"));
        assertNull(media.inspect("/file/statics/song.m4a"));

        // 扩展名与内容不符，或本来就不是语音扩展名时不出站。
        assertNull(media.inspectAudio("/file/statics/voice.aac"));
        assertNull(media.inspectAudio("/file/statics/missing.wav"));
        Files.write(files.resolve("fake.wav"), new byte[] {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 0, 0, 0, 0});
        assertNull(media.inspectAudio("/file/statics/fake.wav"));
        assertNull(media.inspectAudio("/file/statics/outside/../../etc/voice.wav"));
        Files.write(files.resolve("big.wav"), wav(ImFederationMedia.MAX_AUDIO_BYTES));
        assertNull(media.inspectAudio("/file/statics/big.wav"), "语音超过 10 MB 不出站");
    }

    /** 地址由 Kizuna 0.1.4 的 SignURLWithOptions 生成，边车按收到的原文校验签名。 */
    @Test
    void forwardsTheSignedMetadataOfTheSidecarUnchanged() throws IOException
    {
        String voice = "exp=1797086400&sig=0838cf14b761969e13eaa6958432457ab128b4c730e01ff0e3bf1cefdffce5fd"
                + "&sha256=9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08&kind=voice"
                + "&name=%E3%80%8A%E9%9B%A8%E7%88%B1%E3%80%8B%EF%BC%88%E5%A4%A7%E8%82%A5%E9%B1%BC%E7%BF%BB%E5%94%B1%E7%89%88%EF%BC%89+%2B1.mp3";
        String image = "exp=1797086400&sig=b8663112e05ee9969ae8639c9acf294d664ba4ff8255555a15212a35a9a375bb&kind=image";
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 0, 0, 0, 0};
        byte[] sample = wav(64);
        String id = "media-1@violet.example";
        String path = "/local/v1/media/" + id;
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(path, exchange -> {
            String query = exchange.getRequestURI().getRawQuery();
            byte[] body = voice.equals(query) ? sample : image.equals(query) ? png : new byte[0];
            exchange.sendResponseHeaders(body.length > 0 ? 200 : 403, body.length > 0 ? body.length : -1);
            if (body.length > 0) exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try
        {
            var media = new ImFederationMedia(files.toString(), "http://127.0.0.1:" + server.getAddress().getPort(), "test-key", event -> {});
            var mapper = new ObjectMapper();
            var song = media.importMedia(item(mapper, id, "audio/wav").put("url", "http://kizuna:8449" + path + "?" + voice), Duration.ofSeconds(3));
            assertNotNull(song);
            assertTrue(song.url().startsWith("/file/statics/kizuna/"), song.url());
            var picture = media.importMedia(item(mapper, id, "image/png").put("url", "http://kizuna:8449" + path + "?" + image), Duration.ofSeconds(3));
            assertNotNull(picture);
            assertEquals("image/png", picture.mimeType());
        }
        finally
        {
            server.stop(0);
        }
    }

    @Test
    void importsVoiceFromTheSignedProxyOnlyWhenTheDeclaredTypeMatches() throws IOException
    {
        byte[] sample = wav(64);
        String id = "voice@sender.example";
        String path = "/local/v1/media/" + id;
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(path, exchange -> {
            // 签名地址不带 Authorization，只认边车签发的查询串。
            if (!"exp=1&sig=abcdefghijklmnopqrst".equals(exchange.getRequestURI().getRawQuery()))
            {
                exchange.sendResponseHeaders(403, -1);
            }
            else
            {
                exchange.getResponseHeaders().set("Content-Type", "audio/wav");
                exchange.sendResponseHeaders(200, sample.length);
                try (var body = exchange.getResponseBody()) { body.write(sample); }
            }
            exchange.close();
        });
        server.start();
        try
        {
            List<Object> events = new ArrayList<>();
            var media = new ImFederationMedia(files.toString(), "http://127.0.0.1:" + server.getAddress().getPort(), "test-key",
                    events::add);
            var mapper = new ObjectMapper();
            ObjectNode item = item(mapper, id, "audio/wav");

            // URL 的主机不会被访问。仅取经过校验的媒体路径和签名，在配置的本机边车请求。
            var imported = media.importMedia(item, Duration.ofSeconds(3));
            assertNotNull(imported);
            assertTrue(imported.audio());
            assertEquals("audio/wav", imported.mimeType());
            assertEquals(0, imported.width());
            assertTrue(imported.url().startsWith("/file/statics/kizuna/"), imported.url());
            assertTrue(imported.url().endsWith(".wav"), imported.url());
            Path stored = files.resolve("kizuna").resolve(imported.url().substring("/file/statics/kizuna/".length()));
            assertArrayEquals(sample, Files.readAllBytes(stored));
            assertEquals("/file/statics/kizuna/" + stored.getFileName(), media.importAudio(item, Duration.ofSeconds(3)).url());
            assertTrue(events.isEmpty(), "语音不进入图片索引");

            // 声明的类型与内容不符时拒绝，音频也不能冒充图片。
            assertNull(media.importAudio(item(mapper, id, "audio/mpeg"), Duration.ofSeconds(3)));
            assertNull(media.importAudio(item(mapper, id, "audio/webm"), Duration.ofSeconds(3)));
            assertNull(media.importAudio(item(mapper, id, "video/mp4"), Duration.ofSeconds(3)));
            assertNull(media.importImage(item(mapper, id, "audio/wav"), Duration.ofSeconds(3)));
            assertNull(media.importAudio(item(mapper, id, "audio/x-wav"), Duration.ofSeconds(3)), "不在语音类型内的声明不导入");

            // 保存后的语音可供转写与群机器人读取。
            var reader = new com.lxq.cloud.module.im.attachment.ImGroupBotAttachmentReader(
                    null, mapper, files.toString(), new ImBotFederatedMediaReader(media));
            var message = new com.lxq.cloud.module.im.group.vo.ImGroupMessageVO();
            message.setMsgType(3);
            message.setContent(mapper.writeValueAsString(Map.of("url", imported.url())));
            var clip = reader.clip(message);
            assertNotNull(clip);
            assertEquals("audio/wav", clip.mimeType());
            assertArrayEquals(sample, clip.bytes());
        }
        finally
        {
            server.stop(0);
        }
    }

    @Test
    void keepsSlowOrTemporarilyUnavailableAudioPlayableThroughASignedLink() throws Exception
    {
        byte[] sample = wav(200_000);
        String id = "song@sender.example";
        var ready = new CountDownLatch(1);
        var status = new AtomicInteger(200);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext("/local/v1/media/" + id, exchange -> {
            if (status.get() != 200) exchange.sendResponseHeaders(status.get(), -1);
            else
            {
                exchange.getResponseHeaders().set("Content-Type", "audio/wav");
                exchange.sendResponseHeaders(200, sample.length);
                try (var body = exchange.getResponseBody())
                {
                    body.write(sample, 0, 1000);
                    body.flush();
                    ready.await();
                    body.write(sample, 1000, sample.length - 1000);
                }
                catch (InterruptedException exception) { Thread.currentThread().interrupt(); }
            }
            exchange.close();
        });
        server.start();
        try
        {
            var media = new ImFederationMedia(files.toString(), "http://127.0.0.1:" + server.getAddress().getPort(), "test-key",
                    event -> {});
            var mapper = new ObjectMapper();
            ObjectNode item = item(mapper, id, "audio/wav");
            item.put("size", sample.length);

            // 限时内没取完：保留为语音，不落盘。
            var slow = media.importAudio(item, Duration.ofMillis(300));
            assertNotNull(slow);
            assertTrue(slow.audio());
            assertTrue(slow.url().startsWith(ImFederationMedia.AUDIO_PREFIX), slow.url());
            try (var stored = Files.list(files.resolve("kizuna"))) { assertEquals(0, stored.count()); }

            // 边车取不到远端时同样留到播放时再取，明确不存在的才放弃。
            status.set(502);
            assertEquals(slow, media.importAudio(item, Duration.ofSeconds(3)));
            status.set(404);
            assertNull(media.importAudio(item, Duration.ofSeconds(3)));
            item.put("size", ImFederationMedia.MAX_AUDIO_BYTES + 1);
            status.set(502);
            assertNull(media.importAudio(item, Duration.ofSeconds(3)));

            status.set(200);
            ready.countDown();
            var response = new MockHttpServletResponse();
            new ImFederationPlaybackController(media).play(slow.url().substring(ImFederationMedia.AUDIO_PREFIX.length()),
                    new MockHttpServletRequest("GET", slow.url()), response);
            assertEquals(200, response.getStatus());
            assertEquals("audio/wav", response.getContentType());
            assertArrayEquals(sample, response.getContentAsByteArray());

            // 转写与群机器人也能读取。
            var reader = new com.lxq.cloud.module.im.attachment.ImGroupBotAttachmentReader(
                    null, mapper, files.toString(), new ImBotFederatedMediaReader(media));
            var message = new com.lxq.cloud.module.im.group.vo.ImGroupMessageVO();
            message.setMsgType(3);
            message.setFederationStatus("confirmed");
            message.setContent(mapper.writeValueAsString(Map.of("url", slow.url())));
            var clip = reader.clip(message);
            assertNotNull(clip);
            assertEquals("media.wav", clip.name());
            assertArrayEquals(sample, clip.bytes());
        }
        finally
        {
            server.stop(0);
        }
    }

    @Test
    void buildsVoiceContentAndWirePayload() throws Exception
    {
        var mapper = new ObjectMapper();
        var payload = mapper.createObjectNode();
        payload.put("caption", "  各位衣食父母大家好 ");
        payload.put("lxq_voice_duration", 12);
        var content = mapper.readTree(ImFederationStore.buildImportedVoiceContent(mapper, "/file/statics/kizuna/a.wav", payload));
        assertEquals("/file/statics/kizuna/a.wav", content.path("url").asText());
        assertEquals(12, content.path("duration").asInt());
        assertEquals("各位衣食父母大家好", content.path("caption").asText());
        assertEquals(3, content.size());

        // Violet 的语音没有时长扩展字段，留空后由客户端从音频元数据读取。
        content = mapper.readTree(ImFederationStore.buildImportedVoiceContent(mapper, "/file/statics/kizuna/b.wav",
                mapper.readTree("{\"items\":[{\"mime_type\":\"audio/wav\"}],\"caption\":\"[语音]\"}")));
        assertEquals("/file/statics/kizuna/b.wav", content.path("url").asText());
        assertFalse(content.has("duration"));
        assertEquals("[语音]", content.path("caption").asText());

        content = mapper.readTree(ImFederationStore.buildImportedVoiceContent(mapper, "/file/statics/kizuna/c.wav",
                mapper.readTree("{\"lxq_voice_duration\":\"12\"}")));
        assertEquals(1, content.size());
        content = mapper.readTree(ImFederationStore.buildImportedVoiceContent(mapper, "/file/statics/kizuna/c.wav",
                mapper.readTree("{\"lxq_voice_duration\":121}")));
        assertEquals(1, content.size());
        content = mapper.readTree(ImFederationStore.buildImportedVoiceContent(mapper, "/file/statics/kizuna/c.wav",
                mapper.readTree("{\"caption\":\"" + "长".repeat(2001) + "\"}")));
        assertEquals(2000, content.path("caption").asText().length());

        // 出站只有一个音频媒体项，时长走扩展字段；超出本站语音时长范围的值不发送。
        JsonNode wire = mapper.valueToTree(ImFederationStore.voicePayload("lxq-voice-1",
                new ImFederationMedia.Image("audio/webm", "webm", 1234), 7));
        assertEquals(2, wire.size());
        assertEquals(1, wire.path("items").size());
        assertEquals("lxq-voice-1", wire.path("items").path(0).path("media_id").asText());
        assertEquals("audio/webm", wire.path("items").path(0).path("mime_type").asText());
        assertEquals(1234, wire.path("items").path(0).path("size").asLong());
        assertEquals(7, wire.path("lxq_voice_duration").asInt());
        wire = mapper.valueToTree(ImFederationStore.voicePayload("lxq-voice-1",
                new ImFederationMedia.Image("audio/webm", "webm", 1234), 121));
        assertEquals(1, wire.size());
        assertFalse(wire.has("lxq_voice_duration"));

        assertTrue(ImFederationMedia.isAudioMime("audio/wav"));
        assertTrue(ImFederationMedia.isAudioMime(" Audio/MP4 "));
        assertFalse(ImFederationMedia.isAudioMime("audio/aac"));
        assertFalse(ImFederationMedia.isAudioMime("video/webm"));
        assertFalse(ImFederationMedia.isAudioMime(null));
    }

    private static ObjectNode item(ObjectMapper mapper, String id, String mime)
    {
        ObjectNode item = mapper.createObjectNode();
        item.put("media_id", id);
        item.put("mime_type", mime);
        item.put("size", 64);
        item.put("url", "https://other.invalid/local/v1/media/" + id + "?exp=1&sig=abcdefghijklmnopqrst");
        return item;
    }

    private static byte[] wav(int dataBytes)
    {
        ByteBuffer buffer = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN);
        buffer.put("RIFF".getBytes(StandardCharsets.ISO_8859_1)).putInt(36 + dataBytes)
                .put("WAVEfmt ".getBytes(StandardCharsets.ISO_8859_1)).putInt(16)
                .putShort((short) 1).putShort((short) 1).putInt(8000).putInt(16000).putShort((short) 2).putShort((short) 16)
                .put("data".getBytes(StandardCharsets.ISO_8859_1)).putInt(dataBytes);
        return buffer.array();
    }

    private static byte[] isoBox(String brand)
    {
        return ByteBuffer.allocate(16).putInt(16).put("ftyp".getBytes(StandardCharsets.ISO_8859_1))
                .put(brand.getBytes(StandardCharsets.ISO_8859_1)).putInt(0).array();
    }
}
