package io.github.longshou.mcyukkuri.mind;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Unit tests for the shared forced-call escalation and fading math (greetings and unwanted naming). */
class ForcedCallTest {
    private static final UUID CALLER = new UUID(1, 1);
    private static final ForcedCall.Profile GENTLE = new ForcedCall.Profile(42, 82, 80, 75, 58, false, false);
    private static final ForcedCall.Profile TIMID = new ForcedCall.Profile(22, 50, 32, 65, 60, false, false);
    private static final ForcedCall.Profile INSOLENT = new ForcedCall.Profile(90, 16, 18, 22, 45, false, false);
    private static final ForcedCall.Profile BABY = new ForcedCall.Profile(40, 60, 40, 70, 30, true, false);
    private static final ForcedCall.Profile NEUTRAL = new ForcedCall.Profile(50, 50, 50, 50, 50, false, false);

    @Test void singleAndSpacedKindGreetingsStayFresh() {
        var fc = new ForcedCall();
        for (int i = 0; i < 8; i++) {
            var out = fc.press(ForcedCall.Kind.GREET, CALLER, i * 600L, false, NEUTRAL);
            assertEquals(ForcedCall.Stage.FRESH, out.stage(), "greeting " + (i + 1) + " at 30 s spacing");
            assertEquals(0f, out.uneaseDelta());
            assertEquals(0, out.closenessDelta());
            assertEquals(0, out.fearGain());
            assertFalse(out.torment());
            assertFalse(out.interruptSoft());
        }
    }

    @Test void tenRapidGreetingsEscalateAndCostMoreEachTime() {
        var fc = new ForcedCall();
        ForcedCall.Stage prev = ForcedCall.Stage.FRESH;
        float prevUnease = -1f;
        float prevEnergy = 0f;
        int punishmentTriggers = 0;
        for (int i = 0; i < 10; i++) {
            var out = fc.press(ForcedCall.Kind.GREET, CALLER, i * 25L, false, TIMID);
            assertTrue(out.stage().ordinal() >= prev.ordinal(), "stage must not drop during rapid clicks");
            assertTrue(out.uneaseDelta() >= prevUnease, "unease cost must grow or stay monotonic");
            assertTrue(out.energyCost() >= prevEnergy, "energy cost must grow or stay monotonic");
            if (out.countPunishment()) punishmentTriggers++;
            prev = out.stage();
            prevUnease = out.uneaseDelta();
            prevEnergy = out.energyCost();
        }
        assertEquals(ForcedCall.Stage.BROKEN, prev);
        assertEquals(1, punishmentTriggers, "a rapid torment streak counts as one punishment");
    }

    @Test void personalityAndAgeShiftToleranceAndAnger() {
        var gentle = new ForcedCall();
        var timid = new ForcedCall();
        var insolent = new ForcedCall();
        var baby = new ForcedCall();
        int gentleBroken = -1, timidBroken = -1, insolentBroken = -1, babyBroken = -1;
        for (int i = 1; i <= 12; i++) {
            long t = i * 25L;
            var g = gentle.press(ForcedCall.Kind.GREET, CALLER, t, false, GENTLE);
            var ti = timid.press(ForcedCall.Kind.GREET, CALLER, t, false, TIMID);
            var in = insolent.press(ForcedCall.Kind.GREET, CALLER, t, false, INSOLENT);
            var b = baby.press(ForcedCall.Kind.GREET, CALLER, t, false, BABY);
            assertFalse(g.angry());
            assertFalse(ti.angry());
            assertTrue(in.angry());
            assertFalse(b.angry());
            if (gentleBroken < 0 && g.stage() == ForcedCall.Stage.BROKEN) gentleBroken = i;
            if (timidBroken < 0 && ti.stage() == ForcedCall.Stage.BROKEN) timidBroken = i;
            if (insolentBroken < 0 && in.stage() == ForcedCall.Stage.BROKEN) insolentBroken = i;
            if (babyBroken < 0 && b.stage() == ForcedCall.Stage.BROKEN) babyBroken = i;
        }
        assertTrue(gentleBroken > timidBroken, "patient gentle adult breaks later than timid");
        assertTrue(gentleBroken > insolentBroken, "patient gentle adult breaks later than insolent");
        assertTrue(babyBroken < gentleBroken, "baby breaks earlier than patient gentle adult");
    }

