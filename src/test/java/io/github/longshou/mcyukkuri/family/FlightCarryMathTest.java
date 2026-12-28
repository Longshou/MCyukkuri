package io.github.longshou.mcyukkuri.family;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FlightCarryMathTest {
    @Test void ordinaryStruckParentGathersYoungNearby() {
        // Reproduces WL-01 failure case: struck parent with fit young 1.3-2.9 blocks away and attacker at 2 blocks.
        var near = FlightCarryMath.weighGather(new FlightCarryMath.Inputs(
                55, 70, 50, 1.3, 2.0, false, true, 0.7f, false, 15));
        var mid = FlightCarryMath.weighGather(new FlightCarryMath.Inputs(
                55, 70, 50, 2.9, 2.0, false, true, 0.7f, false, 15));
        assertTrue(near.gather(), "ordinary parent must grab young 1.3m away, score=" + near.score());
        assertTrue(mid.gather(), "ordinary parent must grab young 2.9m away, score=" + mid.score());
        assertTrue(near.patience() >= 65L, "dash patience must let the pickup finish");
    }

    @Test void coldTerrifiedParentWithChildBehindAttackerFleesAlone() {
        var choice = FlightCarryMath.weighGather(new FlightCarryMath.Inputs(
                10, 15, 95, 4.5, 1.5, true, false, 1.0f, false, 10));
        assertFalse(choice.gather(), "cold terrified parent with child behind attacker leaves it, score=" + choice.score());
        assertEquals(0L, choice.patience());
    }

    @Test void geometryClassifiesBehindAndFlightWay() {
        // Parent at (0,0), child at (4,0), danger at (2,0.5) -> danger lies between parent and child.
        assertTrue(FlightCarryMath.childBehindDanger(0, 0, 4, 0, 2, 0.5));
        assertFalse(FlightCarryMath.childBehindDanger(0, 0, 4, 0, -3, 0));
        // Danger behind parent at (-3,0), child ahead at (4,0) -> child lies on the flight way.
        assertTrue(FlightCarryMath.onFlightWay(0, 0, 4, 0, -3, 0));
        assertFalse(FlightCarryMath.onFlightWay(0, 0, -4, 0, -3, 0));
    }

    @Test void candidateOrderSplitsTwoParentsAndFavorsBabies() {
        assertTrue(FlightCarryMath.candidateOrder(1.5, false) < FlightCarryMath.candidateOrder(4.0, false));
        assertTrue(FlightCarryMath.candidateOrder(2.0, true) < FlightCarryMath.candidateOrder(2.5, false));
    }

    @Test void escortPaceEasesWhenRunnerFallsBehind() {
        assertEquals(1.25, FlightCarryMath.escortPace(1.25, 2.0, 0.7), 1e-4);
        assertTrue(FlightCarryMath.escortPace(1.25, 5.5, 0.7) < 1.25);
        assertTrue(FlightCarryMath.escortPace(1.25, 8.0, 0.7) < FlightCarryMath.escortPace(1.25, 5.5, 0.7));
    }

    @Test void rainCoverRefusalNeverDropsYoungInOpenRain() {
        assertEquals(FlightCarryMath.RainCoverStep.SET_DOWN,
                FlightCarryMath.rainCoverStep(true, false, false, false), "arrival sets young down");
        assertEquals(FlightCarryMath.RainCoverStep.KEEP_GOING,
                FlightCarryMath.rainCoverStep(false, true, false, false), "running walk keeps going");
        assertEquals(FlightCarryMath.RainCoverStep.KEEP_GOING,
                FlightCarryMath.rainCoverStep(false, false, true, false), "busy motor waits instead of dropping young");
        assertEquals(FlightCarryMath.RainCoverStep.KEEP_GOING,
                FlightCarryMath.rainCoverStep(false, false, false, false), "missing refusal (not deciding) retries instead of dropping young");
        assertEquals(FlightCarryMath.RainCoverStep.FALL_BACK_HOME,
                FlightCarryMath.rainCoverStep(false, false, false, true), "blocked or incapable refusal falls back to walking home");
    }
}
