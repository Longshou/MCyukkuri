package io.github.longshou.mcyukkuri.entity.presentation;

import io.github.longshou.mcyukkuri.social.Temperament;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WaitImpatienceRuleTest {
    @Test
    void triggerTickScalesMonotonicallyWithPatience() {
        int budget = 200;
        int impatient = WaitImpatienceRule.triggerTick(0.0, budget);
        int average = WaitImpatienceRule.triggerTick(0.5, budget);
        int patient = WaitImpatienceRule.triggerTick(1.0, budget);
        assertEquals(100, impatient);
        assertEquals(125, average);
        assertEquals(150, patient);
        assertTrue(impatient < average && average < patient);
        assertEquals(30, WaitImpatienceRule.triggerTick(0.0, 60));
        assertTrue(WaitImpatienceRule.triggerTick(0.0, 1) >= 1);
    }

    @Test
    void sharpnessVariesAcrossPatienceBands() {
        assertEquals("impatient", WaitImpatienceRule.band(0.0));
        assertEquals("restless", WaitImpatienceRule.band(0.5));
        assertEquals("patient", WaitImpatienceRule.band(1.0));

        // Boundary checks at LOW35 / TOP35.
        assertEquals("restless", WaitImpatienceRule.band(Temperament.LOW35));
        assertEquals("patient", WaitImpatienceRule.band(Temperament.TOP35));
    }
}
