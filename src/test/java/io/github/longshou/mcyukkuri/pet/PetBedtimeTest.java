package io.github.longshou.mcyukkuri.pet;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class PetBedtimeTest {
    @Test
    void eveningTiredOrDrowsyPetsAreReadyForBedtimeWhileRestedDaytimePetsAreNot() {
        assertFalse(PetBedtime.evening(6000L));
        assertTrue(PetBedtime.evening(12200L));
        assertTrue(PetBedtime.evening(18000L));
        assertFalse(PetBedtime.ready(6000L, 90f, false));
        assertTrue(PetBedtime.ready(6000L, 30f, true));
        assertTrue(PetBedtime.ready(12200L, 50f, false));
        assertFalse(PetBedtime.ready(12200L, 90f, false));
    }

    @Test
    void restorativeSleepSubstantiallyEasesRemainingCourseWhileBriefInterruptDoesNot() {
        assertEquals(0, PetBedtime.sleepEaseAdvance(200, 1200, 120, 1.0f));
        int full = PetBedtime.sleepEaseAdvance(400, 1400, 620, 1.0f);
        assertTrue(full >= 650 && full <= 800, "expected ~70% of 1000 remaining cleared, got " + full);
        int composed = PetBedtime.sleepEaseAdvance(400, 1400, 620, 0.8f);
        int clingy = PetBedtime.sleepEaseAdvance(400, 1400, 620, 1.3f);
        assertTrue(composed > full && full > clingy, "recovery factor should order easing cleanly");
        assertEquals(0, PetBedtime.sleepEaseAdvance(1400, 1400, 620, 1.0f));
    }
}
