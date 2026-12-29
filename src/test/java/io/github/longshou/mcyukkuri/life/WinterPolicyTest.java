package io.github.longshou.mcyukkuri.life;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

final class WinterPolicyTest {
    @Test
    void warmHoursAndRecallProtectFreezingTrips() {
        assertFalse(WinterPolicy.warmHours(200, false));
        assertTrue(WinterPolicy.warmHours(3000, false));
        assertFalse(WinterPolicy.warmHours(3000, true));
        assertFalse(WinterPolicy.warmHours(11000, false));

        assertFalse(WinterPolicy.shouldRecallForCold(false, false, 11500));
        assertTrue(WinterPolicy.shouldRecallForCold(true, false, 10800));
        assertFalse(WinterPolicy.shouldRecallForCold(true, false, 3000));
        assertTrue(WinterPolicy.shouldRecallForCold(true, true, 3000));
    }

    @Test
    void foragingRadiusAndTripWeighRealColdMargin() {
        double margin = ThermalComfort.characterMargin(50, 50); // 280
        assertEquals(64, WinterPolicy.coldForageRadius(64, false, Double.POSITIVE_INFINITY, margin));
        // Full margin at -0.8 (adult 2400t): (2400-280-100)/70 = 28 blocks; juvenile (1600t): (1600-280-100)/70 = 17 blocks.
        assertEquals(28, WinterPolicy.coldForageRadius(64, true, 2400, margin));
        assertEquals(17, WinterPolicy.coldForageRadius(64, true, 1600, margin));
        // Low margin shrinks reach to floor.
        assertEquals(4, WinterPolicy.coldForageRadius(64, true, 600, margin));
        assertEquals(4, WinterPolicy.coldForageRadius(64, true, 200, margin));

        // Mild weather unaffected; kotatsu Marisa stays active in winter.
        assertTrue(WinterPolicy.worthColdTrip(false, false, Double.POSITIVE_INFINITY, 90f, true, 0, 40, 40, margin, 17400));
        assertTrue(WinterPolicy.worthColdTrip(true, true, 400, 90f, true, 2000, 40, 40, margin, 17400));
        // Full with store stays in; hungry at 45 with full margin accepts 20m but refuses 32m.
        assertFalse(WinterPolicy.worthColdTrip(false, true, 2400, 80f, true, 0, 6, 6, margin, 21600));
        assertTrue(WinterPolicy.worthColdTrip(false, true, 2400, 45f, false, 0, 20, 20, margin, 17400));
        assertFalse(WinterPolicy.worthColdTrip(false, true, 2400, 45f, false, 0, 32, 32, margin, 17400));
        // Low cold margin refuses 20m when starvation is far off, but takes it when starvation kills even sooner.
        assertFalse(WinterPolicy.worthColdTrip(false, true, 200, 5f, false, 2200, 20, 20, margin, 12600));
        assertTrue(WinterPolicy.worthColdTrip(false, true, 200, 0f, false, 2200, 20, 20, margin, 150));
    }

    @Test
    void coldTripAllowsFreshHungryAndBlocksChilledOrFullWithStore() {
        double margin = ThermalComfort.characterMargin(50, 50);
        assertTrue(WinterPolicy.worthColdTrip(false, true, 1600, 45f, false, 0, 12, 12, margin, 17400));
        assertFalse(WinterPolicy.worthColdTrip(false, true, 1800, 70f, true, 600, 4, 4, margin, 20400));
        assertFalse(WinterPolicy.worthColdTrip(false, true, 800, 45f, false, 1200, 12, 12, margin, 17400));
    }

    @Test
    void stayWantRisesWhenColdAndFullAndLetsFreshHungryStepOut() {
        assertEquals(0.0, WinterPolicy.winterStayWant(true, true, true, 0.5, true), 1e-9);
        assertEquals(0.0, WinterPolicy.winterStayWant(false, true, false, 0.5, true), 1e-9);
        assertEquals(40.0, WinterPolicy.winterStayWant(false, false, true, 0.0, true), 1e-9);
        double coldFull = WinterPolicy.winterStayWant(false, true, true, 0.4, true);
        double coldChilled = WinterPolicy.winterStayWant(false, true, true, 0.3, false);
        double coldFreshHungry = WinterPolicy.winterStayWant(false, true, true, 0.05, false);
        assertTrue(coldFull > coldChilled && coldFull <= 76.0);
        assertEquals(18.0, coldFreshHungry, 1e-9);
    }

    @Test
    void coldHuddleWelcomesKinAndTemperateStrangers() {
        assertTrue(WinterPolicy.welcomesColdHuddle(true, 0, 10, true, true, 10, 10, 10));
        assertTrue(WinterPolicy.welcomesColdHuddle(false, 10, 10, false, false, 10, 10, 10));
        assertFalse(WinterPolicy.welcomesColdHuddle(true, 50, 65, true, true, 90, 90, 90));
        // Stranger never huddles when warm; in freezing cold friendly/attached stranger does, cold/timid one does not.
        assertFalse(WinterPolicy.welcomesColdHuddle(false, 0, 0, false, false, 90, 90, 90));
        assertTrue(WinterPolicy.welcomesColdHuddle(false, 0, 0, true, true, 65, 60, 40));
        assertFalse(WinterPolicy.welcomesColdHuddle(false, 0, 0, true, true, 15, 15, 15));
        assertFalse(WinterPolicy.welcomesColdHuddle(false, 0, 45, true, true, 90, 90, 90));
    }

    @Test
    void liningBoostsBelowInsulationYoungFirstAndRescueRespectsReach() {
        assertEquals(26.0, WinterPolicy.coldLineWant(26.0, true, true, 3), 1e-9);
        assertEquals(26.0, WinterPolicy.coldLineWant(26.0, false, true, 1), 1e-9);
        double adultOnly = WinterPolicy.coldLineWant(26.0, true, false, 2);
        double withYoung = WinterPolicy.coldLineWant(26.0, true, true, 2);
        assertTrue(withYoung > adultOnly && adultOnly > 50.0);

        assertTrue(WinterPolicy.kinRescuesStiff(true, true, 7.5, 9.0, true, 0.4));
        assertFalse(WinterPolicy.kinRescuesStiff(true, true, 9.5, 9.0, true, 0.4));
        assertFalse(WinterPolicy.kinRescuesStiff(false, true, 3.0, 9.0, true, 0.2));
        assertFalse(WinterPolicy.kinRescuesStiff(true, false, 3.0, 9.0, true, 0.2));
        assertFalse(WinterPolicy.kinRescuesStiff(true, true, 3.0, 9.0, true, 0.92));
    }
}
