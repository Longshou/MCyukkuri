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

        assertFalse(WinterPolicy.shouldRecallForCold(false, false, false, 11500, 0.1, 0));
        assertTrue(WinterPolicy.shouldRecallForCold(true, false, false, 10800, 0.0, 0));
        assertFalse(WinterPolicy.shouldRecallForCold(true, false, false, 3000, 0.22, 1));
        assertTrue(WinterPolicy.shouldRecallForCold(true, false, false, 3000, 0.56, 1));
        assertFalse(WinterPolicy.shouldRecallForCold(true, false, true, 3000, 0.35, 0));
        assertTrue(WinterPolicy.shouldRecallForCold(true, false, true, 3000, 0.66, 0));
        assertTrue(WinterPolicy.shouldRecallForCold(true, true, true, 3000, 0.1, 0));
    }

    @Test
    void foragingRadiusAndTripWeighRealColdMargin() {
        assertEquals(64, WinterPolicy.coldForageRadius(64, false, 0, 2400, 0.5, 0.2, 1.0, 45f));
        // Full margin at -0.8 (adult rate 1.0): (2400-240-160)/50 = 40 blocks; juvenile (1.5): (1600-240-160)/50 = 24 blocks.
        assertEquals(40, WinterPolicy.coldForageRadius(64, true, 0, 2400, -0.8, 0.2, 1.0, 45f));
        assertEquals(24, WinterPolicy.coldForageRadius(64, true, 0, 2400, -0.8, 0.2, 1.5, 45f));
        // Low margin shrinks reach sharply; starving keeps at least an 8-block last dash.
        assertEquals(4, WinterPolicy.coldForageRadius(64, true, 1800, 2400, -0.8, 0.2, 1.0, 45f));
        assertEquals(8, WinterPolicy.coldForageRadius(64, true, 2200, 2400, -0.8, 0.2, 1.0, 5f));

        // Mild weather unaffected; kotatsu Marisa stays active in winter.
        assertTrue(WinterPolicy.worthColdTrip(false, false, 0, 2400, 0.5, 0.2, 1.0, 90f, true, 40));
        assertTrue(WinterPolicy.worthColdTrip(true, true, 2000, 2400, -0.8, 0.2, 1.0, 90f, true, 40));
        // Full with store stays in; hungry at 45 with full margin goes out far smarter than starving at 5 with none.
        assertFalse(WinterPolicy.worthColdTrip(false, true, 0, 2400, -0.8, 0.2, 1.0, 80f, true, 6));
        assertTrue(WinterPolicy.worthColdTrip(false, true, 0, 2400, -0.8, 0.2, 1.0, 45f, false, 20));
        assertFalse(WinterPolicy.worthColdTrip(false, true, 2200, 2400, -0.8, 0.2, 1.0, 5f, false, 20));
        assertTrue(WinterPolicy.worthColdTrip(false, true, 2200, 2400, -0.8, 0.2, 1.0, 5f, false, 6));
    }

    @Test
    void coldTripAllowsFreshHungryAndBlocksChilledOrFullWithStore() {
        assertTrue(WinterPolicy.worthColdTrip(false, true, 0, 2400, -0.8, 0.2, 1.5, 45f, false, 12));
        assertFalse(WinterPolicy.worthColdTrip(false, true, 600, 2400, -0.8, 0.2, 1.0, 70f, true, 4));
        assertFalse(WinterPolicy.worthColdTrip(false, true, 1200, 2400, -0.8, 0.2, 1.5, 45f, false, 12));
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
