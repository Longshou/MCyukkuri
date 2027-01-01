package io.github.longshou.mcyukkuri.mind;

import static org.junit.jupiter.api.Assertions.*;

import io.github.longshou.mcyukkuri.social.Temperament;
import org.junit.jupiter.api.Test;

final class SorrowFaceTest {
    private static final Temperament CLINGING = new Temperament(45, 75, 25, 90, 25);
    private static final Temperament TIMID = new Temperament(50, 60, 15, 65, 40);
    private static final Temperament STEADY = new Temperament(55, 60, 60, 50, 75);
    private static final Temperament COCKY = new Temperament(50, 20, 85, 20, 20);

    @Test void contentedAndTraceStatesStayNeutralForAllFourTemperaments() {
        for (var t : new Temperament[]{CLINGING, TIMID, STEADY, COCKY}) {
            assertEquals(SorrowFace.Band.NONE,
                    SorrowFace.nextBand(SorrowFace.Band.NONE, new SorrowFace.Inputs(0f, 0f, 10f, false, t)));
            // Faint grief trace + first minutes alone do not trigger a tearful face.
            assertEquals(SorrowFace.Band.NONE,
                    SorrowFace.nextBand(SorrowFace.Band.NONE, new SorrowFace.Inputs(4f, 0.08f, 12f, false, t)));
        }
    }

    @Test void moderateSorrowSeparatesFourTemperaments() {
        var clinging = SorrowFace.nextBand(SorrowFace.Band.NONE, new SorrowFace.Inputs(20f, 0.40f, 35f, false, CLINGING));
        var timid = SorrowFace.nextBand(SorrowFace.Band.NONE, new SorrowFace.Inputs(20f, 0.40f, 35f, false, TIMID));
        var steady = SorrowFace.nextBand(SorrowFace.Band.NONE, new SorrowFace.Inputs(20f, 0.40f, 35f, false, STEADY));
        var cocky = SorrowFace.nextBand(SorrowFace.Band.NONE, new SorrowFace.Inputs(20f, 0.40f, 35f, false, COCKY));

        assertEquals(SorrowFace.Band.TEARY, clinging);
        assertEquals(SorrowFace.Band.HOLDING_TEARS, timid);
        assertEquals(SorrowFace.Band.HOLDING_TEARS, steady);
        assertEquals(SorrowFace.Band.CONCERNED, cocky);
        assertTrue(clinging.ordinal() >= timid.ordinal());
        assertTrue(steady.ordinal() >= cocky.ordinal());
    }

    @Test void freshlyOrphanedChildFollowingStaysInMiddleOrDeepAcrossTemperaments() {
        var clinging = SorrowFace.nextBand(SorrowFace.Band.NONE, new SorrowFace.Inputs(12f, 0.20f, 25f, true, CLINGING));
        var timid = SorrowFace.nextBand(SorrowFace.Band.NONE, new SorrowFace.Inputs(12f, 0.20f, 25f, true, TIMID));
        var steady = SorrowFace.nextBand(SorrowFace.Band.NONE, new SorrowFace.Inputs(12f, 0.20f, 25f, true, STEADY));
        var cocky = SorrowFace.nextBand(SorrowFace.Band.NONE, new SorrowFace.Inputs(12f, 0.20f, 25f, true, COCKY));

        assertEquals(SorrowFace.Band.TEARY, clinging);
        assertEquals(SorrowFace.Band.HOLDING_TEARS, timid);
        assertEquals(SorrowFace.Band.HOLDING_TEARS, steady);
        assertEquals(SorrowFace.Band.CONCERNED, cocky);
        for (var b : new SorrowFace.Band[]{clinging, timid, steady, cocky}) {
            assertNotEquals(SorrowFace.Band.NONE, b);
        }
    }

    @Test void deepGriefShowsTearyForEveryone() {
        for (var t : new Temperament[]{CLINGING, TIMID, STEADY, COCKY}) {
            assertEquals(SorrowFace.Band.TEARY,
                    SorrowFace.nextBand(SorrowFace.Band.NONE, new SorrowFace.Inputs(45f, 0.80f, 65f, false, t)));
        }
    }

    @Test void hysteresisPreventsFlickeringAtThresholds() {
        var neutral = new Temperament(50, 50, 50, 50, 50); // shift near 0
        double shift = SorrowFace.temperamentShift(neutral);
        // Pick aloneness values so effective depth sits strictly inside the [EXIT, ENTER) hysteresis bands.
        float belowEnter = (float) (SorrowFace.TEARY_ENTER - 0.04 - shift);
        assertEquals(SorrowFace.Band.TEARY,
                SorrowFace.nextBand(SorrowFace.Band.TEARY, new SorrowFace.Inputs(0f, belowEnter, 0f, false, neutral)));
        assertEquals(SorrowFace.Band.HOLDING_TEARS,
                SorrowFace.nextBand(SorrowFace.Band.HOLDING_TEARS, new SorrowFace.Inputs(0f, belowEnter, 0f, false, neutral)));

        float exitTeary = (float) (SorrowFace.TEARY_EXIT - 0.03 - shift);
        assertEquals(SorrowFace.Band.HOLDING_TEARS,
                SorrowFace.nextBand(SorrowFace.Band.TEARY, new SorrowFace.Inputs(0f, exitTeary, 0f, false, neutral)));

        float belowConcernedEnter = (float) (SorrowFace.CONCERNED_ENTER - 0.04 - shift);
        assertEquals(SorrowFace.Band.CONCERNED,
                SorrowFace.nextBand(SorrowFace.Band.CONCERNED, new SorrowFace.Inputs(0f, belowConcernedEnter, 0f, false, neutral)));
        assertEquals(SorrowFace.Band.NONE,
                SorrowFace.nextBand(SorrowFace.Band.NONE, new SorrowFace.Inputs(0f, belowConcernedEnter, 0f, false, neutral)));
    }
}
