package io.github.longshou.mcyukkuri.body;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The stench gradient, decay durations and tolerance maths (docs/features/species-and-body.md, remains): pure, no Minecraft. */
class RemainsRotTest {
    private static final long STALE = RemainsRot.DEFAULT_STALE_TICKS, ROTTEN = RemainsRot.DEFAULT_ROTTEN_TICKS;
    /** The smallest and largest tolerance of a stranger (self-control and boldness at their extremes). */
    private static final double WEAKEST = RemainsRot.baseTolerance(0, 0), STOIC = RemainsRot.baseTolerance(100, 100);

    @Test
    void defaultDurationsRunFreshToStaleToRottenInNineMinutes() {
        assertEquals(3600, STALE);
        assertEquals(10800, ROTTEN);
        assertEquals(RemainsRot.FRESH, RemainsRot.stageFor(-1, STALE, ROTTEN));
        assertEquals(RemainsRot.FRESH, RemainsRot.stageFor(0, STALE, ROTTEN));
        assertEquals(RemainsRot.FRESH, RemainsRot.stageFor(STALE - 1, STALE, ROTTEN));
        assertEquals(RemainsRot.STALE, RemainsRot.stageFor(STALE, STALE, ROTTEN));
        assertEquals(RemainsRot.STALE, RemainsRot.stageFor(ROTTEN - 1, STALE, ROTTEN));
        assertEquals(RemainsRot.ROTTEN, RemainsRot.stageFor(ROTTEN, STALE, ROTTEN));
        assertEquals(RemainsRot.ROTTEN, RemainsRot.stageFor(ROTTEN * 10, STALE, ROTTEN));
        // Order and edibility: fresh and stale can still be eaten, rotten never is.
        assertTrue(CorpseFood.edible(1, RemainsRot.stageFor(0, STALE, ROTTEN), RemainsWater.DRY));
        assertTrue(CorpseFood.edible(1, RemainsRot.stageFor(STALE, STALE, ROTTEN), RemainsWater.DRY));
        assertFalse(CorpseFood.edible(6, RemainsRot.stageFor(ROTTEN, STALE, ROTTEN), RemainsWater.DRY));
    }

    @Test
    void stenchFollowsAcceleratedProgressAcrossStages() {
        double freshMid = RemainsRot.progress(1800, STALE, ROTTEN);
        double atStale = RemainsRot.progress(3600, STALE, ROTTEN);
        double staleMid = RemainsRot.progress(7200, STALE, ROTTEN);
        double atRotten = RemainsRot.progress(10800, STALE, ROTTEN);
        assertEquals(.5, freshMid, 1e-9);
        assertEquals(1.0, atStale, 1e-9);
        assertEquals(1.5, staleMid, 1e-9);
        assertEquals(2.0, atRotten, 1e-9);
        assertTrue(RemainsRot.intensity(2, 0) < RemainsRot.intensity(2, freshMid));
        assertTrue(RemainsRot.intensity(2, freshMid) < RemainsRot.intensity(2, atStale));
        assertTrue(RemainsRot.intensity(2, atStale) < RemainsRot.intensity(2, staleMid));
        assertTrue(RemainsRot.intensity(2, staleMid) < RemainsRot.intensity(2, atRotten));
    }

    @Test
    void progressRunsFromZeroToTwoAndStays() {
        assertEquals(0, RemainsRot.progress(0, STALE, ROTTEN), 1e-9);
        assertEquals(0, RemainsRot.progress(-5, STALE, ROTTEN), 1e-9);
        assertEquals(.5, RemainsRot.progress(STALE / 2, STALE, ROTTEN), 1e-9);
        assertEquals(1, RemainsRot.progress(STALE, STALE, ROTTEN), 1e-9);
        assertEquals(1.5, RemainsRot.progress((STALE + ROTTEN) / 2, STALE, ROTTEN), 1e-9);
        assertEquals(2, RemainsRot.progress(ROTTEN, STALE, ROTTEN), 1e-9);
        assertEquals(2, RemainsRot.progress(ROTTEN * 3, STALE, ROTTEN), 1e-9);
    }

