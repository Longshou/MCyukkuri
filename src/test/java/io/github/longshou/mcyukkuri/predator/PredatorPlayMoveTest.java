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

    @Test void aPatientBoldBodyLiftsMoreAndAWarmBodyLiftsLess() {
        assertTrue(weight(Move.LIFT_DROP, true, true, true, 50, 20, 85, .5) > weight(Move.LIFT_DROP, true, true, true, 50, 20, 25, .5));
        assertTrue(weight(Move.LIFT_DROP, true, true, true, 90, 20, 50, .5) > weight(Move.LIFT_DROP, true, true, true, 20, 20, 50, .5));
        assertTrue(weight(Move.LIFT_DROP, true, true, true, 50, 90, 50, .5) < weight(Move.LIFT_DROP, true, true, true, 50, 30, 50, .5));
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

    @Test void theLiftAndHoverStayInTheirBandsAndFollowThePersonality() {
        for (int boldness = 0; boldness <= 100; boldness += 10) {
            double height = liftHeight(boldness);
            assertTrue(height >= 2.0 && height <= 2.8, "lift " + height + " outside 2.0..2.8");
        }
        for (int selfControl = 0; selfControl <= 100; selfControl += 10) {
            int ticks = hoverTicks(selfControl);
            assertTrue(ticks >= 10 && ticks <= 18, "hover " + ticks + " outside 10..18");
        }
        assertTrue(liftHeight(90) > liftHeight(25));
        assertTrue(hoverTicks(85) > hoverTicks(25));
    }
}
