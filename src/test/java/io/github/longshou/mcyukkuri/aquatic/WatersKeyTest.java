package io.github.longshou.mcyukkuri.aquatic;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class WatersKeyTest {
    @Test void aSwimLineAcrossABarIsNotOpenWater() {
        assertTrue(WatersKeys.clearLine(.5, .5, 9.5, .5, (x, z) -> true));
        assertFalse(WatersKeys.clearLine(.5, .5, 9.5, .5, (x, z) -> x != 4));
    }

    @Test void aCutOffPatchIsEnclosedAndOpenGroundIsNot() {
        // cells in a row from 0: a spit ends after its last cell, a mainland goes on
        java.util.function.Function<Integer, List<Integer>> spit = i -> i < 3 ? List.of(i + 1) : List.of();
        java.util.function.Function<Integer, List<Integer>> mainland = i -> List.of(i + 1);
        assertEquals(Set.of(0, 1, 2, 3), WatersKeys.enclosed(0, spit, 24));
        assertNull(WatersKeys.enclosed(0, mainland, 24));
    }

    @Test void routeAndLandingKeysSeparateHatsScalesAndOwners() {
        var hatA = new UUID(0, 1);
        var hatB = new UUID(0, 2);
        var ownerA = new UUID(0, 3);
        var ownerB = new UUID(0, 4);
        var from = List.of(0, 62, 0);
        var goal = List.of(5, 62, 0);
        assertNotEquals(WatersKeys.routeKey("overworld", hatA, 1.4f, from, goal),
                WatersKeys.routeKey("overworld", hatB, 1.4f, from, goal));
        assertNotEquals(WatersKeys.routeKey("overworld", hatA, 1.4f, from, goal),
                WatersKeys.routeKey("overworld", hatA, 0.8f, from, goal));
        assertNotEquals(WatersKeys.landingKey("overworld", hatA, 1.4f, ownerA, from, Set.of(), null),
                WatersKeys.landingKey("overworld", hatB, 1.4f, ownerA, from, Set.of(), null));
        assertNotEquals(WatersKeys.landingKey("overworld", hatA, 1.4f, ownerA, from, Set.of(), null),
                WatersKeys.landingKey("overworld", hatA, 1.4f, ownerB, from, Set.of(), null));
    }

    @Test void looseAndBodyKeysDoNotShareAcrossHatsOrAbilities() {
        var hatA = new UUID(0, 10);
        var hatB = new UUID(0, 11);
        var bodyA = new UUID(0, 12);
        var bodyB = new UUID(0, 13);
        var from = List.of(1, 62, 2);
        assertNotEquals(WatersKeys.looseChosenKey("overworld", "stick", hatA, hatA),
                WatersKeys.looseChosenKey("overworld", "stick", hatB, hatB));
        assertNotEquals(WatersKeys.looseKey("overworld", "stick", hatA, 1.4f, hatA, from, 16),
                WatersKeys.looseKey("overworld", "stick", hatB, 1.4f, hatB, from, 16));
        assertNotEquals(WatersKeys.bodyKey(bodyA, 0.6f, 1.4f, true, 1.0, 0.8),
                WatersKeys.bodyKey(bodyB, 0.6f, 1.4f, true, 1.0, 0.8));
        assertNotEquals(WatersKeys.bodyKey(bodyA, 0.6f, 1.4f, true, 1.0, 0.8),
                WatersKeys.bodyKey(bodyA, 0.6f, 1.4f, false, 0.0, 0.0));
        assertNotEquals(WatersKeys.bodyKey(bodyA, 0.6f, 1.4f, true, 1.0, 0.8),
                WatersKeys.bodyKey(bodyA, 0.6f, 0.9f, true, 1.0, 0.8));
    }

    @Test void escapeSourcePrefersNearerActiveDanger() {
        assertEquals(WatersKeys.EscapeSource.NONE, WatersKeys.escapeSource(false, 1, false, 1));
        assertEquals(WatersKeys.EscapeSource.PERSON, WatersKeys.escapeSource(true, 16, false, 4));
        assertEquals(WatersKeys.EscapeSource.PREDATOR, WatersKeys.escapeSource(false, 4, true, 25));
        assertEquals(WatersKeys.EscapeSource.PERSON, WatersKeys.escapeSource(true, 9, true, 16));
        assertEquals(WatersKeys.EscapeSource.PREDATOR, WatersKeys.escapeSource(true, 16, true, 9));
        assertEquals(WatersKeys.EscapeSource.PREDATOR, WatersKeys.escapeSource(true, 9, true, 9));
    }

    @Test void straightStretchStopsAtBendAndCapsAtThree() {
        assertEquals(0, WatersKeys.straightStretchEnd(0, 0, List.of(new int[]{1, 0})));
        assertEquals(2, WatersKeys.straightStretchEnd(0, 0, List.of(new int[]{1, 0}, new int[]{2, 0}, new int[]{3, 0}, new int[]{4, 0})));
        assertEquals(0, WatersKeys.straightStretchEnd(0, 0, List.of(new int[]{1, 0}, new int[]{1, 1}, new int[]{2, 1})));
        assertEquals(1, WatersKeys.straightStretchEnd(0, 0, List.of(new int[]{1, 1}, new int[]{2, 2}, new int[]{3, 2})));
    }

    @Test void boardStepNeverWaitsForTooFarHull() {
        assertEquals(WatersKeys.BoardStep.READY, WatersKeys.boardStep(true, false, false, false));
        assertEquals(WatersKeys.BoardStep.APPROACH, WatersKeys.boardStep(false, true, true, true));
        assertEquals(WatersKeys.BoardStep.BECKON, WatersKeys.boardStep(false, false, true, true));
        assertEquals(WatersKeys.BoardStep.WAIT_BODY, WatersKeys.boardStep(false, false, false, true));
        assertEquals(WatersKeys.BoardStep.FAIL, WatersKeys.boardStep(false, false, false, false));
    }

    @Test void berthBlockCarriesChildOrSwitchesBerthOrFarShore() {
        assertEquals(WatersKeys.BerthBlock.LIFT_CHILD, WatersKeys.berthBlock(true, true, true));
        assertEquals(WatersKeys.BerthBlock.USE_ALT, WatersKeys.berthBlock(false, true, true));
        assertEquals(WatersKeys.BerthBlock.FAR_SHORE, WatersKeys.berthBlock(false, false, true));
        assertEquals(WatersKeys.BerthBlock.GIVE_UP, WatersKeys.berthBlock(false, false, false));
    }

    @Test void boatToiletAndComfortRequireFeasibleWaterOrMeeting() {
        assertTrue(WatersKeys.boatToiletAllowed(true, false, true, false));
        assertFalse(WatersKeys.boatToiletAllowed(true, false, false, true));
        assertTrue(WatersKeys.boatToiletAllowed(false, true, true, false));
        assertFalse(WatersKeys.boatToiletAllowed(false, true, false, true));
        assertTrue(WatersKeys.boatToiletAllowed(false, false, false, true));
        assertFalse(WatersKeys.boatToiletAllowed(false, false, true, false));

        assertTrue(WatersKeys.comfortAllowed(true, true, true, true, true));
        assertFalse(WatersKeys.comfortAllowed(true, true, true, true, false));
        assertTrue(WatersKeys.comfortAllowed(true, true, true, false, false));
        assertFalse(WatersKeys.comfortAllowed(false, true, true, true, true));
        assertFalse(WatersKeys.comfortAllowed(true, false, true, true, true));
        assertFalse(WatersKeys.comfortAllowed(true, true, false, true, true));

        var hatA = new UUID(0, 21);
        var hatB = new UUID(0, 22);
        // Refused route stays cached across boat drift/bob under 1 block and local jitter, reopens on real change.
        assertTrue(WatersKeys.meetCacheValid(hatA, hatA, "FEED", "FEED", true, 0.5, 0.05, 0.0, 0.32, 2.0, 0.0, 0.002, 0.002, false));
        assertFalse(WatersKeys.meetCacheValid(hatA, hatA, "FEED", "FEED", true, 1.0, 0.0, 0.0, 0.32, 0.0, 0.0, 0.0, 0.0, false));
        assertFalse(WatersKeys.meetCacheValid(hatA, hatB, "FEED", "FEED", true, 0.0, 0.0, 0.0, 0.32, 0.0, 0.0, 0.0, 0.0, false));
        assertFalse(WatersKeys.meetCacheValid(hatA, hatA, "FEED", "RUB_SIDE", true, 0.0, 0.0, 0.0, 0.32, 0.0, 0.0, 0.0, 0.0, false));
        assertFalse(WatersKeys.meetCacheValid(hatA, hatA, "FEED", "FEED", false, 0.0, 0.0, 0.0, 0.32, 0.0, 0.0, 0.0, 0.0, false));
        assertFalse(WatersKeys.meetCacheValid(hatA, hatA, "FEED", "FEED", true, 0.0, 0.32, 0.0, 0.32, 0.0, 0.0, 0.0, 0.0, false));
        assertFalse(WatersKeys.meetCacheValid(hatA, hatA, "FEED", "FEED", true, 0.0, 0.0, 0.32, 0.32, 0.0, 0.0, 0.0, 0.0, false));
        assertFalse(WatersKeys.meetCacheValid(hatA, hatA, "FEED", "FEED", true, 0.0, 0.0, 0.0, 0.32, 5.0, 0.0, 0.0, 0.0, false));
        assertFalse(WatersKeys.meetCacheValid(hatA, hatA, "FEED", "FEED", true, 0.0, 0.0, 0.0, 0.32, 0.0, 5.0, 0.0, 0.0, false));
        assertFalse(WatersKeys.meetCacheValid(hatA, hatA, "FEED", "FEED", true, 0.0, 0.0, 0.0, 0.32, 0.0, 0.0, 0.0, 0.02, false));
        // Found route invalidates earlier on world shift (0.25 block).
        assertFalse(WatersKeys.meetCacheValid(hatA, hatA, "FEED", "FEED", true, 0.0625, 0.0, 0.0, 0.32, 0.0, 0.0, 0.0, 0.0, true));
    }

    @Test void waterPassableAllowsOpenWaterOnlyWhenEscapingNonCalmStart() {
        assertTrue(WatersKeys.waterPassable(true, false, false));
        assertTrue(WatersKeys.waterPassable(true, false, true));
        assertFalse(WatersKeys.waterPassable(false, true, false));
        assertTrue(WatersKeys.waterPassable(false, true, true));
        assertFalse(WatersKeys.waterPassable(false, false, true));
    }

    @Test void cruiseHoldsForFrailOrBusyRidersWithoutBlockingEscape() {
        assertFalse(WatersKeys.holdCruise(false, false, false, false, false, false));
        assertTrue(WatersKeys.holdCruise(true, false, false, false, false, false));
        assertTrue(WatersKeys.holdCruise(false, false, false, true, false, false));
        assertTrue(WatersKeys.holdCruise(false, false, false, false, true, false));
        assertTrue(WatersKeys.holdCruise(false, false, false, false, false, true));
        assertTrue(WatersKeys.holdCruise(false, false, true, false, false, false));
        // Fleeing danger ignores frailness and boarding/launch pauses, keeping only overboard toilet hold.
        assertFalse(WatersKeys.holdCruise(true, true, false, true, true, true));
        assertTrue(WatersKeys.holdCruise(false, true, true, false, false, false));
    }

    @Test void firstVoyageRetriesOnlyWhileStillDryAboardParentHat() {
        assertFalse(WatersKeys.firstVoyageAborts(false, false, true, 0));
        assertFalse(WatersKeys.firstVoyageAborts(false, false, true, 1));
        assertTrue(WatersKeys.firstVoyageAborts(true, false, true, 0));
        assertTrue(WatersKeys.firstVoyageAborts(false, false, false, 1));
        assertFalse(WatersKeys.firstVoyageAborts(false, false, false, 0));
        assertFalse(WatersKeys.firstVoyageAborts(false, true, false, 2));
    }
}
