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
        assertTrue(WinterPolicy.shouldRecallForCold(true, false, false, 3000, 0.22, 1));
        assertTrue(WinterPolicy.shouldRecallForCold(true, true, true, 3000, 0.1, 0));
    }

    @Test
    void foragingRadiusAndDepartureGateMatchColdAndKotatsu() {
        assertEquals(64, WinterPolicy.winterForageRadius(64, false, true, 0.0));
        assertEquals(24, WinterPolicy.winterForageRadius(64, true, true, 0.0));
        assertEquals(16, WinterPolicy.winterForageRadius(64, true, true, 0.2));
        assertEquals(14, WinterPolicy.winterForageRadius(64, true, false, 0.0));
        assertEquals(10, WinterPolicy.winterForageRadius(64, true, false, 0.2));

        // Mild weather unaffected; kotatsu Marisa stays active in winter.
        assertTrue(WinterPolicy.mayLeaveToForage(false, false, false, true, 0.0, false, false, false));
        assertTrue(WinterPolicy.mayLeaveToForage(true, true, true, true, 0.5, false, false, false));
        // Cold and full stays in; chilled waits; freezing night allows only starving with empty store.
        assertFalse(WinterPolicy.mayLeaveToForage(false, true, true, true, 0.0, true, true, false));
        assertFalse(WinterPolicy.mayLeaveToForage(false, true, true, false, 0.25, true, true, false));
        assertFalse(WinterPolicy.mayLeaveToForage(false, true, true, false, 0.0, false, true, false));
        assertTrue(WinterPolicy.mayLeaveToForage(false, true, true, false, 0.0, false, true, true));
        assertTrue(WinterPolicy.mayLeaveToForage(false, true, true, false, 0.0, true, true, false));
    }

    @Test
    void coldGrazingAllowsWarmHoursShortDashAndBlocksFullOrNight() {
        assertTrue(WinterPolicy.mayGrazeAt(false, false, 80f, false, 0.5, 40));
        assertFalse(WinterPolicy.mayGrazeAt(true, true, 70f, true, 0.0, 4));
        assertFalse(WinterPolicy.mayGrazeAt(true, true, 45f, false, 0.0, 4));
        assertFalse(WinterPolicy.mayGrazeAt(true, true, 45f, true, 0.0, 20));
        assertTrue(WinterPolicy.mayGrazeAt(true, true, 45f, true, 0.0, 8));
        assertTrue(WinterPolicy.mayGrazeAt(true, true, 12f, false, 0.5, 10));
    }

    @Test
    void stayWantRisesWhenColdAndFullAndSkipsKotatsu() {
        assertEquals(0.0, WinterPolicy.winterStayWant(true, true, true, 0.5, true), 1e-9);
        assertEquals(0.0, WinterPolicy.winterStayWant(false, true, false, 0.5, true), 1e-9);
        assertEquals(40.0, WinterPolicy.winterStayWant(false, false, true, 0.0, true), 1e-9);
        double coldFull = WinterPolicy.winterStayWant(false, true, true, 0.4, true);
        double coldHungry = WinterPolicy.winterStayWant(false, true, true, 0.1, false);
        assertTrue(coldFull > coldHungry && coldFull <= 76.0);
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
