package io.github.longshou.mcyukkuri.interaction;

import static org.junit.jupiter.api.Assertions.*;
import io.github.longshou.mcyukkuri.entity.presentation.FaceTier;
import org.junit.jupiter.api.Test;

class AnswerBeatTest {
    private static AnswerBeat.Stats stats(double dread, int obedience, int selfControl, int boldness, int attachment, boolean drowsy, boolean needy) {
        return new AnswerBeat.Stats(dread, obedience, selfControl, boldness, attachment, drowsy, needy);
    }

    @Test void theAcknowledgementIsSplitByDreadDrowsinessAndBoldness() {
        assertEquals("stiffen", AnswerBeat.ack(stats(.5, 50, 50, 90, 90, true, false), false, false).variant());
        assertEquals("half_wake", AnswerBeat.ack(stats(0, 50, 50, 90, 90, true, false), false, false).variant());
        assertEquals("perk_up", AnswerBeat.ack(stats(0, 50, 50, 70, 20, false, false), false, false).variant());
        assertEquals("look_up", AnswerBeat.ack(stats(0, 50, 50, 70, 20, false, false), true, false).variant());
        assertEquals("attend", AnswerBeat.ack(stats(0, 50, 50, 30, 30, false, false), false, false).variant());
    }

    @Test void aRepeatedClickShowsAnotherFaceButNeverAHigherTierThanTheAnswerThatFollows() {
        for (var s : new AnswerBeat.Stats[] {stats(.5, 50, 50, 50, 50, false, false), stats(0, 50, 50, 70, 20, false, false), stats(0, 50, 50, 20, 20, true, false)}) {
            var first = AnswerBeat.ack(s, false, false);
            var again = AnswerBeat.ack(s, false, true);
            assertNotEquals(first.face(), again.face());
            assertEquals(FaceTier.Tier.SHORT, again.tier());
        }
    }

    @Test void anInviteIsRefusedByReasonAndByTheNumbers() {
        assertEquals("tremble_apology", AnswerBeat.refusal("fear", true, stats(.1, 80, 50, 30, 50, false, false), false).variant());
        assertEquals("defiant", AnswerBeat.refusal("fear", true, stats(0, 20, 50, 80, 50, false, false), false).variant());
        assertEquals("slow_turn", AnswerBeat.refusal("leisure", true, stats(0, 20, 50, 80, 50, true, false), false).variant());
        assertEquals("polite_decline", AnswerBeat.refusal("leisure", true, stats(0, 70, 50, 50, 50, false, false), false).variant());
        assertEquals("pushback", AnswerBeat.refusal("leisure", true, stats(0, 20, 20, 50, 50, false, false), false).variant());
        assertEquals("cool_decline", AnswerBeat.refusal("leisure", true, stats(0, 20, 80, 50, 50, false, false), false).variant());
        assertEquals("invite_refuse", AnswerBeat.refusal("occupied", true, stats(0, 20, 80, 50, 50, false, false), false).event());
    }

    @Test void aPlainRefusalKeepsItsExistingEventAndEscalatesToAMediumFace() {
        assertEquals("afraid", AnswerBeat.refusal("fear", false, stats(0, 20, 50, 20, 50, false, false), false).event());
        assertEquals("busy", AnswerBeat.refusal("occupied", false, stats(0, 20, 50, 20, 50, false, false), false).event());
        assertEquals(FaceTier.Tier.SHORT, AnswerBeat.refusal("occupied", false, stats(0, 20, 50, 20, 50, false, false), false).tier());
        assertEquals(FaceTier.Tier.MEDIUM, AnswerBeat.refusal("occupied", false, stats(0, 20, 50, 20, 50, false, false), true).tier());
    }

    @Test void praiseIsPetPraisedWithAFaceByTheNumbers() {
        assertEquals("relieved", AnswerBeat.praised(stats(.4, 50, 50, 50, 50, false, false)).variant());
        assertEquals("proud", AnswerBeat.praised(stats(0, 50, 50, 80, 20, false, false)).variant());
        assertEquals("glad", AnswerBeat.praised(stats(0, 50, 50, 80, 70, false, false)).variant());
        assertEquals("pet_praised", AnswerBeat.praised(stats(0, 50, 50, 30, 30, false, false)).event());
    }

    @Test void aRunIsClicksCloseTogether() {
        assertTrue(AnswerBeat.continuesRun(5));
        assertFalse(AnswerBeat.continuesRun(AnswerBeat.RUN_WINDOW + 1));
        assertFalse(AnswerBeat.continuesRun(Long.MAX_VALUE / 2));
    }
}
