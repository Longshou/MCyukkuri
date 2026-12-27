package io.github.longshou.mcyukkuri.motor.action;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

/** What a body out of breath looks like: all three faces, by the strength it has left (user 2026-12-27: 都用). */
class BreatheTest {
    @Test void theLessStrengthIsLeftTheHeavierItPants() {
        assertEquals(List.of("winded_open", "winded_heavy", "winded_squeeze"), List.of(Breathe.face(.9, 50), Breathe.face(.45, 50), Breathe.face(.1, 50)));
    }

    @Test void selfControlBearsUpLonger() {
        assertEquals("winded_open", Breathe.face(.55, 90));
        assertEquals("winded_heavy", Breathe.face(.55, 10));
        assertEquals("winded_heavy", Breathe.face(.25, 90));
        assertEquals("winded_squeeze", Breathe.face(.35, 10));
    }

    @Test void theSaggingWalkKnowsEveryPantingFace() {
        for (var face : List.of("winded_open", "winded_heavy", "winded_squeeze", "teary_pant")) assertTrue(Breathe.pants(face), face);
        assertFalse(Breathe.pants("confused"));
    }
}
