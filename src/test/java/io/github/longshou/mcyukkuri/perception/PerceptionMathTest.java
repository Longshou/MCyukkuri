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
        for (int boldness : new int[] {0, 50, 100}) for (boolean panicking : new boolean[] {false, true}) {
            assertEquals(Sight.coneCos(boldness, panicking), Sight.coneCos(boldness, panicking, false), 1e-9,
                    "no vigilance must match today's cone exactly");
        }
    }

    @Test void vigilanceWidensRangeAndConeWithinACapAndNeverNarrows() {
        for (int intelligence : new int[] {0, 20, 50, 80, 100}) for (int boldness : new int[] {0, 50, 100}) {
            double base = Sight.range(intelligence, false);
            double vigilant = Sight.range(intelligence, false, boldness, true);
            assertTrue(vigilant > base, "vigilance widens sight");
            assertTrue(vigilant <= Sight.MAX_VIGILANT_RANGE + 1e-9, "vigilant range stays under the shared cap");
        }
        assertTrue(Sight.range(100, true, 50, true) <= Sight.MAX_VIGILANT_RANGE + 1e-9, "salient and vigilant together still stay capped");
        for (int boldness : new int[] {0, 50, 100}) {
            // Cosine goes down (wider cone) as the half angle widens.
            assertTrue(Sight.coneCos(boldness, false, true) < Sight.coneCos(boldness, false, false),
                    "a widened cone's cosine is smaller (wider)");
        }
    }

    @Test void vigilanceWindowIsOneTailPastTheClipAndConeHoldsOnlyBriefly() {
        assertEquals(200, VigilanceMath.tailTicks(0, 100), "the range tail runs 80..200 ticks (4..10 s)");
        assertEquals(80, VigilanceMath.tailTicks(100, 0));
        assertEquals(40, VigilanceMath.coneHoldTicks(0), "the cone hold runs 20..40 ticks (1..2 s)");
        assertEquals(20, VigilanceMath.coneHoldTicks(100));
        assertTrue(VigilanceMath.tailTicks(20, 20) > 0 && VigilanceMath.tailTicks(100, 100) > 0);
        assertTrue(VigilanceMath.tailTicks(0, 100) > VigilanceMath.tailTicks(100, 0), "timid and clever carries the range bonus longest");
        assertTrue(VigilanceMath.coneHoldTicks(0) > VigilanceMath.coneHoldTicks(100), "a timid body holds the wide cone a touch longer");
        assertTrue(VigilanceMath.coneHoldTicks(50) < VigilanceMath.tailTicks(50, 50),
                "the cone's hold is the short one (M2): the range bonus carries the longer tail");
    }

    @Test void idleLookAroundCadenceIsAnIntervalShiftedByBoldnessAndUnease() {
        assertEquals(180, VigilanceMath.idleInterval(0, 0), "the idle interval runs 180..420 ticks (9..21 s)");
        assertEquals(420, VigilanceMath.idleInterval(100, 0));
        assertTrue(VigilanceMath.idleInterval(0, 0) < VigilanceMath.idleInterval(100, 0), "a bold body scans rarely, a timid one often");
        assertTrue(VigilanceMath.idleInterval(50, 80) < VigilanceMath.idleInterval(50, 0), "an uneasy body looks around sooner");
        assertTrue(VigilanceMath.idleInterval(50, 0) > 0);
    }

    @Test void companionRetentionIsAnIntervalShiftedByIntelligenceAndAttachment() {
        // base 200..440 ticks, attachment shift 0.75..1.25, relation multiplier 1.25 (CHILD/MATE).
        assertEquals(Math.round(200 * .75 * 1.25), CompanionMath.retentionTicks(20, 20));
        assertEquals(Math.round(440 * 1.25 * 1.25), CompanionMath.retentionTicks(80, 80));
        assertTrue(CompanionMath.retentionTicks(20, 20) < CompanionMath.retentionTicks(80, 20), "a keener parent remembers longer");
        assertTrue(CompanionMath.retentionTicks(20, 20) < CompanionMath.retentionTicks(20, 80), "a more attached parent remembers longer");
        assertTrue(CompanionMath.retentionTicks(20, 20) > 0, "even the dullest, least attached parent keeps some memory");
    }
}
