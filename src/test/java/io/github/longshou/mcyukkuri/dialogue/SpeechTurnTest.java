package io.github.longshou.mcyukkuri.dialogue;

import static org.junit.jupiter.api.Assertions.*;

import io.github.longshou.mcyukkuri.dialogue.SpeechTurn.Rank;
import org.junit.jupiter.api.Test;

class SpeechTurnTest {
    @Test void theTurnComesABreathAfterTheNeighbourEnds() {
        assertEquals(100, SpeechTurn.nextSlot(100, 0));
        assertEquals(100, SpeechTurn.nextSlot(100, 90));
        assertEquals(150, SpeechTurn.nextSlot(100, 140));
        assertEquals(150, SpeechTurn.nextSlot(145, 140), "during the breath");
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

    @Test void aReleasedLineOutlivesOnlyAReactionWithoutWords() {
        assertFalse(SpeechTurn.endsWaiting(7, 7, ""), "the swallow shows a face only");
        assertFalse(SpeechTurn.endsWaiting(7, 7, null));
        assertTrue(SpeechTurn.endsWaiting(7, 7, "kin_died_brief"), "words of its own take the place");
        assertTrue(SpeechTurn.endsWaiting(8, 7, ""), "a line nobody released ends with the next reaction");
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
        assertTrue(SpeechTurn.goesFirst(now, due, 3, 7), "asked for first");
        assertFalse(SpeechTurn.goesFirst(now, due, 7, 3));
    }

    @Test void aWaitingLineThatIsStillFarOffHoldsNobodyBack() {
        long now = 100, over = now + SpeechTurn.LINE_TICKS + SpeechTurn.TURN_BREATH;
        assertTrue(SpeechTurn.goesFirst(now, over - 1, 3, 7));
        assertFalse(SpeechTurn.goesFirst(now, over, 3, 7), "a line begun now is over by then");
    }

    @Test void chorusCapsSharedEventSpeakersToOneOrdinaryOrTwoUrgent() {
        assertTrue(SpeechTurn.mayJoinChorus(0, false));
        assertFalse(SpeechTurn.mayJoinChorus(1, false));
        assertTrue(SpeechTurn.mayJoinChorus(0, true));
        assertTrue(SpeechTurn.mayJoinChorus(1, true));
        assertFalse(SpeechTurn.mayJoinChorus(2, true));
    }
}
