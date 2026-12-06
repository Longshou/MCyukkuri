package io.github.longshou.mcyukkuri.social;

import static io.github.longshou.mcyukkuri.social.WaitAnswer.*;
import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class WaitAnswerTest {
    // Temperament(intelligence, friendliness, boldness, attachment, selfControl)

    @Test void anAttachedChildNodsThroughTears() {
        assertEquals(TEARY_WAIT, of(new Temperament(50, 60, 60, 80, 50)), "even a bold one, when attached");
        assertEquals(TEARY_WAIT, of(new Temperament(50, 60, 20, 50, 50)), "a timid one");
    }

    @Test void aBoldChildPuffsAtTheHat() {
        assertEquals(PUFF_WAIT, of(new Temperament(50, 50, 80, 45, 50)));
    }

    @Test void anAloofChildFlicksAwayAndNeverCries() {
        var aloof = of(new Temperament(50, 50, 80, 10, 50));
        assertEquals(SHRUG_WAIT, aloof, "aloofness wins over boldness");
        assertEquals("hmph", aloof.face());
        assertEquals("", aloof.line());
        assertNotNull(aloof.clip());
        assertEquals(SHRUG_WAIT, of(new Temperament(50, 50, 20, 10, 50)), "and over timidity");
    }

    @Test void leftAgainEveryChildSaysMore() {
        assertEquals("wait_again_teary", TEARY_WAIT.again());
        assertEquals("wait_again_puff", PUFF_WAIT.again());
        assertEquals("wait_again_shrug", SHRUG_WAIT.again(), "the aloof one is wordless only the first time");
        assertEquals("wait_calm", CALM_WAIT.again(), "the composed one gives the same calm answer");
    }

    @Test void aComposedChildWaitsCalmlyWithoutTears() {
        var calm = of(new Temperament(50, 60, 40, 60, 75));
        assertEquals(CALM_WAIT, calm, "composed wins over attachment on a plain wait");
        assertEquals("closed_smile", calm.face());
        assertEquals("wait_calm", calm.line(), "the calm answer speaks wait_calm");
        assertNull(calm.clip());
        assertEquals(TEARY_WAIT, of(new Temperament(50, 60, 20, 60, 75)), "a composed but timid one still cries");
    }

    @Test void anOrdinaryChildWaitsGently() {
        assertEquals(TEARY_WAIT, of(new Temperament(50, 50, 45, 45, 50)));
        assertEquals("teary", TEARY_WAIT.face());
        assertEquals("wait_ferry", TEARY_WAIT.line());
    }
}