    @Test void waitingAndRestHealStrainAndResetPunishmentLatch() {
        var fc = new ForcedCall();
        for (int i = 0; i < 10; i++) {
            fc.press(ForcedCall.Kind.GREET, CALLER, i * 25L, false, TIMID);
        }
        assertEquals(ForcedCall.Stage.BROKEN, fc.stageFor(TIMID));
        float brokenStrain = fc.strain();

        // 30 s awake cools substantially below broken.
        fc.decay(225L + 600L, false);
        assertTrue(fc.strain() < brokenStrain * 0.5f);
        assertTrue(fc.stageFor(TIMID).ordinal() < ForcedCall.Stage.BROKEN.ordinal());

        // 20 s resting/sleeping drops back to FRESH at rest; 30 s resting lets even a new greeting stay FRESH.
        var resting = new ForcedCall();
        for (int i = 0; i < 10; i++) {
            resting.press(ForcedCall.Kind.GREET, CALLER, i * 25L, false, TIMID);
        }
        resting.decay(225L + 400L, true);
        assertEquals(ForcedCall.Stage.FRESH, resting.stageFor(TIMID));
        resting.decay(225L + 600L, true);
        var freshAgain = resting.press(ForcedCall.Kind.GREET, CALLER, 225L + 600L, true, TIMID);
        assertEquals(ForcedCall.Stage.FRESH, freshAgain.stage());
        assertEquals(1, freshAgain.streak());
    }

    @Test void unwantedNamingSharesMechanismAndStartsAtProtest() {
        var fc = new ForcedCall();
        var first = fc.press(ForcedCall.Kind.NAME, null, 0L, false, GENTLE);
        assertEquals(ForcedCall.Stage.PUZZLED, first.stage());
        // Follow-up greetings share the same strain pool rather than keeping a separate counter.
        var greet = fc.press(ForcedCall.Kind.GREET, CALLER, 30L, false, NEUTRAL);
        float expectedStrain = ForcedCall.NAME_WEIGHT * (float) Math.exp(-30f / ForcedCall.TAU_AWAKE) + ForcedCall.GREET_WEIGHT;
        assertTrue(greet.strain() >= expectedStrain - 0.01f);
        var n2 = fc.press(ForcedCall.Kind.NAME, null, 60L, false, NEUTRAL);
        var n3 = fc.press(ForcedCall.Kind.NAME, null, 90L, false, NEUTRAL);
        var n4 = fc.press(ForcedCall.Kind.NAME, null, 120L, false, NEUTRAL);
        assertTrue(n2.stage().ordinal() >= ForcedCall.Stage.BOTHERED.ordinal());
        assertTrue(n3.stage().ordinal() >= ForcedCall.Stage.PLEADING.ordinal());
        assertEquals(ForcedCall.Stage.BROKEN, n4.stage());

        // B04: 2-3 rapid renames show growing unease across tempers (patient breaks later than timid/baby).
        var gentle = new ForcedCall();
        var timid = new ForcedCall();
        var baby = new ForcedCall();
        gentle.press(ForcedCall.Kind.NAME, CALLER, 0L, false, GENTLE);
        timid.press(ForcedCall.Kind.NAME, CALLER, 0L, false, TIMID);
        baby.press(ForcedCall.Kind.NAME, CALLER, 0L, false, BABY);
        var g2 = gentle.press(ForcedCall.Kind.NAME, CALLER, 30L, false, GENTLE);
        var t2 = timid.press(ForcedCall.Kind.NAME, CALLER, 30L, false, TIMID);
        var b2 = baby.press(ForcedCall.Kind.NAME, CALLER, 30L, false, BABY);
        assertEquals(ForcedCall.Stage.BOTHERED, g2.stage(), "patient adult already protests on rename 2");
        assertTrue(t2.stage().ordinal() >= ForcedCall.Stage.PLEADING.ordinal(), "timid adult despairs on rename 2");
        assertTrue(b2.stage().ordinal() >= ForcedCall.Stage.PLEADING.ordinal(), "baby despairs on rename 2");
        var g3 = gentle.press(ForcedCall.Kind.NAME, CALLER, 60L, false, GENTLE);
        var b3 = baby.press(ForcedCall.Kind.NAME, CALLER, 60L, false, BABY);
        assertTrue(g3.stage().ordinal() >= ForcedCall.Stage.PLEADING.ordinal(), "patient adult pleads by rename 3");
        assertEquals(ForcedCall.Stage.BROKEN, b3.stage(), "baby breaks by rename 3");
    }

