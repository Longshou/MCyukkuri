package io.github.longshou.mcyukkuri.explore;

import io.github.longshou.mcyukkuri.explore.ExpeditionRecruit.Sighting;
import io.github.longshou.mcyukkuri.social.Temperament;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExpeditionRecruitTest {
    private record Named(UUID id, String name) {}
    private static final Named NEAR = new Named(UUID.randomUUID(), "near");
    private static final Named FAR = new Named(UUID.randomUUID(), "far");
    private static final Named IN_CALL = new Named(UUID.randomUUID(), "in_call");
    private static final Named CHOSEN = new Named(UUID.randomUUID(), "chosen");

    @Test
    void noRecentSightingMeansNoTarget() {
        assertNull(ExpeditionRecruit.choose(List.of()));
        assertNull(ExpeditionRecruit.choose(List.of(
                new Sighting(NEAR.id(), 4, ExpeditionRecruit.RECENT + 1, false, false),
                new Sighting(FAR.id(), 1, -1, false, false))), "stale or future sightings are not remembered");
    }

    @Test
    void theCompanionPickedAtTheOpeningIsChosenFirst() {
        var chosen = ExpeditionRecruit.choose(List.of(
                new Sighting(IN_CALL.id(), 4, 0, true, false),
                new Sighting(CHOSEN.id(), 100, 20, false, true)));
        assertEquals(CHOSEN.id(), chosen.id());
    }

    @Test
    void aCompanionAlreadyInEarshotIsChosenBeforeAWalk() {
        var chosen = ExpeditionRecruit.choose(List.of(
                new Sighting(NEAR.id(), 4, 0, false, false),
                new Sighting(IN_CALL.id(), 81, 20, true, false)));
        assertEquals(IN_CALL.id(), chosen.id());
    }

    @Test
    void otherwiseTheNearestRecentSightingIsWalkedToward() {
        var chosen = ExpeditionRecruit.choose(List.of(
                new Sighting(FAR.id(), 100, 0, false, false),
                new Sighting(NEAR.id(), 25, 40, false, false)));
        assertEquals(NEAR.id(), chosen.id());
    }

    @Test
    void equalDistancePrefersTheFresherSighting() {
        var chosen = ExpeditionRecruit.choose(List.of(
                new Sighting(FAR.id(), 25, 80, false, false),
                new Sighting(NEAR.id(), 25, 5, false, false)));
        assertEquals(NEAR.id(), chosen.id());
    }

    @Test
    void theJoinRuleIsStillTheOneJoinsUses() {
        var boldCurious = new Temperament(80, 70, 75, 60, 92);
        var timid = new Temperament(25, 20, 15, 60, 70);
        assertTrue(ExpeditionRecruit.willing(boldCurious, 15, 0));
        assertFalse(ExpeditionRecruit.willing(timid, 15, 0), "a timid child who would stay declines the call");
        assertFalse(ExpeditionRecruit.willing(boldCurious, -60, 0), "a hostile peer declines the call");
    }

    @Test
    void candidatesComeFromTheRecruitersOwnSightAndRelationOnly() {
        assertTrue(ExpeditionRecruit.candidate(false, true, true, true, true, 15), "a recognized juvenile Marisa sibling");
        assertFalse(ExpeditionRecruit.candidate(false, true, true, true, true, -60), "a hostile peer is not a companion");
        assertFalse(ExpeditionRecruit.candidate(false, true, true, true, false, 15), "an unrecognized peer is not a companion");
        assertFalse(ExpeditionRecruit.candidate(false, true, true, false, true, 15), "an adult Marisa is not a juvenile companion");
        assertFalse(ExpeditionRecruit.candidate(true, true, true, true, true, 15), "the explorer is not her own companion");
    }
}
