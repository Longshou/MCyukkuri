package io.github.longshou.mcyukkuri.family;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class IndependenceRulesTest {
    @Test void departDesireGrowsWithDaysCrowdingAndQuarrelsAndShrinksWithAttachment() {
        double freshNeutral = IndependenceRules.departDesire(0, false, 0, 20);
        double aged3d = IndependenceRules.departDesire(3 * 24000L, false, 0, 20);
        double crowded = IndependenceRules.departDesire(0, true, 0, 20);
        double quarrelled = IndependenceRules.departDesire(0, false, 2, 20);
        double attached = IndependenceRules.departDesire(0, false, 0, 90);
        assertEquals(55.0, freshNeutral, 1e-6);
        assertTrue(aged3d > freshNeutral);
        assertEquals(67.0, aged3d, 1e-6);
        assertEquals(63.0, crowded, 1e-6);
        assertEquals(65.0, quarrelled, 1e-6);
        assertEquals(43.0, attached, 1e-6);
        assertEquals(82.0, IndependenceRules.departDesire(20 * 24000L, true, 8, 0), 1e-6);
        assertEquals(43.0, IndependenceRules.departDesire(0, false, 0, 100), 1e-6);
    }
}
