package io.github.longshou.mcyukkuri.entity.presentation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.motor.MotionPose;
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

    @Test void rainRunStartsDryAndYieldsToExposureWhenSoaked() {
        String face = Moments.face("behavior_rain_run", 0f, "neutral");
        assertEquals("pursed", face, "hurrying from the first drops never forces tears");
        assertTrue(BodyStateRules.calm(face), "soaked runners let exposure.damp override the hurrying face by personality");
    }

    @Test void motionPoseDefaultsToClipFaceAndSupportsBodyOnlyReuse() {
        var normal = new MotionPose("push", 10L, false);
        assertTrue(normal.clipFace());
        var bodyOnly = new MotionPose("push", 10L, false, false);
        assertFalse(bodyOnly.clipFace());
        assertEquals("push", bodyOnly.clip());
    }
}
