package io.github.longshou.mcyukkuri.body;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MoldContagionTest {
    @Test void gainUsesVisibleTierAndSkinHygiene() {
        int[] base = {0, 1, 2, 3, 3};
        for (int tier = 0; tier < base.length; tier++) {
            assertEquals(base[tier] * 3, MoldContagion.gain(tier, 39));
            assertEquals(base[tier] * 2, MoldContagion.gain(tier, 40));
            assertEquals(base[tier] * 2, MoldContagion.gain(tier, 69));
            assertEquals(base[tier], MoldContagion.gain(tier, 70));
        }
    }

    @Test void continuousContactTakesMinutes() {
        assertEquals(180, secondsUntilCaught(2, 85));
        assertEquals(90, secondsUntilCaught(2, 50));
        assertEquals(60, secondsUntilCaught(2, 30));
        assertEquals(40, secondsUntilCaught(3, 30));
        assertEquals(360, secondsUntilCaught(1, 85));
    }

    private int secondsUntilCaught(int tier, int hygiene) {
        int exposure = 0, samples = 0;
        while (exposure < MoldContagion.THRESHOLD) {
            exposure = MoldContagion.next(exposure, MoldContagion.gain(tier, hygiene));
            samples++;
        }
        return samples * MoldContagion.SAMPLE / 20;
    }

    @Test void separationLosesOneSampleWithoutGoingNegative() {
        assertEquals(3, MoldContagion.next(4, 0));
        assertEquals(0, MoldContagion.next(0, 0));
    }

    @Test void dirtySkinDriesSlowerAndKeepsMoreWetnessAfterShake() {
        assertEquals(3.0f, MoldContagion.dryRate(70), 1e-4f);
        assertEquals(3.0f, MoldContagion.dryRate(100), 1e-4f);
        assertTrue(MoldContagion.dryRate(30) < MoldContagion.dryRate(50));
        assertTrue(MoldContagion.dryRate(10) < 0.7f);
        assertEquals(0.18f, MoldContagion.dryRate(0), 1e-4f);

        assertEquals(0.50f, MoldContagion.shakeKeep(70), 1e-4f);
        assertEquals(0.85f, MoldContagion.shakeKeep(0), 1e-4f);
        assertTrue(MoldContagion.shakeKeep(20) > MoldContagion.shakeKeep(50));

        // Clean body shaken at wetness=59 drops below 40 immediately; filthy body (hygiene=0) stays >40 past 60s -> rare wild mold.
        float cleanAfter = 59f * MoldContagion.shakeKeep(80);
        float filthyAfter = 59f * MoldContagion.shakeKeep(0);
        assertTrue(cleanAfter < 40f);
        assertTrue((filthyAfter - 40f) / MoldContagion.dryRate(0) >= 55f);
    }
}
