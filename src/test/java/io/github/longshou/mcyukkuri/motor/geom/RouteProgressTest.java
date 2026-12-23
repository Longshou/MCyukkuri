package io.github.longshou.mcyukkuri.motor.geom;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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

    @Test void aWalkHeldUpIsGivenUpOnceAndGoesOnWhenTheWayClears() {
        var progress = new RouteProgress();
        double left = 3;
        int refused = 0;
        for (int t = 1000; t < 1200; t++) {
            if (t >= 1050) left -= .04; // the body in the way has gone; the caller never stopped asking
            progress.along(null, left, new Vec(left, 0, 0));
            if (progress.stuck(t, false)) refused++;
            if (t == 1040) assertEquals(1, refused);
            if (left <= 0) break;
        }
        assertTrue(left <= 0);
        assertEquals(1, refused);
    }

    @Test void walkingBackAfterAShoveCountsFromWhereItLanded() {
        var progress = new RouteProgress();
        double left = 3;
        for (int t = 1000; left > 0; t++) {
            if (t == 1010) left += 4; // farther than it walks in the time a held up walk has
            else left -= .04;
            progress.along(null, left, new Vec(left, 0, 0));
            assertFalse(progress.stuck(t, false));
        }
    }

    @Test void aWayThatOnlyMeasuresLongerIsNoShove() {
        var progress = new RouteProgress();
        double before = progress.along(null, 2, Vec.ZERO);
        for (int i = 0; i < 20; i++) // the way round shifts by more than its own step to and fro
            progress.along(null, i % 2 == 0 ? 2.5 : 2, new Vec(i % 2 == 0 ? .1 : 0, 0, 0));
        assertEquals(before, progress.left(), 1e-9);
    }

    @Test void changingRoutesOnTheSpotNeverCounts() {
        var progress = new RouteProgress();
        double before = progress.along(null, 6);
        for (int i = 0; i < 20; i++) assertEquals(before, progress.along("route " + i, i % 2 == 0 ? 9 : 5), 1e-9);
        assertEquals(before, progress.left(), 1e-9);
    }
}
