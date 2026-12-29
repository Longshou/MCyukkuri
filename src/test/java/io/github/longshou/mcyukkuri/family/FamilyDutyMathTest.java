package io.github.longshou.mcyukkuri.family;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FamilyDutyMathTest {
    private static final double EPSILON = 1e-9;

    @Test
    void statRangesAndThreePersonalities() {
        check(0, 0, 0, 0, 2, 60, 120, 3, 50, 2, 20, 200);
        check(100, 100, 100, 100, 3.5, 200, 60, 1, 30, 6, 60, 700);
        assertEquals(5, FamilyDutyMath.patrolRadius(100, 0), EPSILON);
        assertEquals(.5, FamilyDutyMath.watchStart(0), EPSILON);
        assertEquals(.2, FamilyDutyMath.watchStart(100), EPSILON);
        check(20, 90, 80, 60, 2.33, 172, 84, 1, 34, 5, 44, 630);
        check(90, 15, 30, 40, 4.4975, 102, 96, 3, 44, 3, 36, 305);
        check(40, 60, 95, 95, 2.84, 193, 63, 2, 31, 5, 58, 570);
    }

    private static void check(int b, int a, int sc, int intelligence, double radius, int dwell, int look,
                              int inside, int hunger, int points, double spread, int patience) {
        assertEquals(radius, FamilyDutyMath.patrolRadius(b, a), EPSILON);
        assertEquals(dwell, FamilyDutyMath.stationDwell(sc));
        assertEquals(look, FamilyDutyMath.lookEvery(intelligence));
        assertEquals(inside, FamilyDutyMath.insideCheckEvery(a));
        assertEquals(hunger, FamilyDutyMath.hungerBreak(sc));
        assertEquals(points, FamilyDutyMath.searchWaypoints(a, sc));
        assertEquals(spread, FamilyDutyMath.searchSpread(intelligence), EPSILON);
        assertEquals(patience, FamilyDutyMath.beckonPatience(a, sc));
    }

    @Test
    void patrolStaysBesideTheDoorAndRingsAnOpenNest() {
        var door = FamilyDutyMath.patrolOffsets(2, true);
        var nest = FamilyDutyMath.patrolOffsets(5, false);
        assertEquals(4, door.length);
        assertEquals(4, nest.length);
        for (var point : door) {
            assertEquals(2, Math.hypot(point[0], point[1]), EPSILON);
            assertTrue(Math.abs(point[1]) >= 1.7);
        }
        for (var point : nest) assertEquals(5, Math.hypot(point[0], point[1]), EPSILON);
    }

    @Test
    void looksOnAlongTheWayItWentThenAboutThereThenAtHomeAndRoundAgain() {
        // Yaw 0 faces +Z.
        assertArrayEquals(new double[]{0, 8}, FamilyDutyMath.searchPlace(0, 0, 3, 40, 20), EPSILON);
        var one = FamilyDutyMath.searchPlace(0, 1, 3, 40, 20);
        var other = FamilyDutyMath.searchPlace(0, 2, 3, 40, 20);
        assertEquals(-one[0], other[0], EPSILON);
        assertTrue(one[1] > 0 && other[1] > 0 && Math.abs(one[0]) > 4);
        assertNull(FamilyDutyMath.searchPlace(0, 3, 3, 40, 20), "home");
        var next = FamilyDutyMath.searchPlace(0, 4, 3, 40, 20);
        assertEquals(8, Math.hypot(next[0], next[1]), EPSILON);
        assertTrue(next[1] < 0, "the next round begins behind");
        for (int n = 0; n < 60; n++) {
            var at = FamilyDutyMath.searchPlace(75, n, 6, 60, 12);
            assertTrue(at == null || Math.hypot(at[0], at[1]) <= 12 + EPSILON);
        }
    }

    @Test
    void sweepStartsAtTheSightingAndFansOutWithinRange() {
        var offsets = FamilyDutyMath.searchSweep(20, 0, 90, 12, 6, 60);
        assertEquals(6, offsets.length);
        assertArrayEquals(new double[]{12, 0}, offsets[0], EPSILON);
        for (int i = 1; i < offsets.length; i++) {
            var point = offsets[i];
            assertTrue(Math.hypot(point[0], point[1]) <= 12 + EPSILON);
            assertEquals(i % 2 == 1 ? 1 : -1, Math.signum(point[1]));
        }
        var nearby = FamilyDutyMath.searchSweep(.1, 0, 90, 12, 3, 30);
        assertArrayEquals(new double[]{.1, 0}, nearby[0], EPSILON);
        assertTrue(nearby[1][0] < 0 && nearby[2][0] > 0);
        assertTrue(nearby[1][1] > 0 && nearby[2][1] > 0);
    }

    @Test
    void helpCallDesireWeighsOwnNeedDangerAndKinship() {
        double parentFed = FamilyDutyMath.helpCallDesire(60f, 60.0, false, true, true, 10.0);
        double parentHungry = FamilyDutyMath.helpCallDesire(20f, 60.0, false, true, true, 10.0);
        double siblingFed = FamilyDutyMath.helpCallDesire(60f, 60.0, false, false, true, 10.0);
        assertTrue(parentFed > siblingFed && siblingFed > 0.0);
        assertTrue(parentFed > parentHungry && parentHungry > 0.0);
        assertEquals(0.0, FamilyDutyMath.helpCallDesire(10f, 60.0, false, true, true, 10.0));
        assertEquals(0.0, FamilyDutyMath.helpCallDesire(60f, 10.0, false, true, true, 10.0));
        assertEquals(0.0, FamilyDutyMath.helpCallDesire(60f, 60.0, true, true, true, 10.0));
        assertEquals(0.0, FamilyDutyMath.helpCallDesire(60f, 60.0, false, true, false, 10.0));
        assertEquals(0.0, FamilyDutyMath.helpCallDesire(60f, 60.0, false, true, true, 2.5));
    }

    @Test
    void searchRadiusWidensWithWorryAndScalesWithExploreMultiplier() {
        assertEquals(20.0, FamilyDutyMath.searchRadius(20.0, 0, 6000, 1.0), EPSILON);
        assertEquals(40.0, FamilyDutyMath.searchRadius(20.0, 3000, 6000, 1.0), EPSILON);
        assertEquals(60.0, FamilyDutyMath.searchRadius(20.0, 6000, 6000, 1.0), EPSILON);
        assertEquals(60.0, FamilyDutyMath.searchRadius(20.0, 9000, 6000, 1.0), EPSILON);
        assertTrue(FamilyDutyMath.searchRadius(20.0, 4000, 6000, 1.2) > FamilyDutyMath.searchRadius(20.0, 4000, 6000, 1.0));
        assertEquals(30.0, FamilyDutyMath.searchRadius(20.0, 6000, 6000, 0.1), EPSILON);
        assertEquals(60.0, FamilyDutyMath.searchRadius(20.0, 0, 0, 1.0), EPSILON);
    }
}
