package com.lxq.cloud.module.im.federation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.im.group.entity.ImGroupMessage;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import javax.sql.DataSource;
import org.springframework.core.io.ClassPathResource;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ImFederationFacesTest
{
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void localTextIsQueuedAsMediaAndCanBeReadByTheAdapter() throws Exception
    {
        var store = spy(new ImFederationStore(mock(DataSource.class), json, null, null, null, null, null,
                null, null, null, null, null, null, true, "home.test"));
        var jdbc = mock(JdbcTemplate.class);
        ReflectionTestUtils.setField(store, "jdbc", jdbc);
        doReturn(new ImFederationStore.Room(1L, "room@home.test", "home.test", "owner", false))
                .when(store).findRoom(1L);
        var message = new ImGroupMessage();
        message.setId(42L);
        message.setGroupId(1L);
        message.setSenderId(7L);
        message.setMsgType(1);
        message.setContent("[表情·爱心]");
        TransactionSynchronizationManager.initSynchronization();
        try
        {
            assertTrue(store.appendMessage(message));
        }
        finally
        {
            TransactionSynchronizationManager.clearSynchronization();
        }
        var args = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).update(contains("INSERT INTO im_federation_outbox"), args.capture());
        assertEquals(ImFederationStore.MEDIA, args.getValue()[2]);
        var payload = json.readTree((String) args.getValue()[7]);
        assertEquals(":表情·爱心:", payload.path("caption").asText());
        assertEquals("[表情·爱心]", args.getValue()[8]);
        assertEquals("[表情·爱心]", message.getContent());
        var id = payload.path("items").get(0).path("media_id").asText().split("@")[0];
        var response = new ImFederationAdapterController(store, null).media(id);
        assertEquals("image/webp", response.getHeaders().getContentType().toString());
        assertTrue(response.getBody().contentLength() > 0);
    }

    @Test
    void allPackagedFacesResolveToAnimatedWebp() throws Exception
    {
        try (var input = new ClassPathResource("im-faces/catalog.json").getInputStream())
        {
            var catalog = json.readTree(input);
            assertEquals(120, catalog.size());
            for (var token : catalog.properties())
            {
                var payload = new LinkedHashMap<String, Object>();
                assertTrue(ImFederationFaces.attach(token.getKey(), payload, "home.test"));
                var item = json.valueToTree(payload).path("items").get(0);
                String address = item.path("media_id").asText();
                assertTrue(address.endsWith("@home.test"));
                String id = address.split("@")[0];
                assertTrue(id.matches("sticker-[a-f0-9-]{36}"));
                assertEquals(":" + item.path("alt").asText() + ":", payload.get("caption"));
                var download = ImFederationFaces.download(id);
                assertEquals("image/webp", download.mimeType());
                assertEquals(item.path("size").asLong(), download.resource().contentLength());
                try (var image = download.resource().getInputStream())
                {
                    String header = new String(image.readNBytes(64), StandardCharsets.ISO_8859_1);
                    assertTrue(header.startsWith("RIFF") && header.contains("WEBP") && header.contains("ANIM"), token.getKey());
                }
            }
        }
        assertNull(ImFederationFaces.download("emoji-../../other"));
        assertNull(ImFederationFaces.download("sticker-00000000-0000-0000-0000-000000000000"));
    }

    @Test
    void inlineTokensKeepReplyAddressAndUnknownText()
    {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("reply_to", "id@peer.test");
        assertFalse(ImFederationFaces.attach("字面 [表情·未知]", payload, "home.test"));
        assertTrue(ImFederationFaces.attach("早[表情·爱心]@42@home.test\n[日常·偷笑][表情·爱心][表情·未知]", payload, "home.test"));
        assertEquals("早:表情·爱心:@42@home.test\n:日常·偷笑::表情·爱心:[表情·未知]", payload.get("caption"));
        assertEquals("id@peer.test", payload.get("reply_to"));
        var items = json.valueToTree(payload).path("items");
        assertEquals(2, items.size());
        assertEquals("表情·爱心", items.get(0).path("alt").asText());
        for (var item : items)
        {
            String address = item.path("media_id").asText();
            assertTrue(address.endsWith("@home.test"));
            String id = address.split("@")[0];
            assertTrue(id.matches("emoji-[a-f0-9-]{36}"));
            assertNotNull(ImFederationFaces.download(id));
        }
    }
}
