package io.github.longshou.mcyukkuri.family;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class StemImprintMathTest {
    private static StemImprintMath.Input base() {
        return new StemImprintMath.Input(
                true, 0, true, true, true, true,
                true, true,
                0.85, 0.10, 0.65, 0.75,
                85, 0, false);
    }

    @Test void warmWellFedSameSpeciesAccepts() {
        var decision = StemImprintMath.evaluate(base());
        assertTrue(decision.accepted(), decision.toString());
        assertEquals("accept", decision.reason());
    }

    @Test void coldSelfishAdultRefuses() {
        var decision = StemImprintMath.evaluate(new StemImprintMath.Input(
                true, 0, true, true, true, true,
                true, true,
                0.05, 0.90, 0.10, 0.10,
                85, 0, false));
        assertFalse(decision.accepted());
        assertEquals("cold", decision.reason());
    }

    @Test void hungryAndBurdenedAdultRefuses() {
        var decision = StemImprintMath.evaluate(new StemImprintMath.Input(
                true, 2, true, true, true, true,
                true, true,
                0.55, 0.45, 0.50, 0.50,
                15, 10, false));
        assertFalse(decision.accepted());
        assertTrue(decision.reason().equals("hungry") || decision.reason().equals("busy_children"), decision.reason());
    }

    @Test void kinshipOfKindSwingsBorderlineAdult() {
        var same = StemImprintMath.evaluate(new StemImprintMath.Input(
                true, 0, true, true, true, true,
                true, true,
                0.58, 0.42, 0.50, 0.50,
                80, 0, false));
        var diff = StemImprintMath.evaluate(new StemImprintMath.Input(
                true, 0, true, true, true, true,
                false, true,
                0.58, 0.42, 0.50, 0.50,
                80, 0, false));
        assertTrue(same.accepted(), same.toString());
        assertFalse(diff.accepted(), diff.toString());
        assertTrue(same.score() > diff.score());
    }

    @Test void hardGatesEnforceFosterRules() {
        var sleeping = StemImprintMath.evaluate(new StemImprintMath.Input(false, 0, true, true, true, true, true, true, 1, 0, 1, 1, 100, 0, false));
        var maxKids = StemImprintMath.evaluate(new StemImprintMath.Input(true, 3, true, true, true, true, true, true, 1, 0, 1, 1, 100, 0, false));
        var aquatic = StemImprintMath.evaluate(new StemImprintMath.Input(true, 0, false, true, true, true, true, true, 1, 0, 1, 1, 100, 0, false));
        var predator = StemImprintMath.evaluate(new StemImprintMath.Input(true, 0, true, false, true, true, false, false, 1, 0, 1, 1, 100, 0, false));
        var noRoom = StemImprintMath.evaluate(new StemImprintMath.Input(true, 0, true, true, false, true, true, true, 1, 0, 1, 1, 100, 0, false));
        var noRecognition = StemImprintMath.evaluate(new StemImprintMath.Input(true, 0, true, true, true, false, true, true, 1, 0, 1, 1, 100, 0, false));
        assertEquals("sleeping", sleeping.reason());
        assertEquals("max_dependents", maxKids.reason());
        assertEquals("aquatic_mismatch", aquatic.reason());
        assertEquals("kind_mismatch", predator.reason());
        assertEquals("no_room", noRoom.reason());
        assertEquals("no_recognition", noRecognition.reason());
    }
}
