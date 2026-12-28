package io.github.longshou.mcyukkuri.perception;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class PerceptionMathTest {
    @Test void sightRangeIsAnIntervalShiftedByIntelligenceAndNeed() {
        assertEquals(10, Sight.range(0, false), 1e-9);
        assertEquals(16, Sight.range(100, false), 1e-9);
        assertTrue(Sight.range(50, false) > 10 && Sight.range(50, false) < 16);
        assertEquals(12.5, Sight.range(0, true), 1e-9);
        assertEquals(20, Sight.range(100, true), 1e-9);
    }

    @Test void timidBodiesScanWiderAndPanicNarrowsTheCone() {
        assertTrue(Sight.coneCos(0, false) < Sight.coneCos(100, false), "timid cone must be wider (smaller cosine)");
        assertTrue(Sight.coneCos(0, false) < 0 && Sight.coneCos(100, false) > 0);
        assertTrue(Sight.coneCos(0, true) > Sight.coneCos(0, false), "panic narrows the cone");
    }

    @Test void inViewNeedsAwakeRangeAndFacingExceptVeryNear() {
        double range = 12, cos = Sight.coneCos(50, false);
        assertTrue(Sight.inView(true, 25, 1, range, cos));
        assertFalse(Sight.inView(false, 25, 1, range, cos), "asleep sees nothing");
        assertFalse(Sight.inView(true, 13 * 13, 1, range, cos), "beyond range");
        assertFalse(Sight.inView(true, 25, -1, range, cos), "directly behind");
        assertTrue(Sight.inView(true, 2.4 * 2.4, -1, range, cos), "very near is always seen");
        assertFalse(Sight.inView(true, 2.6 * 2.6, -1, range, cos), "just beyond the near zone is not");
    }

    @Test void aStillThingFacingAwayIsNotSeenButFacingItIs() {
        // The same rule serves events and polled fixtures: back turned at 8 blocks sees nothing, front facing sees it.
        double cos = Sight.coneCos(50, false);
        assertFalse(Sight.inView(true, 64, -.8, 14, cos));
        assertTrue(Sight.inView(true, 64, .9, 14, cos));
        assertTrue(Sight.inView(true, 64, 0, 14, cos), "side on is inside a half angle of ninety degrees");
        assertTrue(Sight.inView(true, 4, -.8, 14, cos), "within two blocks and a half it does not matter");
    }

    @Test void wallsHalveTheRadiusUpToThreeLayers() {
        double open = Hearing.radius(8, 50, false, false, false, 0);
        assertEquals(open / 2, Hearing.radius(8, 50, false, false, false, 1), 1e-9);
        assertEquals(open / 8, Hearing.radius(8, 50, false, false, false, 3), 1e-9);
        assertEquals(open / 8, Hearing.radius(8, 50, false, false, false, 9), 1e-9, "a thick wall is no more than three layers");
        assertEquals(open, Hearing.radius(8, 50, false, false, false, -2), 1e-9);
    }

    @Test void hearingShiftsWithStatsAndState() {
        double calm = Hearing.radius(8, 50, false, false, false, 0);
        assertTrue(Hearing.radius(8, 0, false, false, false, 0) > Hearing.radius(8, 100, false, false, false, 0), "timid hear farther");
        assertEquals(calm * .4, Hearing.radius(8, 50, false, true, false, 0), 1e-9);
        assertEquals(calm * .6, Hearing.radius(8, 50, false, false, true, 0), 1e-9);
        assertEquals(calm * 1.25, Hearing.radius(8, 50, true, false, false, 0), 1e-9);
    }

    @Test void bucketPourCarriesAboutSevenToTenBlocksInOpenAirAndLessThroughAWall() {
        assertEquals(7.2, Hearing.radius(Cue.POUR_BUCKET.loudness, 100, false, false, false, 0), .01);
        assertEquals(9.2, Hearing.radius(Cue.POUR_BUCKET.loudness, 0, false, false, false, 0), .01);
        assertTrue(Hearing.audible(Hearing.radius(8, 50, false, false, false, 0), 6 * 6));
        assertFalse(Hearing.audible(Hearing.radius(8, 50, false, false, false, 0), 12 * 12), "a pet a dozen blocks outside hears nothing");
        assertFalse(Hearing.audible(Hearing.radius(8, 50, false, false, false, 1), 6 * 6), "one wall puts six blocks out of reach");
    }

    @Test void thunderClapCarriesFarInOpenAirAndShiftsByBoldnessAndWalls() {
        double timid = Hearing.radius(Cue.THUNDER.loudness, 0, false, false, false, 0);
        double bold = Hearing.radius(Cue.THUNDER.loudness, 100, false, false, false, 0);
        assertEquals(96 * 1.15, timid, 1e-6);
        assertEquals(96 * 0.9, bold, 1e-6);
        assertTrue(Cue.THUNDER.loud);
        assertTrue(Hearing.audible(bold, 25 * 25));
        assertFalse(Hearing.audible(Hearing.radius(Cue.THUNDER.loudness, 50, false, false, false, 3), 25 * 25),
                "three walls dampen a 25-block thunder clap below earshot");
    }

    @Test void emptyLookFadesFasterTheMoreUrgentTheNeed() {
        assertEquals(2400, Belief.decay(0));
        assertEquals(300, Belief.decay(1));
        assertTrue(Belief.decay(.5) < Belief.decay(.1));
        assertEquals(300, Belief.decay(5), "urgency beyond the scale does not shorten it further");
        assertEquals(0, Belief.waterUrgency(40), 1e-9);
        assertEquals(1, Belief.waterUrgency(95), 1e-9);
        assertEquals(0, Belief.foodUrgency(45), 1e-9);
        assertEquals(1, Belief.foodUrgency(5), 1e-9);
    }

    @Test void beliefStatesFollowTheLastLook() {
        assertEquals(Belief.State.UNKNOWN, Belief.state(null, 100, 600));
        assertEquals(Belief.State.FULL, Belief.state(new Belief.Entry(0, true), 100000, 600), "a stocked look is kept until the next look");
        assertEquals(Belief.State.EMPTY, Belief.state(new Belief.Entry(0, false), 599, 600));
        assertEquals(Belief.State.UNKNOWN, Belief.state(new Belief.Entry(0, false), 600, 600), "an empty look decays so the body checks again");
    }

    @Test void vigilanceIsExactlyTodaysSightWhenNotActive() {
        for (int intelligence : new int[] {0, 20, 50, 80, 100}) for (boolean salient : new boolean[] {false, true}) for (int boldness : new int[] {0, 50, 100}) {
            assertEquals(Sight.range(intelligence, salient), Sight.range(intelligence, salient, boldness, false), 1e-9,
                    "no vigilance must match today's range exactly");
        }
        for (int boldness : new int[] {0, 50, 100}) for (double facing : new double[] {1, .5, 0, -.5, -1}) {
            assertFalse(Sight.watching(false, boldness, facing), "an unvigilant body has no watch triangle");
        }
    }

    @Test void vigilanceLengthensSightAheadWithinACapAndNeverNarrows() {
        for (int intelligence : new int[] {0, 20, 50, 80, 100}) for (int boldness : new int[] {0, 50, 100}) {
            double base = Sight.range(intelligence, false);
            double vigilant = Sight.range(intelligence, false, boldness, true);
            assertTrue(vigilant > base, "vigilance widens sight");
            assertTrue(vigilant <= Sight.MAX_VIGILANT_RANGE + 1e-9, "vigilant range stays under the shared cap");
        }
        assertTrue(Sight.range(100, true, 50, true) <= Sight.MAX_VIGILANT_RANGE + 1e-9, "salient and vigilant together still stay capped");
    }

    @Test void theWatchTriangleIsForwardOnlyAndInsideTheOrdinaryCone() {
        for (int boldness : new int[] {0, 20, 50, 80, 100}) {
            assertTrue(Sight.watching(true, boldness, 1), "straight ahead is watched");
            assertFalse(Sight.watching(true, boldness, 0), "side on is not watched: the bonus never reaches the sides");
            assertFalse(Sight.watching(true, boldness, -.5), "behind is not watched");
            assertFalse(Sight.watching(true, boldness, -1), "directly behind is not watched");
            assertTrue(Sight.watchCos(boldness) > Sight.coneCos(boldness, false), "the triangle is narrower than the ordinary cone");
            assertTrue(Sight.watchCos(boldness) > .49, "no wider than sixty degrees either side");
        }
        assertTrue(Sight.watchCos(0) < Sight.watchCos(100), "a timid body watches a wider triangle");
        assertEquals(Math.cos(Math.toRadians(60)), Sight.watchCos(0), 1e-9);
        assertEquals(Math.cos(Math.toRadians(40)), Sight.watchCos(100), 1e-9);
    }

    @Test void lookingAroundSweepsBothWaysWithinTheHeadTurnAndNeverReachesTheBack() {
        for (int boldness : new int[] {0, 20, 50, 80, 100}) {
            double max = 0, min = 0, fastest = 0, last = 0;
            for (int t = 0; t <= 2 * VigilanceMath.sweepPeriod(boldness); t++) {
                double offset = VigilanceMath.sweepOffset(t, boldness, 1);
                max = Math.max(max, offset);
                min = Math.min(min, offset);
                if (t > 0) fastest = Math.max(fastest, Math.abs(offset - last));
                last = offset;
                assertEquals(-offset, VigilanceMath.sweepOffset(t, boldness, -1), 1e-9, "the first side is the only difference");
            }
            assertEquals(VigilanceMath.sweepAmplitude(boldness), max, 1.0, "swings to the right as far as the amplitude");
            assertEquals(-VigilanceMath.sweepAmplitude(boldness), min, 1.0, "and to the left as far");
            assertTrue(VigilanceMath.sweepAmplitude(boldness) <= 75, "never past the head's turn off the body");
            assertTrue(fastest < 10, "no faster than the head turns (10 degrees a tick), so the gaze really sweeps");
            double covered = 2 * (VigilanceMath.sweepAmplitude(boldness) + Math.toDegrees(Math.acos(Sight.watchCos(boldness))));
            assertTrue(covered < 280, "the sweep covers a wide front but leaves the back uncovered: " + covered);
        }
        assertEquals(0, VigilanceMath.sweepOffset(0, 50, 1), 1e-9, "a look starts from where the head points");
        for (int boldness : new int[] {0, 50, 100}) {
            int period = VigilanceMath.sweepPeriod(boldness);
            assertNotEquals(0, VigilanceMath.sweepOffset(period / 4, boldness, 1), 1e-6, "still sweeping inside the period");
            assertEquals(0, VigilanceMath.sweepOffset(period, boldness, 1), 1e-9, "one sweep, then the head rests on where it began");
            assertEquals(0, VigilanceMath.sweepOffset(79, boldness, -1), 1e-9, "and stays there to the end of the 80-tick look");
        }
        assertTrue(VigilanceMath.sweepAmplitude(0) > VigilanceMath.sweepAmplitude(100), "a timid body sweeps wider");
        assertTrue(VigilanceMath.sweepPeriod(0) < VigilanceMath.sweepPeriod(100), "and quicker");
    }

    @Test void startleBeatIsShortAndShiftedByBoldness() {
        assertEquals(10, VigilanceMath.startleTicks(0));
        assertEquals(16, VigilanceMath.startleTicks(100));
        assertTrue(VigilanceMath.startleTicks(0) < VigilanceMath.startleTicks(100), "a timid body flinches off sooner");
        assertTrue(VigilanceMath.startleTicks(100) <= 20, "a beat, not a pause: under a second");
    }

    @Test void vigilanceWindowIsOneTailPastTheClip() {
        assertEquals(200, VigilanceMath.tailTicks(0, 100), "the range tail runs 80..200 ticks (4..10 s)");
        assertEquals(80, VigilanceMath.tailTicks(100, 0));
        assertTrue(VigilanceMath.tailTicks(20, 20) > 0 && VigilanceMath.tailTicks(100, 100) > 0);
        assertTrue(VigilanceMath.tailTicks(0, 100) > VigilanceMath.tailTicks(100, 0), "timid and clever carries the range bonus longest");
    }

    @Test void idleLookAroundCadenceIsAnIntervalShiftedByBoldnessAndUnease() {
        assertEquals(180, VigilanceMath.idleInterval(0, 0), "the idle interval runs 180..420 ticks (9..21 s)");
        assertEquals(420, VigilanceMath.idleInterval(100, 0));
        assertTrue(VigilanceMath.idleInterval(0, 0) < VigilanceMath.idleInterval(100, 0), "a bold body scans rarely, a timid one often");
        assertTrue(VigilanceMath.idleInterval(50, 80) < VigilanceMath.idleInterval(50, 0), "an uneasy body looks around sooner");
        assertTrue(VigilanceMath.idleInterval(50, 0) > 0);
    }

    @Test void welcomeNeedsTwoHomeSightingsSeparatedByARealAbsence() {
        var home = new CompanionMath.Homecoming();
        assertFalse(home.see(900, true));
        assertFalse(home.see(1499, true));
        assertEquals(-1, home.arrivedAt(1500));
        assertTrue(home.see(2099, true));
        assertFalse(home.see(2104, true));
        assertEquals(2099, home.arrivedAt(2104));
        assertEquals(2099, home.arrivedAt(2699));
        assertEquals(-1, home.arrivedAt(2700));
    }

    @Test void onlyTheObserverTakingTheWelcomeSpendsItOnce() {
        var young = new CompanionMath.Homecoming();
        var mate = new CompanionMath.Homecoming();
        for (var observer : new CompanionMath.Homecoming[] {young, mate}) {
            assertFalse(observer.see(100, true));
            assertTrue(observer.see(700, true));
            assertEquals(700, observer.arrivedAt(700));
            assertEquals(700, observer.arrivedAt(700));
        }
        assertEquals(700, young.take(705));
        assertFalse(young.see(710, true));
        assertEquals(-1, young.take(710));
        assertEquals(700, mate.take(710));
        assertTrue(young.see(1310, true));
    }

    @Test void leavingHomeAndSpecialReturnsDoNotCreateDelayedWelcomes() {
        var home = new CompanionMath.Homecoming();
        home.see(100, true);
        home.observerLeft();
        assertFalse(home.see(900, true));
        assertFalse(home.see(1500, false));
        assertFalse(home.see(1505, true));
        assertEquals(-1, home.arrivedAt(1505));
    }

    @Test void companionRetentionIsAnIntervalShiftedByIntelligenceAndAttachment() {
        // base 200..440 ticks, attachment shift 0.75..1.25, relation multiplier 1.25 (CHILD/MATE).
        assertEquals(Math.round(200 * .75 * 1.25), CompanionMath.retentionTicks(20, 20));
        assertEquals(Math.round(440 * 1.25 * 1.25), CompanionMath.retentionTicks(80, 80));
        assertTrue(CompanionMath.retentionTicks(20, 20) < CompanionMath.retentionTicks(80, 20), "a keener parent remembers longer");
        assertTrue(CompanionMath.retentionTicks(20, 20) < CompanionMath.retentionTicks(20, 80), "a more attached parent remembers longer");
        assertTrue(CompanionMath.retentionTicks(20, 20) > 0, "even the dullest, least attached parent keeps some memory");
    }

    @Test void evictionDropsOldestAbsentChildBeforeAnyPresentOne() {
        assertTrue(CompanionMath.evictCompare(false, 500, true, 10) < 0);
        assertTrue(CompanionMath.evictCompare(true, 10, false, 500) > 0);
        assertTrue(CompanionMath.evictCompare(false, 100, false, 200) < 0);
        assertTrue(CompanionMath.evictCompare(true, 100, true, 200) < 0);
    }

    @Test void soundOriginLiftsAboveFloorPlaneForShortAndTallBodies() {
        assertEquals(64.25, Hearing.soundY(64.0, 0.35), 1e-9);
        assertEquals(64.30, Hearing.soundY(64.0, 0.60), 1e-9);
        assertEquals(64.90, Hearing.soundY(64.0, 1.80), 1e-9);
        assertTrue(Hearing.soundY(64.0, 0.0) > 64.0, "even a flat item clears the supporting floor plane");
    }

    @Test void openShaftRouteAvoidsDiagonalPitWallButNeverWorsensDirectPath() {
        assertEquals(0, Hearing.shaftLayers(6, 0, 0), "clear pit mouth and rim let calls carry unobstructed");
        assertEquals(2, Hearing.shaftLayers(6, 1, 1), "roofed or walled bends still muffle calls");
        assertEquals(1, Hearing.shaftLayers(1, 3, 2), "bend never makes hearing worse than the direct ray");
        assertEquals(0, Hearing.shaftLayers(-1, 2, 2), "negative inputs clamp at zero");
        assertEquals(0, Hearing.shaftLayers(4, -2, 0), "negative leg layers clamp at zero");
    }
}