    @Test void holdUntilPausesDecayDuringFullAnswerAndReachesBrokenOnPersistence() {
        var patient = new ForcedCall();
        var impatient = new ForcedCall();
        var baby = new ForcedCall();
        var imp = new ForcedCall.Profile(70, 30, 18, 30, 50, false, false);
        long tP = 0, tI = 0, tB = 0;
        int brkP = -1, brkI = -1, brkB = -1;
        for (int i = 1; i <= 15; i++) {
            var pOut = patient.press(ForcedCall.Kind.GREET, CALLER, tP, false, GENTLE);
            long dP = pOut.stage().ordinal() >= ForcedCall.Stage.PLEADING.ordinal() ? 210 : pOut.stage() == ForcedCall.Stage.BOTHERED ? 157 : pOut.stage() == ForcedCall.Stage.PUZZLED ? 98 : 63;
            patient.holdUntil(tP + dP);
            tP += dP;
            if (brkP < 0 && pOut.stage() == ForcedCall.Stage.BROKEN) brkP = i;

            var iOut = impatient.press(ForcedCall.Kind.GREET, CALLER, tI, false, imp);
            long dI = iOut.stage().ordinal() >= ForcedCall.Stage.BOTHERED.ordinal() ? 149 : iOut.stage() == ForcedCall.Stage.PUZZLED ? 98 : 63;
            impatient.holdUntil(tI + dI);
            tI += dI;
            if (brkI < 0 && iOut.stage() == ForcedCall.Stage.BROKEN) brkI = i;

            var bOut = baby.press(ForcedCall.Kind.GREET, CALLER, tB, false, BABY);
            long dB = bOut.stage().ordinal() >= ForcedCall.Stage.PLEADING.ordinal() ? 210 : bOut.stage() == ForcedCall.Stage.BOTHERED ? 157 : bOut.stage() == ForcedCall.Stage.PUZZLED ? 98 : 63;
            baby.holdUntil(tB + dB);
            tB += dB;
            if (brkB < 0 && bOut.stage() == ForcedCall.Stage.BROKEN) brkB = i;
        }
        assertEquals(9, brkP, "patient adult breaks on 9th full answer");
        assertEquals(6, brkI, "impatient adult breaks on 6th full answer");
        assertEquals(6, brkB, "baby breaks on 6th full answer");
    }

    @Test void peerGreetingsKeepOriginalThresholdsAndStreakWindow() {
        assertEquals(ForcedCall.Stage.FRESH, ForcedCall.stageOf(1.54f, ForcedCall.Kind.GREET, true));
        assertEquals(ForcedCall.Stage.PUZZLED, ForcedCall.stageOf(1.55f, ForcedCall.Kind.GREET, true));
        assertEquals(ForcedCall.Stage.BOTHERED, ForcedCall.stageOf(2.65f, ForcedCall.Kind.GREET, true));
        assertEquals(ForcedCall.Stage.PLEADING, ForcedCall.stageOf(4.00f, ForcedCall.Kind.GREET, true));
        assertEquals(ForcedCall.Stage.BROKEN, ForcedCall.stageOf(5.60f, ForcedCall.Kind.GREET, true));
        // Player thresholds stay higher at the same levels.
        assertEquals(ForcedCall.Stage.FRESH, ForcedCall.stageOf(1.99f, ForcedCall.Kind.GREET, false));
        assertEquals(ForcedCall.Stage.PLEADING, ForcedCall.stageOf(5.60f, ForcedCall.Kind.GREET, false));

        var peer = new ForcedCall();
        peer.press(ForcedCall.Kind.GREET, CALLER, 0L, false, NEUTRAL, true);
        var p2 = peer.press(ForcedCall.Kind.GREET, CALLER, 450L, false, NEUTRAL, true);
        assertEquals(1, p2.streak(), "peer streak resets after the original 400-tick window");
        assertEquals(ForcedCall.Stage.FRESH, p2.stage());
    }
}
