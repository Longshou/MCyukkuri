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

    @Test
    void aHeedfulCaptainLooksBackSoonerAndGoesFartherBack() {
        double heedful = ExpeditionRecruit.heed(new Temperament(75, 80, 60, 85, 60));
        double ordinary = ExpeditionRecruit.heed(new Temperament(50, 50, 50, 50, 50));
        double heedless = ExpeditionRecruit.heed(new Temperament(30, 15, 85, 15, 40));
        assertTrue(heedless < ordinary && ordinary < heedful && heedless >= 0 && heedful <= 1);
        assertTrue(ExpeditionRecruit.glanceEvery(heedful) < ExpeditionRecruit.glanceEvery(ordinary)
                && ExpeditionRecruit.glanceEvery(ordinary) < ExpeditionRecruit.glanceEvery(heedless));
        assertTrue(ExpeditionRecruit.searchReach(heedless) < 3, "one who does not care does not walk back");
        assertTrue(ExpeditionRecruit.searchReach(heedful) > 30, "one who does walks back most of a leg");
    }

    @Test
    void aPatientCaptainWaitsLonger() {
        assertTrue(ExpeditionRecruit.waitsFor(new Temperament(50, 50, 50, 50, 90))
                > ExpeditionRecruit.waitsFor(new Temperament(50, 50, 50, 50, 20)));
    }

    @Test
    void joinWantFollowsTraitsBoredomClosenessAndFreshness() {
        double eagerFresh = ExpeditionRecruit.joinWant(0, 75, 1.0, 15, 0, 200);
        double eagerMid = ExpeditionRecruit.joinWant(0, 75, 1.0, 15, 100, 200);
        double reluctantStale = ExpeditionRecruit.joinWant(0, 15, 0.1, 3, 180, 200);
        double boredClose = ExpeditionRecruit.joinWant(90, 75, 1.0, 30, 0, 200);
        assertTrue(eagerFresh > eagerMid, "fresher calls draw harder than aging ones");
        assertTrue(eagerMid > 42 * 1.15 + 5, "an eager juvenile still outbids stay_home (42) through the ordinary sustain window");
        assertTrue(reluctantStale < 12 * 1.15 + 5, "a reluctant stale listener need not outbid roam:companion (12)");
        assertTrue(boredClose > eagerFresh && boredClose <= 80, "boredom and closeness raise join want within range");
    }

    @Test
    void chilledOrUrgentlyWarmingBodyNeverStartsOrContinuesOuting() {
        assertTrue(ExpeditionRecruit.temperatureAllowsOuting(false, false));
        assertFalse(ExpeditionRecruit.temperatureAllowsOuting(true, false));
        assertFalse(ExpeditionRecruit.temperatureAllowsOuting(false, true));
        assertFalse(ExpeditionRecruit.temperatureAllowsOuting(true, true));
    }
}