    @Test
    void radiusAndPeakGrowWithDecay() {
        assertEquals(6, RemainsRot.radius(0), 1e-9);
        assertEquals(10, RemainsRot.radius(1), 1e-9);
        assertEquals(15, RemainsRot.radius(2), 1e-9);
        assertEquals(8, RemainsRot.radius(.5), 1e-9);
        assertEquals(2, RemainsRot.peak(0), 1e-9);
        assertEquals(3.5, RemainsRot.peak(1), 1e-9);
        assertEquals(5.5, RemainsRot.peak(2), 1e-9);
        assertEquals(15, RemainsRot.radius(9), 1e-9);
    }

    @Test
    void theFreshSmellFallsAwayBlockByBlock() {
        double[] expected = {2.00, 1.58, 1.18, .81, .48, .19, 0};
        for (int d = 0; d < expected.length; d++)
            assertEquals(expected[d], RemainsRot.intensity(d, 0), .01, "fresh at " + d + " blocks");
        assertEquals(3.5, RemainsRot.intensity(0, 1), 1e-9);
        assertEquals(2.20, RemainsRot.intensity(3, 1), .01);
        assertEquals(0, RemainsRot.intensity(10, 1), 1e-9);
        assertEquals(4.11, RemainsRot.intensity(3, 2), .01);
        assertEquals(1.32, RemainsRot.intensity(10, 2), .01);
        assertEquals(0, RemainsRot.intensity(15, 2), 1e-9);
    }

    @Test
    void theSmellFallsWithDistanceAndRisesWithDecay() {
        for (double p = 0; p <= 2; p += .25) {
            double last = Double.MAX_VALUE;
            for (double d = 0; d <= 16; d += .5) {
                double now = RemainsRot.intensity(d, p);
                assertTrue(now <= last, "intensity must not rise with distance (p=" + p + " d=" + d + ")");
                last = now;
            }
        }
        for (double d = 0; d < 6; d += .5)
            for (double p = 0; p < 1.9; p += .25)
                assertTrue(RemainsRot.intensity(d, p + .25) > RemainsRot.intensity(d, p), "decay raises it at " + d);
    }

    @Test
    void retreatDistanceIsWhereTheSmellReachesTheTolerance() {
        for (double p = 0; p <= 2; p += .5)
            for (double t = .2; t < RemainsRot.peak(p); t += .4)
                assertEquals(t, RemainsRot.intensity(RemainsRot.retreatDistance(t, p), p), 1e-9, "p=" + p + " t=" + t);
        assertEquals(0, RemainsRot.retreatDistance(9, 0), 1e-9);
        assertEquals(6, RemainsRot.retreatDistance(0, 0), 1e-9);
    }

    @Test
    void strangersBearAFreshBodyOnlyFromAboutFourBlocks() {
        assertEquals(.15, WEAKEST, 1e-9);
        assertEquals(.45, STOIC, 1e-9);
        // Nobody bears the smell inside 3 blocks, whatever its stats; the stoic barely bear 4 and the nervous leave out to about 5.
        for (int sc = 0; sc <= 100; sc += 10)
            for (int bold = 0; bold <= 100; bold += 10)
                assertTrue(RemainsRot.intensity(3, 0) > RemainsRot.baseTolerance(sc, bold), "3 blocks, " + sc + "/" + bold);
        assertTrue(RemainsRot.intensity(4, 0) > .45 - 1e-9, "the stoic do not yet bear 4 blocks");
        assertEquals(4.1, RemainsRot.retreatDistance(STOIC, 0), .1);
        assertEquals(5.2, RemainsRot.retreatDistance(WEAKEST, 0), .1);
        assertEquals(0, RemainsRot.intensity(6, 0), 1e-9);
    }

