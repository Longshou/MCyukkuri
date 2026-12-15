package io.github.longshou.mcyukkuri.entity.presentation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Rule 6 at clip eligibility: young-only clips never play on an adult from any source. */
class BodyStateRulesTest {
    @Test void youngOnlyClipsAreNeverEligibleOnAnAdult() {
        for (String clip : new String[]{"hat_cradle", "hat_brim", "kid_brim_splash", "kid_mimic_paddle", "kid_hide_behind",
                "kid_brim_huddle", "boat_rim_peek"}) {
            assertTrue(BodyStateRules.youngOnlyClip(clip), clip);
            assertEquals("boat_drift", BodyStateRules.eligibleClip(clip, true, true, true), clip + " on a resting captain");
            assertEquals("idle", BodyStateRules.eligibleClip(clip, true, false, true), clip + " on an adult ashore");
            assertEquals("idle", BodyStateRules.eligibleClip(clip, true, true, false), clip + " on a form without drift");
            assertEquals(clip, BodyStateRules.eligibleClip(clip, false, true, true), clip + " stays for a young body");
        }
        for (String clip : new String[]{"idle", "boat_drift", "waddle", "cower", "look_around", "hat_brim_offer"})
            assertFalse(BodyStateRules.youngOnlyClip(clip), clip);
        assertEquals("waddle", BodyStateRules.eligibleClip("waddle", true, true, true));
        assertEquals("boat_drift", BodyStateRules.eligibleClip("boat_drift", true, true, true));
    }

    @Test void bodyStateOverridesFollowTheCourseStages() {
        for (String state : new String[]{"pain", "spicy", "chilled", "exposure.damp", "weak", "tired.teary", "tired.dry",
                "aftermath.teary", "aftermath.blank"})
            assertTrue(BodyStateRules.stagesState(state), state);
        for (String state : new String[]{"struck.wound", "struck.knock", "death", "stiff", "seizure", "mouth.grip", "rest",
                "tired.sleepy", "chilled_unknown"})
            assertFalse(BodyStateRules.stagesState(state), state);
    }

    @Test void onlyLongHeldEmotionFacesFollowACourseStage() {
        // Emotion faces may restage, body-condition faces never (G1).
        for (String face : new String[]{"cry", "teary", "confused_small", "afraid", "horrified", "smug", "happy"})
            assertTrue(BodyStateRules.stagesFace(face, true), face);
        for (String face : new String[]{"sleepy", "yawn", "bad_taste_small", "dull", "cold", "neutral", "pursed", "unknown_face"})
            assertFalse(BodyStateRules.stagesFace(face, true), face);
        // A short hold never restages, even an emotion face.
        assertFalse(BodyStateRules.stagesFace("teary", false));
        assertFalse(BodyStateRules.stagesFace("afraid", false));
    }

    @Test void onlyLongMomentHoldsRestage() {
        assertTrue(BodyStateRules.stagesMoment(true, 1f), "a looping behaviour moment persists while the behaviour runs");
        assertFalse(BodyStateRules.stagesMoment(false, 3.4f), "a short one-shot moment (wake/yawn) keeps its face");
        assertFalse(BodyStateRules.stagesMoment(false, 5f));
        assertTrue(BodyStateRules.stagesMoment(false, 6.6f), "a one-shot moment authored over ~5 s is a long hold");
    }
}
