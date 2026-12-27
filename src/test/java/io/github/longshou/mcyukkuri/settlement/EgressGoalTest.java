package io.github.longshou.mcyukkuri.settlement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.settlement.EgressPolicy.StepKind;
import org.junit.jupiter.api.Test;

class EgressGoalTest {
    @Test void choosesDigWhenBodyCanScrapeSoftBlockElseCallsOrWaits() {
        assertEquals(StepKind.DIG, EgressPolicy.chooseAction(true, true, true, false, 20f, 25f));
        assertEquals(StepKind.CALL, EgressPolicy.chooseAction(false, true, true, true, 20f, 25f));
        assertEquals(StepKind.CALL, EgressPolicy.chooseAction(true, false, true, true, 20f, 25f));
        assertEquals(StepKind.CALL, EgressPolicy.chooseAction(true, true, false, true, 20f, 25f));
        assertEquals(StepKind.CALL, EgressPolicy.chooseAction(true, true, false, false, 20f, 15f));
        assertEquals(StepKind.NONE, EgressPolicy.chooseAction(true, true, false, false, 20f, 28f));
        assertEquals(StepKind.NONE, EgressPolicy.chooseAction(true, true, true, true, 20f, 40f));
    }

    @Test void desireRisesWithHungerAndStucknessAndOutweighsUrgentGraze() {
        assertEquals(0.0, EgressPolicy.desire(35f, 200, true));
        double digMild = EgressPolicy.desire(30f, 0, true);
        double digStarving = EgressPolicy.desire(5f, 300, true);
        double callMild = EgressPolicy.desire(30f, 0, false);
        assertTrue(digMild >= 46.0);
        assertTrue(digStarving > digMild);
        assertTrue(digStarving <= 68.0);
        assertTrue(callMild < digMild && callMild >= 40.0);
    }

    @Test void egressRequiresUnreachableOutsideAndEmptySearchOrStuckness() {
        assertFalse(EgressPolicy.shouldAttemptEgress(true, 300, false));
        assertFalse(EgressPolicy.shouldAttemptEgress(false, 40, true));
        assertTrue(EgressPolicy.shouldAttemptEgress(true, 0, true));
        assertTrue(EgressPolicy.shouldAttemptEgress(false, 160, true));
    }
}
