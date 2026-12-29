package io.github.longshou.mcyukkuri.life;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

final class ThermalComfortTest {
    @Test void exposureTracksTheFeltDeficitAndAge() {
        assertEquals(1, ThermalComfort.exposureRate(-.8, .2, 1), 1e-9);
        assertEquals(.5, ThermalComfort.exposureRate(-.3, .2, 1), 1e-9);
        assertEquals(.1, ThermalComfort.exposureRate(.15, .2, 2), 1e-9);
        assertEquals(0, ThermalComfort.exposureRate(.2, .2, 1), 1e-9);
        assertEquals(-.2, ThermalComfort.exposureRate(.3, .2, 2), 1e-9);
        assertEquals(-2, ThermalComfort.exposureRate(2, .2, 1), 1e-9);
    }

    @Test void refugeNeedsMeaningfulGainAndMustNotOverheat() {
        assertFalse(ThermalComfort.warmerRefuge(-.5, -.36, 1.5));
        assertTrue(ThermalComfort.warmerRefuge(-.5, -.35, 1.5));
        assertTrue(ThermalComfort.warmerRefuge(-.5, .2, 1.5));
        assertFalse(ThermalComfort.warmerRefuge(.1, 1.5, 1.5));
    }

    @Test void radiantHeatFallsOffAndSlowsColdExposureWithinReach() {
        double near = ThermalComfort.radiantWarmth(2.2, 4, 0, ThermalComfort.HEAT_HEIGHT);
        double far = ThermalComfort.radiantWarmth(2.2, 16, 2, ThermalComfort.HEAT_HEIGHT);
        assertEquals(2.2 * 2 / 3, near, 1e-9);
        assertEquals(2.2 / 3, far, 1e-9);
        assertEquals(0, ThermalComfort.radiantWarmth(2.2, 17, 0, ThermalComfort.HEAT_HEIGHT));
        assertEquals(0, ThermalComfort.radiantWarmth(2.2, 9, -3, ThermalComfort.HEAT_HEIGHT));
        assertEquals(1.2, ThermalComfort.radiantWarmth(2.4, 9, -3, ThermalComfort.HEAT_RADIUS), 1e-9);
        assertTrue(ThermalComfort.exposureRate(-1.6 + near, .2, 2) < ThermalComfort.exposureRate(-1.6 + far, .2, 2));
        assertTrue(ThermalComfort.exposureRate(-1.6 + far, .2, 2) < ThermalComfort.exposureRate(-1.6, .2, 2));
    }

    @Test void firePreferenceRespondsToColdBoldnessAndPriorBurns() {
        double timid = ThermalComfort.preferredFireDistance(.2, .6, .3, false, false, false);
        double bold = ThermalComfort.preferredFireDistance(.8, .6, .3, false, false, false);
        double colder = ThermalComfort.preferredFireDistance(.8, .6, 1.2, false, false, false);
        assertTrue(timid > bold && bold > colder);
        assertTrue(ThermalComfort.preferredFireDistance(.8, .6, 1.2, true, false, false) > timid);
        assertEquals(2, ThermalComfort.preferredFireDistance(1, 1, 1, false, false, true));
        assertTrue(ThermalComfort.preferredFireDistance(.8, .6, 1, false, true, false) > 2);
    }

    @Test void urgentColdTriggersWhenFreezingOrShivering() {
        assertFalse(ThermalComfort.urgentCold(.1, 0.0, 1199, 2400, .5));
        assertTrue(ThermalComfort.urgentCold(.1, 0.0, 1200, 2400, .5));
        assertTrue(ThermalComfort.urgentCold(0.0, 0.0, 0, 2400, .5));
        assertTrue(ThermalComfort.urgentCold(-.1, 0.0, 0, 2400, .5));
    }

