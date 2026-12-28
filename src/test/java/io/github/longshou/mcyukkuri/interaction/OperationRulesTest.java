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
}
