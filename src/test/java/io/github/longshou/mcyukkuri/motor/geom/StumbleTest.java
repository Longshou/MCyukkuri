package io.github.longshou.mcyukkuri.motor.geom;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Arrays;
import org.junit.jupiter.api.Test;

class StumbleTest {
    @Test
    void everyStepIsShorterUntilTheFootingHolds() {
        assertArrayEquals(new double[]{.8, .6, .4, .2}, Stumble.steps(.8, .2), 1E-9);
        assertEquals(0, Stumble.steps(0, .2).length);
        assertEquals(1, Stumble.steps(.1, .2).length);
    }

    @Test
    void aHarderShoveAndAWorseFootingThrowFarther() {
        double steady = Arrays.stream(Stumble.steps(.6, .2)).sum();
        assertTrue(Arrays.stream(Stumble.steps(.8, .2)).sum() > steady);
        assertTrue(Arrays.stream(Stumble.steps(.6, .1)).sum() > steady);
    }

    @Test
    void aLightShoveNeverFellsAndAWildOneAlwaysDoes() {
        assertEquals(0, Stumble.fall(.36, .2));
        assertTrue(Stumble.fall(.8, .2) > 0 && Stumble.fall(.8, .2) < 1);
        assertEquals(1, Stumble.fall(1.2, .2));
    }

    @Test
    void aStepCoversItsWholeLength() {
        assertEquals(0, Stumble.stride(0), 1E-9);
        assertEquals(1, Stumble.stride(1), 1E-9);
    }
}
