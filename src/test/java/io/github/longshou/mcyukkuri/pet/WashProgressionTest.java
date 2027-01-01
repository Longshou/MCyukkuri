package io.github.longshou.mcyukkuri.pet;

import static org.junit.jupiter.api.Assertions.*;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.pet.WashProgression.Stage;
import io.github.longshou.mcyukkuri.pet.WashProgression.Subject;
import org.junit.jupiter.api.Test;

class WashProgressionTest {
    @Test void timidPetFlinchesTwiceThenEasesThenCheersWithAccessorySway() {
        var timid = new Subject(0.0, 0.0, 15, 35, 50, 0.1, false, true, 17L);
        assertEquals(2, WashProgression.flinchWipes(timid));

        var w1 = WashProgression.decide(timid, 1, false);
        var w2 = WashProgression.decide(timid, 2, false);
        var w3 = WashProgression.decide(timid, 3, false);
        var w4 = WashProgression.decide(timid, 4, true);

        assertEquals(Stage.FLINCH, w1.stage());
        assertEquals(YukkuriAction.STARTLE, w1.clip());
        assertEquals("impact_teary", w1.face());
        assertEquals("wash_cold", w1.line());
        assertEquals(Stage.FLINCH, w2.stage());
        assertEquals(YukkuriAction.COWER, w2.clip());
        assertEquals("wash_cold", w2.line());
        assertEquals(Stage.EASE, w3.stage());
        assertEquals("closed_smile", w3.face());
        assertEquals("wash_ease", w3.line());
        assertEquals(Stage.FRESH_CHEER, w4.stage());
        assertTrue(w4.accessorySway());
        assertEquals("washed", w4.line());
    }

    @Test void boldTrustingPetStartsStraightAtEaseAndBigCheerWhenClean() {
        var bold = new Subject(0.0, 0.05, 85, 80, 80, 0.45, true, true, 42L);
        assertEquals(0, WashProgression.flinchWipes(bold));

        var w1 = WashProgression.decide(bold, 1, false);
        var w4 = WashProgression.decide(bold, 4, true);

        assertEquals(Stage.EASE, w1.stage());
        assertEquals("closed_smile", w1.face());
        assertEquals(Stage.FRESH_CHEER, w4.stage());
        assertTrue(w4.bigCheer());
        assertTrue(w4.accessorySway());
        assertEquals("sparkle", w4.face());
        assertEquals(YukkuriAction.JOY_JUMP, w4.clip());
    }

    @Test void highDreadMakesEvenModeratePetFlinchFirst() {
        var calm = new Subject(0.0, 0.0, 65, 70, 70, 0.2, false, false, 99L);
        var fearful = new Subject(0.60, 0.60, 65, 70, 70, 0.2, false, false, 99L);

        assertEquals(0, WashProgression.flinchWipes(calm));
        assertTrue(WashProgression.flinchWipes(fearful) >= 1);
        assertFalse(WashProgression.decide(calm, 2, true).accessorySway(), "hatless yukkuri has no accessory to sway");
    }
}
