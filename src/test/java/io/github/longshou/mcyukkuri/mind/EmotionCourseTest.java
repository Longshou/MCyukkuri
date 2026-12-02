package io.github.longshou.mcyukkuri.mind;

import io.github.longshou.mcyukkuri.mind.EmotionCourse.Kind;
import io.github.longshou.mcyukkuri.mind.EmotionCourse.LineClock;
import io.github.longshou.mcyukkuri.mind.EmotionCourse.RecallClock;
import io.github.longshou.mcyukkuri.mind.EmotionCourse.Stage;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EmotionCourseTest {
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
                {"teary", "side_teary", "pursed"},
                {"horrified", "confused_small", "confused_small"},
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
    void griefHoldsAMourningMateThroughHungerByBondAndAttachment() {
        // A mate (closeness 1) stays however hungry once attachment reaches 65; at 60 it breaks only when nearly starved (nutrition 2 stays).
        assertEquals(0f, EmotionCourse.GriefHold.breakLine(1, 65), 1e-4);
        assertEquals(0f, EmotionCourse.GriefHold.breakLine(1, 90), 1e-4);
        assertEquals(1.17f, EmotionCourse.GriefHold.breakLine(1, 60), .01);
        assertTrue(EmotionCourse.GriefHold.breakLine(1, 60) < 2);
        // A cold mate leaves earlier, distant kin earlier still, a stranger at the ordinary urgent line.
        assertEquals(10.5f, EmotionCourse.GriefHold.breakLine(1, 20), .01);
        assertEquals(16.8f, EmotionCourse.GriefHold.breakLine(.5f, 50), .1);
        assertEquals(30f, EmotionCourse.GriefHold.breakLine(0, 60), 1e-4);
        assertTrue(EmotionCourse.GriefHold.breakLine(1, 20) < EmotionCourse.GriefHold.breakLine(.5f, 50));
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
}
