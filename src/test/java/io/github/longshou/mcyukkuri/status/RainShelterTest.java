package io.github.longshou.mcyukkuri.status;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class RainShelterTest {
    @Test void toleranceIsAnIntervalShiftedByBoldnessAndIntelligence() {
        assertEquals(.5f, RainShelter.tolerance(20, 20), 1e-6);
        assertEquals(5.5f, RainShelter.tolerance(80, 20), 1e-6);
        assertTrue(RainShelter.tolerance(20, 50) < RainShelter.tolerance(50, 50));
        assertTrue(RainShelter.tolerance(50, 50) < RainShelter.tolerance(80, 50));
        assertTrue(RainShelter.tolerance(80, 80) < RainShelter.tolerance(80, 20));
    }

    @Test void presentationIsTheSharedRainRun() {
        assertEquals("endure", RainShelter.face(true, 75, false), "a bold adult tenses against the rain, never a calm face");
        assertEquals("confused_small", RainShelter.face(true, 50, false), "an ordinary adult looks worried");
        assertEquals("afraid", RainShelter.face(true, 20, false), "a timid body is afraid");
        assertEquals("afraid", RainShelter.face(false, 90, false), "a young body is afraid in the rain");
        assertEquals("rain_run", RainShelter.line());
    }
}
