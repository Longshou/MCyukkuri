package io.github.longshou.mcyukkuri.life;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NestOverflowTest {
    @Test void overflowResidencyAppliesOnlyToOccupiedLargeNests() {
        assertFalse(NestOverflow.allowsOverflowResidency(false, 0));
        assertFalse(NestOverflow.allowsOverflowResidency(false, 1));
        assertFalse(NestOverflow.allowsOverflowResidency(true, 0));
        assertTrue(NestOverflow.allowsOverflowResidency(true, 1));
        assertTrue(NestOverflow.allowsOverflowResidency(true, 3));
    }

    @Test void overflowSpotRequiresClearanceOutsideRimAndWithinBesideReach() {
        // Adjacent cell centre beside a 2x2 nest at centre (1, 1) is (-0.5, 0.5): dx=-1.5, dz=-0.5.
        assertTrue(NestOverflow.isOverflowSpot(-1.5, 0, -0.5, 0.88, true));
        // Even a 1.2x adult (width 0.96, half 0.48) clears the rim at 1.50 > 1.49.
        assertTrue(NestOverflow.isOverflowSpot(-1.5, 0, -0.5, 0.96, true));
        // A body still touching the nest rim or inside the 2x2 footprint is rejected.
        assertFalse(NestOverflow.isOverflowSpot(-1.5, 0, -0.5, 0.88, false));
        assertFalse(NestOverflow.isOverflowSpot(-0.5, 0, -0.5, 0.40, true));
        assertFalse(NestOverflow.isOverflowSpot(-1.3, 0, -0.5, 0.88, true));
        // Too far from the nest centre does not count as beside-nest overflow.
        assertFalse(NestOverflow.isOverflowSpot(-4.5, 0, 0, 0.40, true));
    }

    @Test void overflowSleepStaysWithinTheFamilyHomeRadiusOnUnevenGround() {
        assertTrue(NestOverflow.isOverflowSpot(2.5, 0, 1.5, 0.88, true));
        assertFalse(NestOverflow.isOverflowSpot(2.5, 1, 1.5, 0.88, true));
        assertFalse(NestOverflow.isOverflowSpot(3, 0, 0, 0.88, true));
    }

    @Test void oneBesideTheNestDoesNotLieOnTheWayIn() {
        // Opening half width .8, lip out to 1.0, the next one .8 wide: before the lip is taken, beside the opening and behind it are free.
        assertFalse(NestOverflow.leavesWayIn(-.27, 1.49, .8, 1.0, .85, .7));
        assertFalse(NestOverflow.leavesWayIn(.5, 1.5, .8, 1.0, .85, .7));
        assertTrue(NestOverflow.leavesWayIn(1.5, 1.5, .8, 1.0, .85, .96));
        assertTrue(NestOverflow.leavesWayIn(.5, 2.5, .8, 1.0, .85, .7));
        assertTrue(NestOverflow.leavesWayIn(.5, -1.5, .8, 1.0, .85, .7));
    }

    @Test void coveredSpotBesideEntranceOutranksOpenOrFartherSpots() {
        double coveredBack = NestOverflow.spotCost(true, 1.5, 2.5, 1.0, -0.5, 1.0, 1.0, 1.5, 2.5);
        double openFront = NestOverflow.spotCost(false, 1.0, -0.5, 1.0, -0.5, 1.0, 1.0, 1.0, -0.5);
        assertTrue(coveredBack < openFront);

        double coveredFront = NestOverflow.spotCost(true, 0.5, -0.5, 1.0, -0.5, 1.0, 1.0, 2.0, 2.0);
        assertTrue(coveredFront < coveredBack);
    }
}
