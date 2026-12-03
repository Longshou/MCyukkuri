package io.github.longshou.mcyukkuri.pet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.mind.Sweetness;
import io.github.longshou.mcyukkuri.pet.AskRepeat.Kind;
import io.github.longshou.mcyukkuri.pet.AskRepeat.Reply;
import io.github.longshou.mcyukkuri.pet.AskRepeat.Subject;
import java.util.UUID;
import org.junit.jupiter.api.Test;

final class AskRepeatTest {
    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final Subject FOND = new Subject(.95, .10, .33, 35, .75, 0, 0, false, false);
    private static final Subject FEARFUL = new Subject(.25, .90, .33, 0, .40, .65, 38, false, false);
    private static final Subject NEUTRAL = new Subject(.20, .08, .33, 0, .10, 0, 0, false, false);

    @Test void firstAskAndSpacedAsksStayPlainWhileFourAsksWithinFifteenSecondsEscalateToHeavy() {
        var mind = new Sweetness();
        long t = 1000;
        // Click 1: fresh check-in -> PLAIN
        assertEquals(Kind.PLAIN, AskRepeat.decide(mind.careDamping(t, OWNER, "ask", AskRepeat.BUCKET_TAU), FOND).kind());
        // Click 2 (+90 t = 4.5 s): middling-low patience (floor 0.22) still PLAIN
        t += 90;
        assertEquals(Kind.PLAIN, AskRepeat.decide(mind.careDamping(t, OWNER, "ask", AskRepeat.BUCKET_TAU), FOND).kind());
        // Click 3 (+90 t = 9.0 s): crosses patience floor -> light WORRY (SWAY + thinking)
        t += 90;
        Reply light = AskRepeat.decide(mind.careDamping(t, OWNER, "ask", AskRepeat.BUCKET_TAU), FOND);
        assertEquals(Kind.WORRY, light.kind());
        assertFalse(light.heavy());
        assertEquals(YukkuriAction.SWAY, light.clip());
        assertEquals("thinking", light.face());
        assertEquals("ask_repeat_worry", light.event());
        assertEquals("mood_good", light.fallback());
        // Click 4 (+90 t = 13.5 s): crosses HEAVY_FATIGUE -> heavy WORRY (SWAY + teary_smile)
        t += 90;
        Reply heavy = AskRepeat.decide(mind.careDamping(t, OWNER, "ask", AskRepeat.BUCKET_TAU), FOND);
        assertEquals(Kind.WORRY, heavy.kind());
        assertTrue(heavy.heavy());
        assertEquals(YukkuriAction.SWAY, heavy.clip());
        assertEquals("teary_smile", heavy.face());
        // After 30 s gap (600 ticks): hBefore = exp(-600/300) ~ 0.135 < 0.15 -> back to PLAIN
        t += 600;
        assertEquals(Kind.PLAIN, AskRepeat.decide(mind.careDamping(t, OWNER, "ask", AskRepeat.BUCKET_TAU), FOND).kind());
    }

    @Test void patienceShiftsWhichClickStartsRepeating() {
        var impulsive = new Subject(.95, .10, 0.0, 35, .75, 0, 0, false, false);
        var middling = new Subject(.95, .10, 0.5, 35, .75, 0, 0, false, false);
        var patient = new Subject(.95, .10, 1.0, 35, .75, 0, 0, false, false);
        assertEquals(2, firstRepeatClick(impulsive), "impulsive pet reacts on 2nd click");
        assertEquals(3, firstRepeatClick(middling), "middling pet reacts on 3rd click");
        assertEquals(4, firstRepeatClick(patient), "patient pet waits until 4th click");
    }

    private static int firstRepeatClick(Subject subject) {
        var mind = new Sweetness();
        for (int click = 1; click <= 6; click++) {
            var reply = AskRepeat.decide(mind.careDamping(1000L + (click - 1) * 80L, OWNER, "ask", AskRepeat.BUCKET_TAU), subject);
            if (reply.kind() != Kind.PLAIN) return click;
        }
        return -1;
    }

    @Test void fearfulPetShiesThenTremblesAndNeutralStaysPlain() {
        var mindFear = new Sweetness();
        var mindNeutral = new Sweetness();
        Reply f3 = null, f4 = null;
        for (int i = 0; i < 4; i++) {
            long t = 1000L + i * 90L;
            var rf = AskRepeat.decide(mindFear.careDamping(t, OWNER, "ask", AskRepeat.BUCKET_TAU), FEARFUL);
            var rn = AskRepeat.decide(mindNeutral.careDamping(t, OWNER, "ask", AskRepeat.BUCKET_TAU), NEUTRAL);
            assertEquals(Kind.PLAIN, rn.kind(), "neutral pet must stay plain on click " + (i + 1));
            if (i == 2) f3 = rf;
            if (i == 3) f4 = rf;
        }
        assertEquals(Kind.FEAR, f3.kind());
        assertFalse(f3.heavy());
        assertEquals(YukkuriAction.SHY, f3.clip());
        assertEquals("teary_frown", f3.face());
        assertEquals("ask_repeat_fear", f3.event());
        assertEquals("afraid", f3.fallback());

        assertEquals(Kind.FEAR, f4.kind());
        assertTrue(f4.heavy());
        assertEquals(YukkuriAction.TREMBLE, f4.clip());
        assertEquals("afraid", f4.face());
    }

    @Test void chastenedAndExposedTiltFondPetTowardFearAndCutWorry() {
        var damp = new Sweetness.Damp(.5f, .7f, .35f);
        var chastenedFond = new Subject(.85, .30, .30, 25, .60, .15, 25, true, false);
        assertTrue(AskRepeat.worryScore(chastenedFond) < AskRepeat.worryScore(FOND));
        assertEquals(Kind.FEAR, AskRepeat.decide(damp, chastenedFond).kind());

        var exposedMiddling = new Subject(.40, .50, .30, 10, .30, .10, 20, false, true);
        assertEquals(Kind.FEAR, AskRepeat.decide(damp, exposedMiddling).kind());
    }

    @Test void highDreadAndHighUneaseSuppressWorry() {
        var dreading = new Subject(1.0, .20, .30, 45, 1.0, .85, 0, false, false);
        assertEquals(0.0, AskRepeat.worryScore(dreading), 1e-6);
        var uneasyFond = new Subject(.70, .10, .30, 20, .50, 0, 80, false, false);
        var calmFond = new Subject(.70, .10, .30, 20, .50, 0, 0, false, false);
        assertEquals(.5 * AskRepeat.worryScore(calmFond), AskRepeat.worryScore(uneasyFond), 1e-6);
    }

    @Test void scoreFloorBoundaryDecidesPlainVsBranch() {
        var damp = new Sweetness.Damp(.5f, .7f, .35f);
        // worry = 0.45 * 0.90 = 0.405 < 0.42; fear = 0 -> PLAIN
        var justBelow = new Subject(.90, 0, .30, 0, 0, 0, 0, false, false);
        assertEquals(Kind.PLAIN, AskRepeat.decide(damp, justBelow).kind());
        // worry = 0.45 * 0.94 = 0.423 >= 0.42 -> WORRY
        var justAbove = new Subject(.94, 0, .30, 0, 0, 0, 0, false, false);
        assertEquals(Kind.WORRY, AskRepeat.decide(damp, justAbove).kind());
    }
}
