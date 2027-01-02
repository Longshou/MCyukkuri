package io.github.longshou.mcyukkuri.status;

import static org.junit.jupiter.api.Assertions.*;

import io.github.longshou.mcyukkuri.intent.Commitment;
import io.github.longshou.mcyukkuri.intent.DriveMath;
import io.github.longshou.mcyukkuri.intent.Tier;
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
        assertEquals(0, RainShelter.dashMaxRange(0f, 0.4f, true), "hurt body cannot dash in a storm");
        assertEquals(3, RainShelter.dashMaxRange(0f, 1.0f, true), "healthy starving body may still dash briefly in a storm as on main");

        assertFalse(RainShelter.coverUrgent(10f, tol, 1.0f, false, 0f, true));
        assertFalse(RainShelter.coverUrgent(0f, tol, 1.0f, true, 0f, true), "dry starving adult may still dash out to graze in a storm");
        assertTrue(RainShelter.coverUrgent(0f, tol, 1.0f, true, 0f, false), "juvenile stays urgent for cover in a storm");
        assertTrue(RainShelter.coverUrgent(tol + 0.5f, tol, 1.0f, true, 0f, true), "already wet adult stays urgent for cover in a storm");
        assertTrue(RainShelter.coverDesire(0f, tol, 1.0f, true, 0f, 600, 50, true) < 34.0,
                "dry starving adult shelter desire stays below urgent graze (34) in a storm");
        assertTrue(RainShelter.coverUrgent(RainShelter.dashWetLimit(0f, 1.0f, true), tol, 1.0f, true, 0f, true),
                "storm turns urgent once the hungry dash wet ceiling is reached");
        assertTrue(RainShelter.coverUrgent(0f, tol, 0.4f, true, 0f, true), "hurt body stays under cover in a storm");
        assertTrue(RainShelter.coverUrgent(3f, tol, 0.1f, false, 0f, true), "hurt starving body prioritizes cover as on main");
        assertTrue(RainShelter.coverUrgent(RainShelter.dashWetLimit(0f, 0.1f, false), tol, 0.1f, false, 0f, true),
                "hurt starving dash turns urgent once its lowered wet ceiling is reached");
        double dashCover = RainShelter.coverDesire(10f, tol, 1.0f, false, 0f, 0, 50, true);
        assertTrue(dashCover < 38.0, "dry starving dash stays below urgent meal (38..42): " + dashCover);

        assertTrue(RainShelter.coverUrgent(limit, tol, 1.0f, false, 0f, true));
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

    @Test void starvingAndBoldOutweighRainForShortSteps() {
        double starvingNear = RainShelter.forageRainCost(0f, 0f, 1.0f, 50, false, 4.0, 3f);
        double starvingFar = RainShelter.forageRainCost(0f, 0f, 1.0f, 50, false, 10.0, 3f);
        assertTrue(Double.isFinite(starvingNear) && Double.isFinite(starvingFar));
        assertTrue(starvingNear < starvingFar, "shorter wet step costs less");

        assertTrue(Double.isInfinite(RainShelter.forageRainCost(25f, 0f, 1.0f, 50, false, 4.0, 3f)), "mild hunger stays dry");
        assertTrue(Double.isInfinite(RainShelter.forageRainCost(10f, 0f, 1.0f, 20, false, 8.0, 3f)), "timid refuses longer wet walk");
        assertTrue(Double.isFinite(RainShelter.forageRainCost(10f, 0f, 1.0f, 80, false, 8.0, 3f)), "bold risks the same wet walk");
        assertTrue(Double.isInfinite(RainShelter.forageRainCost(0f, 16f, 1.0f, 90, false, 2.0, 3f)), "already soaked refuses");
        assertTrue(Double.isInfinite(RainShelter.forageRainCost(0f, 0f, 0.4f, 90, true, 2.0, 3f)), "hurt in storm stays inside");
    }

    @Test void shakeAfterWaterIsWantedMoreTheWetterAndFussierTheBodyIs() {
        float timid = RainShelter.tolerance(20, 80), bold = RainShelter.tolerance(80, 20);
        double least = RainShelter.shakeDesire(WeatherReaction.SHAKE_WETNESS, bold);
        assertTrue(RainShelter.shakeDesire(30f, bold) > least, "a wetter body wants it more");
        assertTrue(RainShelter.shakeDesire(WeatherReaction.SHAKE_WETNESS, timid) > least, "a fussy body wants it more");
        assertTrue(RainShelter.shakeDesire(100f, timid) <= 95.0, "never above a flight from rising water");
        // It takes the body from a gentle errand held at once (an at-hand want), such as a nuzzle weighed at 0.95 of 62.
        assertEquals(DriveMath.Verdict.SWITCH,
                DriveMath.verdict(Tier.ORDINARY, least, 0, Tier.ORDINARY, 62 * .95, Commitment.SOFT));
        // An urgent response (a danger, a rescue) still goes first, however wet the body is.
        assertEquals(DriveMath.Verdict.HOLD,
                DriveMath.verdict(Tier.ORDINARY, 95, 0, Tier.URGENT, 20, Commitment.NONE));
    }
}
