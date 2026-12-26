package io.github.longshou.mcyukkuri.family;

import static io.github.longshou.mcyukkuri.family.KinProtectionRules.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class KinProtectionRulesTest {
    @Test void solidWallNeverTriggersClearAirShield() {
        assertEquals(Response.SHIELD, pick(true, false, false, true));
        assertEquals(Response.PRESS, pick(true, false, true, false));
        assertEquals(Response.FREEZE, pick(true, false, false, false));
    }

    @Test void turnAwayUsesNonHostilePoseAndFace() {
        assertEquals(Response.TURN_AWAY, pick(false, true, false, true));
        assertFalse(guarding(Response.TURN_AWAY));
        assertFalse(braces(Response.TURN_AWAY));
        assertEquals("pursed", faceFor(Response.TURN_AWAY, false));
        assertTrue(braces(Response.FREEZE));
        assertEquals("horrified", faceFor(Response.FREEZE, false));
        assertEquals("puff_open", faceFor(Response.SHIELD, true));
        assertEquals("guard_tremble", faceFor(Response.PRESS, false));
    }
}
