package io.github.longshou.mcyukkuri.status;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class RainShelterTest {
    @Test void toleranceIsAnIntervalShiftedByBoldnessAndIntelligence() {
        assertEquals(.5f, RainShelter.tolerance(20, 20), 1e-6);
        assertEquals(5.5f, RainShelter.tolerance(80, 20), 1e-6);
        assertTrue(RainShelter.tolerance(20, 50) < RainShelter.tolerance(50, 50));
        assertTrue(RainShelter.tolerance(50, 50) < RainShelter.tolerance(80, 50));
        assertTrue(RainShelter.tolerance(80, 80) < RainShelter.tolerance(80, 20));
    }

    @Test void presentationIsTheSharedRainRun() {
        assertEquals("endure", RainShelter.face(true, 75, false), "a bold adult tenses against the rain, never a calm face");
        assertEquals("confused_small", RainShelter.face(true, 50, false), "an ordinary adult looks worried");
        assertEquals("afraid", RainShelter.face(true, 20, false), "a timid body is afraid");
        assertEquals("afraid", RainShelter.face(false, 90, false), "a young body is afraid in the rain");
        assertEquals("rain_run", RainShelter.line());
    }

    @Test void hungryBodyMayDashBrieflyBeforeShelterBecomesUrgent() {
        float tol = RainShelter.tolerance(50, 50);
        float limit = RainShelter.dashWetLimit(0f, 1.0f, false);
        assertEquals(16f, limit, 1e-4);
        assertEquals(0f, RainShelter.dashWetLimit(30f, 1.0f, false), 1e-4);
        assertTrue(RainShelter.dashWetLimit(0f, 1.0f, true) < limit, "storm shortens dash window");
        assertTrue(RainShelter.dashWetLimit(0f, 0.4f, false) < limit, "hurt body shortens dash window");
        assertEquals(6, RainShelter.dashMaxRange(0f, 1.0f, false));
        assertEquals(0, RainShelter.dashMaxRange(30f, 1.0f, false));
        assertEquals(0, RainShelter.dashMaxRange(0f, 0.4f, true));
        assertTrue(RainShelter.dashMaxRange(0f, 1.0f, true) < 6, "storm shortens dash reach");

        assertFalse(RainShelter.coverUrgent(10f, tol, 1.0f, false, 0f));
        double dashCover = RainShelter.coverDesire(10f, tol, 1.0f, false, 0f, 0, 50, true);
        assertTrue(dashCover < 38.0, "dry starving dash stays below urgent meal (38..42): " + dashCover);

        assertTrue(RainShelter.coverUrgent(limit, tol, 1.0f, false, 0f));
        double soakedCover = RainShelter.coverDesire(limit, tol, 1.0f, false, 0f, 600, 50, true);
        assertTrue(soakedCover > 55.0, "wet starving body outranks meal before soaking: " + soakedCover);
        assertTrue(RainShelter.coverDesire(80f, tol, 1.0f, false, 0f, 600, 50, true) > soakedCover);
        assertTrue(RainShelter.coverDesire(50f, tol, 0.4f, false, 50f, 600, 50, true)
                > RainShelter.coverDesire(50f, tol, 1.0f, false, 50f, 600, 50, true));
        assertTrue(RainShelter.coverDesire(50f, tol, 1.0f, true, 50f, 600, 50, true)
                > RainShelter.coverDesire(50f, tol, 1.0f, false, 50f, 600, 50, true));
        assertTrue(RainShelter.coverDesire(50f, tol, 1.0f, false, 50f, 1200, 50, true)
                > RainShelter.coverDesire(50f, tol, 1.0f, false, 50f, 0, 50, true));
        assertTrue(RainShelter.coverDesire(3f, tol, 1.0f, false, 50f, 600, 50, true) < 60.0,
                "barely wet body can still flee strong corpse stench");
        assertTrue(RainShelter.coverDesire(70f, tol, 1.0f, false, 50f, 600, 50, true) > 90.0,
                "heavily wet body beats corpse-smell avoidance (max 90) well before soaking damage starts at 100");
    }

    @Test void cleverAdultsPrepareAndShelterEarlyWithoutShiftingOrdinaryBodies() {
        assertFalse(RainShelter.darkeningEarlyCover(true, false, 50, true));
        assertFalse(RainShelter.darkeningEarlyCover(true, false, 80, false));
        assertTrue(RainShelter.darkeningEarlyCover(true, false, 80, true));
        assertTrue(RainShelter.darkeningEarlyCover(false, true, 80, true));
        assertFalse(RainShelter.preparesForStorm(true, 50, true, 40f));
        assertTrue(RainShelter.preparesForStorm(true, 75, true, 40f));
        assertFalse(RainShelter.preparesForStorm(true, 75, true, 80f));
    }

    @Test void forageRainCostFollowsActualWettingAndIsZeroWhenDryOrCoated() {
        assertEquals(0.0, RainShelter.forageRainCost(90f, 0f, 1.0f, 20, false, 10.0, 0f), 1e-9);
        assertEquals(0.0, RainShelter.forageRainCost(90f, 80f, 0.3f, 10, true, 12.0, 0f), 1e-9);
        assertEquals(Double.POSITIVE_INFINITY, RainShelter.forageRainCost(90f, 0f, 1.0f, 50, false, 4.0, 3f));
        assertEquals(Double.POSITIVE_INFINITY, RainShelter.forageRainCost(15f, 40f, 1.0f, 80, false, 2.0, 3f));
        double hungryStep = RainShelter.forageRainCost(5f, 0f, 1.0f, 80, false, 2.0, 3f);
        assertTrue(Double.isFinite(hungryStep) && hungryStep > 0.0);
    }
}