    @Test void realWarmthRequirementSurvivesRefugeRetryAndRejectsBareGround() {
        assertFalse(ThermalComfort.refugeAllowed(true, true, 0, false, false));
        assertTrue(ThermalComfort.refugeAllowed(true, true, 0.5, false, false));
        assertTrue(ThermalComfort.refugeAllowed(true, true, 0, true, false));
        assertTrue(ThermalComfort.refugeAllowed(true, true, 0, false, true));
        assertTrue(ThermalComfort.refugeAllowed(false, true, 0, false, false));
        assertTrue(ThermalComfort.refugeAllowed(true, false, 0, false, false));
    }

    @Test
    void ieeeFloatBurrowReadingIsNotCold() {
        double daytimeBurrow = 0.0 + (-0.8) + 1.0; // 0.19999999999999996
        assertFalse(ThermalComfort.isCold(daytimeBurrow, 0.2, 0.0));
        assertFalse(ThermalComfort.isFreezing(daytimeBurrow, 0.0));
        assertEquals(0.0, ThermalComfort.exposureRate(daytimeBurrow, 0.2, 1.0), 1e-9);
        assertTrue(ThermalComfort.isCold(0.05, 0.2, 0.0));
        assertFalse(ThermalComfort.isFreezing(0.05, 0.0));
        assertTrue(ThermalComfort.isFreezing(0.0, 0.0));
        assertTrue(ThermalComfort.isFreezing(-0.8, 0.0));
    }

    @Test
    void urgentColdRejectsFreezingSunbask() {
        assertFalse(ThermalComfort.sunBaskAllowed(true, -0.5, 0.0));
        assertTrue(ThermalComfort.sunBaskAllowed(false, -0.5, 0.0));
        assertTrue(ThermalComfort.sunBaskAllowed(true, 0.1, 0.0));
    }

    @Test
    void returnMarginScalesWithDistanceAndFreezingExposure() {
        assertFalse(ThermalComfort.mustReturnForWarmth(0.25, 0.2, 0.0, 1500, 2400, 1.0, 30));
        assertFalse(ThermalComfort.mustReturnForWarmth(-0.8, 0.2, 0.0, 200, 2400, 1.0, 8));
        // Farther from home forces earlier return: at 28 blocks (~1180t needed), exposure 1300 leaves only 1100t.
        assertTrue(ThermalComfort.mustReturnForWarmth(-0.8, 0.2, 0.0, 1300, 2400, 1.0, 28));
        // High freezing exposure triggers return even right outside once past the 55% margin.
        assertFalse(ThermalComfort.mustReturnForWarmth(-0.8, 0.2, 0.0, 840, 2400, 1.0, 2));
        assertTrue(ThermalComfort.mustReturnForWarmth(-0.8, 0.2, 0.0, 1320, 2400, 1.0, 2));
        // Mild chill (above freezing) with plenty of time left does not force an urgent return.
        assertFalse(ThermalComfort.mustReturnForWarmth(0.10, 0.2, 0.0, 926, 2400, 1.0, 4));
        // Juvenile chills faster (ageRate 1.5): at 30 blocks (~1250t needed), 600 triggers return for juvenile but not adult.
        assertFalse(ThermalComfort.mustReturnForWarmth(-0.8, 0.2, 0.0, 600, 2400, 1.0, 30));
        assertTrue(ThermalComfort.mustReturnForWarmth(-0.8, 0.2, 0.0, 600, 2400, 1.5, 30));
    }

