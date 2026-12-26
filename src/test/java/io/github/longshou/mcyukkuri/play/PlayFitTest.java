package io.github.longshou.mcyukkuri.play;

import static org.junit.jupiter.api.Assertions.*;

import io.github.longshou.mcyukkuri.social.Temperament;
import org.junit.jupiter.api.Test;

class PlayFitTest {
    @Test void tunnelMeasuresAuthoredArchAndBlocksWideAdults() {
        var env = PlayFit.envelope("ceramic_tunnel");
        assertEquals(0.875, env.clearWidthFor(0.60), 1e-6);
        assertEquals(1.50, env.clearHeight(), 1e-6);
        assertTrue(PlayFit.fits("ceramic_tunnel", 0.80, 0.60));
        assertTrue(PlayFit.fits("ceramic_tunnel", 0.875, 0.60));
        assertFalse(PlayFit.fits("ceramic_tunnel", 0.92, 0.69));
        assertFalse(PlayFit.fits("ceramic_tunnel", 0.50, 1.55));
        assertEquals(-1.375, PlayFit.mouthZ("ceramic_tunnel", -2.0), 1e-6);
        assertEquals(1.375, PlayFit.mouthZ("ceramic_tunnel", 2.0), 1e-6);
    }

    @Test void allOtherPlayEquipmentUsesTheSameFitSurface() {
        assertEquals(1.125, PlayFit.envelope("yukkuri_slide").clearWidthFor(0.60), 1e-6);
        assertTrue(PlayFit.fits("yukkuri_slide", 0.96, 0.72));
        assertFalse(PlayFit.fits("yukkuri_slide", 1.20, 0.90));
        assertEquals(1.875, PlayFit.envelope("yukkuri_trampoline").clearWidthFor(0.60), 1e-6);
        assertTrue(PlayFit.fits("yukkuri_trampoline", 0.96, 0.72));
        assertFalse(PlayFit.fits("yukkuri_trampoline", 1.95, 0.60));
        assertTrue(PlayFit.fits("yukkuri_pool", JuiceTub.ALONE_MAX_WIDTH, 0.60));
        assertFalse(PlayFit.fits("yukkuri_pool", JuiceTub.ALONE_MAX_WIDTH + 0.01, 0.60));
    }

    @Test void openingReactionSplitsByTemperamentAndParentRole() {
        var bold = new Temperament(50, 65, 90, 40, 60);
        var vain = new Temperament(50, 25, 70, 30, 25);
        var timid = new Temperament(50, 70, 15, 70, 50);
        var warmParent = new Temperament(50, 75, 80, 80, 60);
        var coldParent = new Temperament(50, 15, 80, 15, 25);
        assertEquals(PlayFit.Reaction.BOLD, PlayFit.reaction(false, bold));
        assertEquals(PlayFit.Reaction.VAIN, PlayFit.reaction(false, vain));
        assertEquals(PlayFit.Reaction.TIMID, PlayFit.reaction(false, timid));
        assertEquals(PlayFit.Reaction.PARENT_PROUD, PlayFit.reaction(true, warmParent));
        assertEquals(PlayFit.Reaction.VAIN, PlayFit.reaction(true, coldParent));
    }

    @Test void cooldownLastsLongerForTimidBodies() {
        assertEquals(4800, PlayFit.cooldownTicks(0.0));
        assertEquals(7200, PlayFit.cooldownTicks(1.0));
        assertTrue(PlayFit.cooldownTicks(0.8) > PlayFit.cooldownTicks(0.2));
    }
}
