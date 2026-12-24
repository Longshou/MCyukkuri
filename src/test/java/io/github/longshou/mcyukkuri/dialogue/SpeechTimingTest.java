package io.github.longshou.mcyukkuri.dialogue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SpeechTimingTest {
    @Test void everyLineLeavesAGapThatGrowsWithItsLength() {
        var timing = new SpeechTiming();
        assertTrue(timing.admit(0, 100, 4, false));
        assertFalse(timing.admit(101, 40, 4, false), "next line right after the end waits");
        assertFalse(timing.admit(100 + 79, 40, 4, false));
        assertTrue(timing.admit(100 + 80, 40, 4, false), "gap = 30 + length / 2");
    }

    @Test void aFlooredPriorityDoesNotSkipTheGapOrCutALine() {
        var timing = new SpeechTiming();
        assertTrue(timing.admit(0, 127, 2, false));
        assertFalse(timing.admit(50, 40, 4, false), "a priority floor of 4 does not cut a line that is running");
        assertFalse(timing.admit(127 + 20, 40, 4, false), "nor enter the gap after it");
        assertTrue(timing.admit(127 + 94, 40, 4, false));
    }

    @Test void aPerformanceCueDoesNotTakeOverALineOfTheSamePriority() {
        var timing = new SpeechTiming();
        assertTrue(timing.admit(0, 100, 2, false));
        assertFalse(timing.admit(50, 40, 2, false));
    }

    @Test void synchronizedBreathsShareTheClipButNeverCutAnUrgentCry() {
        var timing = new SpeechTiming();
        for (int tick : new int[] {0, 30, 52, 70}) {
            assertTrue(SpeechMode.SYNCHRONIZED.canSpeak(timing, tick, 2, false));
            timing.begin(tick, 45, 2, false);
        }
        assertFalse(SpeechMode.NORMAL.canSpeak(timing, 100, 2, false));
        assertFalse(SpeechMode.DEFERRED.canSpeak(timing, 115, 2, false));
        assertTrue(SpeechMode.SYNCHRONIZED.canSpeak(timing, 115, 2, false));
        assertTrue(timing.admit(120, 45, 3, true));
        assertFalse(SpeechMode.SYNCHRONIZED.canSpeak(timing, 120, 2, false));
        assertFalse(SpeechMode.SYNCHRONIZED.canSpeak(timing, 164, 2, false));
        assertEquals(165, timing.end());
    }

    @Test void anUrgentLineOfAHigherPriorityBreaksIn() {
        var running = new SpeechTiming();
        assertTrue(running.admit(0, 100, 2, false));
        assertTrue(running.admit(50, 40, 3, true), "a wound cuts the line");
        var gap = new SpeechTiming();
        assertTrue(gap.admit(0, 100, 2, false));
        assertTrue(gap.admit(101, 40, 3, true), "and enters the gap");
        assertFalse(gap.admit(101 + 10, 40, 3, true), "an urgent line of the same priority does not cut an urgent one");
    }

    @Test void whatIsSaidAfterTheOwnCryFollowsAfterABreath() {
        var timing = new SpeechTiming();
        assertTrue(timing.admit(0, 46, 3, true));
        assertEquals(56, timing.nextStart(12, 2));
        assertFalse(timing.admit(55, 40, 2, false));
        assertEquals(46 + 53, timing.nextStart(12, 3), "a second cry keeps the whole gap");
        assertTrue(timing.admit(56, 40, 2, false));
        assertEquals(56 + 40 + 50, timing.nextStart(60, 2), "and so does the line after that one");
    }

    @Test void chatterKeepsItsLongerQuietAgainstOrdinaryLines() {
        var timing = new SpeechTiming();
        assertTrue(timing.admit(0, 100, 0, false));
        assertFalse(timing.admit(100 + 199, 40, 1, false));
        assertTrue(timing.admit(100 + 200, 40, 1, false));
        var cue = new SpeechTiming();
        assertTrue(cue.admit(0, 100, 0, false));
        assertFalse(cue.admit(100 + 30, 40, 2, false), "a cue waits out the line's own gap too");
        assertTrue(cue.admit(100 + 80, 40, 2, false), "and is not held by the chatter quiet");
    }

    @Test void aReplyToTheOwnerCutsARunningLineAfterItsDwellAndIgnoresTheGap() {
        var timing = new SpeechTiming();
        timing.begin(100, 84, 2, false);
        assertEquals(100 + 20, timing.ownerStart(105, 20), "a click inside the dwell waits for it instead of being dropped");
        assertEquals(130, timing.ownerStart(130, 20), "after the dwell the running line is cut");
        assertEquals(190, timing.ownerStart(190, 20), "inside the gap after the line the reply goes at once");
        var chatter = new SpeechTiming();
        chatter.begin(0, 10, 0, false);
        assertEquals(500, chatter.ownerStart(500, 30), "an idle speaker answers now, whatever quiet chatter left");
        var shortLine = new SpeechTiming();
        shortLine.begin(0, 12, 1, false);
        assertEquals(12, shortLine.ownerStart(4, 30), "a line shorter than the dwell is waited out only to its end");
    }

    @Test void aReplyToTheOwnerWaitsOutAnUrgentCry() {
        var timing = new SpeechTiming();
        timing.begin(0, 90, 3, false);
        assertEquals(90, timing.ownerStart(40, 15), "a rank 3 cry is not cut by a reply, which follows it at its end");
        assertEquals(90, timing.ownerStart(0, 15));
    }

    @Test void idleIsTheEndOfTheGap() {
        var timing = new SpeechTiming();
        timing.begin(0, 100, 2, false);
        assertFalse(timing.idle(100));
        assertFalse(timing.idle(179));
        assertTrue(timing.idle(180));
    }
}