    @Test
    void coldUrgencyComparesExposureMarginAgainstStarvationAndActiveFoodTrip() {
        // Case B: slight chill (0.10, exp=926) at nutrition 0 never beats eating or foraging.
        assertFalse(ThermalComfort.coldUrgentAgainstHunger(0.10, 0.2, 0.0, 926, 2400, 1.0, 4,
                0f, 10f, 1.0, 240, false));
        assertFalse(ThermalComfort.coldUrgentAgainstHunger(0.10, 0.2, 0.0, 926, 2400, 1.0, 4,
                0f, 10f, 1.0, 240, true));
        // Active food trip carries through moderate freezing cold, but yields once cold is genuinely dangerous.
        assertFalse(ThermalComfort.coldUrgentAgainstHunger(-0.8, 0.2, 0.0, 1350, 2400, 1.0, 8,
                0f, 10f, 1.0, 240, true));
        assertTrue(ThermalComfort.coldUrgentAgainstHunger(-0.8, 0.2, 0.0, 1950, 2400, 1.0, 8,
                0f, 10f, 1.0, 240, true));
        // Without a food trip, moderate freezing cold yields to critical imminent starvation (hp 1, ~1200t left) when cold has >1200t.
        assertFalse(ThermalComfort.coldUrgentAgainstHunger(-0.8, 0.2, 0.0, 1000, 2400, 1.0, 2,
                0f, 1f, 1.0, 240, false));
        // Food-first caps warmth desire below urgent graze (34).
        assertTrue(ThermalComfort.warmthDesire(true, true, false, 0.39, false, false) < 40.0);
        assertTrue(ThermalComfort.warmthDesire(true, true, true, 0.45, false, true) <= 28.0);
    }

    @Test
    void marchBeatsRefugeWhenGoalOrWarmerGroundIsCloserInTime() {
        // 15 blocks to goal (~495t) with 750t left beats turning back 14 blocks to a refuge.
        assertTrue(ThermalComfort.marchBeatsRefuge(750, 15, 14, -0.8, -0.8, true));
        // Warmer goal 20 blocks away beats turning back to a refuge 25 blocks away.
        assertTrue(ThermalComfort.marchBeatsRefuge(900, 20, 25, -0.8, 0.2, true));
        // Not enough time left to reach the goal -> do not push on blindly.
        assertFalse(ThermalComfort.marchBeatsRefuge(300, 15, 4, -0.8, 0.2, true));
        // Refuge right beside the body (3 blocks) beats walking 20 blocks in the same cold.
        assertFalse(ThermalComfort.marchBeatsRefuge(800, 20, 3, -0.8, -0.8, true));
        // No reachable refuge at all, and goal fits inside margin -> keep going.
        assertTrue(ThermalComfort.marchBeatsRefuge(700, 15, Double.POSITIVE_INFINITY, -0.8, -0.8, false));
    }

    @Test
    void refugeScorePrefersFarInsulatedBurrowOverFreezingSunbeam() {
        double burrowDay = ThermalComfort.refugeScore(30, -0.8, 0.2, 0.2, 0.0, true, false, false);
        double burrowNight = ThermalComfort.refugeScore(30, -0.8, 0.05, 0.2, 0.0, true, false, false);
        double sunSnow = ThermalComfort.refugeScore(0, -0.8, -0.5, 0.2, 0.0, false, false, true);
        assertTrue(burrowDay < sunSnow);
        assertTrue(burrowNight < sunSnow);
    }

    @Test
    void warmthDesireAndAvailabilityScaleWithColdUrgency() {
        assertEquals(42.0, ThermalComfort.warmthDesire(false, false, false, 0.0, false), 1e-9);
        assertEquals(78.0, ThermalComfort.warmthDesire(true, false, false, 0.0, false), 1e-9);
        double fresh = ThermalComfort.warmthDesire(true, true, true, 0.0, false);
        double chilled = ThermalComfort.warmthDesire(true, true, true, 0.25, false);
        double urgent = ThermalComfort.warmthDesire(true, true, true, 0.5, true);
        assertEquals(20.0, fresh, 1e-9);
        assertTrue(chilled >= 64.0 && chilled < urgent);
        assertTrue(urgent >= 90.0 && urgent <= 95.0);

        assertFalse(ThermalComfort.warmthAvailable(25f, false, false));
        assertTrue(ThermalComfort.warmthAvailable(25f, true, false));
        assertTrue(ThermalComfort.warmthAvailable(15f, true, true));
        assertFalse(ThermalComfort.warmthAvailable(10f, true, true));
        assertTrue(ThermalComfort.warmthAvailable(10f, true, false));
    }
}
