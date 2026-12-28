package io.github.longshou.mcyukkuri.settlement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.settlement.EgressPolicy.StepKind;
import org.junit.jupiter.api.Test;

class EgressGoalTest {
    @Test void choosesDigWhenBodyCanScrapeSoftBlockElseCallsOrWaits() {
        assertEquals(StepKind.DIG, EgressPolicy.chooseAction(true, true, true, false, 20f, 20f));
        assertEquals(StepKind.CALL, EgressPolicy.chooseAction(false, true, true, true, 20f, 20f));
        assertEquals(StepKind.CALL, EgressPolicy.chooseAction(true, false, true, true, 20f, 20f));
        assertEquals(StepKind.CALL, EgressPolicy.chooseAction(true, true, false, true, 20f, 20f));
        assertEquals(StepKind.CALL, EgressPolicy.chooseAction(true, true, false, false, 20f, 10f));
        assertEquals(StepKind.NONE, EgressPolicy.chooseAction(true, true, false, false, 20f, 20f));
        assertEquals(StepKind.NONE, EgressPolicy.chooseAction(true, true, true, true, 20f, 30f));
    }

    @Test void digOutweighsGrazeWhileCallStaysBelowGraze() {
        assertEquals(0.0, EgressPolicy.desire(25f, 200, true));
        double digMild = EgressPolicy.desire(20f, 0, true);
        double digStarving = EgressPolicy.desire(5f, 300, true);
        double callMild = EgressPolicy.desire(20f, 0, false);
        double callStarving = EgressPolicy.desire(0f, 400, false);
        assertTrue(digMild >= 46.0);
        assertTrue(digStarving > digMild);
        assertTrue(digStarving <= 68.0);
        assertTrue(callMild >= 28.0 && callStarving <= 32.0);
    }

    @Test void egressRequiresUnreachableOutsideAndEmptySearchOrStarvingStuckness() {
        assertFalse(EgressPolicy.shouldAttemptEgress(true, 300, 10f, false));
        assertFalse(EgressPolicy.shouldAttemptEgress(false, 200, 20f, true));
        assertFalse(EgressPolicy.shouldAttemptEgress(false, 40, 10f, true));
        assertTrue(EgressPolicy.shouldAttemptEgress(true, 0, 20f, true));
        assertTrue(EgressPolicy.shouldAttemptEgress(false, 160, 10f, true));
    }

    @Test void probeOrderChecksAllCardinalsFirstAndRotatesAcrossCalls() {
        int[] first = EgressPolicy.probeOrder(0, 4);
        int[] next = EgressPolicy.probeOrder(4, 4);
        assertEquals(0, first[0]);
        assertEquals(2, first[1]);
        assertEquals(4, first[2]);
        assertEquals(6, first[3]);
        assertEquals(1, next[0]);
        assertEquals(7, next[3]);
    }
}
