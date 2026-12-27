package com.lxq.cloud.module.im.federation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ImFederationCardTest
{
    private static final Instant NOW = Instant.parse("2026-12-27T00:00:00Z");

    private static JsonNode card(String extra) throws Exception
    {
        return new ObjectMapper().readTree("""
                {"version":1,"expires_at":"2026-12-28T00:00:00Z",
                 "answerers":{"users":["7@site.test"],"site_admin":"site.test"}%s}""".formatted(extra));
    }

    private static String denied(JsonNode card, String actor, String domain, boolean admin, Instant now)
    {
        return assertThrows(ImFederationFailure.class,
                () -> ImFederationStore.checkCardAnswer(card, actor, domain, admin, now)).getMessage();
    }

    @Test
    void onlyNamedUsersAndTheOwningSiteAdminCanAnswer() throws Exception
    {
        assertDoesNotThrow(() -> ImFederationStore.checkCardAnswer(card(""), "7@site.test", "site.test", false, NOW));
        assertDoesNotThrow(() -> ImFederationStore.checkCardAnswer(card(""), "8@site.test", "site.test", true, NOW));
        assertEquals("这张卡片不归你处理", denied(card(""), "8@site.test", "site.test", false, NOW));
        assertEquals("这张卡片不归你处理", denied(card(""), "1@other.test", "other.test", true, NOW));
    }

    @Test
    void finishedExpiredAndUnknownCardsCannotBeAnswered() throws Exception
    {
        String message = "这张卡片已经处理过，或者过期了";
        assertEquals(message, denied(card(",\"result\":{\"status\":\"approved\"}"), "7@site.test", "site.test", false, NOW));
        assertEquals(message, denied(card(""), "7@site.test", "site.test", false, Instant.parse("2026-12-28T00:00:00Z")));
        assertEquals(message, denied(new ObjectMapper().readTree("{\"version\":2}"), "7@site.test", "site.test", true, NOW));
    }
}
