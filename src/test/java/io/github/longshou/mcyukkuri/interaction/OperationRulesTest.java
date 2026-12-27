package io.github.longshou.mcyukkuri.interaction;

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

    @Test void contactHandlingPreservesDrugSleep() {
        assertFalse(OperationRules.interruptsLifeOnContact(true));
        assertTrue(OperationRules.interruptsLifeOnContact(false));
    }
}
