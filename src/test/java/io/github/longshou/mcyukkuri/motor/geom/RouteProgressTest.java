package io.github.longshou.mcyukkuri.motor.geom;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RouteProgressTest {
    @Test void stepsAlongALongerDetourCountAsProgress() {
        var progress = new RouteProgress();
        double before = progress.along("straight", 10);
        assertEquals(before, progress.along("round the sleeper", 13), 1e-9);
        assertEquals(before - .5, progress.along("round the sleeper", 12.5), 1e-9);
        assertEquals(before - .5, progress.along("straight again", 9), 1e-9);
        assertTrue(progress.along("straight again", 8.9) < before - .5);
    }

    @Test void steppingAsideForAnotherTakesNothingBack() {
        var progress = new RouteProgress();
        double before = progress.along("way", 5);
        progress.leave();
        assertEquals(before, progress.along("way", 6.2), 1e-9);
        assertTrue(progress.along("way", 6) < before);
    }

    @Test void walkingAfterAPointThatDriftsOnAsFastCounts() {
        var progress = new RouteProgress();
        double before = progress.along("chase", 1.5);
        for (int i = 0; i < 10; i++) {
            progress.along("chase", 1.4); // one step nearer, measured before the point moves on by as much
            progress.leave();
            progress.along("chase", 1.5);
        }
        assertEquals(before - 1, progress.left(), 1e-9);
    }

    @Test void changingRoutesOnTheSpotNeverCounts() {
        var progress = new RouteProgress();
        double before = progress.along(null, 6);
        for (int i = 0; i < 20; i++) assertEquals(before, progress.along("route " + i, i % 2 == 0 ? 9 : 5), 1e-9);
        assertEquals(before, progress.left(), 1e-9);
    }
}
