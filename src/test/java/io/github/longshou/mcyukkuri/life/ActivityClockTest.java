package io.github.longshou.mcyukkuri.life;

import static org.junit.jupiter.api.Assertions.*;

import io.github.longshou.mcyukkuri.entity.SpeciesProfile;
import org.junit.jupiter.api.Test;

class ActivityClockTest {
    @Test void wildPredatorSleepsByDayAndHuntsDuskAndNight() {
        assertFalse(ActivityClock.predatorRestTime(0, 0));
        assertFalse(ActivityClock.predatorRestTime(999, 0));
        assertTrue(ActivityClock.predatorRestTime(1000, 0));
        assertTrue(ActivityClock.predatorRestTime(6000, 0));
        assertTrue(ActivityClock.predatorRestTime(11999, 0));
        assertFalse(ActivityClock.predatorRestTime(12000, 0));
        assertFalse(ActivityClock.predatorRestTime(18000, 0));
        assertFalse(ActivityClock.predatorRestTime(23500, 0));
        assertTrue(ActivityClock.predatorRestTime(24000 + 6000, 0));
    }

    @Test void keptPredatorsAlwaysTargetPeopleHoursAndTransitionSmoothly() {
        assertEquals(0.0, ActivityClock.predatorTarget(false));
        assertEquals(1.0, ActivityClock.predatorTarget(true));

        // Kept predator (owned or in shop) sleeps at night on people's hours and wakes by day.
        assertFalse(ActivityClock.predatorRestTime(6000, 1.0));
        assertTrue(ActivityClock.predatorRestTime(18000, 1.0));
        assertFalse(ActivityClock.predatorRestTime(12999, 1.0));
        assertTrue(ActivityClock.predatorRestTime(13000, 1.0));

        // Character shifts the transition interval across [1, 3] Minecraft days.
        int fastAdopt = ActivityClock.transitionTicks(true, 100, 100);
        int midAdopt = ActivityClock.transitionTicks(true, 50, 50);
        int slowAdopt = ActivityClock.transitionTicks(true, 0, 0);
        assertEquals(24_000, fastAdopt);
        assertEquals(48_000, midAdopt);
        assertEquals(72_000, slowAdopt);

        int fastWild = ActivityClock.transitionTicks(false, 100, 0);
        int slowWild = ActivityClock.transitionTicks(false, 0, 100);
        assertEquals(24_000, fastWild);
        assertEquals(72_000, slowWild);

        // Adoption ramps smoothly without jumping straight to 1.0.
        double shift = 0.0;
        for (int i = 0; i < midAdopt / 2; i++) shift = ActivityClock.stepClockShift(shift, true, 50, 50);
        assertEquals(0.5, shift, 1e-6);
        assertFalse(ActivityClock.predatorRestTime(6999, shift));
        assertTrue(ActivityClock.predatorRestTime(7000, shift));
        assertTrue(ActivityClock.predatorRestTime(17999, shift));
        assertFalse(ActivityClock.predatorRestTime(18000, shift));
        for (int i = 0; i < midAdopt; i++) shift = ActivityClock.stepClockShift(shift, true, 50, 50);
        assertEquals(1.0, shift, 1e-9);

        // Release / abandonment ramps smoothly back to wild without jumping to 0.0.
        double release = 1.0;
        release = ActivityClock.stepClockShift(release, false, 50, 50);
        assertTrue(release > 0.99 && release < 1.0);
        for (int i = 0; i < midAdopt * 2; i++) release = ActivityClock.stepClockShift(release, false, 50, 50);
        assertEquals(0.0, release, 1e-9);
    }

    @Test void ecologyDispatchAndMiddayShadeFollowClock() {
        assertFalse(ActivityClock.restTime(SpeciesProfile.Ecology.WILD, false, 18000, 0));
        assertTrue(ActivityClock.restTime(SpeciesProfile.Ecology.WILD, true, 6000, 0));
        assertTrue(ActivityClock.restTime(SpeciesProfile.Ecology.HOUSE, false, 18000, 0));
        assertFalse(ActivityClock.restTime(SpeciesProfile.Ecology.HOUSE, true, 6000, 0));
        assertTrue(ActivityClock.restTime(SpeciesProfile.Ecology.PREDATOR, false, 6000, 0));
        assertFalse(ActivityClock.restTime(SpeciesProfile.Ecology.PREDATOR, true, 18000, 0));

        assertFalse(ActivityClock.predatorMiddayShade(3499, true, 0));
        assertTrue(ActivityClock.predatorMiddayShade(3500, true, 0));
        assertTrue(ActivityClock.predatorMiddayShade(24000 + 8499, true, 0));
        assertFalse(ActivityClock.predatorMiddayShade(8500, true, 0));
        assertTrue(ActivityClock.predatorMiddayShade(6000, true, 0));
        assertFalse(ActivityClock.predatorMiddayShade(6000, false, 0));
        assertFalse(ActivityClock.predatorMiddayShade(18000, true, 0));
        assertFalse(ActivityClock.predatorMiddayShade(6000, true, 0.75));
    }
}
