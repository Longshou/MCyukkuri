package io.github.longshou.mcyukkuri.family;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.entity.presentation.StateOverrides;
import io.github.longshou.mcyukkuri.family.KinEmbrace.Side;
import java.util.Set;
import org.junit.jupiter.api.Test;

class KinEmbraceTest {
    /** One braid, on the right. */
    private static final Set<String> MARISA = Set.of("kin_hug_right", "kin_hug_right_small", "kin_hug_right_big", "kin_hug_left");

    @Test void theLimbReachesASmallAndABigYoungByItsOwnPose() {
        assertEquals("kin_hug_right_small", KinEmbrace.hug(Side.RIGHT, .28, MARISA::contains));
        assertEquals("kin_hug_right", KinEmbrace.hug(Side.RIGHT, .48, MARISA::contains));
        assertEquals("kin_hug_right_big", KinEmbrace.hug(Side.RIGHT, .75, MARISA::contains));
    }

    @Test void theSideWithoutALimbLeansInTheSameWayForEverySize() {
        assertTrue(KinEmbrace.gathers(Side.RIGHT, MARISA::contains));
        assertFalse(KinEmbrace.gathers(Side.LEFT, MARISA::contains));
        for (double size : new double[] {.28, .48, .75}) assertEquals("kin_hug_left", KinEmbrace.hug(Side.LEFT, size, MARISA::contains));
    }

    @Test void theYoungLeansTowardTheParentItStandsBeside() {
        assertEquals("kin_nestle_left", KinEmbrace.nestle(Side.RIGHT));
        assertEquals("kin_nestle_right", KinEmbrace.nestle(Side.LEFT));
    }

    @Test void everyEmbraceClipHasTheFaceItEndsOn() {
        for (var side : new Side[] {Side.RIGHT, Side.LEFT}) {
            assertEquals("closed_smile", StateOverrides.clipFace(KinEmbrace.nestle(side)));
            for (double size : new double[] {.28, .48, .75}) assertEquals("closed_smile", StateOverrides.clipFace(KinEmbrace.hug(side, size, clip -> true)));
        }
    }

    @Test void inFrontNobodyIsHeld() {
        assertNull(KinEmbrace.hug(Side.FRONT, .48, MARISA::contains));
        assertNull(KinEmbrace.nestle(Side.FRONT));
        assertFalse(KinEmbrace.gathers(Side.FRONT, MARISA::contains));
    }
}
