package io.github.longshou.mcyukkuri.mind;

import io.github.longshou.mcyukkuri.dialogue.NativeDialogue;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.mind.EmotionCourse.GriefBand;
import io.github.longshou.mcyukkuri.mind.EmotionCourse.Kind;
import io.github.longshou.mcyukkuri.mind.EmotionCourse.LineClock;
import io.github.longshou.mcyukkuri.mind.EmotionCourse.RecallClock;
import io.github.longshou.mcyukkuri.mind.EmotionCourse.Stage;
import io.github.longshou.mcyukkuri.mind.GriefVow.Lost;
import io.github.longshou.mcyukkuri.social.Bonds;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EmotionCourseTest {
    @Test
    void onlyAnEbbingUntargetedScareYieldsEarlyToSeverance() {
        for (var stage : Stage.values())
            for (var kind : Kind.values())
                assertEquals(stage == Stage.EASING && kind == Kind.TERROR,
                        stage.yieldsToSeverance(kind, null, null, false), kind + " " + stage);
        assertFalse(Stage.EASING.yieldsToSeverance(Kind.TERROR, null, null, true));
        assertFalse(Stage.EASING.yieldsToSeverance(Kind.TERROR, null, new UUID(0, 1), false));
        for (var origin : EmotionEvent.values())
            assertEquals(origin == EmotionEvent.CAPSIZED, Stage.EASING.yieldsToSeverance(Kind.TERROR, origin, null, false), origin.name());
    }

    @Test
    void aSafeReturnSoftensOnlyTheUntargetedModerateCapsizePeak() {
        for (float lean : new float[]{0, .45f, 1}) {
            assertEquals(lean <= .3f ? "surprise" : "horrified", Stage.ONSET.capsizeLook(lean, .47f, null, false));
            assertEquals("afraid", Stage.PEAK.capsizeLook(lean, .47f, null, false));
            assertEquals("afraid", Stage.PEAK.capsizeLook(lean, .6f, null, false));
            assertEquals(CourseFaces.face(Kind.TERROR, Stage.PEAK, lean), Stage.PEAK.capsizeLook(lean, .47f, null, true));
            assertEquals(CourseFaces.face(Kind.TERROR, Stage.EASING, lean), Stage.EASING.capsizeLook(lean, .47f, null, false));
            assertEquals("confused_small", Stage.FADING.capsizeLook(lean, .47f, null, false));
        }
        assertEquals("horrified", Stage.PEAK.capsizeLook(1, .47f, new UUID(0, 1), false));
        assertEquals("horrified", Stage.PEAK.capsizeLook(1, Math.nextUp(.6f), null, false));
        assertEquals("horrified", Stage.PEAK.capsizeLook(1, .7f, null, false));
        assertFalse(Stage.PEAK.yieldsToSeverance(Kind.TERROR, EmotionEvent.CAPSIZED, null, false));
        assertFalse(Stage.EASING.yieldsToSeverance(Kind.TERROR, EmotionEvent.CAPSIZED, null, true));
    }

    @Test
    void trueStageKeepsItsOwnClock() {
        int length = 500;
        assertEquals(Stage.ONSET, Stage.at(99, length));
        assertEquals(Stage.PEAK, Stage.at(100, length));
        assertEquals(Stage.PEAK, Stage.at(199, length));
        assertEquals(Stage.EASING, Stage.at(200, length));
        assertEquals(Stage.EASING, Stage.at(359, length));
        assertEquals(Stage.FADING, Stage.at(360, length));
        assertEquals(Stage.PEAK, Stage.ONSET.presentation());
        assertEquals(Stage.EASING, Stage.EASING.presentation());
        assertEquals(Stage.FADING, Stage.FADING.presentation());
    }

    @Test
    void onsetSharesThePeakFaceAndFadingUsesAMilderFace() {
        // An individual of middling character (lean .5): the usual look of every stage.
        String[][] faces = {
                {"teary", "side_teary", "forlorn"},
                {"horrified", "wary_turned", "confused_small"},
                {"angry", "down_angry", "hmph"},
                {"happy", "closed_smile", null},
                {"teary", "side_teary", null}
        };
        for (Kind kind : Kind.values()) {
            String[] expected = faces[kind.ordinal()];
            assertEquals(expected[0], CourseFaces.face(kind, Stage.ONSET, .5f));
            assertEquals(expected[0], CourseFaces.face(kind, Stage.PEAK, .5f));
            assertEquals(expected[1], CourseFaces.face(kind, Stage.EASING, .5f));
            assertEquals(expected[2], CourseFaces.face(kind, Stage.FADING, .5f));
        }
        assertEquals(null, CourseFaces.face(Kind.GRIEF, Stage.NONE, .5f));
    }

    @Test
    void praiseAtTickFiftyKeepsTheHatReturnJoyToOnePeakLineAcrossReload() {
        var clock = new LineClock();
        clock.begin(Kind.JOY, false);
        var peakLines = new ArrayList<Integer>();
        var saved = new HashMap<String, Integer>();
        int elapsed = 0;
        int length = 2762;
        for (int tick = 1; tick < length + 50; tick++) {
            Stage before = Stage.at(elapsed++, length);
            Stage stage = Stage.at(elapsed, length);
            if (stage != before) clock.stageChanged();
            if (clock.due(Kind.JOY, stage)) {
                if (stage == Stage.PEAK) peakLines.add(tick);
                clock.scheduleNext(Kind.JOY, stage, stage == Stage.PEAK ? 418 : 100_000);
            }
            if (tick == 50) {
                elapsed = 0;
                clock.begin(Kind.JOY, true);
                clock.save(saved::put);
                assertEquals(90, saved.get("LineClock"));
            }
            if (tick == 200) {
                saved.clear();
                clock.save(saved::put);
                clock = new LineClock();
                clock.load(key -> saved.getOrDefault(key, 0), true);
            }
        }
        assertEquals(List.of(189), peakLines);
    }

    @Test
    void onlyFreshJoyGetsAnotherPeakLine() {
        var clock = new LineClock();
        clock.begin(Kind.JOY, false);
        clock.scheduleNext(Kind.JOY, Stage.PEAK, 1);
        clock.begin(Kind.JOY, true);
        assertFalse(clock.due(Kind.JOY, Stage.PEAK));
        assertTrue(clock.due(Kind.JOY, Stage.EASING));
        clock.begin(Kind.JOY, false);
        clock.stageChanged();
        for (int tick = 1; tick < 40; tick++) assertFalse(clock.due(Kind.JOY, Stage.PEAK));
        assertTrue(clock.due(Kind.JOY, Stage.PEAK));

        for (Kind kind : List.of(Kind.GRIEF, Kind.TERROR, Kind.RAGE, Kind.PARTING)) {
            clock.scheduleNext(kind, Stage.PEAK, 1);
            clock.begin(kind, true);
            var saved = new HashMap<String, Integer>();
            clock.save(saved::put);
            assertEquals(140, saved.get("LineClock"));
        }
    }

    @Test
    void anEasingGriefHasOneFirstLineAcrossReload() {
        var clock = new LineClock();
        clock.begin(Kind.GRIEF, false);
        clock.scheduleNext(Kind.GRIEF, Stage.PEAK, 300);
        assertFalse(clock.firstLineSaid);
        clock.waitForCalm();
        assertFalse(clock.firstLineSaid);
        clock.scheduleNext(Kind.GRIEF, Stage.EASING, 600);
        var saved = new HashMap<String, Integer>();
        clock.save(saved::put);
        clock = new LineClock();
        clock.load(key -> saved.getOrDefault(key, 0), true);
        assertTrue(clock.firstLineSaid);
        clock.begin(Kind.GRIEF, false);
        assertFalse(clock.firstLineSaid);
    }

    @Test
    void griefHoldsAMourningMateThroughHungerYetLetsStarvingAndYoungLeaveBeforeDeath() {
        // A devoted adult mate (closeness 1, attachment >= 65) stays deeply hungry yet still leaves at 6 before starving to death.
        assertEquals(6f, EmotionCourse.GriefHold.breakLine(1, 65, true), 1e-4);
        assertEquals(6f, EmotionCourse.GriefHold.breakLine(1, 90, true), 1e-4);
        assertEquals(6f, EmotionCourse.GriefHold.breakLine(1, 60, true), 1e-4);
        // Young leave sooner (floor 10) than devoted adults.
        assertEquals(10f, EmotionCourse.GriefHold.breakLine(1, 90, false), 1e-4);
        assertTrue(EmotionCourse.GriefHold.breakLine(1, 90, false) > EmotionCourse.GriefHold.breakLine(1, 90, true));
        // A cold mate leaves earlier, distant kin earlier still, a stranger at the ordinary urgent line.
        assertEquals(10.5f, EmotionCourse.GriefHold.breakLine(1, 20, true), .01);
        assertEquals(16.8f, EmotionCourse.GriefHold.breakLine(.5f, 50, true), .1);
        assertEquals(30f, EmotionCourse.GriefHold.breakLine(0, 60, true), 1e-4);
        assertTrue(EmotionCourse.GriefHold.breakLine(1, 20, true) < EmotionCourse.GriefHold.breakLine(.5f, 50, true));
        // A living kin's call pulls a non-bereaving mourner away only after initial shock (200 ticks).
        assertFalse(EmotionCourse.GriefHold.kinCallBreaks(199, false, true));
        assertTrue(EmotionCourse.GriefHold.kinCallBreaks(200, false, true));
        assertFalse(EmotionCourse.GriefHold.kinCallBreaks(400, true, true));
        assertFalse(EmotionCourse.GriefHold.kinCallBreaks(400, false, false));
    }
    @Test
    void reloadResumesAPendingRecallAndDoesNotReplayASpentOne() {
        var saved = new HashMap<String, Integer>();
        var clock = new RecallClock();
        clock.schedule(4);
        assertFalse(clock.due());
        clock.save(saved::put);
        assertEquals(3, saved.get("RecallClock"));

        var loaded = new RecallClock();
        loaded.load(key -> saved.getOrDefault(key, 0));
        assertFalse(loaded.due());
        assertFalse(loaded.due());
        assertTrue(loaded.due());
        loaded.save(saved::put);

        clock.load(key -> saved.getOrDefault(key, 0));
        assertFalse(clock.due());
        saved.clear();
        clock.load(key -> saved.getOrDefault(key, 0));
        assertFalse(clock.due());
    }

    @Test
    void closenessFollowsRelationAffinityAndEmpathyInOneAuthority() {
        // Deep bonded partner (mate_guard / mate_refuse) reaches full 1.0.
        assertEquals(1f, Bonds.Closeness.of(Lost.PARTNER, false, 30, 95, 75), 1e-5f);
        // Middling settled partner (50/50, aff=30) sits clearly high (~0.82).
        assertEquals(.818f, Bonds.Closeness.of(Lost.PARTNER, false, 30, 50, 50), .005f);
        // last_words mate (50/50, aff=0) sits at ~0.573, strictly above the brief/deep overlap ceiling (0.56).
        float lastWordsMate = Bonds.Closeness.of(Lost.PARTNER, false, 0, 50, 50);
        assertEquals(.573f, lastWordsMate, .005f);
        // BD-17 mate_brief (F=20, A=55, aff=10) sits in the brief band (~0.415).
        float mateBrief = Bonds.Closeness.of(Lost.PARTNER, false, 10, 20, 55);
        assertEquals(.415f, mateBrief, .005f);
        // BD-17 kin_cold (sibling, F=5, A=15, aff=-10) and hostile/cold partners sit in the cold band.
        assertEquals(.018f, Bonds.Closeness.of(Lost.OTHER, true, -10, 5, 15), .003f);
        assertTrue(Bonds.Closeness.of(Lost.PARTNER, false, 0, 10, 20) < .12f);
        assertTrue(Bonds.Closeness.of(Lost.PARTNER, false, -20, 50, 50) < .10f);
        // Fond sibling sits in brief (~0.368); lukewarm sibling sits in the cold/brief overlap (~0.258).
        assertEquals(.368f, Bonds.Closeness.of(Lost.OTHER, true, 30, 50, 50), .005f);
        assertEquals(.258f, Bonds.Closeness.of(Lost.OTHER, true, 0, 50, 50), .005f);
        // BD-20 offering child (aff=100, MOTHER): normal Reimu (50/57) and clinging (90/95) stay deep.
        assertEquals(.784f, Bonds.Closeness.of(Lost.MOTHER, false, 100, 50, 57), .005f);
        assertEquals(.900f, Bonds.Closeness.of(Lost.MOTHER, false, 100, 90, 95), .005f);
        // Non-kin acquaintance scales gently; stranger (no kin, aff<=0) is 0.
        assertTrue(Bonds.Closeness.of(Lost.OTHER, false, 60, 80, 80) > .45f);
        assertEquals(0f, Bonds.Closeness.of(Lost.OTHER, false, 0, 95, 95), 0f);
        assertEquals(0f, Bonds.Closeness.of(Lost.OTHER, false, -10, 95, 95), 0f);
    }

    @Test
    void griefBandsUseOverlappingRangesAndPreserveAnchorScenarios() {
        float lastWordsMate = Bonds.Closeness.of(Lost.PARTNER, false, 0, 50, 50);
        float mateBrief = Bonds.Closeness.of(Lost.PARTNER, false, 10, 20, 55);
        float kinCold = Bonds.Closeness.of(Lost.OTHER, true, -10, 5, 15);
        // Every anchor stays in its expected band across the entire jitter range [-1, 1].
        for (float j = -1f; j <= 1.001f; j += .2f) {
            assertEquals(GriefBand.DEEP, GriefBand.classify(1f, j), "deep mate at jitter " + j);
            assertEquals(GriefBand.DEEP, GriefBand.classify(lastWordsMate, j), "last_words mate (0.573) always deep at jitter " + j);
            assertEquals(GriefBand.BRIEF, GriefBand.classify(mateBrief, j), "mate_brief (0.415) always brief at jitter " + j);
            assertEquals(GriefBand.COLD, GriefBand.classify(kinCold, j), "kin_cold (0.018) always cold at jitter " + j);
        }
        // Overlapping ranges (AGENTS 区间而非阈值): midpoints split cleanly by individual jitter.
        assertEquals(GriefBand.COLD, GriefBand.classify(.22f, -1f));
        assertEquals(GriefBand.BRIEF, GriefBand.classify(.22f, 1f));
        assertEquals(GriefBand.BRIEF, GriefBand.classify(.50f, -1f));
        assertEquals(GriefBand.DEEP, GriefBand.classify(.50f, 1f));

        // Deterministic UUID jitter spans both sides of each overlap across individuals.
        UUID dead = new UUID(42, 7);
        int coldInOverlap = 0, briefInColdOverlap = 0, briefInDeepOverlap = 0, deepInOverlap = 0;
        for (int i = 0; i < 200; i++) {
            float j = GriefBand.jitter(new UUID(100, i), dead);
            assertTrue(j >= -1f && j <= 1f);
            if (GriefBand.classify(.22f, j) == GriefBand.COLD) coldInOverlap++; else briefInColdOverlap++;
            if (GriefBand.classify(.50f, j) == GriefBand.BRIEF) briefInDeepOverlap++; else deepInOverlap++;
        }
        assertTrue(coldInOverlap > 50 && briefInColdOverlap > 50, "cold/brief overlap splits population: " + coldInOverlap + "/" + briefInColdOverlap);
        assertTrue(briefInDeepOverlap > 50 && deepInOverlap > 50, "brief/deep overlap splits population: " + briefInDeepOverlap + "/" + deepInOverlap);
    }

    @Test
    void shallowGriefIsShortAndSkipsPeakCryWhileDeepGriefStaysFullLength() {
        // The brief curve is short (20-45 s) across the whole brief band and never exceeds the deep course floor at the deep edge.
        float prev = 0;
        for (int i = 0; i <= 56; i++) {
            float len = GriefBand.briefLength(i / 100f);
            assertTrue(len >= prev && len <= 1000f, "briefLength monotonic and short at " + i);
            prev = len;
        }

        // BD-17 mate_brief (c=0.415, att=55, sc=40, unease=15): ~41 s (well inside 20-50 s, not ~5 min).
        float briefC = Bonds.Closeness.of(Lost.PARTNER, false, 10, 20, 55);
        float briefTicks = GriefBand.briefLength(briefC) * FaceRules.recovery(55, 40, 15);
        assertTrue(briefTicks >= 400f && briefTicks <= 1000f, "mate_brief grief ticks in 20-50s: " + briefTicks);

        // Deep grief uses lerp(1200, 4400, strength) (player-patience scale): last_words mate (0.573) ~ 3034 ticks, never the brief curve.
        assertEquals(3034f, Stage.length(Kind.GRIEF, Bonds.Closeness.of(Lost.PARTNER, false, 0, 50, 50), false, 50, 50, 50, 50, 0f, false), 40f);

        // Shallow grief stages never enter ONSET or PEAK (no MOURN peak cry), only EASING -> FADING.
        int len = Math.round(briefTicks);
        int easingTicks = 0, fadingTicks = 0;
        for (int t = 0; t < len; t++) {
            Stage s = Stage.at(t, len, true);
            assertTrue(s == Stage.EASING || s == Stage.FADING, "shallow grief never enters ONSET/PEAK at t=" + t + ": " + s);
            if (s == Stage.EASING) easingTicks++; else fadingTicks++;
        }
        assertTrue(easingTicks > 0 && fadingTicks > 0);
    }

    @Test
    void longStageBeatsFollowTheCharacterNeverRepeatAndStayDryWhereFeelingIsMild() {
        var rolls = new float[]{0f, .1f, .25f, .4f, .55f, .7f, .85f, .99f};
        var timid = new java.util.HashSet<String>();
        var bold = new java.util.HashSet<String>();
        for (float roll : rolls) {
            timid.add(EmotionCourse.PeakBeats.pick(Kind.TERROR, true, true, false, .85f, 20, "", roll));
            bold.add(EmotionCourse.PeakBeats.pick(Kind.TERROR, true, true, false, .15f, 80, "", roll));
            assertFalse(EmotionCourse.PeakBeats.pick(Kind.TERROR, true, true, false, .85f, 20, "press", roll).equals("press"));
            assertFalse(EmotionCourse.PeakBeats.pick(Kind.GRIEF, true, true, false, .5f, 50, "well", roll).equals("well"));
            // Mild fear and brief or cold grief never well up or tremble in tears.
            assertFalse(EmotionCourse.PeakBeats.pick(Kind.TERROR, true, false, false, .85f, 20, "", roll).equals("well"));
            String dry = EmotionCourse.PeakBeats.pick(Kind.GRIEF, true, false, false, .85f, 20, "", roll);
            assertTrue(dry.equals("look") || dry.equals("sigh"), dry);
            assertEquals("sulk", EmotionCourse.PeakBeats.pick(Kind.RAGE, true, false, true, .8f, 20, "glare", roll));
            assertEquals("glare", EmotionCourse.PeakBeats.pick(Kind.RAGE, true, false, false, .8f, 20, "sulk", roll));
        }
        assertTrue(timid.contains("press") && timid.contains("well"), timid.toString());
        assertTrue(bold.contains("peek"), bold.toString());
        // The easing keeps only the gentle beats.
        for (float roll : rolls) {
            String beat = EmotionCourse.PeakBeats.pick(Kind.TERROR, false, true, false, .85f, 20, "", roll);
            assertFalse(beat.equals("flinch") || beat.equals("press"), beat);
        }
        assertEquals("flinch_timid", EmotionCourse.PeakBeats.band(Kind.TERROR, "flinch", true, .85f));
        assertEquals("flinch", EmotionCourse.PeakBeats.band(Kind.TERROR, "flinch", false, .85f));
        assertEquals("shiver_dry", EmotionCourse.PeakBeats.band(Kind.TERROR, "shiver", false, .85f));
        assertEquals("look_dry", EmotionCourse.PeakBeats.band(Kind.PARTING, "look", false, .5f));
        assertTrue(EmotionCourse.PeakBeats.interval(10, 0) < EmotionCourse.PeakBeats.interval(90, 0));
        assertTrue(EmotionCourse.PeakBeats.interval(90, 1) <= 200);
    }

    @Test
    void anAttachedBodyTearsUpDuringDeepLossButNotAfterAnOrdinaryWrong() {
        assertTrue(EmotionCourse.PeakBeats.tearsAllowed(Kind.GRIEF, EmotionEvent.KIN_LOST, .6f, false, 55));
        assertFalse(EmotionCourse.PeakBeats.tearsAllowed(Kind.GRIEF, EmotionEvent.KIN_LOST, .4f, true, 55));
        assertFalse(EmotionCourse.PeakBeats.tearsAllowed(Kind.GRIEF, EmotionEvent.KIN_LOST, .6f, false, 25));
        assertFalse(EmotionCourse.PeakBeats.tearsAllowed(Kind.GRIEF, null, .175f, false, 55));
    }

    @Test
    void briefAndColdDeathAndCarrionAttemptEventsHavePriorityTwoAndRegisteredLines() {
        assertEquals(2, NativeDialogue.priority("kin_died_brief"));
        assertEquals(2, NativeDialogue.priority("kin_died_cold"));
        assertEquals(2, NativeDialogue.priority("corpse_eater_tempt"));
        assertTrue(!NativeDialogue.choices("reimu", "adult", "", "kin_died_brief").isEmpty());
        assertTrue(!NativeDialogue.choices("reimu", "adult", "", "kin_died_cold").isEmpty());
        assertTrue(!NativeDialogue.choices("reimu", "adult", "", "corpse_eater_tempt").isEmpty());
    }

    @Test
    void activeDisciplineBeatsAndTerrorBlockPetAftermathReplacement() {
        assertFalse(Stage.NONE.blocksPetAftermath(null, false, 0));
        assertFalse(Stage.FADING.blocksPetAftermath(Kind.GRIEF, false, 0));
        assertFalse(Stage.PEAK.blocksPetAftermath(Kind.GRIEF, true, 0));
        assertTrue(Stage.PEAK.blocksPetAftermath(Kind.GRIEF, false, 0));
        assertTrue(Stage.PEAK.blocksPetAftermath(Kind.GRIEF, true, 1));
        assertTrue(Stage.PEAK.blocksPetAftermath(Kind.TERROR, true, 0));
        assertTrue(Stage.EASING.blocksPetAftermath(Kind.TERROR, true, 2));
    }

    @Test
    void courseLengthsMatchPlayerPatienceAndEasingStaysIdleLevel() {
        // Ordinary blow terror (strength 0.6): avg ~62 s total and ~14 s peak trembling; timid <= ~21 s peak; bold shorter.
        float terrorAvg = Stage.length(Kind.TERROR, .6f, false, 50, 50, 50, 50, 0f, false);
        float terrorAvgPeak = (terrorAvg - EmotionCourse.ONSET_TICKS) * EmotionCourse.PEAK_END;
        assertTrue(terrorAvg >= 1100f && terrorAvg <= 1350f, "avg terror total: " + terrorAvg);
        assertTrue(terrorAvgPeak >= 240f && terrorAvgPeak <= 340f, "avg terror peak (~15s): " + terrorAvgPeak);

        float terrorTimid = Stage.length(Kind.TERROR, .6f, false, 50, 40, 15, 50, 0f, false);
        float terrorTimidPeak = (terrorTimid - EmotionCourse.ONSET_TICKS) * EmotionCourse.PEAK_END;
        assertTrue(terrorTimidPeak >= 300f && terrorTimidPeak <= 420f, "timid terror peak: " + terrorTimidPeak);
        assertTrue(terrorTimid > terrorAvg);

        float terrorBold = Stage.length(Kind.TERROR, .6f, false, 50, 65, 85, 50, 0f, false);
        assertTrue(terrorBold < terrorAvg);

        float terrorPredator = Stage.length(Kind.TERROR, 1f, false, 50, 50, 50, 50, 0f, false);
        float terrorMild = Stage.length(Kind.TERROR, .2f, false, 50, 50, 50, 50, 0f, false);
        assertTrue(terrorPredator > terrorAvg && terrorMild < terrorAvg);

        // Deep grief for lost mate/child (strength 1.0): avg peak ~40-60 s stillness; dependants shorten recovery.
        float griefDeep = Stage.length(Kind.GRIEF, 1f, false, 50, 50, 50, 50, 0f, false);
        float griefDeepPeak = (griefDeep - EmotionCourse.ONSET_TICKS) * EmotionCourse.PEAK_END;
        assertTrue(griefDeepPeak >= 800f && griefDeepPeak <= 1200f, "deep grief peak (40-60s): " + griefDeepPeak);
        float griefDep = Stage.length(Kind.GRIEF, 1f, false, 50, 50, 50, 50, 0f, true);
        assertEquals(griefDeep * .7f, griefDep, 1f);

        // Rage (strength 0.6): avg ~11 s peak sulk, quick-tempered ~16 s.
        float rageAvg = Stage.length(Kind.RAGE, .6f, false, 50, 50, 50, 50, 0f, false);
        float rageAvgPeak = (rageAvg - EmotionCourse.ONSET_TICKS) * EmotionCourse.PEAK_END;
        float rageQuickPeak = (Stage.length(Kind.RAGE, .6f, false, 50, 20, 50, 20, 0f, false) - EmotionCourse.ONSET_TICKS) * EmotionCourse.PEAK_END;
        assertTrue(rageAvgPeak >= 180f && rageAvgPeak <= 280f, "avg rage peak: " + rageAvgPeak);
        assertTrue(rageQuickPeak >= 260f && rageQuickPeak <= 400f, "quick rage peak: " + rageQuickPeak);

        // Non-rage easing stays idle-level (<= 16) so ordinary needs and roaming resume; rage peak keeps its brief sulk score.
        assertTrue(Stage.easingWant(1f, 1.0, false) <= 16.0);
        assertTrue(Stage.easingWant(0f, 0.0, true) >= 16.0);
    }
}