    @Test
    void aGrievingMateBearsAFreshBodyButNeverARottenOne() {
        double lowest = RemainsRot.tolerance(WEAKEST, 1, 1, 0), highest = RemainsRot.tolerance(STOIC, 1, 1, 100);
        assertEquals(2.3, lowest, .02);
        assertEquals(3.15, highest, .02);
        assertTrue(lowest > RemainsRot.peak(0), "fresh at the body is borne by every grieving mate");
        assertTrue(highest < RemainsRot.peak(2), "a rotten body at the body outstinks the best-bearing mourner");
        assertTrue(highest > RemainsRot.peak(.7), "but the mourner bears a body that is already a little stale");
        // Beside a rotten body even the strongest mourner backs off, some blocks (about five), not beyond the smell.
        assertTrue(RemainsRot.retreatDistance(highest, 2) > 4);
    }

    @Test
    void griefFadesIntoTheStandingAllowanceOnly() {
        double base = RemainsRot.baseTolerance(50, 50);
        double mourning = RemainsRot.tolerance(base, 1, 1, 60), easing = RemainsRot.tolerance(base, 1, .55, 60);
        double fading = RemainsRot.tolerance(base, 1, .20, 60), none = RemainsRot.tolerance(base, 1, 0, 60);
        assertTrue(mourning > easing && easing > fading && fading > none);
        assertEquals(base + .9, none, 1e-9);
        assertTrue(none < RemainsRot.peak(0), "once the grief is over the mate leaves a fresh body like anyone");
        assertEquals(base, RemainsRot.tolerance(base, 0, 1, 100), 1e-9, "a stranger gains nothing from another's grief");
    }

    @Test
    void theWishToLeaveFollowsTheExcess() {
        assertEquals(0, RemainsRot.excess(.5, .6), 1e-9);
        assertEquals(.3, RemainsRot.excess(.9, .6), 1e-9);
        assertEquals(0, RemainsRot.desire(0), 1e-9);
        assertEquals(.2, RemainsRot.desire(.3), 1e-9);
        assertEquals(1, RemainsRot.desire(5), 1e-9);
        double speed = 0;
        for (double d = 0; d <= 1; d += .1) {
            assertTrue(RemainsRot.leaveSpeed(d) > speed);
            speed = RemainsRot.leaveSpeed(d);
        }
        assertEquals(.85, RemainsRot.leaveSpeed(0), 1e-9);
        assertEquals(1.2, RemainsRot.leaveSpeed(1), 1e-9);
        assertEquals(800, RemainsRot.leaveWait(0));
        assertEquals(300, RemainsRot.leaveWait(1));
    }

    @Test
    void leavingStopsShortOfTheDestinationSoTheEdgeNeverFlaps() {
        for (double p = 0; p <= 2; p += .25) {
            for (double t = .15; t < RemainsRot.peak(p); t += .3) {
                for (double start = 0; start < RemainsRot.radius(p); start += .5) {
                    double excess = RemainsRot.excess(RemainsRot.intensity(start, p), t);
                    if (excess <= 0) continue;
                    double target = RemainsRot.leaveDistance(t, p, RemainsRot.desire(excess));
                    double clear = RemainsRot.retreatDistance(t, p);
                    // It stops (excess 0) at `clear`, which is short of the target by at least half a block; the walk never needs
                    // to turn back, and it is no longer bothered there, so only a new push toward the body can start it again.
                    assertTrue(target >= clear + .5 - 1e-9 || target >= RemainsRot.radius(p) + 1.5 - 1e-9, "p=" + p + " t=" + t);
                    assertEquals(0, RemainsRot.excess(RemainsRot.intensity(clear + 1e-6, p), t), 1e-6);
                    assertTrue(target >= 3 && target <= RemainsRot.radius(p) + 1.5);
                }
            }
        }
    }
}
