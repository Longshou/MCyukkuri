package io.github.longshou.mcyukkuri.family;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** The ripe fruit weigh the stalk down as in the passed film, and each one lets go from where it then hangs. */
class StemDropTest {
    @Test void theStalkIsStraightBeforeAndHasSprungBackWhenItIsShed() {
        double[] shares = {1, .75, .5};
        assertEquals(0, StemDrop.bend(shares, StemDrop.HEAVY), 1e-9);
        assertTrue(Math.toDegrees(StemDrop.bend(shares, 0)) > 25, "weighed down when the first lets go");
        assertTrue(Math.abs(Math.toDegrees(StemDrop.bend(shares, StemDrop.over(3)))) < 4, "still again");
    }

    @Test void aFruitHangsStillTheMomentItLetsGo() {
        for (int i = 0; i < 5; i++) {
            var swing = StemDrop.swing(5, i, StemDrop.release(i), 137);
            assertEquals(0, swing[0], 1e-6);
            assertEquals(0, swing[1], 1e-6);
        }
    }
}
