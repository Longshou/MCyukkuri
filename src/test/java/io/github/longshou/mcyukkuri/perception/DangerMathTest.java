package io.github.longshou.mcyukkuri.perception;

import io.github.longshou.mcyukkuri.perception.DangerMath.HideStep;
import io.github.longshou.mcyukkuri.perception.DangerMath.SourceKind;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DangerMathTest {
    @Test void harmGrowsWithRepeatBlowsAndDeaths() {
        float first = DangerMath.harmGain(0.8f, "struck_me", false);
        float second = DangerMath.grow(first, DangerMath.harmGain(0.8f, "struck_me", false));
        float witnessed = DangerMath.harmGain(1.0f, "struck_peer", false);
        float killedKin = DangerMath.harmGain(1.5f, "killed_kin", true);
        assertTrue(second > first, "a second blow deepens remembered danger");
        assertTrue(killedKin > witnessed, "killing kin registers harder than hitting a stranger");
        assertEquals(second, DangerMath.grow(second, 0f), 1e-6f);
        assertTrue(DangerMath.grow(0.9f, 0.9f) <= 1.0f, "strength stays bounded at 1");
    }

    @Test void fadingLastsMinutesForOneSlapAndDaysForRepeatOrDeath() {
        long oneSlap = DangerMath.fadeTicks(SourceKind.HUMAN, 1, false, false, 50, 50);
        long repeat = DangerMath.fadeTicks(SourceKind.HUMAN, 3, false, false, 50, 50);
        long death = DangerMath.fadeTicks(SourceKind.HUMAN, 1, true, false, 50, 50);
        long heard = DangerMath.fadeTicks(SourceKind.HUMAN, 1, false, true, 50, 50);
        assertTrue(oneSlap >= 2400, "one slap must last minutes, not four seconds");
        assertTrue(repeat >= 12_000, "repeated blows linger half a day or longer");
        assertTrue(death >= 24_000, "witnessed death lingers at least a game day");
        assertTrue(heard < oneSlap, "heard-only warning fades sooner than direct harm");
        assertEquals(0.5f, DangerMath.remaining(1.0f, oneSlap / 2, oneSlap), 1e-3f);
        assertEquals(0f, DangerMath.remaining(1.0f, oneSlap, oneSlap), 1e-6f);
    }

    @Test void cleverRemembersLongerAndBoldRecoversSooner() {
        long clever = DangerMath.fadeTicks(SourceKind.HUMAN, 2, false, false, 95, 50);
        long dull = DangerMath.fadeTicks(SourceKind.HUMAN, 2, false, false, 10, 50);
        long bold = DangerMath.fadeTicks(SourceKind.HUMAN, 2, false, false, 50, 95);
        long timid = DangerMath.fadeTicks(SourceKind.HUMAN, 2, false, false, 50, 5);
        assertTrue(clever > dull);
        assertTrue(timid > bold);
    }

    @Test void harmRankPreventsDowngradingSelfOrKinToStranger() {
        assertTrue(DangerMath.harmRank("killed_kin") > DangerMath.harmRank("struck_me"));
        assertTrue(DangerMath.harmRank("struck_me") > DangerMath.harmRank("struck_kin"));
        assertTrue(DangerMath.harmRank("struck_kin") > DangerMath.harmRank("struck_friend"));
        assertTrue(DangerMath.harmRank("struck_friend") > DangerMath.harmRank("struck_known"));
        assertTrue(DangerMath.harmRank("struck_known") > DangerMath.harmRank("struck_peer"));
    }

    @Test void acuteAlertStaysHighInitiallyAndEventuallyReleases() {
        long window = DangerMath.acuteWindow(0.8f, 1, false, 50);
        assertTrue(window >= 1000, "acute alert window lasts well past a few seconds");
        assertEquals(0.8f, DangerMath.acuteAlert(0.8f, 0, window), 1e-4f);
        assertEquals(0.8f, DangerMath.acuteAlert(0.8f, window / 4, window), 1e-4f);
        assertTrue(DangerMath.acuteAlert(0.8f, (long) (window * 0.8), window) < 0.8f);
        assertEquals(0f, DangerMath.acuteAlert(0.8f, window, window), 1e-6f);
        assertEquals(0f, DangerMath.acuteAlert(0.05f, 0, window), 1e-6f);
    }

    @Test void hideDurationScalesByHarmHomeAgeAndBoldness() {
        int single = DangerMath.hideTicks(0.6f, 1, false, true, false, false, 50, 50);
        int repeatHome = DangerMath.hideTicks(0.9f, 3, true, true, false, false, 50, 50);
        int child = DangerMath.hideTicks(0.6f, 1, false, false, false, false, 50, 50);
        int bold = DangerMath.hideTicks(0.6f, 1, false, true, false, false, 95, 50);
        int timid = DangerMath.hideTicks(0.6f, 1, false, true, false, false, 5, 50);
        int cornered = DangerMath.hideTicks(0.9f, 3, true, true, false, true, 50, 50);
        assertTrue(single >= DangerMath.MIN_HARM_HIDE);
        assertTrue(repeatHome > single);
        assertTrue(child > single);
        assertTrue(timid > bold);
        assertTrue(cornered <= 520, "cornered hide stays capped so a trapped body cannot starve");
        int warnBold = DangerMath.hideTicks(0f, 0, false, true, false, false, 90, 50);
        int warnTimid = DangerMath.hideTicks(0f, 0, false, true, false, false, 10, 50);
        assertTrue(warnBold >= 200 && warnTimid <= 320 && warnTimid > warnBold,
                "non-harm warning hide stays shorter than harm hide and scales by boldness");
    }

    @Test void hideStepProgressesQuietThenPeepThenStepOut() {
        assertEquals(HideStep.QUIET, DangerMath.hideStep(0, 1000));
        assertEquals(HideStep.QUIET, DangerMath.hideStep(600, 1000));
        assertEquals(HideStep.PEEP, DangerMath.hideStep(700, 1000));
        assertEquals(HideStep.STEP_OUT, DangerMath.hideStep(900, 1000));
        assertEquals(HideStep.STEP_OUT, DangerMath.hideStep(1000, 1000));
    }

    @Test void homeDangerAndEvacuationGrowWithRepeatedBlows() {
        float one = DangerMath.homeDanger(1, 0, 50, 50);
        float three = DangerMath.homeDanger(3, 0, 50, 50);
        assertTrue(three > one);
        assertEquals(0L, DangerMath.evacuationTicks(1, 50));
        long two = DangerMath.evacuationTicks(2, 50);
        long four = DangerMath.evacuationTicks(4, 50);
        assertTrue(two >= 1200);
        assertTrue(four > two);
        assertTrue(DangerMath.evacuationTicks(2, 5) > DangerMath.evacuationTicks(2, 95));
    }

    @Test void starvingOverridesPlaceExclusionAndHungerReliefShiftsByBoldness() {
        assertTrue(DangerMath.placeExcludes(0.8f, 4, 0, 80f, 30f, 100, 4000, 50));
        // Fresh sighting keeps a small floor until near death, stronger for timid than bold.
        assertTrue(DangerMath.placeExcludes(1.0f, 3, 0, 5f, 30f, 0, 4000, 0), "timid avoids fresh spot even while very hungry");
        assertFalse(DangerMath.placeExcludes(1.0f, 3, 0, 5f, 30f, 0, 4000, 100), "bold dares a fresh spot sooner");
        assertFalse(DangerMath.placeExcludes(1.0f, 1, 0, 2f, 30f, 0, 4000, 0), "near death overrides fresh sighting");
        assertFalse(DangerMath.placeExcludes(0.8f, 4, 0, 0f, 30f, 100, 4000, 0), "starving enters remembered spot");
        assertFalse(DangerMath.placeExcludes(0.8f, 4, 0, 80f, 30f, 4000, 4000, 50), "expired spot reopens");
        assertTrue(DangerMath.hungerRelief(12f, 30f, 0) > DangerMath.hungerRelief(12f, 30f, 100));
        assertEquals(0.0, DangerMath.hungerRelief(3f, 30f, 0), 1e-6);
        assertEquals(0.0, DangerMath.hungerRelief(10f, 30f, 100), 1e-6);
        assertEquals(1.0, DangerMath.hungerRelief(40f, 30f, 100), 1e-6);
    }

    @Test void safeFoodEasesStrengthGraduallyWithoutClearingInOneGift() {
        float afterOne = DangerMath.afterSafeFood(0.8f);
        assertTrue(afterOne < 0.8f && afterOne > 0.5f);
        assertEquals(0f, DangerMath.afterSafeFood(0.1f), 1e-6f);
        assertEquals(0f, DangerMath.afterSafeFood(0f), 1e-6f);
    }

    @Test void forcedGreetingIsNotRecordedAsWitnessHarm() {
        assertFalse(DangerMath.recordsWitnessHarm(DangerMath.WitnessKind.FORCED, true));
        assertFalse(DangerMath.recordsWitnessHarm(DangerMath.WitnessKind.FORCED, false));
        assertTrue(DangerMath.recordsWitnessHarm(DangerMath.WitnessKind.HURT, true));
        assertFalse(DangerMath.recordsWitnessHarm(DangerMath.WitnessKind.HURT, false));
    }

    @Test void onlySelfKinAndFriendHarmTriggersEmergencyThreatFlight() {
        assertTrue(DangerMath.warrantsThreatFlight("killed_kin"));
        assertTrue(DangerMath.warrantsThreatFlight("struck_me"));
        assertTrue(DangerMath.warrantsThreatFlight("struck_kin"));
        assertTrue(DangerMath.warrantsThreatFlight("struck_friend"));
        assertFalse(DangerMath.warrantsThreatFlight("struck_known"));
        assertFalse(DangerMath.warrantsThreatFlight("struck_peer"));
        assertFalse(DangerMath.warrantsThreatFlight(""));
    }

    @Test void liveDangerPullWeighsPredatorsAboveModerateStenchAndRegroup() {
        double nearPred = DangerMath.liveDangerPull(true, 40, 4.0);
        double farPredZeroFear = DangerMath.liveDangerPull(true, 0, 24.0);
        double mildPeer = DangerMath.liveDangerPull(false, 20, 10.0);
        assertTrue(nearPred > farPredZeroFear);
        assertTrue(farPredZeroFear >= 82.0);
        assertEquals(60.0, mildPeer, 1e-9);
    }
}
