package com.lxq.cloud.module.im.federation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.lxq.cloud.module.im.service.ImMessageContentValidator;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ImFederationMediaDimensionsTest
{
    @Test
    void onlyForwardsBoundedMediaQuoteLabels() throws Exception
    {
        JsonNode gallery = new ObjectMapper().readTree("""
                {"items":[{"mime_type":"image/png"},{"mime_type":"video/mp4"}]}
                """);
        assertEquals("[视频 第 2 项]", ImFederationStore.mediaQuoteLabel(gallery, "[视频 第 2 项]"));
        assertEquals("", ImFederationStore.mediaQuoteLabel(gallery, "[图片 第 3 张]"));
        assertEquals("", ImFederationStore.mediaQuoteLabel(gallery, "[图片 第 1 张] private text"));
        assertEquals("", ImFederationStore.mediaQuoteLabel(gallery.path("items").get(0), "[图片 第 1 张]"));
    }

    @Test
    void readsPngDimensions()
    {
        byte[] png = new byte[24];
        png[0] = (byte) 0x89;
        png[1] = 'P';
        png[2] = 'N';
        png[3] = 'G';
        png[4] = '\r';
        png[5] = '\n';
        png[6] = 0x1A;
        png[7] = '\n';
        ByteBuffer.wrap(png, 16, 8).order(ByteOrder.BIG_ENDIAN).putInt(24).putInt(24);

        assertArrayEquals(new int[] { 24, 24 }, ImFederationMedia.dimensions(png));
    }

    @Test
    void readsGifDimensions()
    {
        byte[] gif = new byte[10];
        System.arraycopy("GIF89a".getBytes(StandardCharsets.ISO_8859_1), 0, gif, 0, 6);
        ByteBuffer.wrap(gif, 6, 4).order(ByteOrder.LITTLE_ENDIAN).putShort((short) 32).putShort((short) 36);

        assertArrayEquals(new int[] { 32, 36 }, ImFederationMedia.dimensions(gif));
    }

    @Test
    void readsWebpVp8lAndVp8xAndVp8Dimensions()
    {
        byte[] vp8l = new byte[25];
        System.arraycopy("RIFF".getBytes(StandardCharsets.ISO_8859_1), 0, vp8l, 0, 4);
        System.arraycopy("WEBPVP8L".getBytes(StandardCharsets.ISO_8859_1), 0, vp8l, 8, 8);
        vp8l[20] = 0x2F;
        int packed = (24 - 1) | ((28 - 1) << 14);
        ByteBuffer.wrap(vp8l, 21, 4).order(ByteOrder.LITTLE_ENDIAN).putInt(packed);
        assertArrayEquals(new int[] { 24, 28 }, ImFederationMedia.dimensions(vp8l));

        byte[] vp8x = new byte[30];
        System.arraycopy("RIFF".getBytes(StandardCharsets.ISO_8859_1), 0, vp8x, 0, 4);
        System.arraycopy("WEBPVP8X".getBytes(StandardCharsets.ISO_8859_1), 0, vp8x, 8, 8);
        int wMinus1 = 48 - 1;
        int hMinus1 = 48 - 1;
        vp8x[24] = (byte) (wMinus1 & 0xFF);
        vp8x[25] = (byte) ((wMinus1 >> 8) & 0xFF);
        vp8x[26] = (byte) ((wMinus1 >> 16) & 0xFF);
        vp8x[27] = (byte) (hMinus1 & 0xFF);
        vp8x[28] = (byte) ((hMinus1 >> 8) & 0xFF);
        vp8x[29] = (byte) ((hMinus1 >> 16) & 0xFF);
        assertArrayEquals(new int[] { 48, 48 }, ImFederationMedia.dimensions(vp8x));

        byte[] vp8 = new byte[30];
        System.arraycopy("RIFF".getBytes(StandardCharsets.ISO_8859_1), 0, vp8, 0, 4);
        System.arraycopy("WEBPVP8 ".getBytes(StandardCharsets.ISO_8859_1), 0, vp8, 8, 8);
        vp8[23] = (byte) 0x9D;
        vp8[24] = 0x01;
        vp8[25] = 0x2A;
        ByteBuffer.wrap(vp8, 26, 4).order(ByteOrder.LITTLE_ENDIAN).putShort((short) 64).putShort((short) 64);
        assertArrayEquals(new int[] { 64, 64 }, ImFederationMedia.dimensions(vp8));
    }

    @Test
    void readsJpegDimensionsAndHandlesInvalidInput()
    {
        byte[] jpeg = new byte[] {
                (byte) 0xFF, (byte) 0xD8,
                (byte) 0xFF, (byte) 0xE0, 0x00, 0x04, 0x00, 0x00,
                (byte) 0xFF, (byte) 0xC0, 0x00, 0x0B, 0x08, 0x00, (byte) 0xF0, 0x01, 0x40, 0x01, 0x01, 0x11, 0x00,
                (byte) 0xFF, (byte) 0xD9
        };
        assertArrayEquals(new int[] { 320, 240 }, ImFederationMedia.dimensions(jpeg));
        assertArrayEquals(new int[] { 0, 0 }, ImFederationMedia.dimensions(new byte[] { 1, 2, 3 }));
    }

    @Test
    void classifiesVioletEmojiAndStickerMediaIdsAndKeepsAllImages() throws Exception
    {
        assertEquals("emoji", ImFederationStore.classifyFederatedMediaKind("emoji-11111111-1111-1111-1111-111111111111@peer.example"));
        assertEquals("sticker", ImFederationStore.classifyFederatedMediaKind("sticker-11111111-1111-1111-1111-111111111111@peer.example"));
        assertEquals("", ImFederationStore.classifyFederatedMediaKind("11111111-1111-1111-1111-111111111111@peer.example"));

        ObjectMapper mapper = new ObjectMapper();
        Map<String, Object> singleEmoji = new LinkedHashMap<>();
        singleEmoji.put("url", "/file/statics/kizuna/doge.png");
        singleEmoji.put("alt", "doge");
        singleEmoji.put("width", 256);
        singleEmoji.put("height", 256);
        singleEmoji.put("emoji", true);
        JsonNode single = mapper.readTree(ImFederationStore.buildImportedImagesContent(
                mapper, "kizuna.message.media", List.of(singleEmoji), "修多少了 :doge:"));
        assertTrue(single.path("emoji").asBoolean());
        assertFalse(single.path("sticker").asBoolean());
        assertEquals("修多少了 :doge:", single.path("caption").asText());

        List<Map<String, Object>> twelve = new ArrayList<>();
        for (int i = 0; i < 12; i++)
        {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("url", "/file/statics/kizuna/2026/12/12/01234567-89ab-cdef-0123-456789abcdef.png");
            entry.put("alt", "doge-" + i);
            entry.put("width", 256);
            entry.put("height", 256);
            entry.put("emoji", true);
            twelve.add(entry);
        }
        String twelveJson = ImFederationStore.buildImportedImagesContent(mapper, "kizuna.message.media", twelve, "");
        assertTrue(twelveJson.codePointCount(0, twelveJson.length()) <= ImMessageContentValidator.MAX_CONTENT_LENGTH);
        JsonNode twelveNode = mapper.readTree(twelveJson);
        assertTrue(twelveNode.path("emoji").asBoolean());
        assertEquals(12, twelveNode.path("images").size());

        // 联邦媒体结构有单独的条目和元数据上限，不受用户正文 2000 字限制。
        List<Map<String, Object>> huge = new ArrayList<>();
        for (int i = 0; i < 12; i++)
        {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("url", "/file/statics/kizuna/2026/12/12/01234567-89ab-cdef-0123-456789abcdef.png");
            entry.put("alt", "emoji-".repeat(12) + i);
            entry.put("width", 256);
            entry.put("height", 256);
            entry.put("emoji", true);
            huge.add(entry);
        }
        String longJson = ImFederationStore.buildImportedImagesContent(mapper, "kizuna.message.media", huge, "测".repeat(300));
        assertTrue(longJson.codePointCount(0, longJson.length()) > ImMessageContentValidator.MAX_CONTENT_LENGTH);
        assertEquals(12, mapper.readTree(longJson).path("images").size());
    }

    @Test
    void keepsNineMixedMediaAndInlineIdentityWhenEditingOnlyTheCaption() throws Exception
    {
        ObjectMapper mapper = new ObjectMapper();
        List<Map<String, Object>> entries = new ArrayList<>();
        String mediaId = "emoji-11111111-1111-1111-1111-111111111111@peer.example";
        entries.add(Map.of("url", "/file/statics/kizuna/emoji.png", "alt", "小丑", "emoji", true, "mediaId", mediaId));
        for (int i = 1; i <= 8; i++)
        {
            String path = "/file/statics/kizuna-video/" + "a".repeat(345) + i + "." + "b".repeat(43);
            entries.add(Map.of("url", path, "mimeType", "video/webm"));
        }
        String original = ImFederationStore.buildImportedVideoContent(mapper, entries, entries.get(1), "拼接 :小丑:");
        assertTrue(original.length() > ImMessageContentValidator.MAX_CONTENT_LENGTH);
        ObjectNode prior = (ObjectNode) mapper.readTree(original);
        ObjectNode edited = ImFederationStore.withEditedMediaCaption(prior, "改过的配文 :小丑:");
        assertEquals(9, edited.path("items").size());
        assertEquals(mediaId, edited.path("items").path(0).path("mediaId").asText());
        assertEquals(entries.get(1).get("url"), edited.path("url").asText());
        assertEquals(prior.path("items"), edited.path("items"));
        assertEquals("拼接 :小丑:", prior.path("caption").asText());
        assertEquals("改过的配文 :小丑:", edited.path("caption").asText());
    }
}
