package com.lxq.cloud.module.im.group.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.im.attachment.ImGroupBotAttachmentReader;
import com.lxq.cloud.module.im.group.vo.ImGroupMessageVO;
import com.lxq.cloud.module.im.service.ImMediaQuote;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class ImGroupBotScopeTest
{
    @Test void onlySharedConfirmedMediaAfterAllMembersJoined()
    {
        var m = new ImGroupMessageVO();
        m.setMsgId(11L);
        m.setMsgType(2);
        assertTrue(ImGroupBotResponder.shareable(m,null));
        assertFalse(ImGroupBotResponder.shareable(m,10L));
        m.setFederationStatus("pending");
        assertFalse(ImGroupBotResponder.shareable(m,10L));
        m.setFederationStatus("confirmed");
        assertTrue(ImGroupBotResponder.shareable(m,10L));
        assertFalse(ImGroupBotResponder.shareable(m,11L));
        m.setMsgType(9);
        assertTrue(ImGroupBotResponder.shareable(m,10L));
        m.setMsgType(10);
        assertTrue(ImGroupBotResponder.shareable(m,10L));
        m.setFederationStatus("local");
        assertFalse(ImGroupBotResponder.shareable(m,10L));
        m.setMsgType(9);
        assertFalse(ImGroupBotResponder.shareable(m,10L));
        m.setFederationStatus("confirmed");
        m.setMsgType(3);
        assertFalse(ImGroupBotResponder.shareable(m,10L));
        m.setMsgType(6);
        assertTrue(ImGroupBotResponder.shareable(m,10L));
    }

    @Test void scopedImageReaderUsesOnlyChosenMessage(@TempDir Path root) throws Exception
    {
        var m = new ImGroupMessageVO();
        m.setMsgId(12L);
        m.setMsgType(2);
        m.setContent("{\"url\":\"/file/statics/测试.jpg\"}");
        byte[] jpg = {(byte)255,(byte)216,(byte)255,0,0,0,0,0,0,0};
        Files.write(root.resolve("测试.jpg"),jpg);
        var reader = new ImGroupBotAttachmentReader(null,new ObjectMapper(),root.toString(),null);
        assertArrayEquals(jpg,reader.read(1L,m).images().get(0).bytes());
        m.setContent("{\"url\":\"/file/statics/../测试.jpg\"}");
        assertTrue(reader.read(1L,m).images().isEmpty());
        m.setContent("{\"url\":\"https://example.org/a.jpg\"}");
        assertFalse(reader.read(1L,m).notice().isBlank());
    }

    @Test void quotedMediaUsesOnlyVisibleOriginalItem(@TempDir Path root) throws Exception
    {
        var m = new ImGroupMessageVO();
        m.setMsgId(12L);
        m.setMsgType(2);
        var reader = new ImGroupBotAttachmentReader(null, new ObjectMapper(), root.toString(), null);
        Files.write(root.resolve("a.jpg"), new byte[] {(byte)255,(byte)216,(byte)255,0,0,0,0,0,0,0});
        byte[] second = {(byte)255,(byte)216,(byte)255,1,0,0,0,0,0,0};
        Files.write(root.resolve("b.jpg"), second);
        m.setContent("""
                {"url":"/file/statics/a.jpg","images":[{"url":"/file/statics/a.jpg"},{"url":"/file/statics/b.jpg"}]}
                """);
        var selected = reader.quotedItem(m, ImMediaQuote.parse("[图片 第 2 张]"));
        var images = reader.read(1L, selected).images();
        assertEquals(1, images.size());
        assertArrayEquals(second, images.get(0).bytes());
        assertNull(reader.quotedItem(m, ImMediaQuote.parse("[图片 第 3 张]")));
        m.setContent("""
                {"items":[{"url":"/file/statics/a.jpg"},{"emoji":true},{"url":"/file/statics/b.mp4","mimeType":"video/mp4"}]}
                """);
        var clip = reader.quotedItem(m, ImMediaQuote.parse("[视频 第 2 项]"));
        assertEquals(6, clip.getMsgType());
        assertEquals(12L, clip.getMsgId());
        assertNull(reader.quotedItem(m, ImMediaQuote.parse("[图片 第 2 项]")));
        assertEquals(2, m.getMsgType());
    }

    @Test void permissionsAreExplicitAndFailClosed()
    {
        assertFalse(ImGroupBotResponder.allowed("update_group_announcement",3,false));
        assertTrue(ImGroupBotResponder.allowed("manage_group_pin",2,false));
        assertTrue(ImGroupBotResponder.allowed("manage_group_pin",1,true));
        assertFalse(ImGroupBotResponder.allowed("manage_group_pin",3,true));
        assertTrue(ImGroupBotResponder.allowed("update_group_announcement",2,true));
        assertFalse(ImGroupBotResponder.allowed("update_group_announcement",3,true));
        assertFalse(ImGroupBotResponder.allowed("other",1,false));
        assertTrue(ImGroupBotResponder.allowed("create_group_vote",3,true));
        assertTrue(ImGroupBotResponder.allowed("create_group_task",3,true));
        assertTrue(GroupBotActivity.validTime("21:00"));
        assertTrue(GroupBotActivity.validTime(""));
        assertFalse(GroupBotActivity.validTime("24:00"));
    }
}
