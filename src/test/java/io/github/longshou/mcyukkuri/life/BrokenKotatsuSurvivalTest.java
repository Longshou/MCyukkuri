package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.rare.KotatsuRules;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** A broken table's owner in a snowy plains winter, by the production rules of chill, exposure and stiffening (default config). */
class BrokenKotatsuSurvivalTest {
    private static final double DAY = -.8, NIGHT = -1.15, ROOFED_NIGHT = -.95, COLD = .2, NEST = 1.0, HUDDLE = .25;

    private static double felt(double ambient, double nest, double fireAt, double huddle) {
        double fire = fireAt > 0 ? ThermalComfort.radiantWarmth(2.2, fireAt * fireAt, 0, 2) : 0;
        return ambient + nest + fire + huddle - KotatsuRules.chill(KotatsuRules.BROKEN_CHILL, nest + fire + huddle);
    }

    /** Ticks until a grown, fed body freezes to death in a place of this felt temperature, or -1 when the cold never stiffens it. */
    private static int diesAfter(double felt) {
        if (felt > 0) return -1;
        double chilling = ThermalComfort.exposureRate(felt, COLD, 1) * KotatsuRules.BROKEN_EXPOSURE;
        int stiffens = (int) Math.ceil(2400 / chilling);
        return stiffens + ColdStiffness.windowTicks(2400, ColdStiffness.windowShare(.75, 80, 1, 1), 1, COLD - felt);
    }

    @Test void aloneInTheSnowItDiesInAboutTwoMinutes() {
        assertEquals(2329, diesAfter(felt(DAY, 0, 0, 0)), 30);
        assertEquals(1860, diesAfter(felt(NIGHT, 0, 0, 0)), 30);
    }

    @Test void aFireOrAWarmNestWithOthersSavesIt() {
        assertTrue(felt(DAY, 0, 3, 0) >= COLD);
        assertTrue(felt(NIGHT, 0, 2, 0) >= COLD);
        assertTrue(felt(DAY, NEST, 0, 0) >= COLD - 1e-9);
        assertEquals(-1, diesAfter(felt(ROOFED_NIGHT, NEST, 0, 0)));
        assertTrue(felt(ROOFED_NIGHT, NEST, 0, HUDDLE) >= COLD);
    }

    @Test void aNewTableSavesItByDayAndByNight() {
        for (double ambient : new double[]{DAY, NIGHT}) {
            double heat = Math.min(KotatsuRules.output(true, .8 - ambient, 1), .8 - ambient);
            assertTrue(ambient + heat >= COLD);
        }
    }
}
