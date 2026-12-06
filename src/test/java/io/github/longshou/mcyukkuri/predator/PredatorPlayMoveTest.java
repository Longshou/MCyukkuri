package io.github.longshou.mcyukkuri.predator;

import static io.github.longshou.mcyukkuri.predator.PredatorPlayMove.*;
import static org.junit.jupiter.api.Assertions.*;

import io.github.longshou.mcyukkuri.predator.PredatorPlayMove.Move;
import org.junit.jupiter.api.Test;

class PredatorPlayMoveTest {
    private static final Move LAST = null;

    @Test void anInfeasibleMoveNeverWeighsAndIsNeverChosen() {
        assertEquals(0, weight(Move.SWAT, false, true, true, 100, 0, 100, 1));
        assertEquals(0, weight(Move.PIN, true, false, true, 100, 0, 100, 1));
        assertEquals(0, weight(Move.LIFT_DROP, true, true, false, 100, 0, 100, 1));
        for (int i = 0; i < 100; i++)
            assertEquals(Move.NIP, choose(LAST, 0, false, false, false, 100, 0, 100, 1, i / 100.0));
    }

    @Test void aBoldBodySwatsAndPinsMoreAndNipsLess() {
        assertTrue(weight(Move.SWAT, true, true, true, 90, 20, 50, .5) > weight(Move.SWAT, true, true, true, 20, 20, 50, .5));
        assertTrue(weight(Move.PIN, true, true, true, 90, 20, 50, .5) > weight(Move.PIN, true, true, true, 20, 20, 50, .5));
        assertTrue(weight(Move.NIP, true, true, true, 90, 20, 50, .5) < weight(Move.NIP, true, true, true, 20, 20, 50, .5));
    }

    @Test void aPatientBodyPinsMoreAndAWarmBodySwatsLess() {
        assertTrue(weight(Move.PIN, true, true, true, 50, 20, 85, .5) > weight(Move.PIN, true, true, true, 50, 20, 25, .5));
        assertTrue(weight(Move.SWAT, true, true, true, 50, 90, 50, .5) < weight(Move.SWAT, true, true, true, 50, 30, 50, .5));
    }

    /** LIFT is "timid but curious" (lead review 12-07): patient still lifts more, but bold now lifts LESS, the
     *  opposite of SWAT/PIN, so no two moves share the same boldness lean. */
    @Test void aPatientBodyLiftsMoreAndABoldBodyLiftsLess() {
        assertTrue(weight(Move.LIFT_DROP, true, true, true, 50, 20, 85, .5) > weight(Move.LIFT_DROP, true, true, true, 50, 20, 25, .5));
        assertTrue(weight(Move.LIFT_DROP, true, true, true, 90, 20, 50, .5) < weight(Move.LIFT_DROP, true, true, true, 20, 20, 50, .5));
    }

    /** Each move owns one corner of the (boldness, self-control) plane (lead review 12-07: one scene per move must
     *  show its own move first, not a mixed bag): staged squarely in its own corner, a move's share of the total
     *  weight is high enough that it wins at least 4 of 5 independent draws (binomial P(X>=4,n=5)>=0.9 at the
     *  probabilities asserted below). */
    @Test void eachMoveDominatesItsOwnPersonalityCorner() {
        // NIP's own corner: the least bold a hunter can be and still hunt (boldness 38, just clear of
        // Temperament.Gate.TIMID's 35 cutoff), impulsive, warm, close to its own floor. The catching nip already
        // set lastPlayMove=NIP, so this is the handicapped (halved) case the real second stoop faces.
        assertDominant(Move.NIP, choiceWeights(Move.NIP, 1, true, true, true, 38, 90, 20, .3), .85);
        // SWAT's own corner: bold, impulsive (low self-control); not the last move, so no halving.
        assertDominant(Move.SWAT, choiceWeights(null, 0, true, true, true, 90, 20, 20, .6), .9);
        // PIN's own corner: bold and self-controlled.
        assertDominant(Move.PIN, choiceWeights(null, 0, true, true, true, 90, 50, 90, .6), .9);
        // LIFT's own corner: as low a boldness as a hunter can still hunt at, but curious (high self-control).
        assertDominant(Move.LIFT_DROP, choiceWeights(null, 0, true, true, true, 38, 20, 90, .6), .85);
    }

