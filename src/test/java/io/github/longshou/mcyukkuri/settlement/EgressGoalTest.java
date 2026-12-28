package io.github.longshou.mcyukkuri.settlement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.settlement.EgressPolicy.StepKind;
import org.junit.jupiter.api.Test;

class EgressGoalTest {
    @Test void prefersWalkableExitThenSoftDigThenCallNeverStone() {
        // Deep cave with walkable ramp/mouth (10d wl01 marisa #250): walk out first even if soft dirt or kin exist.
        assertEquals(StepKind.EXIT, EgressPolicy.chooseAction(true, true, true, true, true, 20f, 15f));
        assertEquals(StepKind.EXIT, EgressPolicy.chooseAction(false, false, true, false, false, 5f, 5f));
        // Soft pit without walkable exit: scrape soft earth.
        assertEquals(StepKind.DIG, EgressPolicy.chooseAction(true, true, false, true, false, 20f, 20f));
        // Stone cave with no exit and no soft earth (wl02 H3 c81ce91c): call for help, never dig stone.
        assertEquals(StepKind.CALL, EgressPolicy.chooseAction(true, true, false, false, true, 20f, 20f));
        assertEquals(StepKind.CALL, EgressPolicy.chooseAction(true, true, false, false, false, 20f, 10f));
        assertEquals(StepKind.CALL, EgressPolicy.chooseAction(false, true, false, true, true, 20f, 20f));
        assertEquals(StepKind.CALL, EgressPolicy.chooseAction(true, false, false, true, true, 20f, 20f));
        assertEquals(StepKind.NONE, EgressPolicy.chooseAction(true, true, false, false, false, 20f, 20f));
        assertEquals(StepKind.NONE, EgressPolicy.chooseAction(true, true, true, true, true, 20f, 30f));
    }

    @Test void exitAndDigOutweighGrazeWhileCallStaysBelowGraze() {
        assertEquals(0.0, EgressPolicy.desire(25f, 200, StepKind.DIG));
        assertEquals(0.0, EgressPolicy.desire(10f, 200, StepKind.NONE));
        double exitMild = EgressPolicy.desire(20f, 0, StepKind.EXIT);
        double digMild = EgressPolicy.desire(20f, 0, StepKind.DIG);
        double digStarving = EgressPolicy.desire(5f, 300, StepKind.DIG);
        double callMild = EgressPolicy.desire(20f, 0, StepKind.CALL);
        double callStarving = EgressPolicy.desire(0f, 400, StepKind.CALL);
        assertTrue(exitMild > digMild && exitMild <= 70.0);
        assertTrue(digMild >= 46.0);
        assertTrue(digStarving > digMild);
        assertTrue(digStarving <= 68.0);
        assertTrue(callMild >= 28.0 && callStarving <= 32.0);
    }

    @Test void egressRequiresSurfaceProbeAndEmptySearchOrStarvingStuckness() {
        assertFalse(EgressPolicy.shouldAttemptEgress(true, 300, 10f, false));
        assertFalse(EgressPolicy.shouldAttemptEgress(false, 200, 20f, true));
        assertFalse(EgressPolicy.shouldAttemptEgress(false, 40, 10f, true));
        assertTrue(EgressPolicy.shouldAttemptEgress(true, 0, 20f, true));
        assertTrue(EgressPolicy.shouldAttemptEgress(false, 160, 10f, true));
        assertTrue(EgressPolicy.MAX_SURFACE_DELTA_Y >= 13, "must detect y=60 cave below y=73 surface");
        assertEquals(3, EgressPolicy.MAX_DIG_DELTA_Y);
    }

    @Test void repeatedCallsStopAndDesperateWalkersMayCrossGroupPits() {
        assertTrue(EgressPolicy.canCall(0));
        assertTrue(EgressPolicy.canCall(EgressPolicy.MAX_CALLS_WITHOUT_WAY - 1));
        assertFalse(EgressPolicy.canCall(EgressPolicy.MAX_CALLS_WITHOUT_WAY));
        assertFalse(EgressPolicy.crossPit(40f, false));
        assertFalse(EgressPolicy.crossPit(40f, true));
        assertFalse(EgressPolicy.crossPit(25f, false));
        assertTrue(EgressPolicy.crossPit(25f, true));
        assertTrue(EgressPolicy.crossPit(10f, false));
    }
}
