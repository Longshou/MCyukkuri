package io.github.longshou.mcyukkuri.entity.presentation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.social.CalmFace;
import io.github.longshou.mcyukkuri.social.Temperament;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Replays recorded face sequences from {@code demo-food_table-r2} against the shared {@link FaceRules} admission rules,
 * and asserts that the removed {@code fond_look} expression stays gone from runtime tables and calm idle selection.
 */
class RecordedJumpTest {
    private record Row(String pos, String actor, String face, String source, boolean urgent, int ticksHeld) {}

    // Exact B (Reimu1) sequence around 1@35.8..1@37.0 in demo-food_table-r2/digest.md.
    private static final List<Row> REIMU_HURT_SEQUENCE = List.of(
            new Row("1@35.8", "B", "bad_taste_closed", "moment:behavior_chew_reluctant", false, 3),
            new Row("1@35.9", "B", "confused_small", "reaction:hurt", true, 2),
            new Row("1@36.0", "B", "closed_smile", "row:joy.care_accept", false, 20),
            new Row("1@36.0", "B", "closed_smile", "row:joy.kin_feed", false, 20)
    );

    @Test void recordedHurtThenJoyRowsAreBlockedBeforeMinHold() {
        Row hurt = REIMU_HURT_SEQUENCE.get(1);
        int hurtMinHold = FaceRules.minimumHold(hurt.face());
        assertEquals(10, hurtMinHold, "confused_small must hold at least 10 ticks (0.5s)");

        // At 1@36.0 (2 ticks after 1@35.9 hurt), non-urgent joy rows must not displace the hurt face.
        for (int i = 2; i < REIMU_HURT_SEQUENCE.size(); i++) {
            Row incoming = REIMU_HURT_SEQUENCE.get(i);
            assertTrue(FaceRules.blocksCrossPolarityUnderHold(
                            incoming.urgent(), false, false, hurt.ticksHeld(), hurtMinHold, hurt.face(), incoming.face()),
                    "must block " + incoming.source() + " at " + incoming.pos() + " over fresh " + hurt.face());
        }

        // Same rule holds for stronger negative faces (teary_tongue: intensity 3 -> 30t minHold).
        int painMinHold = FaceRules.minimumHold("teary_tongue");
        assertEquals(30, painMinHold);
        assertTrue(FaceRules.blocksCrossPolarityUnderHold(false, false, false, 2, painMinHold, "teary_tongue", "closed_smile"));
        assertTrue(FaceRules.blocksCrossPolarityUnderHold(false, false, false, 29, painMinHold, "teary_tongue", "closed_smile"));
        assertFalse(FaceRules.blocksCrossPolarityUnderHold(false, false, false, 30, painMinHold, "teary_tongue", "closed_smile"));

        // Non-urgent opposite-pole drops from joy are also blocked under minHold; urgent pain/danger still wins.
        int smileMinHold = FaceRules.minimumHold("open_smile");
        assertTrue(FaceRules.blocksCrossPolarityUnderHold(false, false, false, 4, smileMinHold, "open_smile", "bad_taste_small"));
        assertFalse(FaceRules.blocksCrossPolarityUnderHold(true, false, false, 4, smileMinHold, "open_smile", "teary_tongue"));

        // Same-pole progressions, open slots, and empty faces are never blocked by the cross-polarity hold guard.
        assertFalse(FaceRules.blocksCrossPolarityUnderHold(false, false, false, 2, 20, "bad_taste_closed", "confused_small"));
        assertFalse(FaceRules.blocksCrossPolarityUnderHold(false, false, false, 2, 10, "quiet_content", "closed_smile"));
        assertFalse(FaceRules.blocksCrossPolarityUnderHold(false, true, false, 0, 30, "teary_tongue", "closed_smile"));
        assertFalse(FaceRules.blocksCrossPolarityUnderHold(false, false, false, 2, 10, "", "closed_smile"));
    }

