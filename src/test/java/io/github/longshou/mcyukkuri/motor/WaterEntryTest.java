package io.github.longshou.mcyukkuri.motor;

import io.github.longshou.mcyukkuri.family.ParentCarry;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class WaterEntryTest {
    @Test void refusesDeepOrSteepEntryWithNonAmphibiousPassengerOrDissolvingLoad() {
        // Dry footing: always allowed.
        assertNull(WaterEntry.Rule.refusal(ParentCarry.Hold.HEAD, false, true, 0.0, 0.0, 0.35));
        // Head rider on shallow flat water stays dry and upright; steep drop or deep water risks carrier_fell_in / eyes under.
        assertNull(WaterEntry.Rule.refusal(ParentCarry.Hold.HEAD, false, false, 0.25, 0.25, 0.35));
        assertEquals("head_passenger", WaterEntry.Rule.refusal(ParentCarry.Hold.HEAD, false, false, 0.25, 0.80, 0.35));
        assertEquals("head_passenger", WaterEntry.Rule.refusal(ParentCarry.Hold.HEAD, false, false, 1.50, 0.20, 0.35));
        // Braid/mouth riders stay out of anything deeper than LOW_DRY_DEPTH.
        assertNull(WaterEntry.Rule.refusal(ParentCarry.Hold.BRAID, false, false, 0.20, 0.10, 0.35));
        assertEquals("braid_passenger", WaterEntry.Rule.refusal(ParentCarry.Hold.BRAID, false, false, 0.40, 0.10, 0.35));
        assertEquals("mouth_passenger", WaterEntry.Rule.refusal(ParentCarry.Hold.MOUTH, false, false, 0.40, 0.10, 0.35));
        // Amphibious passengers tolerate water.
        assertNull(WaterEntry.Rule.refusal(ParentCarry.Hold.HEAD, true, false, 2.0, 1.5, 0.35));
        // Dissolving load (paper / remains bite) refuses water deeper than LOW_DRY_DEPTH.
        assertNull(WaterEntry.Rule.refusal(null, true, true, 0.20, 0.0, 0.35));
        assertEquals("dissolving_load", WaterEntry.Rule.refusal(null, true, true, 0.60, 0.0, 0.35));
    }
}
