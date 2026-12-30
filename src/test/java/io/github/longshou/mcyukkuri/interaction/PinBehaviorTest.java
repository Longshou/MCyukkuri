package io.github.longshou.mcyukkuri.interaction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import java.util.List;
import org.junit.jupiter.api.Test;

final class PinBehaviorTest {
    @Test void weakOrExhaustedPinnedBodyDoesNotStruggle() {
        for (int t = 0; t < 200; t++) {
            assertFalse(PinBehavior.struggling(t, 80, 20, 80, true), "weak body must droop rather than thrash");
            assertFalse(PinBehavior.struggling(t, 80, 20, 10, false), "exhausted body must droop rather than thrash");
        }
        assertFalse(PinBehavior.struggling(-1, 80, 20, 80, false));
    }

    @Test void pinnedStruggleIsCyclicAndScaledByTemperament() {
        int boldTicks = 0, timidTicks = 0;
        for (int t = 0; t < 400; t++) {
            if (PinBehavior.struggling(t, 90, 10, 80, false)) boldTicks++;
            if (PinBehavior.struggling(t, 10, 90, 80, false)) timidTicks++;
        }
        assertTrue(boldTicks > 0 && boldTicks < 400, "bold body must alternate struggle and rest: " + boldTicks);
        assertTrue(timidTicks > 0 && timidTicks < 400, "timid body must alternate struggle and rest: " + timidTicks);
        assertTrue(boldTicks > timidTicks, "bolder, less self-controlled body struggles more often: " + boldTicks + " vs " + timidTicks);
    }

    @Test void extractionReactsByNumbersAcrossPainWaryAndRelief() {
        var hurt = PinBehavior.extract(new PinBehavior.Stats(0.35f, 70f, 20f, 10f, 40, 30, false, 120));
        assertEquals(PinBehavior.Kind.PAIN, hurt.kind());
        assertEquals("cry", hurt.face());
        assertEquals("wounded_pin", hurt.line());
        assertEquals(0f, hurt.relief());

        var stoicHurt = PinBehavior.extract(new PinBehavior.Stats(0.4f, 60f, 10f, 20f, 50, 80, false, 120));
        assertEquals(PinBehavior.Kind.PAIN, stoicHurt.kind());
        assertEquals("teary_pant", stoicHurt.face());

        var fearful = PinBehavior.extract(new PinBehavior.Stats(0.9f, 75f, 70f, -10f, 40, 50, false, 200));
        assertEquals(PinBehavior.Kind.WARY, fearful.kind());
        assertEquals("teary_frown", fearful.face());
        assertEquals("afraid_human", fearful.line());
        assertEquals("tremble", fearful.clip());
        assertEquals(0f, fearful.relief());

        var trusted = PinBehavior.extract(new PinBehavior.Stats(0.9f, 45f, 10f, 60f, 60, 60, false, 100));
        assertEquals(PinBehavior.Kind.RELIEF, trusted.kind());
        assertEquals("teary_smile", trusted.face());
        assertEquals("", trusted.line());
        assertTrue(trusted.relief() >= 4f && trusted.relief() <= 8f, "relief in [4, 8]: " + trusted.relief());

        var neutralRelief = PinBehavior.extract(new PinBehavior.Stats(0.9f, 40f, 15f, 0f, 60, 60, false, 100));
        assertEquals(PinBehavior.Kind.RELIEF, neutralRelief.kind());
        assertEquals("side_teary", neutralRelief.face());
        assertTrue(neutralRelief.relief() >= 4f);

        for (var outcome : List.of(hurt, stoicHurt, fearful, trusted, neutralRelief)) {
            assertNotEquals("squeezed_frown", outcome.face(), "never force the restraint-frame face");
            assertNotEquals(FaceRules.Mood.NEUTRAL, FaceRules.Mood.of(outcome.face()), "face must exist in FaceRules.Mood: " + outcome.face());
        }
    }
}