    @Test void fondLookIsRemovedFromFitTableAndCalmFaceNeverEmitsIt() {
        assertFalse(PresentationFit.RULES.faces().containsKey("fond_look"), "fond_look must be deleted from presentation_fit");
        assertTrue(PresentationFit.RULES.faces().containsKey("closed_smile"));
        assertTrue(PresentationFit.RULES.faces().containsKey("quiet_content"));

        // Check every semantic entry that previously referenced joy_idle_fond_look_medium / joy_nod_fond_look_medium.
        for (String semantic : List.of(
                "joy.care_accept", "joy.kin_feed", "joy.family_share", "joy.reunion_home", "joy.child_found",
                "joy.cards_share", "joy.season_share", "joy.kin_lift_calm", "joy.meal_share", "joy.pee_parent_comfort",
                "sad.comfort_child", "sad.migrate_wait_family", "sad.wait_child")) {
            for (String tone : List.of("welcoming", "polite", "timid", "proud", "insolent", "careful", "")) {
                String row = Moments.performanceRow(semantic, Facts.of("").tone(tone));
                String face = Moments.face(row, 0, Moments.familyFace(Moments.performanceFamily(semantic)));
                assertFalse("fond_look".equals(face), semantic + " tone=" + tone + " row=" + row + " still opens on fond_look");
            }
        }
        assertFalse("fond_look".equals(Moments.face("fear_explore_family_watch", 0, "")));
        assertEquals("closed_smile", StateOverrides.clipFace("mouth_feed_pat"));

        var caring = new Temperament(55, 80, 50, 88, 78);
        for (var age : CalmFace.Age.values()) {
            for (long tick = 0; tick < 6000; tick += 180) {
                String picked = CalmFace.choose(new CalmFace.Inputs(
                        false, "reimu", age, caring, 80, 0.25f, 0f, false, false, false,
                        false, false, false, false, tick, 77));
                assertFalse("fond_look".equals(picked), "CalmFace emitted fond_look for " + age + " at " + tick);
            }
        }
    }

    @Test void liftedReflexBeamsThroughPainThenReturnsToPainAfterTwoSeconds() {
        // Hurt body lifted: reflexReaction sets faceBound=true and reactionReflex=true for skyTicks (~40t / 2s).
        String flyOpen = io.github.longshou.mcyukkuri.interaction.OperationRules.flyFace(false);
        String flyMuffled = io.github.longshou.mcyukkuri.interaction.OperationRules.flyFace(true);
        assertEquals("sparkle", flyOpen);
        assertEquals("mouth_full", flyMuffled);
        int skyTicks = io.github.longshou.mcyukkuri.interaction.OperationRules.skyTicks(-1, 50, 50);
        assertEquals(40, skyTicks);

        // During the 2s reflex window, neither joyOnDiscomfort nor blocksCrossPolarityUnderHold suppresses sparkle or mouth_full.
        assertFalse(PresentationArbiter.joyOnDiscomfort(true, false, true, false, false, flyOpen),
                "fixed lifted reflex must show sparkle over pain");
        assertFalse(PresentationArbiter.joyOnDiscomfort(true, true, true, false, false, flyOpen),
                "fixed lifted reflex must show sparkle over spice and pain");
        assertFalse(PresentationArbiter.joyOnDiscomfort(true, false, true, false, false, flyMuffled),
                "full-mouth lifted variant stays untouched");
        assertFalse(FaceRules.blocksCrossPolarityUnderHold(false, false, true, 0, 30, "teary_tongue", flyOpen),
                "bound reflex is never blocked by cross-polarity hold");

        // After the 2s reflex expires (reactionReflex=false / reactionTicks==0), pain suppresses non-reflex joy again.
        assertTrue(PresentationArbiter.joyOnDiscomfort(false, false, true, false, false, flyOpen),
                "once reflex ends, pain suppresses joy so pain shows again");
        assertTrue(PresentationArbiter.joyOnDiscomfort(false, true, false, false, false, "closed_smile"),
                "non-reflex joy stays blocked while spicy");
        assertFalse(PresentationArbiter.joyOnDiscomfort(false, false, true, true, false, "smug"),
                "fighting on through a light wound still keeps non-pain override intact");
    }
}
