package com.lxq.cloud.module.im.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.common.core.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 图片批量合并发送的 content 校验（微信式叠图，batch/i/n 三个可选字段）。
 */
class ImMessageContentValidatorTest
{
    private static final int IMAGE = ImMessageContentValidator.IMAGE_MESSAGE_TYPE;
    private final ImMessageContentValidator validator = new ImMessageContentValidator(new ObjectMapper());

    private static String image(String extra)
    {
        return "{\"url\":\"/file/statics/2026/11/a b.png\"" + extra + "}";
    }

    @Test
    void legacyImageContentStillAccepted()
    {
        assertDoesNotThrow(() -> validator.validateMessageType(IMAGE, image("")));
    }

    @Test
    void batchTaggedImageAccepted()
    {
        assertDoesNotThrow(() -> validator.validateMessageType(IMAGE,
                image(",\"batch\":\"m3k9x2-ab12cd\",\"i\":0,\"n\":9")));
        assertDoesNotThrow(() -> validator.validateMessageType(IMAGE,
                image(",\"batch\":\"m3k9x2-ab12cd\",\"i\":1,\"n\":2")));
    }

    @Test
    void batchOutOfRangeRejected()
    {
        // 总数超 9、单张当批次、序号越界
        assertThrows(ServiceException.class, () -> validator.validateMessageType(IMAGE,
                image(",\"batch\":\"m3k9x2-ab12cd\",\"i\":0,\"n\":10")));
        assertThrows(ServiceException.class, () -> validator.validateMessageType(IMAGE,
                image(",\"batch\":\"m3k9x2-ab12cd\",\"i\":0,\"n\":1")));
        assertThrows(ServiceException.class, () -> validator.validateMessageType(IMAGE,
                image(",\"batch\":\"m3k9x2-ab12cd\",\"i\":3,\"n\":3")));
    }

    @Test
    void batchIdCharsetAndShapeRestricted()
    {
        // 批次 ID 过短/含引号等非法字符、字段缺项、顺序错乱一律不匹配
        assertThrows(ServiceException.class, () -> validator.validateMessageType(IMAGE,
                image(",\"batch\":\"ab\",\"i\":0,\"n\":3")));
        assertThrows(ServiceException.class, () -> validator.validateMessageType(IMAGE,
                image(",\"batch\":\"m3k9x2 ab12cd\",\"i\":0,\"n\":3")));
        assertThrows(ServiceException.class, () -> validator.validateMessageType(IMAGE,
                image(",\"batch\":\"m3k9x2-ab12cd\",\"n\":3")));
    }

    @Test
    void batchAllowedOnImagesAndVideosButNotVoice()
    {
        String tagged = "{\"url\":\"/file/statics/a.webm\",\"duration\":3,\"batch\":\"m3k9x2-ab12cd\",\"i\":0,\"n\":3}";
        assertThrows(ServiceException.class,
                () -> validator.validateMessageType(ImMessageContentValidator.VOICE_MESSAGE_TYPE, tagged));
        int video = ImMessageContentValidator.VIDEO_MESSAGE_TYPE;
        assertDoesNotThrow(() -> validator.validateMessageType(video, tagged));
        assertDoesNotThrow(() -> validator.validateMessageType(video, tagged.replace(",\"duration\":3", "")));
        assertThrows(ServiceException.class, () -> validator.validateMessageType(video, tagged.replace("\"i\":0", "\"i\":3")));
        assertThrows(ServiceException.class, () -> validator.validateMessageType(video, tagged.replace("m3k9x2-ab12cd", "abc/123")));
    }

    @Test
    void imageStillRejectsDuration()
    {
        assertThrows(ServiceException.class, () -> validator.validateMessageType(IMAGE, image(",\"duration\":3")));
    }

    @Test
    void acceptsAnOrderedNativeImageGalleryWithCaption()
    {
        String first = image("");
        String next = "{\"url\":\"/file/statics/2026/11/第二张.png\"}";
        assertDoesNotThrow(() -> validator.validateMessageType(IMAGE,
                image(",\"images\":[" + first + "," + next + "],\"caption\":\"多图配文\"")));
    }

    @Test
    void groupGalleryCanCarryNineLongFileNamesWithoutIncreasingTheTextLimit()
    {
        String url = "/file/statics/2026/12/" + "界".repeat(150) + ".png";
        String image = "{\"url\":\"" + url + "\"}";
        String caption = "🤡".repeat(300);
        String gallery = "{\"url\":\"" + url + "\",\"images\":[" + (image + ",").repeat(8) + image
                + "],\"caption\":\"" + caption + "\"}";
        assertDoesNotThrow(() -> validator.normalizeGroupContent(gallery, IMAGE));
        assertThrows(ServiceException.class, () -> validator.normalizeGroupContent(gallery, 1));
        assertThrows(ServiceException.class, () -> validator.normalizeContent(gallery));
    }

    @Test
    void rejectsImageGalleryWithNonlocalSourcesOrAmbiguousStructure()
    {
        String first = image("");
        String next = "{\"url\":\"/file/statics/next.png\"}";
        assertThrows(ServiceException.class, () -> validator.validateMessageType(IMAGE,
                image(",\"images\":[" + next + "," + first + "]")));
        assertThrows(ServiceException.class, () -> validator.validateMessageType(IMAGE,
                image(",\"images\":[" + first + ",{\"url\":\"/file/statics/../next.png\"}]")));
        assertThrows(ServiceException.class, () -> validator.validateMessageType(IMAGE,
                image(",\"images\":[" + first + ",{\"url\":\"https://peer.example/next.png\"}]")));
        assertThrows(ServiceException.class, () -> validator.validateMessageType(IMAGE,
                image(",\"images\":[" + first + "," + next + "],\"caption\":\"a\",\"caption\":\"b\"")));
        assertThrows(ServiceException.class, () -> validator.validateMessageType(IMAGE,
                image(",\"images\":[" + (first + ",").repeat(9) + first + "]")));
    }

    @Test
    void attachmentMessageAcceptsOnlyAnUploadedAttachmentId()
    {
        String id = "16a831f8-5599-4be6-99f9-f0549682cb75";
        assertDoesNotThrow(() -> validator.validateMessageType(9, "{\"attachmentId\":\"" + id + "\"}"));
        assertThrows(ServiceException.class, () -> validator.validateMessageType(9, "{\"attachmentId\":\"" + id
                + "\",\"url\":\"/file/statics/notes.pdf\"}"));
        assertThrows(ServiceException.class, () -> validator.validateMessageType(9, "{\"attachmentId\":\"../notes.pdf\"}"));
        assertThrows(ServiceException.class, () -> validator.validateMessageType(9, "{\"attachmentId\":\"" + id + "\"}{}"));
    }
}