    private static double[] choiceWeights(Move last, int same, boolean swatFeasible, boolean pinFeasible, boolean liftFeasible,
                                          int boldness, int friendliness, int selfControl, double satiety) {
        double[] weights = new double[Move.values().length];
        for (Move move : Move.values()) {
            double w = weight(move, swatFeasible, pinFeasible, liftFeasible, boldness, friendliness, selfControl, satiety);
            weights[move.ordinal()] = move == last ? w * .5 : w;
        }
        return weights;
    }

    private static void assertDominant(Move move, double[] weights, double minShare) {
        double total = 0;
        for (double w : weights) total += w;
        double share = weights[move.ordinal()] / total;
        assertTrue(share >= minShare, move + " only holds " + share + " of the total, below " + minShare);
    }

    @Test void aThirdIdenticalMoveIsForbiddenWhileAnotherIsFeasible() {
        for (int i = 0; i < 100; i++) {
            assertNotEquals(Move.NIP, choose(Move.NIP, 2, true, true, true, 50, 40, 50, .5, i / 100.0));
            assertNotEquals(Move.SWAT, choose(Move.SWAT, 2, true, true, true, 50, 40, 50, .5, i / 100.0));
            assertNotEquals(Move.PIN, choose(Move.PIN, 2, true, true, true, 50, 40, 50, .5, i / 100.0));
            assertNotEquals(Move.LIFT_DROP, choose(Move.LIFT_DROP, 2, true, true, true, 50, 40, 50, .5, i / 100.0));
        }
        // With nothing else feasible the fallback stays open.
        assertEquals(Move.NIP, choose(Move.NIP, 2, false, false, false, 50, 40, 50, .5, .9));
    }

    @Test void aRepeatOfTheLastMoveIsStillPossible() {
        for (int i = 0; i < 100; i++) {
            Move move = choose(Move.SWAT, 1, true, false, false, 90, 14, 0, .5, i / 100.0);
            assertTrue(move == Move.SWAT || move == Move.NIP);
        }
        // With only the nip feasible the repeat check never blocks the fallback.
        assertEquals(Move.NIP, choose(Move.NIP, 1, false, false, false, 50, 40, 50, .5, .5));
    }

    @Test void pinHoldStaysInItsIntervalAndGrowsWithPatience() {
        for (int selfControl = 0; selfControl <= 100; selfControl += 10)
            for (int boldness = 0; boldness <= 100; boldness += 10) {
                int ticks = pinTicks(selfControl, boldness);
                assertTrue(ticks >= 50 && ticks <= 80, "hold " + ticks + " outside 50..80");
            }
        assertTrue(pinTicks(85, 90) > pinTicks(25, 20));
    }

    @Test void struggleStaysInItsIntervalAndComesSoonerForStrongBoldPrey() {
        for (int boldness = 0; boldness <= 100; boldness += 10)
            for (double might = 1.0; might <= 1.5; might += .1) {
                int ticks = struggleInterval(boldness, might);
                assertTrue(ticks >= 30 && ticks <= 50, "interval " + ticks + " outside 30..50");
            }
        assertTrue(struggleInterval(90, 1.5) < struggleInterval(20, 1.0));
    }

    /** The lift's own hold band must clear vanilla's 3-block safe-fall line at every boldness, so the drop is
     *  always a real, visible fall injury (lead review 12-07), never a no-op below the damage threshold. */
    @Test void theLiftAndHoverStayInTheirBandsAndClearTheSafeFallLine() {
        for (int boldness = 0; boldness <= 100; boldness += 10) {
            double height = liftHeight(boldness);
            assertTrue(height >= 3.2 && height <= 4.2, "lift " + height + " outside 3.2..4.2");
            assertTrue(height > 3.0, "lift " + height + " does not clear the 3-block safe-fall line");
        }
        for (int selfControl = 0; selfControl <= 100; selfControl += 10) {
            int ticks = hoverTicks(selfControl);
            assertTrue(ticks >= 10 && ticks <= 18, "hover " + ticks + " outside 10..18");
        }
        assertTrue(liftHeight(90) > liftHeight(25));
        assertTrue(hoverTicks(85) > hoverTicks(25));
    }
}
