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

    @Test void petPredatorHabituationShiftsSmoothlyTowardOwnerDay() {
        assertEquals(0.0, ActivityClock.predatorHabituation(false, 100));
        assertEquals(0.0, ActivityClock.predatorHabituation(true, 0));
        assertEquals(0.5, ActivityClock.predatorHabituation(true, 50));
        assertEquals(1.0, ActivityClock.predatorHabituation(true, 100));

        // Fully habituated pet predator sleeps at night with its owner and wakes by day.
        assertFalse(ActivityClock.predatorRestTime(6000, 1.0));
        assertTrue(ActivityClock.predatorRestTime(18000, 1.0));
        assertFalse(ActivityClock.predatorRestTime(12999, 1.0));
        assertTrue(ActivityClock.predatorRestTime(13000, 1.0));

        // Half-habituated pet shifts halfway (start = 7000, duration = 11000 -> [7000, 18000)).
        assertFalse(ActivityClock.predatorRestTime(6999, 0.5));
        assertTrue(ActivityClock.predatorRestTime(7000, 0.5));
        assertTrue(ActivityClock.predatorRestTime(17999, 0.5));
        assertFalse(ActivityClock.predatorRestTime(18000, 0.5));
    }

    @Test void ecologyDispatchAndMiddayShadeFollowClock() {
        assertFalse(ActivityClock.restTime(SpeciesProfile.Ecology.WILD, false, 18000, 0));
        assertTrue(ActivityClock.restTime(SpeciesProfile.Ecology.WILD, true, 6000, 0));
        assertTrue(ActivityClock.restTime(SpeciesProfile.Ecology.HOUSE, false, 18000, 0));
        assertFalse(ActivityClock.restTime(SpeciesProfile.Ecology.HOUSE, true, 6000, 0));
        assertTrue(ActivityClock.restTime(SpeciesProfile.Ecology.PREDATOR, false, 6000, 0));
        assertFalse(ActivityClock.restTime(SpeciesProfile.Ecology.PREDATOR, true, 18000, 0));

        assertTrue(ActivityClock.predatorMiddayShade(6000, true, 0));
        assertFalse(ActivityClock.predatorMiddayShade(6000, false, 0));
        assertFalse(ActivityClock.predatorMiddayShade(18000, true, 0));
        assertFalse(ActivityClock.predatorMiddayShade(6000, true, 0.75));
    }
}
