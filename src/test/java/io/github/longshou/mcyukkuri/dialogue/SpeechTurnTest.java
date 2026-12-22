package io.github.longshou.mcyukkuri.dialogue;

import static org.junit.jupiter.api.Assertions.*;

import io.github.longshou.mcyukkuri.dialogue.SpeechTurn.Rank;
import org.junit.jupiter.api.Test;

class SpeechTurnTest {
    @Test void speaksImmediatelyWhenNeighborsSilentOrPastBreath() {
        assertEquals(new SpeechTurn.Decision(SpeechTurn.Action.SPEAK_NOW, 100),
                SpeechTurn.evaluate(100, 0, 100 + SpeechTurn.MAX_WAIT));
        assertEquals(new SpeechTurn.Decision(SpeechTurn.Action.SPEAK_NOW, 100),
                SpeechTurn.evaluate(100, 90, 100 + SpeechTurn.MAX_WAIT));
        assertEquals(100, SpeechTurn.nextSlot(100, 90));
    }

    @Test void defersUntilNeighborFinishesPlusBreath() {
        var decision = SpeechTurn.evaluate(100, 140, 100 + SpeechTurn.MAX_WAIT);
        assertTrue(decision.defer());
        assertEquals(150, decision.dueTick());

        var duringBreath = SpeechTurn.evaluate(145, 140, 145 + SpeechTurn.MAX_WAIT);
        assertTrue(duringBreath.defer());
        assertEquals(150, duringBreath.dueTick());
    }

    @Test void staggersTwoPerformersAndDropsThirdCrowdEcho() {
        long expires = 100 + SpeechTurn.MAX_WAIT;
        // Speaker 1 speaks [100..180].
        long speaker1BusyUntil = 180;
        // Speaker 2 sees busyUntil=180 -> slot 190 <= 210 -> defers to 190 with plannedEnd=270.
        var speaker2 = SpeechTurn.evaluate(100, speaker1BusyUntil, expires);
        assertTrue(speaker2.defer());
        assertEquals(190, speaker2.dueTick());
        long speaker2BusyUntil = speaker2.dueTick() + 80;
        // Speaker 3 sees busyUntil=270 -> slot 280 > 210 -> drops cleanly.
        var speaker3 = SpeechTurn.evaluate(100, speaker2BusyUntil, expires);
        assertTrue(speaker3.drop());
        assertEquals(-1, speaker3.dueTick());
    }

    @Test void boundedReDeferralDropsOnceCeilingPasses() {
        long originalExpires = 100 + SpeechTurn.MAX_WAIT;
        var first = SpeechTurn.evaluate(100, 170, originalExpires);
        assertTrue(first.defer());
        assertEquals(180, first.dueTick());

        // Neighbor gets interrupted/replaced by another longer speaker; re-evaluate keeps originalExpires.
        var second = SpeechTurn.evaluate(180, 210, originalExpires);
        assertTrue(second.drop());
    }

    @Test void theRankComesFromTheEventAndFromWhomItAnswers() {
        assertEquals(Rank.URGENT, Rank.of(3, true, false, false));
        assertEquals(Rank.ADDRESSED, Rank.of(1, false, true, false), "whatever the owner's own act asked for is an answer");
        assertEquals(Rank.ADDRESSED, Rank.of(2, false, false, true));
        assertEquals(Rank.CHATTER, Rank.of(1, false, false, true), "small talk to a person stays small talk");
        assertEquals(Rank.BEAT, Rank.of(2, false, false, false));
        assertEquals(Rank.BEAT, Rank.of(4, false, false, false), "a caller's floor never makes a cry");
        assertEquals(Rank.CHATTER, Rank.of(0, false, false, false));
    }

    @Test void onlyAHigherRankOrACryTakesTheWaitingPlace() {
        assertTrue(Rank.ADDRESSED.replaces(Rank.BEAT));
        assertFalse(Rank.BEAT.replaces(Rank.ADDRESSED));
        assertFalse(Rank.BEAT.replaces(Rank.BEAT), "the line asked for first keeps its place");
        assertFalse(Rank.ADDRESSED.replaces(Rank.ADDRESSED));
        assertTrue(Rank.URGENT.replaces(Rank.URGENT));
    }

    @Test void twoWaitingNeighboursNeverWaitForEachOther() {
        long now = 100, due = 120;
        assertTrue(SpeechTurn.goesFirst(now, due, 200, 7, 210, 3), "asked for first");
        assertFalse(SpeechTurn.goesFirst(now, due, 210, 3, 200, 7));
        assertTrue(SpeechTurn.goesFirst(now, due, 200, 3, 200, 7), "the lower id on a tie");
        assertFalse(SpeechTurn.goesFirst(now, due, 200, 7, 200, 3));
    }

    @Test void aWaitingLineThatIsStillFarOffHoldsNobodyBack() {
        long now = 100, over = now + SpeechTurn.LINE_TICKS + SpeechTurn.TURN_BREATH;
        assertTrue(SpeechTurn.goesFirst(now, over - 1, 200, 3, 210, 7));
        assertFalse(SpeechTurn.goesFirst(now, over, 200, 3, 210, 7), "a line begun now is over by then");
    }
}
