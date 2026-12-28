package io.github.longshou.mcyukkuri.interaction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class OperationRulesTest {
    @Test void restrainedHoldsResistFrightAndStrayDamageWhileUnheldPosesBreak() {
        assertTrue(OperationRules.keptThroughInterrupt(true));
        assertFalse(OperationRules.keptThroughInterrupt(false));
    }

    @Test void pinnedBodiesKeepTableOwnershipConsistent() {
        assertFalse(OperationRules.autoUnstraps(true));
        assertTrue(OperationRules.autoUnstraps(false));
        assertFalse(OperationRules.allowsManualTableUnstrap(true));
        assertTrue(OperationRules.allowsManualTableUnstrap(false));
    }

    @Test void aBodyInAStrangeHandNeverFallsSilentWhileItIsHeld() {
        int last = 0, longest = 0;
        for (int tick = 1; tick <= 6000; tick++) {
            int beat = OperationRules.liftBeat(tick);
            assertTrue(beat >= 0 && beat <= 3, tick + " gives beat " + beat);
            if (beat == 0) continue;
            longest = Math.max(longest, tick - last);
            last = tick;
        }
        assertTrue(longest <= 120, "silent for " + longest + " ticks");
        assertTrue(OperationRules.liftBeat(45) == 1 && OperationRules.liftBeat(95) == 2 && OperationRules.liftBeat(135) == 3);
    }

    @Test void liftedSheFirstFliesAboutTwoSecondsAndLessWhenSheKnowsItAlready() {
        assertEquals(40, OperationRules.skyTicks(-1, 50, 50));
        assertTrue(OperationRules.skyTicks(-1, 0, 50) > OperationRules.skyTicks(-1, 100, 50), "a cool head collects itself sooner");
        int atOnce = OperationRules.skyTicks(0, 50, 50), later = OperationRules.skyTicks(900, 50, 50), longAfter = OperationRules.skyTicks(100_000, 50, 50);
        assertTrue(atOnce > 0 && atOnce < later && later < longAfter && longAfter == 40);
        assertTrue(OperationRules.skyTicks(900, 50, 100) < OperationRules.skyTicks(900, 50, 0), "a clever one remembers longer");
    }

    @Test void contactHandlingPreservesDrugSleep() {
        assertFalse(OperationRules.interruptsLifeOnContact(true));
        assertTrue(OperationRules.interruptsLifeOnContact(false));
    }

    @Test void aHandStartsAndEndsSoftlyAndHoldsFastAfterwards() {
        double left = 1, slowest = 1, quickest = 0, first = 0, last = 0;
        for (int tick = 1; tick <= 9; tick++) {
            double step = left * OperationRules.glide(tick, 9);
            assertTrue(step > 0, "keeps moving at tick " + tick);
            left -= step;
            quickest = Math.max(quickest, step);
            if (tick == 1) first = step;
            if (tick == 9) last = step;
        }
        assertEquals(0, left, 1e-9);
        assertTrue(first < quickest / 3 && last < quickest / 3, "soft at both ends");
        assertEquals(1, OperationRules.glide(30, 9));
    }
}
