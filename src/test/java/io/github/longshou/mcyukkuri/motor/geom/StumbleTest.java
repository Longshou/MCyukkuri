package io.github.longshou.mcyukkuri.motor.geom;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** How far a shove carries a body and whether it keeps its feet; speeds and footings in blocks a step. */
class StumbleTest {
    private static final int BRACE = 6;

    @Test
    void aHarderShoveCarriesFartherAndASureFootingLessFar() {
        double weak = Stumble.way(.3, .25, BRACE), strong = Stumble.way(1, .25, BRACE);
        assertTrue(weak > 0 && weak < .3, "a weak one only slides a little: " + weak);
        assertTrue(strong > 1 && strong < 2, "a strong one throws it a block or two: " + strong);
        assertTrue(Stumble.way(1, .5, BRACE) < strong);
        assertEquals(0, Stumble.way(0, .25, BRACE));
    }

    @Test
    void itSlowsDownAllTheWayAndHarderOnceItBraces() {
        double pace = Stumble.launch(1);
        while (pace > 0) {
            double next = Stumble.brake(pace, .25, false);
            assertTrue(next < pace && Stumble.brake(pace, .25, true) <= next);
            pace = next;
        }
        assertTrue(Stumble.way(1, .25, 2) < Stumble.way(1, .25, BRACE));
    }

    @Test
    void onlyAShovePastTheFootingThrowsABody() {
        assertFalse(Stumble.thrown(.5, .25));
        assertEquals(0, Stumble.fall(.5, .25));
        assertTrue(Stumble.thrown(1, .25));
        assertEquals(.5, Stumble.fall(1, .25), 1E-9);
        assertEquals(1, Stumble.fall(2, .25));
    }
}
