package io.github.longshou.mcyukkuri.social;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.entity.presentation.PresentationFit;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class CalmFaceTest {
    private static final Set<String> TEARS = Set.of(
            "teary", "side_teary", "forlorn", "holding_tears", "teary_frown", "cry", "open_cry",
            "blank_cry", "pin_cry", "pressed_teary", "pressed_cry", "puff_teary", "squeezed_cry_tears",
            "squeezed_sob", "teary_pant", "teary_tongue", "tongue_cry", "teary_sleep");

    private static CalmFace.Inputs inputs(boolean predator, String species, CalmFace.Age age, Temperament t,
                                          int affection, float comfort, float unease, boolean hasLow,
                                          boolean hatless, boolean working, long clock, int seed) {
        return new CalmFace.Inputs(predator, species, age, t, affection, comfort, unease, hasLow, hatless, working,
                false, false, false, false, clock, seed);
    }

    @Test void wantingCompanyNeverCriesAcrossAllCharactersSpeciesAndAges() {
        var characters = new Temperament[] {
                new Temperament(50, 90, 20, 90, 30), // clinging timid warm
                new Temperament(60, 80, 70, 85, 70), // caring attached
                new Temperament(70, 25, 80, 20, 75), // proud detached
                new Temperament(40, 20, 80, 50, 20), // cocky
                new Temperament(50, 50, 50, 50, 50), // ordinary
        };
        for (boolean pred : new boolean[] {false, true}) {
            String sp = pred ? "remilia" : "marisa";
            for (var age : CalmFace.Age.values()) {
                for (var t : characters) {
                    var in = inputs(pred, sp, age, t, 95, 0.2f, 0f, false, false, false, 0L, 42);
                    assertTrue(CalmFace.wantingCompany(in));
                    for (int step = 0; step < 30; step++) {
                        String face = CalmFace.choose(inputs(pred, sp, age, t, 95, 0.2f, 0f, false, false, false, step * 400L, 42));
                        assertFalse(TEARS.contains(face), "wanting company must not cry: " + face + " pred=" + pred + " age=" + age + " t=" + t);
                    }
                }
            }
        }
    }

    @Test void wantingCompanySeparatesPredatorProudWarmTimidAndOrdinary() {
        var detached = new Temperament(60, 30, 75, 25, 70);
        var warm = new Temperament(50, 85, 55, 80, 55);
        var timid = new Temperament(45, 50, 20, 55, 50);
        var pred = new Temperament(60, 16, 60, 20, 60);

        Set<String> detachedFaces = collect(inputs(false, "alice", CalmFace.Age.ADULT, detached, 95, 0.2f, 0f, false, false, false, 0, 7));
        Set<String> warmFaces = collect(inputs(false, "reimu", CalmFace.Age.ADULT, warm, 95, 0.2f, 0f, false, false, false, 0, 7));
        Set<String> timidFaces = collect(inputs(false, "chen", CalmFace.Age.JUVENILE, timid, 95, 0.2f, 0f, false, false, false, 0, 7));
        Set<String> predFaces = collect(inputs(true, "remilia", CalmFace.Age.ADULT, pred, 95, 0.2f, 0f, false, false, false, 0, 7));

        assertTrue(detachedFaces.contains("cold_look") && detachedFaces.contains("neutral"), "detached hides longing: " + detachedFaces);
        assertFalse(detachedFaces.contains("concerned") || detachedFaces.contains("shy_peek"));
        assertTrue(warmFaces.contains("concerned") && warmFaces.contains("disappointed"), "warm looks after others or sighs: " + warmFaces);
        assertTrue(timidFaces.contains("shy_peek") && timidFaces.contains("confused_small"), "timid peeks: " + timidFaces);
        assertTrue(predFaces.contains("cold_look") && predFaces.contains("wary_squint"), "predator has its own dry look: " + predFaces);
        assertFalse(predFaces.contains("disappointed") || predFaces.contains("look_down"));
    }

    @Test void calmMomentsVaryAcrossExistingFacesWithoutCrossingPoles() {
        var calm = new Temperament(65, 70, 55, 60, 60);
        var in = inputs(false, "reimu", CalmFace.Age.ADULT, calm, 20, 0.2f, 0f, false, false, false, 0, 123);
        Set<String> seen = collect(in);
        assertTrue(seen.size() >= 6, "calm palette should vary across faces: " + seen);
        for (String face : seen) {
            var meta = PresentationFit.RULES.faces().get(face);
            assertTrue(meta != null, "unknown face: " + face);
            assertTrue(meta.intensity() <= 1, "calm ordinary face must stay gentle: " + face);
            assertFalse("negative".equals(PresentationFit.RULES.poles().get(meta.family())),
                    "calm ordinary camp must not mix negative-pole faces: " + face);
            assertFalse(TEARS.contains(face), "calm ordinary face must never cry: " + face);
        }

        var pred = inputs(true, "remilia", CalmFace.Age.ADULT, new Temperament(60, 16, 60, 20, 60), 20, 0.2f, 0f, false, false, false, 0, 9);
        Set<String> predSeen = collect(pred);
        assertTrue(predSeen.size() >= 5, "predator calm palette should vary: " + predSeen);
        for (String face : predSeen) {
            assertFalse(TEARS.contains(face), "predator calm face must not cry: " + face);
            assertFalse("positive".equals(PresentationFit.RULES.poles().get(PresentationFit.RULES.faces().get(face).family())),
                    "predator calm camp must not mix positive joy with negative watchful faces: " + face);
        }
    }

    @Test void ageAndSpeciesShiftCalmWeightsWhileWorkHatlessAndLowMoodStayGuarded() {
        var sameTraits = new Temperament(60, 60, 55, 55, 55);
        int patchThinking = weight(inputs(false, "patchouli", CalmFace.Age.ADULT, sameTraits, 20, 0.2f, 0f, false, false, false, 0, 1), "thinking");
        int chenThinking = weight(inputs(false, "chen", CalmFace.Age.BABY, sameTraits, 20, 0.2f, 0f, false, false, false, 0, 1), "thinking");
        int chenCurious = weight(inputs(false, "chen", CalmFace.Age.BABY, sameTraits, 20, 0.2f, 0f, false, false, false, 0, 1), "curious");
        int adultCurious = weight(inputs(false, "patchouli", CalmFace.Age.ADULT, sameTraits, 20, 0.2f, 0f, false, false, false, 0, 1), "curious");
        assertTrue(patchThinking > chenThinking, "patchouli adult thinks more than baby chen");
        assertTrue(chenCurious > adultCurious, "baby chen looks curious more than adult patchouli");

        assertEquals("neutral", CalmFace.choose(inputs(false, "reimu", CalmFace.Age.ADULT, sameTraits, 90, 0.2f, 0f, false, false, true, 0, 5)),
                "work clips keep neutral (E3)");
        for (String face : collect(inputs(false, "reimu", CalmFace.Age.ADULT, sameTraits, 20, -0.3f, 0f, true, false, false, 0, 5)))
            assertTrue(FaceRules.Mood.of(face) != FaceRules.Mood.JOY, "low comfort must not pick joy: " + face);
        for (String face : collect(inputs(false, "reimu", CalmFace.Age.ADULT, sameTraits, 20, 0.2f, 0f, false, true, false, 0, 5)))
            assertTrue(FaceRules.Mood.of(face) != FaceRules.Mood.JOY, "hatless must not pick joy: " + face);
        for (String face : collect(inputs(false, "reimu", CalmFace.Age.ADULT, sameTraits, 20, 0.2f, 45f, false, false, false, 0, 5)))
            assertTrue(FaceRules.Mood.of(face) != FaceRules.Mood.JOY, "uneasy must not pick joy: " + face);
    }

    @Test void calmFaceHoldsSteadyWithinOneBucket() {
        var in = inputs(false, "reimu", CalmFace.Age.ADULT, new Temperament(55, 65, 50, 60, 60), 20, 0.2f, 0f, false, false, false, 0, 77);
        int span = CalmFace.period(77);
        assertTrue(span >= 180 && span <= 307, "bucket span must stay readable: " + span);
        long start = 1000L;
        String first = CalmFace.choose(inputs(false, "reimu", CalmFace.Age.ADULT, in.temperament(), 20, 0.2f, 0f, false, false, false, start, 77));
        int changes = 0;
        String prev = first;
        for (long t = start; t < start + span; t++) {
            String cur = CalmFace.choose(inputs(false, "reimu", CalmFace.Age.ADULT, in.temperament(), 20, 0.2f, 0f, false, false, false, t, 77));
            if (!cur.equals(prev)) { changes++; prev = cur; }
        }
        assertTrue(changes <= 1, "at most one boundary transition across a full period: " + changes);
    }

    @Test void fadingMissingDangerWoundedColdAndLongingBufferPreventOverridesAndPoleSwings() {
        var warm = new Temperament(60, 70, 55, 65, 60);
        var proud = new Temperament(70, 30, 75, 45, 70);
        assertEquals("neutral", CalmFace.choose(new CalmFace.Inputs(false, "reimu", CalmFace.Age.ADULT, warm, 20, 0.2f, 0f, false, false, false,
                true, false, false, false, 100L, 7)), "fading course or missing child yields neutral so arbiter keeps its face");
        assertEquals("neutral", CalmFace.choose(new CalmFace.Inputs(true, "remilia", CalmFace.Age.ADULT, proud, 90, 0.2f, 0f, false, false, false,
                false, true, false, false, 100L, 7)), "soaked or frightened danger yields neutral so exposure override catches it");
        for (int step = 0; step < 60; step++) {
            long clock = step * 400L;
            String wounded = CalmFace.choose(new CalmFace.Inputs(false, "reimu", CalmFace.Age.ADULT, warm, 20, 0.2f, 0f, false, false, false,
                    false, false, false, true, clock, 11));
            String cold = CalmFace.choose(new CalmFace.Inputs(false, "reimu", CalmFace.Age.ADULT, warm, 20, 0.2f, 0f, false, false, false,
                    false, false, true, false, clock, 11));
            assertTrue(FaceRules.Mood.of(wounded) == FaceRules.Mood.NEUTRAL || "shy".equals(PresentationFit.RULES.faces().get(wounded).family()),
                    "light/closed wound stays neutral/shy (no smile, no sudden negative jump): " + wounded);
            assertTrue(FaceRules.Mood.of(cold) == FaceRules.Mood.NEUTRAL || "shy".equals(PresentationFit.RULES.faces().get(cold).family()),
                    "cold stays neutral/shy: " + cold);
            int floor = CalmFace.longingFloor(warm.attachment());
            String buf = CalmFace.choose(inputs(false, "reimu", CalmFace.Age.ADULT, warm, floor - 1, 0.2f, 0f, false, false, false, clock, 11));
            assertTrue(FaceRules.Mood.of(buf) == FaceRules.Mood.NEUTRAL || "shy".equals(PresentationFit.RULES.faces().get(buf).family()),
                    "buffer just below longingFloor stays neutral/shy so joy never flips directly to negative: " + buf);
            String proudCalm = CalmFace.choose(inputs(false, "alice", CalmFace.Age.ADULT, proud, 10, 0.2f, 0f, false, false, false, clock, 11));
            assertFalse(FaceRules.Mood.of(proudCalm) == FaceRules.Mood.JOY,
                    "proud/detached adult stays in Camp A so longing never flips joy->anger: " + proudCalm);
        }
    }

    private static Set<String> collect(CalmFace.Inputs base) {
        var out = new HashSet<String>();
        int span = CalmFace.period(base.seed());
        for (int i = 0; i < 80; i++) {
            out.add(CalmFace.choose(inputs(base.predator(), base.species(), base.age(), base.temperament(),
                    base.affectionNeed(), base.comfort(), base.unease(), base.hasLow(), base.hatless(),
                    base.working(), base.clock() + (long) i * span, base.seed())));
        }
        return out;
    }

    private static int weight(CalmFace.Inputs in, String face) {
        for (var e : CalmFace.calmPalette(in)) {
            if (e.face().equals(face)) return e.weight();
        }
        return 0;
    }
}
