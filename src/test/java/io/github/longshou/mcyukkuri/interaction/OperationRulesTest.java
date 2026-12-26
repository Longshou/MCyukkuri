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

    @Test void contactHandlingPreservesDrugSleep() {
        assertFalse(OperationRules.interruptsLifeOnContact(true));
        assertTrue(OperationRules.interruptsLifeOnContact(false));
    }
}
