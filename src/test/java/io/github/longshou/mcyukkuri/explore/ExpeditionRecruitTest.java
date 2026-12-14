package io.github.longshou.mcyukkuri.explore;

import io.github.longshou.mcyukkuri.explore.ExpeditionRecruit.Sighting;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ExpeditionRecruitTest {
    private record Named(UUID id, String name) {}
    private static final Named NEAR = new Named(UUID.randomUUID(), "near");
    private static final Named FAR = new Named(UUID.randomUUID(), "far");
    private static final Named IN_CALL = new Named(UUID.randomUUID(), "in_call");

    @Test
    void noRecentSightingMeansNoTarget() {
        assertNull(ExpeditionRecruit.choose(List.of()));
        assertNull(ExpeditionRecruit.choose(List.of(
                new Sighting(NEAR.id(), 4, ExpeditionRecruit.RECENT + 1, false),
                new Sighting(FAR.id(), 1, -1, false))), "stale or future sightings are not remembered");
    }

    @Test
    void aCompanionAlreadyInEarshotIsChosenBeforeAWalk() {
        var chosen = ExpeditionRecruit.choose(List.of(
                new Sighting(NEAR.id(), 4, 0, false),
                new Sighting(IN_CALL.id(), 81, 20, true)));
        assertEquals(IN_CALL.id(), chosen.id());
    }

    @Test
    void otherwiseTheNearestRecentSightingIsWalkedToward() {
        var chosen = ExpeditionRecruit.choose(List.of(
                new Sighting(FAR.id(), 100, 0, false),
                new Sighting(NEAR.id(), 25, 40, false)));
        assertEquals(NEAR.id(), chosen.id());
    }

    @Test
    void equalDistancePrefersTheFresherSighting() {
        var chosen = ExpeditionRecruit.choose(List.of(
                new Sighting(FAR.id(), 25, 80, false),
                new Sighting(NEAR.id(), 25, 5, false)));
        assertEquals(NEAR.id(), chosen.id());
    }
}
