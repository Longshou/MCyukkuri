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
    void singleColdComparisonHandlesStartBreakOffFoodTwoStepsAndMildChill() {
        double neutral = ThermalComfort.characterMargin(50, 50); // 280
        double bold = ThermalComfort.characterMargin(100, 0); // 160
        double cautious = ThermalComfort.characterMargin(0, 100); // 400
        assertTrue(bold < neutral && neutral < cautious);

        // Mild chill (instance-547f229eddc4 t=66618: felt=0.10, exp=926, adult) takes ~14740t -> never breaks off or refuses food.
        double mildTicks = ThermalComfort.timeToStiffen(0.10, 0.10, 0.20, 926, 2400, 1.0);
        assertFalse(ThermalComfort.mustBreakOffForWarmth(mildTicks, 4.0, neutral, 12000));
        assertTrue(ThermalComfort.tripFits(mildTicks, 6.0, 6.0, ThermalComfort.EAT_TICKS, neutral, 12000));

        // Outbound 32-block snow trip (58dee233: felt=-0.8, exp=0): 32*35+100+32*35+280 = 2620 > 2400 -> refused unless starving sooner.
        double adultSnow = ThermalComfort.timeToStiffen(-0.8, -0.8, 0.20, 0, 2400, 1.0);
        double juvSnow = ThermalComfort.timeToStiffen(-0.8, -0.8, 0.20, 0, 2400, 1.5);
        assertFalse(ThermalComfort.tripFits(adultSnow, 32.0, 32.0, ThermalComfort.EAT_TICKS, neutral, 17400));
        assertTrue(ThermalComfort.tripFits(adultSnow, 20.0, 20.0, ThermalComfort.EAT_TICKS, neutral, 17400));
        assertFalse(ThermalComfort.tripFits(juvSnow, 20.0, 20.0, ThermalComfort.EAT_TICKS, neutral, 17400));
        assertTrue(ThermalComfort.tripFits(juvSnow, 12.0, 12.0, ThermalComfort.EAT_TICKS, neutral, 17400));
        // From a warm den (+0.45) heading into snow (-0.8): feltOnWay controls stiffening time.
        assertEquals(adultSnow, ThermalComfort.timeToStiffen(0.45, -0.8, 0.20, 0, 2400, 1.0), 1e-9);
        // Starvation kills sooner than cold -> still takes the trip / does not break off.
        assertTrue(ThermalComfort.tripFits(400, 12.0, 12.0, ThermalComfort.EAT_TICKS, neutral, 300));
        assertFalse(ThermalComfort.mustBreakOffForWarmth(400, 12.0, neutral, 300));

        // Mid-trip break-off happens when return + margin only just fits, not at a fixed 55% or 80% clamp.
        assertFalse(ThermalComfort.mustBreakOffForWarmth(1050, 8.0, neutral, 12000)); // 560 needed
        assertTrue(ThermalComfort.mustBreakOffForWarmth(500, 8.0, neutral, 12000));
        assertTrue(ThermalComfort.mustBreakOffForWarmth(1100, 28.0, neutral, 12000)); // 1260 needed
        // Food two steps away (2*35+100+8*35 = 450 <= 500) still fits physically before stiffening.
        assertTrue(ThermalComfort.tripFits(500, 2.0, 8.0, ThermalComfort.EAT_TICKS, 0.0, 12000));
        assertFalse(ThermalComfort.tripFits(400, 2.0, 8.0, ThermalComfort.EAT_TICKS, 0.0, 12000));

        // Food-first caps warmth desire below urgent graze (34); recovering holds above granary_take:84!urgent in warm doorway.
        assertTrue(ThermalComfort.warmthDesire(true, true, false, 0.39, false, false) < 40.0);
        assertTrue(ThermalComfort.warmthDesire(true, true, true, 0.45, false, true) <= 28.0);
        assertTrue(ThermalComfort.warmthDesire(false, false, false, 0.79, false, false, true) >= 94.0);
        assertTrue(ThermalComfort.warmthDesire(false, false, false, 0.30, false, false, true) >= 86.0);
    }

    @Test
    void marchBeatsRefugeWhenGoalOrWarmerGroundIsCloserInTime() {
        double margin = ThermalComfort.characterMargin(50, 50); // 280
        // 15 blocks to goal (15*35+280 = 805t) with 900t left beats turning back 14 blocks to a refuge.
        assertTrue(ThermalComfort.marchBeatsRefuge(900, 15, 14, -0.8, -0.8, true, margin));
        // Warmer goal 20 blocks away (980t) beats turning back to a refuge 25 blocks away.
        assertTrue(ThermalComfort.marchBeatsRefuge(1100, 20, 25, -0.8, 0.2, true, margin));
        // Not enough time left to reach the goal -> do not push on blindly.
        assertFalse(ThermalComfort.marchBeatsRefuge(300, 15, 4, -0.8, 0.2, true, margin));
        // Refuge right beside the body (3 blocks) beats walking 20 blocks in the same cold.
        assertFalse(ThermalComfort.marchBeatsRefuge(1100, 20, 3, -0.8, -0.8, true, margin));
        // No reachable refuge at all, and goal fits inside margin -> keep going.
        assertTrue(ThermalComfort.marchBeatsRefuge(900, 15, Double.POSITIVE_INFINITY, -0.8, -0.8, false, margin));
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

    @Test
    void lostOrOccupiedWarmingRefugeReplansInPlaceWhileStillCold() {
        assertTrue(ThermalComfort.replansAfterLoss("lost_refuge", true, false, true, true));
        assertTrue(ThermalComfort.replansAfterLoss("lost_refuge", true, false, false, false));
        assertTrue(ThermalComfort.replansAfterLoss("occupied_stand", true, false, false, false));
        assertTrue(ThermalComfort.replansAfterLoss("not_warming", true, false, true, false));
        assertFalse(ThermalComfort.replansAfterLoss("lost_refuge", true, false, false, true));
        assertFalse(ThermalComfort.replansAfterLoss("lost_refuge", true, true, true, false));
        assertFalse(ThermalComfort.replansAfterLoss("lost_refuge", false, false, true, false));
        assertFalse(ThermalComfort.replansAfterLoss("rested", true, false, true, false));
        assertFalse(ThermalComfort.replansAfterLoss("unavailable", true, false, true, false));
    }

    @Test
    void stillChillingFlagsAnySpotWhereColdExposureKeepsRising() {
        assertTrue(ThermalComfort.stillChilling(-0.8, 0.2));
        assertTrue(ThermalComfort.stillChilling(0.0, 0.2));
        assertFalse(ThermalComfort.stillChilling(0.2, 0.2));
        assertFalse(ThermalComfort.stillChilling(0.45, 0.2));
    }

    @Test
    void walkingLivingHeaterScoresBelowStandingFireOrCoverUntilStill() {
        double walking = ThermalComfort.refugeScore(2, -0.8, 0.8, 0.2, 0.0, false, true, false,
                ThermalComfort.movingHeaterPenalty(0));
        double halfStill = ThermalComfort.refugeScore(2, -0.8, 0.8, 0.2, 0.0, false, true, false,
                ThermalComfort.movingHeaterPenalty(ThermalComfort.HEATER_STILL_TICKS / 2));
        double still = ThermalComfort.refugeScore(2, -0.8, 0.8, 0.2, 0.0, false, true, false,
                ThermalComfort.movingHeaterPenalty(ThermalComfort.HEATER_STILL_TICKS));
        double standingFire = ThermalComfort.refugeScore(2, -0.8, 0.8, 0.2, 0.0, false, true, false);
        double cover = ThermalComfort.refugeScore(2, -0.8, 0.2, 0.2, 0.0, true, false, false);
        assertTrue(walking > cover);
        assertTrue(walking > standingFire);
        assertTrue(halfStill < walking && halfStill > still);
        assertEquals(standingFire, still, 1e-9);
    }
}
