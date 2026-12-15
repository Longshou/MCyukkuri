package io.github.longshou.mcyukkuri.mind;

import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.mind.EmotionCourse.Kind;
import io.github.longshou.mcyukkuri.mind.EmotionCourse.Stage;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CourseFacesTest {
    @Test void everyStageOfEveryKindShowsTheMoodOfItsKind() {
        for (var kind : Kind.values()) for (var stage : new Stage[]{Stage.ONSET, Stage.PEAK, Stage.EASING, Stage.FADING})
            for (float lean : new float[]{0, .5f, 1}) {
                String face = CourseFaces.face(kind, stage, lean);
                if (face == null) continue;
                FaceRules.Mood mood = FaceRules.Mood.of(face);
                FaceRules.Mood expected = switch (kind) {
                    case GRIEF, PARTING -> FaceRules.Mood.SAD;
                    case TERROR -> FaceRules.Mood.FEAR;
                    case RAGE -> FaceRules.Mood.ANGRY;
                    case JOY -> FaceRules.Mood.JOY;
                };
                // The last stages are mild and may be plain faces (pursed, confused_small, hmph), never another mood.
                if (stage == Stage.PEAK || stage == Stage.ONSET) assertEquals(expected, mood, kind + " " + stage + " " + face);
                else assertNotEquals(FaceRules.Mood.BITTERSWEET, mood, face);
            }
    }

    @Test void characterPicksBetweenTheLooksOfAStage() {
        // The timid one cries after a fright where the bold one stays wary; the bold one wears tense dread (afraid) where the timid is horrified.
        assertEquals("teary", CourseFaces.face(Kind.TERROR, Stage.EASING, 1));
        assertEquals("confused_small", CourseFaces.face(Kind.TERROR, Stage.EASING, 0));
        assertEquals("horrified", CourseFaces.face(Kind.TERROR, Stage.PEAK, 1));
        assertEquals("afraid", CourseFaces.face(Kind.TERROR, Stage.PEAK, 0));
        assertEquals("cry", CourseFaces.face(Kind.GRIEF, Stage.PEAK, 1));
        assertEquals("teary", CourseFaces.face(Kind.GRIEF, Stage.PEAK, .3f));
        assertEquals("teary", CourseFaces.face(Kind.GRIEF, Stage.EASING, .8f));
        assertEquals("side_teary", CourseFaces.face(Kind.GRIEF, Stage.EASING, .2f));
        assertEquals("angry_stare", CourseFaces.face(Kind.RAGE, Stage.PEAK, .9f));
        assertEquals("angry", CourseFaces.face(Kind.RAGE, Stage.PEAK, .2f));
    }

    @Test void theOnsetIsTheFaceTheTriggerShowsWhateverTheCharacter() {
        for (var kind : Kind.values()) if (kind != Kind.TERROR) for (float lean : new float[]{0, 1})
            assertEquals(CourseFaces.onset(kind), CourseFaces.face(kind, Stage.ONSET, lean));
        assertEquals("horrified", CourseFaces.onset(Kind.TERROR));
        // A bold body startles at thunder without tears; only the timid one is horrified.
        assertEquals("surprise", CourseFaces.face(Kind.TERROR, Stage.ONSET, 0));
        assertEquals("horrified", CourseFaces.face(Kind.TERROR, Stage.ONSET, 1));
    }

    @Test void kindsThatPaintAFadingFaceHaveOneAndTheRestNone() {
        assertNotNull(CourseFaces.face(Kind.GRIEF, Stage.FADING, .5f));
        assertNotNull(CourseFaces.face(Kind.TERROR, Stage.FADING, .5f));
        assertNotNull(CourseFaces.face(Kind.RAGE, Stage.FADING, .5f));
        assertNull(CourseFaces.face(Kind.JOY, Stage.FADING, .5f));
        assertNull(CourseFaces.face(Kind.PARTING, Stage.FADING, .5f));
        assertNull(CourseFaces.face(Kind.GRIEF, Stage.NONE, .5f));
        assertEquals(FaceRules.Mood.JOY, FaceRules.Mood.of(CourseFaces.TAIL));
    }

    @Test void sorrowGoesFromRestrainedToOpenlyCrying() {
        assertEquals("side_teary", CourseFaces.sorrow(.1f));
        assertEquals("teary", CourseFaces.sorrow(.6f));
        assertEquals("cry", CourseFaces.sorrow(.9f));
    }

    @Test void aWeakUntargetedFrightStartsByCharacterAndEasesDry() {
        // Thunder or a lost puff bout: the onset keeps the onset look by character, the peak is only wary, easing has no tears.
        assertEquals("horrified", CourseFaces.weakFright(Stage.ONSET, 1f));
        assertEquals("surprise", CourseFaces.weakFright(Stage.ONSET, 0f));
        assertEquals("afraid", CourseFaces.weakFright(Stage.PEAK, 1f));
        assertEquals("afraid", CourseFaces.weakFright(Stage.PEAK, 0f));
        assertEquals("confused_small", CourseFaces.weakFright(Stage.EASING, 1f), "the timid one does not cry at every thunder");
        assertEquals("confused_small", CourseFaces.weakFright(Stage.EASING, 0f));
        assertEquals("confused_small", CourseFaces.weakFright(Stage.FADING, 1f));
    }
}
