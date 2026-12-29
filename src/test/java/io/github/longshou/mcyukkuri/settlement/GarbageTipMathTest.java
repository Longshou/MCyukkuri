package io.github.longshou.mcyukkuri.settlement;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class GarbageTipMathTest {
    @Test void repeatedRamsLowerHeavyBinResistanceUntilAdultTipsIt() {
        double base = GarbageTipMath.effectiveResist(20, 0);
        assertEquals(2.0, base, 1e-6);
        double impulse = 0;
        boolean tipped = false;
        int rams = 0;
        while (rams < GarbageTipMath.MAX_RAMS && !tipped) {
            double decayed = GarbageTipMath.remainingImpulse(impulse, 30);
            double resist = GarbageTipMath.effectiveResist(20, decayed);
            double push = 1.0;
            if (push >= resist) tipped = true;
            else impulse = decayed + push;
            rams++;
        }
        assertTrue(tipped, "an average adult stray rocks down a load=20 bin by repeated rams");
        assertTrue(rams >= 2 && rams <= 5);
    }

    @Test void twoStraysTipHeavyBinSoonerWhileBabyCannotTipEvenEmptyBin() {
        double afterTwo = GarbageTipMath.remainingImpulse(1.0, 20) + 1.0;
        double resistTwo = GarbageTipMath.effectiveResist(20, afterTwo);
        assertTrue(resistTwo < 1.2, "two adult rams drop load=20 resistance sharply");
        assertTrue(GarbageTipMath.effectiveResist(20, 4.0) >= GarbageTipMath.MIN_RESIST);
        assertTrue(0.35 < GarbageTipMath.effectiveResist(20, 4.0), "a tiny weak body still cannot topple a full bin");
        // Simulate a bold baby (mass=0.25, bold=100 -> push=0.375) ramming an empty bin (load=0) six times in a row.
        double babyImpulse = 0.0;
        boolean babyTipped = false;
        for (int ram = 0; ram < GarbageTipMath.MAX_RAMS; ram++) {
            double decayed = GarbageTipMath.remainingImpulse(babyImpulse, 20);
            double resist = GarbageTipMath.effectiveResist(0, decayed);
            double push = 0.25 * 1.5;
            if (push >= resist) babyTipped = true;
            babyImpulse = decayed + push;
        }
        assertFalse(babyTipped, "a baby must not tip even an empty bin across six rams");
        // Persistent ordinary adult (push=0.60, dt=22t) rocks down a heavy load=21 bin and tips it on ram 6.
        double adultImpulse = 0.0;
        boolean adultTipped = false;
        int adultRams = 0;
        for (int ram = 0; ram < GarbageTipMath.MAX_RAMS && !adultTipped; ram++) {
            double decayed = GarbageTipMath.remainingImpulse(adultImpulse, 22);
            double resist = GarbageTipMath.effectiveResist(21, decayed);
            if (0.60 >= resist) adultTipped = true;
            adultImpulse = decayed + 0.60;
            adultRams++;
        }
        assertTrue(adultTipped, "a persistent ordinary adult rocks down a load=21 bin by repeated rams");
        assertEquals(6, adultRams);
        assertEquals(0.0, GarbageTipMath.remainingImpulse(2.0, GarbageTipMath.ROCK_DECAY_TICKS), 1e-6);
        assertFalse(GarbageTipMath.canKeepRamming(3, 0.0, 0.3, 2.0));
        assertTrue(GarbageTipMath.canKeepRamming(3, 1.0, 1.0, 1.4));
        assertFalse(GarbageTipMath.canKeepRamming(GarbageTipMath.MAX_RAMS, 2.0, 1.0, 0.8));
    }
}
