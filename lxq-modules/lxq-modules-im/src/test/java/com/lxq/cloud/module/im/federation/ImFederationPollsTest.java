package com.lxq.cloud.module.im.federation;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static com.lxq.cloud.module.im.federation.ImFederationPolls.remoteChoices;
import static org.junit.jupiter.api.Assertions.assertEquals;

class ImFederationPollsTest
{
    @Test
    void addsOnlyTheNewVotersChoicesToExistingTotals()
    {
        assertEquals(Set.of("a", "b"), remoteChoices(Map.of(), Map.of("a", 1, "b", 1), 1, Set.of(), true));
        assertEquals(Set.of("a"), remoteChoices(Map.of("a", 2, "b", 1),
                Map.of("a", 3, "b", 1), 1, Set.of(), false));
    }

    @Test
    void changingBallotsKeepsUnchangedChoicesAndRemovesOldOnes()
    {
        assertEquals(Set.of("b", "c"), remoteChoices(Map.of("a", 2, "b", 1, "c", 0),
                Map.of("a", 1, "b", 1, "c", 1), 0, Set.of("a", "b"), true));
        assertEquals(Set.of("b"), remoteChoices(Map.of("a", 1, "b", 0),
                Map.of("a", 0, "b", 1), 0, Set.of("a"), false));
        assertEquals(Set.of("a"), remoteChoices(Map.of("a", 1), Map.of("a", 1), 0, Set.of("a"), false));
    }

    @Test
    void neverAssignsHistoricalOrInconsistentTotalsToOneSender()
    {
        assertEquals(Set.of(), remoteChoices(Map.of(), Map.of("a", 1, "b", 1), 2, Set.of(), true));
        assertEquals(Set.of(), remoteChoices(Map.of("a", 1, "b", 0), Map.of("a", 1, "b", 1), 0, Set.of(), true));
        assertEquals(Set.of(), remoteChoices(Map.of(), Map.of("a", 1, "b", 1), 1, Set.of(), false));
        assertEquals(Set.of(), remoteChoices(Map.of("a", 1), Map.of("a", 3), 1, Set.of(), true));
        assertEquals(Set.of(), remoteChoices(Map.of("a", 1), Map.of("b", 1), 0, Set.of("a"), false));
    }
}
