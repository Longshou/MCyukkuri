package io.github.longshou.mcyukkuri.social;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.social.OfferingMeeting.Beat;
import io.github.longshou.mcyukkuri.social.OfferingMeeting.Look;
import io.github.longshou.mcyukkuri.social.OfferingMeeting.Stage;
import org.junit.jupiter.api.Test;

/** The offering meeting's stages, verdicts and pre-emption (pure). */
class OfferingMeetingTest {
    private static final Look CALLING = new Look(false, false, false, false, false);
    private static final Look MET = new Look(false, true, false, false, false);

    private static OfferingMeeting held(int askTicks) {
        var m = new OfferingMeeting(askTicks);
        assertEquals(Beat.ASK, m.step(MET));
        return m;
    }

    @Test void callWaitsUntilBothStandThenAsksThenInsistsThenGives() {
        var m = new OfferingMeeting(3);
        assertEquals(Stage.CALL, m.stage());
        assertEquals(Beat.NONE, m.step(CALLING));
        assertEquals(Stage.CALL, m.stage());
        assertEquals(Beat.ASK, m.step(MET));
        assertEquals(Beat.NONE, m.step(MET));
        assertEquals(Beat.NONE, m.step(MET));
        assertEquals(Beat.INSIST, m.step(MET));
        assertEquals(Stage.INSIST, m.stage());
        Beat last = Beat.NONE;
        for (int i = 1; i <= OfferingMeeting.INSIST_TICKS && last != Beat.GIVE; i++) {
            last = m.step(MET);
            if (i == OfferingMeeting.CRY_TICK) assertEquals(Beat.INSIST_CRY, last);
        }
        assertEquals(Beat.GIVE, last);
        assertTrue(m.bound());
    }

    @Test void aMeetingNeverMadeEndsWithNoMeetingAndIsClean() {
        var m = new OfferingMeeting(3);
        assertEquals(Beat.NO_MEETING, m.step(new Look(false, false, false, false, true)));
        assertTrue(m.ended());
        assertEquals(Beat.NO_MEETING, m.verdict());
        assertFalse(m.bound());
    }

    @Test void aMeetingMadeOnTheLastTickStillStands() {
        var m = new OfferingMeeting(3);
        assertEquals(Beat.ASK, m.step(new Look(false, true, false, false, true)));
    }

    @Test void losingTheMeetingGoesBackToCallAndRestartsTheHold() {
        var m = held(3);
        m.step(MET);
        assertEquals(1, m.held());
        assertEquals(Beat.NONE, m.step(CALLING));
        assertEquals(Stage.CALL, m.stage());
        assertEquals(0, m.held());
        assertEquals(Beat.ASK, m.step(MET));
    }

    @Test void aRescueEndsEveryStageBeforeTheSplit() {
        var spared = new Look(true, true, false, false, false);
        assertEquals(Beat.SPARED, new OfferingMeeting(3).step(spared));
        assertEquals(Beat.SPARED, held(3).step(spared));
        var m = held(1);
        assertEquals(Beat.INSIST, m.step(MET));
        assertEquals(Beat.SPARED, m.step(spared));
        assertEquals(Beat.SPARED, m.verdict());
    }

    @Test void unwillingAtTheEndOfAskEndsItButWillingInsists() {
        var unwilling = new Look(false, true, true, false, false);
        var m = held(2);
        assertEquals(Beat.NONE, m.step(unwilling));
        assertEquals(Beat.UNWILLING, m.step(unwilling));
        assertTrue(m.ended());
    }

    @Test void waverCheckComesOnlyForAChildWhoRefusesAndOnlyOnce() {
        var refusing = new Look(false, true, false, true, false);
        var m = held(1);
        m.step(MET);
        for (int i = 1; i < OfferingMeeting.WAVER_TICK; i++) m.step(refusing);
        assertEquals(Beat.WAVER_CHECK, m.step(refusing));
        assertEquals(Beat.NONE, m.wavered(false));
        for (int i = OfferingMeeting.WAVER_TICK + 1; i < OfferingMeeting.INSIST_TICKS; i++) assertTrue(m.step(refusing) != Beat.WAVER_CHECK);
        var other = held(1);
        other.step(MET);
        for (int i = 1; i <= OfferingMeeting.WAVER_TICK; i++) assertTrue(other.step(MET) != Beat.WAVER_CHECK);
    }

    @Test void aWaverEndsTheMeetingBeforeTheSplit() {
        var refusing = new Look(false, true, false, true, false);
        var m = held(1);
        m.step(MET);
        for (int i = 1; i < OfferingMeeting.WAVER_TICK; i++) m.step(refusing);
        assertEquals(Beat.WAVER_CHECK, m.step(refusing));
        assertEquals(Beat.UNWILLING, m.wavered(true));
        assertTrue(m.ended());
        assertFalse(m.bound());
    }

    @Test void preemptionBeforeTheSplitLeavesNothingAndNothingYieldsAfter() {
        for (var m : new OfferingMeeting[]{new OfferingMeeting(3), held(3)}) {
            assertTrue(m.preempt());
            assertTrue(m.ended());
            assertFalse(m.bound());
            assertEquals(Beat.NONE, m.step(MET));
        }
        var giving = new OfferingMeeting(1);
        giving.step(MET);
        giving.step(MET);
        for (int i = 0; i < OfferingMeeting.INSIST_TICKS; i++) giving.step(MET);
        assertTrue(giving.bound());
        assertFalse(giving.preempt());
        assertTrue(giving.bound());
    }

    @Test void aDyingGiftIsBoundFromTheStart() {
        var m = OfferingMeeting.dedicated();
        assertTrue(m.bound());
        assertEquals(Beat.NONE, m.step(new Look(true, false, true, true, true)));
        assertFalse(m.preempt());
    }

    @Test void theMachineEndsOnceAndKeepsItsFirstVerdict() {
        var m = new OfferingMeeting(3);
        assertEquals(Beat.SPARED, m.step(new Look(true, false, false, false, true)));
        assertEquals(Beat.NONE, m.step(new Look(false, true, false, false, false)));
        assertEquals(Beat.SPARED, m.verdict());
        assertTrue(m.preempt());
        assertEquals(Beat.SPARED, m.verdict());
    }
}
